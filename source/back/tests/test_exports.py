import sqlite3
from datetime import UTC, date, datetime

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import delete, select

from app.db import Diary, PracticeGoal, SightMark
from app.services.archieves_export import FORMAT_VERSION

PATH = "/api/v1/export/records.db"
SHOT_AT = datetime(2026, 5, 1, 0, 1, tzinfo=UTC)
CONDITIONS = {
    "venue": "outdoor",
    "weather": "sunny",
    "wind_speed": "strong",
    "wind_direction": "shifting",
}


def _open(response, tmp_path) -> sqlite3.Connection:
    path = tmp_path / "export.db"
    path.write_bytes(response.content)
    return sqlite3.connect(path)


def _my_game(factories, user):
    game = factories.GameFactory(
        user=user,
        recorded_at=date(2026, 5, 1),
        bow_type="recurve",
        arrow_diameter_mm=6,
        all_in=True,
        backfilled=True,
        place="A射場",
        **CONDITIONS,
    )
    factories.GameCommentFactory(game=game, body="風が強い")
    round_ = factories.RoundFactory(game=game, number=1, distance_m=70, target_type="122cm")
    end = factories.EndFactory(round=round_, number=1)
    factories.PointFactory(
        end=end, number=1, score=11, x=0.5, y=0.5, x_cm=0.0, y_cm=0.0, shot_at=SHOT_AT
    )
    factories.PointFactory(end=end, number=2, score=0, x=0, y=0, x_cm=None, y_cm=None)
    return game


def test_exports_my_records_as_sqlite(
    client: TestClient, current_user, factories, tmp_path
) -> None:
    _my_game(factories, current_user)

    response = client.get(PATH)

    assert response.status_code == 200
    assert response.headers["content-type"] == "application/vnd.sqlite3"
    assert 'filename="archieves-records-' in response.headers["content-disposition"]
    conn = _open(response, tmp_path)
    games = conn.execute(
        "SELECT recorded_at, bow_type, arrow_diameter_mm, all_in, backfilled, place FROM games"
    ).fetchall()
    assert games == [("2026-05-01", "recurve", 6, 1, 1, "A射場")]
    assert conn.execute(f"SELECT {', '.join(CONDITIONS)} FROM games").fetchall() == [
        tuple(CONDITIONS.values())
    ]
    tables = {r[0] for r in conn.execute("SELECT name FROM sqlite_master WHERE type='table'")}
    assert "matches" not in tables
    assert conn.execute("SELECT body FROM game_comments").fetchall() == [("風が強い",)]
    assert conn.execute("SELECT distance_m, target_type FROM rounds").fetchall() == [(70, "122cm")]
    points = conn.execute("SELECT number, score, shot_at FROM points ORDER BY number").fetchall()
    assert points == [(1, 11, "2026-05-01T00:01:00+00:00"), (2, 0, None)]
    # 表どうしが id で繋がる
    assert conn.execute(
        "SELECT count(*) FROM points p JOIN ends e ON e.id = p.end_id "
        "JOIN rounds r ON r.id = e.round_id JOIN games g ON g.id = r.game_id"
    ).fetchone() == (2,)


def test_export_describes_its_tables_and_units(client: TestClient, current_user, tmp_path) -> None:
    conn = _open(client.get(PATH), tmp_path)

    about = dict(conn.execute("SELECT key, value FROM _about").fetchall())
    assert about["format"] == "archieves-export"
    assert about["format_version"] == "9"
    assert "relations" in about
    assert conn.execute(
        "SELECT unit FROM _columns WHERE table_name = 'rounds' AND column_name = 'distance_m'"
    ).fetchone() == ("m",)
    # 説明の無い列が無い
    tables = [
        r[0]
        for r in conn.execute("SELECT name FROM sqlite_master WHERE type='table'")
        if not r[0].startswith("_")
    ]
    for table in tables:
        for column in conn.execute(f"PRAGMA table_info({table})"):
            assert conn.execute(
                "SELECT description FROM _columns WHERE table_name = ? AND column_name = ?",
                (table, column[1]),
            ).fetchone(), (table, column[1])
    # CREATE 文にも説明がコメントで残る
    sql = conn.execute("SELECT sql FROM sqlite_master WHERE name = 'points'").fetchone()[0]
    assert "-- 矢 1 本の結果" in sql
    assert "-- 当たったリング" in sql


