from decimal import Decimal

from sqlalchemy import BigInteger, ForeignKey, Integer, Numeric, String
from sqlalchemy.orm import Mapped, mapped_column

from app.db.base_class import Base, TimestampMixin
from app.db.models.ai_billing_model import MONTH_LENGTH


class MonthlyCost(TimestampMixin, Base):
    """管理者が入れる、月の運営の費用(ドル)。行のある月だけ、収支を利用者に公開する。

    AI の費用と、サブスク・おひねりの額は、ほかの表から数える(services/finances.py)。
    """

    __tablename__ = "monthly_costs"

    # 日本時間の YYYY-MM
    month: Mapped[str] = mapped_column(String(MONTH_LENGTH), unique=True)
    aws_usd: Mapped[Decimal] = mapped_column(Numeric(10, 2))
    # 決済の手数料
    fee_usd: Mapped[Decimal] = mapped_column(Numeric(10, 2))
    maintenance_usd: Mapped[Decimal] = mapped_column(Numeric(10, 2))


class Tip(TimestampMixin, Base):
    """利用者が任意で足すおひねり。払っても使えるものは変わらない。アカウントを消しても残す。"""

    __tablename__ = "tips"

    user_id: Mapped[int | None] = mapped_column(
        BigInteger, ForeignKey("users.id", ondelete="SET NULL"), index=True, default=None
    )
    # 足した月(日本時間の YYYY-MM)
    month: Mapped[str] = mapped_column(String(MONTH_LENGTH), index=True)
    amount_usd: Mapped[int] = mapped_column(Integer)
