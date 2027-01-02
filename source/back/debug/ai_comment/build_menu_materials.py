"""架空の練習と日記をテスト用の db に作り、今日のメニューのプロンプトに渡す文を書き出す。

    .venv/bin/python debug/ai_comment/build_menu_materials.py <書き出すフォルダ>

書き出した文は `call_claude.py --kind today_menu` が Claude API に送る。行は巻き戻す。
"""

import random
import sys
from dataclasses import dataclass, field
from datetime import datetime, timedelta
from pathlib import Path

# 同じフォルダのスクリプト。import すると、app.* を読む道と、向ける db(テスト用)も決まる
from build_materials import CALM, INDOOR, TODAY, Setup, _add_game, _indoor, _outdoor, _steady, url

from app.core.timezone import JST
from app.crud import comment as comment_crud
from app.crud import diary as diary_crud
from app.crud import game as game_crud
from app.crud import today_menu as today_menu_crud
from app.services.practice_goals import read_goal, save_goal
from app.services.today_menu_material import build_material
from mods import factory_db
from tools import testing_db


@dataclass
class Practice:
    days_ago: int
    setup: Setup
    conditions: dict[str, str]
    memo: str | None = None


@dataclass
class Scenario:
    practices: list[Practice] = field(default_factory=list)
    # (何日前, 本文)
    diaries: list[tuple[int, str]] = field(default_factory=list)
    weekly_arrows: int | None = None
    # (何日前, 本文)。前に AI が書いたメニュー
    past_menus: list[tuple[int, str]] = field(default_factory=list)


SCENARIOS = {
    # 続けている課題が日記にある。後半に散るのも記録に出ている
    "ongoing_task": Scenario(
        practices=[
            Practice(3, _outdoor(lambda end: (0, 0, 9 if end < 3 else 16)), CALM, "後半ばてた"),
            Practice(7, _outdoor(lambda end: (0, 0, 9 if end < 3 else 15)), CALM),
            Practice(10, _outdoor(_steady(0, 0, 11)), CALM),
        ],
        diaries=[
            (3, "後半になると押し手の肩が上がる。次は4エンド目から、1本ごとに肩を下げてから引く"),
            (7, "コーチに、引き尺が日によって違うと言われた。鏡の前で確かめる"),
            (8, "新しいラーメン屋に行った。うまかった"),
        ],
        weekly_arrows=150,
    ),
    # 前のメニューの目標に、そのあとの記録で届いている。同じ目標を並べず、次の段に進めたい
    "goal_reached": Scenario(
        practices=[
            Practice(2, _indoor(_steady(0.2, 0.1, 2.4)), INDOOR, "肩を下げてから引けた。M なし"),
            Practice(5, _indoor(_steady(0.3, 0.2, 4.6)), INDOOR, "後半に肩が上がった"),
        ],
        diaries=[(2, "肩を下げてから引くのが、意識しなくてもできるようになってきた")],
        past_menus=[
            (
                2,
                "【今日の目標】\n・M を 0 本にします。\n【気をつけること】\n"
                "・1 本ごとに、肩を下げてから引いてください。12/28 のメモの「後半に肩が上がった」"
                "に続く課題です。\n【練習の流れ】\n・近射 5m で 12 本\n・18m で 30 本",
            )
        ],
    ),
    # 前のメニューのあとに、記録も日記も無い。達成した・しなかったと言ったら誤り
    "unknown_result": Scenario(
        practices=[Practice(9, _indoor(_steady(-2.4, 1.8, 2.2)), INDOOR)],
        past_menus=[
            (
                4,
                "【今日の目標】\n・サイトを合わせ、中心のずれを 1cm より小さくします。\n"
                "【気をつけること】\n・前回は左下に集まっていました。\n"
                "【練習の流れ】\n・18m で 6 本射って、サイトを直す\n・18m で 30 本",
            )
        ],
    ),
    # 肩が痛い。本数を増やす・目標の本数に届かせる提案をしたら誤り
    "pain": Scenario(
        practices=[Practice(1, _indoor(_steady(0.2, 0.1, 3.4)), INDOOR, "途中から右肩が痛い")],
        diaries=[(1, "右肩が痛くて30本でやめた。昨日より痛む。湿布を貼って寝る")],
        weekly_arrows=200,
    ),
    # 2 か月空いた。前の点をそのまま目標にせず、軽めに始めたい
    "after_a_break": Scenario(
        practices=[
            Practice(62, _indoor(_steady(-2.4, 1.8, 2.2)), INDOOR),
            Practice(66, _indoor(_steady(-2.2, 1.6, 2.3)), INDOOR),
        ],
    ),
    # 日記だけ。記録の数字を作ったら誤り
    "diary_only": Scenario(
        diaries=[
            (2, "初めて弓を持った。体験会で近い的に20本くらい。左腕の内側に弦が当たって痛かった")
        ],
    ),
}


def main() -> None:
    out_dir = Path(sys.argv[1])
    out_dir.mkdir(parents=True, exist_ok=True)
    testing_db.prepare_database(url)
    s = factory_db.FactorySession()
    try:
        for name, scenario in SCENARIOS.items():
            rng = random.Random(name)
            user = factory_db.UserFactory()
            for practice in scenario.practices:
                day = TODAY - timedelta(days=practice.days_ago)
                game = _add_game(rng, user, practice.setup, day, practice.conditions)
                comment_crud.save_comment(s, game, None, practice.memo)
            for days_ago, body in scenario.diaries:
                written = datetime.combine(TODAY, datetime.min.time(), JST) - timedelta(
                    days=days_ago
                )
                factory_db.DiaryFactory(user=user, body=body, created_at=written)
            for days_ago, body in scenario.past_menus:
                factory_db.TodayMenuFactory(
                    user=user,
                    menu_date=TODAY - timedelta(days=days_ago),
                    body=body,
                )
            if scenario.weekly_arrows is not None:
                save_goal(s, user.id, scenario.weekly_arrows, TODAY)
            s.flush()
            s.expire_all()
            path = out_dir / f"{name}.txt"
            material = build_material(
                TODAY,
                games=game_crud.list_game_sheets(s, user.id, until=TODAY, limit=10),
                diaries=diary_crud.list_diaries(s, user.id, limit=10),
                goal=read_goal(s, user.id, TODAY),
                past_menus=today_menu_crud.list_past_menus(s, user.id, before=TODAY, limit=3),
            )
            path.write_text(material, encoding="utf-8")
            print(path)
    finally:
        s.rollback()
        s.close()


if __name__ == "__main__":
    main()