def test_export_leaves_out_other_users_and_deleted_games(
    client: TestClient, current_user, factories, tmp_path
) -> None:
    factories.PointFactory()
    deleted = factories.GameFactory(user=current_user, deleted_at=date(2026, 1, 1))
    factories.PointFactory(end=factories.EndFactory(round=factories.RoundFactory(game=deleted)))

    conn = _open(client.get(PATH), tmp_path)

    for table in ["games", "rounds", "ends", "points"]:
        assert conn.execute(f"SELECT count(*) FROM {table}").fetchone() == (0,), table


def test_exported_file_can_be_imported_again(client: TestClient, current_user, factories) -> None:
    _my_game(factories, current_user)
    exported = client.get(PATH).content

    res = client.post(
        "/api/v1/import",
        data={"source": "archieves"},
        files={"file": ("archieves-records.db", exported, "application/vnd.sqlite3")},
    )

    assert res.status_code == 201
    assert res.json() == {
        "games": 1,
        "rounds": 1,
        "ends": 1,
        "points": 2,
        "diaries": 0,
        "sight_marks": 0,
    }
    games = client.get(f"/api/v1/games?user_id={current_user.id}").json()
    assert len(games) == 2
    imported = max(games, key=lambda g: g["id"])
    assert imported["arrow_diameter_mm"] == 6
    assert imported["all_in"] is True
    assert imported["backfilled"] is True
    assert imported["place"] == "A射場"
    assert {name: imported[name] for name in CONDITIONS} == CONDITIONS
    assert client.get(f"/api/v1/games/{imported['id']}/comments").status_code == 200
    rounds = client.get(f"/api/v1/games/{imported['id']}/rounds").json()
    ends = client.get(f"/api/v1/rounds/{rounds[0]['id']}/ends").json()
    points = client.get(f"/api/v1/ends/{ends[0]['id']}/points").json()
    got = sorted((p["number"], p["score"], p["x_cm"], p["shot_at"]) for p in points)
    assert got == [(1, 11, 0.0, "2026-05-01T00:01:00Z"), (2, 0, None, None)]


def test_a_version_1_file_still_imports(
    client: TestClient, current_user, factories, tmp_path
) -> None:
    _my_game(factories, current_user)
    path = tmp_path / "v1.db"
    path.write_bytes(client.get(PATH).content)
    # 形のバージョン 1 のファイルには shot_at・矢の直径・all_in・backfilled の列が無い
    with sqlite3.connect(path) as conn:
        conn.execute("ALTER TABLE points DROP COLUMN shot_at")
        conn.execute("ALTER TABLE games DROP COLUMN arrow_diameter_mm")
        conn.execute("ALTER TABLE games DROP COLUMN all_in")
        conn.execute("ALTER TABLE games DROP COLUMN backfilled")
        conn.execute("UPDATE _about SET value = '1' WHERE key = 'format_version'")

    res = client.post(
        "/api/v1/import",
        data={"source": "archieves"},
        files={"file": ("archieves-records.db", path.read_bytes(), "application/vnd.sqlite3")},
    )

    assert res.status_code == 201
    assert res.json()["points"] == 2


