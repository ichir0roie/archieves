from pydantic import BaseModel, Field

from app.core.ai_billing import (
    FREE_USES_PER_MONTH,
    MAX_MONTHLY_USD,
    MIN_MONTHLY_USD,
    PRICE_TIERS,
)
from app.core.ai_jobs import MAX_JOBS_PER_DAY, MAX_MENUS_PER_DAY
from app.schemas.base import ResponseModel


class AiSubscriptionWrite(BaseModel):
    """申し込む・上限を変える・解約を取り消す。"""

    # 月額がこれを超えないようにする。組織なら一人あたり
    max_usd: int = Field(ge=MIN_MONTHLY_USD, le=MAX_MONTHLY_USD)


class AiPriceTierRead(ResponseModel):
    # この回数まで(無料枠の分も含む)。最後の段は null
    max_uses: int | None
    monthly_usd: int


class AiPriceRead(ResponseModel):
    """料金。額はドル。"""

    free_uses: int = FREE_USES_PER_MONTH
    tiers: list[AiPriceTierRead] = [AiPriceTierRead.model_validate(tier) for tier in PRICE_TIERS]
    max_comments_per_day: int = MAX_JOBS_PER_DAY
    max_menus_per_day: int = MAX_MENUS_PER_DAY


class AiPlanRead(ResponseModel):
    """今月のサブスク。額はドル。"""

    # 日本時間の YYYY-MM
    month: str
    # 本人が払うなら 1、組織なら今月使った人の数
    user_count: int
    # 今月の回数。無料枠の分も含む
    uses: int
    max_usd: int
    # 今のところの、今月の請求
    total_usd: int
    # 解約したので、今月の終わりまで
    is_ending: bool


class AiInvoiceRead(ResponseModel):
    month: str
    user_count: int
    uses: int
    total_usd: int


class AiBillingRead(ResponseModel):
    # この人が申し込める・上限を変えられる
    accepts_subscription: bool
    price: AiPriceRead
    # 申し込んでいなければ null
    plan: AiPlanRead | None
    # 締めた月の請求。新しい順
    invoices: list[AiInvoiceRead]


class AdminAiInvoiceRead(AiInvoiceRead):
    # アカウント・組織を消したあとは、どちらも null
    user_name: str | None
    organization_name: str | None
