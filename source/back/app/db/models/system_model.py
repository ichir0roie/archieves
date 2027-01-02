from __future__ import annotations

from datetime import datetime
from typing import TYPE_CHECKING

from sqlalchemy import BigInteger, Boolean, DateTime, ForeignKey, String, false
from sqlalchemy.orm import Mapped, mapped_column, relationship

from app.core.names import (
    MAX_NICKNAME_LENGTH,
    MAX_ORGANIZATION_DESCRIPTION_LENGTH,
    MAX_ORGANIZATION_FORMAL_NAME_LENGTH,
    MAX_ORGANIZATION_LOCATION_LENGTH,
    MAX_ORGANIZATION_NAME_LENGTH,
    MAX_URL_LENGTH,
    MAX_USER_NAME_LENGTH,
)
from app.core.visibility import VISIBILITY_MAX_LENGTH, Visibility
from app.db.base_class import Base, TimestampMixin

if TYPE_CHECKING:
    from app.db.models.game_model import Game


class Organization(TimestampMixin, Base):
    """A group a user can belong to, e.g. an archery club or team."""

    __tablename__ = "organizations"

    name: Mapped[str] = mapped_column(String(MAX_ORGANIZATION_NAME_LENGTH))
    formal_name: Mapped[str | None] = mapped_column(
        String(MAX_ORGANIZATION_FORMAL_NAME_LENGTH), default=None
    )
    description: Mapped[str | None] = mapped_column(
        String(MAX_ORGANIZATION_DESCRIPTION_LENGTH), default=None
    )
    homepage_url: Mapped[str | None] = mapped_column(String(MAX_URL_LENGTH), default=None)
    location: Mapped[str | None] = mapped_column(
        String(MAX_ORGANIZATION_LOCATION_LENGTH), default=None
    )

    parent_organization_id: Mapped[int | None] = mapped_column(
        BigInteger, ForeignKey("organizations.id", ondelete="SET NULL"), index=True, default=None
    )

    # 所属の人みんなに AI の利用(services/ai_access.py)を無料で開ける。下の組織には及ばない。
    # 管理者だけが変える
    ai_enabled: Mapped[bool] = mapped_column(Boolean, default=False, server_default=false())

    parent_organization: Mapped[Organization | None] = relationship(
        remote_side="Organization.id", back_populates="child_organizations", lazy="joined"
    )
    child_organizations: Mapped[list[Organization]] = relationship(
        back_populates="parent_organization", lazy="noload"
    )
    users: Mapped[list[User]] = relationship(back_populates="organization", lazy="noload")


class OrganizationRequest(TimestampMixin, Base):
    """今ある組織に入りたいという申請。一人に一つで、承認か却下・取り下げで消す。"""

    __tablename__ = "organization_requests"

    user_id: Mapped[int] = mapped_column(
        BigInteger, ForeignKey("users.id", ondelete="CASCADE"), unique=True
    )
    organization_id: Mapped[int] = mapped_column(
        BigInteger, ForeignKey("organizations.id", ondelete="CASCADE"), index=True
    )


class Region(TimestampMixin, Base):
    """A region a user can belong to, e.g. a prefecture or state."""

    __tablename__ = "regions"

    name: Mapped[str] = mapped_column(String(100))

    users: Mapped[list[User]] = relationship(back_populates="region", lazy="noload")


class User(TimestampMixin, Base):
    __tablename__ = "users"

    sub: Mapped[str | None] = mapped_column(String(100), unique=True, index=True, default=None)
    name: Mapped[str] = mapped_column(String(MAX_USER_NAME_LENGTH))
    nickname: Mapped[str | None] = mapped_column(String(MAX_NICKNAME_LENGTH), default=None)

    # 承認された所属だけを入れる(services/organization_members.py)
    organization_id: Mapped[int | None] = mapped_column(
        BigInteger, ForeignKey("organizations.id", ondelete="SET NULL"), index=True, default=None
    )
    # 所属の組織に入る人を決められる
    is_organization_manager: Mapped[bool] = mapped_column(
        Boolean, default=False, server_default=false()
    )

    region_id: Mapped[int | None] = mapped_column(
        BigInteger, ForeignKey("regions.id", ondelete="SET NULL"), index=True, default=None
    )

    # 管理者は画面から付け外しせず、db の行を直に書き換えて決める。
    # 直に INSERT しても埋まるよう、既定は db の側にも置く
    is_admin: Mapped[bool] = mapped_column(Boolean, default=False, server_default=false())

    # AI の利用(services/ai_access.py)を、この人に無料で開ける(回数を数えない)。
    # 画面からは変えられず、is_admin と同じく db の行を直に書き換える。
    # 所属の人みんなに開けるなら organizations.ai_enabled
    ai_comment_enabled: Mapped[bool] = mapped_column(
        Boolean, default=False, server_default=false()
    )
    # 記録と日記を外部(Anthropic)に送ることに、本人が画面で同意した時刻。無ければ送らない
    ai_consented_at: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True), default=None
    )

    # 本人のほかにだれへ見せるか(app/core/visibility.py)。既定は非公開
    profile_visibility: Mapped[str] = mapped_column(
        String(VISIBILITY_MAX_LENGTH),
        default=Visibility.PRIVATE,
        server_default=Visibility.PRIVATE.value,
    )
    ranking_visibility: Mapped[str] = mapped_column(
        String(VISIBILITY_MAX_LENGTH),
        default=Visibility.PRIVATE,
        server_default=Visibility.PRIVATE.value,
    )
    # スコアの公開ページ(GET /public/scores)で、ゲームの記録をだれへ見せるか
    score_visibility: Mapped[str] = mapped_column(
        String(VISIBILITY_MAX_LENGTH),
        default=Visibility.PRIVATE,
        server_default=Visibility.PRIVATE.value,
    )
    # プロフィールの画面で、日記をだれへ見せるか
    diary_visibility: Mapped[str] = mapped_column(
        String(VISIBILITY_MAX_LENGTH),
        default=Visibility.PRIVATE,
        server_default=Visibility.PRIVATE.value,
    )

    organization: Mapped[Organization | None] = relationship(
        back_populates="users", lazy="noload"
    )
    region: Mapped[Region | None] = relationship(back_populates="users", lazy="noload")
    games: Mapped[list[Game]] = relationship(
        back_populates="user", cascade="all, delete-orphan", lazy="noload"
    )
