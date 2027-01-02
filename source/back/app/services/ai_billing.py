"""AI の利用のサブスク。料金の決まりは core/ai_billing.py。

支払いのサービスにはまだ繋いでいない。ここがするのは、使ってよいかを決めることと、月ごとの額を
締めること(ai_invoices)まで。どの関数もコミットは呼ぶ側がする。
"""

from datetime import datetime, timedelta

from sqlalchemy.orm import Session

from app.core.ai_billing import Bill, Spending
from app.core.config import settings
from app.core.errors import UnprocessableError
from app.core.timezone import jst_month, jst_month_range, next_month
from app.crud import ai_billing as billing_crud
from app.crud.ai_billing import Payer
from app.db import AiSubscription
from app.schemas.ai_billing import AiBillingRead, AiInvoiceRead, AiPlanRead, AiPriceRead

INVOICES_LIMIT = 12


def _payer(subscription: AiSubscription) -> Payer:
    return Payer(
        user_id=subscription.user_id,
        organization_id=subscription.organization_id,
    )


def _is_active(subscription: AiSubscription, month: str) -> bool:
    start, end = jst_month_range(month)
    canceled_at = subscription.canceled_at
    return subscription.started_at < end and (canceled_at is None or canceled_at >= start)


def get_active_subscription(s: Session, payer: Payer, now: datetime) -> AiSubscription | None:
    if not settings.BILLING_ENABLED:
        return None
    subscription = billing_crud.get_subscription(s, payer)
    if subscription is None or not _is_active(subscription, jst_month(now)):
        return None
    return subscription


def _bill(s: Session, subscription: AiSubscription, month: str) -> Bill:
    start, end = jst_month_range(month)
    if subscription.organization_id is not None:
        user_uses = billing_crud.list_member_uses(s, subscription.organization_id, start, end)
    else:
        assert subscription.user_id is not None
        payer = _payer(subscription)
        user_uses = [billing_crud.count_written(s, subscription.user_id, start, end, payer=payer)]
    return Bill(user_uses=user_uses, max_usd=subscription.max_usd)


def read_spending(
    s: Session,
    payer: Payer,
    user_id: int,
    now: datetime,
    *,
    except_job_id: int | None = None,
) -> Spending | None:
    """user_id が、payer のサブスクで今月に使った回数と上限。サブスクが無ければ None。"""
    subscription = get_active_subscription(s, payer, now)
    if subscription is None:
        return None
    uses = billing_crud.count_uses(
        s,
        user_id,
        *jst_month_range(jst_month(now)),
        payer=payer,
        except_job_id=except_job_id,
    )
    return Spending(uses=uses, max_usd=subscription.max_usd)


def read_billing(
    s: Session,
    payer: Payer,
    now: datetime,
    *,
    can_subscribe: bool,
) -> AiBillingRead:
    month = jst_month(now)
    subscription = get_active_subscription(s, payer, now)
    plan = None
    if subscription is not None:
        bill = _bill(s, subscription, month)
        plan = AiPlanRead(
            month=month,
            user_count=bill.user_count,
            uses=bill.uses,
            max_usd=bill.max_usd,
            total_usd=bill.total_usd,
            is_ending=subscription.canceled_at is not None,
        )
    return AiBillingRead(
        accepts_subscription=settings.BILLING_ENABLED and can_subscribe,
        price=AiPriceRead(),
        plan=plan,
        invoices=[
            AiInvoiceRead.model_validate(invoice)
            for invoice in billing_crud.list_invoices(s, payer, INVOICES_LIMIT)
        ],
    )


def save_subscription(s: Session, payer: Payer, max_usd: int, now: datetime) -> bool:
    """申し込む・上限を変える・解約を取り消す。受け付けていなければ False。"""
    if not settings.BILLING_ENABLED:
        return False
    subscription = billing_crud.get_subscription(s, payer)
    if subscription is None:
        subscription = AiSubscription(
            user_id=payer.user_id,
            organization_id=payer.organization_id,
            started_at=now,
            max_usd=max_usd,
        )
        s.add(subscription)
        s.flush()
        return True
    # 終わった月を、変える前の条件で締めておく。worker の締めと重ならないよう、行を押さえる
    s.refresh(subscription, with_for_update=True)
    _close(s, subscription, now)
    if not _is_active(subscription, jst_month(now)):
        subscription.started_at = now
    elif max_usd < _bill(s, subscription, jst_month(now)).top_price_usd:
        # 使ったあとで下げて、請求を減らせないようにする
        raise UnprocessableError("The limit is below what has already been used this month")
    subscription.max_usd = max_usd
    subscription.canceled_at = None
    s.flush()
    return True


def cancel_subscription(s: Session, payer: Payer, now: datetime) -> None:
    """今月の終わりで解約する。"""
    subscription = get_active_subscription(s, payer, now)
    if subscription is not None and subscription.canceled_at is None:
        subscription.canceled_at = now
        s.flush()


def close_months(s: Session, now: datetime) -> int:
    """終わった月の請求を締める。作った請求の数を返す。何度呼んでもよい(worker が毎分呼ぶ)。"""
    if not settings.BILLING_ENABLED:
        return 0
    subscriptions = billing_crud.list_unclosed_subscriptions(
        s,
        _last_month(now),
        jst_month_range(jst_month(now))[0],
    )
    return sum(_close(s, subscription, now) for subscription in subscriptions)


def _last_month(now: datetime) -> str:
    start, _ = jst_month_range(jst_month(now))
    return jst_month(start - timedelta(days=1))


def _close(s: Session, subscription: AiSubscription, now: datetime) -> int:
    last_month = _last_month(now)
    month = jst_month(subscription.started_at)
    if subscription.closed_month is not None:
        month = max(month, next_month(subscription.closed_month))
    created = 0
    # worker が止まっていて締め損ねた月があれば、まとめて締める
    while month <= last_month and _is_active(subscription, month):
        bill = _bill(s, subscription, month)
        # だれも使わなかった月の組織には、請求しない
        if bill.total_usd > 0:
            billing_crud.add_invoice(s, _payer(subscription), month, bill)
            created += 1
        month = next_month(month)
    subscription.closed_month = last_month
    s.flush()
    return created
