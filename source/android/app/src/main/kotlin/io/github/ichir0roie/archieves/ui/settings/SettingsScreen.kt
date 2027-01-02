package io.github.ichir0roie.archieves.ui.settings

import android.app.LocaleManager
import android.os.Build
import android.os.LocaleList
import androidx.activity.compose.BackHandler
import androidx.annotation.RequiresApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.deleteMe
import io.github.ichir0roie.archieves.state.Attempt
import io.github.ichir0roie.archieves.state.LoadFailure
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.LocalNav
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.Route
import io.github.ichir0roie.archieves.ui.ScreenModel
import io.github.ichir0roie.archieves.ui.entry.InputSettingsFields
import io.github.ichir0roie.archieves.ui.entry.rememberFullSheetState
import io.github.ichir0roie.archieves.ui.legalLinks
import io.github.ichir0roie.archieves.ui.openExternal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 設定の一覧から、行き先(Route)を足さずにこの画面の中で開く画面 */
private enum class SettingsPane {
    AI,
    TOKENS,
    TWO_FACTOR,
    IMPORT,
}

/**
 * @property confirming 消してよいかを確かめている
 * @property message 下に短く出す、失敗の知らせの文
 */
data class AccountState(
    val confirming: Boolean = false,
    val deleting: Boolean = false,
    val message: Int? = null,
)

/** アカウントの削除 */
class AccountModel(
    app: AppContainer,
) : ScreenModel(app) {
    val state = MutableStateFlow(AccountState())

    fun confirm() = state.update { it.copy(confirming = true, message = null) }

    fun close() = state.update { if (it.deleting) it else it.copy(confirming = false) }

    fun messageShown() = state.update { it.copy(message = null) }

    fun delete() {
        if (state.value.deleting) return
        state.update { it.copy(deleting = true, message = null) }
        // 画面が先に消えても、API の行だけ消えてログインの利用者が残ることが無いよう、最後まで進める
        app.scope.launch {
            val failure = remove()
            state.value = AccountState(message = failure)
        }
    }

    /**
     * Web と同じ順に消す。API の本人の行と記録、ログインの利用者、端末に置いたもの。
     *
     * @return 消せなかったときの知らせの文
     */
    private suspend fun remove(): Int? {
        val userId = app.userId
        val removed = app.calls.attempt("アカウントを消せなかった") { app.api.deleteMe() }
        // API の行だけ消えて止まった(ログインの利用者を消せなかった)あとのやり直しでは、行がもう無い。続きから消す
        if (removed is Attempt.Failed && removed.failure != LoadFailure.NOT_REGISTERED) return removed.failure.writeMessage
        if (!app.auth.deleteUser()) return R.string.settings_failed
        userId?.let { app.store.clear(it) }
        app.session.signOut()
        return null
    }
}

/** 設定。入力の好み・言語・二段階認証・AI の利用・記録の出し入れ・アカウント */
@Composable
fun SettingsScreen() {
    val app = LocalApp.current
    val ai = viewModel(key = "settings-ai") { AiSettingsModel(app) }
    val records = viewModel(key = "settings-records") { RecordsModel(app) }
    val account = viewModel(key = "settings-account") { AccountModel(app) }
    // 二段階認証は Cognito が持つので、モックのログインには無い
    val twoFactor = app.auth.twoFactor?.let { auth -> viewModel(key = "settings-two-factor") { TwoFactorModel(app, auth) } }
    val documents = rememberDocuments()
    val snackbar = remember { SnackbarHostState() }
    // 中の画面から戻ったときに、一覧の同じ所へ戻す
    val scroll = rememberScrollState()
    var pane by rememberSaveable { mutableStateOf<SettingsPane?>(null) }
    val close = { pane = null }
    BackHandler(
        enabled = pane != null,
        onBack = close,
    )
    Notices(
        records = records,
        account = account,
        snackbar = snackbar,
    )
    when (pane) {
        null ->
            SettingsList(
                ai = ai,
                twoFactor = twoFactor,
                records = records,
                account = account,
                documents = documents,
                snackbar = snackbar,
                scroll = scroll,
                onOpen = { pane = it },
            )
        SettingsPane.AI ->
            AiSettingsPane(
                model = ai,
                snackbar = snackbar,
                onBack = close,
            )
        SettingsPane.TOKENS ->
            AccessTokensPane(
                model = viewModel(key = "settings-tokens") { AccessTokensModel(app) },
                snackbar = snackbar,
                onBack = close,
            )
        SettingsPane.TWO_FACTOR ->
            if (twoFactor != null) {
                TwoFactorPane(
                    model = twoFactor,
                    snackbar = snackbar,
                    onBack = close,
                )
            }
        SettingsPane.IMPORT ->
            ImportPane(
                model = records,
                documents = documents,
                snackbar = snackbar,
                onBack = close,
            )
    }
}

