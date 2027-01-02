from datetime import date

from sqlalchemy import BigInteger, Boolean, Date, ForeignKey, String, UniqueConstraint, false
from sqlalchemy.orm import Mapped, mapped_column

from app.core.access_token import MAX_NAME_LENGTH
from app.core.comments import MAX_AI_COMMENT_LENGTH
from app.db.base_class import Base, TimestampMixin


class TodayMenu(TimestampMixin, Base):
    """AI が直近の記録と日記から書く、その日の練習の目標・注意点。一人に一日一つ。

    本人が画面から頼むか(app/services/today_menus.py)、本人の AI がトークンで書く。
    画面からは、その日の分がもうあれば頼めない。本人の AI は、自分で書き直せる(上書き)。
    """

    __tablename__ = "today_menus"
    __table_args__ = (
        UniqueConstraint(
            "user_id",
            "menu_date",
            name="uq_today_menus_user_id_menu_date",
        ),
    )

    # 索引は、user_id から始まる一意の制約のもので足りる
    user_id: Mapped[int] = mapped_column(BigInteger, ForeignKey("users.id", ondelete="CASCADE"))
    # 日本時間の日付
    menu_date: Mapped[date] = mapped_column(Date)
    body: Mapped[str] = mapped_column(String(MAX_AI_COMMENT_LENGTH))
    # 書いたトークンの名前(access_tokens.name)。画面から頼んだものなら AUTO_COMMENT_AUTHOR
    author: Mapped[str] = mapped_column(String(MAX_NAME_LENGTH))
    # 画面から頼んだもの(本人の AI が書いたものなら False)
    is_auto: Mapped[bool] = mapped_column(Boolean, default=False, server_default=false())
