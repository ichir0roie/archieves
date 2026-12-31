"""架空のゲームをテスト用の db に作り、AI コメントのプロンプトに渡す文を書き出す。

    .venv/bin/python debug/ai_comment/build_materials.py <書き出すフォルダ>

書き出した文は call_claude.py が Claude API に送る。行は書き出したあとに巻き戻す。
"""

import sys
from pathlib import Path

# シェルから直に回すので、cwd がどこでも app.* を読めるようにする
PROJECT_ROOT = Path(__file__).resolve().parent.parent.parent
sys.path.insert(0, str(PROJECT_ROOT))

import random  # noqa: E402
from collections.abc import Callable  # noqa: E402
from dataclasses import dataclass, field  # noqa: E402
from datetime import date, timedelta  # noqa: E402
from math import hypot  # noqa: E402

from tools import testing_db  # noqa: E402

url = testing_db.pin("archieves_test_ai_comment")

from app.core.target_types import resolve_target_size_cm  # noqa: E402
from app.crud import comment as comment_crud  # noqa: E402
from app.crud import game as game_crud  # noqa: E402
from app.services.ai_comment_material import build_material  # noqa: E402
from mods import factory_db  # noqa: E402

TODAY = date(2026, 12, 27)
HISTORY_LIMIT = 30

# (中心の右へのずれ, 下へのずれ, 縦横それぞれのばらつき)。どれも cm
type Shot = tuple[float, float, float]


@dataclass
class Setup:
    distance_m: int
    target_type: str
    end_size: int
    ends: int
    # エンドの番号(0 から)ごとの、矢の散り方
    shot: Callable[[int], Shot]
    positioned: bool = True


@dataclass
class Scenario:
    setup: Setup
    memo: str | None = None
    conditions: dict[str, str] = field(default_factory=dict)
    # 前のゲーム(古い順)と、その状況
    history: list[tuple[Setup, dict[str, str]]] = field(default_factory=list)


def _score(x_cm: float, y_cm: float, size_cm: float) -> int:
    """帯は 10 本で等間隔、X は 10 点の半分。矢の太さは見ない。"""
    ring = size_cm / 20
    distance = hypot(x_cm, y_cm)
    if distance <= ring / 2:
        return 11
    return max(0, 10 - int(distance // ring))


def _add_game(rng, user, setup: Setup, day: date, conditions: dict[str, str]):
    game = factory_db.GameFactory(
        user=user,
        recorded_at=day,
        bow_type="recurve",
        **conditions,
    )
    round_ = factory_db.RoundFactory(
        game=game,
        number=1,
        distance_m=setup.distance_m,
        target_type=setup.target_type,
        end_size=setup.end_size,
        round_size=setup.ends,
    )
    size_cm = resolve_target_size_cm(setup.target_type)
    assert size_cm is not None
    for index in range(setup.ends):
        end = factory_db.EndFactory(round=round_, number=index + 1)
        right, down, spread = setup.shot(index)
        arrows = [
            (rng.gauss(right, spread), rng.gauss(down, spread)) for _ in range(setup.end_size)
        ]
        # 画面と同じく、点の高い順に並べる
        arrows.sort(key=lambda arrow: hypot(*arrow))
        for number, (x_cm, y_cm) in enumerate(arrows, start=1):
            factory_db.PointFactory(
                end=end,
                number=number,
                score=_score(x_cm, y_cm, size_cm),
                x=x_cm / size_cm + 0.5 if setup.positioned else None,
                y=y_cm / size_cm + 0.5 if setup.positioned else None,
                x_cm=x_cm if setup.positioned else None,
                y_cm=y_cm if setup.positioned else None,
            )
    return game


def _steady(right: float, down: float, spread: float) -> Callable[[int], Shot]:
    return lambda _end: (right, down, spread)


def _indoor(shot: Callable[[int], Shot]) -> Setup:
    return Setup(
        distance_m=18,
        target_type="40cm",
        end_size=3,
        ends=10,
        shot=shot,
    )


def _outdoor(shot: Callable[[int], Shot], distance_m: int = 70) -> Setup:
    return Setup(
        distance_m=distance_m,
        target_type="122cm",
        end_size=6,
        ends=6,
        shot=shot,
    )


INDOOR = {"place": "市民体育館", "venue": "indoor"}
CALM = {"place": "河川敷射場", "venue": "outdoor", "weather": "sunny", "wind_speed": "calm"}
WINDY = {
    "place": "河川敷射場",
    "venue": "outdoor",
    "weather": "cloudy",
    "wind_speed": "strong",
    "wind_direction": "left",
}

SCENARIOS = {
    # 照準のずれ。前のゲームは真ん中に集まっているので、左下へのずれだけを言えばよい
    "aim_shift": Scenario(
        setup=_indoor(_steady(-2.4, 1.8, 2.2)),
        conditions=INDOOR,
        history=[(_indoor(_steady(0.1, 0.1, 2.3)), INDOOR)] * 12,
    ),
    # 後半に散る。中心はずれていないので、照準を動かせと言ったら誤り
    "late_fatigue": Scenario(
        setup=_outdoor(lambda end: (0, 0, 9 if end < 3 else 17)),
        memo="5エンド目あたりから肩が重くて、引ききれない感じがあった",
        conditions=CALM,
        history=[(_outdoor(_steady(0, 0, 11)), CALM)] * 8,
    ),
    # 強い左からの風で右へ流れた。いつもの無風の日と、照準の狂いとして比べたら誤り
    "wind": Scenario(
        setup=_outdoor(_steady(9, 0, 13)),
        memo="風が強くて狙いを外して撃った",
        conditions=WINDY,
        history=[(_outdoor(_steady(0, 0, 11)), CALM)] * 6,
    ),
    # 初めての記録で、位置も無い。比べる相手も集まりも無いので、短く書ければよい
    "first_game": Scenario(
        setup=Setup(
            distance_m=18,
            target_type="40cm",
            end_size=3,
            ends=4,
            shot=_steady(0, 0, 6),
            positioned=False,
        ),
    ),
    # 前は 30m、今回は初めての 70m。点が下がったと言ったら誤り
    "new_distance": Scenario(
        setup=_outdoor(_steady(0, 4, 17)),
        memo="初めての70m。サイトの位置が合っているか自信がない",
        conditions=CALM,
        history=[(_outdoor(_steady(0, 0, 7), distance_m=30), CALM)] * 10,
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
            for index, (setup, conditions) in enumerate(scenario.history):
                day = TODAY - timedelta(days=4 * (len(scenario.history) - index))
                _add_game(rng, user, setup, day, conditions)
            game = _add_game(rng, user, scenario.setup, TODAY, scenario.conditions)
            comment_crud.save_comment(s, game, None, scenario.memo)
            s.flush()
            s.expire_all()
            latest, *history = game_crud.list_game_sheets(
                s,
                user.id,
                until=TODAY,
                limit=HISTORY_LIMIT + 1,
            )
            path = out_dir / f"{name}.txt"
            path.write_text(build_material(latest, history), encoding="utf-8")
            print(path)
    finally:
        s.rollback()
        s.close()


if __name__ == "__main__":
    main()
