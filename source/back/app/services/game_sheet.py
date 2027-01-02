"""ゲームの記録(ゲーム・ラウンド・エンド・矢・コメント)を丸ごと一度に読み書きする。

入力の画面は記録を手元に溜め、保存・終了のときに丸ごと送る(schemas/game_sheet.py)。
書くときは、送られたものを正とする:
- id の無いラウンド・エンド・矢は作り、id のあるものはその行を上書きする
- 今あるのに送られてこなかったものは消す(ラウンドはゴミ箱へ、エンド・矢は消す。どちらも
  一つずつ消すエンドポイントと同じ扱い)
- コメントは中身があれば書き、null か空白だけなら消す

読むときも書くときも、ゲームの記録は crud/game.py の get_game_sheet などで一度に引いたもの
(game.rounds → round_.ends → end.points と各 comment)をたどり、ここでは SQL を出さない。
"""

import hashlib
import json
from typing import Any

from sqlalchemy.orm import Session

from app.core.errors import NotFoundError
from app.core.target_types import check_target_type
from app.crud import comment as comment_crud
from app.crud import game as game_crud
from app.crud import match as match_crud
from app.crud import photo as photo_crud
from app.db import End, Game, Point, Round, User
from app.schemas.comment import AiCommentRead
from app.schemas.game import GameFields, PointRead, RoundBase
from app.schemas.game_sheet import (
    EndSheetRead,
    EndSheetWrite,
    GameSheetRead,
    GameSheetWrite,
    PointSheetWrite,
    RoundSheetRead,
    RoundSheetWrite,
    SharedGameRead,
)
from app.services import photos as photo_service


class GameChangedError(Exception):
    """手元の記録を読んだあとに、ほかの所(別の端末・スコアの画面)でゲームが変わった。"""


def _comment_body(comment: str | None) -> str | None:
    if comment is None:
        return None
    body = comment.strip()
    return body or None


_GAME_FIELDS = frozenset(GameFields.model_fields)


def _content(sheet: GameSheetRead | GameSheetWrite, *, with_ids: bool) -> dict[str, Any]:
    """上書きで失われうる記録の中身。

    入力の画面が書かないもの(AI コメント)と、画面の操作なしに変わるもの(写真の送り終え・試合を
    作った人が試合を消したときの match_id)は含めない。含めると、消えるものが無いのに保存を断る。
    """

    def row_id(row: Any) -> dict[str, Any]:
        return {"id": row.id} if with_ids else {}

    return {
        **{field: getattr(sheet, field) for field in _GAME_FIELDS},
        "comment": _comment_body(sheet.comment),
        "rounds": [
            {
                **row_id(round_),
                **{field: getattr(round_, field) for field in RoundBase.model_fields},
                "comment": _comment_body(round_.comment),
                "ends": [
                    {
                        **row_id(end),
                        "number": end.number,
                        "recorded_at": end.recorded_at,
                        "comment": _comment_body(end.comment),
                        "points": [
                            {
                                **row_id(point),
                                "number": point.number,
                                "score": point.score,
                                "x": point.x,
                                "y": point.y,
                                "recorded_at": point.recorded_at,
                                "shot_at": point.shot_at,
                            }
                            for point in end.points
                        ],
                    }
                    for end in round_.ends
                ],
            }
            for round_ in sheet.rounds
        ],
    }


def _drop_nulls(value: Any) -> Any:
    if isinstance(value, dict):
        return {key: _drop_nulls(item) for key, item in value.items() if item is not None}
    if isinstance(value, list):
        return [_drop_nulls(item) for item in value]
    return value


def _revision(sheet: GameSheetRead) -> str:
    # null の欄は入れない。null を許す欄をあとから足しても、足す前に読んだ記録の値が変わらず、
    # 入力の途中だった人の保存を断らずに済む
    content = _drop_nulls(_content(sheet, with_ids=True))
    body = json.dumps(content, default=str, ensure_ascii=False, sort_keys=True)
    return hashlib.sha256(body.encode()).hexdigest()[:32]


