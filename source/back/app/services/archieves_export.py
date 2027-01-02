"""このアプリの記録を SQLite のファイルに書き出し、また取り込む。

ファイルは他のアプリや AI がそのまま読めるよう、何がどの単位で入っていて、表どうしがどう繋がるかを
ファイルの中に持たせる(`_about`・`_columns` の表と、`sqlite_master.sql` に残る CREATE 文の
コメント)。
形を変えたら `FORMAT_VERSION` を上げ、取り込み側で古いバージョンをどう読むかを決める。
"""

from __future__ import annotations

import os
import sqlite3
import tempfile
from dataclasses import dataclass
from datetime import date, datetime
from enum import StrEnum

from pydantic import ValidationError
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.conditions import Venue, Weather, WindDirection, WindSpeed
from app.core.diary import MAX_DIARY_LENGTH
from app.core.places import PLACE_MAX_LENGTH
from app.core.practice_goals import week_start
from app.core.scoring import MAX_ARROW_DIAMETER_MM, MIN_ARROW_DIAMETER_MM, MISS_SCORE
from app.core.target_types import current_target_type_id
from app.core.timezone import JST
from app.crud import diary as diary_crud
from app.crud import practice_goal as practice_goal_crud
from app.crud import sight_mark as sight_mark_crud
from app.crud.game import point_cm
from app.db import Diary, End, Game, Point, PracticeGoal, Round, SightMark
from app.db.models.comment_model import EndComment, GameComment, RoundComment
from app.schemas.practice_goal import PracticeGoalWrite
from app.schemas.sight_mark import SightMarkWrite
from app.services.legacy_import import ImportSummary, number_shifts

FORMAT_NAME = "archieves-export"
# 1: 最初の形。2: points.shot_at・games.arrow_diameter_px を足した(1 のファイルは NULL として読む)。
# 3: games.all_in を足した(2 までのファイルは 0 として読む)。
# 4: games.backfilled を足した(3 までのファイルは 0 として読む)。
# 5: games.arrow_diameter_px を arrow_diameter_mm に替えた(4 までのファイルは NULL として読む。px は
# 端末ごとに mm との比が違うので直せない)
# 6: points.x・y を NULL にできるようにした(数字だけの入力。5 までのファイルはそのまま読める)
# 7: games.place を足した(6 までのファイルは NULL として読む)
# 8: games.venue・weather・wind_speed・wind_direction を足した(7 までのファイルは NULL として読む)
# 9: diaries・sight_marks・practice_goals の表を足した(8 までのファイルには無いものとして読む)
FORMAT_VERSION = 9


@dataclass(frozen=True)
class Column:
    name: str
    ddl: str
    unit: str
    description: str


@dataclass(frozen=True)
class Table:
    name: str
    description: str
    columns: tuple[Column, ...]
    foreign_key: tuple[str, str] | None = None


