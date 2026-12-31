from datetime import UTC, datetime
from typing import Annotated

from fastapi import APIRouter, Depends, HTTPException, Path, status
from sqlalchemy.orm import Session

from app.api import deps
from app.db import User
from app.schemas.finance import FinancesRead, MonthlyCostWrite, TipWrite
from app.services import finances

router = APIRouter()


@router.get("/finances", response_model=FinancesRead)
def get_finances(
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> FinancesRead:
    """運営の収支。管理者が費用を入れた月だけを、利用者みんなに見せる。"""
    return finances.read_finances(s, me, datetime.now(UTC))


@router.put(
    "/admin/finances/{month}",
    response_model=FinancesRead,
    dependencies=[Depends(deps.get_admin)],
)
def save_monthly_cost(
    month: Annotated[str, Path(pattern=r"^\d{4}-(0[1-9]|1[0-2])$")],
    cost_in: MonthlyCostWrite,
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> FinancesRead:
    """終わった月の費用を入れて(直して)、収支を公開する。"""
    now = datetime.now(UTC)
    finances.save_monthly_cost(s, month, cost_in, now)
    result = finances.read_finances(s, me, now)
    s.commit()
    return result


@router.post("/users/me/tips", response_model=FinancesRead)
def add_my_tip(
    tip_in: TipWrite,
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> FinancesRead:
    now = datetime.now(UTC)
    if not finances.add_tip(s, me, tip_in.amount_usd, now):
        raise HTTPException(status.HTTP_409_CONFLICT, "Tips are not accepted now")
    result = finances.read_finances(s, me, now)
    s.commit()
    return result
