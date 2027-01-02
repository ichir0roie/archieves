"""AI の利用の料金: 無料枠・本人のサブスク・組織のサブスク・月の締め。"""

from collections.abc import Generator
from datetime import UTC, datetime, timedelta

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.api import deps
from app.core.ai_billing import (
    FREE_USES_PER_MONTH,
    PRICE_TIERS,
    AiFunding,
    Bill,
    monthly_price_usd,
)
from app.core.ai_jobs import AiJobStatus
from app.core.config import settings
from app.core.timezone import JST, jst_month, jst_month_range, next_month
from app.db import AiInvoice, AiJob, AiSubscription, AiUsage, Organization
from app.main import app
from app.services import ai_billing

SETTING = "/api/v1/users/me/ai"
SUBSCRIPTION = f"{SETTING}/subscription"
MENU = "/api/v1/today-menu"
CLAIM = "/api/v1/worker/ai-jobs/claim"
NOW = datetime(2026, 5, 20, 3, tzinfo=UTC)


@pytest.fixture(autouse=True)
def _billing(monkeypatch: pytest.MonkeyPatch, current_user, factories, s: Session) -> None:
    monkeypatch.setattr(settings, "BILLING_ENABLED", True)
    current_user.ai_consented_at = datetime.now(UTC)
    factories.DiaryFactory(user=current_user)
    s.flush()


@pytest.fixture()
def worker(client: TestClient) -> Generator[TestClient]:
    app.dependency_overrides[deps.require_worker] = lambda: None
    yield client
    app.dependency_overrides.pop(deps.require_worker, None)


@pytest.fixture()
def club(current_user, factories) -> Organization:
    """自分が管理する組織。"""
    club = factories.OrganizationFactory()
    current_user.organization_id = club.id
    current_user.is_organization_manager = True
    return club


def _use_up_free(factories, user) -> None:
    factories.AiUsageFactory.create_batch(FREE_USES_PER_MONTH, user=user, funding=AiFunding.FREE)


def _funding(client: TestClient) -> str | None:
    return client.get(MENU).json()["funding"]


def _write_menu(worker: TestClient, *, output_tokens: int = 1000) -> None:
    assert worker.post(f"{MENU}/request").status_code == 200
    job = worker.post(CLAIM).json()
    usage = {"model": "claude-opus-5-6", "input_tokens": 0, "output_tokens": output_tokens}
    response = worker.post(
        f"/api/v1/worker/ai-jobs/{job['id']}/result",
        json={"body": "x", "usages": [usage]},
    )
    assert response.status_code == 204


def _finish_game(client: TestClient, client_key: str) -> dict:
    """矢が一本のゲームを終えて保存し、AI コメントの進み具合を返す。"""
    day = "2026-02-10"
    point = {"number": 1, "score": 9, "x": 0.5, "y": 0.55, "recorded_at": day}
    end = {"number": 1, "recorded_at": day, "points": [point]}
    round_ = {
        "number": 1,
        "recorded_at": day,
        "end_size": 1,
        "distance_m": 18,
        "target_type": "40cm",
        "ends": [end],
    }
    sheet = {"client_key": client_key, "recorded_at": day, "rounds": [round_], "finished": True}
    response = client.put("/api/v1/games/sheet", json=sheet)
    assert response.status_code == 200
    return client.get(f"/api/v1/games/{response.json()['id']}/ai-comment/state").json()


# ---- 額 ----


@pytest.mark.parametrize(
    ("uses", "price"),
    [(0, 1), (15, 1), (16, 2), (30, 2), (31, 3), (60, 3), (61, 4), (100, 4), (101, 5), (400, 5)],
)
def test_the_price_goes_up_with_the_uses(uses: int, price: int) -> None:
    assert monthly_price_usd(uses) == price


