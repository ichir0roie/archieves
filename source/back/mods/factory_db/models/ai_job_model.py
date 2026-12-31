from datetime import UTC, datetime

import factory

from app.db.models.ai_job_model import AiJob
from mods.factory_db.base_class import BaseFactory
from mods.factory_db.models.game_model import GameFactory


class AiJobFactory(BaseFactory):
    class Meta:
        model = AiJob
        exclude = ("game",)

    game = factory.SubFactory(GameFactory)
    game_id = factory.LazyAttribute(lambda o: o.game.id)
    user_id = factory.LazyAttribute(lambda o: o.game.user_id)
    fingerprint = "0" * 64
    available_at = datetime(2026, 1, 1, tzinfo=UTC)
