"""MCP(Model Context Protocol)のサーバー。

Claude・ChatGPT・Cursor などの AI が、本人のトークンで繋いで使う。
Streamable HTTP の POST に JSON で答えるだけにする(SSE の流し・セッションは持たない。
どのクライアントも JSON の応答を受けられる)。ツールは、この API の REST を中から呼び直す。
トークンで通る範囲(本人の記録を読む・AI コメントを書く)も、入力の検証も、REST と同じになる。
"""

import json
from collections.abc import Awaitable, Callable
from dataclasses import dataclass, field
from datetime import datetime
from typing import Any
from urllib.parse import urlencode

from app.agent.guide import mcp_instructions
from app.core.comments import MAX_AI_COMMENT_LENGTH
from app.core.conditions import Venue, Weather, WindDirection, WindSpeed
from app.core.diary import MAX_DIARY_IMPORT_COUNT, MAX_DIARY_LENGTH

# 新しい順。クライアントが言うバージョンがこの中にあればそれで、無ければ先頭で答える
PROTOCOL_VERSIONS = (
    "2025-06-18",
    "2025-03-26",
    "2024-11-05",
)
SERVER_INFO = {"name": "archieves", "title": "archieves(アーチェリーのスコア)", "version": "1"}

# JSON-RPC のエラーの番号
PARSE_ERROR = -32700
INVALID_REQUEST = -32600
METHOD_NOT_FOUND = -32601
INVALID_PARAMS = -32602


@dataclass(frozen=True)
class ApiRequest:
    """ツールが呼び直す REST の要求。path は /api/v1 から下"""

    method: str
    path: str
    query: dict[str, Any] = field(default_factory=dict)
    body: dict[str, Any] | None = None


@dataclass(frozen=True)
class ApiResponse:
    status: int
    data: Any


type CallApi = Callable[[ApiRequest], Awaitable[ApiResponse]]


class ToolArgumentError(ValueError):
    """ツールの引数が足りない・型が違う。AI が直せるよう、ツールの失敗として返す"""


def _int(args: dict[str, Any], name: str) -> int:
    value = args.get(name)
    if isinstance(value, bool) or not isinstance(value, int):
        raise ToolArgumentError(f"{name} には整数を渡す")
    return value


def _optional(args: dict[str, Any], *names: str) -> dict[str, Any]:
    return {name: args[name] for name in names if args.get(name) is not None}


DATE_SCHEMA = {"type": "string", "format": "date", "description": "YYYY-MM-DD(日本時間の日付)"}


# 統計の絞り込み(GET /statistics の query と同じ名前)
STATISTICS_FILTERS: dict[str, Any] = {
    "start": DATE_SCHEMA,
    "end": DATE_SCHEMA,
    "bow_type": {"type": "string"},
    "distance_m": {"type": "integer"},
    "target_type": {"type": "string"},
    "place": {"type": "string"},
    "venue": {"type": "string", "enum": list(Venue)},
    "weather": {"type": "string", "enum": list(Weather)},
    "wind_speed": {"type": "string", "enum": list(WindSpeed)},
    "wind_direction": {"type": "string", "enum": list(WindDirection)},
}


@dataclass(frozen=True)
class Tool:
    name: str
    title: str
    description: str
    input_schema: dict[str, Any]
    to_request: Callable[[dict[str, Any]], ApiRequest]
    read_only: bool = True

    def describe(self) -> dict[str, Any]:
        return {
            "name": self.name,
            "title": self.title,
            "description": self.description,
            "inputSchema": self.input_schema,
            "annotations": {
                "readOnlyHint": self.read_only,
                "destructiveHint": False,
                "idempotentHint": True,
                "openWorldHint": False,
            },
        }


def _object(properties: dict[str, Any] | None = None, required: list[str] | None = None) -> dict:
    return {
        "type": "object",
        "properties": properties or {},
        "required": required or [],
        "additionalProperties": False,
    }


