from datetime import datetime
from urllib.parse import urlparse

from pydantic import BaseModel, ConfigDict, Field, field_validator

from app.core.names import (
    MAX_ORGANIZATION_DESCRIPTION_LENGTH,
    MAX_ORGANIZATION_FORMAL_NAME_LENGTH,
    MAX_ORGANIZATION_LOCATION_LENGTH,
    MAX_ORGANIZATION_NAME_LENGTH,
    MAX_URL_LENGTH,
)
from app.schemas.base import ResponseModel


class OrganizationBase(BaseModel):
    name: str
    formal_name: str | None = None
    description: str | None = None
    homepage_url: str | None = None
    location: str | None = None
    parent_organization_id: int | None = None


def _check_http_url(value: str | None) -> str | None:
    # 組織はだれでも作れ、ほかの人の画面にリンクとして出るので、
    # javascript: などの URL を入れさせない
    url = None if value is None else urlparse(value)
    if url is not None and (url.scheme not in ("http", "https") or not url.netloc):
        raise ValueError("homepage_url must be an http(s) URL")
    return value


class OrganizationCreate(OrganizationBase):
    # 長さは db の列と揃え、超えたら 500 でなく 422 にする
    # (応答の OrganizationBase には付けない。今ある行が合わずに読めなくなるため)
    name: str = Field(min_length=1, max_length=MAX_ORGANIZATION_NAME_LENGTH)
    formal_name: str | None = Field(
        default=None,
        max_length=MAX_ORGANIZATION_FORMAL_NAME_LENGTH,
    )
    description: str | None = Field(
        default=None,
        max_length=MAX_ORGANIZATION_DESCRIPTION_LENGTH,
    )
    homepage_url: str | None = Field(default=None, max_length=MAX_URL_LENGTH)
    location: str | None = Field(default=None, max_length=MAX_ORGANIZATION_LOCATION_LENGTH)

    @field_validator("homepage_url")
    @classmethod
    def _http_url(cls, value: str | None) -> str | None:
        return _check_http_url(value)


class OrganizationUpdate(BaseModel):
    """管理者が組織を直す。送った欄だけを書き、null は空にする(名前は空にできない)"""

    name: str | None = Field(
        default=None,
        min_length=1,
        max_length=MAX_ORGANIZATION_NAME_LENGTH,
    )
    formal_name: str | None = Field(
        default=None,
        max_length=MAX_ORGANIZATION_FORMAL_NAME_LENGTH,
    )
    description: str | None = Field(
        default=None,
        max_length=MAX_ORGANIZATION_DESCRIPTION_LENGTH,
    )
    homepage_url: str | None = Field(default=None, max_length=MAX_URL_LENGTH)
    location: str | None = Field(default=None, max_length=MAX_ORGANIZATION_LOCATION_LENGTH)
    parent_organization_id: int | None = None
    ai_enabled: bool | None = None

    @field_validator("homepage_url")
    @classmethod
    def _http_url(cls, value: str | None) -> str | None:
        return _check_http_url(value)

    @field_validator("ai_enabled")
    @classmethod
    def _ai_enabled_not_null(cls, value: bool | None) -> bool:
        if value is None:
            raise ValueError("ai_enabled cannot be null")
        return value

    @field_validator("name")
    @classmethod
    def _name_not_null(cls, value: str | None) -> str:
        # 欄を送らなければ validator は呼ばれないので、ここに来る None は明示の null
        if value is None:
            raise ValueError("name cannot be null")
        return value


class OrganizationSummary(ResponseModel):
    id: int
    name: str


class OrganizationRead(OrganizationBase, ResponseModel):
    id: int
    parent_organization: OrganizationSummary | None = None


class AdminOrganizationRead(OrganizationRead):
    """管理者の一覧の組織。所属している利用者と、承認を待っている申請の数を足す"""

    user_count: int
    request_count: int
    # 所属の人みんなに AI の利用を開けてある
    ai_enabled: bool


class MyOrganizationWrite(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True)

    # 組織の名前。null なら所属から抜け、申請も取り下げる
    name: str | None = Field(min_length=1, max_length=MAX_ORGANIZATION_NAME_LENGTH)


class MyOrganizationRead(ResponseModel):
    organization: OrganizationSummary | None
    # 所属の組織に入る人を決められる
    is_manager: bool
    # 承認を待っている組織
    requested_organization: OrganizationSummary | None
    # 自分が決める、承認を待っている申請の数。管理する人でなければ 0
    pending_requests: int


class OrganizationRequestRead(ResponseModel):
    id: int
    user_id: int
    user_name: str
    user_nickname: str | None
    created_at: datetime


class OrganizationMemberRead(ResponseModel):
    user_id: int
    user_name: str
    user_nickname: str | None
    is_manager: bool


class OrganizationMemberUpdate(BaseModel):
    is_manager: bool


class OrganizationMembersRead(ResponseModel):
    """組織を管理する人が見る、承認を待っている申請とメンバー。"""

    requests: list[OrganizationRequestRead]
    members: list[OrganizationMemberRead]
