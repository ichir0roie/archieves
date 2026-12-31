"""ゲームを終えたら AI コメントを自動で書かせる: 仕事を積む・worker に渡す・返ったものを書く。"""

from collections.abc import Generator
from datetime import UTC, date, datetime, timedelta

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.api import deps
from app.core.ai_jobs import (
    AUTO_COMMENT_AUTHOR,
    LEASE,
    MAX_ATTEMPTS,
    MAX_JOBS_PER_DAY,
    AiJobStatus,
)
from app.crud import ai_job as ai_job_crud
from app.crud import game as game_crud
from app.db import AiJob, GameAiComment
from app.main import app
from app.services import ai_jobs as ai_job_service

CLAIM = "/api/v1/worker/ai-jobs/claim"


@pytest.fixture(autouse=True)
def _enabled(s: Session, current_user) -> None:
    current_user.ai_comment_enabled = True
    current_user.ai_consented_at = datetime.now(UTC)
    s.flush()


@pytest.fixture()
def worker(client: TestClient) -> Generator[TestClient]:
    """画面の本人としても、worker としても呼べる client。"""
    app.dependency_overrides[deps.require_worker] = lambda: None
    yield client
    app.dependency_overrides.pop(deps.require_worker, None)


def _sheet(score: int = 9, **fields: object) -> dict:
    return {
        "client_key": "key-1",
        "recorded_at": "2026-02-10",
        "rounds": [
            {
                "number": 1,
                "recorded_at": "2026-02-10",
                "end_size": 1,
                "distance_m": 18,
                "target_type": "40cm",
                "ends": [
                    {
                        "number": 1,
                        "recorded_at": "2026-02-10",
                        "points": [
                            {
                                "number": 1,
                                "score": score,
                                "x": 0.5,
                                "y": 0.55,
                                "recorded_at": "2026-02-10",
                            }
                        ],
                    }
                ],
            }
        ],
        "finished": True,
        **fields,
    }


def _finish(client: TestClient, **fields: object) -> int:
    response = client.put("/api/v1/games/sheet", json=_sheet(**fields))
    assert response.status_code == 200
    return response.json()["id"]


def _jobs(s: Session) -> list[AiJob]:
    return list(s.scalars(select(AiJob).order_by(AiJob.id)))


def _state(client: TestClient, game_id: int) -> dict:
    response = client.get(f"/api/v1/games/{game_id}/ai-comment/state")
    assert response.status_code == 200
    return response.json()


def _result(body: str) -> dict:
    """worker が返す、書いたものと使ったトークン。"""
    usage = {"model": "claude-opus-5-6", "input_tokens": 100, "output_tokens": 20}
    return {"body": body, "usages": [usage]}


def _write(worker: TestClient, body: str = "よく集まっています") -> None:
    job = worker.post(CLAIM).json()
    response = worker.post(
        f"/api/v1/worker/ai-jobs/{job['id']}/result",
        json=_result(body),
    )
    assert response.status_code == 204


def _comment(client: TestClient, game_id: int) -> dict | None:
    return client.get(f"/api/v1/games/{game_id}/sheet").json()["ai_comment"]


# ---- 終了で積む ----


def test_finishing_a_game_gets_a_comment_written(worker: TestClient, s: Session) -> None:
    game_id = _finish(worker)
    assert _state(worker, game_id) == {"status": "pending", "can_request": False}

    job = worker.post(CLAIM).json()
    assert "18m・40cm・1エンド1本" in job["material"]
    assert _state(worker, game_id) == {"status": "running", "can_request": False}
    # 渡した仕事は、もう一度は渡さない
    assert worker.post(CLAIM).json() is None

    response = worker.post(
        f"/api/v1/worker/ai-jobs/{job['id']}/result",
        json=_result("よく集まっています"),
    )
    assert response.status_code == 204
    assert _state(worker, game_id) == {"status": "done", "can_request": True}
    comment = _comment(worker, game_id)
    assert comment is not None
    assert (comment["body"], comment["author"]) == ("よく集まっています", AUTO_COMMENT_AUTHOR)