def test_a_version_4_file_drops_the_arrow_diameter_in_px(
    client: TestClient, current_user, factories, tmp_path
) -> None:
    _my_game(factories, current_user)
    path = tmp_path / "v4.db"
    path.write_bytes(client.get(PATH).content)
    # 形のバージョン 4 までのファイルは、矢の直径を mm でなく画面の px で持つ
    with sqlite3.connect(path) as conn:
        conn.execute("ALTER TABLE games RENAME COLUMN arrow_diameter_mm TO arrow_diameter_px")
        conn.execute("UPDATE games SET arrow_diameter_px = 14")
        conn.execute("UPDATE _about SET value = '4' WHERE key = 'format_version'")

    res = client.post(
        "/api/v1/import",
        data={"source": "archieves"},
        files={"file": ("archieves-records.db", path.read_bytes(), "application/vnd.sqlite3")},
    )

    assert res.status_code == 201
    games = client.get(f"/api/v1/games?user_id={current_user.id}").json()
    imported = max(games, key=lambda g: g["id"])
    assert imported["arrow_diameter_mm"] is None
    assert imported["all_in"] is True


def test_a_file_exported_while_matches_existed_still_imports(
    client: TestClient, current_user, factories, tmp_path
) -> None:
    _my_game(factories, current_user)
    path = tmp_path / "old.db"
    path.write_bytes(client.get(PATH).content)
    # 大会の情報を持っていた頃のファイルには matches の表がある
    with sqlite3.connect(path) as conn:
        conn.execute(
            "CREATE TABLE matches (id INTEGER PRIMARY KEY, game_id INTEGER, name TEXT, link TEXT)"
        )
        conn.execute("INSERT INTO matches VALUES (1, 1, '全日本選手権', NULL)")

    res = client.post(
        "/api/v1/import",
        data={"source": "archieves"},
        files={"file": ("archieves-records.db", path.read_bytes(), "application/vnd.sqlite3")},
    )

    assert res.status_code == 201
    assert res.json()["games"] == 1


def test_import_rejects_a_sqlite_file_that_is_not_an_archieves_export(
    client: TestClient, tmp_path
) -> None:
    path = tmp_path / "other.db"
    with sqlite3.connect(path) as conn:
        conn.execute("CREATE TABLE games (id INTEGER)")

    res = client.post(
        "/api/v1/import",
        data={"source": "archieves"},
        files={"file": ("other.db", path.read_bytes(), "application/octet-stream")},
    )

    assert res.status_code == 400


def test_import_rejects_a_file_of_another_format(
    client: TestClient, current_user, factories, tmp_path
) -> None:
    _my_game(factories, current_user)
    path = tmp_path / "other-format.db"
    path.write_bytes(client.get(PATH).content)
    with sqlite3.connect(path) as conn:
        conn.execute("UPDATE _about SET value = 'other-export' WHERE key = 'format'")

    res = client.post(
        "/api/v1/import",
        data={"source": "archieves"},
        files={"file": ("archieves-records.db", path.read_bytes(), "application/vnd.sqlite3")},
    )

    assert res.status_code == 400
    assert res.json()["detail"] == "Not an archieves export file"


def test_import_rejects_a_file_from_a_newer_format_version(
    client: TestClient, current_user, factories, tmp_path
) -> None:
    _my_game(factories, current_user)
    path = tmp_path / "newer.db"
    path.write_bytes(client.get(PATH).content)
    newer = FORMAT_VERSION + 1
    with sqlite3.connect(path) as conn:
        conn.execute(f"UPDATE _about SET value = '{newer}' WHERE key = 'format_version'")

    res = client.post(
        "/api/v1/import",
        data={"source": "archieves"},
        files={"file": ("archieves-records.db", path.read_bytes(), "application/vnd.sqlite3")},
    )

    assert res.status_code == 400
    assert res.json()["detail"] == f"Unsupported export format version: {newer}"


def test_import_rejects_rows_that_point_to_a_missing_parent_and_keeps_nothing(
    client: TestClient, current_user, factories, tmp_path
) -> None:
    _my_game(factories, current_user)
    path = tmp_path / "broken.db"
    path.write_bytes(client.get(PATH).content)
    # 矢が、ファイルに無いエンドを指す
    with sqlite3.connect(path) as conn:
        conn.execute("UPDATE points SET end_id = 9999")
    games_before = client.get("/api/v1/games").json()

    res = client.post(
        "/api/v1/import",
        data={"source": "archieves"},
        files={"file": ("archieves-records.db", path.read_bytes(), "application/vnd.sqlite3")},
    )

    assert res.status_code == 400
    assert res.json()["detail"].startswith("Malformed archieves export file: ")
    # 途中まで足したゲーム・ラウンド・エンドも残さない
    assert client.get("/api/v1/games").json() == games_before


