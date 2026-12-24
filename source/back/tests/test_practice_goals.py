"""練習の目標の API(/practice-goal)と、週の区切り・連続達成の数え方。"""

from datetime import date, datetime, timedelta

import pytest
from fastapi.testclient import TestClient
from sqlalchemy.orm import Session

from app.core.practice_goals import MAX_WEEKLY_ARROWS, RECENT_WEEKS, week_start
from app.core.timezone import JST
from app.db import PracticeGoal
from app.services import practice_goals as practice_goal_service

URL = "/api/v1/practice-goal"
# 木曜。この週は 12/21(月)〜12/27(日)
TODAY = date(2026, 12, 24)
MONDAY = date(2026, 12, 21)
WEEK = timedelta(days=7)


@pytest.fixture()
def shoot(factories, current_user):
    """day に count 本を記録したゲームを作る。"""

    def _shoot(day: date, count: int, **game_fields) -> None:
        game = factories.GameFactory(
            **{"user": current_user, "recorded_at": day, **game_fields},
        )
        end = factories.EndFactory(round=factories.RoundFactory(game=game))
        factories.PointFactory.create_batch(count, end=end)

    return _shoot


@pytest.fixture()
def read(s: Session, current_user):
    return lambda today=TODAY: practice_goal_service.read_goal(s, current_user.id, today)


def test_without_a_goal_only_the_arrows_are_counted(read, shoot) -> None:
    shoot(MONDAY, 3)

    goal = read()

    assert goal.weekly_arrows is None
    assert (goal.week.arrows, goal.week.goal) == (3, None)
    assert (goal.month.arrows, goal.month.goal) == (3, None)
    assert (goal.streak_weeks, goal.best_streak_weeks, goal.achieved_weeks) == (0, 0, 0)
    assert len(goal.recent_weeks) == RECENT_WEEKS


def test_the_week_runs_from_monday_to_sunday(read, shoot, factories, current_user) -> None:
    factories.PracticeGoalFactory(user=current_user, effective_from=MONDAY, weekly_arrows=10)
    shoot(MONDAY - timedelta(days=1), 1)
    shoot(MONDAY, 2)
    shoot(MONDAY + timedelta(days=6), 4)
    shoot(MONDAY + WEEK, 8)

    goal = read()

    assert (goal.week.start, goal.week.end) == (MONDAY, date(2026, 12, 27))
    assert goal.week.arrows == 6
    # 月の射数は、月の初めから終わりまで
    assert (goal.month.start, goal.month.end) == (date(2026, 12, 1), date(2026, 12, 31))
    assert goal.month.arrows == 15
    assert [week.arrows for week in goal.recent_weeks[-2:]] == [1, 6]


@pytest.mark.parametrize(
    ("today", "monthly"),
    [
        # 31 日の月
        (date(2026, 12, 24), 443),
        # 28 日の月は、ちょうど 4 週ぶん
        (date(2026, 2, 10), 400),
        (date(2026, 11, 10), 429),
    ],
)
def test_the_monthly_goal_follows_the_weekly_one(
    read, factories, current_user, today: date, monthly: int
) -> None:
    factories.PracticeGoalFactory(user=current_user, weekly_arrows=100)

    assert read(today).month.goal == monthly


def test_deleted_games_and_other_users_are_not_counted(read, shoot, factories) -> None:
    shoot(MONDAY, 2)
    shoot(MONDAY, 3, deleted_at=TODAY)
    shoot(MONDAY, 5, user=factories.UserFactory())

    assert read().week.arrows == 2


