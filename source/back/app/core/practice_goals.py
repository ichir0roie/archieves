"""練習の目標(週の射数)の決まり。

db の列(app/db/models/practice_goal_model.py)と、要求の検証(app/schemas/practice_goal.py)で揃える。
"""

from calendar import monthrange
from datetime import date, timedelta

DAYS_PER_WEEK = 7
# フロントの lib/practiceGoal.ts の MAX_WEEKLY_ARROWS と揃える
MAX_WEEKLY_ARROWS = 5000
# 週ごとの射数の図に出す週の数(今週を含む)
RECENT_WEEKS = 12


def week_start(day: date) -> date:
    """その日の週の初め(月曜)。"""
    return day - timedelta(days=day.weekday())


def month_range(day: date) -> tuple[date, date]:
    """その日の月の初日と末日。"""
    return day.replace(day=1), day.replace(day=monthrange(day.year, day.month)[1])


def monthly_arrows(weekly_arrows: int, day: date) -> int:
    """週の目標を、その日の月の日数に延ばした月の目標。"""
    return round(weekly_arrows * monthrange(day.year, day.month)[1] / DAYS_PER_WEEK)
