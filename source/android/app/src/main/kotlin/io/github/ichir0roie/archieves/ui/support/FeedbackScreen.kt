package io.github.ichir0roie.archieves.ui.support

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.FeedbackRead
import io.github.ichir0roie.archieves.api.MAX_FEEDBACK_EMAIL_LENGTH
import io.github.ichir0roie.archieves.api.MAX_FEEDBACK_LENGTH
import io.github.ichir0roie.archieves.api.feedbacks
import io.github.ichir0roie.archieves.api.sendFeedback
import io.github.ichir0roie.archieves.state.Attempt
import io.github.ichir0roie.archieves.state.LoadFailure
import io.github.ichir0roie.archieves.state.Loadable
import io.github.ichir0roie.archieves.ui.ErrorText
import io.github.ichir0roie.archieves.ui.LoadStatus
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.ScreenModel
import io.github.ichir0roie.archieves.ui.SectionTitle
import io.github.ichir0roie.archieves.ui.formatDateTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

class FeedbackModel(
    app: AppContainer,
) : ScreenModel(app) {
    val feedbacks = MutableStateFlow(Loadable<List<FeedbackRead>>())
    val sending = MutableStateFlow(false)

    /** 送り終えた。次に送り始めるまで「送信しました」を出す */
    val sent = MutableStateFlow(false)
    val sendFailure = MutableStateFlow<LoadFailure?>(null)

    init {
        load()
    }

    fun load() {
        feedbacks.load("送った意見を読めなかった") { app.api.feedbacks() }
    }

    /**
     * @param email 空なら、API がログインしているアカウントのメールアドレスを使う
     * @param onSent 送れたとき。書いた内容を欄から消す
     */
    fun send(
        body: String,
        email: String,
        onSent: () -> Unit,
    ) {
        if (sending.value) return
        sending.value = true
        sent.value = false
        sendFailure.value = null
        viewModelScope.launch {
            val result =
                app.calls.attempt("意見を送れなかった") {
                    app.api.sendFeedback(
                        body = body.trim(),
                        email = email.trim().ifEmpty { null },
                    )
                }
            when (result) {
                is Attempt.Done -> {
                    sent.value = true
                    onSent()
                    load()
                }
                is Attempt.Failed -> sendFailure.value = result.failure
            }
            sending.value = false
        }
    }
}

/** 意見箱。意見を送り、送った意見と運営の返信を見る */
@Composable
fun FeedbackScreen() {
    val app = LocalApp.current
    val model = viewModel { FeedbackModel(app) }
    val feedbacks by model.feedbacks.collectAsStateWithLifecycle()
    val locale = LocalConfiguration.current.locales[0]
    Page(title = stringResource(R.string.nav_feedback)) { padding ->
        val value = feedbacks.value
        PullToRefreshBox(
            // 初めの読み込みは LoadStatus が出す
            isRefreshing = feedbacks.loading && value != null,
            onRefresh = model::load,
            // キーボードが出ても、打っている欄と送信のボタンが隠れないようにする
            modifier = Modifier.padding(padding).consumeWindowInsets(padding).imePadding(),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "form") { FeedbackForm(model) }
                item(key = "history") {
                    SectionTitle(
                        text = stringResource(R.string.support_feedback_history),
                        modifier = Modifier.padding(top = 16.dp),
                    )
                }
                if (value == null || feedbacks.failure != null) {
                    item(key = "status") { LoadStatus(feedbacks, onRetry = model::load) }
                }
                if (value != null && value.isEmpty()) {
                    item(key = "empty") { Muted(stringResource(R.string.support_feedback_empty)) }
                }
                items(value.orEmpty(), key = { it.id }) { FeedbackItem(it, locale) }
            }
        }
    }
}

@Composable
private fun FeedbackForm(model: FeedbackModel) {
    val sending by model.sending.collectAsStateWithLifecycle()
    val sent by model.sent.collectAsStateWithLifecycle()
    val sendFailure by model.sendFailure.collectAsStateWithLifecycle()
    val body = rememberTextFieldState()
    val email = rememberTextFieldState()
    Panel {
        Muted(stringResource(R.string.support_feedback_description))
        sendFailure?.let {
            ErrorText(
                text = stringResource(if (it == LoadFailure.OFFLINE) R.string.load_offline else R.string.support_feedback_send_failed),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (sent) {
            Text(
                text = stringResource(R.string.support_feedback_sent),
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        OutlinedTextField(
            state = body,
            label = { Text(stringResource(R.string.support_feedback_body)) },
            // 送っている間に書き足すと、送り終えたときにその分が消える
            readOnly = sending,
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 5, maxHeightInLines = 12),
            inputTransformation = InputTransformation.maxLengthTrim(MAX_FEEDBACK_LENGTH),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            state = email,
            label = { Text(stringResource(R.string.support_feedback_email)) },
            supportingText = { Text(stringResource(R.string.support_feedback_email_hint)) },
            lineLimits = TextFieldLineLimits.SingleLine,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            inputTransformation = InputTransformation.maxLengthTrim(MAX_FEEDBACK_EMAIL_LENGTH),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = {
                model.send(
                    body = body.text.toString(),
                    email = email.text.toString(),
                    onSent = body::clearText,
                )
            },
            enabled = !sending && body.text.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(if (sending) R.string.support_feedback_submitting else R.string.support_feedback_submit))
        }
    }
}

@Composable
private fun FeedbackItem(
    feedback: FeedbackRead,
    locale: Locale,
) {
    Panel {
        Muted(formatDateTime(feedback.createdAt, locale))
        Text(feedback.body)
        val reply = feedback.reply
        if (reply == null) {
            Muted(stringResource(R.string.support_feedback_no_reply))
        } else {
            val repliedAt = feedback.repliedAt
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text =
                            if (repliedAt == null) {
                                stringResource(R.string.support_feedback_reply)
                            } else {
                                stringResource(R.string.support_feedback_reply_at, formatDateTime(repliedAt, locale))
                            },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(reply)
                }
            }
        }
    }
}
