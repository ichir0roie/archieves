from app.schemas.base import ResponseModel


class ImportResult(ResponseModel):
    games: int
    rounds: int
    ends: int
    points: int
    diaries: int
    sight_marks: int
