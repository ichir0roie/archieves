package io.github.ichir0roie.archieves.ui.entry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.core.score.RoundSetup
import io.github.ichir0roie.archieves.core.score.SetupMinSizes
import io.github.ichir0roie.archieves.data.InputSettings
import io.github.ichir0roie.archieves.state.ConflictChoice
import io.github.ichir0roie.archieves.state.ConflictKind
import io.github.ichir0roie.archieves.ui.Choices
import io.github.ichir0roie.archieves.ui.Field
import io.github.ichir0roie.archieves.ui.Muted
import kotlin.math.roundToInt

/** 下から出す窓の状態。中身が長いので、半分の高さでは止めない */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberFullSheetState(): SheetState =
    rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

/** 整数のスライダーの欄。今の値を見出しの右に出す */
@Composable
private fun RangeField(
    label: String,
    value: Int,
    range: IntRange,
    onChange: (Int) -> Unit,
    hint: String? = null,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
            )
            Text(
                text = value.toString(),
                fontWeight = FontWeight.Bold,
            )
        }
        val state =
            rememberSliderState(
                value = value.toFloat(),
                steps = range.last - range.first - 1,
                trackRange = range.first.toFloat()..range.last.toFloat(),
            )
        // つまみの位置は、持ち主の値に合わせる
        state.value = value.toFloat()
        Slider(
            state = state,
            onValueChange = { onChange(it.roundToInt()) },
            modifier = Modifier.semantics { contentDescription = label },
        )
        hint?.let { Muted(it) }
    }
}

/**
 * 入力の好みの欄。的ならズームの倍率・大きさ・感度、点だけ入力なら利き手とボタンの距離。
 * 設定の画面は、両方を出す
 *
 * @param numberPad 点だけ入力の分を出す。null なら両方
 */
@Composable
fun InputSettingsFields(
    settings: InputSettings,
    onChange: (InputSettings) -> Unit,
    numberPad: Boolean? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (numberPad != true) {
            RangeField(
                label = stringResource(R.string.entry_lens_zoom),
                value = settings.lensZoom,
                range = InputSettings.LENS_ZOOMS,
                onChange = { onChange(settings.copy(lensZoom = it)) },
                hint = stringResource(R.string.entry_lens_zoom_hint),
            )
            RangeField(
                label = stringResource(R.string.entry_lens_size),
                value = settings.lensSizePercent,
                range = InputSettings.LENS_SIZE_PERCENTS,
                onChange = { onChange(settings.copy(lensSizePercent = it)) },
                hint = stringResource(R.string.entry_lens_size_hint),
            )
            RangeField(
                label = stringResource(R.string.entry_aim_divisor),
                value = settings.aimDivisor,
                range = InputSettings.AIM_DIVISORS,
                onChange = { onChange(settings.copy(aimDivisor = it)) },
                hint = stringResource(R.string.entry_aim_divisor_hint, settings.aimDivisor),
            )
            Field(
                label = null,
                hint = stringResource(R.string.entry_always_show_sight_hint),
            ) {
                Row(
                    modifier =
                        Modifier.fillMaxWidth().toggleable(settings.alwaysShowSight, role = Role.Switch) {
                            onChange(settings.copy(alwaysShowSight = it))
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(stringResource(R.string.entry_always_show_sight))
                    Switch(
                        checked = settings.alwaysShowSight,
                        onCheckedChange = null,
                    )
                }
            }
        }
        if (numberPad != false) {
            Field(
                label = stringResource(R.string.entry_handedness),
                hint = stringResource(R.string.entry_handedness_hint),
            ) {
                Choices(
                    options =
                        listOf(
                            false to stringResource(R.string.entry_handedness_right),
                            true to stringResource(R.string.entry_handedness_left),
                        ),
                    selected = settings.leftHanded,
                    onSelect = { onChange(settings.copy(leftHanded = it)) },
                )
            }
            RangeField(
                label = stringResource(R.string.entry_pad_spread),
                value = settings.padSpreadPercent,
                range = InputSettings.PAD_SPREAD_PERCENTS,
                onChange = { onChange(settings.copy(padSpreadPercent = it)) },
                hint = stringResource(R.string.entry_pad_spread_hint),
            )
        }
    }
}

