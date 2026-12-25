from datetime import date
from enum import StrEnum

from app.core.conditions import Venue, Weather, WindDirection, WindSpeed
from app.schemas.base import ResponseModel


class ScoreStatistics(ResponseModel):
    """Min/max/average/median over a set of scores within a period."""

    count: int
    total: int
    min: int | None = None
    max: int | None = None
    average: float | None = None
    median: float | None = None


class GameKindOptions(ResponseModel):
    """統計の絞り込みに選べる種別の値(利用者の記録にあるもの)。"""

    bow_types: list[str]
    distances_m: list[int]
    target_types: list[str]
    end_sizes: list[int]
    round_sizes: list[int]
    game_sizes: list[int]
    places: list[str]
    venues: list[Venue]
    weathers: list[Weather]
    wind_speeds: list[WindSpeed]
    wind_directions: list[WindDirection]


class RoundScoreSummary(ResponseModel):
    round_id: int
    game_id: int
    number: int
    recorded_at: date
    arrow_count: int
    total_score: int
    average_score: float | None = None


class EndScoreSummary(ResponseModel):
    end_id: int
    round_id: int
    number: int
    recorded_at: date
    arrow_count: int
    total_score: int
    average_score: float | None = None


class RankingMetric(StrEnum):
    """ランキングの順位を決める値。"""

    TOTAL_SCORE = "total_score"
    AVERAGE_ROUND_SCORE = "average_round_score"
    AVERAGE_POINT_SCORE = "average_point_score"


class RankedUser(ResponseModel):
    """ランキングに載せる利用者。名前だけを見せ、生年月日・所属などのプロフィールは載せない
    (ランキングは公開していても、プロフィールは非公開の人がいる)。"""

    id: int
    name: str
    # プロフィールを見る人に見せているか。false ならプロフィールへのリンクを出さない
    profile_visible: bool


class UserRanking(ResponseModel):
    """metric の値が高い順の、利用者の順位。"""

    rank: int
    user: RankedUser
    # metric の値。total_score なら合計点、平均なら平均点。
    value: float
    round_count: int
    arrow_count: int
