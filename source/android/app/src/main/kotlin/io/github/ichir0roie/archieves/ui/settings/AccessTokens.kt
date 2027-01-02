package io.github.ichir0roie.archieves.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.AccessTokenCreated
import io.github.ichir0roie.archieves.api.AccessTokenRead
import io.github.ichir0roie.archieves.api.MAX_ACCESS_TOKEN_NAME_LENGTH
import io.github.ichir0roie.archieves.api.accessTokens
import io.github.ichir0roie.archieves.api.createAccessToken
import io.github.ichir0roie.archieves.api.deleteAccessToken
import io.github.ichir0roie.archieves.state.Attempt
import io.github.ichir0roie.archieves.state.Loadable
import io.github.ichir0roie.archieves.ui.Choices
import io.github.ichir0roie.archieves.ui.ErrorText
import io.github.ichir0roie.archieves.ui.Field
import io.github.ichir0roie.archieves.ui.LoadStatus
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.ScreenModel
import io.github.ichir0roie.archieves.ui.SectionTitle
import io.github.ichir0roie.archieves.ui.formatDateTime
import io.github.ichir0roie.archieves.ui.parseInstant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant

// 有効期限の選択肢(日)。API は 1〜365 日を受ける
private val TERMS = listOf(30, 90, 365)
private const val DEFAULT_TERM = 90

/**
 * @property issued 発行したばかりのトークン。平文は、閉じるまでの間しか出せない
 * @property revoking 失効させてよいかを確かめているトークン
 * @property failure 失敗の知らせの文
 */
data class AccessTokensState(
    val issuing: Boolean = false,
    val issued: AccessTokenCreated? = null,
    val revoking: AccessTokenRead? = null,
    val deleting: Boolean = false,
    val failure: Int? = null,
)

/** Claude などの AI に渡す、本人の記録を読むためのトークンを発行する・失効させる */
class AccessTokensModel(
    app: AppContainer,
) : ScreenModel(app) {
    val tokens = MutableStateFlow(Loadable<List<AccessTokenRead>>())
    val state = MutableStateFlow(AccessTokensState())

    init {
        load()
    }

    fun load() {
        tokens.load("トークンを読めなかった") { app.api.accessTokens() }
    }

    fun issue(
        name: String,
        expiresInDays: Int,
    ) {
        if (state.value.issuing) return
        state.update { it.copy(issuing = true, failure = null) }
        viewModelScope.launch {
            when (val result = app.calls.attempt("トークンを発行できなかった") { app.api.createAccessToken(name, expiresInDays) }) {
                is Attempt.Done -> {
                    state.update { it.copy(issuing = false, issued = result.value) }
                    load()
                }
                is Attempt.Failed ->
                    state.update {
                        it.copy(
                            issuing = false,
                            // 発行できる数を越えたら 409。古いものを失効させてもらう
                            failure = if (result.status == 409) R.string.settings_tokens_too_many else result.failure.writeMessage,
                        )
                    }
            }
        }
    }

    fun closeIssued() = state.update { it.copy(issued = null) }

    fun askRevoke(token: AccessTokenRead) = state.update { it.copy(revoking = token, failure = null) }

    fun closeRevoke() = state.update { if (it.deleting) it else it.copy(revoking = null) }

    fun revoke() {
        val token = state.value.revoking ?: return
        if (state.value.deleting) return
        state.update { it.copy(deleting = true, failure = null) }
        viewModelScope.launch {
            when (val result = app.calls.attempt("トークンを失効させられなかった") { app.api.deleteAccessToken(token.id) }) {
                is Attempt.Done -> {
                    state.update {
                        it.copy(
                            deleting = false,
                            revoking = null,
                            issued = it.issued?.takeIf { issued -> issued.id != token.id },
                        )
                    }
                    load()
                }
                is Attempt.Failed ->
                    state.update { it.copy(deleting = false, revoking = null, failure = result.failure.writeMessage) }
            }
        }
    }
}

/** AI のトークン。発行して、出てきた値を AI の設定に写す */
@Composable
fun AccessTokensPane(
    model: AccessTokensModel,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
) {
    val tokens by model.tokens.collectAsStateWithLifecycle()
    val state by model.state.collectAsStateWithLifecycle()
    val list = tokens.value
    Page(
        title = stringResource(R.string.settings_tokens_title),
        onBack = onBack,
        snackbar = snackbar,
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
            Muted(stringResource(R.string.settings_tokens_description))
            state.failure?.let { ErrorText(stringResource(it)) }
            IssueForm(
                issuing = state.issuing,
                onIssue = model::issue,
            )
            state.issued?.let { issued ->
                IssuedToken(
                    issued = issued,
                    snackbar = snackbar,
                    onClose = model::closeIssued,
                )
            }
            SectionTitle(
                text = stringResource(R.string.settings_tokens_list_title),
                modifier = Modifier.padding(top = 8.dp),
            )
            if (list == null || tokens.failure != null) {
                LoadStatus(
                    loadable = tokens,
                    onRetry = model::load,
                )
            }
            if (list != null && list.isEmpty()) Muted(stringResource(R.string.settings_tokens_empty))
            if (!list.isNullOrEmpty()) {
                Panel {
                    list.forEachIndexed { index, token ->
                        if (index > 0) HorizontalDivider()
                        TokenRow(
                            token = token,
                            onRevoke = { model.askRevoke(token) },
                        )
                    }
                }
            }
        }
    }
    state.revoking?.let { token ->
        ActionDialog(
            title = stringResource(R.string.settings_tokens_revoke_title),
            message = stringResource(R.string.settings_tokens_revoke_confirm, token.name),
            confirmLabel = stringResource(R.string.settings_tokens_revoke),
            onConfirm = model::revoke,
            onDismiss = model::closeRevoke,
            busy = state.deleting,
            destructive = true,
        )
    }
}

