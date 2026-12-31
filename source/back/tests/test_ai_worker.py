"""AI コメントを書く Lambda(app/ai_worker.py)。Claude と AWS には繋がない。"""

import json
import sys
import types
import urllib.request
from collections.abc import Iterator
from functools import partial
from typing import Any

import anthropic
import httpx2
import pytest
from botocore.exceptions import ClientError
from fastapi.testclient import TestClient

from app import ai_worker
from app.core.ai_jobs import AiJobKind
from app.core.api_keys import API_KEY_HEADER

LAMBDA_URL = "https://abc.lambda-url.ap-northeast-1.on.aws"


def _usage(input_tokens: int, output_tokens: int, **fields: Any) -> types.SimpleNamespace:
    return types.SimpleNamespace(
        **{
            "input_tokens": input_tokens,
            "output_tokens": output_tokens,
            "cache_creation_input_tokens": None,
            "cache_read_input_tokens": None,
            "iterations": None,
            **fields,
        }
    )


def _message(text: str = "【良かった点】", stop_reason: str = "end_turn") -> types.SimpleNamespace:
    return types.SimpleNamespace(
        content=[
            types.SimpleNamespace(type="thinking", thinking=""),
            types.SimpleNamespace(type="text", text=text),
        ],
        stop_reason=stop_reason,
        model="claude-opus-5-6",
        usage=_usage(2000, 400),
    )


@pytest.fixture()
def claude(monkeypatch: pytest.MonkeyPatch) -> dict[str, Any]:
    """Claude の代わり。answer に入れた応答を返すか、例外を投げる。"""
    state: dict[str, Any] = {"answer": _message(), "requests": []}

    def create(**kwargs: Any) -> Any:
        state["requests"].append(kwargs)
        if isinstance(state["answer"], Exception):
            raise state["answer"]
        return state["answer"]

    messages = types.SimpleNamespace(create=create)
    client = types.SimpleNamespace(beta=types.SimpleNamespace(messages=messages))
    monkeypatch.setattr(ai_worker, "claude", lambda: client)
    return state


@pytest.fixture()
def api(monkeypatch: pytest.MonkeyPatch) -> dict[str, Any]:
    """API の代わり。jobs を順に渡し、返ったものを calls に溜める。"""
    state: dict[str, Any] = {"jobs": [], "calls": [], "closed": 0}

    def call_api(path: str, payload: dict[str, Any]) -> Any:
        if path == "/ai-jobs/claim":
            return state["jobs"].pop(0) if state["jobs"] else None
        if path == "/ai-invoices/close":
            state["closed"] += 1
            return 0
        state["calls"].append((path, payload))
        return None

    monkeypatch.setattr(ai_worker, "call_api", call_api)
    return state


def _status_error(kind: type[anthropic.APIStatusError], status: int) -> anthropic.APIStatusError:
    request = httpx2.Request("POST", "https://api.anthropic.com/v1/messages")
    return kind("boom", response=httpx2.Response(status, request=request), body=None)


def test_the_schedule_writes_every_waiting_comment(claude: dict, api: dict) -> None:
    api["jobs"] = [
        {"id": 1, "kind": "game_comment", "material": "一つ目"},
        {"id": 2, "kind": "today_menu", "material": "二つ目"},
    ]
    client = TestClient(ai_worker.app)

    assert client.get("/api/v1/health").json() == {"ok": True}
    assert client.post("/events").json() == {"written": 2, "failed": 0}

    assert [r["messages"][0]["content"] for r in claude["requests"]] == ["一つ目", "二つ目"]
    game_prompt, menu_prompt = (r["system"] for r in claude["requests"])
    assert "【次の練習で試すこと】" in game_prompt
    assert "【練習の流れ】" in menu_prompt
    assert api["calls"][0] == (
        "/ai-jobs/1/result",
        {
            "body": "【良かった点】",
            "usages": [
                {
                    "model": "claude-opus-5-6",
                    "input_tokens": 2000,
                    "cache_write_tokens": 0,
                    "cache_read_tokens": 0,
                    "output_tokens": 400,
                }
            ],
        },
    )


