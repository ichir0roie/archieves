from datetime import date, datetime

from sqlalchemy import ColumnElement, and_, func, select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.core.ai_billing import AiFunding
from app.core.ai_jobs import AiJobKind, AiJobStatus
from app.db import AiJob


def get_ai_job(s: Session, job_id: int) -> AiJob | None:
    return s.get(AiJob, job_id)


def get_latest_ai_job(s: Session, game_id: int) -> AiJob | None:
    return s.scalar(
        select(AiJob).where(AiJob.game_id == game_id).order_by(AiJob.id.desc()).limit(1)
    )


def get_latest_menu_job(s: Session, user_id: int, menu_date: date) -> AiJob | None:
    return s.scalar(
        select(AiJob)
        .where(AiJob.user_id == user_id, AiJob.menu_date == menu_date)
        .order_by(AiJob.id.desc())
        .limit(1)
    )


def _same_target(job: AiJob) -> ColumnElement[bool]:
    if job.game_id is not None:
        return AiJob.game_id == job.game_id
    return and_(AiJob.user_id == job.user_id, AiJob.menu_date == job.menu_date)


def has_pending_ai_job(s: Session, job: AiJob) -> bool:
    """job と同じゲーム・同じ日のメニューの、待っている仕事があるか。"""
    return (
        s.scalar(select(AiJob.id).where(_same_target(job), AiJob.status == AiJobStatus.PENDING))
        is not None
    )


def count_ai_jobs_since(s: Session, user_id: int, kind: AiJobKind, since: datetime) -> int:
    target = AiJob.game_id if kind == AiJobKind.GAME_COMMENT else AiJob.menu_date
    stmt = select(func.count(AiJob.id)).where(
        AiJob.user_id == user_id,
        target.is_not(None),
        AiJob.created_at >= since,
    )
    return s.scalar(stmt) or 0


def add_pending_ai_job(
    s: Session,
    user_id: int,
    now: datetime,
    *,
    funding: AiFunding,
    organization_id: int | None,
    game_id: int | None = None,
    menu_date: date | None = None,
) -> None:
    """待っている仕事を足す。game_id か menu_date のどちらか一つを渡す。

    同時に来たもう一つの要求が先に足していれば、何もしない。
    """
    stmt = insert(AiJob).values(
        user_id=user_id,
        game_id=game_id,
        menu_date=menu_date,
        status=AiJobStatus.PENDING,
        attempts=0,
        funding=funding,
        organization_id=organization_id,
        available_at=now,
    )
    s.execute(stmt.on_conflict_do_nothing())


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
