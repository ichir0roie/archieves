"""ゲームを終えたら AI コメントを自動で書かせる。仕事を積み、worker に渡し、返ったものを書く。

どの関数もコミットは呼ぶ側がする。
"""

import logging
from dataclasses import dataclass
from datetime import datetime
from hashlib import sha256

from sqlalchemy.orm import Session

from app.core.ai_jobs import (
    AI_JOB_ERROR_MAX_LENGTH,
    AUTO_COMMENT_AUTHOR,
    HISTORY_LIMIT,
    LEASE,
    MAX_ATTEMPTS,
    MAX_JOBS_PER_DAY,
    RETRY_DELAY,
    AiJobStatus,
)
from app.core.timezone import JST
from app.crud import ai_job as ai_job_crud
from app.crud import comment as comment_crud
from app.crud import game as game_crud
from app.db import AiJob, Game, User
from app.services.ai_comment_material import build_material
from app.services.game_sheet import read_game_sheet

logger = logging.getLogger(__name__)

_UNFINISHED = {AiJobStatus.PENDING, AiJobStatus.RUNNING}


@dataclass(frozen=True)
class ClaimedJob:
    id: int
    material: str


@dataclass(frozen=True)
class AiCommentState:
    """ゲームの画面に出す、自動の AI コメントの進み具合。"""

    status: AiJobStatus | None
    can_request: bool


def _fingerprint(game: Game) -> str:
    sheet = read_game_sheet(game).model_dump_json(exclude={"ai_comment", "client_key"})
    return sha256(sheet.encode()).hexdigest()


def _is_commentable(user: User, game: Game) -> bool:
    """自動で書いてよいゲームか。本人が AI に頼んで書かせたコメントは上書きしない。"""
    return (
        user.ai_comment_enabled
        and any(end.points for round_ in game.rounds for end in round_.ends)
        and (game.ai_comment is None or game.ai_comment.is_auto)
    )


def _has_quota(s: Session, user: User, now: datetime) -> bool:
    midnight = now.astimezone(JST).replace(hour=0, minute=0, second=0, microsecond=0)
    return ai_job_crud.count_ai_jobs_since(s, user.id, midnight) < MAX_JOBS_PER_DAY


def enqueue_on_finish(s: Session, user: User, game: Game, now: datetime) -> None:
    """ゲームを終えたときに仕事を積む。書かなくてよいときは何もしない。

    game は記録を丸ごと読み込んだもの。
    """
    if not _is_commentable(user, game):
        return
    fingerprint = _fingerprint(game)
    latest = ai_job_crud.get_latest_ai_job(s, game.id)
    if latest is not None and latest.status != AiJobStatus.FAILED:
        # 書いたのに無いのは、本人が消したから。勝手に書き直さない
        deleted = latest.status == AiJobStatus.DONE and game.ai_comment is None
        if deleted or latest.fingerprint == fingerprint:
            return
        if latest.status == AiJobStatus.PENDING:
            # 材料は worker に渡すときに作るので、待っている仕事がそのまま新しい記録で書く
            latest.fingerprint = fingerprint
            s.flush()
            return
    if not _has_quota(s, user, now):
        logger.warning(f"user {user.id} の今日の AI コメントは上限に達した")
        return
    ai_job_crud.add_pending_ai_job(s, user.id, game.id, fingerprint, now)


def read_state(s: Session, user: User, game: Game, now: datetime) -> AiCommentState:
    latest = ai_job_crud.get_latest_ai_job(s, game.id)
    status = None if latest is None else AiJobStatus(latest.status)
    return AiCommentState(
        status=status,
        can_request=(
            status not in _UNFINISHED and _is_commentable(user, game) and _has_quota(s, user, now)
        ),
    )


def request_comment(s: Session, user: User, game: Game, now: datetime) -> bool:
    """本人が画面から頼む(書き直しを含む)。今は頼めなければ False。"""
    if not read_state(s, user, game, now).can_request:
        return False
    ai_job_crud.add_pending_ai_job(s, user.id, game.id, _fingerprint(game), now)
    return True


def _commentable_game(s: Session, job: AiJob) -> Game | None:
    """積んだあとに、消した・設定を切った・別の AI が書いたゲームなら None。"""
    game = game_crud.get_game_sheet(s, job.game_id)
    if game is None or not _is_commentable(s.get_one(User, job.user_id), game):
        return None
    return game


def claim_job(s: Session, now: datetime) -> ClaimedJob | None:
    """次の仕事を worker に渡す。無ければ None。"""
    while (job := ai_job_crud.next_available_ai_job(s, now)) is not None:
        if job.attempts >= MAX_ATTEMPTS:
            # 渡すたびに worker が返さずに落ちた
            job.status = AiJobStatus.FAILED
            job.error = "worker did not answer"
        elif (game := _commentable_game(s, job)) is None:
            job.status = AiJobStatus.DONE
        else:
            job.status = AiJobStatus.RUNNING
            job.attempts += 1
            job.available_at = now + LEASE
            s.flush()
            recent = game_crud.list_game_sheets(
                s,
                job.user_id,
                until=game.recorded_at,
                limit=HISTORY_LIMIT + 1,
            )
            history = [other for other in recent if other.id != game.id][:HISTORY_LIMIT]
            return ClaimedJob(id=job.id, material=build_material(game, history))
        s.flush()
    return None


def save_result(
    s: Session,
    job: AiJob,
    body: str,
    input_tokens: int,
    output_tokens: int,
) -> None:
    game = _commentable_game(s, job)
    if game is not None:
        comment_crud.save_game_ai_comment(s, game, body, AUTO_COMMENT_AUTHOR, is_auto=True)
    job.status = AiJobStatus.DONE
    job.error = None
    job.input_tokens = input_tokens
    job.output_tokens = output_tokens
    s.flush()


def save_failure(s: Session, job: AiJob, error: str, retryable: bool, now: datetime) -> None:
    """書けなかった。待てば直りそうなら後で試し、そうでなければ失敗にする(本人が画面から頼み直せる)。"""
    job.error = error[:AI_JOB_ERROR_MAX_LENGTH]
    # 書いている間に頼み直していれば、そちらに任せる(待っている仕事はゲームごとに一つ)
    if (
        retryable
        and job.attempts < MAX_ATTEMPTS
        and not ai_job_crud.has_pending_ai_job(s, job.game_id)
    ):
        job.status = AiJobStatus.PENDING
        job.available_at = now + RETRY_DELAY * job.attempts
    else:
        job.status = AiJobStatus.FAILED
    s.flush()
