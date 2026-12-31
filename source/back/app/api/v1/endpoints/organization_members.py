"""所属を選ぶ口(本人)と、組織に入る人を決める口(組織を管理する人・管理者)。"""

from fastapi import APIRouter, Depends
from sqlalchemy.orm import Session

from app.api import deps
from app.crud import organization as organization_crud
from app.crud import organization_member as member_crud
from app.db import OrganizationRequest, User
from app.schemas.organization import (
    MyOrganizationRead,
    MyOrganizationWrite,
    OrganizationMembersRead,
    OrganizationMemberUpdate,
)
from app.services import organization_members as member_service

router = APIRouter()


def get_managed_organization_id(
    organization_id: int,
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> int:
    """パスの組織を me が管理できることを確かめる。"""
    member_service.require_manager(me, organization_id)
    deps.get_or_404(
        organization_crud.get_organization,
        s,
        organization_id,
        detail="Organization not found",
    )
    return organization_id


def _request_or_404(
    s: Session,
    organization_id: int,
    request_id: int,
) -> tuple[OrganizationRequest, User]:
    return deps.get_or_404(
        member_crud.get_request,
        s,
        organization_id,
        request_id,
        detail="Organization request not found",
    )


def _member_or_404(s: Session, organization_id: int, user_id: int) -> User:
    return deps.get_or_404(
        member_crud.get_member,
        s,
        organization_id,
        user_id,
        detail="Organization member not found",
    )


@router.get("/users/me/organization", response_model=MyOrganizationRead)
def get_my_organization(
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> MyOrganizationRead:
    return member_service.read_mine(s, me)


@router.put("/users/me/organization", response_model=MyOrganizationRead)
def choose_my_organization(
    organization_in: MyOrganizationWrite,
    me: User = Depends(deps.get_me),
    s: Session = Depends(deps.get_session),
) -> MyOrganizationRead:
    """所属を選ぶ。今ある組織なら承認を待ち、まだ無い組織なら作って入る。null なら抜ける。"""
    member_service.choose(s, me, organization_in.name)
    result = member_service.read_mine(s, me)
    s.commit()
    return result


@router.get("/organizations/{organization_id}/members", response_model=OrganizationMembersRead)
def list_organization_members(
    organization_id: int = Depends(get_managed_organization_id),
    s: Session = Depends(deps.get_session),
) -> OrganizationMembersRead:
    return member_service.read_members(s, organization_id)


@router.post(
    "/organizations/{organization_id}/requests/{request_id}/approve",
    response_model=OrganizationMembersRead,
)
def approve_organization_request(
    request_id: int,
    organization_id: int = Depends(get_managed_organization_id),
    s: Session = Depends(deps.get_session),
) -> OrganizationMembersRead:
    member_service.approve(s, *_request_or_404(s, organization_id, request_id))
    result = member_service.read_members(s, organization_id)
    s.commit()
    return result


@router.delete(
    "/organizations/{organization_id}/requests/{request_id}",
    response_model=OrganizationMembersRead,
)
def reject_organization_request(
    request_id: int,
    organization_id: int = Depends(get_managed_organization_id),
    s: Session = Depends(deps.get_session),
) -> OrganizationMembersRead:
    _, user = _request_or_404(s, organization_id, request_id)
    member_crud.delete_request_of(s, user.id)
    result = member_service.read_members(s, organization_id)
    s.commit()
    return result


@router.patch(
    "/organizations/{organization_id}/members/{user_id}",
    response_model=OrganizationMembersRead,
)
def update_organization_member(
    user_id: int,
    member_in: OrganizationMemberUpdate,
    organization_id: int = Depends(get_managed_organization_id),
    s: Session = Depends(deps.get_session),
) -> OrganizationMembersRead:
    """組織を管理する人にする・外す。"""
    member = _member_or_404(s, organization_id, user_id)
    member_crud.set_membership(s, member, organization_id, is_manager=member_in.is_manager)
    result = member_service.read_members(s, organization_id)
    s.commit()
    return result


@router.delete(
    "/organizations/{organization_id}/members/{user_id}",
    response_model=OrganizationMembersRead,
)
def remove_organization_member(
    user_id: int,
    organization_id: int = Depends(get_managed_organization_id),
    s: Session = Depends(deps.get_session),
) -> OrganizationMembersRead:
    member_crud.set_membership(s, _member_or_404(s, organization_id, user_id), None)
    result = member_service.read_members(s, organization_id)
    s.commit()
    return result
