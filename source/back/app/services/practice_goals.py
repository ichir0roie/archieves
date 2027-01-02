"""週の射数の目標と、今週・今月の射数、連続して達成した週の数を組み立てる。

射数は、記録した矢から数える(矢の本数だけを書く欄は無い)。
"""

from bisect import bisect_right
from datetime import date, timedelta

from sqlalchemy.orm import Session

from app.core.practice_goals import (
    DAYS_PER_WEEK,
    RECENT_WEEKS,
    month_range,
    monthly_arrows,
    week_start,
)
from app.crud import practice_goal as practice_goal_crud
from app.schemas.practice_goal import PracticeGoalRead, PracticePeriod, PracticeWeek

_WEEK = timedelta(days=DAYS_PER_WEEK)


def save_goal(s: Session, user_id: int, weekly_arrows: int | None, today: date) -> None:
    """今週からの目標を書く。前の週の目標は変えない。コミットは呼ぶ側がする。"""
    practice_goal_crud.save_practice_goal(s, user_id, week_start(today), weekly_arrows)


def _weeks(s: Session, user_id: int, today: date) -> list[PracticeWeek]:
    """図に出す週か、初めて目標を決めた週の、早い方から今週まで。"""
    this_week = week_start(today)
    goals = practice_goal_crud.list_practice_goals(s, user_id)
    starts = [goal.effective_from for goal in goals]
    first = min([this_week - _WEEK * (RECENT_WEEKS - 1), *starts])
    arrows_of = practice_goal_crud.count_arrows_by_week(
        s,
        user_id,
        first,
        this_week + _WEEK - timedelta(days=1),
    )
    weeks: list[PracticeWeek] = []
    for index in range((this_week - first) // _WEEK + 1):
        start = first + _WEEK * index
        effective = bisect_right(starts, start)
        goal = goals[effective - 1].weekly_arrows if effective > 0 else None
        arrows = arrows_of.get(start, 0)
        weeks.append(
            PracticeWeek(
                start=start,
                arrows=arrows,
                goal=goal,
                achieved=goal is not None and arrows >= goal,
            )
        )
    return weeks


def _streaks(weeks: list[PracticeWeek]) -> tuple[int, int]:
    """(今続いている週の数, いちばん長く続いた週の数)。

    最後の週(今週)は、達成していれば数え、まだなら続きの途中として途切れさせない。
    """
    run = best = 0
    for week in weeks[:-1]:
        run = run + 1 if week.achieved else 0
        best = max(best, run)
    if weeks[-1].achieved:
        run += 1
    return run, max(best, run)


def read_goal(s: Session, user_id: int, today: date) -> PracticeGoalRead:
    weeks = _weeks(s, user_id, today)
    this_week = weeks[-1]
    month_start, month_end = month_range(today)
    streak, best = _streaks(weeks)
    return PracticeGoalRead(
        weekly_arrows=this_week.goal,
        week=PracticePeriod(
            start=this_week.start,
            end=this_week.start + _WEEK - timedelta(days=1),
            arrows=this_week.arrows,
            goal=this_week.goal,
        ),
        month=PracticePeriod(
            start=month_start,
            end=month_end,
            arrows=practice_goal_crud.count_arrows(s, user_id, month_start, month_end),
            goal=None if this_week.goal is None else monthly_arrows(this_week.goal, today),
        ),
        # 目標をやめている間は、続きを出さない
        streak_weeks=0 if this_week.goal is None else streak,
        best_streak_weeks=best,
        achieved_weeks=sum(week.achieved for week in weeks),
        recent_weeks=weeks[-RECENT_WEEKS:],
    )
