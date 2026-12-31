"""運営の収支の公開と、おひねり。どの関数もコミットは呼ぶ側がする。

おひねりも、支払いのサービスにはまだ繋いでいない。受け付けるのは BILLING_ENABLED のときだけ。
"""

from datetime import datetime
from decimal import Decimal

from sqlalchemy.orm import Session

from app.core.config import settings
from app.core.errors import UnprocessableError
from app.core.timezone import jst_month
from app.crud import finance as finance_crud
from app.db import MonthlyCost, Tip, User
from app.schemas.finance import FinancesRead, MonthlyCostWrite, MonthlyFinanceRead

MONTHS_LIMIT = 24


def read_finances(s: Session, user: User, now: datetime) -> FinancesRead:
    costs = finance_crud.list_monthly_costs(s, MONTHS_LIMIT)
    months = [cost.month for cost in costs]
    subscriptions = finance_crud.sum_subscriptions(s, months)
    tips = finance_crud.sum_tips(s, months)
    ai_costs = finance_crud.sum_ai_costs(s, months)
    return FinancesRead(
        months=[
            _month(
                cost,
                subscription_usd=Decimal(subscriptions.get(cost.month, 0)),
                tip_usd=Decimal(tips.get(cost.month, 0)),
                ai_usd=ai_costs.get(cost.month, Decimal(0)),
            )
            for cost in costs
        ],
        accepts_tips=settings.BILLING_ENABLED,
        my_tip_usd=finance_crud.sum_my_tips(s, user.id, jst_month(now)),
    )


def _month(
    cost: MonthlyCost,
    *,
    subscription_usd: Decimal,
    tip_usd: Decimal,
    ai_usd: Decimal,
) -> MonthlyFinanceRead:
    spent = ai_usd + cost.aws_usd + cost.fee_usd + cost.maintenance_usd
    return MonthlyFinanceRead(
        month=cost.month,
        subscription_usd=float(subscription_usd),
        tip_usd=float(tip_usd),
        ai_usd=float(ai_usd),
        aws_usd=float(cost.aws_usd),
        fee_usd=float(cost.fee_usd),
        maintenance_usd=float(cost.maintenance_usd),
        balance_usd=float(subscription_usd + tip_usd - spent),
    )


def save_monthly_cost(s: Session, month: str, cost_in: MonthlyCostWrite, now: datetime) -> None:
    """月の費用を入れて、その月の収支を公開する。"""
    if month >= jst_month(now):
        # 今月の請求はまだ締めていないので、収支が決まらない
        raise UnprocessableError("The month has not ended yet")
    cost = finance_crud.get_monthly_cost(s, month)
    if cost is None:
        s.add(MonthlyCost(month=month, **cost_in.model_dump()))
    else:
        for field, value in cost_in.model_dump().items():
            setattr(cost, field, value)
    s.flush()


def add_tip(s: Session, user: User, amount_usd: int, now: datetime) -> bool:
    """おひねりを足す。受け付けていなければ False。"""
    if not settings.BILLING_ENABLED:
        return False
    s.add(Tip(user_id=user.id, month=jst_month(now), amount_usd=amount_usd))
    s.flush()
    return True
