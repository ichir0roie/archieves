package io.github.ichir0roie.archieves.api

import io.ktor.client.call.body
import io.ktor.http.HttpMethod

// 組織の口

/** 組織の名前の最大の長さ。API の app/core/names.py の MAX_ORGANIZATION_NAME_LENGTH と揃える */
const val MAX_ORGANIZATION_NAME_LENGTH = 100

/** 名前が q で始まる組織 */
suspend fun ArchievesApi.searchOrganizations(q: String): List<OrganizationSummary> = get("organizations/search", "q" to q)

suspend fun ArchievesApi.organization(organizationId: Int): OrganizationRead = get("organizations/$organizationId")

/** 本人の所属と、承認を待っている組織 */
suspend fun ArchievesApi.myOrganization(): MyOrganizationRead = get("users/me/organization")

/** 所属を名前で選ぶ。今ある組織なら承認を待ち、まだ無い組織なら作って入る。null なら抜ける */
suspend fun ArchievesApi.chooseMyOrganization(name: String?): MyOrganizationRead = put("users/me/organization", MyOrganizationWrite(name))

/** 組織のメンバーと、承認を待っている申請。組織を管理する人と管理者だけが読める(ほかの人には null) */
suspend fun ArchievesApi.organizationMembers(organizationId: Int): OrganizationMembersRead? =
    try {
        get<OrganizationMembersRead>("organizations/$organizationId/members")
    } catch (e: ApiException) {
        if (e.status == 403) null else throw e
    }

// 下の四つは、変えたあとのメンバーと申請を返す。ほかの管理する人が先に片付けていたら 404、管理から外されていたら 403

suspend fun ArchievesApi.approveOrganizationRequest(
    organizationId: Int,
    requestId: Int,
): OrganizationMembersRead = post("organizations/$organizationId/requests/$requestId/approve")

suspend fun ArchievesApi.rejectOrganizationRequest(
    organizationId: Int,
    requestId: Int,
): OrganizationMembersRead = send(HttpMethod.Delete, "organizations/$organizationId/requests/$requestId").read()

/** 組織を管理する人にする・外す */
suspend fun ArchievesApi.setOrganizationManager(
    organizationId: Int,
    userId: Int,
    isManager: Boolean,
): OrganizationMembersRead = patch("organizations/$organizationId/members/$userId", OrganizationMemberUpdate(isManager))

suspend fun ArchievesApi.removeOrganizationMember(
    organizationId: Int,
    userId: Int,
): OrganizationMembersRead = send(HttpMethod.Delete, "organizations/$organizationId/members/$userId").read()

/** 組織が払う AI のサブスク。組織を管理する人と管理者だけが読める(ほかの人には null) */
suspend fun ArchievesApi.organizationAiBilling(organizationId: Int): AiBillingRead? =
    try {
        get<AiBillingRead>("organizations/$organizationId/ai-subscription")
    } catch (e: ApiException) {
        if (e.status == 403) null else throw e
    }

/** 組織のサブスクを申し込む・一人の月額の上限を変える・解約をやめる */
suspend fun ArchievesApi.saveOrganizationAiSubscription(
    organizationId: Int,
    maxUsd: Int,
): AiBillingRead = put("organizations/$organizationId/ai-subscription", AiSubscriptionWrite(maxUsd = maxUsd))

/** 組織のサブスクを解約する。その月の終わりまでは使える */
suspend fun ArchievesApi.cancelOrganizationAiSubscription(organizationId: Int): AiBillingRead =
    send(HttpMethod.Delete, "organizations/$organizationId/ai-subscription").body()
