package io.github.ichir0roie.archieves.ui.sight

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.SightMarkWrite
import io.github.ichir0roie.archieves.core.score.BOW_TYPES
import io.github.ichir0roie.archieves.core.score.MAX_DISTANCE_M
import io.github.ichir0roie.archieves.core.score.MIN_DISTANCE_M
import io.github.ichir0roie.archieves.state.LoadFailure
import io.github.ichir0roie.archieves.ui.Choices
import io.github.ichir0roie.archieves.ui.ConfirmDialog
import io.github.ichir0roie.archieves.ui.DatePickDialog
import io.github.ichir0roie.archieves.ui.ErrorText
import io.github.ichir0roie.archieves.ui.Field
import io.github.ichir0roie.archieves.ui.IntegerField
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.formatDate
import io.github.ichir0roie.archieves.ui.intIn

/** 書けなかった・消せなかったときの知らせの文 */
private val LoadFailure.writeMessage: Int
    get() = if (this == LoadFailure.OFFLINE) R.string.load_offline else R.string.sight_write_failed

// 日付を選ぶ部品は、日付を UTC の 0 時のミリ秒で持つ
/** 照準の目盛り帳の一行を書く・直す・消す窓。model.editing があるときだけ出る */
@Composable
fun SightMarkDialog(model: SightMarksModel) {
    val editing by model.editing.collectAsStateWithLifecycle()
    editing?.let { SightMarkForm(model, it) }
}

@Composable
private fun SightMarkForm(
    model: SightMarksModel,
    edit: SightMarkEdit,
) {
    val app = LocalApp.current
    val sending by model.sending.collectAsStateWithLifecycle()
    val mark = (edit as? SightMarkEdit.Fix)?.mark
    // 弓・距離が決まっている窓では、選ばせない
    val fixed =
        when (edit) {
            SightMarkEdit.Add -> null
            is SightMarkEdit.Write -> edit.bowType to edit.distanceM
            is SightMarkEdit.Fix -> edit.mark.bowType to edit.mark.distanceM
        }
    var chosenBow by rememberSaveable { mutableStateOf(BOW_TYPES.first()) }
    val distance = rememberTextFieldState(DEFAULT_SIGHT_DISTANCE_M.toString())
    val value = rememberTextFieldState(mark?.value ?: (edit as? SightMarkEdit.Write)?.initialValue.orEmpty())
    val note = rememberTextFieldState(mark?.note.orEmpty())
    val today = rememberSaveable { app.clock().date }
    var recordedOn by rememberSaveable { mutableStateOf(mark?.recordedOn ?: today) }
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }

    val distanceM = fixed?.second ?: distance.intIn(MIN_DISTANCE_M..MAX_DISTANCE_M)
    val canSave = !sending.sending && value.text.isNotBlank() && distanceM != null

    if (mark != null && confirmingDelete) {
        ConfirmDialog(
            title = stringResource(R.string.sight_delete_title),
            message = stringResource(R.string.sight_delete_confirm, formatDate(mark.recordedOn), mark.value),
            confirmLabel = stringResource(R.string.delete),
            onConfirm = {
                confirmingDelete = false
                model.delete(mark)
            },
            onDismiss = { confirmingDelete = false },
        )
        return
    }

    val valueFocus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = model::close,
        title = { Text(stringResource(if (mark != null) R.string.sight_edit_title else R.string.sight_add_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 開いたらすぐ値を打てるようにする。窓の中身が組まれてからでないと、欄がまだ無い
                LaunchedEffect(Unit) { valueFocus.requestFocus() }
                sending.failure?.let { ErrorText(stringResource(it.writeMessage)) }
                if (fixed != null) {
                    Text(
                        text = stringResource(R.string.sight_target, bowLabel(fixed.first), fixed.second),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                } else {
                    Field(label = stringResource(R.string.setup_bow_type)) {
                        Choices(
                            options = BOW_TYPES.map { it to bowLabel(it) },
                            selected = chosenBow,
                            onSelect = { chosenBow = it },
                        )
                    }
                    IntegerField(
                        label = stringResource(R.string.setup_distance),
                        state = distance,
                        range = MIN_DISTANCE_M..MAX_DISTANCE_M,
                    )
                }
                OutlinedTextField(
                    state = value,
                    label = { Text(stringResource(R.string.sight_value)) },
                    supportingText = { Text(stringResource(R.string.sight_value_hint)) },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    inputTransformation = InputTransformation.maxLengthTrim(SIGHT_MARK_VALUE_MAX_LENGTH),
                    modifier = Modifier.fillMaxWidth().focusRequester(valueFocus),
                )
                OutlinedTextField(
                    state = note,
                    label = { Text(stringResource(R.string.sight_note)) },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    inputTransformation = InputTransformation.maxLengthTrim(SIGHT_MARK_NOTE_MAX_LENGTH),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (mark != null) {
                    Muted(formatDate(mark.recordedOn))
                } else {
                    Field(
                        label = stringResource(R.string.sight_recorded_on),
                        hint = stringResource(R.string.sight_recorded_on_hint),
                    ) {
                        OutlinedButton(onClick = { pickingDate = true }) { Text(formatDate(recordedOn)) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (distanceM != null) {
                        model.save(
                            SightMarkWrite(
                                bowType = fixed?.first ?: chosenBow,
                                distanceM = distanceM,
                                value = value.text.toString().trim(),
                                note = note.text.toString().trim().ifEmpty { null },
                                recordedOn = recordedOn,
                            ),
                        )
                    }
                },
                enabled = canSave,
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(
                onClick = model::close,
                enabled = !sending.sending,
            ) { Text(stringResource(R.string.cancel)) }
            if (mark != null) {
                TextButton(
                    onClick = { confirmingDelete = true },
                    enabled = !sending.sending,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.delete)) }
            }
        },
    )

    if (pickingDate) {
        // 先の日は選ばせない
        DatePickDialog(
            selected = recordedOn,
            lastDate = today,
            onDismiss = { pickingDate = false },
            onPick = {
                recordedOn = it
                pickingDate = false
            },
        )
    }
}