def test_using_more_costs_less_each_and_leaves_us_more() -> None:
    """段の上限まで使っても、手数料(6.3%)と API の費用(一回 $0.02 の見積もり)を引いて残る。"""
    tiers = [(tier.max_uses, tier.monthly_usd) for tier in PRICE_TIERS if tier.max_uses]
    per_use = [usd / uses for uses, usd in tiers]
    left = [usd * 0.937 - uses * 0.02 for uses, usd in tiers]

    assert per_use == sorted(per_use, reverse=True)
    assert left == sorted(left)
    assert left[0] > 0


def test_a_bill_adds_up_each_person_up_to_the_limit() -> None:
    bill = Bill(user_uses=[13, 30, 70], max_usd=3)

    # 70 回は $4 の段だが、上限の $3 で止める
    assert (bill.user_count, bill.uses, bill.total_usd) == (3, 113, 6)
    assert bill.top_price_usd == 3


@pytest.mark.parametrize(("month", "following"), [("2026-01", "2026-02"), ("2026-12", "2027-01")])
def test_a_month_ends_where_the_next_one_starts(month: str, following: str) -> None:
    assert next_month(month) == following
    start, end = jst_month_range(month)
    assert (jst_month(start), jst_month(end)) == (month, following)
    assert jst_month(end - timedelta(seconds=1)) == month


# ---- 無料枠 ----


def test_every_consenting_user_has_free_uses(worker: TestClient, s: Session) -> None:
    assert _funding(worker) == AiFunding.FREE

    _write_menu(worker)

    setting = worker.get(SETTING).json()
    assert (setting["free_limit"], setting["free_remaining"]) == (10, 9)
    assert s.scalars(select(AiUsage)).one().funding == AiFunding.FREE


def test_free_uses_run_out(client: TestClient, current_user, factories) -> None:
    _use_up_free(factories, current_user)

    state = client.get(MENU).json()
    assert (state["can_request"], state["funding"], state["limit_reached"]) == (False, None, True)
    assert client.post(f"{MENU}/request").status_code == 409


def test_failures_and_other_months_do_not_use_the_free_uses(
    client: TestClient, current_user, factories
) -> None:
    factories.AiUsageFactory(user=current_user, funding=AiFunding.FREE, succeeded=False)
    factories.AiUsageFactory(user=current_user, funding=AiFunding.COMPLIMENTARY)
    factories.AiUsageFactory(funding=AiFunding.FREE)
    this_month, _ = jst_month_range(jst_month(datetime.now(UTC)))
    factories.AiUsageFactory(
        user=current_user,
        funding=AiFunding.FREE,
        created_at=this_month - timedelta(seconds=1),
    )

    assert client.get(SETTING).json()["free_remaining"] == FREE_USES_PER_MONTH


def test_a_job_being_written_holds_a_free_use(
    worker: TestClient, s: Session, current_user, factories
) -> None:
    factories.AiUsageFactory.create_batch(9, user=current_user, funding=AiFunding.FREE)
    worker.post(f"{MENU}/request")
    assert worker.get(SETTING).json()["free_remaining"] == 0

    # 渡すときは、自分が押さえた一回で書ける
    job = worker.post(CLAIM).json()
    assert job is not None

    # 失敗したら戻る
    failure = {"error": "refusal", "retryable": False}
    worker.post(f"/api/v1/worker/ai-jobs/{job['id']}/failure", json=failure)
    assert worker.get(SETTING).json()["free_remaining"] == 1


def test_a_job_is_skipped_when_the_uses_run_out_meanwhile(
    worker: TestClient, s: Session, current_user, factories
) -> None:
    worker.post(f"{MENU}/request")
    _use_up_free(factories, current_user)

    assert worker.post(CLAIM).json() is None
    assert s.scalars(select(AiJob)).one().status == AiJobStatus.DONE


def test_a_discarded_menu_is_not_counted(worker: TestClient, s: Session, current_user) -> None:
    """書いている間に同意を取り消した。書いたものは捨てるので、費用だけを残して数えない。"""
    worker.post(f"{MENU}/request")
    job = worker.post(CLAIM).json()
    current_user.ai_consented_at = None
    s.flush()

    usage = {"model": "claude-opus-5-6", "input_tokens": 1, "output_tokens": 1}
    worker.post(
        f"/api/v1/worker/ai-jobs/{job['id']}/result",
        json={"body": "x", "usages": [usage]},
    )

    assert s.scalars(select(AiUsage)).one().succeeded is False
    assert worker.get(MENU).json()["menu"] is None