TABLES: tuple[Table, ...] = (
    Table(
        "games",
        "ゲーム。ある日に行った練習または試合の一回分。1 つ以上のラウンドから成る。",
        (
            Column(
                "id",
                "INTEGER PRIMARY KEY",
                "",
                "このファイルの中だけで通じる id",
            ),
            Column(
                "recorded_at",
                "TEXT NOT NULL",
                "日付(YYYY-MM-DD、日本時間)",
                "行った日",
            ),
            Column(
                "game_size",
                "INTEGER",
                "ラウンドの数",
                "記録を始める前に決めたラウンドの数。不明なら NULL",
            ),
            Column(
                "bow_type",
                "TEXT",
                "",
                "弓の種類(recurve・compound・barebow など、または自由入力)。不明なら NULL",
            ),
            Column(
                "arrow_diameter_mm",
                "INTEGER",
                "mm",
                "矢の直径。記入画面は的の大きさとの比で画面の px に直し(四捨五入)、その円が帯の線に"
                "かかれば高い方(インサイドアウトなら低い方)の点にした。設定する前の記録は NULL",
            ),
            Column(
                "all_in",
                "INTEGER NOT NULL DEFAULT 0",
                "0 か 1",
                "1 ならインサイドアウト。矢が帯に完全に入らなければその帯の点にせず、"
                "線にかかれば低い方の点にした",
            ),
            Column(
                "backfilled",
                "INTEGER NOT NULL DEFAULT 0",
                "0 か 1",
                "1 ならあとから入力。日付を決めて入れたので、ラウンド・エンド・矢の日付は"
                "ゲームの日付、矢の shot_at はその日の 0 時(入れた端末の時間帯)にそろえてある",
            ),
            Column(
                "place",
                "TEXT",
                "",
                "した場所の名前(射場など、本人の自由入力)。書いていなければ NULL",
            ),
            Column(
                "venue",
                "TEXT",
                "",
                "屋内外。outdoor(屋外)・indoor(屋内)。選んでいなければ NULL",
            ),
            Column(
                "weather",
                "TEXT",
                "",
                "天気。sunny・cloudy・rain・snow。選んでいなければ NULL",
            ),
            Column(
                "wind_speed",
                "TEXT",
                "",
                "風の強さ。calm(無風)・light・moderate・strong。選んでいなければ NULL",
            ),
            Column(
                "wind_direction",
                "TEXT",
                "",
                "的に向かう射手から見た、風の来る方。head(向かい風)・tail(追い風)・left(左から)・"
                "right(右から)・shifting(定まらない)。選んでいなければ NULL",
            ),
        ),
    ),
    Table(
        "rounds",
        "ラウンド。距離と的を決めて射つ一続き。1 つ以上のエンドから成る。",
        (
            Column(
                "id",
                "INTEGER PRIMARY KEY",
                "",
                "このファイルの中だけで通じる id",
            ),
            Column(
                "game_id",
                "INTEGER NOT NULL",
                "",
                "games.id",
            ),
            Column(
                "number",
                "INTEGER NOT NULL",
                "番号(1 始まり)",
                "ゲームの中での順番",
            ),
            Column(
                "recorded_at",
                "TEXT NOT NULL",
                "日付(YYYY-MM-DD、日本時間)",
                "行った日",
            ),
            Column(
                "end_size",
                "INTEGER NOT NULL",
                "本",
                "1 エンドに射つ矢の数",
            ),
            Column(
                "round_size",
                "INTEGER",
                "エンドの数",
                "このラウンドで射つ予定のエンドの数。不明なら NULL",
            ),
            Column(
                "distance_m",
                "INTEGER NOT NULL",
                "m",
                "的までの距離",
            ),
            Column(
                "target_type",
                "TEXT NOT NULL",
                "",
                "的の種類。122cm・80cm・40cm、または取り込んだ古い記録の '<直径>cm'(92cm など)",
            ),
        ),
        ("game_id", "games(id)"),
    ),
    Table(
        "ends",
        "エンド。続けて射つ数本の矢のまとまり。",
        (
            Column(
                "id",
                "INTEGER PRIMARY KEY",
                "",
                "このファイルの中だけで通じる id",
            ),
            Column(
                "round_id",
                "INTEGER NOT NULL",
                "",
                "rounds.id",
            ),
            Column(
                "number",
                "INTEGER NOT NULL",
                "番号(1 始まり)",
                "ラウンドの中での順番",
            ),
            Column(
                "recorded_at",
                "TEXT NOT NULL",
                "日付(YYYY-MM-DD、日本時間)",
                "行った日",
            ),
        ),
        ("round_id", "rounds(id)"),
    ),
    Table(
        "points",
        "矢 1 本の結果。",
        (
            Column(
                "id",
                "INTEGER PRIMARY KEY",
                "",
                "このファイルの中だけで通じる id",
            ),
            Column(
                "end_id",
                "INTEGER NOT NULL",
                "",
                "ends.id",
            ),
            Column(
                "number",
                "INTEGER NOT NULL",
                "番号(1 始まり)",
                "エンドの中での順番",
            ),
            Column(
                "score",
                "INTEGER NOT NULL",
                "リングの番号",
                "当たったリング。11 は X(10 点として数え、同点の比べにだけ使う)、"
                "0 は M(外れ、0 点)、1〜10 はその点",
            ),
            Column(
                "x",
                "REAL",
                "的の幅に対する割合(0〜1)",
                "当たった位置の横。的の左上が 0、右下が 1、中心が 0.5。"
                "x と y が両方 0、または NULL(数字だけの入力)なら位置を記録していない",
            ),
            Column(
                "y",
                "REAL",
                "的の高さに対する割合(0〜1)",
                "当たった位置の縦。下が大きい。x と同じ決まり",
            ),
            Column(
                "x_cm",
                "REAL",
                "cm",
                "中心からの横のずれ(右が正)。(x - 0.5) × 的の直径。"
                "位置が無い・的の大きさが分からないときは NULL",
            ),
            Column(
                "y_cm",
                "REAL",
                "cm",
                "中心からの縦のずれ(下が正)。x_cm と同じ決まり",
            ),
            Column(
                "recorded_at",
                "TEXT NOT NULL",
                "日付(YYYY-MM-DD、日本時間)",
                "行った日",
            ),
            Column(
                "shot_at",
                "TEXT",
                "日時(ISO 8601、時差付き)",
                "矢を記録した時刻。記入画面で記録した矢だけが持ち、それより前の記録・"
                "取り込んだ記録は NULL",
            ),
        ),
        ("end_id", "ends(id)"),
    ),
    Table(
        "game_comments",
        "ゲームに付けたメモ(ゲーム 1 つに 0 か 1 行)。",
        (
            Column(
                "game_id",
                "INTEGER PRIMARY KEY",
                "",
                "games.id",
            ),
            Column(
                "body",
                "TEXT NOT NULL",
                "",
                "メモの本文",
            ),
        ),
        ("game_id", "games(id)"),
    ),
    Table(
        "round_comments",
        "ラウンドに付けたメモ(ラウンド 1 つに 0 か 1 行)。",
        (
            Column(
                "round_id",
                "INTEGER PRIMARY KEY",
                "",
                "rounds.id",
            ),
            Column(
                "body",
                "TEXT NOT NULL",
                "",
                "メモの本文",
            ),
        ),
        ("round_id", "rounds(id)"),
    ),
    Table(
        "end_comments",
        "エンドに付けたメモ(エンド 1 つに 0 か 1 行)。",
        (
            Column(
                "end_id",
                "INTEGER PRIMARY KEY",
                "",
                "ends.id",
            ),
            Column(
                "body",
                "TEXT NOT NULL",
                "",
                "メモの本文",
            ),
        ),
        ("end_id", "ends(id)"),
    ),
    Table(
        "diaries",
        "日記。ゲームとは結び付かない。",
        (
            Column(
                "id",
                "INTEGER PRIMARY KEY",
                "",
                "このファイルの中だけで通じる id",
            ),
            Column(
                "written_at",
                "TEXT NOT NULL",
                "日時(ISO 8601、時差付き)",
                "書いた日時",
            ),
            Column(
                "body",
                "TEXT NOT NULL",
                "",
                "本文",
            ),
        ),
    ),
    Table(
        "sight_marks",
        "照準の目盛り帳。弓の種類と距離ごとの、その日の狙いの合わせ方。ゲームとは結び付かない。",
        (
            Column(
                "id",
                "INTEGER PRIMARY KEY",
                "",
                "このファイルの中だけで通じる id",
            ),
            Column(
                "bow_type",
                "TEXT NOT NULL",
                "",
                "弓の種類。games.bow_type と同じ決まり",
            ),
            Column(
                "distance_m",
                "INTEGER NOT NULL",
                "m",
                "的までの距離",
            ),
            Column(
                "value",
                "TEXT NOT NULL",
                "",
                "サイトの目盛り(ベアボウなら弦を取る位置)。本人の自由入力",
            ),
            Column(
                "note",
                "TEXT",
                "",
                "メモ。書いていなければ NULL",
            ),
            Column(
                "recorded_on",
                "TEXT NOT NULL",
                "日付(YYYY-MM-DD、日本時間)",
                "この目盛りにした日",
            ),
        ),
    ),
    Table(
        "practice_goals",
        "週の射数の目標の移り変わり。次の行の週の前まで効く。",
        (
            Column(
                "effective_from",
                "TEXT PRIMARY KEY",
                "日付(YYYY-MM-DD、日本時間)",
                "この目標が効き始める週の月曜",
            ),
            Column(
                "weekly_arrows",
                "INTEGER",
                "本",
                "一週間に射つ矢の数の目標。NULL なら、この週から目標をやめた",
            ),
        ),
    ),
)

