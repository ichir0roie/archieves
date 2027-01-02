from datetime import UTC, date, datetime

from fastapi import APIRouter, Depends, HTTPException, Query
from sqlalchemy.orm import Session

from app.api import deps
from app.api.pagination import Limit, Skip
from app.core.places import MAX_RECENT_PLACES
from app.crud import game as game_crud
from app.crud import photo as photo_crud
from app.db import User
from app.schemas.game import (
    EndCreate,
    EndRead,
    EndUpdate,
    GameCreate,
    GameRead,
    GameScoreSummary,
    GameUpdate,
    PointCreate,
    PointRead,
    PointUpdate,
    RoundCreate,
    RoundRead,
    RoundUpdate,
)
from app.schemas.game_sheet import GameSheetRead, GameSheetWrite
from app.services import ai_comments as ai_comment_service
from app.services import game_sheet as game_sheet_service
from app.services import photos as photo_service
from app.services.photo_storage import PhotoStorage, get_photo_storage

# ゲーム・ラウンド・エンド・ポイントは本人のものだけを読み書きする。
# 持ち主は要求で受けず、ログインから引く。
# 読む(GET)ものは、本人が発行したトークン(Claude Code など)でも通す(deps.get_reader)
router = APIRouter()

# GET /games/sheets で一度に読めるゲームの数
MAX_GAME_SHEETS = 100


@router.get("/games", response_model=list[GameRead])
def list_games(
    skip: Skip = 0,
    limit: Limit = 100,
    year: int | None = None,
    me: User = Depends(deps.get_reader),
    s: Session = Depends(deps.get_session),
) -> list[GameRead]:
    return game_crud.list_games(
        s,
        skip=skip,
        limit=limit,
        user_id=me.id,
        year=year,
    )


@router.get("/games/years", response_model=list[int])
def list_game_years(
    me: User = Depends(deps.get_reader),
    s: Session = Depends(deps.get_session),
) -> list[int]:
    """ゲームのある年。新しい年が先"""
    return game_crud.list_game_years(s, user_id=me.id)


@router.get("/games/places", response_model=list[str])
def list_recent_places(
    me: User = Depends(deps.get_reader),
    s: Session = Depends(deps.get_session),
) -> list[str]:
    """ゲームに書いた場所(入力の画面の候補)。最後に使った場所が先"""
    return game_crud.list_recent_places(s, user_id=me.id, limit=MAX_RECENT_PLACES)


@router.get("/games/sheets", response_model=list[GameSheetRead])
def list_game_sheets(
    recorded_on: date | None = None,
    until: date | None = None,
    limit: int = Query(default=30, ge=1, le=MAX_GAME_SHEETS),
    me: User = Depends(deps.get_reader),
    s: Session = Depends(deps.get_session),
) -> list[GameSheetRead]:
    """ゲームの記録(ラウンド・エンド・矢・コメント)を丸ごと、新しい順に limit 件。

    recorded_on でその日のゲーム、until でその日までのゲームに絞る。AI(Claude Code など)が、
    その日のスコアと直近のスコアを比べるために読む。
    """
    games = game_crud.list_game_sheets(
        s,
        me.id,
        recorded_on=recorded_on,
        until=until,
        limit=limit,
    )
    return [game_sheet_service.read_game_sheet(game) for game in games]


@router.get("/games/scores", response_model=list[GameScoreSummary])
def list_game_scores(
    year: int,
    me: User = Depends(deps.get_reader),
    s: Session = Depends(deps.get_session),
) -> list[GameScoreSummary]:
    """年内のゲームごとの合計点・エンド平均・ポイント平均(スコア一覧用)"""
    return game_crud.list_game_scores(s, user_id=me.id, year=year)


