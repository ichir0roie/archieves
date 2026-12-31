"""所属。だれでも組織に入れると、「同じ組織の人にだけ見せる」記録がだれにでも見えてしまうので、
今ある組織に入るには、その組織を管理する人か管理者の承認が要る。

承認されるまでは申請(organization_requests)に置き、users.organization_id は承認された所属だけを
持つ。
どの関数もコミットは呼ぶ側がする。
"""

from sqlalchemy.orm import Session

from app.core.errors import ForbiddenError
from app.crud import organization as organization_crud
from app.crud import organization_member as member_crud
from app.db import OrganizationRequest, User
from app.schemas.organization import (
    MyOrganizationRead,
    OrganizationCreate,
    OrganizationMemberRead,
    OrganizationMembersRead,
    OrganizationRequestRead,
    OrganizationSummary,
)


def require_manager(me: User, organization_id: int) -> None:
    """組織を管理する人か、管理者でなければ 403 にする。"""
    is_manager = me.is_organization_manager and me.organization_id == organization_id
    if not (is_manager or me.is_admin):
        raise ForbiddenError("Organization managers only")


def read_mine(s: Session, me: User) -> MyOrganizationRead:
    organization = (
        None
        if me.organization_id is None
        else organization_crud.get_organization(s, me.organization_id)
    )
    requested = member_crud.get_request_of(s, me.id)
    return MyOrganizationRead(
        organization=(
            None if organization is None else OrganizationSummary.model_validate(organization)
        ),
        is_manager=me.is_organization_manager,
        requested_organization=(
            None if requested is None else OrganizationSummary.model_validate(requested[1])
        ),
        pending_requests=(
            member_crud.count_requests(s, me.organization_id)
            if me.is_organization_manager and me.organization_id is not None
            else 0
        ),
    )


def choose(s: Session, me: User, name: str | None) -> None:
    """本人が所属を名前で選ぶ。None なら抜ける。

    - 今の所属と同じ: 出していた申請を取り下げる
    - まだ無い組織: 作って、すぐに入る。作った人が管理する
    - 今ある組織: 承認を待つ。それまで今の所属のまま
    """
    organization = None if name is None else organization_crud.get_organization_by_name(s, name)
    requested = member_crud.get_request_of(s, me.id)
    if organization is not None and requested is not None and requested[1].id == organization.id:
        return
    member_crud.delete_request_of(s, me.id)
    if name is None:
        member_crud.set_membership(s, me, None)
    elif organization is None:
        created = organization_crud.create_organization(s, OrganizationCreate(name=name))
        member_crud.set_membership(s, me, created.id, is_manager=True)
    elif organization.id != me.organization_id:
        member_crud.add_request(s, me.id, organization.id)


def approve(s: Session, request: OrganizationRequest, user: User) -> None:
    member_crud.set_membership(s, user, request.organization_id)
    member_crud.delete_request_of(s, user.id)


def read_members(s: Session, organization_id: int) -> OrganizationMembersRead:
    return OrganizationMembersRead(
        requests=[
            OrganizationRequestRead(
                id=request.id,
                user_id=user.id,
                user_name=user.name,
                user_nickname=user.nickname,
                created_at=request.created_at,
            )
            for request, user in member_crud.list_requests(s, organization_id)
        ],
        members=[
            OrganizationMemberRead(
                user_id=user.id,
                user_name=user.name,
                user_nickname=user.nickname,
                is_manager=user.is_organization_manager,
            )
            for user in member_crud.list_members(s, organization_id)
        ],
    )