ABOUT = {
    "format": FORMAT_NAME,
    "format_version": str(FORMAT_VERSION),
    "description": (
        "アーチェリーの記録アプリ archieves から書き出した、一人の利用者の記録。"
        "表と列の説明は _columns の表にあり、"
        "各表の CREATE 文(sqlite_master.sql)にも同じ説明をコメントで書いてある。"
    ),
    "relations": (
        "games 1—n rounds(rounds.game_id)、"
        "rounds 1—n ends(ends.round_id)、"
        "ends 1—n points(points.end_id)。"
        "game_comments・round_comments・end_comments は、"
        "それぞれ games・rounds・ends に 0..1 で付く。"
        "diaries・sight_marks・practice_goals は、ほかの表と繋がらない。"
    ),
    "how_to_total": (
        "ラウンドの合計点は、そのラウンドの ends に属す points の点の和。"
        "点は score が 11 なら 10、0 以下なら 0、それ以外は score。X の数は score = 11 の数。"
    ),
}


def _create_table_sql(table: Table) -> str:
    # 各列の説明を SQL のコメントにして CREATE 文に残す。sqlite_master.sql に原文のまま残るので、
    # _columns を知らない読み手でも表の形と一緒に説明を読める
    lines = [
        f"  {c.name} {c.ddl}, -- {c.description}" + (f"(単位: {c.unit})" if c.unit else "")
        for c in table.columns
    ]
    if table.foreign_key is not None:
        column, ref = table.foreign_key
        lines.append(f"  FOREIGN KEY ({column}) REFERENCES {ref}")
    else:
        # 最後の列の後ろのカンマを外す(コメントの前にある)
        lines[-1] = lines[-1].replace(", --", " --", 1)
    # 表の説明も括弧の中に置く。CREATE の前のコメントは sqlite_master.sql に残らない
    return (
        f"CREATE TABLE {table.name} ( -- {table.description}\n" + "\n".join(lines) + "\n)"
    )


