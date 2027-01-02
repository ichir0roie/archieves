from sqlalchemy import select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.db import SightMark
from app.schemas.sight_mark import SightMarkWrite


def list_sight_marks(s: Session, user_id: int) -> list[SightMark]:
    """利用者の目盛り帳。弓・距離ごとに、新しい日が先"""
    stmt = (
        select(SightMark)
        .where(SightMark.user_id == user_id)
        .order_by(SightMark.bow_type, SightMark.distance_m, SightMark.recorded_on.desc())
    )
    return list(s.scalars(stmt))


def get_sight_mark(s: Session, sight_mark_id: int) -> SightMark | None:
    return s.get(SightMark, sight_mark_id)


def save_sight_mark(s: Session, user_id: int, mark_in: SightMarkWrite) -> SightMark:
    """弓・距離・日の行を書く。あれば値とメモを上書きする。"""
    stmt = insert(SightMark).values(user_id=user_id, **mark_in.model_dump())
    # 二つの画面から同時に書いても一意の制約に当たらないよう、db に任せて一度に書く
    stmt = stmt.on_conflict_do_update(
        constraint="uq_sight_marks_user_id_bow_type_distance_m_recorded_on",
        set_={"value": stmt.excluded.value, "note": stmt.excluded.note},
    ).returning(SightMark)
    return s.scalars(stmt, execution_options={"populate_existing": True}).one()


def add_sight_mark(s: Session, user_id: int, mark_in: SightMarkWrite) -> bool:
    """弓・距離・日の行が無いときだけ足す。足したら True。"""
    stmt = (
        insert(SightMark)
        .values(user_id=user_id, **mark_in.model_dump())
        .on_conflict_do_nothing(constraint="uq_sight_marks_user_id_bow_type_distance_m_recorded_on")
        .returning(SightMark.id)
    )
    return s.scalar(stmt) is not None


def delete_sight_mark(s: Session, mark: SightMark) -> None:
    s.delete(mark)
    s.flush()