TOOLS = [
    Tool(
        name="get_profile",
        title="本人",
        description="接続している本人(名前・所属の id・公開範囲)。",
        input_schema=_object(),
        to_request=lambda args: ApiRequest("GET", "/users/me"),
    ),
    Tool(
        name="list_game_sheets",
        title="ゲームの記録(丸ごと)",
        description=(
            "ゲームの記録(ラウンド・エンド・矢・コメント・AIコメント)を丸ごと、新しい順に返す。"
            "recorded_on でその日のゲーム、until でその日まで(その日を含む)の直近 limit ゲーム。"
            "その日のスコアを直近と比べるときは、recorded_on と until+limit=30 の二回呼ぶ。"
        ),
        input_schema=_object(
            {
                "recorded_on": DATE_SCHEMA,
                "until": DATE_SCHEMA,
                "limit": {"type": "integer", "minimum": 1, "maximum": 100, "default": 30},
            }
        ),
        to_request=lambda args: ApiRequest(
            "GET",
            "/games/sheets",
            _optional(args, "recorded_on", "until", "limit"),
        ),
    ),
    Tool(
        name="get_game_sheet",
        title="一つのゲームの記録",
        description=(
            "game_id のゲームの記録(ラウンド・エンド・矢・コメント・AIコメント)を丸ごと返す。"
        ),
        input_schema=_object({"game_id": {"type": "integer"}}, ["game_id"]),
        to_request=lambda args: ApiRequest("GET", f"/games/{_int(args, 'game_id')}/sheet"),
    ),
    Tool(
        name="list_games",
        title="ゲームの一覧",
        description="ゲームの一覧(記録の中身なし。id・日付・弓など)。year でその年に絞る。",
        input_schema=_object({"year": {"type": "integer"}}),
        to_request=lambda args: ApiRequest(
            "GET",
            "/games",
            {**_optional(args, "year"), "limit": 10000},
        ),
    ),
    Tool(
        name="list_game_years",
        title="ゲームのある年",
        description="ゲームのある年。新しい年が先。",
        input_schema=_object(),
        to_request=lambda args: ApiRequest("GET", "/games/years"),
    ),
    Tool(
        name="list_game_scores",
        title="年内のゲームごとの点",
        description="year の年のゲームごとの合計点・エンド平均・矢の平均。",
        input_schema=_object({"year": {"type": "integer"}}, ["year"]),
        to_request=lambda args: ApiRequest("GET", "/games/scores", {"year": _int(args, "year")}),
    ),
    Tool(
        name="get_score_statistics",
        title="期間の集計",
        description=(
            "期間(start〜end、両端を含む)の点の集計(件数・合計・最小・最大・平均・中央値)。"
            "target は rounds(ラウンドの合計)・ends(エンドの合計)・points(矢一本)。"
            "bow_type・distance_m・target_type・place(場所の名前)・venue(屋内外)・weather(天気)・"
            "wind_speed(風の強さ)・wind_direction(射手から見た風の来る方)で種別を絞れる。"
        ),
        input_schema=_object(
            {
                "target": {"type": "string", "enum": ["rounds", "ends", "points"]},
                **STATISTICS_FILTERS,
            },
            ["target"],
        ),
        to_request=lambda args: ApiRequest(
            "GET",
            f"/statistics/{_target(args)}/summary",
            _optional(args, *STATISTICS_FILTERS),
        ),
    ),
    Tool(
        name="get_score_analysis",
        title="改善のための分析",
        description=(
            "期間(start〜end、両端を含む)の矢の分析。distribution(点ごとの本数。11 が X、0 が M)、"
            "groups(弓・距離・的ごとの矢の集まり方。center_x_cm・center_y_cm は的の中心からのずれで"
            "右と下が正、spread_cm はおよそ 6 割の矢が入る半径、is_off_center は中心のずれが"
            "たまたまとは言いにくいか)、steadiness(一エンドの合計の、真ん中の半分が入る幅)、"
            "by_end(何エンド目かごとの矢一本の平均)、halves(ラウンドの前半と後半の平均)、"
            "conditions(場所・天気・風ごとの平均)。絞り込みは get_score_statistics と同じ。"
        ),
        input_schema=_object(STATISTICS_FILTERS),
        to_request=lambda args: ApiRequest(
            "GET",
            "/statistics/analysis",
            _optional(args, *STATISTICS_FILTERS),
        ),
    ),
    Tool(
        name="list_diaries",
        title="日記",
        description="本人の日記。新しい順。year は日本時間の年、limit は件数。",
        input_schema=_object(
            {
                "year": {"type": "integer"},
                "limit": {"type": "integer", "minimum": 1},
            }
        ),
        to_request=lambda args: ApiRequest("GET", "/diaries", _optional(args, "year", "limit")),
    ),
    Tool(
        name="get_practice_goal",
        title="練習の目標",
        description=(
            "週の射数の目標(weekly_arrows)と、今週(week)・今月(month)の射数と目標、"
            "続けて達成している週の数(streak_weeks)、直近の週ごとの射数(recent_weeks。"
            "最後が今週)。射数は記録した矢の数。目標を決めていなければ goal は null。"
        ),
        input_schema=_object(),
        to_request=lambda args: ApiRequest("GET", "/practice-goal"),
    ),
    Tool(
        name="list_sight_marks",
        title="照準の目盛り帳",
        description=(
            "本人の照準の目盛り帳。弓の種類(bow_type)と距離(distance_m)ごとの、サイトの目盛りや"
            "ベアボウの弦を取る位置(value)・メモ(note)・合わせた日(recorded_on)。"
            "弓・距離ごとに新しい日が先で、先頭が今の値。"
        ),
        input_schema=_object(),
        to_request=lambda args: ApiRequest("GET", "/sight-marks"),
    ),
    Tool(
        name="import_diaries",
        title="日記を取り込む",
        description=(
            "別の所(メモ・ノート・他のアプリ)の日記を、書いた日時ごと本人の日記に取り込む。"
            f"一度に {MAX_DIARY_IMPORT_COUNT} 件まで。written_at は書いた日時(ISO 8601。"
            "タイムゾーンが無ければ日本時間、時刻が分からなければ T00:00:00)。"
            "同じ本文・同じ日時の日記が既にあれば飛ばすので、やり直しても二重にならない。"
        ),
        input_schema=_object(
            {
                "diaries": {
                    "type": "array",
                    "minItems": 1,
                    "maxItems": MAX_DIARY_IMPORT_COUNT,
                    "items": _object(
                        {
                            "body": {
                                "type": "string",
                                "minLength": 1,
                                "maxLength": MAX_DIARY_LENGTH,
                            },
                            "written_at": {
                                "type": "string",
                                "format": "date-time",
                                "description": "YYYY-MM-DDTHH:MM:SS(日本時間)",
                            },
                        },
                        ["body", "written_at"],
                    ),
                },
            },
            ["diaries"],
        ),
        to_request=lambda args: ApiRequest(
            "POST",
            "/diaries/import",
            body={"diaries": args.get("diaries")},
        ),
        read_only=False,
    ),
    Tool(
        name="write_ai_comment",
        title="AIコメントを書く",
        description=(
            "game_id のゲームに AIコメント(指摘・改善点)を書く。スコアの画面の最後に出る。"
            "あれば上書きする。画面はマークダウンを解釈しないので、"
            "【見出し】と「・」の箇条書きの、ただの文で書く。"
        ),
        input_schema=_object(
            {
                "game_id": {"type": "integer"},
                "body": {"type": "string", "minLength": 1, "maxLength": MAX_AI_COMMENT_LENGTH},
            },
            ["game_id", "body"],
        ),
        to_request=lambda args: ApiRequest(
            "PUT",
            f"/games/{_int(args, 'game_id')}/ai-comment",
            body={"body": args.get("body")},
        ),
        read_only=False,
    ),
    Tool(
        name="get_today_menu",
        title="今日のメニュー",
        description=(
            "今日(menu_date、日本時間)のメニュー(menu の body)と、書いた人(author)。"
            "まだ書いていなければ menu は null。status・can_request はアプリの画面のためのもの。"
        ),
        input_schema=_object(),
        to_request=lambda args: ApiRequest("GET", "/today-menu"),
    ),
    Tool(
        name="list_past_menus",
        title="前の日までのメニュー",
        description=(
            "昨日までに AI が書いた「今日のメニュー」を、新しい順に limit 件(省くと 30 件)返す。"
            "今日のメニューを、前のメニューの続きにするときに読む。"
            "before を渡すと、その日より前の分を返す。"
        ),
        input_schema=_object(
            {
                "before": DATE_SCHEMA,
                "limit": {"type": "integer", "minimum": 1},
            }
        ),
        to_request=lambda args: ApiRequest(
            "GET",
            "/today-menus",
            _optional(args, "before", "limit"),
        ),
    ),
    Tool(
        name="write_today_menu",
        title="今日のメニューを書く",
        description=(
            "今日(日本時間)の練習の目標・気をつけること・練習の流れを書く。"
            "アプリのホームの「今日のメニュー」に出る。あれば上書きする。"
            "先に list_game_sheets と list_diaries で直近の記録と日記を読む。"
            "画面はマークダウンを解釈しないので、【見出し】と「・」の箇条書きの、ただの文で書く。"
        ),
        input_schema=_object(
            {"body": {"type": "string", "minLength": 1, "maxLength": MAX_AI_COMMENT_LENGTH}},
            ["body"],
        ),
        to_request=lambda args: ApiRequest("PUT", "/today-menu", body={"body": args.get("body")}),
        read_only=False,
    ),
]
TOOLS_BY_NAME = {tool.name: tool for tool in TOOLS}


