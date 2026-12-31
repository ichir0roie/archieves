from datetime import date, datetime

from sqlalchemy import (
    BigInteger,
    CheckConstraint,
    Date,
    DateTime,
    ForeignKey,
    Index,
    Integer,
    String,
    text,
)
from sqlalchemy.orm import Mapped, mapped_column

from app.core.ai_billing import AI_FUNDING_MAX_LENGTH, AiFunding
from app.core.ai_jobs import (
    AI_JOB_ERROR_MAX_LENGTH,
    AI_JOB_STATUS_MAX_LENGTH,
    AiJobKind,
    AiJobStatus,
)
from app.db.base_class import Base, TimestampMixin


class AiJob(TimestampMixin, Base):
    """AI に書かせる仕事。ゲームの AI コメント(game_id)か、その日のメニュー(menu_date)。

    頼むたびに一行足し、書けたあとも残す(一日の数を数える)。
    使ったトークンと費用は ai_usages に残す。

    API の Lambda は NAT の無い VPC の中にいて Claude を呼べないので、ここに積み、VPC の外の
    Lambda(app/ai_worker.py)が受け取って書く。
    """

    __tablename__ = "ai_jobs"
    __table_args__ = (
        # 続けて頼んでも、待っている仕事はゲームごとに一つにする
        Index(
            "uq_ai_jobs_pending_game_id",
            "game_id",
            unique=True,
            postgresql_where=text("status = 'pending'"),
        ),
        Index(
            "uq_ai_jobs_pending_user_id_menu_date",
            "user_id",
            "menu_date",
            unique=True,
            postgresql_where=text("status = 'pending' AND menu_date IS NOT NULL"),
        ),
        CheckConstraint(
            "(game_id IS NULL) <> (menu_date IS NULL)",
            name="ck_ai_jobs_game_id_or_menu_date",
        ),
    )

    user_id: Mapped[int] = mapped_column(
        BigInteger, ForeignKey("users.id", ondelete="CASCADE"), index=True
    )
    game_id: Mapped[int | None] = mapped_column(
        BigInteger, ForeignKey("games.id", ondelete="CASCADE"), index=True, default=None
    )
    # 日本時間の日付
    menu_date: Mapped[date | None] = mapped_column(Date, default=None)
    status: Mapped[str] = mapped_column(
        String(AI_JOB_STATUS_MAX_LENGTH), default=AiJobStatus.PENDING
    )
    attempts: Mapped[int] = mapped_column(Integer, default=0)
    # この時刻を過ぎたら worker に渡してよい。待っている仕事は試す時刻、渡した仕事は持ち時間の終わり
    available_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))
    error: Mapped[str | None] = mapped_column(String(AI_JOB_ERROR_MAX_LENGTH), default=None)

    # 費用を何でまかなうか。積むときに決め、worker に渡すときに決め直す
    funding: Mapped[str] = mapped_column(
        String(AI_FUNDING_MAX_LENGTH), default=AiFunding.COMPLIMENTARY
    )
    # organization のときの、払う組織
    organization_id: Mapped[int | None] = mapped_column(
        BigInteger, ForeignKey("organizations.id", ondelete="SET NULL"), default=None
    )

    @property
    def kind(self) -> AiJobKind:
        return AiJobKind.TODAY_MENU if self.game_id is None else AiJobKind.GAME_COMMENT