def _write_schema(conn: sqlite3.Connection, exported_at: datetime) -> None:
    conn.execute(
        "CREATE TABLE _about (key TEXT PRIMARY KEY, value TEXT NOT NULL) -- このファイルの説明"
    )
    conn.executemany(
        "INSERT INTO _about VALUES (?, ?)",
        [*ABOUT.items(), ("exported_at", exported_at.isoformat())],
    )
    conn.execute(
        "CREATE TABLE _columns ("
        "table_name TEXT NOT NULL, "
        "column_name TEXT NOT NULL, "
        "unit TEXT NOT NULL, "
        "description TEXT NOT NULL, "
        "PRIMARY KEY (table_name, column_name)"
        ") -- 表と列の説明。column_name が '' の行は表そのものの説明"
    )
    for table in TABLES:
        conn.execute(_create_table_sql(table))
        conn.execute("INSERT INTO _columns VALUES (?, '', '', ?)", (table.name, table.description))
        conn.executemany(
            "INSERT INTO _columns VALUES (?, ?, ?, ?)",
            [(table.name, c.name, c.unit, c.description) for c in table.columns],
        )


def _insert(conn: sqlite3.Connection, table: str, rows) -> None:
    rows = [tuple(v.isoformat() if isinstance(v, date) else v for v in row) for row in rows]
    if not rows:
        return
    marks = ", ".join("?" * len(rows[0]))
    conn.executemany(f"INSERT INTO {table} VALUES ({marks})", rows)


