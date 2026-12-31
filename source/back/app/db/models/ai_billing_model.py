from datetime import datetime

from sqlalchemy import (
    BigInteger,
    CheckConstraint,
    DateTime,
    ForeignKey,
    Integer,
    String,
    UniqueConstraint,
)
from sqlalchemy.orm import Mapped, mapped_column

from app.db.base_class import Base, TimestampMixin

MONTH_LENGTH = len("2026-01")


class AiSubscription(TimestampMixin, Base):
    """AI の利用のサブスク。払うのは本人(user_id)か組織(organization_id)で、どちらにも一つまで。

    解約した月の終わりまで使える。申し込み直すと同じ行を使う(払う額は ai_invoices に残る)。
    """

    __tablename__ = "ai_subscriptions"
    __table_args__ = (
        CheckConstraint(
            "(user_id IS NULL) <> (organization_id IS NULL)",
            name="ck_ai_subscriptions_user_id_or_organization_id",
        ),
    )

    user_id: Mapped[int | None] = mapped_column(
        BigInteger, ForeignKey("users.id", ondelete="CASCADE"), unique=True, default=None
    )
    organization_id: Mapped[int | None] = mapped_column(
        BigInteger, ForeignKey("organizations.id", ondelete="CASCADE"), unique=True, default=None
    )
    # 月額をこれより上げない(core/ai_billing.py の PRICE_TIERS)。組織なら一人あたり
    max_usd: Mapped[int] = mapped_column(Integer)
    started_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))
    canceled_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), default=None)
    # ここまでの月(日本時間の YYYY-MM)は請求を締めた
    closed_month: Mapped[str | None] = mapped_column(String(MONTH_LENGTH), default=None)


class AiInvoice(TimestampMixin, Base):
    """締めた月の請求。額が決まった記録なので書き換えず、アカウントや組織を消しても残す。"""

    __tablename__ = "ai_invoices"
    __table_args__ = (
        UniqueConstraint("user_id", "month"),
        UniqueConstraint("organization_id", "month"),
    )

    # 日本時間の YYYY-MM
    month: Mapped[str] = mapped_column(String(MONTH_LENGTH), index=True)
    user_id: Mapped[int | None] = mapped_column(
        BigInteger, ForeignKey("users.id", ondelete="SET NULL"), default=None
    )
    organization_id: Mapped[int | None] = mapped_column(
        BigInteger, ForeignKey("organizations.id", ondelete="SET NULL"), default=None
    )
    # 使った人の数。本人が払うなら 1
    user_count: Mapped[int] = mapped_column(Integer)
    # 使った回数。無料枠の分も含む
    uses: Mapped[int] = mapped_column(Integer)
    total_usd: Mapped[int] = mapped_column(Integer)
