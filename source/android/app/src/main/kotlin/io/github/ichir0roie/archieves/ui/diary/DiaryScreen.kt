package io.github.ichir0roie.archieves.ui.diary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.DiaryRead
import io.github.ichir0roie.archieves.api.createDiary
import io.github.ichir0roie.archieves.api.recentDiaries
import io.github.ichir0roie.archieves.data.storeKey
import io.github.ichir0roie.archieves.state.Attempt
import io.github.ichir0roie.archieves.state.LoadFailure
import io.github.ichir0roie.archieves.state.Loadable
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** 書きかけの日記。同じ端末の別の人に見せないよう、利用者ごとに置く */
private val DIARY_DRAFT = storeKey("diary-draft") { "" }

class DiaryModel(
    app: AppContainer,
) : ScreenModel(app) {
    /** 書いている本文。送る前に画面を離れても、アプリが落ちても、端末から戻す */
    val body = TextFieldState()
    val recent = MutableStateFlow(Loadable<List<DiaryRead>>())
    val sending = MutableStateFlow(false)
    val sendFailure = MutableStateFlow<LoadFailure?>(null)
    val editor = DiaryEditor(app, viewModelScope, onChanged = ::load)

    private val userId = app.userId
    private var job: Job? = null

    private var draftLoaded = false

    /** 端末に書いた(書いている途中の)文 */
    private var draft = ""
    private var writingDraft = false

    init {
        viewModelScope.launch {
            val saved = userId?.let { app.store.load(it, DIARY_DRAFT) }.orEmpty()
            // 読み出すまでに書き始めていたら、そちらを残す
            if (body.text.isEmpty()) body.setTextAndPlaceCursorAtEnd(saved)
            draft = saved
            draftLoaded = true
            snapshotFlow { body.text.toString() }.collect { saveDraft(it) }
        }
    }

    fun load() {
        job?.cancel()
        job = recent.load("直近の日記を読めなかった") { app.api.recentDiaries(RECENT_DIARY_LIMIT) }
    }

    fun submit() {
        val text = body.text.toString().trim()
        if (text.isEmpty() || sending.value) return
        sending.value = true
        sendFailure.value = null
        // 送っている間に画面を離れても、送り終えたら書きかけを消す(残すと、同じ文をもう一度送ってしまう)
        app.scope.launch {
            when (val result = app.calls.attempt("日記を書けなかった") { app.api.createDiary(text) }) {
                is Attempt.Done -> {
                    body.clearText()
                    saveDraft("")
                    load()
                }
                is Attempt.Failed -> sendFailure.value = result.failure
            }
            sending.value = false
        }
    }

    /**
     * 書きかけを端末に書く。打つたびに呼ばれるので、書いている間に進んだ分は、最後の文だけを書く。
     * 画面を離れても書き切るよう、アプリの scope で書く
     */
    private fun saveDraft(text: String) {
        val id = userId ?: return
        if (!draftLoaded || text == draft) return
        draft = text
        if (writingDraft) return
        writingDraft = true
        app.scope.launch {
            try {
                do {
                    val written = draft
                    app.store.save(id, DIARY_DRAFT, written)
                } while (written != draft)
            } finally {
                writingDraft = false
            }
        }
    }

    override fun onCleared() {
        // 打った直後に画面を離れると、上の snapshotFlow が届く前に止まる
        saveDraft(body.text.toString())
    }
}

@Composable
fun DiaryScreen() {
    val app = LocalApp.current
    val nav = LocalNav.current
    val focus = LocalFocusManager.current
    val model = viewModel { DiaryModel(app) }
    val recent by model.recent.collectAsStateWithLifecycle()
    val sending by model.sending.collectAsStateWithLifecycle()
    val sendFailure by model.sendFailure.collectAsStateWithLifecycle()
    // 引いて読み直したときだけ、上に印を出す(画面に戻ったときの読み直しでは出さない)
    var pulled by remember { mutableStateOf(false) }

    // 画面に出るたびに読み直す。一覧で直した・消した分と、ほかの所から取り込んだ分を出す
    LaunchedEffect(Unit) { model.load() }
    LaunchedEffect(recent.loading) { if (!recent.loading) pulled = false }

    Page(
        title = stringResource(R.string.nav_diary),
        onBack = null,
        actions = {
            IconButton(onClick = { nav.go(Route.DiaryList) }) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.List,
                    contentDescription = stringResource(R.string.diary_to_list),
                )
            }
        },
    ) { padding ->
        val diaries = recent.value
        PullToRefreshBox(
            isRefreshing = pulled && recent.loading,
            onRefresh = {
                pulled = true
                model.load()
            },
            modifier = Modifier.padding(padding).consumeWindowInsets(padding).imePadding(),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "write") {
                    WritePanel(
                        body = model.body,
                        sending = sending,
                        failure = sendFailure,
                        onSubmit = {
                            // キーボードを下げて、書いた日記が直近に出るのを見せる
                            focus.clearFocus()
                            model.submit()
                        },
                    )
                }
                item(key = "recent") {
                    SectionTitle(
                        text = stringResource(R.string.diary_recent),
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                if (diaries == null || recent.failure != null) {
                    item(key = "status") { LoadStatus(recent, onRetry = model::load) }
                }
                if (diaries != null) {
                    if (diaries.isEmpty()) {
                        item(key = "empty") { Muted(stringResource(R.string.diary_empty)) }
                    }
                    items(diaries, key = { it.id }) { diary ->
                        DiaryCell(
                            diary = diary,
                            date = formatDateTime(diary.createdAt),
                            onEdit = { model.editor.open(diary) },
                        )
                    }
                }
                item(key = "to-list") {
                    OutlinedButton(
                        onClick = { nav.go(Route.DiaryList) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.diary_to_list)) }
                }
            }
        }
    }
    DiaryEditDialog(model.editor)
}

@Composable
private fun WritePanel(
    body: TextFieldState,
    sending: Boolean,
    failure: LoadFailure?,
    onSubmit: () -> Unit,
) {
    Panel {
        Muted(stringResource(R.string.diary_description))
        failure?.let { ErrorText(stringResource(it.writeMessage)) }
        OutlinedTextField(
            state = body,
            label = { Text(stringResource(R.string.diary_body)) },
            // 送っている間に書き足すと、送り終えたときにその分が消える
            readOnly = sending,
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 6, maxHeightInLines = 12),
            inputTransformation = InputTransformation.maxLengthTrim(MAX_DIARY_LENGTH),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = onSubmit,
            enabled = !sending && body.text.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(if (sending) R.string.diary_submitting else R.string.diary_submit))
        }
    }
}
