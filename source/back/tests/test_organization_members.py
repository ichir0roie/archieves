"""所属: 本人が選ぶ・組織を管理する人が承認する。"""

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.db import Organization, OrganizationRequest

MINE = "/api/v1/users/me/organization"


@pytest.fixture()
def club(current_user, factories) -> Organization:
    """自分が管理する組織。"""
    club = factories.OrganizationFactory(name="上尾の会")
    current_user.organization_id = club.id
    current_user.is_organization_manager = True
    return club


def _choose(client: TestClient, name: str | None) -> dict:
    response = client.put(MINE, json={"name": name})
    assert response.status_code == 200
    return response.json()


def _requests(s: Session) -> list[tuple[int, int]]:
    return [
        (request.user_id, request.organization_id)
        for request in s.scalars(select(OrganizationRequest))
    ]


# ---- 本人が選ぶ ----


def test_i_belong_nowhere_at_first(client: TestClient) -> None:
    assert client.get(MINE).json() == {
        "organization": None,
        "is_manager": False,
        "requested_organization": None,
        "pending_requests": 0,
    }


def test_a_new_organization_is_managed_by_who_made_it(client: TestClient, current_user) -> None:
    mine = _choose(client, "  新しい会  ")

    assert mine["organization"]["name"] == "新しい会"
    assert mine["organization"]["id"] == current_user.organization_id
    assert mine["is_manager"] is True


@pytest.mark.parametrize("member_count", [0, 1])
def test_joining_an_existing_organization_waits_for_approval(
    client: TestClient, s: Session, current_user, factories, member_count: int
) -> None:
    """だれもいない組織でも、名前を打つだけでは入れない。"""
    club = factories.OrganizationFactory(name="ある会")
    factories.UserFactory.create_batch(member_count, organization=club)

    mine = _choose(client, "ある会")

    assert mine["organization"] is None
    assert mine["requested_organization"] == {"id": club.id, "name": "ある会"}
    assert current_user.organization_id is None
    assert _requests(s) == [(current_user.id, club.id)]


def test_asking_again_keeps_my_place(client: TestClient, s: Session, factories) -> None:
    factories.OrganizationFactory(name="ある会")
    _choose(client, "ある会")
    request = s.scalars(select(OrganizationRequest)).one()

    _choose(client, "ある会")

    assert s.scalars(select(OrganizationRequest)).one().id == request.id


def test_i_stay_where_i_am_until_i_am_approved(
    client: TestClient, s: Session, current_user, club, factories
) -> None:
    factories.OrganizationFactory(name="移る先")

    mine = _choose(client, "移る先")
    assert mine["organization"]["name"] == "上尾の会"
    assert mine["is_manager"] is True
    assert mine["requested_organization"]["name"] == "移る先"

    # 今の所属を選び直すと、申請を取り下げる
    mine = _choose(client, "上尾の会")
    assert mine["requested_organization"] is None
    assert mine["is_manager"] is True
    assert current_user.organization_id == club.id
    assert _requests(s) == []


def test_only_the_last_request_is_kept(
    client: TestClient, s: Session, current_user, factories
) -> None:
    factories.OrganizationFactory(name="一つ目")
    second = factories.OrganizationFactory(name="二つ目")

    _choose(client, "一つ目")
    _choose(client, "二つ目")

    assert _requests(s) == [(current_user.id, second.id)]


def test_i_leave_and_withdraw(
    client: TestClient, s: Session, current_user, club, factories
) -> None:
    factories.OrganizationFactory(name="移る先")
    _choose(client, "移る先")

    mine = _choose(client, None)

    assert mine["organization"] is None
    assert mine["requested_organization"] is None
    assert mine["is_manager"] is False
    assert current_user.is_organization_manager is False
    assert _requests(s) == []


@pytest.mark.parametrize(
    "payload",
    [
        {},
        {"name": ""},
        {"name": "   "},
        {"name": "x" * 101},
    ],
)
def test_a_broken_name_is_rejected(client: TestClient, payload: dict) -> None:
    assert client.put(MINE, json=payload).status_code == 422


# ---- 管理する人が決める ----


