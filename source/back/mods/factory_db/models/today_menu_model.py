from datetime import date

import factory

from app.db.models.today_menu_model import TodayMenu
from mods.factory_db.base_class import BaseFactory
from mods.factory_db.models.system_model import UserFactory


class TodayMenuFactory(BaseFactory):
    class Meta:
        model = TodayMenu
        exclude = ("user",)

    user = factory.SubFactory(UserFactory)
    user_id = factory.LazyAttribute(lambda o: o.user.id)
    menu_date = date(2026, 1, 5)
    body = "【今日の目標】"
    author = "Claude Code"
