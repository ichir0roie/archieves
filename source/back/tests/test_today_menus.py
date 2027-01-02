"""今日のメニュー: 画面から頼む・worker に渡す・返ったものを出す・本人の AI がトークンで書く。"""

from collections.abc import Generator
from datetime import UTC, datetime, timedelta

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.api import deps
from app.core.ai_jobs import (
    AUTO_COMMENT_AUTHOR,
    MAX_JOBS_PER_DAY,
    MAX_MENU_REQUESTS_PER_DAY,
    MENU_GAMES_LIMIT,
    MENU_PAST_MENUS_LIMIT,
    AiJobStatus,
)
from app.core.comments import MAX_AI_COMMENT_LENGTH
from app.core.errors import AI_COMMENT_NEEDS_ACCESS_TOKEN
from app.core.security import ACCESS_TOKEN_HEADER
from app.core.timezone import JST
from app.db import AiJob, GameAiComment, TodayMenu
from app.main import app
from app.services import ai_jobs as ai_job_service
from app.services.today_menu_material import MAX_DIARY_CHARS, MAX_PAST_MENU_CHARS

URL = "/api/v1/today-menu"
REQUEST = f"{URL}/request"
PAST = "/api/v1/today-menus"
CLAIM = "/api/v1/worker/ai-jobs/claim"


@pytest.fixture()
def enabled(s: Session, current_user, factories) -> None:
    """AI の利用を開けてあり、材料になる日記がある。"""
    current_user.ai_comment_enabled = True
    current_user.ai_consented_at = datetime.now(UTC)
    factories.DiaryFactory(user=current_user, body="後半に肩が上がる")


@pytest.fixture()
def worker(client: TestClient) -> Generator[TestClient]:
    """画面の本人としても、worker としても呼べる client。"""
    app.dependency_overrides[deps.require_worker] = lambda: None
    yield client
    app.dependency_overrides.pop(deps.require_worker, None)


def _today():
    return datetime.now(JST).date()


def _state(client: TestClient) -> dict:
    response = client.get(URL)
    assert response.status_code == 200
    return response.json()


def _progress(client: TestClient) -> tuple[str | None, bool]:
    state = _state(client)
    return state["status"], state["can_request"]


def _material(worker: TestClient) -> str:
    """頼んで、worker に渡る材料を読む。"""
    assert worker.post(REQUEST).status_code == 200
    return worker.post(CLAIM).json()["material"]


def _answer(worker: TestClient, job_id: int, body: str) -> None:
    response = worker.post(
        f"/api/v1/worker/ai-jobs/{job_id}/result",
        json={
            "body": body,
            "usages": [{"model": "claude-opus-5-6", "input_tokens": 100, "output_tokens": 20}],
        },
    )
    assert response.status_code == 204


def _write(worker: TestClient, body: str) -> None:
    assert worker.post(REQUEST).status_code == 200
    _answer(worker, worker.post(CLAIM).json()["id"], body)


# ---- 画面から頼む ----


@pytest.mark.usefixtures("enabled")
def test_i_ask_for_a_menu_and_it_is_written(worker: TestClient) -> None:
    assert _state(worker) == {
        "menu_date": _today().isoformat(),
        "menu": None,
        "status": None,
        "can_request": True,
        "needs_consent": False,
        "funding": "complimentary",
        "free_remaining": 10,
        "raises_to_usd": None,
        "limit_reached": False,
    }

    asked = worker.post(REQUEST)
    assert asked.status_code == 200
    assert (asked.json()["status"], asked.json()["can_request"]) == ("pending", False)
    # 待っているあいだは、もう一度は頼めない
    assert worker.post(REQUEST).status_code == 409

    job = worker.post(CLAIM).json()
    assert job["kind"] == "today_menu"
    assert "後半に肩が上がる" in job["material"]
    assert _progress(worker) == ("running", False)

    _answer(worker, job["id"], "【今日の目標】")
    state = _state(worker)
    assert (state["status"], state["can_request"]) == ("done", False)
    assert state["menu"]["body"] == "【今日の目標】"
    assert state["menu"]["author"] == AUTO_COMMENT_AUTHOR
    assert state["menu"]["menu_date"] == _today().isoformat()


