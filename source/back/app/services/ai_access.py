"""AI の利用(こちらの費用で Claude API を呼ぶもの)を、だれに使わせるか。

使えるのは、権利と同意の両方がある人だけ。
- 権利: 本人(users.ai_comment_enabled)か、所属の組織(organizations.ai_enabled)に開けてある
- 同意: 記録と日記を Anthropic に送ることに、本人が画面で同意した(users.ai_consented_at)

本人の AI がトークン(MCP)で読み書きする分は、こちらの費用も送り先も関わらないので、ここを見ない。
"""

from datetime import UTC, datetime

from sqlalchemy.orm import Session

from app.crud import organization as organization_crud
from app.db import User
from app.schemas.ai_setting import AiSettingRead


def is_available(s: Session, user: User) -> bool:
    if user.ai_comment_enabled:
        return True
    if user.organization_id is None:
        return False
    organization = organization_crud.get_organization(s, user.organization_id)
    return organization is not None and organization.ai_enabled


def can_use_ai(s: Session, user: User) -> bool:
    return user.ai_consented_at is not None and is_available(s, user)


def read_setting(s: Session, user: User) -> AiSettingRead:
    return AiSettingRead(
        available=is_available(s, user),
        consented=user.ai_consented_at is not None,
    )


def save_consent(s: Session, user: User, consented: bool) -> None:
    """同意した時刻は、取り消すまで変えない。"""
    if not consented:
        user.ai_consented_at = None
    elif user.ai_consented_at is None:
        user.ai_consented_at = datetime.now(UTC)
    s.flush()