def test_the_months_are_closed_even_without_a_job(claude: dict, api: dict) -> None:
    ai_worker.run()

    assert api["closed"] == 1


def test_every_model_that_ran_is_reported(claude: dict) -> None:
    """断られて別のモデルが書いたときは、断ったモデルの分も費用になる。"""
    answer = _message()
    answer.model = "claude-opus-4-8"
    answer.usage.iterations = [
        _usage(2000, 10, type="message", model="claude-opus-5-6", cache_read_input_tokens=5),
        _usage(2100, 400, type="fallback_message", model="claude-opus-4-8"),
    ]
    claude["answer"] = answer

    usages = ai_worker.write_comment(AiJobKind.GAME_COMMENT, "x").usages

    assert [(u.model, u.input_tokens, u.cache_read_tokens, u.output_tokens) for u in usages] == [
        ("claude-opus-5-6", 2000, 5, 10),
        ("claude-opus-4-8", 2100, 0, 400),
    ]


def test_a_discarded_answer_is_reported_with_its_tokens(claude: dict, api: dict) -> None:
    api["jobs"] = [{"id": 1, "kind": "game_comment", "material": "x"}]
    claude["answer"] = _message(stop_reason="refusal")

    ai_worker.run()

    path, payload = api["calls"][0]
    assert path == "/ai-jobs/1/failure"
    assert [usage["output_tokens"] for usage in payload["usages"]] == [400]


def test_a_failed_job_is_reported_and_the_next_one_goes_on(claude: dict, api: dict) -> None:
    api["jobs"] = [
        {"id": 1, "kind": "game_comment", "material": "x"},
        {"id": 2, "kind": "game_comment", "material": "y"},
    ]
    claude["answer"] = _status_error(anthropic.RateLimitError, 429)

    assert ai_worker.run() == ai_worker.WorkerResult(written=0, failed=2)

    path, payload = api["calls"][0]
    assert path == "/ai-jobs/1/failure"
    assert payload["retryable"] is True
    assert payload["error"].startswith("RateLimitError")
    assert payload["usages"] == []


