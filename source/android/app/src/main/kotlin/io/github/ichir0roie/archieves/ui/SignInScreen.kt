package io.github.ichir0roie.archieves.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.auth.AccountResult
import io.github.ichir0roie.archieves.auth.MIN_PASSWORD_LENGTH
import io.github.ichir0roie.archieves.auth.SignInFailure
import io.github.ichir0roie.archieves.state.Session
import io.github.ichir0roie.archieves.state.SignInState
import io.github.ichir0roie.archieves.state.SignInStep

/** サインイン・アカウントの作成・パスワードの作り直し。どの段を出すかは Session が決める */
@Composable
fun SignInScreen(
    state: SignInState,
    session: Session,
) {
    // メールアドレスは、サインイン・作成・作り直しの入口で使い回す
    val email = rememberTextFieldState()
    // パスワードとコードは、プロセスが落ちたときに OS へ預けない。段が替わったら空にする
    val password = remember(state.step) { TextFieldState() }
    val code = remember(state.step) { TextFieldState() }
    val step = state.step
    val longEnough = password.text.length >= MIN_PASSWORD_LENGTH
    val filled =
        when (step) {
            SignInStep.SIGN_IN -> email.text.isNotBlank() && password.text.isNotEmpty()
            SignInStep.CODE, SignInStep.CONFIRM -> code.text.isNotBlank()
            SignInStep.CREATE -> email.text.isNotBlank() && longEnough
            SignInStep.RESET_REQUEST -> email.text.isNotBlank()
            SignInStep.RESET -> code.text.isNotBlank() && longEnough
        }
    val ready = filled && !state.busy
    val submit = {
        if (ready) {
            when (step) {
                SignInStep.SIGN_IN -> session.signIn(email.text.toString(), password.text.toString())
                SignInStep.CODE -> session.confirmCode(code.text.toString())
                SignInStep.CREATE -> session.createAccount(email.text.toString(), password.text.toString())
                SignInStep.CONFIRM -> session.confirmAccount(code.text.toString())
                SignInStep.RESET_REQUEST -> session.requestReset(email.text.toString())
                SignInStep.RESET -> session.resetPassword(code.text.toString(), password.text.toString())
            }
        }
    }

    Column(
        modifier =
            Modifier
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineMedium,
        )
        step.title?.let {
            Text(
                text = stringResource(it),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        if (state.expired) Text(stringResource(R.string.sign_in_expired))
        when (step) {
            SignInStep.CODE -> Text(stringResource(R.string.sign_in_code_hint))
            SignInStep.CONFIRM -> Text(stringResource(R.string.sign_in_confirm_hint, state.email))
            SignInStep.RESET_REQUEST -> Text(stringResource(R.string.sign_in_reset_request_hint))
            SignInStep.RESET -> Text(stringResource(R.string.sign_in_reset_hint, state.email))
            SignInStep.SIGN_IN, SignInStep.CREATE -> Unit
        }
        if (step == SignInStep.SIGN_IN || step == SignInStep.CREATE || step == SignInStep.RESET_REQUEST) {
            val last = step == SignInStep.RESET_REQUEST
            OutlinedTextField(
                state = email,
                label = { Text(stringResource(R.string.sign_in_email)) },
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions =
                    KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = if (last) ImeAction.Done else ImeAction.Next,
                    ),
                onKeyboardAction = if (last) ({ submit() }) else null,
                modifier = Modifier.signInField(ContentType.Username + ContentType.EmailAddress),
            )
        }
        if (step == SignInStep.CODE || step == SignInStep.CONFIRM || step == SignInStep.RESET) {
            val last = step != SignInStep.RESET
            OutlinedTextField(
                state = code,
                label = { Text(stringResource(if (step == SignInStep.CODE) R.string.sign_in_code else R.string.sign_in_email_code)) },
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions =
                    KeyboardOptions(
                        keyboardType = KeyboardType.NumberPassword,
                        imeAction = if (last) ImeAction.Done else ImeAction.Next,
                    ),
                onKeyboardAction = if (last) ({ submit() }) else null,
                modifier = Modifier.signInField(ContentType.SmsOtpCode),
            )
        }
        when (step) {
            SignInStep.SIGN_IN ->
                OutlinedSecureTextField(
                    state = password,
                    label = { Text(stringResource(R.string.sign_in_password)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    onKeyboardAction = { submit() },
                    modifier = Modifier.signInField(ContentType.Password),
                )
            SignInStep.CREATE, SignInStep.RESET ->
                NewPasswordField(
                    state = password,
                    label = if (step == SignInStep.RESET) R.string.sign_in_new_password else R.string.sign_in_password,
                    onDone = submit,
                )
            SignInStep.CODE, SignInStep.CONFIRM, SignInStep.RESET_REQUEST -> Unit
        }
        if (state.codeResent) Text(stringResource(R.string.sign_in_code_resent))
        (state.failure?.message ?: state.accountFailure?.message)?.let {
            Text(
                text = stringResource(it),
                color = MaterialTheme.colorScheme.error,
            )
        }
        Button(
            onClick = submit,
            enabled = ready,
            modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
        ) {
            Text(stringResource(if (state.busy) step.busyLabel else step.submitLabel))
        }
        if (step == SignInStep.CONFIRM || step == SignInStep.RESET) {
            TextButton(
                onClick = session::resendCode,
                enabled = !state.busy,
            ) {
                Text(stringResource(R.string.sign_in_resend_code))
            }
        }
        if (step == SignInStep.SIGN_IN) {
            if (session.canManageAccounts) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                    TextButton(
                        onClick = { session.goTo(SignInStep.CREATE) },
                        enabled = !state.busy,
                    ) {
                        Text(stringResource(R.string.sign_in_create_account))
                    }
                    TextButton(
                        onClick = { session.goTo(SignInStep.RESET_REQUEST) },
                        enabled = !state.busy,
                    ) {
                        Text(stringResource(R.string.sign_in_forgot_password))
                    }
                }
            }
        } else {
            TextButton(
                onClick = { session.goTo(SignInStep.SIGN_IN) },
                enabled = !state.busy,
            ) {
                Text(stringResource(R.string.sign_in_back))
            }
        }
        if (step == SignInStep.SIGN_IN || step == SignInStep.CREATE) Agreement()
    }
}

