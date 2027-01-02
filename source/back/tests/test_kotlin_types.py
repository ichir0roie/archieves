import json

import pytest

from tools import dump_kotlin_types
from tools.dump_openapi import OPENAPI_PATH


def test_kotlin_types_are_up_to_date():
    openapi = json.loads(OPENAPI_PATH.read_text(encoding="utf-8"))
    assert dump_kotlin_types.KOTLIN_PATH.read_text(encoding="utf-8") == dump_kotlin_types.render(
        openapi
    ), "openapi.json と Kotlin の型が食い違う。`python -m tools.dump_kotlin_types` で書き出し直す"


def test_unsupported_union_is_rejected():
    """二つの型のどちらかになる欄は Kotlin の型にできないので、黙って書き出さない"""
    with pytest.raises(ValueError, match="直せない"):
        dump_kotlin_types._kotlin_type({"anyOf": [{"type": "string"}, {"type": "integer"}]})
