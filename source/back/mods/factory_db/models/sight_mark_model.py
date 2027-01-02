from datetime import date, timedelta

import factory

from app.db.models.sight_mark_model import SightMark
from mods.factory_db.base_class import BaseFactory
from mods.factory_db.models.system_model import UserFactory


class SightMarkFactory(BaseFactory):
    class Meta:
        model = SightMark

    user = factory.SubFactory(UserFactory)
    bow_type = "recurve"
    distance_m = 70
    value = "4.2"
    # 弓・距離・日の組は一意なので、続けて作っても重ならないよう日をずらす
    recorded_on = factory.Sequence(lambda n: date(2026, 1, 1) + timedelta(days=n))