@Composable
private fun IssueForm(
    issuing: Boolean,
    onIssue: (String, Int) -> Unit,
) {
    val name = rememberTextFieldState(stringResource(R.string.settings_tokens_default_name))
    var term by rememberSaveable { mutableIntStateOf(DEFAULT_TERM) }
    Panel {
        OutlinedTextField(
            state = name,
            label = { Text(stringResource(R.string.settings_tokens_name)) },
            supportingText = { Text(stringResource(R.string.settings_tokens_name_hint)) },
            lineLimits = TextFieldLineLimits.SingleLine,
            inputTransformation = InputTransformation.maxLengthTrim(MAX_ACCESS_TOKEN_NAME_LENGTH),
            modifier = Modifier.fillMaxWidth(),
        )
        Field(label = stringResource(R.string.settings_tokens_term)) {
            Choices(
                options = TERMS.map { it to pluralStringResource(R.plurals.settings_tokens_days, it, it) },
                selected = term,
                onSelect = { term = it },
            )
        }
        Button(
            onClick = { onIssue(name.text.toString().trim(), term) },
            enabled = !issuing && name.text.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(if (issuing) R.string.settings_tokens_submitting else R.string.settings_tokens_submit))
        }
    }
}

/** 発行したばかりのトークンと、AI ごとの設定に写す値 */
@Composable
private fun IssuedToken(
    issued: AccessTokenCreated,
    snackbar: SnackbarHostState,
    onClose: () -> Unit,
) {
    val siteUrl =
        LocalApp.current.api.siteUrl
            .trimEnd('/')
    // この API の在りか(サイトの /api/v1)。REST の案内は apiUrl/guide、MCP は apiUrl/mcp
    val apiUrl = "$siteUrl/api/v1"
    val token = issued.token

    @Composable
    fun Value(
        label: Int,
        value: String,
    ) = CopyableValue(
        label = stringResource(label),
        value = value,
        snackbar = snackbar,
    )

    @Composable
    fun Group(
        title: Int,
        note: Int,
    ) {
        Text(
            text = stringResource(title),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            text = stringResource(note),
            style = MaterialTheme.typography.bodySmall,
        )
    }
    Panel {
        Text(
            text = stringResource(R.string.settings_tokens_issued_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = stringResource(R.string.settings_tokens_issued_note),
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            text = stringResource(R.string.settings_tokens_setup_note),
            style = MaterialTheme.typography.bodySmall,
        )
        Value(R.string.settings_tokens_token, token)

        Group(R.string.settings_tokens_mcp_title, R.string.settings_tokens_mcp_note)
        Value(R.string.settings_tokens_mcp_url, "$apiUrl/mcp")
        Value(R.string.settings_tokens_mcp_header, "Authorization: Bearer $token")
        Value(
            R.string.settings_tokens_claude_code_command,
            "claude mcp add --transport http archieves $apiUrl/mcp --header \"Authorization: Bearer $token\"",
        )

        Group(R.string.settings_tokens_connector_title, R.string.settings_tokens_connector_note)
        Value(R.string.settings_tokens_connector_url, "$apiUrl/mcp/$token")

        Group(R.string.settings_tokens_rest_title, R.string.settings_tokens_rest_note)
        Value(R.string.settings_tokens_secret_host, siteUrl.substringAfter("://").substringBefore("/"))
        Value(R.string.settings_tokens_env_var, "ARCHIEVES_API_URL=$apiUrl")
        TextButton(
            onClick = onClose,
            modifier = Modifier.align(Alignment.End),
        ) { Text(stringResource(R.string.close)) }
    }
}

@Composable
private fun TokenRow(
    token: AccessTokenRead,
    onRevoke: () -> Unit,
) {
    val expired = parseInstant(token.expiresAt)?.let { it <= Instant.now() } == true
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(token.name)
            Muted(
                listOf(
                    "${token.tokenPrefix}…",
                    stringResource(R.string.settings_tokens_created, formatDateTime(token.createdAt)),
                    if (expired) {
                        stringResource(R.string.settings_tokens_expired)
                    } else {
                        stringResource(R.string.settings_tokens_expires, formatDateTime(token.expiresAt))
                    },
                ).joinToString(" · "),
            )
        }
        TextButton(
            onClick = onRevoke,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
        ) { Text(stringResource(R.string.settings_tokens_revoke)) }
    }
}