def test_import_rejects_an_archieves_file_that_is_not_sqlite(client: TestClient) -> None:
    res = client.post(
        "/api/v1/import",
        data={"source": "archieves"},
        files={"file": ("archieves-records.db", b"not a database", "application/vnd.sqlite3")},
    )

    assert res.status_code == 400
    assert res.json()["detail"] == "Not a valid SQLite file"


def test_export_without_a_registered_user_is_not_found(unregistered_client: TestClient) -> None:
    assert unregistered_client.get(PATH).status_code == 404


def test_a_version_2_file_imports_as_not_all_in(
    client: TestClient, current_user, factories, tmp_path
) -> None:
    _my_game(factories, current_user)
    path = tmp_path / "v2.db"
    path.write_bytes(client.get(PATH).content)
    # 形のバージョン 2 のファイルには all_in・backfilled の列が無く、矢の直径を px で持つ
    with sqlite3.connect(path) as conn:
        conn.execute("ALTER TABLE games DROP COLUMN all_in")
        conn.execute("ALTER TABLE games DROP COLUMN backfilled")
        conn.execute("ALTER TABLE games RENAME COLUMN arrow_diameter_mm TO arrow_diameter_px")
        conn.execute("UPDATE _about SET value = '2' WHERE key = 'format_version'")

    res = client.post(
        "/api/v1/import",
        data={"source": "archieves"},
        files={"file": ("archieves-records.db", path.read_bytes(), "application/vnd.sqlite3")},
    )

    assert res.status_code == 201
    games = client.get(f"/api/v1/games?user_id={current_user.id}").json()
    imported = max(games, key=lambda g: g["id"])
    assert imported["all_in"] is False


def test_a_version_3_file_imports_as_not_backfilled(
    client: TestClient, current_user, factories, tmp_path
) -> None:
    _my_game(factories, current_user)
    path = tmp_path / "v3.db"
    path.write_bytes(client.get(PATH).content)
    # 形のバージョン 3 のファイルには backfilled の列が無く、矢の直径を px で持つ
    with sqlite3.connect(path) as conn:
        conn.execute("ALTER TABLE games DROP COLUMN backfilled")
        conn.execute("ALTER TABLE games RENAME COLUMN arrow_diameter_mm TO arrow_diameter_px")
        conn.execute("UPDATE _about SET value = '3' WHERE key = 'format_version'")

    res = client.post(
        "/api/v1/import",
        data={"source": "archieves"},
        files={"file": ("archieves-records.db", path.read_bytes(), "application/vnd.sqlite3")},
    )

    assert res.status_code == 201
    games = client.get(f"/api/v1/games?user_id={current_user.id}").json()
    imported = max(games, key=lambda g: g["id"])
    assert imported["backfilled"] is False
    assert imported["all_in"] is True


def test_import_rejects_an_arrow_diameter_out_of_range(
    client: TestClient,
    current_user,
    factories,
    tmp_path,
) -> None:
    _my_game(factories, current_user)
    path = tmp_path / "broken.db"
    path.write_bytes(client.get(PATH).content)
    with sqlite3.connect(path) as conn:
        conn.execute("UPDATE games SET arrow_diameter_mm = 31")

    res = client.post(
        "/api/v1/import",
        data={"source": "archieves"},
        files={"file": ("archieves-records.db", path.read_bytes(), "application/vnd.sqlite3")},
    )

    assert res.status_code == 400
    assert "arrow_diameter_mm" in res.json()["detail"]


