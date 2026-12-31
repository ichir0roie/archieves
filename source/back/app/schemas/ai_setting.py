from pydantic import BaseModel

from app.schemas.base import ResponseModel


class AiSettingRead(ResponseModel):
    """AI の利用(こちらの費用で Claude に書かせるもの)の、本人の状態。"""

    # 使える権利がある(本人か、所属の組織に開けてある)
    available: bool
    # 記録と日記を Anthropic に送ることに、本人が同意している
    consented: bool


class AiSettingWrite(BaseModel):
    consented: bool
