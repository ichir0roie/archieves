from datetime import datetime

from fastapi import APIRouter, Depends
from sqlalchemy.orm import Session

from app.api import deps
from app.core.timezone import JST
from app.db import User
from app.schemas.practice_goal import PracticeGoalRead, PracticeGoalWrite
from app.services import practice_goals as practice_goal_service

# 練習の目標(週の射数)。今週・今月は日本時間で決める
router = APIRouter()


@router.get("/practice-goal", response_model=PracticeGoalRead)
def get_practice_goal(
    me: User = Depends(deps.get_reader),
    s: Session = Depends(deps.get_session),
) -> PracticeGoalRead:
    """週の射数の目標と、今週・今月の射数、続けて達成している週の数。"""
    return practice_goal_service.read_goal(s, me.id, datetime.now(JST).date())


@router.put("/practice-goal", response_model=PracticeGoalRead)
def save_practice_goal(
    goal_in: PracticeGoalWrite,
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> PracticeGoalRead:
    """今週からの目標を決める(null ならやめる)。前の週の目標と達成は変わらない。"""
    today = datetime.now(JST).date()
    practice_goal_service.save_goal(s, me.id, goal_in.weekly_arrows, today)
    s.commit()
    return practice_goal_service.read_goal(s, me.id, today)