def test_import_renames_the_old_compound_target_type(
    client: TestClient,
    current_user,
    factories,
    tmp_path,
) -> None:
    _my_game(factories, current_user)
    path = tmp_path / "old-target.db"
    path.write_bytes(client.get(PATH).content)
    # 的を大きさの名前にそろえる前のファイルは、80cm の的を compound と持つ
    with sqlite3.connect(path) as conn:
        conn.execute("UPDATE rounds SET target_type = 'compound'")

    res = client.post(
        "/api/v1/import",
        data={"source": "archieves"},
        files={"file": ("archieves-records.db", path.read_bytes(), "application/vnd.sqlite3")},
    )

    assert res.status_code == 201
    games = client.get(f"/api/v1/games?user_id={current_user.id}").json()
    imported = max(games, key=lambda g: g["id"])
    rounds = client.get(f"/api/v1/games/{imported['id']}/rounds").json()
    assert [r["target_type"] for r in rounds] == ["80cm"]


def test_a_version_6_file_imports_without_a_place(
    client: TestClient, current_user, factories, tmp_path
) -> None:
    _my_game(factories, current_user)
    path = tmp_path / "v6.db"
    path.write_bytes(client.get(PATH).content)
    # 形のバージョン 6 のファイルには place の列が無い
    with sqlite3.connect(path) as conn:
        conn.execute("ALTER TABLE games DROP COLUMN place")
        conn.execute("UPDATE _about SET value = '6' WHERE key = 'format_version'")

    res = client.post(
        "/api/v1/import",
        data={"source": "archieves"},
        files={"file": ("archieves-records.db", path.read_bytes(), "application/vnd.sqlite3")},
    )

    assert res.status_code == 201
    imported = max(client.get("/api/v1/games").json(), key=lambda g: g["id"])
    assert imported["place"] is None


def test_import_cleans_a_blank_place_and_rejects_a_too_long_one(
    client: TestClient, current_user, factories, tmp_path
) -> None:
    _my_game(factories, current_user)
    path = tmp_path / "place.db"
    path.write_bytes(client.get(PATH).content)

    def import_with(place: str):
        with sqlite3.connect(path) as conn:
            conn.execute("UPDATE games SET place = ?", (place,))
        return client.post(
            "/api/v1/import",
            data={"source": "archieves"},
            files={"file": ("archieves-records.db", path.read_bytes(), "application/vnd.sqlite3")},
        )

    assert import_with("  ").status_code == 201
    imported = max(client.get("/api/v1/games").json(), key=lambda g: g["id"])
    assert imported["place"] is None
    rejected = import_with("あ" * 51)
    assert rejected.status_code == 400
    assert "place is too long" in rejected.json()["detail"]


def test_a_version_7_file_imports_without_conditions(
    client: TestClient, current_user, factories, tmp_path
) -> None:
    _my_game(factories, current_user)
    path = tmp_path / "v7.db"
    path.write_bytes(client.get(PATH).content)
    # 形のバージョン 7 のファイルには、屋内外・天気・風の列が無い
    with sqlite3.connect(path) as conn:
        for name in CONDITIONS:
            conn.execute(f"ALTER TABLE games DROP COLUMN {name}")
        conn.execute("UPDATE _about SET value = '7' WHERE key = 'format_version'")

    res = client.post(
        "/api/v1/import",
        data={"source": "archieves"},
        files={"file": ("archieves-records.db", path.read_bytes(), "application/vnd.sqlite3")},
    )

    assert res.status_code == 201
    imported = max(client.get("/api/v1/games").json(), key=lambda g: g["id"])
    assert imported["place"] == "A射場"
    assert {name: imported[name] for name in CONDITIONS} == dict.fromkeys(CONDITIONS)


