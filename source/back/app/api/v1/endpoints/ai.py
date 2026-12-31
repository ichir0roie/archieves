from datetime import datetime
from typing import Annotated

from fastapi import APIRouter, Depends, Query
from sqlalchemy.orm import Session

from app.api import deps
from app.core.timezone import JST
from app.crud import ai_usage as ai_usage_crud
from app.db import User
from app.schemas.ai_setting import AiSettingRead, AiSettingWrite
from app.schemas.ai_usage import AiUsageReport
from app.services import ai_access

router = APIRouter()

# 月ごとの合計に並べる月の数
MONTHS_LIMIT = 24


@router.get("/users/me/ai", response_model=AiSettingRead)
def get_my_ai_setting(
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> AiSettingRead:
    return ai_access.read_setting(s, me)


@router.put("/users/me/ai", response_model=AiSettingRead)
def save_my_ai_setting(
    setting_in: AiSettingWrite,
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> AiSettingRead:
    """本人が、記録と日記を Anthropic に送ることに同意する・同意を取り消す。"""
    ai_access.save_consent(s, me, setting_in.consented)
    result = ai_access.read_setting(s, me)
    s.commit()
    return result


@router.get(
    "/admin/ai-usage",
    response_model=AiUsageReport,
    dependencies=[Depends(deps.get_admin)],
)
def get_ai_usage(
    month: Annotated[str | None, Query(pattern=r"^\d{4}-(0[1-9]|1[0-2])$")] = None,
    s: Session = Depends(deps.get_session),
) -> AiUsageReport:
    """Claude API の費用。month(日本時間。省けば今月)の利用者ごとの内訳を付ける。"""
    month = month or datetime.now(JST).strftime("%Y-%m")
    return AiUsageReport(
        month=month,
        months=ai_usage_crud.list_usage_months(s, MONTHS_LIMIT),
        users=ai_usage_crud.list_usage_by_user(s, month),
    )
