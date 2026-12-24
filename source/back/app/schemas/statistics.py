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


class ScoreCount(ResponseModel):
    """点ごとの矢の数。"""

    # 11 が X、0 が M(外れ)
    score: int
    count: int


class ArrowGroup(ResponseModel):
    """弓・距離・的ごとの、矢の集まり方。位置と幅は的の実寸の cm。"""

    bow_type: str | None
    distance_m: int
    target_type: str
    arrow_count: int
    average_score: float
    # 位置を記録した矢(外れは除く)。下の値はこの矢から出す。一本も無ければ null
    positioned_count: int
    # 集まりの中心の、的の中心からのずれ。右と下が正
    center_x_cm: float | None
    center_y_cm: float | None
    # 集まりの中心からの、矢の離れ方(二乗平均の平方根)。およそ 6 割の矢がこの半径に入る
    spread_cm: float | None
    # 中心のずれが、本数から見てたまたまとは言いにくい大きさか。矢が足りなければ null
    is_off_center: bool | None


class EndSteadiness(ResponseModel):
    """一エンドの合計の、いつもの幅。矢の数が揃ったエンドだけを、矢の数ごとに数える。"""

    end_size: int
    end_count: int
    average: float
    # 真ん中の半分のエンドが入る幅
    lower: float
    upper: float


class EndOrderScore(ResponseModel):
    """ラウンドの何エンド目かごとの、矢一本の平均。"""

    number: int
    arrow_count: int
    average_score: float


class RoundHalves(ResponseModel):
    """ラウンドの前半と後半の、矢一本の平均。エンド数が奇数なら真ん中のエンドは除く。"""

    first: float
    second: float


class AnalysisCondition(StrEnum):
    """統計で並べて比べる、ゲームの状況。値は games の列の名前。"""

    PLACE = "place"
    VENUE = "venue"
    WEATHER = "weather"
    WIND_SPEED = "wind_speed"
    WIND_DIRECTION = "wind_direction"


class ConditionScore(ResponseModel):
    """状況ごとの、矢一本の平均。書いていないゲームは入らない。"""

    condition: AnalysisCondition
    value: str
    game_count: int
    arrow_count: int
    average_score: float


class ScoreAnalysis(ResponseModel):
    """改善のための分析。手法の説明は docs/analysis-methods.md。"""

    arrow_count: int
    # X から M まで、0 本の点も並べる
    distribution: list[ScoreCount]
    # 矢の多い順
    groups: list[ArrowGroup]
    # エンドの多い順
    steadiness: list[EndSteadiness]
    by_end: list[EndOrderScore]
    # 前半と後半のどちらかに矢が無ければ null
    halves: RoundHalves | None
    conditions: list[ConditionScore]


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