def test_a_game_without_conditions_imports_without_them(
    client: TestClient, current_user, factories
) -> None:
    factories.GameFactory(user=current_user, **dict.fromkeys(CONDITIONS))
    exported = client.get(PATH).content

    res = client.post(
        "/api/v1/import",
        data={"source": "archieves"},
        files={"file": ("archieves-records.db", exported, "application/vnd.sqlite3")},
    )

    assert res.status_code == 201
    imported = max(client.get("/api/v1/games").json(), key=lambda g: g["id"])
    assert {name: imported[name] for name in CONDITIONS} == dict.fromkeys(CONDITIONS)


def test_import_rejects_an_unknown_condition(
    client: TestClient, current_user, factories, tmp_path
) -> None:
    _my_game(factories, current_user)
    path = tmp_path / "broken.db"
    path.write_bytes(client.get(PATH).content)
    with sqlite3.connect(path) as conn:
        conn.execute("UPDATE games SET weather = 'typhoon'")

    res = client.post(
        "/api/v1/import",
        data={"source": "archieves"},
        files={"file": ("archieves-records.db", path.read_bytes(), "application/vnd.sqlite3")},
    )

    assert res.status_code == 400
    assert "unknown weather typhoon" in res.json()["detail"]


WRITTEN_AT = datetime(2026, 5, 1, 12, 30, 15, 123456, tzinfo=UTC)


def _my_notes(factories, user) -> None:
    factories.DiaryFactory(user=user, body="風を読む", created_at=WRITTEN_AT)
    factories.DiaryFactory(user=user, body="消した", deleted_at=date(2026, 5, 2))
    factories.SightMarkFactory(
        user=user,
        bow_type="recurve",
        distance_m=70,
        value="3.5",
        note="夏の矢",
        recorded_on=date(2026, 5, 1),
    )
    factories.PracticeGoalFactory(
        user=user,
        effective_from=date(2026, 4, 27),
        weekly_arrows=300,
    )
    factories.PracticeGoalFactory(
        user=user,
        effective_from=date(2026, 5, 4),
        weekly_arrows=None,
    )


def _import(client: TestClient, content: bytes):
    return client.post(
        "/api/v1/import",
        data={"source": "archieves"},
        files={"file": ("archieves-records.db", content, "application/vnd.sqlite3")},
    )


def _notes(conn: sqlite3.Connection) -> dict[str, list]:
    return {
        "diaries": conn.execute("SELECT written_at, body FROM diaries").fetchall(),
        "sight_marks": conn.execute(
            "SELECT bow_type, distance_m, value, note, recorded_on FROM sight_marks"
        ).fetchall(),
        "practice_goals": conn.execute("SELECT * FROM practice_goals").fetchall(),
    }


def test_exports_my_diaries_sight_marks_and_goals(
    client: TestClient, current_user, factories, tmp_path
) -> None:
    _my_notes(factories, current_user)
    # 他人の分は入れない
    factories.DiaryFactory()
    factories.SightMarkFactory()
    factories.PracticeGoalFactory()

    notes = _notes(_open(client.get(PATH), tmp_path))

    [(written_at, body)] = notes["diaries"]
    assert (datetime.fromisoformat(written_at), body) == (WRITTEN_AT, "風を読む")
    assert notes["sight_marks"] == [("recurve", 70, "3.5", "夏の矢", "2026-05-01")]
    assert notes["practice_goals"] == [("2026-04-27", 300), ("2026-05-04", None)]


def test_diaries_sight_marks_and_goals_move_to_another_account(
    client: TestClient, s, current_user, factories, tmp_path
) -> None:
    _my_notes(factories, current_user)
    exported = client.get(PATH).content
    before = _notes(_open(client.get(PATH), tmp_path))
    for model in (Diary, SightMark, PracticeGoal):
        s.execute(delete(model).where(model.user_id == current_user.id))

    res = _import(client, exported)

    assert res.status_code == 201
    assert (res.json()["diaries"], res.json()["sight_marks"]) == (1, 1)
    assert _notes(_open(client.get(PATH), tmp_path)) == before


