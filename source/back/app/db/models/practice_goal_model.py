from __future__ import annotations

from datetime import date
from typing import TYPE_CHECKING

from sqlalchemy import BigInteger, Date, ForeignKey, Integer, UniqueConstraint
from sqlalchemy.orm import Mapped, mapped_column, relationship

from app.db.base_class import Base, TimestampMixin

if TYPE_CHECKING:
    from app.db.models.system_model import User


class PracticeGoal(TimestampMixin, Base):
    """週の射数の目標。effective_from(月曜)の週から、次の行の週の前まで効く。

    目標を変えても、前の週を達成したかどうかが変わらないよう、変えた週ごとに行を分ける。
    """

    __tablename__ = "practice_goals"
    __table_args__ = (
        UniqueConstraint(
            "user_id",
            "effective_from",
            name="uq_practice_goals_user_id_effective_from",
        ),
    )

    # 索引は、user_id から始まる一意の制約のもので足りる
    user_id: Mapped[int] = mapped_column(BigInteger, ForeignKey("users.id", ondelete="CASCADE"))
    effective_from: Mapped[date] = mapped_column(Date)
    # null は、この週から目標をやめた
    weekly_arrows: Mapped[int | None] = mapped_column(Integer, default=None)

    user: Mapped[User] = relationship(lazy="noload")
