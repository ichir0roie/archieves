from pydantic import BaseModel, Field

from app.core.ai_billing import AiFunding
from app.core.ai_jobs import AiJobKind, AiJobStatus
from app.core.comments import MAX_AI_COMMENT_LENGTH
from app.schemas.ai_usage import ClaudeUsage
from app.schemas.base import ResponseModel


class AiCommentStateRead(ResponseModel):
    """画面から頼んだ AI コメントの進み具合。"""

    # いちばん新しい仕事。頼んだことが無ければ null
    status: AiJobStatus | None
    # 画面から頼める(書き直しを含む)。同意していない人・使える分や一日の上限に達した人・
    # 本人が別の AI に書かせたゲームでは false
    can_request: bool
    # 次に頼んだときの費用を、何でまかなうか。使い切っていれば null
    funding: AiFunding | None
    # 今月の無料枠の残り
    free_remaining: int
    # 次の一回で本人の月額が上がるなら、上がったあとの額(ドル)
    raises_to_usd: int | None
    # 同意しているが、無料枠も、サブスクで使える分も使い切った
    limit_reached: bool


class ClaimedAiJobRead(ResponseModel):
    id: int
    kind: AiJobKind
    # プロンプトに渡す記録(services/ai_comment_material.py・today_menu_material.py)
    material: str


class AiJobResult(BaseModel):
    body: str = Field(min_length=1, max_length=MAX_AI_COMMENT_LENGTH)
    # 動かした順。断られて別のモデルが書いたときは二つ以上になる
    usages: list[ClaudeUsage] = Field(min_length=1)


class AiJobFailure(BaseModel):
    error: str
    retryable: bool
    # 応答を捨てた・断られたときも費用はかかる。応答が無ければ空
    usages: list[ClaudeUsage] = []
