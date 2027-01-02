package io.github.ichir0roie.archieves.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.MAX_NICKNAME_LENGTH
import io.github.ichir0roie.archieves.api.MAX_PROFILE_NAME_LENGTH
import io.github.ichir0roie.archieves.api.MeRead
import io.github.ichir0roie.archieves.api.MyOrganizationRead
import io.github.ichir0roie.archieves.api.ProfileWrite
import io.github.ichir0roie.archieves.api.UserCreate
import io.github.ichir0roie.archieves.api.VISIBILITIES
import io.github.ichir0roie.archieves.api.VISIBILITY_PRIVATE
import io.github.ichir0roie.archieves.api.Visibility
import io.github.ichir0roie.archieves.api.chooseMyOrganization
import io.github.ichir0roie.archieves.api.ensureMe
import io.github.ichir0roie.archieves.api.me
import io.github.ichir0roie.archieves.api.myOrganization
import io.github.ichir0roie.archieves.api.updateMe
import io.github.ichir0roie.archieves.state.Attempt
import io.github.ichir0roie.archieves.state.LoadFailure
import io.github.ichir0roie.archieves.state.Loadable
import io.github.ichir0roie.archieves.state.SessionState
import io.github.ichir0roie.archieves.ui.ConfirmDialog
import io.github.ichir0roie.archieves.ui.ErrorText
import io.github.ichir0roie.archieves.ui.Field
import io.github.ichir0roie.archieves.ui.LoadStatus
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.LocalNav
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.Route
import io.github.ichir0roie.archieves.ui.ScreenModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * プロフィールの設定の欄に入れたもの。
 *
 * @property organization 所属の名前。空なら所属なし
 */
data class ProfileInput(
    val name: String,
    val nickname: String = "",
    val organization: String = "",
    val profileVisibility: Visibility = VISIBILITY_PRIVATE,
    val rankingVisibility: Visibility = VISIBILITY_PRIVATE,
    val scoreVisibility: Visibility = VISIBILITY_PRIVATE,
    val diaryVisibility: Visibility = VISIBILITY_PRIVATE,
)

/** 所属の欄に出す名前。申請中ならその組織、無ければ今の所属 */
fun chosenOrganizationName(mine: MyOrganizationRead?): String = mine?.requestedOrganization?.name ?: mine?.organization?.name.orEmpty()

/**
 * @property initial 欄の初めの値。読めるまで null
 * @property registering API に本人の行がまだ無い(初めてログインした人)。保存のときに作る
 * @property mine 本人の所属と、承認を待っている組織
 * @property saved 保存が済んだ。画面を閉じる
 */
data class ProfileSettingsState(
    val initial: ProfileInput? = null,
    val loading: Boolean = true,
    val failure: LoadFailure? = null,
    val registering: Boolean = false,
    val mine: MyOrganizationRead? = null,
    val saving: Boolean = false,
    val saveFailure: LoadFailure? = null,
    val saved: Boolean = false,
)

class ProfileSettingsModel(
    app: AppContainer,
) : ScreenModel(app) {
    val state = MutableStateFlow(ProfileSettingsState())
    val organizations = OrganizationSearch(viewModelScope, app)

    init {
        load()
    }

    fun load() {
        state.update { it.copy(loading = true, failure = null) }
        viewModelScope.launch {
            when (val me = app.calls.attempt("本人の行を読めなかった") { app.api.me() }) {
                is Attempt.Done -> {
                    // 端末に覚えた名前・管理者かどうかも、ここで新しくする
                    app.session.setMe(me.value)
                    loadOrganization(me.value)
                }
                is Attempt.Failed ->
                    if (me.failure == LoadFailure.NOT_REGISTERED) {
                        state.update {
                            it.copy(
                                initial = ProfileInput(name = defaultName()),
                                loading = false,
                                registering = true,
                            )
                        }
                    } else {
                        state.update { it.copy(loading = false, failure = me.failure) }
                    }
            }
        }
    }

    private suspend fun loadOrganization(me: MeRead) {
        when (val mine = app.calls.attempt("所属を読めなかった") { app.api.myOrganization() }) {
            is Attempt.Done ->
                state.update {
                    it.copy(
                        initial =
                            ProfileInput(
                                name = me.name,
                                nickname = me.nickname.orEmpty(),
                                organization = chosenOrganizationName(mine.value),
                                profileVisibility = me.profileVisibility,
                                rankingVisibility = me.rankingVisibility,
                                scoreVisibility = me.scoreVisibility,
                                diaryVisibility = me.diaryVisibility,
                            ),
                        loading = false,
                        mine = mine.value,
                    )
                }
            is Attempt.Failed -> state.update { it.copy(loading = false, failure = mine.failure) }
        }
    }

    /** 登録のときの名前の初めの値。あとで変えられるので、仮にメールアドレスを入れる(Web と同じ) */
    private fun defaultName(): String {
        val account = (app.session.state.value as? SessionState.SignedIn)?.account ?: return ""
        return account.email.ifEmpty { account.userId }.take(MAX_PROFILE_NAME_LENGTH)
    }

    fun save(input: ProfileInput) {
        if (state.value.saving) return
        state.update { it.copy(saving = true, saveFailure = null) }
        viewModelScope.launch {
            when (val result = app.calls.attempt("プロフィールを保存できなかった") { write(input) }) {
                is Attempt.Done -> {
                    // 登録の前だった人は、ここでセッションが「登録済み」になる
                    app.session.setMe(result.value)
                    state.update { it.copy(saving = false, registering = false, saved = true) }
                }
                is Attempt.Failed -> state.update { it.copy(saving = false, saveFailure = result.failure) }
            }
        }
    }

    private suspend fun write(input: ProfileInput): MeRead {
        // 行が無ければ作る。途中で失敗して送り直しても、あればその行が返るだけ
        if (state.value.registering) app.api.ensureMe(UserCreate(name = input.name))
        // 所属は、変えたときだけ送る。変えていないのに送ると、出している申請を触ってしまう
        if (input.organization != chosenOrganizationName(state.value.mine)) {
            val mine = app.api.chooseMyOrganization(input.organization.ifEmpty { null })
            state.update { it.copy(mine = mine) }
        }
        return app.api.updateMe(
            ProfileWrite(
                name = input.name,
                nickname = input.nickname.ifEmpty { null },
                profileVisibility = input.profileVisibility,
                rankingVisibility = input.rankingVisibility,
                scoreVisibility = input.scoreVisibility,
                diaryVisibility = input.diaryVisibility,
            ),
        )
    }
}