@pytest.mark.parametrize("opened_to", ["person", "organization"])
def test_complimentary_use_is_not_counted(
    worker: TestClient, current_user, factories, opened_to: str
) -> None:
    if opened_to == "person":
        current_user.ai_comment_enabled = True
    else:
        current_user.organization_id = factories.OrganizationFactory(ai_enabled=True).id
    _use_up_free(factories, current_user)

    _write_menu(worker)

    assert _funding(worker) == AiFunding.COMPLIMENTARY
    assert worker.get(SETTING).json()["complimentary"] is True


def test_a_free_organization_does_not_reach_below_or_to_a_request(
    client: TestClient, current_user, factories
) -> None:
    parent = factories.OrganizationFactory(ai_enabled=True)
    current_user.organization_id = factories.OrganizationFactory(parent_organization=parent).id
    factories.OrganizationRequestFactory(user=current_user, organization=parent)

    assert client.get(SETTING).json()["complimentary"] is False


# ---- 本人のサブスク ----


def _spend(factories, uses: int, **fields: object) -> None:
    factories.AiUsageFactory.create_batch(uses, funding=AiFunding.SUBSCRIPTION, **fields)


def _plan(client: TestClient) -> dict:
    return client.get(SETTING).json()["billing"]["plan"]


def test_i_subscribe_and_use(worker: TestClient, s: Session, current_user, factories) -> None:
    _use_up_free(factories, current_user)
    assert _plan(worker) is None

    response = worker.put(SUBSCRIPTION, json={"max_usd": 1})
    assert response.status_code == 200
    plan = response.json()["billing"]["plan"]
    # 無料枠の分も回数に入る
    assert (plan["uses"], plan["max_usd"], plan["total_usd"]) == (10, 1, 1)
    assert plan["is_ending"] is False
    assert _funding(worker) == AiFunding.SUBSCRIPTION

    _write_menu(worker)

    usage = s.scalars(select(AiUsage).order_by(AiUsage.id.desc())).first()
    assert usage is not None
    assert usage.funding == AiFunding.SUBSCRIPTION
    assert _plan(worker)["uses"] == 11


def test_the_free_uses_come_before_the_subscription(client: TestClient) -> None:
    client.put(SUBSCRIPTION, json={"max_usd": 5})

    assert _funding(client) == AiFunding.FREE


def test_i_am_told_before_the_price_goes_up(client: TestClient, current_user, factories) -> None:
    _use_up_free(factories, current_user)
    client.put(SUBSCRIPTION, json={"max_usd": 2})
    _spend(factories, 4, user=current_user)
    assert client.get(MENU).json()["raises_to_usd"] is None

    _spend(factories, 1, user=current_user)
    assert client.get(MENU).json()["raises_to_usd"] == 2

    _spend(factories, 1, user=current_user)
    assert client.get(MENU).json()["raises_to_usd"] is None
    assert _plan(client)["total_usd"] == 2


def test_finishing_a_game_never_raises_my_price(
    client: TestClient, s: Session, current_user, factories
) -> None:
    """額を見ないまま上げない。上がる一回は、画面から頼んでもらう。"""
    _use_up_free(factories, current_user)
    client.put(SUBSCRIPTION, json={"max_usd": 2})
    _spend(factories, 4, user=current_user)
    assert _finish_game(client, "before")["status"] == "pending"

    # 待っている仕事も仮に数えるので、次の一回で段が上がる
    state = _finish_game(client, "raises")
    assert (state["status"], state["can_request"], state["raises_to_usd"]) == (None, True, 2)


def test_finishing_a_game_after_using_everything_up_is_saved_without_a_comment(
    client: TestClient, current_user, factories
) -> None:
    _use_up_free(factories, current_user)

    state = _finish_game(client, "used-up")

    assert (state["status"], state["limit_reached"]) == (None, True)


