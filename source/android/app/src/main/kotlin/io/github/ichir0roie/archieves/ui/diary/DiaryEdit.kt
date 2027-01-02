package io.github.ichir0roie.archieves.ui.diary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.DiaryRead
import io.github.ichir0roie.archieves.api.deleteDiary
import io.github.ichir0roie.archieves.api.updateDiary
import io.github.ichir0roie.archieves.state.Attempt
import io.github.ichir0roie.archieves.state.LoadFailure
import io.github.ichir0roie.archieves.ui.ErrorText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 直している日記。
 *
 * @property confirmingDelete 消す前の確かめを出している
 * @property failure 保存・削除に失敗した理由
 */
data class DiaryEdit(
    val diary: DiaryRead,
    val confirmingDelete: Boolean = false,
    val sending: Boolean = false,
    val failure: LoadFailure? = null,
)

/**
 * 本人の日記の本文を直す・消す。入力の画面の直近と、一覧の両方が使う。
 *
 * @param onChanged 保存・削除が済んだあとに呼ぶ(一覧を読み直す)
 */
class DiaryEditor(
    private val app: AppContainer,
    private val scope: CoroutineScope,
    private val onChanged: () -> Unit,
) {
    val state = MutableStateFlow<DiaryEdit?>(null)

    fun open(diary: DiaryRead) {
        state.value = DiaryEdit(diary)
    }

    /** 送っている間は閉じない(失敗したら、直した文を残したまま知らせる) */
    fun close() = state.update { if (it?.sending == true) it else null }

    fun confirmDelete(confirming: Boolean) =
        state.update {
            if (it == null || it.sending) {
                it
            } else {
                it.copy(
                    confirmingDelete = confirming,
                    failure = null,
                )
            }
        }

    fun save(body: String) = send("日記を直せなかった") { app.api.updateDiary(it.id, body) }

    fun delete() = send("日記を消せなかった") { app.api.deleteDiary(it.id) }

    private fun send(
        what: String,
        action: suspend (DiaryRead) -> Unit,
    ) {
        val current = state.value ?: return
        if (current.sending) return
        state.value =
            current.copy(
                sending = true,
                failure = null,
            )
        scope.launch {
            when (val result = app.calls.attempt(what) { action(current.diary) }) {
                is Attempt.Done -> {
                    state.value = null
                    onChanged()
                }
                is Attempt.Failed ->
                    state.update {
                        it?.copy(
                            sending = false,
                            failure = result.failure,
                        )
                    }
            }
        }
    }
}

/** 日記を直す窓。削除は、同じ窓の中で確かめてから送る */
@Composable
fun DiaryEditDialog(editor: DiaryEditor) {
    val edit = editor.state.collectAsStateWithLifecycle().value ?: return
    // 別の日記を開いたら、欄を作り直す。確かめから戻ったときは、直しかけの文を残す
    key(edit.diary.id) {
        val body = rememberTextFieldState(edit.diary.body)
        if (edit.confirmingDelete) {
            DeleteConfirm(edit, editor)
        } else {
            val trimmed = body.text.toString().trim()
            AlertDialog(
                onDismissRequest = editor::close,
                // 枠の外に触れただけで、直しかけの文を捨てない
                properties = DialogProperties(dismissOnClickOutside = false),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.diary_edit_title),
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = { editor.confirmDelete(true) },
                            enabled = !edit.sending,
                            colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = stringResource(R.string.delete),
                            )
                        }
                    }
                },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        edit.failure?.let { ErrorText(stringResource(it.writeMessage)) }
                        OutlinedTextField(
                            state = body,
                            label = { Text(stringResource(R.string.diary_body)) },
                            readOnly = edit.sending,
                            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 5, maxHeightInLines = 12),
                            inputTransformation = InputTransformation.maxLengthTrim(MAX_DIARY_LENGTH),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = { editor.save(trimmed) },
                        enabled = !edit.sending && trimmed.isNotEmpty() && trimmed != edit.diary.body,
                    ) {
                        Text(stringResource(if (edit.sending) R.string.diary_saving else R.string.save))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = editor::close,
                        enabled = !edit.sending,
                    ) { Text(stringResource(R.string.cancel)) }
                },
            )
        }
    }
}

@Composable
private fun DeleteConfirm(
    edit: DiaryEdit,
    editor: DiaryEditor,
) {
    AlertDialog(
        onDismissRequest = editor::close,
        title = { Text(stringResource(R.string.diary_delete_confirm_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                edit.failure?.let { ErrorText(stringResource(it.writeMessage)) }
                Text(stringResource(R.string.diary_delete_confirm))
            }
        },
        confirmButton = {
            TextButton(
                onClick = editor::delete,
                enabled = !edit.sending,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text(stringResource(R.string.delete)) }
        },
        dismissButton = {
            // 消すのをやめて、直す窓に戻る
            TextButton(
                onClick = { editor.confirmDelete(false) },
                enabled = !edit.sending,
            ) { Text(stringResource(R.string.cancel)) }
        },
    )
}
