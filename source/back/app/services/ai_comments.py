"""終えたゲームと、本人が画面から頼んだゲームに、AI コメントを書かせる。

自動で書く条件は、無料の人と有料の人で分けない。分けると、有料にした人の方が使いにくくなる。
worker との受け渡しは ai_jobs.py。
どの関数もコミットは呼ぶ側がする。
"""

from dataclasses import dataclass
from datetime import datetime

from sqlalchemy.orm import Session

from app.core.ai_billing import AiFunding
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
from app.services.ai_access import charged_organization_id, read_allowance
from app.services.ai_comment_material import build_material


@dataclass(frozen=True)
class AiCommentState:
    """ゲームの画面に出す、AI コメントの進み具合。"""

    status: AiJobStatus | None
    can_request: bool
    funding: AiFunding | None
    free_remaining: int
    raises_to_usd: int | None
    limit_reached: bool


def _is_commentable(game: Game) -> bool:
    """こちらで書いてよいゲームか。本人の AI がトークンで書いたコメントは上書きしない。"""
    return any(end.points for round_ in game.rounds for end in round_.ends) and (
        game.ai_comment is None or game.ai_comment.is_auto
    )


def _has_quota(s: Session, user: User, now: datetime) -> bool:
    written = ai_job_crud.count_ai_jobs_since(
        s,
        user.id,
        AiJobKind.GAME_COMMENT,
        jst_midnight(now),
    )
    return written < MAX_JOBS_PER_DAY


def read_state(s: Session, user: User, game: Game, now: datetime) -> AiCommentState:
    latest = ai_job_crud.get_latest_ai_job(s, game.id)
    status = None if latest is None else AiJobStatus(latest.status)
    allowance = read_allowance(s, user, now)
    is_commentable = _is_commentable(game)
    return AiCommentState(
        status=status,
        can_request=(
            status not in UNFINISHED_STATUSES
            and is_commentable
            and allowance.can_use
            and _has_quota(s, user, now)
        ),
        funding=allowance.funding,
        free_remaining=allowance.free_remaining,
        raises_to_usd=allowance.raises_to_usd,
        limit_reached=is_commentable and allowance.limit_reached,
    )


def enqueue_on_finish(s: Session, user: User, game: Game, now: datetime) -> None:
    """ゲームを終えて保存したときに、仕事を積む。書かなくてよいときは何もしない。

    game は記録を丸ごと読み込んだもの。自動で書くのは、ゲームごとに一度だけ。
    点を直して保存し直すたびに書くと、知らないうちに今月の回数が減る。消したコメントも書き直さない。
    書き直しは本人が画面から頼む。
    """
    if game.ai_comment is not None:
        return
    latest = ai_job_crud.get_latest_ai_job(s, game.id)
    if latest is not None and latest.status != AiJobStatus.FAILED:
        return
    # 本人の月額が上がる一回は、額を見て頼んでもらう
    if read_allowance(s, user, now).raises_to_usd is not None:
        return
    request_comment(s, user, game, now)


def request_comment(s: Session, user: User, game: Game, now: datetime) -> bool:
    """AI コメントを頼む(書き直しを含む)。今は頼めなければ False。"""
    state = read_state(s, user, game, now)
    if not state.can_request or state.funding is None:
        return False
    ai_job_crud.add_pending_ai_job(
        s,
        user.id,
        now,
        funding=state.funding,
        organization_id=charged_organization_id(user, state.funding),
        game_id=game.id,
    )
    return True


def _commentable_game(s: Session, job: AiJob) -> Game | None:
    """積んだあとに、消した・別の AI が書いたゲームなら None。"""
    game = None if job.game_id is None else game_crud.get_game_sheet(s, job.game_id)
    if game is None or not _is_commentable(game):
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


def save_written(s: Session, job: AiJob, body: str) -> bool:
    """書いたものを残す。もう要らなくなっていれば捨てて False。"""
    game = _commentable_game(s, job)
    if game is None:
        return False
    comment_crud.save_game_ai_comment(s, game, body, AUTO_COMMENT_AUTHOR, is_auto=True)
    return True