def test_importing_my_own_file_again_keeps_what_i_have_now(
    client: TestClient, s, current_user, factories, tmp_path
) -> None:
    _my_notes(factories, current_user)
    exported = client.get(PATH).content
    # 書き出したあとに直した目盛りと目標
    s.scalars(select(SightMark).where(SightMark.user_id == current_user.id)).one().value = "3.8"
    s.scalars(
        select(PracticeGoal).where(
            PracticeGoal.user_id == current_user.id,
            PracticeGoal.effective_from == date(2026, 4, 27),
        )
    ).one().weekly_arrows = 200
    s.flush()

    res = _import(client, exported)

    assert res.status_code == 201
    assert (res.json()["diaries"], res.json()["sight_marks"]) == (0, 0)
    notes = _notes(_open(client.get(PATH), tmp_path))
    assert len(notes["diaries"]) == 1
    assert [mark[2] for mark in notes["sight_marks"]] == ["3.8"]
    assert notes["practice_goals"] == [("2026-04-27", 200), ("2026-05-04", None)]


def test_a_version_8_file_imports_without_the_notes(
    client: TestClient, current_user, factories, tmp_path
) -> None:
    _my_game(factories, current_user)
    path = tmp_path / "v8.db"
    path.write_bytes(client.get(PATH).content)
    with sqlite3.connect(path) as conn:
        for table in ["diaries", "sight_marks", "practice_goals"]:
            conn.execute(f"DROP TABLE {table}")
        conn.execute("UPDATE _about SET value = '8' WHERE key = 'format_version'")

    res = _import(client, path.read_bytes())

    assert res.status_code == 201
    assert res.json()["games"] == 1


@pytest.mark.parametrize(
    "update",
    [
        "UPDATE diaries SET body = ' '",
        "UPDATE diaries SET body = x'00'",
        "UPDATE diaries SET written_at = 'yesterday'",
        "UPDATE sight_marks SET distance_m = 0",
        "UPDATE sight_marks SET value = ''",
        "UPDATE practice_goals SET weekly_arrows = 0",
    ],
)
def test_import_rejects_broken_notes(
    client: TestClient, current_user, factories, tmp_path, update: str
) -> None:
    _my_notes(factories, current_user)
    path = tmp_path / "broken.db"
    path.write_bytes(client.get(PATH).content)
    with sqlite3.connect(path) as conn:
        conn.execute(update)

    assert _import(client, path.read_bytes()).status_code == 400


def test_a_diary_time_without_an_offset_is_read_as_japan_time(
    client: TestClient, s, current_user, factories, tmp_path
) -> None:
    _my_notes(factories, current_user)
    path = tmp_path / "naive.db"
    path.write_bytes(client.get(PATH).content)
    with sqlite3.connect(path) as conn:
        conn.execute("UPDATE diaries SET written_at = '2026-06-01T09:00:00'")

    assert _import(client, path.read_bytes()).json()["diaries"] == 1
    assert client.get("/api/v1/diaries").json()[0]["created_at"] == "2026-06-01T00:00:00Z"


def test_import_fixes_misses_and_numbers_the_api_does_not_accept(
    client: TestClient, current_user, factories, tmp_path
) -> None:
    _my_game(factories, current_user)
    path = tmp_path / "old-import.db"
    path.write_bytes(client.get(PATH).content)
    # MyTargets の取り込みが外れと番号を直していなかったころに書き出したファイル
    with sqlite3.connect(path) as conn:
        conn.execute("UPDATE points SET score = -1 WHERE score = 0")
        for table in ["rounds", "ends", "points"]:
            conn.execute(f"UPDATE {table} SET number = number - 1")

    assert _import(client, path.read_bytes()).status_code == 201
    imported = max(client.get("/api/v1/games").json(), key=lambda g: g["id"])
    [round_] = client.get(f"/api/v1/games/{imported['id']}/sheet").json()["rounds"]
    [end] = round_["ends"]
    assert (round_["number"], end["number"]) == (1, 1)
    assert [(point["number"], point["score"]) for point in end["points"]] == [(1, 11), (2, 0)]
