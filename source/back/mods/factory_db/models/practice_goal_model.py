from datetime import date

import factory

from app.db.models.practice_goal_model import PracticeGoal
from mods.factory_db.base_class import BaseFactory
from mods.factory_db.models.system_model import UserFactory


class PracticeGoalFactory(BaseFactory):
    class Meta:
        model = PracticeGoal

    user = factory.SubFactory(UserFactory)
    effective_from = date(2026, 1, 5)
    weekly_arrows = 100