@router.post("/games", response_model=GameRead, status_code=201)
def create_game(
    game_in: GameCreate,
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> GameRead:
    result = game_crud.create_game(s, me.id, game_in)
    s.commit()
    return result


@router.put("/games/sheet", response_model=GameSheetRead)
def save_game_sheet(
    sheet_in: GameSheetWrite,
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
    storage: PhotoStorage = Depends(get_photo_storage),
) -> GameSheetRead:
    """入力の画面が手元に溜めたゲームの記録を、一度に保存する。

    id の無いゲームは作り(同じ client_key のゲームがあればそれを上書きする)、
    あるゲームは送られた中身で丸ごと上書きする。base_revision を読んだあとにほかの所で
    変わっていれば、上書きせずに 409 を返す。
    """
    game = None
    overwrite = True
    if sheet_in.id is not None:
        game_crud.lock_game(s, sheet_in.id)
        game = deps.get_own_or_404(
            me,
            game_crud.get_game_sheet,
            s,
            sheet_in.id,
            detail="Game not found",
        )
        try:
            overwrite = game_sheet_service.check_not_changed(
                game_sheet_service.read_game_sheet(game),
                sheet_in,
            )
        except game_sheet_service.GameChangedError as e:
            raise HTTPException(
                status_code=409,
                detail="Game changed since it was read",
            ) from e
    discarded_keys: list[str] = []
    if game is None or overwrite:
        game = game_sheet_service.save_game_sheet(s, me, game, sheet_in, discarded_keys)
    if sheet_in.finished:
        ai_comment_service.enqueue_on_finish(s, me, game, datetime.now(UTC))
    result = game_sheet_service.read_game_sheet(game)
    s.commit()
    # 消したエンド・ラウンドの写真のファイルは、コミットのあとで消す
    storage.delete(discarded_keys)
    return result


@router.get("/games/{game_id}/sheet", response_model=GameSheetRead)
def get_game_sheet(
    game_id: int,
    me: User = Depends(deps.get_reader),
    s: Session = Depends(deps.get_session),
) -> GameSheetRead:
    """ゲームの記録(ラウンド・エンド・矢・コメント)を丸ごと。入力の画面で編集を始めるときに読む。"""
    game = deps.get_own_or_404(me, game_crud.get_game_sheet, s, game_id, detail="Game not found")
    return game_sheet_service.read_game_sheet(game)


@router.get("/games/{game_id}", response_model=GameRead)
def get_game(
    game_id: int,
    me: User = Depends(deps.get_reader),
    s: Session = Depends(deps.get_session),
) -> GameRead:
    return deps.get_own_or_404(me, game_crud.get_game, s, game_id, detail="Game not found")


@router.patch("/games/{game_id}", response_model=GameRead)
def update_game(
    game_id: int,
    game_in: GameUpdate,
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> GameRead:
    game = deps.get_own_or_404(me, game_crud.get_game, s, game_id, detail="Game not found")
    result = game_crud.update_game(s, game, game_in)
    s.commit()
    return result


@router.delete("/games/{game_id}", status_code=204)
def delete_game(
    game_id: int,
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> None:
    """ゲームをゴミ箱へ。戻せるので、写真は消さない"""
    game = deps.get_own_or_404(me, game_crud.get_game, s, game_id, detail="Game not found")
    game_crud.delete_game(s, game)
    s.commit()


@router.get("/trash/games", response_model=list[GameRead])
def list_deleted_games(
    skip: Skip = 0,
    limit: Limit = 100,
    me: User = Depends(deps.get_reader),
    s: Session = Depends(deps.get_session),
) -> list[GameRead]:
    return game_crud.list_deleted_games(
        s,
        skip=skip,
        limit=limit,
        user_id=me.id,
    )


@router.post("/games/{game_id}/restore", response_model=GameRead)
def restore_game(
    game_id: int,
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> GameRead:
    game = deps.get_own_or_404(me, game_crud.get_game_any, s, game_id, detail="Game not found")
    if game.deleted_at is None:
        raise ValueError("Game is not deleted")
    result = game_crud.restore_game(s, game)
    s.commit()
    return result


@router.get("/games/{game_id}/rounds", response_model=list[RoundRead])
def list_rounds(
    game_id: int,
    skip: Skip = 0,
    limit: Limit = 100,
    me: User = Depends(deps.get_reader),
    s: Session = Depends(deps.get_session),
) -> list[RoundRead]:
    deps.get_own_or_404(me, game_crud.get_game, s, game_id, detail="Game not found")
    return game_crud.list_rounds_for_game(s, game_id, skip=skip, limit=limit)


@router.post("/games/{game_id}/rounds", response_model=RoundRead, status_code=201)
def create_round(
    game_id: int,
    round_in: RoundCreate,
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> RoundRead:
    game = deps.get_own_or_404(me, game_crud.get_game, s, game_id, detail="Game not found")
    result = game_crud.create_round(s, game, round_in)
    s.commit()
    return result


@router.get("/rounds/{round_id}", response_model=RoundRead)
def get_round(
    round_id: int,
    me: User = Depends(deps.get_reader),
    s: Session = Depends(deps.get_session),
) -> RoundRead:
    return deps.get_own_or_404(me, game_crud.get_round, s, round_id, detail="Round not found")


@router.patch("/rounds/{round_id}", response_model=RoundRead)
def update_round(
    round_id: int,
    round_in: RoundUpdate,
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> RoundRead:
    round_ = deps.get_own_or_404(me, game_crud.get_round, s, round_id, detail="Round not found")
    result = game_crud.update_round(s, round_, round_in)
    s.commit()
    return result


@router.delete("/rounds/{round_id}", status_code=204)
def delete_round(
    round_id: int,
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> None:
    """ラウンドをゴミ箱へ。戻せるので、写真は消さない"""
    round_ = deps.get_own_or_404(me, game_crud.get_round, s, round_id, detail="Round not found")
    game_crud.delete_round(s, round_)
    s.commit()


@router.get("/trash/rounds", response_model=list[RoundRead])
def list_deleted_rounds(
    skip: Skip = 0,
    limit: Limit = 100,
    game_id: int | None = None,
    me: User = Depends(deps.get_reader),
    s: Session = Depends(deps.get_session),
) -> list[RoundRead]:
    return game_crud.list_deleted_rounds(
        s,
        skip=skip,
        limit=limit,
        game_id=game_id,
        user_id=me.id,
    )


@router.post("/rounds/{round_id}/restore", response_model=RoundRead)
def restore_round(
    round_id: int,
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> RoundRead:
    round_ = deps.get_own_or_404(me, game_crud.get_round_any, s, round_id, detail="Round not found")
    if round_.deleted_at is None:
        raise ValueError("Round is not deleted")
    result = game_crud.restore_round(s, round_)
    s.commit()
    return result


@router.get("/rounds/{round_id}/ends", response_model=list[EndRead])
def list_ends(
    round_id: int,
    skip: Skip = 0,
    limit: Limit = 100,
    me: User = Depends(deps.get_reader),
    s: Session = Depends(deps.get_session),
) -> list[EndRead]:
    deps.get_own_or_404(me, game_crud.get_round, s, round_id, detail="Round not found")
    return game_crud.list_ends_for_round(s, round_id, skip=skip, limit=limit)


@router.post("/rounds/{round_id}/ends", response_model=EndRead, status_code=201)
def create_end(
    round_id: int,
    end_in: EndCreate,
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> EndRead:
    round_ = deps.get_own_or_404(me, game_crud.get_round, s, round_id, detail="Round not found")
    result = game_crud.create_end(s, round_, end_in)
    s.commit()
    return result


@router.get("/ends/{end_id}", response_model=EndRead)
def get_end(
    end_id: int,
    me: User = Depends(deps.get_reader),
    s: Session = Depends(deps.get_session),
) -> EndRead:
    return deps.get_own_or_404(me, game_crud.get_end, s, end_id, detail="End not found")


@router.patch("/ends/{end_id}", response_model=EndRead)
def update_end(
    end_id: int,
    end_in: EndUpdate,
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> EndRead:
    end = deps.get_own_or_404(me, game_crud.get_end, s, end_id, detail="End not found")
    result = game_crud.update_end(s, end, end_in)
    s.commit()
    return result


@router.delete("/ends/{end_id}", status_code=204)
def delete_end(
    end_id: int,
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
    storage: PhotoStorage = Depends(get_photo_storage),
) -> None:
    """エンドを消す。エンドは戻せないので、写真も行とファイルを消す"""
    end = deps.get_own_or_404(me, game_crud.get_end, s, end_id, detail="End not found")
    keys = photo_service.discard_photos(s, photo_crud.list_photos_for_ends(s, [end_id]))
    game_crud.delete_end(s, end)
    s.commit()
    storage.delete(keys)


@router.get("/ends/{end_id}/points", response_model=list[PointRead])
def list_points(
    end_id: int,
    skip: Skip = 0,
    limit: Limit = 100,
    me: User = Depends(deps.get_reader),
    s: Session = Depends(deps.get_session),
) -> list[PointRead]:
    deps.get_own_or_404(me, game_crud.get_end, s, end_id, detail="End not found")
    return game_crud.list_points_for_end(s, end_id, skip=skip, limit=limit)


@router.post("/ends/{end_id}/points", response_model=PointRead, status_code=201)
def create_point(
    end_id: int,
    point_in: PointCreate,
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> PointRead:
    end = deps.get_own_or_404(me, game_crud.get_end, s, end_id, detail="End not found")
    result = game_crud.create_point(s, end, point_in)
    s.commit()
    return result


@router.get("/points/{point_id}", response_model=PointRead)
def get_point(
    point_id: int,
    me: User = Depends(deps.get_reader),
    s: Session = Depends(deps.get_session),
) -> PointRead:
    return deps.get_own_or_404(me, game_crud.get_point, s, point_id, detail="Point not found")


@router.patch("/points/{point_id}", response_model=PointRead)
def update_point(
    point_id: int,
    point_in: PointUpdate,
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> PointRead:
    point = deps.get_own_or_404(me, game_crud.get_point, s, point_id, detail="Point not found")
    result = game_crud.update_point(s, point, point_in)
    s.commit()
    return result


@router.delete("/points/{point_id}", status_code=204)
def delete_point(
    point_id: int,
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> None:
    point = deps.get_own_or_404(me, game_crud.get_point, s, point_id, detail="Point not found")
    game_crud.delete_point(s, point)
    s.commit()