@pytest.mark.usefixtures("enabled")
def test_only_one_menu_is_written_a_day(worker: TestClient, s: Session, current_user) -> None:
    _write(worker, "一回目")

    assert worker.post(REQUEST).status_code == 409
    assert [menu.body for menu in s.scalars(select(TodayMenu))] == ["一回目"]

    # もう頼めないので、同意や残りの案内も出さない
    current_user.ai_consented_at = None
    s.flush()
    assert _state(worker)["needs_consent"] is False


@pytest.mark.usefixtures("enabled")
def test_a_menu_can_be_asked_again_the_next_day(
    client: TestClient, current_user, factories
) -> None:
    factories.TodayMenuFactory(
        user=current_user,
        menu_date=_today() - timedelta(days=1),
        is_auto=True,
    )

    assert client.post(REQUEST).status_code == 200


def test_a_menu_cannot_be_asked_without_my_consent(
    client: TestClient, s: Session, current_user, factories
) -> None:
    factories.DiaryFactory(user=current_user)
    assert current_user.ai_consented_at is None

    assert _progress(client) == (None, False)
    assert client.post(REQUEST).status_code == 409
    assert s.scalars(select(AiJob)).all() == []


def test_a_menu_needs_my_consent(client: TestClient, s: Session, current_user, factories) -> None:
    factories.DiaryFactory(user=current_user)
    current_user.ai_comment_enabled = True
    s.flush()

    state = _state(client)
    assert (state["can_request"], state["needs_consent"]) == (False, True)
    assert client.post(REQUEST).status_code == 409

    assert client.put("/api/v1/users/me/ai", json={"consented": True}).status_code == 200
    state = _state(client)
    assert (state["can_request"], state["needs_consent"]) == (True, False)


def test_the_right_to_use_ai_is_not_on_the_screen(client: TestClient, current_user) -> None:
    """AI を使える権利は db の行を直に書き換えて決める。画面の口からは変わらない。"""
    response = client.patch("/api/v1/users/me", json={"ai_comment_enabled": True})

    assert "ai_comment_enabled" not in response.json()
    assert current_user.ai_comment_enabled is False


def test_there_is_nothing_to_ask_without_any_record(
    client: TestClient, s: Session, current_user, factories
) -> None:
    current_user.ai_comment_enabled = True
    current_user.ai_consented_at = datetime.now(UTC)
    s.flush()
    assert client.post(REQUEST).status_code == 409

    # ゲームだけでも、日記だけ(ほかのテスト)でも頼める
    factories.GameFactory(user=current_user)
    assert client.post(REQUEST).status_code == 200


@pytest.mark.usefixtures("enabled")
def test_the_number_of_retries_a_day_is_limited(
    worker: TestClient, factories, current_user
) -> None:
    # AI コメントの分は、メニューの分に数えない
    factories.AiJobFactory.create_batch(
        MAX_JOBS_PER_DAY,
        game=factories.GameFactory(user=current_user),
        status=AiJobStatus.DONE,
        created_at=datetime.now(UTC),
    )
    for _ in range(MAX_MENU_REQUESTS_PER_DAY):
        assert worker.post(REQUEST).status_code == 200
        worker.post(
            f"/api/v1/worker/ai-jobs/{worker.post(CLAIM).json()['id']}/failure",
            json={"error": "invalid", "retryable": False},
        )

    assert _progress(worker) == ("failed", False)
    assert worker.post(REQUEST).status_code == 409


@pytest.mark.usefixtures("enabled")
def test_a_menu_of_another_day_is_not_shown(client: TestClient, current_user, factories) -> None:
    factories.TodayMenuFactory(user=current_user, menu_date=_today() - timedelta(days=1))
    factories.TodayMenuFactory(menu_date=_today(), body="他人のメニュー")

    assert _state(client)["menu"] is None


# ---- 前の日までのメニュー ----