/** 記入画面から開く入力の設定。決定を押すまで当てない */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InputSettingsSheet(
    settings: InputSettings,
    numberPad: Boolean,
    onClose: () -> Unit,
    onSave: (InputSettings) -> Unit,
) {
    var editing by rememberSaveable(stateSaver = InputSettingsSaver) { mutableStateOf(settings) }
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberFullSheetState(),
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(R.string.entry_aim_settings),
                style = MaterialTheme.typography.titleLarge,
            )
            InputSettingsFields(
                settings = editing,
                onChange = { editing = it },
                numberPad = numberPad,
            )
            Button(
                onClick = { onSave(editing) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.ok)) }
        }
    }
}

private val InputSettingsSaver =
    androidx.compose.runtime.saveable.listSaver<InputSettings, Any>(
        save = { listOf(it.lensZoom, it.aimDivisor, it.lensSizePercent, it.alwaysShowSight, it.leftHanded, it.padSpreadPercent) },
        restore = {
            InputSettings(
                lensZoom = it[0] as Int,
                aimDivisor = it[1] as Int,
                lensSizePercent = it[2] as Int,
                alwaysShowSight = it[3] as Boolean,
                leftHanded = it[4] as Boolean,
                padSpreadPercent = it[5] as Int,
            )
        },
    )

/** 記入画面から開く、記録の途中のゲームの設定。決定を押すまで当てない */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameSettingsSheet(
    setup: RoundSetup,
    minSizes: SetupMinSizes,
    onClose: () -> Unit,
    onSave: (RoundSetup) -> Unit,
) {
    val form = rememberSetupForm(setup)
    val parsed = form.parse(minSizes)
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberFullSheetState(),
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(R.string.entry_game_settings),
                style = MaterialTheme.typography.titleLarge,
            )
            Muted(stringResource(R.string.entry_game_settings_hint))
            GameSetupFields(
                form = form,
                minSizes = minSizes,
                recording = true,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) }
                Button(
                    onClick = { parsed?.let(onSave) },
                    enabled = parsed != null,
                ) { Text(stringResource(R.string.ok)) }
            }
        }
    }
}

private data class ConflictOption(
    val choice: ConflictChoice,
    val label: Int,
    val hint: Int,
    val destructive: Boolean = false,
)

private val CONFLICT_OPTIONS =
    mapOf(
        ConflictChoice.OVERWRITE to
            ConflictOption(ConflictChoice.OVERWRITE, R.string.entry_conflict_overwrite, R.string.entry_conflict_overwrite_hint),
        ConflictChoice.SAVE_AS_NEW to
            ConflictOption(ConflictChoice.SAVE_AS_NEW, R.string.entry_conflict_save_as_new, R.string.entry_conflict_save_as_new_hint),
        ConflictChoice.RELOAD to
            ConflictOption(ConflictChoice.RELOAD, R.string.entry_conflict_reload, R.string.entry_conflict_reload_hint, destructive = true),
        ConflictChoice.DISCARD to
            ConflictOption(ConflictChoice.DISCARD, R.string.entry_conflict_discard, R.string.entry_conflict_discard_hint, destructive = true),
    )

private val CONFLICT_CHOICES =
    mapOf(
        ConflictKind.CHANGED to listOf(ConflictChoice.OVERWRITE, ConflictChoice.SAVE_AS_NEW, ConflictChoice.RELOAD),
        ConflictKind.GONE to listOf(ConflictChoice.SAVE_AS_NEW, ConflictChoice.DISCARD),
    )

/**
 * 入力している間に、ほかの画面・端末でゲームが変わった・消えたとき、手元の記録をどうするかを尋ねる。
 *
 * @param onClose 決めずに入力に戻る
 */
@Composable
fun SheetConflictDialog(
    kind: ConflictKind,
    onChoose: (ConflictChoice) -> Unit,
    onClose: () -> Unit,
) {
    val changed = kind == ConflictKind.CHANGED
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(if (changed) R.string.entry_conflict_changed_title else R.string.entry_conflict_gone_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(if (changed) R.string.entry_conflict_changed_message else R.string.entry_conflict_gone_message))
                for (choice in CONFLICT_CHOICES.getValue(kind)) {
                    val option = CONFLICT_OPTIONS.getValue(choice)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        OutlinedButton(
                            onClick = { onChoose(choice) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = stringResource(option.label),
                                color = if (option.destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            )
                        }
                        Muted(stringResource(option.hint))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}
