package io.github.ichir0roie.archieves.ui.profile

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.OrganizationMemberRead
import io.github.ichir0roie.archieves.api.OrganizationMembersRead
import io.github.ichir0roie.archieves.api.OrganizationRead
import io.github.ichir0roie.archieves.api.OrganizationRequestRead
import io.github.ichir0roie.archieves.api.approveOrganizationRequest
import io.github.ichir0roie.archieves.api.organization
import io.github.ichir0roie.archieves.api.organizationMembers
import io.github.ichir0roie.archieves.api.rejectOrganizationRequest
import io.github.ichir0roie.archieves.api.removeOrganizationMember
import io.github.ichir0roie.archieves.api.setOrganizationManager
import io.github.ichir0roie.archieves.state.Attempt
import io.github.ichir0roie.archieves.state.LoadFailure
import io.github.ichir0roie.archieves.state.Loadable
import io.github.ichir0roie.archieves.ui.ConfirmDialog
import io.github.ichir0roie.archieves.ui.ErrorText
import io.github.ichir0roie.archieves.ui.LoadStatus
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.LocalNav
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.Route
import io.github.ichir0roie.archieves.ui.ScreenModel
import io.github.ichir0roie.archieves.ui.SectionTitle
import io.github.ichir0roie.archieves.ui.formatDateTime
import io.github.ichir0roie.archieves.ui.settings.OrganizationAiPlan
import io.github.ichir0roie.archieves.ui.settings.OrganizationAiPlanModel
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "Organization"

/**
 * 組織の画面に出すもの。
 *
 * @property members メンバーと、承認を待っている申請。組織を管理する人と管理者にだけ読める(ほかの人には null)
 */
data class OrganizationPage(
    val organization: OrganizationRead,
    val members: OrganizationMembersRead?,
)

/** メンバーを変える操作の具合 */
data class MemberAction(
    val busy: Boolean = false,
    val failure: LoadFailure? = null,
)

class OrganizationModel(
    app: AppContainer,
    private val organizationId: Int,
) : ScreenModel(app) {
    val page = MutableStateFlow(Loadable<OrganizationPage>())
    val action = MutableStateFlow(MemberAction())

    init {
        load()
    }

    fun load() {
        page.load("組織を読めなかった") {
            coroutineScope {
                val organization = async { app.api.organization(organizationId) }
                val members = async { app.api.organizationMembers(organizationId) }
                OrganizationPage(organization.await(), members.await())
            }
        }
    }

    fun approve(request: OrganizationRequestRead) =
        change("申請を承認できなかった") { app.api.approveOrganizationRequest(organizationId, request.id) }

    fun reject(request: OrganizationRequestRead) = change("申請を断れなかった") { app.api.rejectOrganizationRequest(organizationId, request.id) }

    fun setManager(
        member: OrganizationMemberRead,
        isManager: Boolean,
    ) = change("管理する人を変えられなかった") { app.api.setOrganizationManager(organizationId, member.userId, isManager) }

    fun remove(member: OrganizationMemberRead) = change("メンバーを外せなかった") { app.api.removeOrganizationMember(organizationId, member.userId) }

    /** 変えたあとは、読み直さずに応答で差し替える */
    private fun change(
        what: String,
        call: suspend () -> OrganizationMembersRead,
    ) {
        if (action.value.busy) return
        action.value = MemberAction(busy = true)
        viewModelScope.launch {
            when (val result = app.calls.attempt(what, call)) {
                is Attempt.Done -> {
                    page.update { loadable -> loadable.copy(value = loadable.value?.copy(members = result.value)) }
                    action.value = MemberAction()
                }
                is Attempt.Failed -> {
                    action.value = MemberAction(failure = result.failure)
                    // ほかの管理する人が先に片付けた・自分が管理から外された。今の様子を読み直して見せる
                    if (result.failure == LoadFailure.UNAVAILABLE) load()
                }
            }
        }
    }
}

/** 組織の情報。組織を管理する人と管理者には、参加の申請とメンバーも出す */
@Composable
fun OrganizationScreen(organizationId: Int) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val model = viewModel(key = "organization-$organizationId") { OrganizationModel(app, organizationId) }
    val aiPlan = viewModel(key = "organization-ai-plan-$organizationId") { OrganizationAiPlanModel(app, organizationId) }
    val page by model.page.collectAsStateWithLifecycle()
    val action by model.action.collectAsStateWithLifecycle()
    val value = page.value
    var removing by rememberSaveable { mutableStateOf<Int?>(null) }
    Page(title = stringResource(R.string.organization_title)) { padding ->
        PullToRefreshBox(
            // 初めの読み込みは LoadStatus が出す
            isRefreshing = page.loading && value != null,
            onRefresh = {
                model.load()
                aiPlan.load()
            },
            modifier = Modifier.padding(padding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (value == null || page.failure != null) {
                    item { LoadStatus(page, onRetry = model::load) }
                }
                if (value != null) {
                    item(key = "info") {
                        OrganizationInfo(
                            organization = value.organization,
                            onOpenParent = { nav.go(Route.Organization(it)) },
                        )
                    }
                    value.members?.let { members ->
                        action.failure?.let { failure ->
                            item(key = "failure") { ErrorText(stringResource(failure.actionMessage)) }
                        }
                        item(key = "requests") {
                            Requests(
                                requests = members.requests,
                                enabled = !action.busy,
                                onApprove = model::approve,
                                onReject = model::reject,
                            )
                        }
                        item(key = "members") {
                            Members(
                                members = members.members,
                                enabled = !action.busy,
                                onSetManager = model::setManager,
                                onRemove = { removing = it.userId },
                            )
                        }
                    }
                    item(key = "ai-plan") { OrganizationAiPlan(aiPlan) }
                }
            }
        }
    }
    value?.members?.members?.firstOrNull { it.userId == removing }?.let { member ->
        ConfirmDialog(
            title = stringResource(R.string.organization_remove_title),
            message = stringResource(R.string.organization_remove_confirm, member.userName),
            confirmLabel = stringResource(R.string.organization_remove),
            onConfirm = {
                removing = null
                model.remove(member)
            },
            onDismiss = { removing = null },
        )
    }
}

