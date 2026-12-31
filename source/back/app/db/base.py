# Imported by Alembic (see alembic/env.py) and by app.db's __init__ so every
# model is registered on Base.metadata before autogenerate/create_all inspects it.
# Add new models here as they're created.

from app.db.base_class import Base  # noqa: F401
from app.db.models.access_token_model import AccessToken  # noqa: F401
from app.db.models.ai_billing_model import AiInvoice, AiSubscription  # noqa: F401
from app.db.models.ai_job_model import AiJob  # noqa: F401
from app.db.models.ai_usage_model import AiUsage  # noqa: F401
from app.db.models.comment_model import (  # noqa: F401
    EndComment,
    GameAiComment,
    GameComment,
    RoundComment,
)
from app.db.models.diary_model import Diary  # noqa: F401
from app.db.models.finance_model import MonthlyCost, Tip  # noqa: F401
from app.db.models.game_model import End, Game, Point, Round  # noqa: F401
from app.db.models.match_model import Match  # noqa: F401
from app.db.models.photo_model import EndPhoto  # noqa: F401
from app.db.models.practice_goal_model import PracticeGoal  # noqa: F401
from app.db.models.sight_mark_model import SightMark  # noqa: F401
from app.db.models.support_model import Announcement, ErrorReport, Feedback  # noqa: F401
from app.db.models.system_model import (  # noqa: F401
    Organization,
    OrganizationRequest,
    Region,
    User,
)
from app.db.models.today_menu_model import TodayMenu  # noqa: F401
