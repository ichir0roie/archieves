"""AI コメントを書く Lambda(archieves-ai-worker)の口。

API と同じイメージを、コマンドだけ差し替えて動かす(infra/lib/api-stack.ts)。API は NAT の無い
VPC の中にいて Claude を呼べないので、こちらは VPC の外に置く。db には触らず、API の /worker 越しに
読み書きする。
EventBridge が 1 分ごとに起こし、Lambda Web Adapter がそれを `POST /events` として流す。
"""

import json
import logging
import re
import time
import urllib.request
from functools import cache
from pathlib import Path
from typing import Any
from urllib.parse import urlsplit

import anthropic
from fastapi import FastAPI
from pydantic import BaseModel
from pydantic_settings import BaseSettings, SettingsConfigDict

from app.core.api_keys import API_KEY_HEADER
from app.core.comments import MAX_AI_COMMENT_LENGTH

logging.basicConfig(level=logging.INFO, format="[%(name)s] %(message)s")
logger = logging.getLogger(__name__)

MODEL = "claude-opus-5-6"
# 架空の 5 ゲームで low・medium・high を比べ、high にしても中身が変わらなかった(debug/ai_comment)
EFFORT = "medium"
MAX_TOKENS = 16000
PROMPT = (Path(__file__).resolve().parent / "agent" / "game_comment.md").read_text(encoding="utf-8")

API_TIMEOUT_SECONDS = 30
# SDK のやり直しを含めても、Lambda の時間切れ(6 分)と仕事の持ち時間(core/ai_jobs.py の LEASE)に
# 収める
CLAUDE_TIMEOUT_SECONDS = 90.0
CLAUDE_MAX_RETRIES = 1
# これを過ぎたら次の仕事を受け取らず、次の回に任せる
RUN_SECONDS = 60


class WorkerSettings(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env", env_file_encoding="utf-8", extra="ignore")

    ARCHIEVES_API_URL: str = "http://127.0.0.1:8000"
    # 本番は SSM のパラメータの名前だけを渡し、値は起きたときに読む(関数の設定に鍵を載せない)。
    # 手元では WORKER_API_KEY を直に渡し、Claude の認証は SDK に任せる
    WORKER_API_KEY: str = ""
    WORKER_API_KEY_PARAMETER: str = ""
    ANTHROPIC_API_KEY_PARAMETER: str = ""


worker_settings = WorkerSettings()


class CommentError(Exception):
    """Claude に書かせられなかった。retryable なら、待てば直りそう。"""

    def __init__(self, message: str, *, retryable: bool):
        super().__init__(message)
        self.retryable = retryable


class WrittenComment(BaseModel):
    body: str
    input_tokens: int
    output_tokens: int


class WorkerResult(BaseModel):
    written: int = 0
    failed: int = 0


@cache
def _parameter(name: str) -> str:
    import boto3  # 手元・テストでは使わないので、使うときに読む

    response = boto3.client("ssm").get_parameter(Name=name, WithDecryption=True)
    return response["Parameter"]["Value"]


def _signed_headers(url: str, body: bytes, headers: dict[str, str]) -> dict[str, str]:
    """関数 URL の認証(AWS_IAM)の署名を付ける。手元の API には付けない。"""
    match = re.search(r"\.lambda-url\.([a-z0-9-]+)\.on\.aws$", urlsplit(url).hostname or "")
    if match is None:
        return headers
    import boto3
    from botocore.auth import SigV4Auth
    from botocore.awsrequest import AWSRequest

    request = AWSRequest(method="POST", url=url, data=body, headers=headers)
    SigV4Auth(boto3.Session().get_credentials(), "lambda", match.group(1)).add_auth(request)
    return dict(request.headers.items())


def call_api(path: str, payload: dict[str, Any]) -> Any:
    url = f"{worker_settings.ARCHIEVES_API_URL.rstrip('/')}/api/v1/worker{path}"
    body = json.dumps(payload).encode()
    key = worker_settings.WORKER_API_KEY or _parameter(worker_settings.WORKER_API_KEY_PARAMETER)
    headers = {"Content-Type": "application/json", API_KEY_HEADER: key}
    request = urllib.request.Request(
        url,
        data=body,
        headers=_signed_headers(url, body, headers),
        method="POST",
    )
    with urllib.request.urlopen(request, timeout=API_TIMEOUT_SECONDS) as response:
        content = response.read()
    return json.loads(content) if content else None


@cache
def claude() -> anthropic.Anthropic:
    parameter = worker_settings.ANTHROPIC_API_KEY_PARAMETER
    return anthropic.Anthropic(
        api_key=_parameter(parameter) if parameter else None,
        timeout=CLAUDE_TIMEOUT_SECONDS,
        max_retries=CLAUDE_MAX_RETRIES,
    )


def write_comment(material: str) -> WrittenComment:
    try:
        response = claude().beta.messages.create(
            model=MODEL,
            max_tokens=MAX_TOKENS,
            system=PROMPT,
            output_config={"effort": EFFORT},
            # 安全の判定で断られたら、同じ要求の中で別のモデルに書かせる
            betas=["server-side-fallback-2026-07-01"],
            fallbacks="default",
            messages=[{"role": "user", "content": material}],
        )
    except (
        anthropic.APIConnectionError,
        anthropic.RateLimitError,
        anthropic.InternalServerError,
    ) as e:
        raise CommentError(f"{type(e).__name__}: {e}", retryable=True) from e
    except anthropic.APIError as e:
        # 鍵の誤り・クレジット切れなど。待っても直らない
        raise CommentError(f"{type(e).__name__}: {e}", retryable=False) from e
    body = "".join(block.text for block in response.content if block.type == "text").strip()
    if response.stop_reason != "end_turn":
        raise CommentError(f"stop_reason: {response.stop_reason}", retryable=False)
    if not 0 < len(body) <= MAX_AI_COMMENT_LENGTH:
        raise CommentError(f"comment length: {len(body)}", retryable=True)
    return WrittenComment(
        body=body,
        input_tokens=response.usage.input_tokens,
        output_tokens=response.usage.output_tokens,
    )


def run() -> WorkerResult:
    result = WorkerResult()
    started = time.monotonic()
    while time.monotonic() - started < RUN_SECONDS:
        job = call_api("/ai-jobs/claim", {})
        if job is None:
            break
        try:
            comment = write_comment(job["material"])
        except CommentError as e:
            logger.warning(f"job {job['id']}: {e}")
            call_api(
                f"/ai-jobs/{job['id']}/failure",
                {"error": str(e), "retryable": e.retryable},
            )
            result.failed += 1
            continue
        call_api(f"/ai-jobs/{job['id']}/result", comment.model_dump())
        logger.info(f"job {job['id']}: {comment.input_tokens} in, {comment.output_tokens} out")
        result.written += 1
    return result


app = FastAPI()


# Lambda Web Adapter が起動を確かめる道(イメージの AWS_LWA_READINESS_CHECK_PATH)
@app.get("/api/v1/health")
def health() -> dict[str, bool]:
    return {"ok": True}


@app.post("/events")
def on_schedule() -> WorkerResult:
    return run()