def test_saving_without_finishing_does_not_ask_for_a_comment(
    client: TestClient, s: Session
) -> None:
    game_id = _finish(client, finished=False)

    assert _jobs(s) == []
    assert _state(client, game_id) == {"status": None, "can_request": True}


def test_nothing_is_asked_for_a_user_who_has_not_enabled_it(
    client: TestClient, s: Session, current_user
) -> None:
    current_user.ai_comment_enabled = False
    s.flush()

    game_id = _finish(client)

    assert _jobs(s) == []
    assert _state(client, game_id) == {"status": None, "can_request": False}


def test_nothing_is_asked_for_a_game_without_arrows(client: TestClient, s: Session) -> None:
    _finish(client, rounds=[])

    assert _jobs(s) == []


def test_finishing_again_with_the_same_record_does_not_rewrite(
    worker: TestClient, s: Session
) -> None:
    game_id = _finish(worker, finished=False)
    sheet = worker.get(f"/api/v1/games/{game_id}/sheet").json()
    sheet["finished"] = True
    worker.put("/api/v1/games/sheet", json=sheet)
    _write(worker)

    worker.put("/api/v1/games/sheet", json=sheet)

    assert len(_jobs(s)) == 1


def test_finishing_again_with_other_scores_rewrites(worker: TestClient, s: Session) -> None:
    game_id = _finish(worker)
    _write(worker, "一回目")

    _finish(worker, score=5)
    _write(worker, "二回目")

    comment = _comment(worker, game_id)
    assert comment is not None
    assert comment["body"] == "二回目"
    assert len(_jobs(s)) == 2


def test_a_waiting_job_takes_the_newest_record(worker: TestClient, s: Session) -> None:
    _finish(worker, score=9)
    _finish(worker, score=5)

    assert len(_jobs(s)) == 1
    assert "合計 5点" in worker.post(CLAIM).json()["material"]


def test_a_comment_i_deleted_does_not_come_back(worker: TestClient, s: Session) -> None:
    game_id = _finish(worker)
    _write(worker)
    worker.delete(f"/api/v1/games/{game_id}/ai-comment")

    _finish(worker, score=5)

    assert len(_jobs(s)) == 1
    # 本人が画面から頼めば書く
    assert worker.post(f"/api/v1/games/{game_id}/ai-comment/request").status_code == 200
    _write(worker, "頼み直した")
    comment = _comment(worker, game_id)
    assert comment is not None
    assert comment["body"] == "頼み直した"


def _write_with_my_own_ai(s: Session, game_id: int, user_id: int) -> None:
    s.add(GameAiComment(game_id=game_id, user_id=user_id, body="手元の AI", author="Claude Code"))
    s.flush()


def test_a_comment_from_my_own_ai_is_not_overwritten(
    worker: TestClient, s: Session, current_user
) -> None:
    game_id = _finish(worker, finished=False)
    _write_with_my_own_ai(s, game_id, current_user.id)

    _finish(worker, score=5)

    assert _jobs(s) == []
    assert _state(worker, game_id)["can_request"] is False
    assert worker.post(f"/api/v1/games/{game_id}/ai-comment/request").status_code == 409


def test_a_comment_my_own_ai_wrote_meanwhile_is_kept(
    worker: TestClient, s: Session, current_user
) -> None:
    game_id = _finish(worker)
    job = worker.post(CLAIM).json()
    _write_with_my_own_ai(s, game_id, current_user.id)

    worker.post(
        f"/api/v1/worker/ai-jobs/{job['id']}/result",
        json=_result("自動"),
    )

    comment = _comment(worker, game_id)
    assert comment is not None
    assert comment["body"] == "手元の AI"
    assert _jobs(s)[0].status == AiJobStatus.DONE