/** 一覧から始めた操作(エクスポート・アカウントの削除)の結果を、下に短く出す */
@Composable
private fun Notices(
    records: RecordsModel,
    account: AccountModel,
    snackbar: SnackbarHostState,
) {
    val exporting by records.exporting.collectAsStateWithLifecycle()
    val accountState by account.state.collectAsStateWithLifecycle()
    Notice(
        message = exporting.message,
        snackbar = snackbar,
        onShown = records::exportMessageShown,
    )
    Notice(
        message = accountState.message,
        snackbar = snackbar,
        onShown = account::messageShown,
    )
}

@Composable
private fun Notice(
    message: Int?,
    snackbar: SnackbarHostState,
    onShown: () -> Unit,
) {
    message ?: return
    val text = stringResource(message)
    LaunchedEffect(message) {
        snackbar.showSnackbar(text)
        onShown()
    }
}

@Composable
private fun SettingsList(
    ai: AiSettingsModel,
    twoFactor: TwoFactorModel?,
    records: RecordsModel,
    account: AccountModel,
    documents: Documents,
    snackbar: SnackbarHostState,
    scroll: ScrollState,
    onOpen: (SettingsPane) -> Unit,
) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val links = legalLinks()
    val directory = transferDirectory()
    val openFailed = stringResource(R.string.settings_open_failed)
    val aiSetting by ai.setting.collectAsStateWithLifecycle()
    val exporting by records.exporting.collectAsStateWithLifecycle()
    val accountState by account.state.collectAsStateWithLifecycle()
    var inputOpen by rememberSaveable { mutableStateOf(false) }
    var confirmingExport by rememberSaveable { mutableStateOf(false) }

    fun openExternal(url: String) {
        if (!uriHandler.openExternal(url)) scope.launch { snackbar.showSnackbar(openFailed) }
    }
    Page(
        title = stringResource(R.string.nav_settings),
        snackbar = snackbar,
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .padding(bottom = 16.dp),
        ) {
            SettingsSection(stringResource(R.string.settings_section_app))
            SettingsRow(
                title = stringResource(R.string.entry_aim_settings),
                onClick = { inputOpen = true },
                supporting = stringResource(R.string.settings_input_hint),
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) LanguageRow()

            SettingsSection(stringResource(R.string.settings_section_tools))
            SettingsRow(
                title = stringResource(R.string.nav_sight_marks),
                onClick = { nav.go(Route.SightMarks) },
            )

            SettingsSection(stringResource(R.string.settings_section_account))
            SettingsRow(
                title = stringResource(R.string.profile_settings_title),
                onClick = { nav.go(Route.ProfileSettings) },
            )
            if (twoFactor != null) {
                val state by twoFactor.state.collectAsStateWithLifecycle()
                SettingsRow(
                    title = stringResource(R.string.settings_two_factor_title),
                    onClick = { onOpen(SettingsPane.TWO_FACTOR) },
                    supporting =
                        state.enabled?.let {
                            stringResource(if (it) R.string.settings_two_factor_state_on else R.string.settings_two_factor_state_off)
                        },
                )
            }

            SettingsSection(stringResource(R.string.settings_section_ai))
            SettingsRow(
                title = stringResource(R.string.settings_ai_title),
                onClick = { onOpen(SettingsPane.AI) },
                supporting =
                    aiSetting.value?.let {
                        stringResource(if (it.consented) R.string.settings_ai_state_consented else R.string.settings_ai_state_not_consented)
                    },
            )
            SettingsRow(
                title = stringResource(R.string.settings_tokens_title),
                onClick = { onOpen(SettingsPane.TOKENS) },
            )

            SettingsSection(stringResource(R.string.settings_section_data))
            SettingsRow(
                title = stringResource(R.string.settings_import_title),
                onClick = { onOpen(SettingsPane.IMPORT) },
            )
            SettingsRow(
                title = stringResource(R.string.settings_export_title),
                onClick = { confirmingExport = true },
                supporting = if (exporting.exporting) stringResource(R.string.settings_export_exporting) else null,
                enabled = !exporting.exporting,
            )

            SettingsSection(stringResource(R.string.settings_section_about))
            SettingsRow(
                title = stringResource(R.string.legal_terms),
                onClick = { openExternal(links.termsOfService) },
                external = true,
            )
            SettingsRow(
                title = stringResource(R.string.legal_privacy),
                onClick = { openExternal(links.privacyPolicy) },
                external = true,
            )
            SettingsRow(
                title = stringResource(R.string.legal_license),
                onClick = { openExternal(links.license) },
                external = true,
            )
            SettingsRow(
                title = stringResource(R.string.finances_title),
                onClick = { nav.go(Route.Finances) },
            )

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SettingsRow(
                title = stringResource(R.string.sign_out),
                onClick = app.session::signOut,
            )
            SettingsRow(
                title = stringResource(R.string.settings_delete_account_submit),
                onClick = account::confirm,
                destructive = true,
            )
        }
    }
    if (inputOpen) InputSheet(onClose = { inputOpen = false })
    if (confirmingExport) {
        ActionDialog(
            title = stringResource(R.string.settings_export_title),
            message = stringResource(R.string.settings_export_description),
            confirmLabel = stringResource(R.string.settings_export_submit),
            onConfirm = {
                confirmingExport = false
                records.export(documents, directory)
            },
            onDismiss = { confirmingExport = false },
        )
    }
    if (accountState.confirming) {
        ActionDialog(
            title = stringResource(R.string.settings_delete_account_title),
            message =
                stringResource(R.string.settings_delete_account_description) + "\n\n" +
                    stringResource(R.string.settings_delete_account_confirm),
            confirmLabel =
                stringResource(if (accountState.deleting) R.string.settings_delete_account_deleting else R.string.delete),
            onConfirm = account::delete,
            onDismiss = account::close,
            busy = accountState.deleting,
            destructive = true,
        )
    }
}

