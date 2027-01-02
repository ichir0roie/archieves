from datetime import date
from typing import Annotated

from pydantic import BaseModel, Field, StringConstraints, field_validator

from app.core.bow_types import BOW_TYPE_MAX_LENGTH
from app.core.scoring import MAX_DISTANCE_M
from app.core.sight_marks import SIGHT_MARK_NOTE_MAX_LENGTH, SIGHT_MARK_VALUE_MAX_LENGTH
from app.schemas.base import ResponseModel


class SightMarkWrite(BaseModel):
    """目盛り帳に書く一行。同じ弓・距離・日の行があれば上書きする。"""

    bow_type: str = Field(min_length=1, max_length=BOW_TYPE_MAX_LENGTH)
    distance_m: int = Field(ge=1, le=MAX_DISTANCE_M)
    value: Annotated[
        str,
        StringConstraints(
            strip_whitespace=True,
            min_length=1,
            max_length=SIGHT_MARK_VALUE_MAX_LENGTH,
        ),
    ]
    note: Annotated[
        str | None,
        Field(max_length=SIGHT_MARK_NOTE_MAX_LENGTH),
    ] = None
    recorded_on: date

    @field_validator("note")
    @classmethod
    def _blank_note_is_none(cls, value: str | None) -> str | None:
        return (value or "").strip() or None


class SightMarkRead(ResponseModel):
    id: int
    bow_type: str
    distance_m: int
    value: str
    note: str | None
    recorded_on: date