def export_sqlite(s: Session, user_id: int) -> bytes:
    """本人の記録(消した game・round を除く)を SQLite のファイルにして返す。"""
    visible_games = select(Game.id).where(Game.user_id == user_id, Game.deleted_at.is_(None))
    visible_rounds = select(Round.id).where(
        Round.game_id.in_(visible_games),
        Round.deleted_at.is_(None),
    )
    visible_ends = select(End.id).where(End.round_id.in_(visible_rounds))

    queries = {
        "games": select(
            Game.id,
            Game.recorded_at,
            Game.game_size,
            Game.bow_type,
            Game.arrow_diameter_mm,
            Game.all_in,
            Game.backfilled,
            Game.place,
            Game.venue,
            Game.weather,
            Game.wind_speed,
            Game.wind_direction,
        )
        .where(Game.id.in_(visible_games))
        .order_by(Game.id),
        "rounds": select(
            Round.id,
            Round.game_id,
            Round.number,
            Round.recorded_at,
            Round.end_size,
            Round.round_size,
            Round.distance_m,
            Round.target_type,
        )
        .where(Round.id.in_(visible_rounds))
        .order_by(Round.id),
        "ends": select(End.id, End.round_id, End.number, End.recorded_at)
        .where(End.id.in_(visible_ends))
        .order_by(End.id),
        "points": select(
            Point.id,
            Point.end_id,
            Point.number,
            Point.score,
            Point.x,
            Point.y,
            Point.x_cm,
            Point.y_cm,
            Point.recorded_at,
            Point.shot_at,
        )
        .where(Point.end_id.in_(visible_ends))
        .order_by(Point.id),
        "game_comments": select(GameComment.game_id, GameComment.body).where(
            GameComment.game_id.in_(visible_games)
        ),
        "round_comments": select(RoundComment.round_id, RoundComment.body).where(
            RoundComment.round_id.in_(visible_rounds)
        ),
        "end_comments": select(EndComment.end_id, EndComment.body).where(
            EndComment.end_id.in_(visible_ends)
        ),
        "diaries": select(Diary.id, Diary.created_at, Diary.body)
        .where(Diary.user_id == user_id, Diary.deleted_at.is_(None))
        .order_by(Diary.created_at, Diary.id),
        "sight_marks": select(
            SightMark.id,
            SightMark.bow_type,
            SightMark.distance_m,
            SightMark.value,
            SightMark.note,
            SightMark.recorded_on,
        )
        .where(SightMark.user_id == user_id)
        .order_by(SightMark.id),
        "practice_goals": select(PracticeGoal.effective_from, PracticeGoal.weekly_arrows)
        .where(PracticeGoal.user_id == user_id)
        .order_by(PracticeGoal.effective_from),
    }

    # sqlite3 はファイルにしか書けないので、一時ファイルに書いて読み戻す
    fd, path = tempfile.mkstemp(suffix=".db")
    os.close(fd)
    try:
        conn = sqlite3.connect(path)
        try:
            _write_schema(conn, datetime.now(JST))
            for table, stmt in queries.items():
                _insert(conn, table, s.execute(stmt))
            conn.commit()
        finally:
            conn.close()
        with open(path, "rb") as f:
            return f.read()
    finally:
        os.remove(path)


def export_filename(today: date) -> str:
    return f"archieves-records-{today:%Y%m%d}.db"


def _read(conn: sqlite3.Connection, table: str) -> list[sqlite3.Row]:
    return conn.execute(f"SELECT * FROM {table} ORDER BY rowid").fetchall()


def _columns(conn: sqlite3.Connection, table: str) -> set[str]:
    """表の列の名前。古いバージョンのファイルに無い列を、行ごとでなく表ごとに一度だけ見分ける。"""
    return {row[1] for row in conn.execute(f"PRAGMA table_info({table})")}


def _arrow_diameter_mm(value: int | None) -> int | None:
    """ファイルの矢の直径。API で書けない値(範囲外)は、画面が扱えないので取り込まない。"""
    if value is not None and not MIN_ARROW_DIAMETER_MM <= value <= MAX_ARROW_DIAMETER_MM:
        raise ValueError(
            f"Malformed archieves export file: arrow_diameter_mm {value} is out of range"
        )
    return value


def _place(value: str | None) -> str | None:
    """ファイルの場所の名前。API と同じく、空白だけなら無し、列に入らない長さなら取り込まない。"""
    place = (value or "").strip()
    if len(place) > PLACE_MAX_LENGTH:
        raise ValueError("Malformed archieves export file: place is too long")
    return place or None