def _target(args: dict[str, Any]) -> str:
    target = args.get("target")
    if target not in ("rounds", "ends", "points"):
        raise ToolArgumentError("target は rounds・ends・points のどれか")
    return target


def _result(message_id: Any, result: dict[str, Any]) -> dict[str, Any]:
    return {"jsonrpc": "2.0", "id": message_id, "result": result}


def error(message_id: Any, code: int, message: str) -> dict[str, Any]:
    return {"jsonrpc": "2.0", "id": message_id, "error": {"code": code, "message": message}}


def _tool_result(text: str, *, is_error: bool = False) -> dict[str, Any]:
    return {"content": [{"type": "text", "text": text}], "isError": is_error}


async def _call_tool(params: dict[str, Any], call_api: CallApi) -> dict[str, Any] | str:
    """ツールの結果。名前が無いツールなら、JSON-RPC のエラーにする文を返す"""
    tool = TOOLS_BY_NAME.get(params.get("name", ""))
    if tool is None:
        return f"Unknown tool: {params.get('name')}"
    args = params.get("arguments") or {}
    if not isinstance(args, dict):
        return _tool_result("arguments はオブジェクトで渡す", is_error=True)
    try:
        request = tool.to_request(args)
    except ToolArgumentError as exc:
        return _tool_result(str(exc), is_error=True)
    response = await call_api(request)
    text = json.dumps(response.data, ensure_ascii=False)
    if response.status >= 400:
        return _tool_result(f"HTTP {response.status}: {text}", is_error=True)
    return _tool_result(text)


