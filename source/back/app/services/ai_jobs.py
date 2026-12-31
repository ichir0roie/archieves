"""AI に書かせる仕事(ai_jobs)を worker に渡し、返ったものを書く。

積むのと、何を渡すか・どこに書くかは、ai_comments.py(ゲームの AI コメント)と
today_menus.py(今日のメニュー)が決める。どの関数もコミットは呼ぶ側がする。
"""

from dataclasses import dataclass
from datetime import datetime

from sqlalchemy.orm import Session

from app.core.ai_jobs import (
    AI_JOB_ERROR_MAX_LENGTH,
    LEASE,
    MAX_ATTEMPTS,
    RETRY_DELAY,
    AiJobKind,
    AiJobStatus,
)
from app.crud import ai_job as ai_job_crud
from app.db import AiJob, User
from app.services import ai_comments, today_menus
from app.services.ai_access import charged_organization_id, read_allowance


@dataclass(frozen=True)
class ClaimedJob:
    id: int
    kind: AiJobKind
    material: str


_WRITERS = {
    AiJobKind.GAME_COMMENT: ai_comments,
    AiJobKind.TODAY_MENU: today_menus,
}


def _fund(s: Session, job: AiJob, now: datetime) -> bool:
    """費用を何でまかなうかを、渡す時の状態で決め直す。

    待つ間に同意を取り消した・使い切ったら False。
    """
    user = s.get_one(User, job.user_id)
    allowance = read_allowance(s, user, now, job=job)
    if not allowance.consented or allowance.funding is None:
        return False
    job.funding = allowance.funding
    job.organization_id = charged_organization_id(user, allowance.funding)
    return True


def claim_job(s: Session, now: datetime) -> ClaimedJob | None:
    """次の仕事を worker に渡す。無ければ None。"""
    while (job := ai_job_crud.next_available_ai_job(s, now)) is not None:
        if job.attempts >= MAX_ATTEMPTS:
            # 渡すたびに worker が返さずに落ちた
            job.status = AiJobStatus.FAILED
            job.error = "worker did not answer"
        elif (
            not _fund(s, job, now)
            or (material := _WRITERS[job.kind].build_job_material(s, job)) is None
        ):
            job.status = AiJobStatus.DONE
        else:
            job.status = AiJobStatus.RUNNING
            job.attempts += 1
            job.available_at = now + LEASE
            s.flush()
            return ClaimedJob(
                id=job.id,
                kind=job.kind,
                material=material,
            )
        s.flush()
    return None


def save_result(
    s: Session,
    job: AiJob,
    body: str,
) -> bool:
    """書いたものを残す。書いている間に同意を取り消した・本人の AI が書いたなら、捨てて False。"""
    user = s.get_one(User, job.user_id)
    is_used = user.ai_consented_at is not None and _WRITERS[job.kind].save_written(s, job, body)
    job.status = AiJobStatus.DONE
    job.error = None
    s.flush()
    return is_used


def save_failure(s: Session, job: AiJob, error: str, retryable: bool, now: datetime) -> None:
    """書けなかった。待てば直りそうなら後で試し、そうでなければ失敗にする(本人が画面から頼み直せる)。"""
    job.error = error[:AI_JOB_ERROR_MAX_LENGTH]
    # 書いている間に頼み直していれば、そちらに任せる(待っている仕事は、同じ相手に一つ)
    if retryable and job.attempts < MAX_ATTEMPTS and not ai_job_crud.has_pending_ai_job(s, job):
        job.status = AiJobStatus.PENDING
        job.available_at = now + RETRY_DELAY * job.attempts
    else:
        job.status = AiJobStatus.FAILED
    s.flush()
