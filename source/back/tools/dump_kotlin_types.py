"""openapi.json から、Android アプリが使う API の型(Kotlin)を書き出す。

    .venv/bin/python -m tools.dump_kotlin_types

アプリから呼べる口(管理者用の口を除く)の、要求と応答に出る型を全部書き出す(中で指している型も一緒に)。
使っていない型は、配る形のビルドで落ちる。
tests/test_kotlin_types.py が、書き出したものと今の openapi.json の食い違いを落とす。
"""

import json
import re
from pathlib import Path

from tools.dump_openapi import OPENAPI_PATH

REPO_ROOT = Path(__file__).resolve().parents[3]
KOTLIN_PATH = (
    REPO_ROOT / "source/android/app/src/main/kotlin/io/github/ichir0roie/archieves/api/ApiTypes.kt"
)

# アプリに画面を作らない口。管理者の画面は Web だけにある
SKIPPED_PATHS = (
    "/api/v1/admin/",
    "/api/v1/mcp",
)

HEADER = """\
// source/back の `python -m tools.dump_kotlin_types` が openapi.json から作る。手で直さない
package io.github.ichir0roie.archieves.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
"""

SCALARS = {
    "integer": "Int",
    "number": "Double",
    "boolean": "Boolean",
    "string": "String",
}

REF_PREFIX = "#/components/schemas/"


def _camel(name: str) -> str:
    return re.sub(r"_([a-z0-9])", lambda m: m[1].upper(), name)


def _kotlin_type(schema: dict) -> tuple[str, bool]:
    """Kotlin の型と、null がありえるか。"""
    if "$ref" in schema:
        return schema["$ref"].removeprefix(REF_PREFIX), False
    if "anyOf" in schema:
        options = [option for option in schema["anyOf"] if option.get("type") != "null"]
        if len(options) != 1:
            raise ValueError(f"Kotlin の型に直せない: {schema}")
        return _kotlin_type(options[0])[0], len(options) < len(schema["anyOf"])
    if schema.get("type") == "array":
        item, nullable = _kotlin_type(schema["items"])
        return f"List<{item}{'?' if nullable else ''}>", False
    if schema.get("type") == "object" and "additionalProperties" in schema:
        value, nullable = _kotlin_type(schema["additionalProperties"])
        return f"Map<String, {value}{'?' if nullable else ''}>", False
    if schema.get("type") in SCALARS:
        return SCALARS[schema["type"]], False
    raise ValueError(f"Kotlin の型に直せない: {schema}")


def _refs(schema: object) -> list[str]:
    if isinstance(schema, dict):
        own = [schema["$ref"].removeprefix(REF_PREFIX)] if "$ref" in schema else []
        return own + [name for value in schema.values() for name in _refs(value)]
    if isinstance(schema, list):
        return [name for value in schema for name in _refs(value)]
    return []


def _class(name: str, schema: dict) -> str:
    lines = []
    for key, value in schema["properties"].items():
        kotlin, nullable = _kotlin_type(value)
        # 応答から欄が消えても古いアプリが読めるよう、null がありえる欄は省いてよいことにする
        suffix = "? = null" if nullable else ""
        if _camel(key) != key:
            lines.append(f'    @SerialName("{key}")')
        lines.append(f"    val {_camel(key)}: {kotlin}{suffix},")
    return "\n".join(["@Serializable", f"data class {name}(", *lines, ")"])


def _declaration(name: str, schema: dict) -> str:
    if "enum" in schema:
        # enum にすると、サーバーに値が増えたときに古いアプリが応答ごと読めなくなる
        values = " / ".join(str(value) for value in schema["enum"])
        return f"/** {values} */\ntypealias {name} = String"
    return _class(name, schema)


def _roots(openapi: dict) -> list[str]:
    """アプリから呼べる口の、要求と、成功の応答に出る型。"""
    names = []
    for path, operations in openapi["paths"].items():
        if path.startswith(SKIPPED_PATHS):
            continue
        for operation in operations.values():
            names += _refs(operation.get("requestBody", {}))
            names += _refs(
                [
                    response
                    for status, response in operation.get("responses", {}).items()
                    if status.startswith("2")
                ]
            )
    return names


def render(openapi: dict) -> str:
    schemas = openapi["components"]["schemas"]
    names: set[str] = set()
    pending = _roots(openapi)
    while pending:
        name = pending.pop()
        if name not in names:
            names.add(name)
            pending += _refs(schemas[name])
    return "\n".join([HEADER, "\n\n".join(_declaration(n, schemas[n]) for n in sorted(names)), ""])


def main() -> None:
    KOTLIN_PATH.parent.mkdir(parents=True, exist_ok=True)
    KOTLIN_PATH.write_text(
        render(json.loads(OPENAPI_PATH.read_text(encoding="utf-8"))), encoding="utf-8"
    )
    print(KOTLIN_PATH)


if __name__ == "__main__":
    main()
