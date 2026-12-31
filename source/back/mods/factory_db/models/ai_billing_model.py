from datetime import UTC, datetime

from app.db.models.ai_billing_model import AiSubscription
from mods.factory_db.base_class import BaseFactory


class AiSubscriptionFactory(BaseFactory):
    """user_id か organization_id のどちらかを渡す。"""

    class Meta:
        model = AiSubscription

    max_usd = 1
    started_at = datetime(2026, 1, 1, tzinfo=UTC)
