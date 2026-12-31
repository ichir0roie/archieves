from decimal import Decimal

import factory

from app.core.ai_jobs import AiJobKind
from app.db.models.ai_usage_model import AiUsage
from mods.factory_db.base_class import BaseFactory
from mods.factory_db.models.system_model import UserFactory


class AiUsageFactory(BaseFactory):
    class Meta:
        model = AiUsage
        exclude = ("user",)

    user = factory.SubFactory(UserFactory)
    user_id = factory.LazyAttribute(lambda o: o.user.id)
    kind = AiJobKind.GAME_COMMENT
    model = "claude-opus-5-6"
    input_tokens = 2000
    output_tokens = 400
    cost_usd = Decimal("0.016")
    succeeded = True