def test_a_manager_sees_requests_and_members(
    client: TestClient, current_user, club, factories
) -> None:
    member = factories.UserFactory(name="Aoi", organization=club)
    request = factories.OrganizationRequestFactory(organization=club)
    factories.OrganizationRequestFactory()
    factories.UserFactory()

    assert client.get(MINE).json()["pending_requests"] == 1
    body = client.get(f"/api/v1/organizations/{club.id}/members").json()

    assert [(r["id"], r["user_id"]) for r in body["requests"]] == [(request.id, request.user_id)]
    assert [(m["user_id"], m["is_manager"]) for m in body["members"]] == [
        (current_user.id, True),
        (member.id, False),
    ]


def test_a_manager_approves(client: TestClient, s: Session, club, factories) -> None:
    old = factories.OrganizationFactory()
    user = factories.UserFactory(organization=old, is_organization_manager=True)
    request = factories.OrganizationRequestFactory(organization=club, user=user)

    response = client.post(f"/api/v1/organizations/{club.id}/requests/{request.id}/approve")

    assert response.status_code == 200
    assert response.json()["requests"] == []
    assert user.organization_id == club.id
    # 前の組織を管理していても、移った先では管理しない
    assert user.is_organization_manager is False
    assert _requests(s) == []


def test_a_manager_rejects(client: TestClient, s: Session, club, factories) -> None:
    user = factories.UserFactory()
    request = factories.OrganizationRequestFactory(organization=club, user=user)

    response = client.delete(f"/api/v1/organizations/{club.id}/requests/{request.id}")

    assert response.status_code == 200
    assert user.organization_id is None
    assert _requests(s) == []


def test_a_manager_appoints_and_removes(client: TestClient, club, factories) -> None:
    member = factories.UserFactory(organization=club)
    path = f"/api/v1/organizations/{club.id}/members/{member.id}"

    assert client.patch(path, json={"is_manager": True}).status_code == 200
    assert member.is_organization_manager is True

    response = client.delete(path)
    assert response.status_code == 200
    assert member.id not in [m["user_id"] for m in response.json()["members"]]
    assert member.organization_id is None
    assert member.is_organization_manager is False


def test_an_admin_manages_every_organization(client: TestClient, current_user, factories) -> None:
    current_user.is_admin = True
    request = factories.OrganizationRequestFactory()
    path = f"/api/v1/organizations/{request.organization_id}"

    assert client.get(f"{path}/members").status_code == 200
    assert client.post(f"{path}/requests/{request.id}/approve").status_code == 200
    assert client.get("/api/v1/organizations/999999999/members").status_code == 404


@pytest.mark.parametrize("belongs", ["member", "manager_elsewhere", "nowhere"])
def test_others_cannot_manage(client: TestClient, current_user, factories, belongs: str) -> None:
    request = factories.OrganizationRequestFactory()
    club_id = request.organization_id
    if belongs == "member":
        current_user.organization_id = club_id
    if belongs == "manager_elsewhere":
        current_user.organization_id = factories.OrganizationFactory().id
        current_user.is_organization_manager = True
    path = f"/api/v1/organizations/{club_id}"

    assert client.get(f"{path}/members").status_code == 403
    assert client.post(f"{path}/requests/{request.id}/approve").status_code == 403
    assert client.delete(f"{path}/requests/{request.id}").status_code == 403
    me = f"{path}/members/{current_user.id}"
    assert client.patch(me, json={"is_manager": True}).status_code == 403
    assert client.delete(me).status_code == 403


def test_rows_of_another_organization_are_not_found(client: TestClient, club, factories) -> None:
    other = factories.OrganizationRequestFactory()
    outsider = factories.UserFactory()
    path = f"/api/v1/organizations/{club.id}"

    assert client.post(f"{path}/requests/{other.id}/approve").status_code == 404
    assert client.delete(f"{path}/requests/{other.id}").status_code == 404
    assert (
        client.patch(f"{path}/members/{outsider.id}", json={"is_manager": True}).status_code == 404
    )
    assert client.delete(f"{path}/members/{outsider.id}").status_code == 404