# games の、決まった値から選ぶ欄
_CONDITIONS: dict[str, type[StrEnum]] = {
    "venue": Venue,
    "weather": Weather,
    "wind_speed": WindSpeed,
    "wind_direction": WindDirection,
}


def _condition(name: str, value: str | None) -> str | None:
    """ファイルの状況の値。決まった値でなければ、画面が扱えないので取り込まない。"""
    if value is None:
        return None
    try:
        return _CONDITIONS[name](value)
    except ValueError as exc:
        raise ValueError(f"Malformed archieves export file: unknown {name} {value}") from exc


def _import_diaries(s: Session, rows: list[sqlite3.Row], user_id: int) -> int:
    """同じ本文・日時の日記が既にあれば飛ばす(書き出した本人に取り込み直しても二重にしない)。"""
    items: list[tuple[str, datetime]] = []
    for r in rows:
        body = r["body"]
        # SQLite は列の型を守らせないので、文字列でない値も入りうる
        if not isinstance(body, str) or not body.strip() or len(body) > MAX_DIARY_LENGTH:
            raise ValueError("Malformed archieves export file: diary is empty or too long")
        written_at = datetime.fromisoformat(r["written_at"])
        if written_at.tzinfo is None:
            written_at = written_at.replace(tzinfo=JST)
        items.append((body, written_at))
    imported, _ = diary_crud.import_diaries(s, user_id, items)
    return len(imported)


def _import_sight_marks(s: Session, rows: list[sqlite3.Row], user_id: int) -> int:
    """同じ弓・距離・日の行が既にあれば、今の値を残す(書き出したあとに直しているかもしれない)。"""
    marks = [
        SightMarkWrite(
            bow_type=r["bow_type"],
            distance_m=r["distance_m"],
            value=r["value"],
            note=r["note"],
            recorded_on=date.fromisoformat(r["recorded_on"]),
        )
        for r in rows
    ]
    return sum(sight_mark_crud.add_sight_mark(s, user_id, mark) for mark in marks)


def _import_practice_goals(s: Session, rows: list[sqlite3.Row], user_id: int) -> None:
    """同じ週の目標が既にあれば、今の値を残す。"""
    for r in rows:
        goal = PracticeGoalWrite(weekly_arrows=r["weekly_arrows"])
        practice_goal_crud.add_practice_goal(
            s,
            user_id,
            week_start(date.fromisoformat(r["effective_from"])),
            goal.weekly_arrows,
        )