def test_no_job_is_taken_once_the_time_is_up(
    claude: dict, api: dict, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setattr(ai_worker, "RUN_SECONDS", 0)
    api["jobs"] = [{"id": 1, "kind": "game_comment", "material": "x"}]

    assert ai_worker.run() == ai_worker.WorkerResult()
    assert len(api["jobs"]) == 1


@pytest.mark.parametrize(
    ("answer", "retryable"),
    [
        (_status_error(anthropic.InternalServerError, 529), True),
        (
            anthropic.APIConnectionError(
                request=httpx2.Request("POST", "https://api.anthropic.com")
            ),
            True,
        ),
        # 認証の誤りと、クレジット切れ(400)
        (_status_error(anthropic.AuthenticationError, 401), False),
        (_status_error(anthropic.BadRequestError, 400), False),
        # 身分証をトークンに替えられなかった
        (anthropic.WorkloadIdentityError("boom", status_code=401), False),
        (anthropic.WorkloadIdentityError("boom", status_code=429), True),
        (anthropic.WorkloadIdentityError("boom", status_code=503), True),
        (anthropic.WorkloadIdentityError("boom"), False),
        (_message(stop_reason="refusal"), False),
        (_message(stop_reason="max_tokens"), False),
        (_message(text=" \n"), True),
        (_message(text="x" * 4001), True),
    ],
)
def test_whether_a_failure_is_worth_retrying(claude: dict, answer: Any, retryable: bool) -> None:
    claude["answer"] = answer

    with pytest.raises(ai_worker.CommentError) as error:
        ai_worker.write_comment(AiJobKind.GAME_COMMENT, "x")

    assert error.value.retryable is retryable


@pytest.fixture()
def sent(monkeypatch: pytest.MonkeyPatch) -> list[urllib.request.Request]:
    requests: list[urllib.request.Request] = []

    class _Response:
        def __enter__(self) -> _Response:
            return self

        def __exit__(self, *_: object) -> None:
            return None

        def read(self) -> bytes:
            return b'{"id": 1}' if requests[-1].full_url.endswith("claim") else b""

    def urlopen(request: urllib.request.Request, timeout: float) -> _Response:
        requests.append(request)
        return _Response()

    monkeypatch.setattr(urllib.request, "urlopen", urlopen)
    return requests


def test_the_local_api_is_called_with_the_worker_key(
    monkeypatch: pytest.MonkeyPatch, sent: list[urllib.request.Request]
) -> None:
    monkeypatch.setattr(ai_worker.worker_settings, "ARCHIEVES_API_URL", "http://127.0.0.1:8000/")
    monkeypatch.setattr(ai_worker.worker_settings, "WORKER_API_KEY", "secret")

    assert ai_worker.call_api("/ai-jobs/claim", {}) == {"id": 1}
    assert ai_worker.call_api("/ai-jobs/1/result", {"body": "本文"}) is None

    assert sent[0].full_url == "http://127.0.0.1:8000/api/v1/worker/ai-jobs/claim"
    assert sent[0].get_header(API_KEY_HEADER.capitalize()) == "secret"
    assert not sent[0].has_header("Authorization")
    assert isinstance(sent[1].data, bytes)
    assert json.loads(sent[1].data) == {"body": "本文"}


FEDERATION = {
    "organization_id": "org",
    "federation_rule_id": "fdrl_1",
    "service_account_id": "svac_1",
}


class _FakeAws:
    """SSM と STS の代わり。parameters に無い名前は「値の無い鍵」として返す。"""

    def __init__(self) -> None:
        self.parameters: dict[str, str] = {}
        self.identity_requests: list[dict[str, Any]] = []
        self.identity_error: Exception | None = None

    def get_parameter(self, Name: str, WithDecryption: bool) -> dict:
        assert WithDecryption
        return {"Parameter": {"Value": self.parameters.get(Name, f"value of {Name}")}}

    def get_web_identity_token(self, **kwargs: Any) -> dict:
        self.identity_requests.append(kwargs)
        if self.identity_error is not None:
            raise self.identity_error
        return {"WebIdentityToken": "jwt"}


@pytest.fixture()
def fake_aws(monkeypatch: pytest.MonkeyPatch) -> Iterator[_FakeAws]:
    from botocore.credentials import Credentials

    aws = _FakeAws()
    module = types.ModuleType("boto3")
    module.client = lambda service: aws  # type: ignore[attr-defined]
    module.Session = lambda: types.SimpleNamespace(  # type: ignore[attr-defined]
        get_credentials=lambda: Credentials("id", "key", "token")
    )
    monkeypatch.setitem(sys.modules, "boto3", module)
    ai_worker._worker_api_key.cache_clear()
    ai_worker.claude.cache_clear()
    yield aws
    ai_worker._worker_api_key.cache_clear()
    ai_worker.claude.cache_clear()


def test_the_function_url_is_called_with_a_signature_and_the_key_from_ssm(
    monkeypatch: pytest.MonkeyPatch, fake_aws: _FakeAws, sent: list[urllib.request.Request]
) -> None:
    monkeypatch.setattr(ai_worker.worker_settings, "ARCHIEVES_API_URL", LAMBDA_URL)
    monkeypatch.setattr(ai_worker.worker_settings, "WORKER_API_KEY", "")
    monkeypatch.setattr(ai_worker.worker_settings, "WORKER_API_KEY_PARAMETER", "/keys/worker")

    ai_worker.call_api("/ai-jobs/claim", {})

    assert sent[0].get_header(API_KEY_HEADER.capitalize()) == "value of /keys/worker"
    authorization = sent[0].get_header("Authorization")
    assert authorization is not None
    assert "/ap-northeast-1/lambda/aws4_request" in authorization
    assert API_KEY_HEADER in authorization


@pytest.fixture()
def exchange(monkeypatch: pytest.MonkeyPatch, fake_aws: _FakeAws) -> dict[str, Any]:
    """Claude のトークンの交換の代わり。status を変えると断る。"""
    state: dict[str, Any] = {"status": 200, "requests": []}

    def answer(request: httpx2.Request) -> httpx2.Response:
        state["requests"].append((str(request.url), json.loads(request.content)))
        if state["status"] != 200:
            return httpx2.Response(state["status"], json={"error": "invalid_grant"})
        return httpx2.Response(200, json={"access_token": "token", "expires_in": 600})

    monkeypatch.setattr(
        anthropic,
        "WorkloadIdentityCredentials",
        partial(
            anthropic.WorkloadIdentityCredentials,
            http_client=httpx2.Client(transport=httpx2.MockTransport(answer)),
        ),
    )
    monkeypatch.setattr(ai_worker.worker_settings, "ANTHROPIC_FEDERATION_PARAMETER", "/federation")
    fake_aws.parameters["/federation"] = json.dumps(FEDERATION)
    return state


def test_the_role_is_exchanged_for_a_claude_token(
    exchange: dict[str, Any], fake_aws: _FakeAws
) -> None:
    credentials = ai_worker.claude().credentials
    assert credentials is not None
    assert credentials().token == "token"

    # infra/lib/api-stack.ts のポリシーが、この宛先と期限だけを許す
    assert fake_aws.identity_requests == [
        {
            "Audience": ["https://api.anthropic.com"],
            "SigningAlgorithm": "RS256",
            "DurationSeconds": 300,
        }
    ]
    url, body = exchange["requests"][0]
    assert url == "https://api.anthropic.com/v1/oauth/token"
    assert body["assertion"] == "jwt"
    assert body.items() >= FEDERATION.items()
    assert "workspace_id" not in body

    # 直した設定は、起きたままの関数でも次に替えるときに拾う
    fake_aws.parameters["/federation"] = json.dumps({**FEDERATION, "workspace_id": "wrkspc_1"})
    credentials()
    assert exchange["requests"][1][1]["workspace_id"] == "wrkspc_1"


def test_a_refused_exchange_is_reported_with_its_reason(exchange: dict[str, Any]) -> None:
    exchange["status"] = 401

    with pytest.raises(ai_worker.CommentError, match="HTTP 401") as error:
        ai_worker.write_comment(AiJobKind.GAME_COMMENT, "x")

    assert error.value.retryable is False


def test_a_refusal_by_aws_is_reported_with_its_reason(
    exchange: dict[str, Any], fake_aws: _FakeAws
) -> None:
    fake_aws.identity_error = ClientError(
        {"Error": {"Code": "AccessDenied", "Message": "no"}}, "GetWebIdentityToken"
    )

    with pytest.raises(ai_worker.CommentError, match="AccessDenied") as error:
        ai_worker.write_comment(AiJobKind.GAME_COMMENT, "x")

    assert error.value.retryable is False
    assert exchange["requests"] == []


def test_a_broken_federation_setting_is_reported(
    exchange: dict[str, Any], fake_aws: _FakeAws
) -> None:
    fake_aws.parameters["/federation"] = "{}"

    with pytest.raises(ai_worker.CommentError, match="organization_id"):
        ai_worker.write_comment(AiJobKind.GAME_COMMENT, "x")

    assert fake_aws.identity_requests == []


def test_the_sdk_finds_the_credentials_on_a_laptop(
    monkeypatch: pytest.MonkeyPatch, fake_aws: _FakeAws
) -> None:
    monkeypatch.setattr(ai_worker.worker_settings, "ANTHROPIC_FEDERATION_PARAMETER", "")
    monkeypatch.setenv("ANTHROPIC_API_KEY", "local")

    assert ai_worker.claude().api_key == "local"
