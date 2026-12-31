from pydantic import BaseModel

from app.schemas.ai_billing import AiBillingRead
from app.schemas.base import ResponseModel


class AiSettingRead(ResponseModel):
    """AI の利用(こちらの費用で Claude に書かせるもの)の、本人の状態。"""

    # 記録と日記を Anthropic に送ることに、本人が同意している
    consented: bool
    # 本人か所属の組織に、無料で開けてある。回数を数えない
    complimentary: bool
    # 無料枠。一か月の回数と、今月の残り
    free_limit: int
    free_remaining: int
    # 無料枠のあとは、所属の組織のサブスクで使える
    organization_subscribes: bool
    # 本人のサブスク
    billing: AiBillingRead


class AiSettingWrite(BaseModel):
    consented: bool
