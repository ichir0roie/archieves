package io.github.ichir0roie.archieves.ui

import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import io.github.ichir0roie.archieves.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

// DatePicker は、日付を UTC の 0 時のミリ秒で持つ
private fun utcMillis(date: String): Long =
    LocalDate
        .parse(date)
        .atStartOfDay(ZoneOffset.UTC)
        .toInstant()
        .toEpochMilli()

private fun dateOf(utcMillis: Long): String =
    Instant
        .ofEpochMilli(utcMillis)
        .atZone(ZoneOffset.UTC)
        .toLocalDate()
        .toString()

/**
 * 日付(yyyy-MM-dd)を選ぶ窓。
 *
 * @param selected 開いたときに選んでおく日
 * @param lastDate これより後の日は選ばせない(今日までしか選べない欄)
 * @param confirmLabel 決めるボタンの文
 */
@Composable
fun DatePickDialog(
    selected: String,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
    lastDate: String? = null,
    confirmLabel: String = stringResource(R.string.ok),
) {
    val selectable =
        remember(lastDate) {
            val lastMillis = lastDate?.let(::utcMillis) ?: Long.MAX_VALUE
            val lastYear = lastDate?.let { LocalDate.parse(it).year } ?: Int.MAX_VALUE
            object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= lastMillis

                override fun isSelectableYear(year: Int) = year <= lastYear
            }
        }
    val state =
        rememberDatePickerState(
            initialSelectedDateMillis = utcMillis(selected),
            selectableDates = selectable,
        )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = { state.selectedDateMillis?.let { onPick(dateOf(it)) } },
                enabled = state.selectedDateMillis != null,
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    ) {
        DatePicker(state)
    }
}