/** プロフィールの設定。名前・ニックネーム・所属と、公開範囲を変える。保存したら前の画面へ戻る */
@Composable
fun ProfileSettingsScreen() {
    val nav = LocalNav.current
    ProfileSettingsPage(
        onBack = nav::back,
        onSaved = nav::back,
        onOpenOrganization = { nav.go(Route.Organization(it)) },
    )
}

/**
 * 初めてログインした人の登録。プロフィールの設定と同じ欄で、保存のときに API に本人の行を作る。
 * 済むとセッションが「登録済み」になるので、ここからはどこへも移らない(出す側が画面を替える)。
 * ログインしたあとの画面(下のバー・戻る)の外に出すので、戻るボタンの代わりにサインアウトを置く
 */
@Composable
fun ProfileRegistrationScreen() {
    val app = LocalApp.current
    ProfileSettingsPage(
        onBack = null,
        onSaved = {},
        onOpenOrganization = null,
        actions = {
            TextButton(onClick = app.session::signOut) { Text(stringResource(R.string.sign_out)) }
        },
    )
}

/**
 * @param onBack null なら戻るボタンを出さない
 * @param onOpenOrganization 組織の画面を開く。null なら、メンバーの管理への入口を出さない
 */
@Composable
private fun ProfileSettingsPage(
    onBack: (() -> Unit)?,
    onSaved: () -> Unit,
    onOpenOrganization: ((Int) -> Unit)?,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val app = LocalApp.current
    // 登録の画面は、ログインしたあとの画面の外に出る(画面ごとの状態が人をまたいで残る)ので、人で分ける
    val model = viewModel(key = "profile-settings-${app.userId}") { ProfileSettingsModel(app) }
    val state by model.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.saved) {
        if (state.saved) onSaved()
    }
    Page(
        title = stringResource(R.string.profile_settings_title),
        onBack = onBack,
        actions = actions,
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .imePadding()
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val initial = state.initial
            if (initial == null) {
                LoadStatus(
                    loadable = Loadable<Unit>(loading = state.loading, failure = state.failure),
                    onRetry = model::load,
                )
            } else {
                ProfileFields(
                    initial = initial,
                    state = state,
                    organizations = model.organizations,
                    onSave = model::save,
                    onOpenOrganization = onOpenOrganization,
                )
            }
        }
    }
}

