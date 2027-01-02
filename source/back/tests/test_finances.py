"""運営の収支の公開と、おひねり。"""

from datetime import UTC, datetime, timedelta
from decimal import Decimal

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.config import settings
from app.core.timezone import jst_month, jst_month_range
from app.db import AiInvoice, Tip

FINANCES = "/api/v1/finances"
TIPS = "/api/v1/users/me/tips"
COSTS = {"aws_usd": "24.24", "fee_usd": "0.44", "maintenance_usd": "0"}


@pytest.fixture(autouse=True)
def _billing(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(settings, "BILLING_ENABLED", True)


def test_a_month_is_shown_after_the_admin_enters_its_costs(
    client: TestClient, s: Session, current_user, factories
) -> None:
    april = datetime(2026, 4, 10, tzinfo=UTC)
    factories.AiUsageFactory.create_batch(2, cost_usd=Decimal("0.02"), created_at=april)
    # 単価の分からないモデルの分は、数えられない
    factories.AiUsageFactory(cost_usd=None, created_at=april)
    # 日本時間では 5 月
    factories.AiUsageFactory(created_at=datetime(2026, 4, 30, 15, tzinfo=UTC))
    s.add(AiInvoice(month="2026-04", user_id=current_user.id, user_count=1, uses=30, total_usd=2))
    s.add(AiInvoice(month="2026-04", user_count=3, uses=60, total_usd=5))
    s.add(Tip(user_id=current_user.id, month="2026-04", amount_usd=3))
    s.flush()
    assert client.get(FINANCES).json()["months"] == []

    current_user.is_admin = True
    assert client.put("/api/v1/admin/finances/2026-04", json=COSTS).status_code == 200
    current_user.is_admin = False

    [month] = client.get(FINANCES).json()["months"]
    assert month == {
        "month": "2026-04",
        "subscription_usd": 7,
        "tip_usd": 3,
        "ai_usd": 0.04,
        "aws_usd": 24.24,
        "fee_usd": 0.44,
        "maintenance_usd": 0,
        "balance_usd": -14.72,
    }


def test_the_costs_can_be_corrected(client: TestClient, current_user) -> None:
    current_user.is_admin = True
    client.put("/api/v1/admin/finances/2026-04", json=COSTS)

    response = client.put(
        "/api/v1/admin/finances/2026-04",
        json={**COSTS, "maintenance_usd": "5"},
    )

    assert [month["maintenance_usd"] for month in response.json()["months"]] == [5]


def test_only_an_admin_enters_costs_of_a_month_that_ended(client: TestClient, current_user) -> None:
    assert client.put("/api/v1/admin/finances/2026-04", json=COSTS).status_code == 403

    current_user.is_admin = True
    this_month = jst_month(datetime.now(UTC))
    assert client.put(f"/api/v1/admin/finances/{this_month}", json=COSTS).status_code == 422
    assert client.put("/api/v1/admin/finances/2026-13", json=COSTS).status_code == 422
    negative = {**COSTS, "aws_usd": "-1"}
    assert client.put("/api/v1/admin/finances/2026-04", json=negative).status_code == 422


def test_i_tip(client: TestClient, s: Session, current_user, factories) -> None:
    last_month = jst_month(jst_month_range(jst_month(datetime.now(UTC)))[0] - timedelta(seconds=1))
    s.add(Tip(user_id=current_user.id, month=last_month, amount_usd=50))
    s.add(Tip(user_id=factories.UserFactory().id, month=jst_month(datetime.now(UTC)), amount_usd=7))
    s.flush()

    assert client.post(TIPS, json={"amount_usd": 3}).json()["my_tip_usd"] == 3
    assert client.post(TIPS, json={"amount_usd": 5}).json()["my_tip_usd"] == 8
    for amount in (0, -1, 1.5, 101):
        assert client.post(TIPS, json={"amount_usd": amount}).status_code == 422


def test_tips_are_not_accepted_while_billing_is_off(
    client: TestClient, monkeypatch: pytest.MonkeyPatch, s: Session
) -> None:
    monkeypatch.setattr(settings, "BILLING_ENABLED", False)

    assert client.get(FINANCES).json()["accepts_tips"] is False
    assert client.post(TIPS, json={"amount_usd": 3}).status_code == 409
    assert s.scalars(select(Tip)).all() == []
