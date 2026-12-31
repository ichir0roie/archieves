from datetime import datetime

from sqlalchemy import func, select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.core.ai_jobs import AiJobStatus
from app.db import AiJob


def get_ai_job(s: Session, job_id: int) -> AiJob | None:
    return s.get(AiJob, job_id)


def get_latest_ai_job(s: Session, game_id: int) -> AiJob | None:
    return s.scalar(
        select(AiJob).where(AiJob.game_id == game_id).order_by(AiJob.id.desc()).limit(1)
    )


def has_pending_ai_job(s: Session, game_id: int) -> bool:
    return (
        s.scalar(
            select(AiJob.id).where(AiJob.game_id == game_id, AiJob.status == AiJobStatus.PENDING)
        )
        is not None
    )


def count_ai_jobs_since(s: Session, user_id: int, since: datetime) -> int:
    stmt = select(func.count(AiJob.id)).where(
        AiJob.user_id == user_id,
        AiJob.created_at >= since,
    )
    return s.scalar(stmt) or 0


def add_pending_ai_job(
    s: Session,
    user_id: int,
    game_id: int,
    fingerprint: str,
    now: datetime,
) -> None:
    """待っている仕事を足す。同時に来たもう一つの要求が先に足していれば、何もしない。"""
    stmt = insert(AiJob).values(
        user_id=user_id,
        game_id=game_id,
        fingerprint=fingerprint,
        status=AiJobStatus.PENDING,
        attempts=0,
        available_at=now,
    )
    s.execute(
        stmt.on_conflict_do_nothing(
            index_elements=["game_id"],
            index_where=AiJob.status == AiJobStatus.PENDING.value,
        )
    )


def next_available_ai_job(s: Session, now: datetime) -> AiJob | None:
    """渡してよい仕事の、いちばん古いもの。ほかの worker が掴んでいるものは飛ばす。"""
    return s.scalar(
        select(AiJob)
        .where(
            AiJob.status.in_([AiJobStatus.PENDING, AiJobStatus.RUNNING]),
            AiJob.available_at <= now,
        )
        .order_by(AiJob.id)
        .limit(1)
        .with_for_update(skip_locked=True)
    )