def test_it_stops_at_my_limit(client: TestClient, current_user, factories) -> None:
    _use_up_free(factories, current_user)
    client.put(SUBSCRIPTION, json={"max_usd": 1})
    _spend(factories, 5, user=current_user)
    state = client.get(MENU).json()
    assert (state["funding"], state["limit_reached"], state["raises_to_usd"]) == (None, True, None)

    client.put(SUBSCRIPTION, json={"max_usd": 2})
    assert _funding(client) == AiFunding.SUBSCRIPTION
    _spend(factories, 1, user=current_user)
    # 使った分より下げて、請求を減らすことはできない
    assert client.put(SUBSCRIPTION, json={"max_usd": 1}).status_code == 422


def test_the_top_tier_has_no_monthly_end(client: TestClient, current_user, factories) -> None:
    _use_up_free(factories, current_user)
    client.put(SUBSCRIPTION, json={"max_usd": 5})
    _spend(factories, 200, user=current_user)

    assert _funding(client) == AiFunding.SUBSCRIPTION
    assert _plan(client)["total_usd"] == 5


def test_a_job_being_written_counts_toward_the_limit(
    worker: TestClient, s: Session, current_user, factories
) -> None:
    _use_up_free(factories, current_user)
    worker.put(SUBSCRIPTION, json={"max_usd": 1})
    _spend(factories, 4, user=current_user)
    worker.post(f"{MENU}/request")
    assert _funding(worker) is None

    # 渡すときは自分を数えず、書ける。書き終わるまでは請求に入れない
    assert _plan(worker)["uses"] == 14
    assert worker.post(CLAIM).json() is not None


@pytest.mark.parametrize("max_usd", [0, 1.5, 6, None])
def test_a_broken_limit_is_rejected(client: TestClient, max_usd: float | None) -> None:
    assert client.put(SUBSCRIPTION, json={"max_usd": max_usd}).status_code == 422


def test_a_canceled_subscription_lasts_until_the_end_of_the_month(
    client: TestClient, s: Session, current_user, factories
) -> None:
    _use_up_free(factories, current_user)
    client.put(SUBSCRIPTION, json={"max_usd": 2})

    assert client.delete(SUBSCRIPTION).json()["billing"]["plan"]["is_ending"] is True
    assert _funding(client) == AiFunding.SUBSCRIPTION
    # 二度解約しても変わらない
    assert client.delete(SUBSCRIPTION).status_code == 200

    # 取り消せば続く
    billing = client.put(SUBSCRIPTION, json={"max_usd": 2}).json()["billing"]
    assert billing["plan"]["is_ending"] is False


def test_subscribing_again_closes_the_months_before(
    client: TestClient, s: Session, current_user, factories
) -> None:
    """申し込み直すと始まりの日を書き換えるので、締め損ねた月を先に締める。"""
    this_month, _ = jst_month_range(jst_month(datetime.now(UTC)))
    ended = this_month - timedelta(days=40)
    subscription = factories.AiSubscriptionFactory(
        user_id=current_user.id,
        started_at=ended,
        canceled_at=ended,
    )
    _use_up_free(factories, current_user)
    assert _funding(client) is None

    client.put(SUBSCRIPTION, json={"max_usd": 3})

    assert _funding(client) == AiFunding.SUBSCRIPTION
    assert jst_month(subscription.started_at) == jst_month(datetime.now(UTC))
    assert s.scalars(select(AiInvoice.month)).all() == [jst_month(ended)]


def test_nothing_is_sold_while_billing_is_off(
    client: TestClient, monkeypatch: pytest.MonkeyPatch, s: Session, current_user, factories
) -> None:
    monkeypatch.setattr(settings, "BILLING_ENABLED", False)
    factories.AiSubscriptionFactory(user_id=current_user.id)

    billing = client.get(SETTING).json()["billing"]
    assert (billing["accepts_subscription"], billing["plan"]) == (False, None)
    assert client.put(SUBSCRIPTION, json={"max_usd": 1}).status_code == 409
    assert ai_billing.close_months(s, NOW) == 0
    # 無料枠は使える
    assert _funding(client) == AiFunding.FREE
    _use_up_free(factories, current_user)
    assert _funding(client) is None