def test_past_menus_are_mine_and_newest_first(client: TestClient, current_user, factories) -> None:
    for days in range(4):
        factories.TodayMenuFactory(
            user=current_user,
            menu_date=_today() - timedelta(days=days),
            body=f"{days}日前",
        )
    factories.TodayMenuFactory(menu_date=_today() - timedelta(days=1), body="他人のメニュー")

    def bodies(**params) -> list[str]:
        response = client.get(PAST, params=params)
        assert response.status_code == 200
        return [menu["body"] for menu in response.json()]

    # 今日の分は GET /today-menu で読む
    assert bodies() == ["1日前", "2日前", "3日前"]
    assert bodies(limit=2) == ["1日前", "2日前"]
    assert bodies(before=(_today() - timedelta(days=2)).isoformat()) == ["3日前"]


@pytest.mark.parametrize("params", [{"limit": 0}, {"limit": -1}, {"before": "昨日"}])
def test_past_menus_reject_broken_params(client: TestClient, params: dict) -> None:
    assert client.get(PAST, params=params).status_code == 422


# ---- worker ----


@pytest.mark.usefixtures("enabled")
def test_a_menu_is_skipped_when_i_withdraw_meanwhile(
    worker: TestClient, s: Session, current_user
) -> None:
    worker.post(REQUEST)
    current_user.ai_consented_at = None
    s.flush()

    assert worker.post(CLAIM).json() is None
    assert _progress(worker) == ("done", False)


@pytest.mark.usefixtures("enabled")
def test_a_failed_menu_can_be_asked_again(worker: TestClient, s: Session) -> None:
    worker.post(REQUEST)
    failure = {"error": "overloaded", "retryable": True}
    url = f"/api/v1/worker/ai-jobs/{worker.post(CLAIM).json()['id']}/failure"

    # 待てば直りそうなら、後で試す
    assert worker.post(url, json=failure).status_code == 204
    assert _progress(worker) == ("pending", False)

    assert ai_job_service.claim_job(s, datetime.now(UTC) + timedelta(minutes=3)) is not None
    s.commit()
    worker.post(url, json={**failure, "retryable": False})
    assert _progress(worker) == ("failed", True)


# ---- 本人の AI がトークンで書く ----


def test_my_own_ai_writes_the_menu_and_the_screen_shows_it(
    token_client: TestClient, s: Session
) -> None:
    for body in ("一回目", "二回目"):
        response = token_client.put(URL, json={"body": body})
        assert response.status_code == 200
        assert response.json()["author"] == "Claude Code"

    assert _state(token_client)["menu"]["body"] == "二回目"
    assert len(s.scalars(select(TodayMenu)).all()) == 1


@pytest.mark.usefixtures("enabled")
def test_a_menu_from_my_own_ai_is_not_overwritten(worker: TestClient, access_token: str) -> None:
    worker.post(REQUEST)
    job = worker.post(CLAIM).json()
    worker.put(URL, json={"body": "手元の AI"}, headers={ACCESS_TOKEN_HEADER: access_token})

    _answer(worker, job["id"], "自動")

    assert _state(worker)["menu"]["body"] == "手元の AI"
    assert _progress(worker) == ("done", False)


@pytest.mark.parametrize("body", ["", "x" * (MAX_AI_COMMENT_LENGTH + 1)])
def test_a_menu_rejects_an_empty_or_too_long_body(token_client: TestClient, body: str) -> None:
    assert token_client.put(URL, json={"body": body}).status_code == 422


def test_a_menu_cannot_be_written_from_a_browser_sign_in(client: TestClient) -> None:
    response = client.put(URL, json={"body": "x"})

    assert response.status_code == 403
    assert response.json() == {"detail": AI_COMMENT_NEEDS_ACCESS_TOKEN}


# ---- 材料 ----


