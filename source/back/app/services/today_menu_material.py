"""直近のゲーム・日記・前の日までのメニューを、今日のメニューのプロンプトに渡す文にする。

矢の 1 本ずつは渡さず、ラウンドごとの集計とメモにまとめる(ai_comment_material.py と同じ数え方)。
"""

from datetime import date

from app.core.timezone import JST
from app.db import Diary, Game, Round, TodayMenu
from app.schemas.practice_goal import PracticeGoalRead
from app.services.ai_comment_material import (
    describe_conditions,
    describe_halves,
    label,
    points_of,
    summarize,
)

_WEEKDAYS = "月火水木金土日"
# 日記は 1 件 10000 字まで書けるので、長いものは頭だけを渡す
MAX_DIARY_CHARS = 1500
# 本人の AI は 4000 字まで書ける
MAX_PAST_MENU_CHARS = 1000
# 前に書いた AI コメントを添える、新しい方からのゲームの数。続きの課題にできるようにする
AI_COMMENT_GAMES = 3


def _day(day: date, today: date) -> str:
    """日付と、今日から何日前か。間が空いたかを数えさせない。"""
    days = (today - day).days
    ago = {0: "今日", 1: "昨日"}.get(days, f"{days}日前")
    return f"{day}({_WEEKDAYS[day.weekday()]}・{ago})"


def _round_lines(round_: Round) -> list[str]:
    lines = [
        f"ラウンド{round_.number}: {round_.distance_m}m・{round_.target_type}・"
        f"1エンド{round_.end_size}本",
    ]
    points = points_of([round_])
    if points:
        lines.append(summarize(points))
    halves = describe_halves(round_)
    if halves:
        lines.append(halves)
    if round_.comment:
        lines.append(f"メモ: {round_.comment.body}")
    lines += [f"{end.number}エンドのメモ: {end.comment.body}" for end in round_.ends if end.comment]
    return lines


def _game_block(game: Game, today: date, *, with_ai_comment: bool) -> str:
    lines = [
        f"### {_day(game.recorded_at, today)} {label(game.bow_type) or '弓の記録なし'}",
        f"状況: {describe_conditions(game)}",
    ]
    if game.comment:
        lines.append(f"本人のメモ: {game.comment.body}")
    for round_ in game.rounds:
        lines += _round_lines(round_)
    if with_ai_comment and game.ai_comment:
        lines.append(f"このゲームに AI が書いた指摘:\n{game.ai_comment.body}")
    return "\n".join(lines)


def _shorten(body: str, max_chars: int) -> str:
    return body if len(body) <= max_chars else f"{body[:max_chars]}(以下略)"


def _diary_block(diary: Diary, today: date) -> str:
    day = _day(diary.created_at.astimezone(JST).date(), today)
    return f"### {day}\n{_shorten(diary.body, MAX_DIARY_CHARS)}"


def _past_menu_block(menu: TodayMenu, today: date) -> str:
    return f"### {_day(menu.menu_date, today)}\n{_shorten(menu.body, MAX_PAST_MENU_CHARS)}"


def _goal_block(goal: PracticeGoalRead) -> str:
    target = "決めていない" if goal.week.goal is None else f"{goal.week.goal}本"
    # 最後は今週
    earlier = "・".join(f"{week.arrows}本" for week in goal.recent_weeks[-5:-1])
    return (
        f"今週(月曜から)に射った本数: {goal.week.arrows}本、週の目標: {target}\n"
        f"その前の 4 週の本数(古い順): {earlier}"
    )


def build_material(
    today: date,
    *,
    games: list[Game],
    diaries: list[Diary],
    goal: PracticeGoalRead,
    past_menus: list[TodayMenu],
) -> str:
    """games(記録を丸ごと読み込んだもの)・diaries・past_menus は、どれも新しい順。"""
    return "\n\n".join(
        [
            f"## 今日\n{today}({_WEEKDAYS[today.weekday()]})",
            f"## 射数\n{_goal_block(goal)}",
            "## 直近のゲーム(新しい順)",
            *(
                _game_block(game, today, with_ai_comment=index < AI_COMMENT_GAMES)
                for index, game in enumerate(games)
            ),
            *([] if games else ["記録なし"]),
            "## 直近の日記(新しい順)",
            *(_diary_block(diary, today) for diary in diaries),
            *([] if diaries else ["記録なし"]),
            "## 前の日までに AI が書いたメニュー(新しい順)",
            *(_past_menu_block(menu, today) for menu in past_menus),
            *([] if past_menus else ["なし"]),
        ]
    )