# ---- 組織のサブスク ----


def _club_url(club: Organization) -> str:
    return f"/api/v1/organizations/{club.id}/ai-subscription"


def _spend_club(factories, club: Organization, uses: int, **fields: object) -> None:
    factories.AiUsageFactory.create_batch(
        uses,
        funding=AiFunding.ORGANIZATION,
        organization_id=club.id,
        **fields,
    )


def test_a_club_pays_for_the_members_who_used_it(
    worker: TestClient, s: Session, current_user, club, factories
) -> None:
    factories.UserFactory.create_batch(3, organization=club)
    response = worker.put(_club_url(club), json={"max_usd": 2})
    assert response.status_code == 200
    # 先に本人の無料枠を使う。無料枠だけの人の分は、組織は払わない
    assert _funding(worker) == AiFunding.FREE
    _use_up_free(factories, current_user)
    plan = worker.get(_club_url(club)).json()["plan"]
    assert (plan["user_count"], plan["total_usd"]) == (0, 0)

    assert _funding(worker) == AiFunding.ORGANIZATION
    _write_menu(worker)

    usage = s.scalars(select(AiUsage).order_by(AiUsage.id.desc())).first()
    assert usage is not None
    assert usage.organization_id == club.id
    plan = worker.get(_club_url(club)).json()["plan"]
    assert (plan["user_count"], plan["uses"], plan["total_usd"]) == (1, 11, 1)


def test_the_limit_of_a_club_is_for_each_member(
    client: TestClient, current_user, club, factories
) -> None:
    client.put(_club_url(club), json={"max_usd": 2})
    heavy = factories.UserFactory(organization=club)
    _use_up_free(factories, heavy)
    _spend_club(factories, club, 20, user=heavy)

    # ほかの人が使い切っても、自分の分は残る。払うのは組織なので、額が上がることは知らせない
    _use_up_free(factories, current_user)
    _spend_club(factories, club, 5, user=current_user)
    state = client.get(MENU).json()
    assert (state["funding"], state["raises_to_usd"]) == (AiFunding.ORGANIZATION, None)

    plan = client.get(_club_url(club)).json()["plan"]
    assert (plan["user_count"], plan["uses"], plan["total_usd"]) == (2, 45, 3)
    assert client.put(_club_url(club), json={"max_usd": 1}).status_code == 422


def test_my_own_subscription_comes_after_the_club(
    client: TestClient, current_user, club, factories
) -> None:
    _use_up_free(factories, current_user)
    client.put(SUBSCRIPTION, json={"max_usd": 1})
    client.put(_club_url(club), json={"max_usd": 1})
    assert client.get(SETTING).json()["organization_subscribes"] is True
    assert _funding(client) == AiFunding.ORGANIZATION

    _spend_club(factories, club, 5, user=current_user)

    assert _funding(client) == AiFunding.SUBSCRIPTION


def test_only_the_manager_of_a_club_subscribes(client: TestClient, current_user, factories) -> None:
    club = factories.OrganizationFactory()
    url = _club_url(club)
    current_user.organization_id = club.id
    assert client.get(url).status_code == 403
    assert client.put(url, json={"max_usd": 1}).status_code == 403
    assert client.delete(url).status_code == 403

    # サイトの管理者は、見る・解約するだけ
    current_user.is_admin = True
    assert client.get(url).json()["accepts_subscription"] is False
    assert client.put(url, json={"max_usd": 1}).status_code == 403


def test_nobody_pays_for_what_is_free(client: TestClient, s: Session, current_user, club) -> None:
    club.ai_enabled = True
    s.flush()

    assert client.get(_club_url(club)).json()["accepts_subscription"] is False
    assert client.put(_club_url(club), json={"max_usd": 1}).status_code == 409
    assert client.get(SETTING).json()["billing"]["accepts_subscription"] is False
    assert client.put(SUBSCRIPTION, json={"max_usd": 1}).status_code == 409


