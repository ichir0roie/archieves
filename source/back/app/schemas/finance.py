from decimal import Decimal
from typing import Annotated

from pydantic import BaseModel, Field

from app.schemas.base import ResponseModel

MAX_TIP_USD = 100

Amount = Annotated[Decimal, Field(ge=0, max_digits=10, decimal_places=2)]


class MonthlyCostWrite(BaseModel):
    aws_usd: Amount
    fee_usd: Amount
    maintenance_usd: Amount


class MonthlyFinanceRead(ResponseModel):
    """一か月の収支(ドル)。"""

    # 日本時間の YYYY-MM
    month: str
    subscription_usd: float
    tip_usd: float
    ai_usd: float
    aws_usd: float
    fee_usd: float
    maintenance_usd: float
    # 入った額から出た額を引いたもの
    balance_usd: float


class TipWrite(BaseModel):
    amount_usd: int = Field(ge=1, le=MAX_TIP_USD)


class FinancesRead(ResponseModel):
    # 公開した月。新しい順
    months: list[MonthlyFinanceRead]
    # おひねりを受け付けている(BILLING_ENABLED)
    accepts_tips: bool
    # 本人が今月に足したおひねり
    my_tip_usd: int