def check_not_changed(current: GameSheetRead, sheet_in: GameSheetWrite) -> bool:
    """上書きしてよいかを確かめる。ほかの所で変わっていれば GameChangedError。

    送られた中身がもう書いてあれば False(書かずに今の記録を返せばよい)。保存の応答を失って
    送り直したときは、前の保存で revision が進んでいるが、消えるものは無い。
    """
    if sheet_in.base_revision is None or sheet_in.base_revision == current.revision:
        return True
    if _content(current, with_ids=False) == _content(sheet_in, with_ids=False):
        return False
    raise GameChangedError


def _find_or_create_game(s: Session, me: User, sheet_in: GameSheetWrite) -> Game:
    """id の無い記録を書くゲーム。同じ client_key のゲームがあればそれ、無ければ作る。"""
    if sheet_in.client_key is None:
        return game_crud.create_sheet_game(s, me.id, sheet_in.recorded_at)
    game = game_crud.get_or_create_game_by_client_key(
        s,
        me.id,
        sheet_in.client_key,
        sheet_in.recorded_at,
    )
    if game.deleted_at is not None:
        raise NotFoundError("Game not found")
    return game


def _save_points(s: Session, round_: Round, end: End, points_in: list[PointSheetWrite]) -> None:
    existing = {point.id: point for point in end.points}
    kept: set[int] = set()
    for point_in in points_in:
        if point_in.id is None:
            point = Point(user_id=end.user_id)
            end.points.append(point)
        else:
            found = existing.get(point_in.id)
            if found is None:
                raise NotFoundError("Point not found")
            point = found
            kept.add(point.id)
        point.number = point_in.number
        point.score = point_in.score
        point.x = point_in.x
        point.y = point_in.y
        point.recorded_at = point_in.recorded_at
        point.shot_at = point_in.shot_at
        point.x_cm, point.y_cm = game_crud.point_cm(round_, point_in.x, point_in.y)
    for point_id, point in existing.items():
        if point_id not in kept:
            game_crud.delete_point(s, point)


def _save_ends(
    s: Session,
    round_: Round,
    ends_in: list[EndSheetWrite],
    discarded_keys: list[str],
) -> None:
    existing = {end.id: end for end in round_.ends}
    kept: set[int] = set()
    for end_in in ends_in:
        if end_in.id is None:
            end = End(user_id=round_.user_id)
            round_.ends.append(end)
        else:
            found = existing.get(end_in.id)
            if found is None:
                raise NotFoundError("End not found")
            end = found
            kept.add(end.id)
        end.number = end_in.number
        end.recorded_at = end_in.recorded_at
        comment_crud.save_comment(s, end, end.comment, _comment_body(end_in.comment))
        _save_points(s, round_, end, end_in.points)
    for end_id, end in existing.items():
        if end_id not in kept:
            discarded_keys += photo_service.discard_photos(
                s, photo_crud.list_photos_for_ends(s, [end_id])
            )
            game_crud.delete_end(s, end)


def _save_rounds(
    s: Session,
    game: Game,
    rounds_in: list[RoundSheetWrite],
    discarded_keys: list[str],
) -> None:
    existing = {round_.id: round_ for round_ in game.rounds}
    kept: set[int] = set()
    for round_in in rounds_in:
        if round_in.id is None:
            check_target_type(round_in.target_type)
            round_ = Round(user_id=game.user_id)
            game.rounds.append(round_)
        else:
            found = existing.get(round_in.id)
            if found is None:
                raise NotFoundError("Round not found")
            round_ = found
            if round_in.target_type != round_.target_type:
                check_target_type(round_in.target_type)
            kept.add(round_.id)
        round_.number = round_in.number
        round_.recorded_at = round_in.recorded_at
        round_.end_size = round_in.end_size
        round_.round_size = round_in.round_size
        round_.distance_m = round_in.distance_m
        round_.target_type = round_in.target_type
        comment_crud.save_comment(s, round_, round_.comment, _comment_body(round_in.comment))
        _save_ends(s, round_, round_in.ends, discarded_keys)
    for round_id, round_ in existing.items():
        if round_id not in kept:
            # ゴミ箱へ入れるだけで戻せるので、写真は消さない
            game_crud.delete_round(s, round_)


