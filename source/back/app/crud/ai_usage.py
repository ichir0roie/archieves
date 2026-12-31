from collections.abc import Sequence
from typing import Any

from sqlalchemy import ColumnElement, func, select
from sqlalchemy.orm import Session

from app.core.ai_jobs import AiJobKind
from app.core.ai_prices import cost_usd
from app.db import AiJob, AiUsage, User
from app.schemas.ai_usage import AiUsageByUser, AiUsageMonth, ClaudeUsage

# 使った月(日本時間の YYYY-MM)
USAGE_MONTH = func.to_char(func.timezone("Asia/Tokyo", AiUsage.created_at), "YYYY-MM")


def add_ai_usages(
    s: Session,
    job: AiJob,
    usages: Sequence[ClaudeUsage],
    *,
    succeeded: bool,
) -> None:
    """一つの仕事で動かしたモデルの分を足す。書いたものを使えたのは、最後に動かしたものだけ。"""
    for i, usage in enumerate(usages, start=1):
        s.add(
            AiUsage(
                user_id=job.user_id,
                kind=job.kind,
                **usage.model_dump(),
                cost_usd=cost_usd(**usage.model_dump()),
                succeeded=succeeded and i == len(usages),
                funding=job.funding,
                organization_id=job.organization_id,
            )
        )
    s.flush()


def _totals() -> list[ColumnElement[Any]]:
    """schemas/ai_usage.py の AiUsageTotals の欄。"""
    return [
        func.count(AiUsage.id).label("calls"),
        func.count(AiUsage.id).filter(AiUsage.succeeded.is_(False)).label("failed_calls"),
        func.count(AiUsage.id).filter(AiUsage.cost_usd.is_(None)).label("unpriced_calls"),
        func.sum(
            AiUsage.input_tokens + AiUsage.cache_write_tokens + AiUsage.cache_read_tokens
        ).label("input_tokens"),
        func.sum(AiUsage.output_tokens).label("output_tokens"),
        func.coalesce(func.sum(AiUsage.cost_usd), 0).label("cost_usd"),
    ]


def list_usage_months(s: Session, limit: int) -> list[AiUsageMonth]:
    """使った月ごとの合計。新しい順。"""
    month = USAGE_MONTH.label("month")
    stmt = select(month, *_totals()).group_by(month).order_by(month.desc()).limit(limit)
    return [AiUsageMonth.model_validate(row) for row in s.execute(stmt)]


def list_usage_by_user(s: Session, month: str) -> list[AiUsageByUser]:
    """month(日本時間の YYYY-MM)の利用者ごとの合計。費用の多い順。"""
    totals = _totals()
    stmt = (
        select(
            AiUsage.user_id,
            User.name.label("user_name"),
            func.count(AiUsage.id)
            .filter(AiUsage.kind == AiJobKind.GAME_COMMENT)
            .label("game_comments"),
            func.count(AiUsage.id)
            .filter(AiUsage.kind == AiJobKind.TODAY_MENU)
            .label("today_menus"),
            *totals,
        )
        .outerjoin(User, User.id == AiUsage.user_id)
        .where(USAGE_MONTH == month)
        .group_by(AiUsage.user_id, User.name)
        .order_by(func.coalesce(func.sum(AiUsage.cost_usd), 0).desc(), AiUsage.user_id)
    )
    return [AiUsageByUser.model_validate(row) for row in s.execute(stmt)]
