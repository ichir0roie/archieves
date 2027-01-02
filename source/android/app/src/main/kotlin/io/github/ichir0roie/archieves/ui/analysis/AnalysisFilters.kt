package io.github.ichir0roie.archieves.ui.analysis

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.GameKindOptions
import io.github.ichir0roie.archieves.api.StatisticsQuery
import io.github.ichir0roie.archieves.ui.Choices
import io.github.ichir0roie.archieves.ui.Field
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.entry.VENUE_LABELS
import io.github.ichir0roie.archieves.ui.entry.WEATHER_LABELS
import io.github.ichir0roie.archieves.ui.entry.WIND_DIRECTION_LABELS
import io.github.ichir0roie.archieves.ui.entry.WIND_SPEED_LABELS
import io.github.ichir0roie.archieves.ui.entry.bowLabel
import io.github.ichir0roie.archieves.ui.entry.rememberFullSheetState
import io.github.ichir0roie.archieves.ui.entry.targetLabel
import io.github.ichir0roie.archieves.ui.formatMonth
import java.time.LocalDate
import java.time.YearMonth

// 統計の絞り込み。期間・種別は並べたボタンから、場所・天気・風は下から出す窓で選ぶ

/** 月を選ぶ窓で、これより前の年へは送らせない(記録があるはずのない昔) */
private const val FIRST_YEAR = 2000

val FilterKey.nameRes: Int
    get() =
        when (this) {
            FilterKey.BOW_TYPE -> R.string.setup_bow_type
            FilterKey.DISTANCE -> R.string.analysis_kind_distance
            FilterKey.TARGET_TYPE -> R.string.setup_target_type
            FilterKey.END_SIZE -> R.string.analysis_kind_end_size
            FilterKey.ROUND_SIZE -> R.string.analysis_kind_round_size
            FilterKey.GAME_SIZE -> R.string.analysis_kind_game_size
            FilterKey.PLACE -> R.string.term_place
            FilterKey.VENUE -> R.string.term_venue
            FilterKey.WEATHER -> R.string.term_weather
            FilterKey.WIND_SPEED -> R.string.term_wind_speed
            FilterKey.WIND_DIRECTION -> R.string.term_wind_direction
        }

private val OPTION_LABELS: Map<FilterKey, Map<String, Int>> =
    mapOf(
        FilterKey.VENUE to VENUE_LABELS,
        FilterKey.WEATHER to WEATHER_LABELS,
        FilterKey.WIND_SPEED to WIND_SPEED_LABELS,
        FilterKey.WIND_DIRECTION to WIND_DIRECTION_LABELS,
    )

/** 選択肢の表示名。場所は本人が書いた名前、数はそのまま */
@Composable
fun optionLabel(
    key: FilterKey,
    value: String,
): String =
    when (key) {
        FilterKey.BOW_TYPE -> bowLabel(value)
        FilterKey.DISTANCE -> value.toIntOrNull()?.let { stringResource(R.string.setup_distance_value, it) } ?: value
        FilterKey.TARGET_TYPE -> targetLabel(value)
        else -> OPTION_LABELS[key]?.get(value)?.let { stringResource(it) } ?: value
    }

