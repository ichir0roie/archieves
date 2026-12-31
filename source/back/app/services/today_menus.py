"""今日のメニュー。本人が画面から頼むと、直近の記録と日記から AI に書かせる。

worker との受け渡しは ai_jobs.py。どの関数もコミットは呼ぶ側がする。
"""

from dataclasses import dataclass
from datetime import date, datetime

from sqlalchemy.orm import Session

from app.core.ai_billing import AiFunding
from app.core.ai_jobs import (
    AUTO_COMMENT_AUTHOR,
    MAX_MENUS_PER_DAY,
    MENU_DIARIES_LIMIT,
    MENU_GAMES_LIMIT,
    UNFINISHED_STATUSES,
    AiJobKind,
    AiJobStatus,
)
from app.core.timezone import JST, jst_midnight
from app.crud import ai_job as ai_job_crud
from app.crud import diary as diary_crud
from app.crud import game as game_crud
from app.crud import today_menu as today_menu_crud
from app.db import AiJob, TodayMenu, User
from app.services.ai_access import charged_organization_id, read_allowance
from app.services.practice_goals import read_goal
from app.services.today_menu_material import build_material


@dataclass(frozen=True)
class TodayMenuState:
    """今日のメニューと、画面から頼んだ分の進み具合。"""

    menu_date: date
    menu: TodayMenu | None
    status: AiJobStatus | None
    can_request: bool
    needs_consent: bool
    funding: AiFunding | None
    free_remaining: int
    raises_to_usd: int | None
    limit_reached: bool


def _is_writable(menu: TodayMenu | None) -> bool:
    """こちらで書いてよいか。本人の AI が書いたメニューは上書きしない。"""
    return menu is None or menu.is_auto


def _has_records(s: Session, user: User) -> bool:
    return bool(
        game_crud.list_games(s, user.id, limit=1) or diary_crud.list_diaries(s, user.id, limit=1)
    )


def _has_quota(s: Session, user: User, now: datetime) -> bool:
    written = ai_job_crud.count_ai_jobs_since(
        s,
        user.id,
        AiJobKind.TODAY_MENU,
        jst_midnight(now),
    )
    return written < MAX_MENUS_PER_DAY


def read_state(s: Session, user: User, now: datetime) -> TodayMenuState:
    today = now.astimezone(JST).date()
    menu = today_menu_crud.get_today_menu(s, user.id, today)
    latest = ai_job_crud.get_latest_menu_job(s, user.id, today)
    status = None if latest is None else AiJobStatus(latest.status)
    allowance = read_allowance(s, user, now)
    is_writable = _is_writable(menu)
    return TodayMenuState(
        menu_date=today,
        menu=menu,
        status=status,
        can_request=(
            status not in UNFINISHED_STATUSES
            and is_writable
            and allowance.can_use
            and _has_records(s, user)
            and _has_quota(s, user, now)
        ),
        needs_consent=is_writable and not allowance.consented,
        funding=allowance.funding,
        free_remaining=allowance.free_remaining,
        raises_to_usd=allowance.raises_to_usd,
        limit_reached=is_writable and allowance.limit_reached,
    )


def request_menu(s: Session, user: User, now: datetime) -> bool:
    """本人が画面から頼む(書き直しを含む)。今は頼めなければ False。"""
    state = read_state(s, user, now)
    if not state.can_request or state.funding is None:
        return False
    ai_job_crud.add_pending_ai_job(
        s,
        user.id,
        now,
        funding=state.funding,
        organization_id=charged_organization_id(user, state.funding),
        menu_date=state.menu_date,
    )
    return True


def _writable_date(s: Session, job: AiJob) -> date | None:
    """積んだあとに、本人の AI が書いた日なら None。"""
    assert job.menu_date is not None  # 仕事の種類(AiJob.kind)で、メニューの仕事だけが来る
    menu = today_menu_crud.get_today_menu(s, job.user_id, job.menu_date)
    return job.menu_date if _is_writable(menu) else None


def build_job_material(s: Session, job: AiJob) -> str | None:
    """worker に渡す材料。もう書かなくてよければ None。"""
    menu_date = _writable_date(s, job)
    if menu_date is None:
        return None
    return build_material(
        menu_date,
        games=game_crud.list_game_sheets(
            s,
            job.user_id,
            until=menu_date,
            limit=MENU_GAMES_LIMIT,
        ),
        diaries=diary_crud.list_diaries(s, job.user_id, limit=MENU_DIARIES_LIMIT),
        goal=read_goal(s, job.user_id, menu_date),
    )


def save_written(s: Session, job: AiJob, body: str) -> bool:
    """書いたものを残す。もう要らなくなっていれば捨てて False。"""
    menu_date = _writable_date(s, job)
    if menu_date is None:
        return False
    today_menu_crud.save_today_menu(
        s,
        job.user_id,
        menu_date,
        body,
        AUTO_COMMENT_AUTHOR,
        is_auto=True,
    )
    return True
