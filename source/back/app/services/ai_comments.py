"""ゲームを終えたら AI コメントを自動で書かせる。worker との受け渡しは ai_jobs.py。

どの関数もコミットは呼ぶ側がする。
"""

import logging
from dataclasses import dataclass
from datetime import datetime
from hashlib import sha256

from sqlalchemy.orm import Session

from app.core.ai_jobs import (
    AUTO_COMMENT_AUTHOR,
    HISTORY_LIMIT,
    MAX_JOBS_PER_DAY,
    UNFINISHED_STATUSES,
    AiJobKind,
    AiJobStatus,
)
from app.core.timezone import jst_midnight
from app.crud import ai_job as ai_job_crud
from app.crud import comment as comment_crud
from app.crud import game as game_crud
from app.db import AiJob, Game, User
from app.services.ai_access import can_use_ai
from app.services.ai_comment_material import build_material
from app.services.game_sheet import read_game_sheet

logger = logging.getLogger(__name__)


@dataclass(frozen=True)
class AiCommentState:
    """ゲームの画面に出す、自動の AI コメントの進み具合。"""

    status: AiJobStatus | None
    can_request: bool


def _fingerprint(game: Game) -> str:
    sheet = read_game_sheet(game).model_dump_json(exclude={"ai_comment", "client_key"})
    return sha256(sheet.encode()).hexdigest()


def _is_commentable(s: Session, user: User, game: Game) -> bool:
    """自動で書いてよいゲームか。本人が AI に頼んで書かせたコメントは上書きしない。"""
    return (
        any(end.points for round_ in game.rounds for end in round_.ends)
        and (game.ai_comment is None or game.ai_comment.is_auto)
        and can_use_ai(s, user)
    )


def _has_quota(s: Session, user: User, now: datetime) -> bool:
    written = ai_job_crud.count_ai_jobs_since(
        s,
        user.id,
        AiJobKind.GAME_COMMENT,
        jst_midnight(now),
    )
    return written < MAX_JOBS_PER_DAY


def enqueue_on_finish(s: Session, user: User, game: Game, now: datetime) -> None:
    """ゲームを終えたときに仕事を積む。書かなくてよいときは何もしない。

    game は記録を丸ごと読み込んだもの。
    """
    if not _is_commentable(s, user, game):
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
    ai_job_crud.add_pending_ai_job(
        s,
        user.id,
        now,
        game_id=game.id,
        fingerprint=fingerprint,
    )


def read_state(s: Session, user: User, game: Game, now: datetime) -> AiCommentState:
    latest = ai_job_crud.get_latest_ai_job(s, game.id)
    status = None if latest is None else AiJobStatus(latest.status)
    return AiCommentState(
        status=status,
        can_request=(
            status not in UNFINISHED_STATUSES
            and _is_commentable(s, user, game)
            and _has_quota(s, user, now)
        ),
    )


def request_comment(s: Session, user: User, game: Game, now: datetime) -> bool:
    """本人が画面から頼む(書き直しを含む)。今は頼めなければ False。"""
    if not read_state(s, user, game, now).can_request:
        return False
    ai_job_crud.add_pending_ai_job(
        s,
        user.id,
        now,
        game_id=game.id,
        fingerprint=_fingerprint(game),
    )
    return True


def _commentable_game(s: Session, job: AiJob) -> Game | None:
    """積んだあとに、消した・設定を切った・別の AI が書いたゲームなら None。"""
    game = None if job.game_id is None else game_crud.get_game_sheet(s, job.game_id)
    if game is None or not _is_commentable(s, s.get_one(User, job.user_id), game):
        return None
    return game


def build_job_material(s: Session, job: AiJob) -> str | None:
    """worker に渡す材料。もう書かなくてよければ None。"""
    game = _commentable_game(s, job)
    if game is None:
        return None
    recent = game_crud.list_game_sheets(
        s,
        job.user_id,
        until=game.recorded_at,
        limit=HISTORY_LIMIT + 1,
    )
    history = [other for other in recent if other.id != game.id][:HISTORY_LIMIT]
    return build_material(game, history)


def save_written(s: Session, job: AiJob, body: str) -> None:
    game = _commentable_game(s, job)
    if game is not None:
        comment_crud.save_game_ai_comment(s, game, body, AUTO_COMMENT_AUTHOR, is_auto=True)