@pytest.mark.usefixtures("enabled")
def test_the_material_has_my_recent_games_goal_and_diaries(
    worker: TestClient, s: Session, current_user, factories
) -> None:
    yesterday = _today() - timedelta(days=1)
    point = factories.PointFactory(
        end__round__game__user=current_user,
        end__round__game__recorded_at=yesterday,
        end__round__game__bow_type="recurve",
        end__round__game__place="市民体育館",
        end__round__distance_m=18,
        end__round__target_type="40cm",
        end__number=1,
        score=9,
        recorded_at=_today(),
    )
    # 後半のエンドもあれば、前半・後半の比べも渡す
    factories.PointFactory(end__round=point.end.round, end__number=2, score=5)
    game = point.end.round.game
    factories.GameCommentFactory(game=game, body="肩が重い")
    factories.RoundCommentFactory(round=point.end.round, body="サイトを変えた")
    factories.EndCommentFactory(end=point.end, body="風")
    s.add(GameAiComment(game_id=game.id, user_id=current_user.id, body="右に寄る", author="Claude"))
    factories.PracticeGoalFactory(user=current_user, weekly_arrows=120)
    factories.DiaryFactory(user=current_user, body="長" * (MAX_DIARY_CHARS + 1))
    factories.DiaryFactory(body="他人の日記")

    material = _material(worker)

    assert f"### {yesterday}(" in material
    assert "・昨日) リカーブ" in material
    assert "状況: 市民体育館" in material
    assert "18m・40cm" in material
    assert "2本 合計 14点" in material
    assert "前半: 平均 9.00点" in material
    assert "本人のメモ: 肩が重い" in material
    assert "メモ: サイトを変えた" in material
    assert "エンドのメモ: 風" in material
    assert "このゲームに AI が書いた指摘:\n右に寄る" in material
    assert "週の目標: 120本" in material
    assert "後半に肩が上がる" in material
    assert "長" * MAX_DIARY_CHARS + "(以下略)" in material
    assert "他人の日記" not in material


@pytest.mark.usefixtures("enabled")
def test_the_material_has_the_menus_of_the_days_before(
    worker: TestClient, current_user, factories
) -> None:
    for days in range(1, MENU_PAST_MENUS_LIMIT + 2):
        factories.TodayMenuFactory(
            user=current_user,
            menu_date=_today() - timedelta(days=days),
            body=f"{days}回前の目標",
        )
    factories.TodayMenuFactory(menu_date=_today() - timedelta(days=1), body="他人のメニュー")

    past = _material(worker).split("## 前の日までに AI が書いたメニュー(新しい順)")[1]

    assert "・昨日)\n1回前の目標" in past
    assert f"{MENU_PAST_MENUS_LIMIT}回前の目標" in past
    assert f"{MENU_PAST_MENUS_LIMIT + 1}回前の目標" not in past
    assert "他人のメニュー" not in past


@pytest.mark.usefixtures("enabled")
def test_a_long_past_menu_is_shortened(worker: TestClient, current_user, factories) -> None:
    factories.TodayMenuFactory(
        user=current_user,
        menu_date=_today() - timedelta(days=1),
        body="長" * (MAX_PAST_MENU_CHARS + 1),
    )

    assert "長" * MAX_PAST_MENU_CHARS + "(以下略)" in _material(worker)


@pytest.mark.usefixtures("enabled")
def test_the_material_without_games(worker: TestClient) -> None:
    material = _material(worker)

    assert "## 直近のゲーム(新しい順)\n\n記録なし" in material
    assert "週の目標: 決めていない" in material
    assert "AI が書いたメニュー(新しい順)\n\nなし" in material


def test_the_material_without_diaries_takes_only_the_newest_games(
    worker: TestClient, current_user, factories
) -> None:
    current_user.ai_comment_enabled = True
    current_user.ai_consented_at = datetime.now(UTC)
    for days in range(MENU_GAMES_LIMIT + 1):
        factories.GameFactory(user=current_user, recorded_at=_today() - timedelta(days=days))

    material = _material(worker)

    assert f"{MENU_GAMES_LIMIT - 1}日前" in material
    assert f"{MENU_GAMES_LIMIT}日前" not in material
    assert "## 直近の日記(新しい順)\n\n記録なし" in material