def test_my_own_ai_can_overwrite_an_automatic_comment(
    worker: TestClient, s: Session, access_token: str
) -> None:
    from app.core.security import ACCESS_TOKEN_HEADER

    game_id = _finish(worker)
    _write(worker)

    worker.put(
        f"/api/v1/games/{game_id}/ai-comment",
        json={"body": "手元の AI"},
        headers={ACCESS_TOKEN_HEADER: access_token},
    )

    comment = s.scalars(select(GameAiComment)).one()
    assert (comment.body, comment.is_auto) == ("手元の AI", False)


def test_the_number_of_jobs_a_day_is_limited(
    client: TestClient, s: Session, current_user, factories
) -> None:
    game_id = _finish(client, finished=False)
    other = factories.GameFactory(user=current_user)
    factories.AiJobFactory.create_batch(
        MAX_JOBS_PER_DAY,
        game=other,
        status=AiJobStatus.DONE,
        created_at=datetime.now(UTC),
    )

    _finish(client, score=5)

    assert len(_jobs(s)) == MAX_JOBS_PER_DAY
    assert _state(client, game_id)["can_request"] is False
    assert client.post(f"/api/v1/games/{game_id}/ai-comment/request").status_code == 409


def test_jobs_of_another_day_do_not_count(client: TestClient, s: Session, factories) -> None:
    game_id = _finish(client, finished=False)
    factories.AiJobFactory.create_batch(
        MAX_JOBS_PER_DAY,
        game=game_crud.get_game(s, game_id),
        status=AiJobStatus.FAILED,
        created_at=datetime.now(UTC) - timedelta(days=2),
    )

    assert _state(client, game_id)["can_request"] is True


def test_a_second_pending_job_for_a_game_is_ignored(s: Session, factories) -> None:
    """同時に来た二つの終了が、どちらも「まだ無い」と見て積んでも、保存を落とさない。"""
    job = factories.AiJobFactory()

    ai_job_crud.add_pending_ai_job(
        s,
        job.user_id,
        datetime.now(UTC),
        game_id=job.game_id,
        fingerprint="1" * 64,
    )

    assert [row.id for row in _jobs(s)] == [job.id]


# ---- 画面から頼む ----


def test_i_ask_for_a_comment_from_the_screen(client: TestClient, s: Session) -> None:
    game_id = _finish(client, finished=False)
    url = f"/api/v1/games/{game_id}/ai-comment/request"

    response = client.post(url)

    assert response.status_code == 200
    assert response.json() == {"status": "pending", "can_request": False}
    # 待っているあいだは、もう一度は頼めない
    assert client.post(url).status_code == 409
    assert len(_jobs(s)) == 1


def test_the_state_of_a_missing_game_is_not_found(client: TestClient) -> None:
    assert client.get("/api/v1/games/999999999/ai-comment/state").status_code == 404


# ---- worker に渡す ----


def test_the_material_compares_with_earlier_games_of_the_same_kind(
    worker: TestClient, current_user, factories
) -> None:
    for day, distance_m in ((8, 18), (9, 30), (11, 18)):
        round_ = factories.RoundFactory(
            game__user=current_user,
            game__recorded_at=date(2026, 2, day),
            distance_m=distance_m,
            target_type="40cm",
            end_size=1,
        )
        factories.PointFactory(end__round=round_, score=7)
    _finish(worker)

    history = worker.post(CLAIM).json()["material"].split("## 同じ条件の直近のゲーム")[1]

    # 距離の違うゲームと、このゲームより後のゲームは比べない
    assert "2026-02-08" in history
    assert "2026-02-09" not in history
    assert "2026-02-11" not in history


def test_a_game_deleted_while_waiting_is_skipped(worker: TestClient, s: Session) -> None:
    game_id = _finish(worker)
    worker.delete(f"/api/v1/games/{game_id}")

    assert worker.post(CLAIM).json() is None
    assert _jobs(s)[0].status == AiJobStatus.DONE


