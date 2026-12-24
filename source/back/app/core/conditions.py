"""ゲームをした時の状況(屋内外・天気・風)。どれも、本人が選ばなければ null。

ゲームごとに一つ持つ。選択肢はフロントの scoreConfig.ts の VENUES などと揃える。
"""

from enum import StrEnum


class Venue(StrEnum):
    OUTDOOR = "outdoor"
    INDOOR = "indoor"


class Weather(StrEnum):
    SUNNY = "sunny"
    CLOUDY = "cloudy"
    RAIN = "rain"
    SNOW = "snow"


class WindSpeed(StrEnum):
    CALM = "calm"
    LIGHT = "light"
    MODERATE = "moderate"
    STRONG = "strong"


class WindDirection(StrEnum):
    """風の来る方。的に向かって立つ射手から見る。"""

    HEAD = "head"
    TAIL = "tail"
    LEFT = "left"
    RIGHT = "right"
    # 吹く向きが定まらない
    SHIFTING = "shifting"


CONDITION_MAX_LENGTH = 16
