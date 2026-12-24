"""改善のための分析(GET /statistics/analysis)。手法の説明は docs/analysis-methods.md。"""

from datetime import date

import pytest
from fastapi.testclient import TestClient

from app.core.arrow_groups import MIN_GROUP_ARROWS, is_off_center

URL = "/api/v1/statistics/analysis"
DAY = date(2026, 1, 10)


@pytest.fixture()
def shoot(factories, current_user):
    """ends(エンドごとの点の並び)を記録した一ラウンドを作る。"""

    def _shoot(
        ends: list[list[int]],
        *,
        game: dict | None = None,
        positions: list[tuple[float, float]] | None = None,
        **round_fields,
    ):
        game_ = factories.GameFactory(
            **{"user": current_user, "recorded_at": DAY, "bow_type": "barebow", **(game or {})}
        )
        round_ = factories.RoundFactory(
            **{
                "game": game_,
                "distance_m": 30,
                "target_type": "80cm",
                "end_size": len(ends[0]),
                "round_size": len(ends),
                **round_fields,
            }
        )
        index = 0
        for number, scores in enumerate(ends, start=1):
            end = factories.EndFactory(round=round_, number=number)
            for score in scores:
                x_cm, y_cm = positions[index] if positions else (None, None)
                factories.PointFactory(end=end, score=score, x_cm=x_cm, y_cm=y_cm)
                index += 1

    return _shoot


def test_no_arrows_gives_an_empty_analysis(client: TestClient) -> None:
    body = client.get(URL).json()

    assert body["arrow_count"] == 0
    assert [row["count"] for row in body["distribution"]] == [0] * 12
    assert body["halves"] is None
    for name in ("groups", "steadiness", "by_end", "conditions"):
        assert body[name] == [], name


def test_the_distribution_counts_every_ring(client: TestClient, shoot) -> None:
    # 取り込んだ古い記録の負の点も、外れに数える
    shoot([[11, 11, 10, 0, -1, 5]])

    body = client.get(URL).json()

    assert body["arrow_count"] == 6
    counts = {row["score"]: row["count"] for row in body["distribution"]}
    assert [row["score"] for row in body["distribution"]] == list(range(11, -1, -1))
    assert {score: count for score, count in counts.items() if count} == {11: 2, 10: 1, 5: 1, 0: 2}


def test_groups_tell_the_offset_from_the_spread(client: TestClient, shoot) -> None:
    # 中心が右に 4cm・下に 3cm ずれ、そこから上下左右に 2cm ずつ散る
    square = [(6.0, 3.0), (2.0, 3.0), (4.0, 5.0), (4.0, 1.0)]
    # 外れは位置があっても集まりに数えない
    shoot([[9, 9, 9, 9, 0]], positions=[*square, (90.0, 90.0)])
    # 距離が違えば別の集まり。位置の無い矢だけなら、ずれは出さない
    shoot([[8, 8]], distance_m=50)

    near, far = client.get(URL).json()["groups"]

    assert (near["bow_type"], near["distance_m"], near["target_type"]) == ("barebow", 30, "80cm")
    assert (near["arrow_count"], near["positioned_count"]) == (5, 4)
    assert near["average_score"] == pytest.approx(7.2)
    assert (near["center_x_cm"], near["center_y_cm"]) == pytest.approx((4.0, 3.0))
    assert near["spread_cm"] == pytest.approx(2.0)
    # 4 本では、ずれているとも、いないとも言わない
    assert near["is_off_center"] is None

    assert (far["distance_m"], far["positioned_count"]) == (50, 0)
    assert (far["center_x_cm"], far["spread_cm"], far["is_off_center"]) == (None, None, None)


@pytest.mark.parametrize(
    ("offset", "expected"),
    [
        # 12 本・半径 6cm なら、たまたまのずれは 1.7cm ほど。その 2 倍(3.5cm)を境にする
        (3.0, False),
        (4.0, True),
    ],
)
def test_an_offset_is_called_out_only_when_it_is_large_for_the_count(
    offset: float, expected: bool
) -> None:
    group = {"center_x_cm": offset, "center_y_cm": 0.0, "spread_cm": 6.0}

    assert is_off_center(count=MIN_GROUP_ARROWS, **group) is expected
    assert is_off_center(count=MIN_GROUP_ARROWS - 1, **group) is None
    # 同じずれでも、本数が増えれば確かになる
    assert is_off_center(count=100, **group) is True