/** 入力の好み。記入画面の設定と同じ欄で、変えたらすぐ当てる */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InputSheet(onClose: () -> Unit) {
    val app = LocalApp.current
    val settings by app.inputSettings.value.collectAsStateWithLifecycle()
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberFullSheetState(),
    ) {
        Column(
            modifier =
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(R.string.entry_aim_settings),
                style = MaterialTheme.typography.titleLarge,
            )
            InputSettingsFields(
                settings = settings,
                onChange = app.inputSettings::set,
            )
            Button(
                onClick = onClose,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.close)) }
        }
    }
}

// 選べる言語。Web(lib/text の LOCALES)と同じ。空は、端末の設定に合わせる
private val LANGUAGES =
    listOf(
        "" to R.string.settings_language_system,
        "ja" to R.string.settings_language_ja,
        "en" to R.string.settings_language_en,
    )

/** アプリの言語。OS がアプリごとに覚える(Android 13 から)。変えると、OS が画面を作り直す */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun LanguageRow() {
    val manager = LocalContext.current.getSystemService(LocaleManager::class.java) ?: return
    var choosing by rememberSaveable { mutableStateOf(false) }
    val current =
        manager.applicationLocales
            .toLanguageTags()
            .substringBefore(',')
            .substringBefore('-')
    SettingsRow(
        title = stringResource(R.string.settings_language),
        onClick = { choosing = true },
        supporting = LANGUAGES.firstOrNull { it.first == current }?.let { stringResource(it.second) } ?: current,
    )
    if (!choosing) return
    AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text(stringResource(R.string.settings_language)) },
        text = {
            Column(Modifier.selectableGroup()) {
                Muted(stringResource(R.string.settings_language_description))
                for ((tag, label) in LANGUAGES) {
                    ChoiceRow(
                        label = stringResource(label),
                        selected = tag == current,
                        onClick = {
                            // 作り直された画面が、この窓をもう一度出さないよう、先に閉じる
                            choosing = false
                            manager.applicationLocales =
                                if (tag.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
                        },
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.cancel)) }
        },
    )
}
