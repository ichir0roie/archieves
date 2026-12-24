"""照準の目盛り帳の API(/sight-marks)。"""

from datetime import date

import pytest
from fastapi.testclient import TestClient
from sqlalchemy.orm import Session

from app.db import SightMark

URL = "/api/v1/sight-marks"


def _mark(**fields) -> dict:
    return {
        "bow_type": "recurve",
        "distance_m": 70,
        "value": "4.2",
        "recorded_on": "2026-12-01",
        **fields,
    }


def _save(client: TestClient, **fields) -> dict:
    response = client.put(URL, json=_mark(**fields))
    assert response.status_code == 200, response.json()
    return response.json()


def test_a_mark_is_saved_and_listed(client: TestClient) -> None:
    saved = _save(client, value=" 4.2 ", note=" 矢を替えた ")

    # 前後の空白は落とす
    assert (saved["value"], saved["note"]) == ("4.2", "矢を替えた")
    assert client.get(URL).json() == [saved]


def test_a_mark_can_be_words_and_the_note_can_be_left_out(client: TestClient) -> None:
    saved = _save(client, bow_type="barebow", distance_m=30, value="タブの3目盛り下", note="  ")

    assert (saved["value"], saved["note"]) == ("タブの3目盛り下", None)
    assert _save(client, bow_type="barebow", distance_m=18)["note"] is None


def test_saving_the_same_day_again_overwrites_the_mark(client: TestClient, s: Session) -> None:
    first = _save(client, value="4.2", note="朝")
    second = _save(client, value="4.5")

    assert second["id"] == first["id"]
    assert (second["value"], second["note"]) == ("4.5", None)
    assert client.get(URL).json() == [second]


def test_another_day_keeps_the_previous_marks_latest_first(client: TestClient) -> None:
    for day, value in [("2026-11-01", "4.0"), ("2026-12-10", "4.4"), ("2026-12-01", "4.2")]:
        _save(client, recorded_on=day, value=value)
    _save(client, distance_m=30, value="6.0", recorded_on="2026-10-01")

    marks = client.get(URL).json()

    assert [(m["distance_m"], m["value"]) for m in marks] == [
        (30, "6.0"),
        (70, "4.4"),
        (70, "4.2"),
        (70, "4.0"),
    ]


@pytest.mark.parametrize(
    "fields",
    [
        {"value": ""},
        {"value": "  "},
        {"value": "1" * 31},
        {"note": "あ" * 201},
        {"bow_type": ""},
        {"bow_type": "あ" * 21},
        {"distance_m": 0},
        {"distance_m": 101},
        {"recorded_on": "きのう"},
    ],
)
def test_a_broken_mark_is_rejected(client: TestClient, fields: dict) -> None:
    assert client.put(URL, json=_mark(**fields)).status_code == 422
    assert client.get(URL).json() == []


def test_a_mark_can_be_deleted(client: TestClient) -> None:
    saved = _save(client)

    assert client.delete(f"{URL}/{saved['id']}").status_code == 204
    assert client.get(URL).json() == []
    assert client.delete(f"{URL}/{saved['id']}").status_code == 404


def test_another_users_marks_stay_theirs(client: TestClient, s: Session, factories) -> None:
    others = factories.SightMarkFactory(recorded_on=date(2026, 12, 1), value="他人の値")

    assert client.get(URL).json() == []
    assert client.delete(f"{URL}/{others.id}").status_code == 403
    # 同じ弓・距離・日でも、他人の行は上書きしない
    _save(client, value="自分の値")
    s.expire_all()
    assert s.get_one(SightMark, others.id).value == "他人の値"


def test_deleting_the_account_deletes_the_marks(
    client: TestClient, s: Session, factories, current_user
) -> None:
    mine = factories.SightMarkFactory(user=current_user)
    others = factories.SightMarkFactory()
    ids = (mine.id, others.id)

    assert client.delete("/api/v1/users/me").status_code == 204

    s.expire_all()
    assert [s.get(SightMark, mark_id) is None for mark_id in ids] == [True, False]
