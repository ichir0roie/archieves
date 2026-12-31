from pydantic import BaseModel, Field

from app.core.ai_prices import MODEL_NAME_MAX_LENGTH
from app.schemas.ai_billing import AdminAiInvoiceRead
from app.schemas.base import ResponseModel


class ClaudeUsage(BaseModel):
    """モデルを一回動かして使ったトークンの数。"""

    model: str = Field(min_length=1, max_length=MODEL_NAME_MAX_LENGTH)
    input_tokens: int = Field(ge=0)
    cache_write_tokens: int = Field(default=0, ge=0)
    cache_read_tokens: int = Field(default=0, ge=0)
    output_tokens: int = Field(ge=0)


class AiUsageTotals(ResponseModel):
    # モデルを動かした回数。断られて別のモデルが書き直した仕事は 2 回になる
    calls: int
    failed_calls: int
    # 単価が分からず、cost_usd に入っていない回数
    unpriced_calls: int
    input_tokens: int
    output_tokens: int
    cost_usd: float


class AiUsageMonth(AiUsageTotals):
    # 日本時間の YYYY-MM
    month: str


class AiUsageByUser(AiUsageTotals):
    # アカウントを消した人の分は、まとめて null
    user_id: int | None
    user_name: str | None
    game_comments: int
    today_menus: int


class AiUsageReport(ResponseModel):
    """Claude API の費用。月ごとの合計(新しい順)と、month の利用者ごとの内訳(多い順)。"""

    month: str
    months: list[AiUsageMonth]
    users: list[AiUsageByUser]
    # month を締めた請求。今月の分はまだ無い
    invoices: list[AdminAiInvoiceRead]
