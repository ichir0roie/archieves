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
    # 頼んだ時のゲームの記録の sha256。同じ中身で終了し直しても、もう一度は書かせない。
    # メニューは本人が頼んだときだけ書くので、持たない
    fingerprint: Mapped[str | None] = mapped_column(String(64), default=None)
    status: Mapped[str] = mapped_column(
        String(AI_JOB_STATUS_MAX_LENGTH), default=AiJobStatus.PENDING
    )
    attempts: Mapped[int] = mapped_column(Integer, default=0)
    # この時刻を過ぎたら worker に渡してよい。待っている仕事は試す時刻、渡した仕事は持ち時間の終わり
    available_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))
    error: Mapped[str | None] = mapped_column(String(AI_JOB_ERROR_MAX_LENGTH), default=None)
    # Claude API が使ったトークンの数。費用を後から数える
    input_tokens: Mapped[int | None] = mapped_column(Integer, default=None)
    output_tokens: Mapped[int | None] = mapped_column(Integer, default=None)

    @property
    def kind(self) -> AiJobKind:
        return AiJobKind.TODAY_MENU if self.game_id is None else AiJobKind.GAME_COMMENT
