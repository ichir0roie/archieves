package io.github.ichir0roie.archieves.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLengthReject
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.then
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.ichir0roie.archieves.R

// 入力の欄の部品。どの画面も同じ見た目・同じ決まりで欄を作る

/** 欄の数。読めない・範囲の外なら null(打ちかけの空もそのまま見せて、直してもらう) */
fun TextFieldState.intIn(range: IntRange): Int? = text.toString().toIntOrNull()?.takeIf { it in range }

val DigitsOnly = InputTransformation { if (!asCharSequence().all(Char::isDigit)) revertAllChanges() }

@Composable
fun Field(
    label: String?,
    hint: String? = null,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        label?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelLarge,
            )
        }
        content()
        hint?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 並べた中から一つを選ぶ。onOther を渡すと、末尾に「その他」を足す(押すと数を入れる窓を開く)。
 * 選んだ値が並べた中に無ければ、「その他」が選ばれている
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> Choices(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    otherValue: String = "",
    onOther: (() -> Unit)? = null,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((value, label) in options) {
            FilterChip(
                selected = value == selected,
                onClick = { onSelect(value) },
                label = { Text(label) },
            )
        }
        if (onOther != null) {
            val isOther = options.none { it.first == selected }
            FilterChip(
                selected = isOther,
                onClick = onOther,
                label = {
                    Text(
                        if (isOther) {
                            stringResource(R.string.setup_other_value, otherValue)
                        } else {
                            stringResource(R.string.setup_other)
                        },
                    )
                },
            )
        }
    }
}

@Composable
fun IntegerField(
    label: String,
    state: TextFieldState,
    range: IntRange,
    hint: String? = null,
    enabled: Boolean = true,
) {
    val invalid = state.intIn(range) == null
    val message = if (invalid) stringResource(R.string.setup_integer_error, range.first, range.last) else hint
    OutlinedTextField(
        state = state,
        label = { Text(label) },
        enabled = enabled,
        isError = invalid,
        supportingText = message?.let { { Text(it) } },
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        inputTransformation = InputTransformation.maxLengthReject(3).then(DigitsOnly),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** 「その他」の数を入れる窓。決定を押すまで設定には反映しない */
@Composable
fun IntegerDialog(
    title: String,
    label: String,
    initial: Int?,
    range: IntRange,
    onDismiss: () -> Unit,
    onSubmit: (Int) -> Unit,
) {
    val state = rememberTextFieldState(initial?.toString().orEmpty())
    val value = state.intIn(range)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { IntegerField(label, state, range) },
        confirmButton = {
            TextButton(
                onClick = { value?.let(onSubmit) },
                enabled = value != null,
            ) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/**
 * 文を書く窓。保存を押すまで反映しない。
 *
 * @param label 欄の見出し
 * @param maxLength これより長くは入れさせない
 * @param singleLine 名前など、一行で書くもの
 * @param canSave 書いた文で保存できるか
 */
@Composable
fun TextDialog(
    title: String,
    label: String,
    initial: String,
    maxLength: Int,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    confirmLabel: String = stringResource(R.string.save),
    singleLine: Boolean = false,
    canSave: (String) -> Boolean = { true },
) {
    val state = rememberTextFieldState(initial)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                state = state,
                label = { Text(label) },
                lineLimits =
                    if (singleLine) {
                        TextFieldLineLimits.SingleLine
                    } else {
                        TextFieldLineLimits.MultiLine(minHeightInLines = 3, maxHeightInLines = 8)
                    },
                inputTransformation = InputTransformation.maxLengthTrim(maxLength),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(state.text.toString()) },
                enabled = canSave(state.text.toString()),
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
