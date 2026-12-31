"""Claude API の費用の記録と、管理者が見る集計。AI の利用の権利と同意。"""

from collections.abc import Generator
from datetime import UTC, datetime
from decimal import Decimal

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.api import deps
from app.core.ai_jobs import AiJobKind, AiJobStatus
from app.core.ai_prices import cost_usd
from app.core.timezone import JST
from app.db import AiUsage
from app.main import app

REPORT = "/api/v1/admin/ai-usage"
SETTING = "/api/v1/users/me/ai"


@pytest.fixture()
def worker(client: TestClient) -> Generator[TestClient]:
    app.dependency_overrides[deps.require_worker] = lambda: None
    yield client
    app.dependency_overrides.pop(deps.require_worker, None)


def _usage(model: str = "claude-opus-5-6", **fields: int) -> dict:
    return {"model": model, "input_tokens": 1_000_000, "output_tokens": 100_000, **fields}


def _usages(s: Session) -> list[AiUsage]:
    return list(s.scalars(select(AiUsage).order_by(AiUsage.id)))


# ---- 記録 ----


def test_the_cost_counts_each_kind_of_token() -> None:
    cost = cost_usd(
        "claude-opus-5-6",
        input_tokens=1_000_000,
        cache_write_tokens=1_000_000,
        cache_read_tokens=1_000_000,
        output_tokens=1_000_000,
    )

    assert cost == Decimal("4") + Decimal("5") + Decimal("0.2") + Decimal("20")


def test_the_cost_of_a_written_comment_is_recorded(
    worker: TestClient, s: Session, current_user, factories
) -> None:
    game = factories.GameFactory(user=current_user)
    job = factories.AiJobFactory(game=game, status=AiJobStatus.RUNNING)

    response = worker.post(
        f"/api/v1/worker/ai-jobs/{job.id}/result",
        json={"body": "x", "usages": [_usage(), _usage("claude-opus-4-8")]},
    )

    assert response.status_code == 204
    # 断ったモデルの分も費用になるが、使えたのは最後のモデルが書いたものだけ
    assert [(u.user_id, u.kind, u.model, u.cost_usd, u.succeeded) for u in _usages(s)] == [
        (current_user.id, AiJobKind.GAME_COMMENT, "claude-opus-5-6", Decimal("6"), False),
        (current_user.id, AiJobKind.GAME_COMMENT, "claude-opus-4-8", Decimal("7.5"), True),
    ]


def test_the_cost_of_a_failure_is_recorded(worker: TestClient, s: Session, factories) -> None:
    job = factories.AiJobFactory(status=AiJobStatus.RUNNING)

    response = worker.post(
        f"/api/v1/worker/ai-jobs/{job.id}/failure",
        json={"error": "refusal", "retryable": False, "usages": [_usage()]},
    )

    assert response.status_code == 204
    assert [(u.cost_usd, u.succeeded) for u in _usages(s)] == [(Decimal("6"), False)]


def test_the_cost_of_a_late_answer_is_recorded(worker: TestClient, s: Session, factories) -> None:
    job = factories.AiJobFactory(status=AiJobStatus.DONE)

    response = worker.post(
        f"/api/v1/worker/ai-jobs/{job.id}/result",
        json={"body": "x", "usages": [_usage()]},
    )

    assert response.status_code == 409
    assert [usage.succeeded for usage in _usages(s)] == [False]


def test_a_model_without_a_price_is_recorded_without_a_cost(
    worker: TestClient, s: Session, factories
) -> None:
    job = factories.AiJobFactory(status=AiJobStatus.RUNNING)

    worker.post(
        f"/api/v1/worker/ai-jobs/{job.id}/result",
        json={"body": "x", "usages": [_usage("claude-unknown")]},
    )

    assert [(u.model, u.cost_usd) for u in _usages(s)] == [("claude-unknown", None)]


@pytest.mark.parametrize(
    "usages",
    [
        [],
        [_usage(input_tokens=-1)],
        [_usage("")],
    ],
)
def test_a_broken_usage_is_rejected(worker: TestClient, factories, usages: list[dict]) -> None:
    job = factories.AiJobFactory(status=AiJobStatus.RUNNING)

    response = worker.post(
        f"/api/v1/worker/ai-jobs/{job.id}/result",
        json={"body": "x", "usages": usages},
    )

    assert response.status_code == 422