def test_a_club_cancels(client: TestClient, club) -> None:
    client.put(_club_url(club), json={"max_usd": 1})

    assert client.delete(_club_url(club)).json()["plan"]["is_ending"] is True


# ---- 月の締め ----


def test_months_are_closed_once(worker: TestClient, s: Session, current_user, factories) -> None:
    current_user.is_admin = True
    factories.AiSubscriptionFactory(
        user_id=current_user.id,
        started_at=datetime(2026, 3, 15, tzinfo=UTC),
        max_usd=3,
    )
    _spend(factories, 16, user=current_user, created_at=datetime(2026, 4, 2, tzinfo=UTC))
    # 日本時間では 5 月
    _spend(factories, 20, user=current_user, created_at=datetime(2026, 4, 30, 15, tzinfo=UTC))
    # 書いている途中のものは、どの月の請求にも入れない
    factories.AiJobFactory(
        game=factories.GameFactory(user=current_user), funding=AiFunding.SUBSCRIPTION
    )

    # 締め損ねた 3 月も一緒に締める。今月はまだ締めない
    assert ai_billing.close_months(s, NOW) == 2
    assert ai_billing.close_months(s, NOW) == 0

    invoices = s.scalars(select(AiInvoice).order_by(AiInvoice.month)).all()
    assert [(i.month, i.uses, i.total_usd) for i in invoices] == [
        ("2026-03", 0, 1),
        ("2026-04", 16, 2),
    ]
    s.commit()
    mine = worker.get(SETTING).json()["billing"]["invoices"]
    assert [invoice["month"] for invoice in mine] == ["2026-04", "2026-03"]
    report = worker.get("/api/v1/admin/ai-usage", params={"month": "2026-04"}).json()
    assert [(i["user_name"], i["total_usd"]) for i in report["invoices"]] == [
        (current_user.name, 2)
    ]


def test_a_canceled_subscription_is_not_billed_after_its_last_month(
    s: Session, current_user, factories
) -> None:
    factories.AiSubscriptionFactory(
        user_id=current_user.id,
        started_at=datetime(2026, 2, 1, tzinfo=JST),
        canceled_at=datetime(2026, 3, 1, tzinfo=JST),
    )

    assert ai_billing.close_months(s, NOW) == 2
    assert s.scalars(select(AiInvoice.month).order_by(AiInvoice.month)).all() == [
        "2026-02",
        "2026-03",
    ]


def test_a_club_is_billed_only_for_months_someone_used_it(
    s: Session, current_user, club, factories
) -> None:
    factories.AiSubscriptionFactory(
        organization_id=club.id,
        started_at=datetime(2026, 3, 1, tzinfo=JST),
    )
    april = datetime(2026, 4, 10, tzinfo=UTC)
    _spend_club(factories, club, 3, user=current_user, created_at=april)
    _spend_club(factories, club, 3, user=factories.UserFactory(), created_at=april)

    assert ai_billing.close_months(s, NOW) == 1

    invoice = s.scalars(select(AiInvoice)).one()
    assert (invoice.month, invoice.user_count, invoice.total_usd) == ("2026-04", 2, 2)


def test_an_invoice_stays_after_the_account_is_deleted(
    client: TestClient, s: Session, current_user, factories
) -> None:
    factories.AiSubscriptionFactory(
        user_id=current_user.id, started_at=datetime(2026, 4, 1, tzinfo=JST)
    )
    ai_billing.close_months(s, NOW)
    s.commit()

    assert client.delete("/api/v1/users/me").status_code == 204

    s.expire_all()
    assert s.scalars(select(AiInvoice)).one().user_id is None
    assert s.scalars(select(AiSubscription)).all() == []


def test_the_worker_asks_to_close_the_months(worker: TestClient) -> None:
    response = worker.post("/api/v1/worker/ai-invoices/close")

    assert (response.status_code, response.json()) == (200, 0)
