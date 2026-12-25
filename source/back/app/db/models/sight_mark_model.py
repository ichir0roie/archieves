from __future__ import annotations

from datetime import date
from typing import TYPE_CHECKING

from sqlalchemy import BigInteger, Date, ForeignKey, Integer, String, UniqueConstraint
from sqlalchemy.orm import Mapped, mapped_column, relationship

from app.core.bow_types import BOW_TYPE_MAX_LENGTH
from app.core.sight_marks import SIGHT_MARK_NOTE_MAX_LENGTH, SIGHT_MARK_VALUE_MAX_LENGTH
from app.db.base_class import Base, TimestampMixin

if TYPE_CHECKING:
    from app.db.models.system_model import User


class SightMark(TimestampMixin, Base):
    """照準の目盛り帳の一行。弓の種類と距離ごとの、その日の狙いの合わせ方。

    ゲームとは結び付けない(ゲームやエンドのたびに書くのは手間なので、変えたときだけ書く)。
    同じ日に書き直したら上書きし、日が違えば行を分けて、前の値を残す。
    """

    __tablename__ = "sight_marks"
    __table_args__ = (
        UniqueConstraint(
            "user_id",
            "bow_type",
            "distance_m",
            "recorded_on",
            name="uq_sight_marks_user_id_bow_type_distance_m_recorded_on",
        ),
    )

    # 索引は、user_id から始まる一意の制約のもので足りる
    user_id: Mapped[int] = mapped_column(BigInteger, ForeignKey("users.id", ondelete="CASCADE"))
    # BowType の値、またはプリセット以外の自由入力の名前(games.bow_type と同じ)
    bow_type: Mapped[str] = mapped_column(String(BOW_TYPE_MAX_LENGTH))
    distance_m: Mapped[int] = mapped_column(Integer)
    # サイトの目盛り。ベアボウなら弦を取る位置
    value: Mapped[str] = mapped_column(String(SIGHT_MARK_VALUE_MAX_LENGTH))
    note: Mapped[str | None] = mapped_column(String(SIGHT_MARK_NOTE_MAX_LENGTH), default=None)
    recorded_on: Mapped[date] = mapped_column(Date)

    user: Mapped[User] = relationship(lazy="noload")
