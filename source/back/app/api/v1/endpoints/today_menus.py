from datetime import UTC, datetime

from fastapi import APIRouter, Depends, HTTPException, status
from sqlalchemy.orm import Session

from app.api import deps
from app.core.timezone import JST
from app.crud import today_menu as today_menu_crud
from app.db import AccessToken, User
from app.schemas.today_menu import TodayMenuRead, TodayMenuStateRead, TodayMenuWrite
from app.services import today_menus as today_menu_service

# 今日のメニュー(直近の記録と日記から AI が書く、目標と注意点)。今日は日本時間で決める
router = APIRouter()


@router.get("/today-menu", response_model=TodayMenuStateRead)
def get_today_menu(
    me: User = Depends(deps.get_reader),
    s: Session = Depends(deps.get_session),
) -> TodayMenuStateRead:
    """今日のメニュー。画面は、書いている間くり返し読む。"""
    state = today_menu_service.read_state(s, me, datetime.now(UTC))
    return TodayMenuStateRead.model_validate(state)


@router.put("/today-menu", response_model=TodayMenuRead)
def save_today_menu(
    menu_in: TodayMenuWrite,
    commenter: tuple[AccessToken, User] = Depends(deps.get_ai_commenter),
    s: Session = Depends(deps.get_session),
) -> TodayMenuRead:
    """AI(Claude Code など)が、本人のトークンで今日のメニューを書く。あれば上書きする。

    本人の AI が書くので、AI の利用(users.ai_comment_enabled)は問わない。
    """
    access_token, me = commenter
    result = today_menu_crud.save_today_menu(
        s,
        me.id,
        datetime.now(JST).date(),
        menu_in.body,
        access_token.name,
    )
    s.commit()
    return result


@router.post("/today-menu/request", response_model=TodayMenuStateRead)
def request_today_menu(
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> TodayMenuStateRead:
    """本人が画面から、今日のメニューを書かせる・書き直させる。"""
    now = datetime.now(UTC)
    if not today_menu_service.request_menu(s, me, now):
        raise HTTPException(status.HTTP_409_CONFLICT, "Today's menu cannot be requested now")
    result = TodayMenuStateRead.model_validate(today_menu_service.read_state(s, me, now))
    s.commit()
    return result
