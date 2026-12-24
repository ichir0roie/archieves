"""矢の集まり方の読み方。式の説明は docs/analysis-methods.md。"""

from math import hypot, sqrt

# これより少ない本数では、中心のずれを読まない
MIN_GROUP_ARROWS = 12
# 中心のずれが、たまたま出る大きさ(集まりの半径 ÷ √本数)の何倍を超えたら「ずれている」とみなすか。
# 2 倍を超えることは、真ん中を狙えていても 2% ほどしか起きない
OFF_CENTER_RATIO = 2


def is_off_center(
    *,
    count: int,
    center_x_cm: float | None,
    center_y_cm: float | None,
    spread_cm: float | None,
) -> bool | None:
    """集まりの中心のずれが、本数から見てたまたまとは言いにくい大きさか。矢が足りなければ None。"""
    if (
        count < MIN_GROUP_ARROWS
        or center_x_cm is None
        or center_y_cm is None
        or spread_cm is None
    ):
        return None
    return hypot(center_x_cm, center_y_cm) > OFF_CENTER_RATIO * spread_cm / sqrt(count)