/** 期間のプリセットと、「その他」で選ぶ開始月・終了月。選んだ月をやめるには、プリセットを選び直す */
@Composable
fun PeriodFilter(
    filter: AnalysisFilter,
    today: LocalDate,
    onChange: (AnalysisFilter) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Choices(
            options =
                listOf(
                    Period.YEAR to stringResource(R.string.analysis_preset_year),
                    Period.MONTH to stringResource(R.string.analysis_preset_month),
                    Period.ALL to stringResource(R.string.analysis_preset_all),
                    Period.CUSTOM to stringResource(R.string.analysis_preset_custom),
                ),
            selected = filter.period,
            onSelect = { onChange(filter.withPeriod(it)) },
        )
        if (filter.period == Period.CUSTOM) {
            Panel {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MonthField(
                        label = stringResource(R.string.analysis_start_month),
                        month = filter.startMonth,
                        today = today,
                        onPick = { onChange(filter.withStartMonth(it)) },
                        modifier = Modifier.weight(1f),
                    )
                    MonthField(
                        label = stringResource(R.string.analysis_end_month),
                        month = filter.endMonth,
                        today = today,
                        onPick = { onChange(filter.withEndMonth(it)) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun MonthField(
    label: String,
    month: YearMonth?,
    today: LocalDate,
    onPick: (YearMonth?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    Box(modifier) {
        Field(label) {
            OutlinedButton(
                onClick = { picking = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(month?.let { formatMonth(it.toString()) } ?: stringResource(R.string.analysis_month_unset))
            }
        }
    }
    if (picking) {
        MonthPickerDialog(
            title = label,
            selected = month,
            today = today,
            onPick = {
                picking = false
                onPick(it)
            },
            onDismiss = { picking = false },
        )
    }
}

/** 年を送り、月を押して選ぶ窓。月を押したら、すぐに当てて閉じる */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonthPickerDialog(
    title: String,
    selected: YearMonth?,
    today: LocalDate,
    onPick: (YearMonth?) -> Unit,
    onDismiss: () -> Unit,
) {
    var year by rememberSaveable { mutableIntStateOf(selected?.year ?: today.year) }
    val months = stringArrayResource(R.array.months)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { year -= 1 },
                        enabled = year > FIRST_YEAR,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = stringResource(R.string.score_log_older_year),
                        )
                    }
                    Text(
                        text = year.toString(),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    IconButton(
                        onClick = { year += 1 },
                        // 先の年の記録は無い
                        enabled = year < today.year,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = stringResource(R.string.score_log_newer_year),
                        )
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    maxItemsInEachRow = 3,
                ) {
                    months.forEachIndexed { index, name ->
                        val month = YearMonth.of(year, index + 1)
                        val isSelected = month == selected
                        TextButton(
                            onClick = { onPick(month) },
                            colors = if (isSelected) ButtonDefaults.filledTonalButtonColors() else ButtonDefaults.textButtonColors(),
                            modifier = Modifier.weight(1f).semantics { this.selected = isSelected },
                        ) { Text(name) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onPick(null) }) { Text(stringResource(R.string.analysis_month_unset)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/**
 * 種別の絞り込み。記録に値の無い欄は出さない(選べるものが無い)。
 *
 * @param kinds 選んである絞り込み
 */
@Composable
fun KindFilters(
    options: GameKindOptions,
    kinds: StatisticsQuery,
    onChange: (StatisticsQuery) -> Unit,
) {
    val shown = KIND_KEYS.filter { options.valuesOf(it).isNotEmpty() || kinds.valueOf(it) != null }
    val conditions = CONDITION_KEYS.filter { options.valuesOf(it).isNotEmpty() || kinds.valueOf(it) != null }
    if (shown.isEmpty() && conditions.isEmpty()) return
    // 欄が多く、折り返すと画面の上を占めるので、横に送る一行にする
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (key in shown) {
            MenuChip(
                name = stringResource(key.nameRes),
                options = options.valuesOf(key).map { it to optionLabel(key, it) },
                value = kinds.valueOf(key),
                valueLabel = kinds.valueOf(key)?.let { optionLabel(key, it) },
                onChange = { onChange(kinds.with(key, it)) },
            )
        }
        if (conditions.isNotEmpty()) {
            ConditionsChip(
                keys = conditions,
                options = options,
                kinds = kinds,
                onChange = onChange,
            )
        }
    }
}

/** 押すと選択肢が下に開くボタン。選んであれば、名前と値を出す */
@Composable
private fun MenuChip(
    name: String,
    options: List<Pair<String, String>>,
    value: String?,
    valueLabel: String?,
    onChange: (String?) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }

    fun choose(next: String?) {
        open = false
        onChange(next)
    }
    Box {
        FilterChip(
            selected = value != null,
            onClick = { open = true },
            label = { Text(if (valueLabel == null) name else stringResource(R.string.analysis_filter_value, name, valueLabel)) },
            trailingIcon = { DropDownIcon() },
        )
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
        ) {
            MenuOption(
                label = stringResource(R.string.analysis_all),
                chosen = value == null,
                onClick = { choose(null) },
            )
            for ((option, label) in options) {
                MenuOption(
                    label = label,
                    chosen = option == value,
                    onClick = { choose(option) },
                )
            }
        }
    }
}

@Composable
private fun MenuOption(
    label: String,
    chosen: Boolean,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(label) },
        onClick = onClick,
        trailingIcon =
            if (chosen) {
                {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                    )
                }
            } else {
                null
            },
        modifier = Modifier.semantics { selected = chosen },
    )
}

@Composable
private fun DropDownIcon() {
    Icon(
        imageVector = Icons.Filled.ArrowDropDown,
        contentDescription = null,
        modifier = Modifier.size(FilterChipDefaults.IconSize),
    )
}

/** 場所・天気・風の絞り込みを開くボタン。選んであれば、選んだものを並べて出す */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConditionsChip(
    keys: List<FilterKey>,
    options: GameKindOptions,
    kinds: StatisticsQuery,
    onChange: (StatisticsQuery) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val chosen = keys.mapNotNull { key -> kinds.valueOf(key)?.let { optionLabel(key, it) } }
    FilterChip(
        selected = chosen.isNotEmpty(),
        onClick = { open = true },
        label = {
            Text(
                if (chosen.isEmpty()) {
                    stringResource(R.string.analysis_conditions)
                } else {
                    chosen.joinToString(stringResource(R.string.condition_separator))
                },
            )
        },
        trailingIcon = { DropDownIcon() },
    )
    if (!open) return
    ModalBottomSheet(
        onDismissRequest = { open = false },
        sheetState = rememberFullSheetState(),
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(R.string.analysis_conditions),
                style = MaterialTheme.typography.titleLarge,
            )
            Muted(stringResource(R.string.analysis_conditions_hint))
            for (key in keys) {
                Field(stringResource(key.nameRes)) {
                    Choices(
                        options =
                            listOf<Pair<String?, String>>(null to stringResource(R.string.analysis_all)) +
                                options.valuesOf(key).map { it to optionLabel(key, it) },
                        selected = kinds.valueOf(key),
                        onSelect = { onChange(kinds.with(key, it)) },
                    )
                }
            }
            Button(
                onClick = { open = false },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.close)) }
        }
    }
}
