from fastapi import APIRouter, Depends
from sqlalchemy.orm import Session

from app.api import deps
from app.crud import sight_mark as sight_mark_crud
from app.db import User
from app.schemas.sight_mark import SightMarkRead, SightMarkWrite

# 照準の目盛り帳。弓の種類と距離ごとの、狙いの合わせ方の控え
router = APIRouter()


@router.get("/sight-marks", response_model=list[SightMarkRead])
def list_sight_marks(
    me: User = Depends(deps.get_reader),
    s: Session = Depends(deps.get_session),
) -> list[SightMarkRead]:
    """弓・距離ごとに、新しい日が先。今の値は、その弓・距離の先頭"""
    return sight_mark_crud.list_sight_marks(s, me.id)


@router.put("/sight-marks", response_model=SightMarkRead)
def save_sight_mark(
    mark_in: SightMarkWrite,
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> SightMarkRead:
    """弓・距離・日の行を書く。同じ日の行があれば上書きし、日が違えば前の行は残る"""
    result = sight_mark_crud.save_sight_mark(s, me.id, mark_in)
    s.commit()
    return result


@router.delete("/sight-marks/{sight_mark_id}", status_code=204)
def delete_sight_mark(
    sight_mark_id: int,
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> None:
    mark = deps.get_own_or_404(
        me,
        sight_mark_crud.get_sight_mark,
        s,
        sight_mark_id,
        detail="Sight mark not found",
    )
    sight_mark_crud.delete_sight_mark(s, mark)
    s.commit()