def test_the_cost_stays_after_the_account_is_deleted(
    client: TestClient, s: Session, current_user, factories
) -> None:
    usage = factories.AiUsageFactory(user=current_user)

    assert client.delete("/api/v1/users/me").status_code == 204

    s.expire_all()
    assert _usages(s) == [usage]
    assert usage.user_id is None


# ---- 集計 ----


def test_the_report_sums_by_month_and_by_user(client: TestClient, current_user, factories) -> None:
    current_user.is_admin = True
    yumi = factories.UserFactory(name="Yumi")
    december = datetime(2026, 12, 10, tzinfo=UTC)
    factories.AiUsageFactory(user=yumi, created_at=december)
    factories.AiUsageFactory(
        user=yumi,
        kind=AiJobKind.TODAY_MENU,
        cost_usd=None,
        succeeded=False,
        cache_read_tokens=7,
        created_at=december,
    )
    factories.AiUsageFactory(user=current_user, cost_usd=Decimal("1"), created_at=december)
    # 日本時間では 12 月
    factories.AiUsageFactory(user=yumi, created_at=datetime(2026, 11, 30, 15, tzinfo=UTC))
    factories.AiUsageFactory(user=yumi, created_at=datetime(2026, 11, 30, 14, 59, tzinfo=UTC))

    report = client.get(REPORT, params={"month": "2026-12"}).json()

    assert [(m["month"], m["calls"], m["cost_usd"]) for m in report["months"]] == [
        ("2026-12", 4, 1.032),
        ("2026-11", 1, 0.016),
    ]
    assert [user["user_id"] for user in report["users"]] == [current_user.id, yumi.id]
    assert report["users"][1] == {
        "user_id": yumi.id,
        "user_name": "Yumi",
        "game_comments": 2,
        "today_menus": 1,
        "calls": 3,
        "failed_calls": 1,
        "unpriced_calls": 1,
        "input_tokens": 6007,
        "output_tokens": 1200,
        "cost_usd": 0.032,
    }


def test_the_report_shows_this_month_unless_asked(client: TestClient, current_user) -> None:
    current_user.is_admin = True

    report = client.get(REPORT).json()

    assert report == {
        "month": datetime.now(JST).strftime("%Y-%m"),
        "months": [],
        "users": [],
    }


@pytest.mark.parametrize("month", ["2026-13", "2026-1", "x"])
def test_the_report_rejects_a_broken_month(client: TestClient, current_user, month: str) -> None:
    current_user.is_admin = True

    assert client.get(REPORT, params={"month": month}).status_code == 422


def test_the_report_is_for_admins(client: TestClient) -> None:
    assert client.get(REPORT).status_code == 403


# ---- 権利と同意 ----


def test_ai_is_not_available_by_default(client: TestClient) -> None:
    assert client.get(SETTING).json() == {"available": False, "consented": False}


def test_ai_is_opened_to_a_person(client: TestClient, current_user) -> None:
    current_user.ai_comment_enabled = True

    assert client.get(SETTING).json() == {"available": True, "consented": False}


@pytest.mark.parametrize("ai_enabled", [True, False])
def test_ai_is_opened_to_an_organization(
    client: TestClient, current_user, factories, ai_enabled: bool
) -> None:
    current_user.organization_id = factories.OrganizationFactory(ai_enabled=ai_enabled).id

    assert client.get(SETTING).json()["available"] is ai_enabled


def test_ai_of_a_parent_organization_does_not_reach_below(
    client: TestClient, current_user, factories
) -> None:
    parent = factories.OrganizationFactory(ai_enabled=True)
    current_user.organization_id = factories.OrganizationFactory(parent_organization=parent).id

    assert client.get(SETTING).json()["available"] is False


def test_asking_to_join_does_not_open_ai(client: TestClient, current_user, factories) -> None:
    club = factories.OrganizationFactory(ai_enabled=True)

    client.put("/api/v1/users/me/organization", json={"name": club.name})

    assert client.get(SETTING).json()["available"] is False


def test_i_consent_and_withdraw(client: TestClient, s: Session, current_user) -> None:
    assert client.put(SETTING, json={"consented": True}).json()["consented"] is True
    consented_at = current_user.ai_consented_at
    assert consented_at is not None
    # もう一度押しても、同意した時刻は変わらない
    client.put(SETTING, json={"consented": True})
    assert current_user.ai_consented_at == consented_at

    assert client.put(SETTING, json={"consented": False}).json()["consented"] is False
    assert current_user.ai_consented_at is None
