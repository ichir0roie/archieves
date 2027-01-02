from datetime import UTC, datetime
from typing import Annotated

from fastapi import APIRouter, Depends, HTTPException, Query, status
from sqlalchemy.orm import Session

from app.api import deps
from app.api.v1.endpoints.organization_members import get_managed_organization_id
from app.core.errors import ForbiddenError
from app.core.timezone import jst_month
from app.crud import ai_billing as ai_billing_crud
from app.crud import ai_usage as ai_usage_crud
from app.crud import organization as organization_crud
from app.crud.ai_billing import Payer
from app.db import User
from app.schemas.ai_billing import AdminAiInvoiceRead, AiBillingRead, AiSubscriptionWrite
from app.schemas.ai_setting import AiSettingRead, AiSettingWrite
from app.schemas.ai_usage import AiUsageReport
from app.services import ai_access, ai_billing

router = APIRouter()

# 月ごとの合計に並べる月の数
MONTHS_LIMIT = 24


@router.get("/users/me/ai", response_model=AiSettingRead)
def get_my_ai_setting(
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> AiSettingRead:
    return ai_access.read_setting(s, me, datetime.now(UTC))


@router.put("/users/me/ai", response_model=AiSettingRead)
def save_my_ai_setting(
    setting_in: AiSettingWrite,
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> AiSettingRead:
    """本人が、記録と日記を Anthropic に送ることに同意する・同意を取り消す。"""
    ai_access.save_consent(s, me, setting_in.consented)
    result = ai_access.read_setting(s, me, datetime.now(UTC))
    s.commit()
    return result


NOT_ACCEPTED = HTTPException(status.HTTP_409_CONFLICT, "Subscriptions are not accepted now")


@router.put("/users/me/ai/subscription", response_model=AiSettingRead)
def save_my_ai_subscription(
    subscription_in: AiSubscriptionWrite,
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> AiSettingRead:
    """本人のサブスクを申し込む・上限を変える・解約を取り消す。"""
    now = datetime.now(UTC)
    if ai_access.is_complimentary(s, me) or not ai_billing.save_subscription(
        s, Payer(user_id=me.id), subscription_in.max_usd, now
    ):
        raise NOT_ACCEPTED
    result = ai_access.read_setting(s, me, now)
    s.commit()
    return result


@router.delete("/users/me/ai/subscription", response_model=AiSettingRead)
def cancel_my_ai_subscription(
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> AiSettingRead:
    """今月の終わりで解約する。"""
    now = datetime.now(UTC)
    ai_billing.cancel_subscription(s, Payer(user_id=me.id), now)
    result = ai_access.read_setting(s, me, now)
    s.commit()
    return result


def _read_organization_billing(
    s: Session, organization_id: int, me: User, now: datetime
) -> AiBillingRead:
    organization = organization_crud.get_organization(s, organization_id)
    return ai_billing.read_billing(
        s,
        Payer(organization_id=organization_id),
        now,
        can_subscribe=(
            _is_manager_of(me, organization_id)
            and organization is not None
            and not organization.ai_enabled
        ),
    )


def _is_manager_of(me: User, organization_id: int) -> bool:
    """払うのは組織なので、よその管理者(is_admin)には申し込ませない。"""
    return me.organization_id == organization_id and me.is_organization_manager


@router.get("/organizations/{organization_id}/ai-subscription", response_model=AiBillingRead)
def get_organization_ai_subscription(
    organization_id: int = Depends(get_managed_organization_id),
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> AiBillingRead:
    """組織のサブスクと請求。だれがいくら使ったかは載せない。"""
    return _read_organization_billing(s, organization_id, me, datetime.now(UTC))


@router.put("/organizations/{organization_id}/ai-subscription", response_model=AiBillingRead)
def save_organization_ai_subscription(
    subscription_in: AiSubscriptionWrite,
    organization_id: int = Depends(get_managed_organization_id),
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> AiBillingRead:
    """組織のサブスクを申し込む・上限を変える・解約を取り消す。"""
    if not _is_manager_of(me, organization_id):
        raise ForbiddenError("Organization managers only")
    now = datetime.now(UTC)
    if not _read_organization_billing(s, organization_id, me, now).accepts_subscription:
        raise NOT_ACCEPTED
    payer = Payer(organization_id=organization_id)
    ai_billing.save_subscription(s, payer, subscription_in.max_usd, now)
    result = _read_organization_billing(s, organization_id, me, now)
    s.commit()
    return result


@router.delete("/organizations/{organization_id}/ai-subscription", response_model=AiBillingRead)
def cancel_organization_ai_subscription(
    organization_id: int = Depends(get_managed_organization_id),
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> AiBillingRead:
    now = datetime.now(UTC)
    ai_billing.cancel_subscription(s, Payer(organization_id=organization_id), now)
    result = _read_organization_billing(s, organization_id, me, now)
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
    month = month or jst_month(datetime.now(UTC))
    return AiUsageReport(
        month=month,
        months=ai_usage_crud.list_usage_months(s, MONTHS_LIMIT),
        users=ai_usage_crud.list_usage_by_user(s, month),
        invoices=[
            AdminAiInvoiceRead(
                month=invoice.month,
                user_count=invoice.user_count,
                uses=invoice.uses,
                total_usd=invoice.total_usd,
                user_name=user_name,
                organization_name=organization_name,
            )
            for invoice, user_name, organization_name in (
                ai_billing_crud.list_invoices_of_month(s, month)
            )
        ],
    )