def import_sqlite(s: Session, conn: sqlite3.Connection, user_id: int) -> ImportSummary:
    """`export_sqlite` のファイルを、本人の新しい記録として足す。

    id はファイルのものを使わず振り直す。
    """
    tables = {row[0] for row in conn.execute("SELECT name FROM sqlite_master WHERE type='table'")}
    if "_about" not in tables:
        raise ValueError("Not an archieves export file")
    about = dict(conn.execute("SELECT key, value FROM _about").fetchall())
    if about.get("format") != FORMAT_NAME:
        raise ValueError("Not an archieves export file")
    if int(about.get("format_version", "0")) > FORMAT_VERSION:
        raise ValueError(f"Unsupported export format version: {about.get('format_version')}")

    conn.row_factory = sqlite3.Row
    with s.begin_nested():
        try:
            game_columns = _columns(conn, "games")
            has_arrow_diameter = "arrow_diameter_mm" in game_columns
            has_all_in = "all_in" in game_columns
            has_backfilled = "backfilled" in game_columns
            has_place = "place" in game_columns
            conditions = [name for name in _CONDITIONS if name in game_columns]
            games: dict[int, Game] = {}
            for r in _read(conn, "games"):
                games[r["id"]] = Game(
                    user_id=user_id,
                    recorded_at=date.fromisoformat(r["recorded_at"]),
                    game_size=r["game_size"],
                    bow_type=r["bow_type"],
                    arrow_diameter_mm=(
                        _arrow_diameter_mm(r["arrow_diameter_mm"]) if has_arrow_diameter else None
                    ),
                    all_in=bool(r["all_in"]) if has_all_in else False,
                    backfilled=bool(r["backfilled"]) if has_backfilled else False,
                    place=_place(r["place"]) if has_place else None,
                    **{name: _condition(name, r[name]) for name in conditions},
                )
            s.add_all(games.values())
            s.flush()

            # 大会の情報を持っていた頃のファイルには matches の表もあるが、機能を消したので読まない
            # 番号が 0 始まり・外れが負の点のファイル(MyTargets の取り込みが直していなかったころに
            # 書き出したもの)も、保存の API が受ける形に直して入れる
            rounds: dict[int, Round] = {}
            round_rows = _read(conn, "rounds")
            shifts = number_shifts((r["game_id"], r["number"]) for r in round_rows)
            for r in round_rows:
                rounds[r["id"]] = Round(
                    game_id=games[r["game_id"]].id,
                    user_id=user_id,
                    number=r["number"] + shifts[r["game_id"]],
                    recorded_at=date.fromisoformat(r["recorded_at"]),
                    end_size=r["end_size"],
                    round_size=r["round_size"],
                    distance_m=r["distance_m"],
                    target_type=current_target_type_id(r["target_type"]),
                )
            s.add_all(rounds.values())
            s.flush()

            ends: dict[int, End] = {}
            round_of_end: dict[int, Round] = {}
            end_rows = _read(conn, "ends")
            shifts = number_shifts((r["round_id"], r["number"]) for r in end_rows)
            for r in end_rows:
                round_of_end[r["id"]] = rounds[r["round_id"]]
                ends[r["id"]] = End(
                    round_id=rounds[r["round_id"]].id,
                    user_id=user_id,
                    number=r["number"] + shifts[r["round_id"]],
                    recorded_at=date.fromisoformat(r["recorded_at"]),
                )
            s.add_all(ends.values())
            s.flush()

            has_shot_at = "shot_at" in _columns(conn, "points")
            points = []
            point_rows = _read(conn, "points")
            shifts = number_shifts((r["end_id"], r["number"]) for r in point_rows)
            for r in point_rows:
                shot_at = r["shot_at"] if has_shot_at else None
                # x_cm・y_cm はファイルの値を信じず、的の種類から計算し直す
                x_cm, y_cm = point_cm(round_of_end[r["end_id"]], r["x"], r["y"])
                points.append(
                    Point(
                        end_id=ends[r["end_id"]].id,
                        user_id=user_id,
                        number=r["number"] + shifts[r["end_id"]],
                        score=max(r["score"], MISS_SCORE),
                        x=r["x"],
                        y=r["y"],
                        x_cm=x_cm,
                        y_cm=y_cm,
                        recorded_at=date.fromisoformat(r["recorded_at"]),
                        shot_at=datetime.fromisoformat(shot_at) if shot_at else None,
                    )
                )
            s.add_all(points)

            s.add_all(
                GameComment(game_id=games[r["game_id"]].id, user_id=user_id, body=r["body"])
                for r in _read(conn, "game_comments")
            )
            s.add_all(
                RoundComment(round_id=rounds[r["round_id"]].id, user_id=user_id, body=r["body"])
                for r in _read(conn, "round_comments")
            )
            s.add_all(
                EndComment(end_id=ends[r["end_id"]].id, user_id=user_id, body=r["body"])
                for r in _read(conn, "end_comments")
            )
            s.flush()

            diaries = (
                _import_diaries(s, _read(conn, "diaries"), user_id) if "diaries" in tables else 0
            )
            sight_marks = (
                _import_sight_marks(s, _read(conn, "sight_marks"), user_id)
                if "sight_marks" in tables
                else 0
            )
            if "practice_goals" in tables:
                _import_practice_goals(s, _read(conn, "practice_goals"), user_id)
        # pydantic の ValidationError は ValueError の子だが、そのまま投げると 500 になる
        # (core/errors.py)。中身はファイルの値なので、ほかの壊れた行と同じ 400 にする
        except (
            AttributeError,
            KeyError,
            IndexError,
            TypeError,
            ValidationError,
            sqlite3.DatabaseError,
        ) as exc:
            raise ValueError(f"Malformed archieves export file: {exc}") from exc

    return ImportSummary(
        games=len(games),
        rounds=len(rounds),
        ends=len(ends),
        points=len(points),
        diaries=diaries,
        sight_marks=sight_marks,
    )
