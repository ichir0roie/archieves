from datetime import date

from pydantic import BaseModel, Field

from app.core.practice_goals import MAX_WEEKLY_ARROWS
from app.schemas.base import ResponseModel


class PracticeGoalWrite(BaseModel):
    # null は目標をやめる。書き忘れでやめてしまわないよう、欄は省けない
    weekly_arrows: int | None = Field(ge=1, le=MAX_WEEKLY_ARROWS)


class PracticePeriod(ResponseModel):
    """今週・今月の射数と目標。start・end は両端を含む。"""

    start: date
    end: date
    arrows: int
    # 目標を決めていなければ null
    goal: int | None


class PracticeWeek(ResponseModel):
    """週(月曜から)の射数と、その週に効いていた目標。"""

    start: date
    arrows: int
    goal: int | None
    achieved: bool


class PracticeGoalRead(ResponseModel):
    """週の射数の目標と、今どこまで来たか。"""

    weekly_arrows: int | None
    week: PracticePeriod
    # 月の目標は、週の目標を月の日数に延ばしたもの
    month: PracticePeriod
    # 続けて達成している週の数。今週はまだ達成していなくても途切れたことにしない
    streak_weeks: int
    best_streak_weeks: int
    achieved_weeks: int
    # 古い週が先。最後が今週
    recent_weeks: list[PracticeWeek]
