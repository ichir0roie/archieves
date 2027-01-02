from datetime import date

from sqlalchemy import Date, cast, func, select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.db import End, Game, Point, PracticeGoal, Round


def list_practice_goals(s: Session, user_id: int) -> list[PracticeGoal]:
    """目標の移り変わり。古い週が先"""
    stmt = (
        select(PracticeGoal)
        .where(PracticeGoal.user_id == user_id)
        .order_by(PracticeGoal.effective_from)
    )
    return list(s.scalars(stmt))


def save_practice_goal(
    s: Session,
    user_id: int,
    effective_from: date,
    weekly_arrows: int | None,
) -> None:
    """effective_from の週からの目標を書く。同じ週にもう一度変えたら上書きする。"""
    stmt = insert(PracticeGoal).values(
        user_id=user_id,
        effective_from=effective_from,
        weekly_arrows=weekly_arrows,
    )
    s.execute(
        stmt.on_conflict_do_update(
            constraint="uq_practice_goals_user_id_effective_from",
            set_={"weekly_arrows": stmt.excluded.weekly_arrows},
        )
    )


def add_practice_goal(
    s: Session,
    user_id: int,
    effective_from: date,
    weekly_arrows: int | None,
) -> None:
    """effective_from の週の目標が無いときだけ足す。"""
    s.execute(
        insert(PracticeGoal)
        .values(
            user_id=user_id,
            effective_from=effective_from,
            weekly_arrows=weekly_arrows,
        )
        .on_conflict_do_nothing(constraint="uq_practice_goals_user_id_effective_from")
    )


def _my_points(user_id: int, start: date, end: date):
    """start〜end(両端を含む)の、消していないゲームの矢"""
    return (
        select(Point.id)
        .join(End, End.id == Point.end_id)
        .join(Round, Round.id == End.round_id)
        .join(Game, Game.id == Round.game_id)
        .where(
            Game.user_id == user_id,
            Game.deleted_at.is_(None),
            Round.deleted_at.is_(None),
            Point.recorded_at >= start,
            Point.recorded_at <= end,
        )
    )


def count_arrows(s: Session, user_id: int, start: date, end: date) -> int:
    points = _my_points(user_id, start, end).subquery()
    return s.scalar(select(func.count()).select_from(points)) or 0


def count_arrows_by_week(s: Session, user_id: int, start: date, end: date) -> dict[date, int]:
    """週の初め(月曜)ごとの射数。射っていない週は載らない"""
    # date_trunc の週は月曜から始まる
    week = cast(func.date_trunc("week", Point.recorded_at), Date)
    stmt = (
        _my_points(user_id, start, end)
        .with_only_columns(week, func.count(Point.id))
        .group_by(week)
    )
    return {week_start: count for week_start, count in s.execute(stmt)}
