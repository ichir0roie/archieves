from pathlib import Path

from alembic.autogenerate import compare_metadata
from alembic.config import Config
from alembic.migration import MigrationContext
from alembic.operations import Operations
from alembic.script import ScriptDirectory
from sqlalchemy.orm import Session

from app.db.base import Base

ALEMBIC_DIR = Path(__file__).resolve().parent.parent / "alembic"


def test_migrations_match_models(s: Session) -> None:
    # conftest はマイグレーションで表を作るので、
    # モデルだけを直してマイグレーションを足し忘れるとここで差が出る
    context = MigrationContext.configure(s.connection())
    assert compare_metadata(context, Base.metadata) == []


def test_imported_misses_and_numbers_are_fixed(s: Session, factories) -> None:
    def points_of(end, points: list[tuple[int, int]]):
        return [
            factories.PointFactory(end=end, number=number, score=score) for number, score in points
        ]

    game = factories.GameFactory()
    zero_based = factories.RoundFactory(game=game, number=0)
    second = factories.RoundFactory(game=game, number=1)
    first_end = factories.EndFactory(round=zero_based, number=0)
    other_end = factories.EndFactory(round=second, number=1)
    shifted = points_of(first_end, [(0, 11), (1, -1), (2, 5)])
    kept = points_of(other_end, [(1, 0), (2, 10)])
    s.flush()

    script = ScriptDirectory.from_config(
        Config(toml_file=None, config_args={"script_location": str(ALEMBIC_DIR)})
    )
    revision = script.get_revision("5d2f8e1b7c40")
    with Operations.context(MigrationContext.configure(s.connection())):
        revision.module.upgrade()
    s.expire_all()

    assert [zero_based.number, second.number] == [1, 2]
    assert [first_end.number, other_end.number] == [1, 1]
    assert [(point.number, point.score) for point in shifted] == [(1, 11), (2, 0), (3, 5)]
    assert [(point.number, point.score) for point in kept] == [(1, 0), (2, 10)]
