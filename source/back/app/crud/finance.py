from collections.abc import Collection, Sequence
from decimal import Decimal

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.crud.ai_usage import USAGE_MONTH
from app.db import AiInvoice, AiUsage, MonthlyCost, Tip


def list_monthly_costs(s: Session, limit: int) -> Sequence[MonthlyCost]:
    """新しい順。"""
    return s.scalars(select(MonthlyCost).order_by(MonthlyCost.month.desc()).limit(limit)).all()


def get_monthly_cost(s: Session, month: str) -> MonthlyCost | None:
    return s.scalar(select(MonthlyCost).where(MonthlyCost.month == month))


def sum_subscriptions(s: Session, months: Collection[str]) -> dict[str, int]:
    stmt = (
        select(AiInvoice.month, func.sum(AiInvoice.total_usd))
        .where(AiInvoice.month.in_(months))
        .group_by(AiInvoice.month)
    )
    return dict(s.execute(stmt).tuples().all())


def sum_tips(s: Session, months: Collection[str]) -> dict[str, int]:
    stmt = (
        select(Tip.month, func.sum(Tip.amount_usd)).where(Tip.month.in_(months)).group_by(Tip.month)
    )
    return dict(s.execute(stmt).tuples().all())


def sum_ai_costs(s: Session, months: Collection[str]) -> dict[str, Decimal]:
    month = USAGE_MONTH.label("month")
    stmt = (
        select(month, func.coalesce(func.sum(AiUsage.cost_usd), 0))
        .where(USAGE_MONTH.in_(months))
        .group_by(month)
    )
    return dict(s.execute(stmt).tuples().all())


def sum_my_tips(s: Session, user_id: int, month: str) -> int:
    stmt = select(func.coalesce(func.sum(Tip.amount_usd), 0)).where(
        Tip.user_id == user_id,
        Tip.month == month,
    )
    return s.scalar(stmt) or 0