def test_steadiness_uses_only_complete_ends(client: TestClient, shoot) -> None:
    # 3 本のエンドの合計: 30, 24, 18, 12。途中でやめたエンド(9)は数えない
    shoot([[10, 10, 11], [8, 8, 8], [6, 6, 6], [4, 4, 4], [9]])
    shoot([[5, 5]])

    three, two = client.get(URL).json()["steadiness"]

    assert (three["end_size"], three["end_count"], three["average"]) == (3, 4, 21)
    assert (three["lower"], three["upper"]) == (16.5, 25.5)
    assert (two["end_size"], two["end_count"], two["lower"], two["upper"]) == (2, 1, 10, 10)


def test_ends_are_compared_by_their_order_in_the_round(client: TestClient, shoot) -> None:
    shoot([[9, 9], [8, 8], [3, 5]])
    shoot([[7, 7], [6, 6]])

    body = client.get(URL).json()

    assert [
        (row["number"], row["arrow_count"], row["average_score"]) for row in body["by_end"]
    ] == [
        (1, 4, 8),
        (2, 4, 7),
        (3, 2, 4),
    ]
    # 3 エンドのラウンドの真ん中(2 エンド目)は、前半にも後半にも入れない
    assert body["halves"] == {"first": 8, "second": 5}


def test_halves_need_arrows_on_both_sides(client: TestClient, shoot) -> None:
    shoot([[9, 9]])
    assert client.get(URL).json()["halves"] is None

    # エンド数の無い古い記録は、前半と後半に分けられない
    shoot([[9], [9]], round_size=None)
    assert client.get(URL).json()["halves"] is None


def test_conditions_are_listed_with_how_much_was_shot(client: TestClient, shoot) -> None:
    shoot([[9, 9]], game={"place": "A射場", "wind_speed": "strong"})
    shoot([[7]], game={"place": "A射場"})
    shoot([[10]], game={"place": "B射場", "venue": "indoor"})
    shoot([[1]])

    rows = client.get(URL).json()["conditions"]

    assert [
        (row["condition"], row["value"], row["game_count"], row["arrow_count"]) for row in rows
    ] == [
        ("place", "A射場", 2, 3),
        ("place", "B射場", 1, 1),
        ("venue", "indoor", 1, 1),
        ("wind_speed", "strong", 1, 2),
    ]
    assert rows[0]["average_score"] == pytest.approx(25 / 3)


def test_the_analysis_follows_the_filters(client: TestClient, shoot) -> None:
    shoot([[9, 9]], game={"weather": "sunny"})
    shoot([[5]], distance_m=70)
    shoot([[1]], game={"recorded_at": date(2025, 1, 1)})

    def arrows(**params) -> int:
        body = client.get(URL, params=params).json()
        # 絞り込みは、どの分析にも同じように効く
        assert sum(row["arrow_count"] for row in body["groups"]) == body["arrow_count"]
        assert sum(row["arrow_count"] for row in body["by_end"]) == body["arrow_count"]
        assert sum(row["end_count"] * row["end_size"] for row in body["steadiness"]) == (
            body["arrow_count"]
        )
        return body["arrow_count"]

    assert arrows() == 4
    assert arrows(distance_m=70) == 1
    assert arrows(weather="sunny") == 2
    assert arrows(start="2026-01-01") == 3
    assert arrows(end="2025-12-31") == 1


def test_deleted_and_other_peoples_arrows_are_not_analysed(
    client: TestClient, shoot, factories
) -> None:
    shoot([[9]], game={"deleted_at": DAY})
    shoot([[9]], deleted_at=DAY)
    shoot([[9]], game={"user": factories.UserFactory()})

    assert client.get(URL).json()["arrow_count"] == 0
