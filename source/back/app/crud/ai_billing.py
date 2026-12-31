from collections.abc import Sequence
from dataclasses import dataclass
from datetime import datetime

from sqlalchemy import ColumnElement, func, or_, select
from sqlalchemy.orm import Session

from app.core.ai_billing import AiFunding, Bill
from app.core.ai_jobs import UNFINISHED_STATUSES
from app.db import AiInvoice, AiJob, AiSubscription, AiUsage, Organization, User


@dataclass(frozen=True)
class Payer:
    """サブスクを払う本人か組織。どちらか一つだけを入れる。"""

    user_id: int | None = None
    organization_id: int | None = None


def _used_between(start: datetime, end: datetime) -> tuple[ColumnElement[bool], ...]:
    return (
        AiUsage.succeeded.is_(True),
        AiUsage.created_at >= start,
        AiUsage.created_at < end,
    )


def count_uses(
    s: Session,
    user_id: int,
    start: datetime,
    end: datetime,
    *,
    payer: Payer | None = None,
    except_job_id: int | None = None,
) -> int:
    """無料枠で(payer があれば、その払う分も足して)書けた数と、書いている途中の数。

    途中の分を数えないと、続けて頼んで枠や上限を超えられる。
    """
    writing = select(func.count(AiJob.id)).where(
        AiJob.user_id == user_id,
        _funded_by(AiJob, payer),
        AiJob.status.in_(UNFINISHED_STATUSES),
    )
    if except_job_id is not None:
        writing = writing.where(AiJob.id != except_job_id)
    return count_written(s, user_id, start, end, payer=payer) + (s.scalar(writing) or 0)


def count_written(
    s: Session,
    user_id: int,
    start: datetime,
    end: datetime,
    *,
    payer: Payer | None = None,
) -> int:
    """count_uses のうち、書けた数。請求はこれで決める。"""
    stmt = select(func.count(AiUsage.id)).where(
        AiUsage.user_id == user_id,
        _funded_by(AiUsage, payer),
        *_used_between(start, end),
    )
    return s.scalar(stmt) or 0


def _funded_by(model: type[AiUsage] | type[AiJob], payer: Payer | None) -> ColumnElement[bool]:
    """無料枠か、payer が払うもの。"""
    is_free = model.funding == AiFunding.FREE
    return is_free if payer is None else is_free | _charged_to(model, payer)


def _charged_to(model: type[AiUsage] | type[AiJob], payer: Payer) -> ColumnElement[bool]:
    if payer.organization_id is not None:
        return (model.funding == AiFunding.ORGANIZATION) & (
            model.organization_id == payer.organization_id
        )
    return (model.funding == AiFunding.SUBSCRIPTION) & (model.user_id == payer.user_id)


def list_member_uses(
    s: Session,
    organization_id: int,
    start: datetime,
    end: datetime,
) -> list[int]:
    """組織の分を使った人それぞれの回数(無料枠の分も含む)。アカウントを消した人は入らない。"""
    payer = Payer(organization_id=organization_id)
    stmt = (
        select(func.count(AiUsage.id))
        .where(
            AiUsage.user_id.is_not(None),
            _funded_by(AiUsage, payer),
            *_used_between(start, end),
        )
        .group_by(AiUsage.user_id)
        .having(func.count(AiUsage.id).filter(_charged_to(AiUsage, payer)) > 0)
    )
    return list(s.scalars(stmt))


def get_subscription(s: Session, payer: Payer) -> AiSubscription | None:
    return s.scalar(
        select(AiSubscription).where(
            AiSubscription.user_id == payer.user_id
            if payer.organization_id is None
            else AiSubscription.organization_id == payer.organization_id
        )
    )


def list_unclosed_subscriptions(
    s: Session,
    last_month: str,
    this_month_start: datetime,
) -> Sequence[AiSubscription]:
    return s.scalars(
        select(AiSubscription)
        .where(
            AiSubscription.started_at < this_month_start,
            or_(
                AiSubscription.closed_month.is_(None),
                AiSubscription.closed_month < last_month,
            ),
        )
        .order_by(AiSubscription.id)
        .with_for_update(skip_locked=True)
    ).all()


def add_invoice(s: Session, payer: Payer, month: str, bill: Bill) -> None:
    s.add(
        AiInvoice(
            month=month,
            user_id=payer.user_id,
            organization_id=payer.organization_id,
            user_count=bill.user_count,
            uses=bill.uses,
            total_usd=bill.total_usd,
        )
    )
    s.flush()


def list_invoices(s: Session, payer: Payer, limit: int) -> Sequence[AiInvoice]:
    """新しい順。"""
    return s.scalars(
        select(AiInvoice)
        .where(
            AiInvoice.user_id == payer.user_id
            if payer.organization_id is None
            else AiInvoice.organization_id == payer.organization_id
        )
        .order_by(AiInvoice.month.desc())
        .limit(limit)
    ).all()


def list_invoices_of_month(
    s: Session,
    month: str,
) -> list[tuple[AiInvoice, str | None, str | None]]:
    """month の請求と、払う利用者・組織の名前。額の多い順。"""
    stmt = (
        select(AiInvoice, User.name, Organization.name)
        .outerjoin(User, User.id == AiInvoice.user_id)
        .outerjoin(Organization, Organization.id == AiInvoice.organization_id)
        .where(AiInvoice.month == month)
        .order_by(AiInvoice.total_usd.desc(), AiInvoice.id)
    )
    return list(s.execute(stmt).tuples())