def save_game_sheet(
    s: Session,
    me: User,
    game: Game | None,
    sheet_in: GameSheetWrite,
    discarded_keys: list[str],
) -> Game:
    """送られた記録でゲームを作る・上書きする。コミットは呼ぶ側がする。

    game は sheet_in.id のゲームを、持ち主を確かめて get_game_sheet で引いたもの
    (id が無ければ None)。
    返すゲームは、書いたあとの記録を読み直したもの。
    送られてこずに消したエンドの写真は行を消し、ファイルのキーを discarded_keys に足す
    (呼ぶ側がコミットのあとで置き場から消す)。ゴミ箱へ入れたラウンドの写真は消さない。
    """
    if game is None:
        game = _find_or_create_game(s, me, sheet_in)
    # 送られた欄だけを書く。欄を足す前のフロント(入力の途中のキャッシュ)が送らない欄を、既定値で
    # 上書きしないため。新しいゲームの列の既定値は、スキーマの既定値と同じ
    for field in _GAME_FIELDS & sheet_in.model_fields_set:
        setattr(game, field, getattr(sheet_in, field))
    if "match_id" in sheet_in.model_fields_set:
        match_id = sheet_in.match_id
        if match_id is not None and match_crud.get_match(s, match_id) is None:
            if not match_crud.match_exists(s, match_id):
                raise NotFoundError("Match not found")
            # 入力の途中に作った人が試合を消した。手元の記録を保存できなくならないよう、
            # 試合から外してふつうのゲームとして保存する(消すときに外したゲームと同じ扱い)
            match_id = None
        game.match_id = match_id
    comment_crud.save_comment(s, game, game.comment, _comment_body(sheet_in.comment))
    _save_rounds(s, game, sheet_in.rounds, discarded_keys)
    s.flush()
    return game_crud.refresh_game_sheet(s, game)


def read_game_sheet(game: Game) -> GameSheetRead:
    """get_game_sheet などで記録を読み込んだゲームを、応答の形にする。"""
    sheet = GameSheetRead(
        id=game.id,
        client_key=game.client_key,
        user_id=game.user_id,
        recorded_at=game.recorded_at,
        game_size=game.game_size,
        bow_type=game.bow_type,
        arrow_diameter_mm=game.arrow_diameter_mm,
        all_in=game.all_in,
        nock_color=game.nock_color,
        fletch_color=game.fletch_color,
        place=game.place,
        venue=game.venue,
        weather=game.weather,
        wind_speed=game.wind_speed,
        wind_direction=game.wind_direction,
        backfilled=game.backfilled,
        match_id=game.match_id,
        comment=game.comment.body if game.comment else None,
        ai_comment=AiCommentRead.model_validate(game.ai_comment) if game.ai_comment else None,
        revision="",
        rounds=[
            RoundSheetRead(
                id=round_.id,
                number=round_.number,
                recorded_at=round_.recorded_at,
                end_size=round_.end_size,
                round_size=round_.round_size,
                distance_m=round_.distance_m,
                target_type=round_.target_type,
                comment=round_.comment.body if round_.comment else None,
                ends=[
                    EndSheetRead(
                        id=end.id,
                        number=end.number,
                        recorded_at=end.recorded_at,
                        comment=end.comment.body if end.comment else None,
                        points=[PointRead.model_validate(point) for point in end.points],
                        has_photo=end.photo is not None,
                    )
                    for end in round_.ends
                ],
            )
            for round_ in game.rounds
        ],
    )
    sheet.revision = _revision(sheet)
    return sheet


def read_shared_game(game: Game) -> SharedGameRead:
    """list_shared_game_sheets で持ち主ごと読み込んだゲームを、公開ページの応答の形にする。"""
    sheet = read_game_sheet(game)
    return SharedGameRead(
        id=sheet.id,
        owner_name=game.user.name,
        recorded_at=sheet.recorded_at,
        bow_type=sheet.bow_type,
        comment=sheet.comment,
        rounds=sheet.rounds,
    )