def test_a_job_the_worker_dropped_is_handed_out_again_until_it_fails(
    client: TestClient, s: Session
) -> None:
    _finish(client)
    now = datetime.now(UTC)

    for attempt in range(MAX_ATTEMPTS):
        assert ai_job_service.claim_job(s, now + LEASE * attempt) is not None
        # 持ち時間のあいだは渡さない
        assert ai_job_service.claim_job(s, now + LEASE * attempt) is None

    assert ai_job_service.claim_job(s, now + LEASE * MAX_ATTEMPTS) is None
    s.commit()
    job = _jobs(s)[0]
    assert (job.status, job.error) == (AiJobStatus.FAILED, "worker did not answer")


# ---- worker が返す ----


def _fail(worker: TestClient, *, retryable: bool) -> None:
    job = worker.post(CLAIM).json()
    response = worker.post(
        f"/api/v1/worker/ai-jobs/{job['id']}/failure",
        json={"error": "x" * 1000, "retryable": retryable},
    )
    assert response.status_code == 204


def test_a_failure_that_may_pass_is_tried_later(worker: TestClient, s: Session) -> None:
    game_id = _finish(worker)

    _fail(worker, retryable=True)

    assert _state(worker, game_id)["status"] == "pending"
    # すぐには渡さない
    assert worker.post(CLAIM).json() is None
    assert ai_job_service.claim_job(s, datetime.now(UTC) + timedelta(minutes=3)) is not None
    s.commit()


def test_a_failure_that_will_not_pass_can_be_asked_again(worker: TestClient, s: Session) -> None:
    game_id = _finish(worker)

    _fail(worker, retryable=False)

    assert _state(worker, game_id) == {"status": "failed", "can_request": True}
    # 終了し直しても、同じ記録のまま頼み直す
    _finish(worker)
    assert [job.status for job in _jobs(s)] == [AiJobStatus.FAILED, AiJobStatus.PENDING]


def test_a_retry_gives_way_to_a_newer_job(worker: TestClient, s: Session) -> None:
    _finish(worker)
    job = worker.post(CLAIM).json()
    _finish(worker, score=5)

    response = worker.post(
        f"/api/v1/worker/ai-jobs/{job['id']}/failure",
        json={"error": "overloaded", "retryable": True},
    )

    assert response.status_code == 204
    assert [row.status for row in _jobs(s)] == [AiJobStatus.FAILED, AiJobStatus.PENDING]


def test_a_late_answer_is_refused(worker: TestClient, factories) -> None:
    job = factories.AiJobFactory(status=AiJobStatus.DONE)
    result = _result("x")

    assert worker.post(f"/api/v1/worker/ai-jobs/{job.id}/result", json=result).status_code == 409
    assert worker.post("/api/v1/worker/ai-jobs/999999999/result", json=result).status_code == 404


# ---- 材料 ----


def test_the_material_of_a_full_record(worker: TestClient) -> None:
    sheet = _sheet(
        bow_type="recurve",
        place="市民体育館",
        venue="indoor",
        comment="肩が重い",
    )
    round_ = sheet["rounds"][0]
    round_["comment"] = "サイトを変えた"
    first = round_["ends"][0]
    first["comment"] = "風"
    second = {**first, "number": 2, "comment": None}
    second["points"] = [
        {"number": 1, "score": 0, "x": None, "y": None, "recorded_at": "2026-02-10"}
    ]
    round_["ends"] = [first, second]
    worker.put("/api/v1/games/sheet", json=sheet)

    material = worker.post(CLAIM).json()["material"]

    assert "弓: リカーブ" in material
    assert "状況: 市民体育館・屋内" in material
    assert "本人のメモ: 肩が重い" in material
    assert "メモ: サイトを変えた" in material
    # 12 本に満たないので、ずれは読まない。外れは集まりに数えない
    assert "2本 合計 9点、矢一本の平均 4.50点、X 0本・10 0本・M 1本" in material
    assert "中心のずれ 右0.0cm・下2.0cm(ずれの判定: 矢が足りない)" in material
    assert "前半: 平均 9.00点" in material
    assert "後半: 平均 0.00点、位置の記録なし" in material
    assert "1エンド 9点: 9(0.0,2.0) メモ: 風" in material
    assert "2エンド 0点: M" in material
    assert "同じ条件のゲームは無い" in material
