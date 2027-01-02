"""組織のメンバーと、入りたいという申請。"""

from sqlalchemy import delete, func, select
from sqlalchemy.orm import Session

from app.db import Organization, OrganizationRequest, User


def list_members(s: Session, organization_id: int) -> list[User]:
    """管理する人を先に、名前の順。"""
    return list(
        s.scalars(
            select(User)
            .where(User.organization_id == organization_id)
            .order_by(User.is_organization_manager.desc(), User.name, User.id)
        )
    )


def get_member(s: Session, organization_id: int, user_id: int) -> User | None:
    return s.scalar(select(User).where(User.id == user_id, User.organization_id == organization_id))


def set_membership(
    s: Session,
    user: User,
    organization_id: int | None,
    *,
    is_manager: bool = False,
) -> None:
    user.organization_id = organization_id
    user.is_organization_manager = is_manager
    s.flush()


def get_request_of(s: Session, user_id: int) -> tuple[OrganizationRequest, Organization] | None:
    row = s.execute(
        select(OrganizationRequest, Organization)
        .join(Organization, Organization.id == OrganizationRequest.organization_id)
        .where(OrganizationRequest.user_id == user_id)
    ).one_or_none()
    return None if row is None else (row[0], row[1])


def get_request(
    s: Session,
    organization_id: int,
    request_id: int,
) -> tuple[OrganizationRequest, User] | None:
    row = s.execute(
        select(OrganizationRequest, User)
        .join(User, User.id == OrganizationRequest.user_id)
        .where(
            OrganizationRequest.id == request_id,
            OrganizationRequest.organization_id == organization_id,
        )
    ).one_or_none()
    return None if row is None else (row[0], row[1])


def list_requests(s: Session, organization_id: int) -> list[tuple[OrganizationRequest, User]]:
    """古い順。"""
    stmt = (
        select(OrganizationRequest, User)
        .join(User, User.id == OrganizationRequest.user_id)
        .where(OrganizationRequest.organization_id == organization_id)
        .order_by(OrganizationRequest.id)
    )
    return [(request, user) for request, user in s.execute(stmt).tuples()]


def count_requests(s: Session, organization_id: int | None = None) -> int:
    """承認を待っている申請の数。組織を渡さなければ全部。"""
    stmt = select(func.count(OrganizationRequest.id))
    if organization_id is not None:
        stmt = stmt.where(OrganizationRequest.organization_id == organization_id)
    return s.scalar(stmt) or 0


def add_request(s: Session, user_id: int, organization_id: int) -> None:
    s.add(OrganizationRequest(user_id=user_id, organization_id=organization_id))
    s.flush()


def delete_request_of(s: Session, user_id: int) -> None:
    s.execute(delete(OrganizationRequest).where(OrganizationRequest.user_id == user_id))
