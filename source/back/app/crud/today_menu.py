from datetime import date

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.db import TodayMenu


def get_today_menu(s: Session, user_id: int, menu_date: date) -> TodayMenu | None:
    return s.scalar(
        select(TodayMenu).where(
            TodayMenu.user_id == user_id,
            TodayMenu.menu_date == menu_date,
        )
    )


def list_past_menus(s: Session, user_id: int, before: date, limit: int) -> list[TodayMenu]:
    """before より前の日のメニュー。新しい順"""
    return list(
        s.scalars(
            select(TodayMenu)
            .where(
                TodayMenu.user_id == user_id,
                TodayMenu.menu_date < before,
            )
            .order_by(TodayMenu.menu_date.desc())
            .limit(limit)
        )
    )


def save_today_menu(
    s: Session,
    user_id: int,
    menu_date: date,
    body: str,
    author: str,
    *,
    is_auto: bool = False,
) -> TodayMenu:
    """その日のメニューを body にする(あれば上書き)。author は書いたトークンの名前。"""
    menu = get_today_menu(s, user_id, menu_date) or TodayMenu(
        user_id=user_id,
        menu_date=menu_date,
    )
    menu.body = body
    menu.author = author
    menu.is_auto = is_auto
    s.add(menu)
    s.flush()
    s.refresh(menu)
    return menu
