"""ゲームの記録を、AI コメントのプロンプトに渡す文にする。

矢の 1 本ずつの JSON は 30 ゲームで 15 万トークンほどになるので、今回のゲームだけを矢まで書き、
直近のゲームは一行の集計にする。モデルに数え直させないよう、合計・平均・集まりはここで出す。
"""

from collections.abc import Iterable
from math import sqrt

from app.core.arrow_groups import is_off_center
from app.core.scoring import MISS_SCORE, X_SCORE, scored_value
from app.db import End, Game, Point, Round

type Kind = tuple[str | None, int, str, int]

_LABELS = {
    "recurve": "リカーブ",
    "compound": "コンパウンド",
    "barebow": "ベアボウ",
    "outdoor": "屋外",
    "indoor": "屋内",
    "sunny": "晴れ",
    "cloudy": "曇り",
    "rain": "雨",
    "snow": "雪",
    "calm": "無風",
    "light": "弱い風",
    "moderate": "ふつうの風",
    "strong": "強い風",
    "head": "向かい風",
    "tail": "追い風",
    "left": "左からの風",
    "right": "右からの風",
    "shifting": "向きの定まらない風",
}
_OFF_CENTER_LABELS = {
    True: "ずれている",
    False: "偶然の範囲",
    None: "矢が足りない",
}


def label(value: str | None) -> str | None:
    return None if value is None else _LABELS.get(value, value)


def _kind(game: Game, round_: Round) -> Kind:
    return game.bow_type, round_.distance_m, round_.target_type, round_.end_size


def points_of(rounds: Iterable[Round]) -> list[Point]:
    return [point for round_ in rounds for end in round_.ends for point in end.points]


def _average(points: list[Point]) -> float:
    return sum(scored_value(point.score) for point in points) / len(points)


def describe_conditions(game: Game) -> str:
    values = [
        game.place,
        *map(label, (game.venue, game.weather, game.wind_speed, game.wind_direction)),
    ]
    return "・".join(value for value in values if value) or "記録なし"


def _group(points: list[Point]) -> str:
    """集まりの中心と半径。数え方は crud/statistics.py の _arrow_groups と同じ(外れは除く)。"""
    placed = [
        (point.x_cm, point.y_cm)
        for point in points
        if point.score > MISS_SCORE and point.x_cm is not None and point.y_cm is not None
    ]
    if not placed:
        return "位置の記録なし"
    count = len(placed)
    x = sum(p[0] for p in placed) / count
    y = sum(p[1] for p in placed) / count
    spread = sqrt(sum((p[0] - x) ** 2 + (p[1] - y) ** 2 for p in placed) / count)
    off_center = is_off_center(
        count=count,
        center_x_cm=x,
        center_y_cm=y,
        spread_cm=spread,
    )
    horizontal = f"{'右' if x >= 0 else '左'}{abs(x):.1f}cm"
    vertical = f"{'下' if y >= 0 else '上'}{abs(y):.1f}cm"
    return (
        f"中心のずれ {horizontal}・{vertical}(ずれの判定: {_OFF_CENTER_LABELS[off_center]})、"
        f"集まりの半径 {spread:.1f}cm"
    )


def summarize(points: list[Point]) -> str:
    total = sum(scored_value(point.score) for point in points)
    counts = {
        "X": sum(point.score >= X_SCORE for point in points),
        "10": sum(point.score == X_SCORE - 1 for point in points),
        "M": sum(point.score <= MISS_SCORE for point in points),
    }
    marks = "・".join(f"{name} {count}本" for name, count in counts.items())
    return (
        f"{len(points)}本 合計 {total}点、矢一本の平均 {_average(points):.2f}点、"
        f"{marks}、{_group(points)}"
    )


def _arrow(point: Point) -> str:
    score = {X_SCORE: "X", MISS_SCORE: "M"}.get(point.score, str(point.score))
    if point.x_cm is None or point.y_cm is None:
        return score
    return f"{score}({point.x_cm:.1f},{point.y_cm:.1f})"


def _end_line(end: End) -> str:
    total = sum(scored_value(point.score) for point in end.points)
    line = f"{end.number}エンド {total}点: {' '.join(map(_arrow, end.points))}"
    return f"{line} メモ: {end.comment.body}" if end.comment else line


def describe_halves(round_: Round) -> str | None:
    """前半と後半。エンド数が奇数なら真ん中のエンドは除く(crud/statistics.py と同じ)。"""
    half = len(round_.ends) // 2
    first = [point for end in round_.ends[:half] for point in end.points]
    second = [point for end in round_.ends[-half:] for point in end.points] if half else []
    if not first or not second:
        return None
    return (
        f"前半: 平均 {_average(first):.2f}点、{_group(first)}\n"
        f"後半: 平均 {_average(second):.2f}点、{_group(second)}"
    )


def _round_block(game: Game, round_: Round) -> str:
    lines = [
        f"### ラウンド{round_.number}: {round_.distance_m}m・{round_.target_type}・"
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
    lines += [_end_line(end) for end in round_.ends if end.points]
    return "\n".join(lines)


def _history_block(kind: Kind, history: list[Game]) -> str:
    bow_type, distance_m, target_type, end_size = kind
    bow = label(bow_type) or "弓の記録なし"
    title = f"### {bow}・{distance_m}m・{target_type}・1エンド{end_size}本"
    lines = []
    for game in history:
        points = points_of(round_ for round_ in game.rounds if _kind(game, round_) == kind)
        if points:
            lines.append(
                f"{game.recorded_at} {summarize(points)}、状況: {describe_conditions(game)}"
            )
    return "\n".join([title, *(lines or ["同じ条件のゲームは無い"])])


def build_material(game: Game, history: list[Game]) -> str:
    """history は game を含まない直近のゲーム(新しい順)。どれも記録を丸ごと読み込んだもの。"""
    kinds = dict.fromkeys(_kind(game, round_) for round_ in game.rounds)
    return "\n\n".join(
        [
            "## 今回のゲーム",
            "\n".join(
                [
                    f"日付: {game.recorded_at}",
                    f"弓: {label(game.bow_type) or '記録なし'}",
                    f"状況: {describe_conditions(game)}",
                    f"本人のメモ: {game.comment.body if game.comment else 'なし'}",
                ]
            ),
            *(_round_block(game, round_) for round_ in game.rounds),
            "## 同じ条件の直近のゲーム(新しい順)",
            *(_history_block(kind, history) for kind in kinds),
        ]
    )
