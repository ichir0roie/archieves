"""AI の利用(こちらの費用で Claude API を呼ぶもの)を、だれに使わせ、費用を何でまかなうか。

使うには、記録と日記を Anthropic に送ることへの本人の同意(users.ai_consented_at)が要る。
費用は、次の順で最初に使えるものからまかなう。
1. 無料で開けてある: 本人(users.ai_comment_enabled)か、所属の組織(organizations.ai_enabled)
2. 無料枠
3. 所属の組織のサブスク
4. 本人のサブスク

本人の AI がトークン(MCP)で読み書きする分は、こちらの費用も送り先も関わらないので、ここを見ない。
"""

from dataclasses import dataclass
from datetime import UTC, datetime

from sqlalchemy.orm import Session

from app.core.ai_billing import FREE_USES_PER_MONTH, AiFunding, Spending
from app.core.timezone import jst_month, jst_month_range
from app.crud import ai_billing as billing_crud
from app.crud import organization as organization_crud
from app.crud.ai_billing import Payer
from app.db import AiJob, User
from app.schemas.ai_setting import AiSettingRead
from app.services import ai_billing


@dataclass(frozen=True)
class AiAllowance:
    """今、AI を使えるか。"""

    consented: bool
    # 次の一回をまかなうもの。同意していても、使い切っていれば None
    funding: AiFunding | None
    free_remaining: int
    # 次の一回で本人の月額が上がるなら、上がったあとの額
    raises_to_usd: int | None

    @property
    def can_use(self) -> bool:
        return self.consented and self.funding is not None

    @property
    def limit_reached(self) -> bool:
        return self.consented and self.funding is None


def is_complimentary(s: Session, user: User) -> bool:
    if user.ai_comment_enabled:
        return True
    if user.organization_id is None:
        return False
    organization = organization_crud.get_organization(s, user.organization_id)
    return organization is not None and organization.ai_enabled


def read_allowance(
    s: Session,
    user: User,
    now: datetime,
    *,
    job: AiJob | None = None,
) -> AiAllowance:
    """job は、これから渡す仕事。途中の分に、自分を数えない。"""
    job_id = None if job is None else job.id
    free_used = billing_crud.count_uses(
        s,
        user.id,
        *jst_month_range(jst_month(now)),
        except_job_id=job_id,
    )
    free_remaining = max(0, FREE_USES_PER_MONTH - free_used)

    def read_spending(payer: Payer) -> Spending | None:
        return ai_billing.read_spending(s, payer, user.id, now, except_job_id=job_id)

    raises_to_usd = None
    if is_complimentary(s, user):
        funding = AiFunding.COMPLIMENTARY
    elif free_remaining > 0:
        funding = AiFunding.FREE
    elif (
        user.organization_id is not None
        and (spending := read_spending(Payer(organization_id=user.organization_id)))
        and spending.can_use
    ):
        funding = AiFunding.ORGANIZATION
    elif (spending := read_spending(Payer(user_id=user.id))) and spending.can_use:
        funding = AiFunding.SUBSCRIPTION
        raises_to_usd = spending.raises_to_usd
    else:
        funding = None
    return AiAllowance(
        consented=user.ai_consented_at is not None,
        funding=funding,
        free_remaining=free_remaining,
        raises_to_usd=raises_to_usd,
    )


def charged_organization_id(user: User, funding: AiFunding) -> int | None:
    """仕事と費用の記録に残す、払う組織。"""
    return user.organization_id if funding == AiFunding.ORGANIZATION else None


def read_setting(s: Session, user: User, now: datetime) -> AiSettingRead:
    allowance = read_allowance(s, user, now)
    complimentary = allowance.funding == AiFunding.COMPLIMENTARY
    organization_payer = Payer(organization_id=user.organization_id)
    return AiSettingRead(
        consented=allowance.consented,
        complimentary=complimentary,
        free_limit=FREE_USES_PER_MONTH,
        free_remaining=allowance.free_remaining,
        organization_subscribes=(
            user.organization_id is not None
            and ai_billing.get_active_subscription(s, organization_payer, now) is not None
        ),
        billing=ai_billing.read_billing(
            s,
            Payer(user_id=user.id),
            now,
            # 無料で使える人に、払わせない
            can_subscribe=not complimentary,
        ),
    )


def save_consent(s: Session, user: User, consented: bool) -> None:
    """同意した時刻は、取り消すまで変えない。"""
    if not consented:
        user.ai_consented_at = None
    elif user.ai_consented_at is None:
        user.ai_consented_at = datetime.now(UTC)
    s.flush()