async def handle(message: Any, call_api: CallApi, now: datetime) -> dict[str, Any] | None:
    """JSON-RPC の一つのメッセージに答える。通知(id の無いもの)には答えない(None)"""
    if not isinstance(message, dict) or message.get("jsonrpc") != "2.0":
        return error(None, INVALID_REQUEST, "Invalid Request")
    if "id" not in message:
        return None
    message_id = message["id"]
    method = message.get("method")
    params = message.get("params") or {}
    if not isinstance(params, dict):
        return error(message_id, INVALID_PARAMS, "params must be an object")

    match method:
        case "initialize":
            requested = params.get("protocolVersion")
            return _result(
                message_id,
                {
                    "protocolVersion": (
                        requested if requested in PROTOCOL_VERSIONS else PROTOCOL_VERSIONS[0]
                    ),
                    "capabilities": {"tools": {"listChanged": False}},
                    "serverInfo": SERVER_INFO,
                    "instructions": mcp_instructions(now),
                },
            )
        case "ping":
            return _result(message_id, {})
        case "tools/list":
            return _result(message_id, {"tools": [tool.describe() for tool in TOOLS]})
        case "tools/call":
            result = await _call_tool(params, call_api)
            if isinstance(result, str):
                return error(message_id, INVALID_PARAMS, result)
            return _result(message_id, result)
        case _:
            return error(message_id, METHOD_NOT_FOUND, f"Method not found: {method}")


async def call_asgi(
    app: Callable[..., Awaitable[None]],
    request: ApiRequest,
    headers: dict[str, str],
    prefix: str,
) -> ApiResponse:
    """ASGI のアプリ(この API 自身)を、同じプロセスの中で HTTP の要求として呼ぶ。

    httpx などを本番の依存に足さずに済ませるため、ASGI の scope を手で組む。
    """
    body = b"" if request.body is None else json.dumps(request.body).encode()
    path = prefix + request.path
    raw_headers = [(name.lower().encode(), value.encode()) for name, value in headers.items()]
    if request.body is not None:
        raw_headers.append((b"content-type", b"application/json"))
    scope = {
        "type": "http",
        "asgi": {"version": "3.0"},
        "http_version": "1.1",
        "method": request.method,
        "scheme": "http",
        "path": path,
        "raw_path": path.encode(),
        "query_string": urlencode(request.query, doseq=True).encode(),
        "root_path": "",
        "headers": raw_headers,
        "client": ("127.0.0.1", 0),
        "server": ("archieves-mcp", 80),
    }
    # 本文を一度渡したら、あとは切れたことにする
    messages = iter([{"type": "http.request", "body": body, "more_body": False}])

    async def receive() -> dict[str, Any]:
        return next(messages, {"type": "http.disconnect"})

    status = 500
    chunks: list[bytes] = []

    async def send(message: dict[str, Any]) -> None:
        nonlocal status
        if message["type"] == "http.response.start":
            status = message["status"]
        elif message["type"] == "http.response.body":
            chunks.append(message.get("body", b""))

    await app(scope, receive, send)
    raw = b"".join(chunks)
    try:
        data = json.loads(raw) if raw else None
    except ValueError:
        data = raw.decode(errors="replace")
    return ApiResponse(status, data)
