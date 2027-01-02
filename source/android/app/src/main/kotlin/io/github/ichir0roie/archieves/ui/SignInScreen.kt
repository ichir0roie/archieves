package io.github.ichir0roie.archieves.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.auth.SignInFailure

@Composable
fun SignInScreen(
    state: SignInState,
    actions: AppActions,
) {
    val email = rememberTextFieldState()
    // パスワードとコードは、プロセスが落ちたときに OS へ預けない
    val password = remember { TextFieldState() }
    val code = remember(state.codeRequired) { TextFieldState() }
    val filled = if (state.codeRequired) code.text.isNotBlank() else email.text.isNotBlank() && password.text.isNotEmpty()
    val ready = filled && !state.busy
    val submit = {
        if (ready) {
            if (state.codeRequired) {
                actions.confirmCode(code.text.toString())
            } else {
                actions.signIn(email.text.toString(), password.text.toString())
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
        if (state.expired) Text(stringResource(R.string.sign_in_expired))
        if (state.codeRequired) {
            Text(stringResource(R.string.sign_in_code_hint))
            OutlinedTextField(
                state = code,
                label = { Text(stringResource(R.string.sign_in_code)) },
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                onKeyboardAction = { submit() },
                modifier = Modifier.signInField(ContentType.SmsOtpCode),
            )
        } else {
            OutlinedTextField(
                state = email,
                label = { Text(stringResource(R.string.sign_in_email)) },
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                modifier = Modifier.signInField(ContentType.Username + ContentType.EmailAddress),
            )
            OutlinedSecureTextField(
                state = password,
                label = { Text(stringResource(R.string.sign_in_password)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                onKeyboardAction = { submit() },
                modifier = Modifier.signInField(ContentType.Password),
            )
        }
        state.failure?.let {
            Text(
                text = stringResource(it.message),
                color = MaterialTheme.colorScheme.error,
            )
        }
        Button(
            onClick = submit,
            enabled = ready,
            modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
        ) {
            Text(stringResource(if (state.busy) R.string.sign_in_busy else R.string.sign_in))
        }
        Text(
            text = stringResource(R.string.sign_in_account_on_web),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** パスワードマネージャが入れられるよう、欄の中身を知らせる */
private fun Modifier.signInField(contentType: ContentType): Modifier =
    widthIn(max = 480.dp)
        .fillMaxWidth()
        .semantics { this.contentType = contentType }

private val SignInFailure.message: Int
    get() =
        when (this) {
            SignInFailure.BAD_CREDENTIALS -> R.string.sign_in_bad_credentials
            SignInFailure.BAD_CODE -> R.string.sign_in_bad_code
            SignInFailure.CODE_SESSION_EXPIRED -> R.string.sign_in_code_session_expired
            SignInFailure.FINISH_ON_WEB -> R.string.sign_in_finish_on_web
            SignInFailure.UNAVAILABLE -> R.string.sign_in_unavailable
        }