private val LoadFailure.actionMessage: Int
    get() =
        when (this) {
            LoadFailure.REJECTED, LoadFailure.SERVER -> R.string.organization_action_failed
            else -> saveMessage
        }

/** http・https の URL か。だれでも入れられる値なので、ほかの形の URL は開かせず文字で出す(Web の ExternalLink と同じ) */
private fun isHttpUrl(url: String): Boolean = url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)

@Composable
private fun OrganizationInfo(
    organization: OrganizationRead,
    onOpenParent: (Int) -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    Panel {
        Text(
            text = organization.name,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        organization.formalName?.let { Muted(it) }
        organization.description?.let { Text(it) }
        organization.location?.let {
            Labeled(R.string.organization_location) { Text(it) }
        }
        organization.homepageUrl?.let { url ->
            Labeled(R.string.organization_homepage) {
                if (isHttpUrl(url)) {
                    TextButton(
                        onClick = {
                            try {
                                uriHandler.openUri(url)
                            } catch (e: IllegalArgumentException) {
                                // 開けるアプリ(ブラウザ)が無い端末でも、落とさない
                                Log.w(TAG, "ホームページを開けなかった", e)
                            }
                        },
                        contentPadding = PaddingValues(0.dp),
                    ) { Text(url) }
                } else {
                    Text(url)
                }
            }
        }
        organization.parentOrganization?.let { parent ->
            Labeled(R.string.organization_parent) {
                TextButton(
                    onClick = { onOpenParent(parent.id) },
                    contentPadding = PaddingValues(0.dp),
                ) { Text(parent.name) }
            }
        }
    }
}

@Composable
private fun Labeled(
    label: Int,
    content: @Composable () -> Unit,
) {
    Column {
        Muted(stringResource(label))
        content()
    }
}

@Composable
private fun Requests(
    requests: List<OrganizationRequestRead>,
    enabled: Boolean,
    onApprove: (OrganizationRequestRead) -> Unit,
    onReject: (OrganizationRequestRead) -> Unit,
) {
    Panel {
        SectionTitle(stringResource(R.string.organization_requests))
        Muted(stringResource(R.string.organization_members_note))
        if (requests.isEmpty()) {
            Text(stringResource(R.string.organization_no_requests))
        }
        for (request in requests) {
            HorizontalDivider()
            Text(personName(request.userName, request.userNickname))
            Muted(stringResource(R.string.organization_requested_at, formatDateTime(request.createdAt)))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                OutlinedButton(
                    onClick = { onReject(request) },
                    enabled = enabled,
                ) { Text(stringResource(R.string.organization_reject)) }
                Button(
                    onClick = { onApprove(request) },
                    enabled = enabled,
                ) { Text(stringResource(R.string.organization_approve)) }
            }
        }
    }
}

@Composable
private fun Members(
    members: List<OrganizationMemberRead>,
    enabled: Boolean,
    onSetManager: (OrganizationMemberRead, Boolean) -> Unit,
    onRemove: (OrganizationMemberRead) -> Unit,
) {
    Panel {
        SectionTitle(stringResource(R.string.organization_members, members.size))
        if (members.isEmpty()) {
            Text(stringResource(R.string.organization_no_members))
        }
        for (member in members) {
            HorizontalDivider()
            MemberRow(
                member = member,
                enabled = enabled,
                onSetManager = { onSetManager(member, it) },
                onRemove = { onRemove(member) },
            )
        }
    }
}

@Composable
private fun MemberRow(
    member: OrganizationMemberRead,
    enabled: Boolean,
    onSetManager: (Boolean) -> Unit,
    onRemove: () -> Unit,
) {
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(personName(member.userName, member.userNickname))
            if (member.isManager) Muted(stringResource(R.string.organization_manager))
        }
        Box {
            IconButton(
                onClick = { menuOpen = true },
                enabled = enabled,
            ) {
                Icon(
                    imageVector = Icons.Filled.MoreVert,
                    contentDescription = stringResource(R.string.organization_member_actions, member.userName),
                )
            }
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
            ) {
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(
                                if (member.isManager) R.string.organization_unmake_manager else R.string.organization_make_manager,
                            ),
                        )
                    },
                    onClick = {
                        menuOpen = false
                        onSetManager(!member.isManager)
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.organization_remove)) },
                    onClick = {
                        menuOpen = false
                        onRemove()
                    },
                )
            }
        }
    }
}
