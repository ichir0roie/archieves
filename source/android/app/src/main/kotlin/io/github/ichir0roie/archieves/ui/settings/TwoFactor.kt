package io.github.ichir0roie.archieves.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLengthReject
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.then
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.auth.TwoFactor
import io.github.ichir0roie.archieves.auth.TwoFactorResult
import io.github.ichir0roie.archieves.auth.TwoFactorSetup
import io.github.ichir0roie.archieves.state.LoadFailure
import io.github.ichir0roie.archieves.state.Loadable
import io.github.ichir0roie.archieves.ui.DigitsOnly
import io.github.ichir0roie.archieves.ui.ErrorText
import io.github.ichir0roie.archieves.ui.LoadStatus
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.QrCode
import io.github.ichir0roie.archieves.ui.ScreenModel
import io.github.ichir0roie.archieves.ui.openExternal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val CODE_LENGTH = 6

/**
 * @property enabled 二段階認証が有効か。読めるまで null
 * @property loadFailed 有効かどうかを読めなかった
 * @property setup 設定の途中。認証アプリに入れるキー
 * @property failed 設定を変えられなかった
 */
data class TwoFactorState(
    val enabled: Boolean? = null,
    val loading: Boolean = true,
    val loadFailed: Boolean = false,
    val setup: TwoFactorSetup? = null,
    val busy: Boolean = false,
    val wrongCode: Boolean = false,
    val failed: Boolean = false,
)

/** 認証アプリの二段階認証を設定する・無効にする。サインインでコードを求めるのは、サインインの画面がする */
class TwoFactorModel(
    app: AppContainer,
    private val twoFactor: TwoFactor,
) : ScreenModel(app) {
    val state = MutableStateFlow(TwoFactorState())

    init {
        load()
    }

    fun load() {
        state.update { it.copy(loading = true, loadFailed = false) }
        viewModelScope.launch {
            val enabled = twoFactor.isEnabled()
            state.update { it.copy(enabled = enabled ?: it.enabled, loading = false, loadFailed = enabled == null) }
        }
    }

    fun startSetup() =
        change {
            val setup = twoFactor.startSetup()
            state.update { it.copy(busy = false, setup = setup, failed = setup == null) }
        }

    fun enable(code: String) =
        change {
            val result = twoFactor.enable(code)
            state.update {
                when (result) {
                    TwoFactorResult.DONE -> it.copy(busy = false, enabled = true, setup = null)
                    TwoFactorResult.WRONG_CODE -> it.copy(busy = false, wrongCode = true)
                    TwoFactorResult.FAILED -> it.copy(busy = false, failed = true)
                }
            }
        }

    fun disable() =
        change {
            val disabled = twoFactor.disable()
            state.update { it.copy(busy = false, enabled = !disabled, failed = !disabled) }
        }

    private fun change(action: suspend () -> Unit) {
        if (state.value.busy) return
        state.update { it.copy(busy = true, wrongCode = false, failed = false) }
        viewModelScope.launch { action() }
    }
}

/** 二段階認証の設定 */
@Composable
fun TwoFactorPane(
    model: TwoFactorModel,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    var disabling by rememberSaveable { mutableStateOf(false) }
    val enabled = state.enabled
    Page(
        title = stringResource(R.string.settings_two_factor_title),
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
            Muted(stringResource(R.string.settings_two_factor_description))
            if (enabled == null) {
                LoadStatus(
                    loadable = Loadable<Unit>(loading = state.loading, failure = LoadFailure.OFFLINE.takeIf { state.loadFailed }),
                    onRetry = model::load,
                )
            }
            if (state.failed) ErrorText(stringResource(R.string.settings_failed))
            val setup = state.setup
            when {
                enabled == true -> {
                    Text(stringResource(R.string.settings_two_factor_enabled))
                    Muted(stringResource(R.string.settings_two_factor_lost_note))
                    OutlinedButton(
                        onClick = { disabling = true },
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.settings_two_factor_disable)) }
                }
                enabled == false && setup == null ->
                    Button(
                        onClick = model::startSetup,
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.settings_two_factor_set_up)) }
                enabled == false && setup != null ->
                    SetupFields(
                        setup = setup,
                        state = state,
                        snackbar = snackbar,
                        onVerify = model::enable,
                    )
            }
        }
    }
    if (disabling) {
        ActionDialog(
            title = stringResource(R.string.settings_two_factor_disable_title),
            message = stringResource(R.string.settings_two_factor_disable_confirm),
            confirmLabel = stringResource(R.string.settings_two_factor_disable),
            onConfirm = {
                disabling = false
                model.disable()
            },
            onDismiss = { disabling = false },
            destructive = true,
        )
    }
}

@Composable
private fun SetupFields(
    setup: TwoFactorSetup,
    state: TwoFactorState,
    snackbar: SnackbarHostState,
    onVerify: (String) -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val code = rememberTextFieldState()
    val noApp = stringResource(R.string.settings_two_factor_no_app)
    Text(stringResource(R.string.settings_two_factor_add))
    OutlinedButton(
        onClick = {
            if (!uriHandler.openExternal(setup.uri)) scope.launch { snackbar.showSnackbar(noApp) }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.settings_two_factor_open_app)) }
    Panel {
        // 認証アプリがほかの端末にあるときは、QR で渡す
        Muted(stringResource(R.string.settings_two_factor_qr_hint))
        QrCode(
            text = setup.uri,
            description = stringResource(R.string.settings_two_factor_qr),
            modifier = Modifier.widthIn(max = 220.dp).align(Alignment.CenterHorizontally),
        )
        CopyableValue(
            label = stringResource(R.string.settings_two_factor_secret),
            value = setup.secret,
            snackbar = snackbar,
            shareable = false,
        )
    }
    OutlinedTextField(
        state = code,
        label = { Text(stringResource(R.string.settings_two_factor_code)) },
        isError = state.wrongCode,
        supportingText =
            if (state.wrongCode) {
                { Text(stringResource(R.string.settings_two_factor_wrong_code)) }
            } else {
                null
            },
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        inputTransformation = InputTransformation.maxLengthReject(CODE_LENGTH).then(DigitsOnly),
        modifier = Modifier.fillMaxWidth(),
    )
    Muted(stringResource(R.string.settings_two_factor_lost_note))
    Button(
        onClick = { onVerify(code.text.toString()) },
        enabled = !state.busy && code.text.length == CODE_LENGTH,
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.settings_two_factor_verify)) }
}