/** 新しく決めるパスワード。見ながら打てるようにし、確認のための二つ目の欄は置かない */
@Composable
private fun NewPasswordField(
    state: TextFieldState,
    label: Int,
    onDone: () -> Unit,
) {
    var shown by remember { mutableStateOf(false) }
    OutlinedSecureTextField(
        state = state,
        label = { Text(stringResource(label)) },
        supportingText = { Text(pluralStringResource(R.plurals.sign_in_password_hint, MIN_PASSWORD_LENGTH, MIN_PASSWORD_LENGTH)) },
        trailingIcon = {
            TextButton(onClick = { shown = !shown }) {
                Text(stringResource(if (shown) R.string.sign_in_hide_password else R.string.sign_in_show_password))
            }
        },
        textObfuscationMode = if (shown) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        onKeyboardAction = { onDone() },
        modifier = Modifier.signInField(ContentType.NewPassword),
    )
}

/** 規約への同意の文と、規約・ポリシーへのリンク(Web のサインインの画面の下と同じ) */
@Composable
private fun Agreement() {
    val links = legalLinks()
    val uriHandler = LocalUriHandler.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = stringResource(R.string.sign_in_agreement),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            TextButton(onClick = { uriHandler.openExternal(links.termsOfService) }) {
                Text(stringResource(R.string.legal_terms))
            }
            TextButton(onClick = { uriHandler.openExternal(links.privacyPolicy) }) {
                Text(stringResource(R.string.legal_privacy))
            }
        }
    }
}

/** パスワードマネージャが入れられるよう、欄の中身を知らせる */
private fun Modifier.signInField(contentType: ContentType): Modifier =
    widthIn(max = 480.dp)
        .fillMaxWidth()
        .semantics { this.contentType = contentType }

private val SignInStep.title: Int?
    get() =
        when (this) {
            SignInStep.SIGN_IN, SignInStep.CODE -> null
            SignInStep.CREATE, SignInStep.CONFIRM -> R.string.sign_in_create_title
            SignInStep.RESET_REQUEST, SignInStep.RESET -> R.string.sign_in_reset_title
        }

private val SignInStep.submitLabel: Int
    get() =
        when (this) {
            SignInStep.SIGN_IN, SignInStep.CODE -> R.string.sign_in
            SignInStep.CREATE -> R.string.sign_in_create_account
            SignInStep.CONFIRM -> R.string.sign_in_confirm
            SignInStep.RESET_REQUEST -> R.string.sign_in_send_code
            SignInStep.RESET -> R.string.sign_in_change_password
        }

private val SignInStep.busyLabel: Int
    get() = if (this == SignInStep.SIGN_IN || this == SignInStep.CODE) R.string.sign_in_busy else R.string.sign_in_working

private val SignInFailure.message: Int
    get() =
        when (this) {
            SignInFailure.BAD_CREDENTIALS -> R.string.sign_in_bad_credentials
            SignInFailure.BAD_CODE -> R.string.sign_in_bad_code
            SignInFailure.CODE_SESSION_EXPIRED -> R.string.sign_in_code_session_expired
            // 確認・作り直しへ回せるときは、Session がその段へ送る。ここに来るのは、回せないとき
            SignInFailure.NOT_CONFIRMED, SignInFailure.RESET_REQUIRED, SignInFailure.FINISH_ON_WEB -> R.string.sign_in_finish_on_web
            SignInFailure.UNAVAILABLE -> R.string.sign_in_unavailable
        }

private val AccountResult.message: Int?
    get() =
        when (this) {
            AccountResult.DONE -> null
            AccountResult.EMAIL_TAKEN -> R.string.sign_in_email_taken
            AccountResult.BAD_EMAIL -> R.string.sign_in_bad_email
            AccountResult.BAD_PASSWORD -> R.string.sign_in_bad_password
            AccountResult.BAD_CODE -> R.string.sign_in_bad_code
            AccountResult.CODE_EXPIRED -> R.string.sign_in_code_expired
            AccountResult.TOO_MANY -> R.string.sign_in_too_many
            AccountResult.FAILED -> R.string.sign_in_account_failed
        }
