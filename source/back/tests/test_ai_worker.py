"""AI コメントを書く Lambda(app/ai_worker.py)。Claude と AWS には繋がない。"""

import json
import sys
import types
import urllib.request
from typing import Any

import anthropic
import httpx2
import pytest
from fastapi.testclient import TestClient

from app import ai_worker
from app.core.api_keys import API_KEY_HEADER

LAMBDA_URL = "https://abc.lambda-url.ap-northeast-1.on.aws"


def _message(text: str = "【良かった点】", stop_reason: str = "end_turn") -> types.SimpleNamespace:
    return types.SimpleNamespace(
        content=[
            types.SimpleNamespace(type="thinking", thinking=""),
            types.SimpleNamespace(type="text", text=text),
        ],
        stop_reason=stop_reason,
        usage=types.SimpleNamespace(input_tokens=2000, output_tokens=400),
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
    state: dict[str, Any] = {"jobs": [], "calls": []}

    def call_api(path: str, payload: dict[str, Any]) -> Any:
        if path == "/ai-jobs/claim":
            return state["jobs"].pop(0) if state["jobs"] else None
        state["calls"].append((path, payload))
        return None

    monkeypatch.setattr(ai_worker, "call_api", call_api)
    return state


def _status_error(kind: type[anthropic.APIStatusError], status: int) -> anthropic.APIStatusError:
    request = httpx2.Request("POST", "https://api.anthropic.com/v1/messages")
    return kind("boom", response=httpx2.Response(status, request=request), body=None)


def test_the_schedule_writes_every_waiting_comment(claude: dict, api: dict) -> None:
    api["jobs"] = [{"id": 1, "material": "一つ目"}, {"id": 2, "material": "二つ目"}]
    client = TestClient(ai_worker.app)

    assert client.get("/api/v1/health").json() == {"ok": True}
    assert client.post("/events").json() == {"written": 2, "failed": 0}

    assert [r["messages"][0]["content"] for r in claude["requests"]] == ["一つ目", "二つ目"]
    assert claude["requests"][0]["system"] == ai_worker.PROMPT
    assert api["calls"][0] == (
        "/ai-jobs/1/result",
        {"body": "【良かった点】", "input_tokens": 2000, "output_tokens": 400},
    )


def test_a_failed_job_is_reported_and_the_next_one_goes_on(claude: dict, api: dict) -> None:
    api["jobs"] = [{"id": 1, "material": "x"}, {"id": 2, "material": "y"}]
    claude["answer"] = _status_error(anthropic.RateLimitError, 429)

    assert ai_worker.run() == ai_worker.WorkerResult(written=0, failed=2)

    path, payload = api["calls"][0]
    assert path == "/ai-jobs/1/failure"
    assert payload["retryable"] is True
    assert payload["error"].startswith("RateLimitError")


def test_no_job_is_taken_once_the_time_is_up(
    claude: dict, api: dict, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setattr(ai_worker, "RUN_SECONDS", 0)
    api["jobs"] = [{"id": 1, "material": "x"}]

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
        # 鍵の誤りと、クレジット切れ(400)
        (_status_error(anthropic.AuthenticationError, 401), False),
        (_status_error(anthropic.BadRequestError, 400), False),
        (_message(stop_reason="refusal"), False),
        (_message(stop_reason="max_tokens"), False),
        (_message(text=" \n"), True),
        (_message(text="x" * 4001), True),
    ],
)
def test_whether_a_failure_is_worth_retrying(claude: dict, answer: Any, retryable: bool) -> None:
    claude["answer"] = answer

    with pytest.raises(ai_worker.CommentError) as error:
        ai_worker.write_comment("x")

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


class _FakeSsm:
    def get_parameter(self, Name: str, WithDecryption: bool) -> dict:
        assert WithDecryption
        return {"Parameter": {"Value": f"value of {Name}"}}


@pytest.fixture()
def fake_aws(monkeypatch: pytest.MonkeyPatch) -> None:
    from botocore.credentials import Credentials

    module = types.ModuleType("boto3")
    module.client = lambda service: _FakeSsm()  # type: ignore[attr-defined]
    module.Session = lambda: types.SimpleNamespace(  # type: ignore[attr-defined]
        get_credentials=lambda: Credentials("id", "key", "token")
    )
    monkeypatch.setitem(sys.modules, "boto3", module)
    ai_worker._parameter.cache_clear()


def test_the_function_url_is_called_with_a_signature_and_the_key_from_ssm(
    monkeypatch: pytest.MonkeyPatch, fake_aws: None, sent: list[urllib.request.Request]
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


def test_the_claude_key_is_read_from_ssm(monkeypatch: pytest.MonkeyPatch, fake_aws: None) -> None:
    monkeypatch.setattr(ai_worker.worker_settings, "ANTHROPIC_API_KEY_PARAMETER", "/keys/anthropic")
    ai_worker.claude.cache_clear()
    try:
        assert ai_worker.claude().api_key == "value of /keys/anthropic"
    finally:
        ai_worker.claude.cache_clear()
