"""AI の利用の料金の決まり。額はドル、月は日本時間の 1 日から。

- 回数は、書けて残ったものだけを数える。どの機能も 1 回。無料で開けてある人の分は数えない
- 無料枠は一人、月に FREE_USES_PER_MONTH 回
- サブスクは、その月の回数(無料枠の分も含む)に応じて PRICE_TIERS の段が決まる。使うほど 1 回あたりは
  安くなり、こちらに残る額は増える。使わなかった月も、いちばん下の段はかかる
- 払う人が選んだ上限(max_usd)より上の段には上がらず、その段の回数で止まる
- 組織が払うときは、その月に組織の分を使った人それぞれの段を足す
"""

from collections.abc import Sequence
from dataclasses import dataclass
from enum import StrEnum

AI_FUNDING_MAX_LENGTH = 16

FREE_USES_PER_MONTH = 10


@dataclass(frozen=True)
class PriceTier:
    # この回数まで。None なら終わりまで(一日の上限はある。core/ai_jobs.py)
    max_uses: int | None
    monthly_usd: int


# 段を変えるときは、段の上限まで使っても手数料と API の費用を引いて残るようにする
PRICE_TIERS = (
    PriceTier(15, 1),
    PriceTier(30, 2),
    PriceTier(60, 3),
    PriceTier(100, 4),
    PriceTier(None, 5),
)
MIN_MONTHLY_USD = PRICE_TIERS[0].monthly_usd
MAX_MONTHLY_USD = PRICE_TIERS[-1].monthly_usd


class AiFunding(StrEnum):
    """AI の利用の費用を、何でまかなうか。"""

    # 本人か所属の組織に、無料で開けてある
    COMPLIMENTARY = "complimentary"
    FREE = "free"
    ORGANIZATION = "organization"
    SUBSCRIPTION = "subscription"


def monthly_price_usd(uses: int) -> int:
    """その月に uses 回使った人の月額。"""
    for tier in PRICE_TIERS:
        if tier.max_uses is None or uses <= tier.max_uses:
            return tier.monthly_usd
    raise AssertionError("PRICE_TIERS の最後の段は max_uses が None")


@dataclass(frozen=True)
class Spending:
    """一人が、あるサブスクでその月に使った回数(無料枠の分も含む)と、一人の上限。"""

    uses: int
    max_usd: int

    @property
    def can_use(self) -> bool:
        return monthly_price_usd(self.uses + 1) <= self.max_usd

    @property
    def raises_to_usd(self) -> int | None:
        """次の一回で段が上がるなら、上がったあとの月額。"""
        price = monthly_price_usd(self.uses + 1)
        return price if self.can_use and price > monthly_price_usd(self.uses) else None


@dataclass(frozen=True)
class Bill:
    """一か月の請求。user_uses は、払う人それぞれの回数。"""

    user_uses: Sequence[int]
    max_usd: int

    @property
    def user_count(self) -> int:
        return len(self.user_uses)

    @property
    def uses(self) -> int:
        return sum(self.user_uses)

    @property
    def top_price_usd(self) -> int:
        """いちばん使った人の月額。"""
        return max(map(self._price, self.user_uses), default=MIN_MONTHLY_USD)

    @property
    def total_usd(self) -> int:
        return sum(map(self._price, self.user_uses))

    def _price(self, uses: int) -> int:
        # 同時に頼むと、上限の回数を一つ超えることがある。超えた分は請求しない
        return min(monthly_price_usd(uses), self.max_usd)