@Composable
private fun ProfileFields(
    initial: ProfileInput,
    state: ProfileSettingsState,
    organizations: OrganizationSearch,
    onSave: (ProfileInput) -> Unit,
    onOpenOrganization: ((Int) -> Unit)?,
) {
    val name = rememberTextFieldState(initial.name)
    val nickname = rememberTextFieldState(initial.nickname)
    var organization by rememberSaveable { mutableStateOf(initial.organization) }
    var profileVisibility by rememberSaveable { mutableStateOf(initial.profileVisibility) }
    var rankingVisibility by rememberSaveable { mutableStateOf(initial.rankingVisibility) }
    var scoreVisibility by rememberSaveable { mutableStateOf(initial.scoreVisibility) }
    var diaryVisibility by rememberSaveable { mutableStateOf(initial.diaryVisibility) }
    var pickingOrganization by rememberSaveable { mutableStateOf(false) }
    var confirmingLeave by rememberSaveable { mutableStateOf(false) }
    val mine = state.mine
    val current = mine?.organization
    val requested = mine?.requestedOrganization

    fun save() =
        onSave(
            ProfileInput(
                name = name.text.toString().trim(),
                nickname = nickname.text.toString().trim(),
                organization = organization,
                profileVisibility = profileVisibility,
                rankingVisibility = rankingVisibility,
                scoreVisibility = scoreVisibility,
                diaryVisibility = diaryVisibility,
            ),
        )

    if (state.registering) {
        Text(stringResource(R.string.profile_register_intro))
    }
    Panel {
        OutlinedTextField(
            state = name,
            label = { Text(stringResource(R.string.profile_name)) },
            isError = name.text.isBlank(),
            lineLimits = TextFieldLineLimits.SingleLine,
            inputTransformation = InputTransformation.maxLengthTrim(MAX_PROFILE_NAME_LENGTH),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            state = nickname,
            label = { Text(stringResource(R.string.profile_nickname)) },
            lineLimits = TextFieldLineLimits.SingleLine,
            inputTransformation = InputTransformation.maxLengthTrim(MAX_NICKNAME_LENGTH),
            modifier = Modifier.fillMaxWidth(),
        )
    }
    Panel {
        Field(
            label = stringResource(R.string.profile_organization),
            hint = stringResource(R.string.profile_organization_hint),
        ) {
            OutlinedCard(
                onClick = { pickingOrganization = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = organization.ifEmpty { stringResource(R.string.profile_organization_none) },
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = stringResource(R.string.profile_organization_change),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
        if (requested != null) {
            Text(
                text =
                    if (current == null) {
                        stringResource(R.string.profile_organization_requested_none, requested.name)
                    } else {
                        stringResource(R.string.profile_organization_requested, requested.name, current.name)
                    },
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (mine != null && mine.isManager && current != null && onOpenOrganization != null) {
            TextButton(onClick = { onOpenOrganization(current.id) }) {
                Text(
                    if (mine.pendingRequests > 0) {
                        pluralStringResource(R.plurals.profile_manage_members_requests, mine.pendingRequests, mine.pendingRequests)
                    } else {
                        stringResource(R.string.profile_manage_members)
                    },
                )
            }
        }
    }
    Panel {
        val options =
            VISIBILITIES.map {
                it to
                    stringResource(
                        when (it) {
                            VISIBILITY_PRIVATE -> R.string.profile_visibility_private
                            "organization" -> R.string.profile_visibility_organization
                            else -> R.string.profile_visibility_public
                        },
                    )
            }
        Field(label = stringResource(R.string.profile_visibility_profile)) {
            Segments(options, profileVisibility, onSelect = { profileVisibility = it })
        }
        Field(label = stringResource(R.string.profile_visibility_ranking)) {
            Segments(options, rankingVisibility, onSelect = { rankingVisibility = it })
        }
        Field(label = stringResource(R.string.profile_visibility_score)) {
            Segments(options, scoreVisibility, onSelect = { scoreVisibility = it })
        }
        Field(label = stringResource(R.string.profile_visibility_diary)) {
            Segments(options, diaryVisibility, onSelect = { diaryVisibility = it })
        }
        Muted(stringResource(R.string.profile_visibility_hint))
    }
    state.saveFailure?.let { ErrorText(stringResource(it.saveMessage)) }
    Button(
        onClick = {
            // 所属を空にして保存すると、今の組織から抜ける。戻るには承認が要るので、確かめてから送る
            if (current != null && organization.isEmpty()) confirmingLeave = true else save()
        },
        enabled = !state.saving && name.text.isNotBlank(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            stringResource(
                when {
                    state.saving -> R.string.profile_saving
                    state.registering -> R.string.profile_register
                    else -> R.string.save
                },
            ),
        )
    }

    if (pickingOrganization) {
        OrganizationDialog(
            title = stringResource(R.string.profile_organization_change),
            hint = stringResource(R.string.profile_organization_dialog_hint),
            initial = organization,
            search = organizations,
            onDismiss = { pickingOrganization = false },
            onPick = {
                pickingOrganization = false
                organization = it.name
            },
            onText = {
                pickingOrganization = false
                organization = it
            },
            clearLabel = stringResource(R.string.profile_organization_clear).takeIf { organization.isNotEmpty() },
            onClear = {
                pickingOrganization = false
                organization = ""
            },
        )
    }
    if (confirmingLeave && current != null) {
        ConfirmDialog(
            message = stringResource(R.string.profile_leave_confirm, current.name),
            confirmLabel = stringResource(R.string.profile_leave),
            onConfirm = {
                confirmingLeave = false
                save()
            },
            onDismiss = { confirmingLeave = false },
        )
    }
}
