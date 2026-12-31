"""Claude API の単価。費用(ai_usages.cost_usd)を計算する。

https://platform.claude.com/docs/en/about-claude/pricing の 2026-12 の値。worker のモデル
(app/ai_worker.py の MODEL)を変えるときと、単価が変わったときに直す。
"""

import logging
from dataclasses import dataclass
from decimal import Decimal

logger = logging.getLogger(__name__)

MODEL_NAME_MAX_LENGTH = 64
_MILLION = Decimal(1_000_000)
# 5 分のキャッシュに書く入力は、ふつうの入力の 1.25 倍
_CACHE_WRITE_RATE = Decimal("1.25")


@dataclass(frozen=True)
class ModelPrice:
    """100 万トークンあたりのドル。"""

    input: Decimal
    output: Decimal
    cache_read: Decimal


_OPUS_5_5 = ModelPrice(Decimal(4), Decimal(20), Decimal("0.2"))
_OPUS_4 = ModelPrice(Decimal(5), Decimal(25), Decimal("0.5"))

# 断られたときに代わりに書くモデル(server-side fallback)は API が選ぶので、Opus を並べておく
MODEL_PRICES = {
    "claude-opus-5-6": _OPUS_5_5,
    "claude-opus-5-5": _OPUS_5_5,
    "claude-opus-5": _OPUS_4,
    "claude-opus-4-8": _OPUS_4,
    "claude-opus-4-7": _OPUS_4,
    "claude-opus-4-6": _OPUS_4,
}


def cost_usd(
    model: str,
    *,
    input_tokens: int,
    cache_write_tokens: int,
    cache_read_tokens: int,
    output_tokens: int,
) -> Decimal | None:
    """費用(ドル)。単価の分からないモデルなら None。"""
    price = MODEL_PRICES.get(model)
    if price is None:
        logger.warning(f"{model} の単価が app/core/ai_prices.py に無い")
        return None
    return (
        input_tokens * price.input
        + cache_write_tokens * price.input * _CACHE_WRITE_RATE
        + cache_read_tokens * price.cache_read
        + output_tokens * price.output
    ) / _MILLION
