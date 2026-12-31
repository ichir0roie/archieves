"""AI コメント・今日のメニューを書く Lambda(app/ai_worker.py)だけが呼ぶ口。

worker は VPC の外にいて db に届かないので、仕事の受け取りと書き込みをここでする。
画面からも利用者のトークンからも通さない(deps.require_worker)。
"""

from datetime import UTC, datetime

from fastapi import APIRouter, Depends, HTTPException, status
from sqlalchemy.orm import Session

from app.api import deps
from app.core.ai_jobs import AiJobStatus
from app.crud import ai_job as ai_job_crud
from app.crud import ai_usage as ai_usage_crud
from app.db import AiJob
from app.schemas.ai_job import AiJobFailure, AiJobResult, ClaimedAiJobRead
from app.schemas.ai_usage import ClaudeUsage
from app.services import ai_jobs as ai_job_service

router = APIRouter(
    dependencies=[Depends(deps.require_worker)],
    # 画面も利用者の AI も使わないので、フロントの型と案内に載せない
    include_in_schema=False,
)


def _answered_job(
    s: Session,
    job_id: int,
    usages: list[ClaudeUsage],
    *,
    succeeded: bool,
) -> AiJob:
    """worker が返した仕事。使った分は、返った中身を使わないときも残す。"""
    job = deps.get_or_404(ai_job_crud.get_ai_job, s, job_id, detail="AI job not found")
    is_running = job.status == AiJobStatus.RUNNING
    ai_usage_crud.add_ai_usages(
        s,
        job.user_id,
        job.kind,
        usages,
        succeeded=succeeded and is_running,
    )
    if not is_running:
        s.commit()
        # 持ち時間を過ぎて渡し直した仕事に、前の worker が遅れて返した
        raise HTTPException(status.HTTP_409_CONFLICT, "AI job is not running")
    return job


@router.post("/ai-jobs/claim", response_model=ClaimedAiJobRead | None)
def claim_ai_job(s: Session = Depends(deps.get_session)) -> ClaimedAiJobRead | None:
    job = ai_job_service.claim_job(s, datetime.now(UTC))
    s.commit()
    return None if job is None else ClaimedAiJobRead.model_validate(job)


@router.post("/ai-jobs/{job_id}/result", status_code=204)
def save_ai_job_result(
    job_id: int,
    result: AiJobResult,
    s: Session = Depends(deps.get_session),
) -> None:
    ai_job_service.save_result(
        s,
        _answered_job(s, job_id, result.usages, succeeded=True),
        result.body,
    )
    s.commit()


@router.post("/ai-jobs/{job_id}/failure", status_code=204)
def save_ai_job_failure(
    job_id: int,
    failure: AiJobFailure,
    s: Session = Depends(deps.get_session),
) -> None:
    ai_job_service.save_failure(
        s,
        _answered_job(s, job_id, failure.usages, succeeded=False),
        failure.error,
        failure.retryable,
        datetime.now(UTC),
    )
    s.commit()