def test_the_streak_counts_weeks_in_a_row(read, shoot, factories, current_user) -> None:
    factories.PracticeGoalFactory(
        user=current_user,
        effective_from=MONDAY - WEEK * 6,
        weekly_arrows=2,
    )
    # 6〜4 週前は続けて達成、3 週前は足りず、2・1 週前は達成
    for weeks_ago, arrows in [(6, 2), (5, 3), (4, 2), (3, 1), (2, 2), (1, 2)]:
        shoot(MONDAY - WEEK * weeks_ago, arrows)

    # 今週はまだ足りないが、途切れたことにしない
    shoot(MONDAY, 1)
    goal = read()
    assert (goal.streak_weeks, goal.best_streak_weeks, goal.achieved_weeks) == (2, 3, 5)

    # 今週も達成したら、その分も数える
    shoot(TODAY, 1)
    goal = read()
    assert (goal.streak_weeks, goal.best_streak_weeks, goal.achieved_weeks) == (3, 3, 6)

    # 達成しないまま週が明けたら途切れる
    assert read(TODAY + WEEK * 2).streak_weeks == 0


def test_raising_the_goal_does_not_undo_the_weeks_before(
    read, shoot, s: Session, factories, current_user
) -> None:
    factories.PracticeGoalFactory(
        user=current_user,
        effective_from=MONDAY - WEEK,
        weekly_arrows=2,
    )
    shoot(MONDAY - WEEK, 2)

    practice_goal_service.save_goal(s, current_user.id, 5, TODAY)
    goal = read()

    assert goal.weekly_arrows == 5
    assert goal.streak_weeks == 1
    assert [(week.goal, week.achieved) for week in goal.recent_weeks[-3:]] == [
        (None, False),
        (2, True),
        (5, False),
    ]


def test_quitting_the_goal_keeps_the_best_streak(
    read, shoot, s: Session, factories, current_user
) -> None:
    factories.PracticeGoalFactory(
        user=current_user,
        effective_from=MONDAY - WEEK * 2,
        weekly_arrows=1,
    )
    shoot(MONDAY - WEEK * 2, 1)
    shoot(MONDAY - WEEK, 1)

    practice_goal_service.save_goal(s, current_user.id, None, TODAY)
    goal = read()

    assert goal.weekly_arrows is None
    assert (goal.streak_weeks, goal.best_streak_weeks, goal.achieved_weeks) == (0, 2, 2)


def test_a_long_history_counts_beyond_the_weeks_on_the_chart(
    read, shoot, factories, current_user
) -> None:
    weeks = RECENT_WEEKS + 3
    factories.PracticeGoalFactory(
        user=current_user,
        effective_from=MONDAY - WEEK * weeks,
        weekly_arrows=1,
    )
    for weeks_ago in range(weeks + 1):
        shoot(MONDAY - WEEK * weeks_ago, 1)

    goal = read()

    assert goal.streak_weeks == weeks + 1
    assert len(goal.recent_weeks) == RECENT_WEEKS
    assert goal.recent_weeks[-1].start == MONDAY


def test_the_goal_is_saved_for_this_week_and_overwritten(
    client: TestClient, s: Session, current_user
) -> None:
    assert client.get(URL).json()["weekly_arrows"] is None

    assert client.put(URL, json={"weekly_arrows": 100}).json()["weekly_arrows"] == 100
    saved = client.put(URL, json={"weekly_arrows": 150})

    assert saved.status_code == 200
    assert saved.json()["week"]["goal"] == 150
    assert client.get(URL).json() == saved.json()
    [row] = s.query(PracticeGoal).filter_by(user_id=current_user.id).all()
    assert row.effective_from == week_start(datetime.now(JST).date())

    assert client.put(URL, json={"weekly_arrows": None}).json()["weekly_arrows"] is None


@pytest.mark.parametrize(
    "body",
    [
        {},
        {"weekly_arrows": 0},
        {"weekly_arrows": -1},
        {"weekly_arrows": 1.5},
        {"weekly_arrows": MAX_WEEKLY_ARROWS + 1},
    ],
)
def test_a_broken_goal_is_rejected(client: TestClient, body: dict) -> None:
    assert client.put(URL, json=body).status_code == 422
    assert client.get(URL).json()["weekly_arrows"] is None


def test_another_users_goal_is_not_mine(client: TestClient, s: Session, factories) -> None:
    others = factories.PracticeGoalFactory(effective_from=week_start(datetime.now(JST).date()))

    client.put(URL, json={"weekly_arrows": 7})

    s.expire_all()
    assert s.get_one(PracticeGoal, others.id).weekly_arrows == 100
