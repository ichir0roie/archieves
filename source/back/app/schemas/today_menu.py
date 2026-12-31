from datetime import date, datetime

from pydantic import BaseModel, Field

from app.core.ai_billing import AiFunding
from app.core.ai_jobs import AiJobStatus
from app.core.comments import MAX_AI_COMMENT_LENGTH
from app.schemas.base import ResponseModel


class TodayMenuWrite(BaseModel):
    body: str = Field(min_length=1, max_length=MAX_AI_COMMENT_LENGTH)


class TodayMenuRead(ResponseModel):
    """AI が書いた、その日の練習の目標・注意点。author は書いたトークンの名前。"""

    menu_date: date
    body: str
    author: str
    updated_at: datetime


class TodayMenuStateRead(ResponseModel):
    """今日のメニューと、画面から頼んだ分の進み具合。"""

    # 今日(日本時間)
    menu_date: date
    # まだ書いていなければ null
    menu: TodayMenuRead | None
    # 今日の分の、いちばん新しい仕事。画面から頼んだことが無ければ null
    status: AiJobStatus | None
    # 画面から頼める(書き直しを含む)。AI の利用に同意していない人・記録も日記も無い人・
    # 使える分や一日の上限に達した人・本人の AI が書いた日では false
    can_request: bool
    # 書かせるには、本人の同意が要る(PUT /users/me/ai で同意する)
    needs_consent: bool
    # 次に頼んだときの費用を、何でまかなうか。使い切っていれば null
    funding: AiFunding | None
    # 今月の無料枠の残り
    free_remaining: int
    # 次の一回で本人の月額が上がるなら、上がったあとの額(ドル)
    raises_to_usd: int | None
    # 同意しているが、無料枠も、サブスクで使える分も使い切った
    limit_reached: bool
