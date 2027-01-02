package io.github.ichir0roie.archieves.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.ichir0roie.archieves.R
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScoreLogScreen(
    log: Loadable<ScoreLog>,
    actions: AppActions,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    TextButton(onClick = actions.signOut) { Text(stringResource(R.string.sign_out)) }
                },
            )
        },
    ) { padding ->
        val value = log.value
        PullToRefreshBox(
            // 初めの読み込みは LoadStatus が出す
            isRefreshing = log.loading && value != null,
            onRefresh = { actions.loadLog(value?.year) },
            modifier = Modifier.padding(padding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (value == null || log.failure != null) {
                    item { LoadStatus(log, onRetry = { actions.loadLog(value?.year) }) }
                }
                if (value != null) {
                    if (value.year == null) {
                        item { Text(stringResource(R.string.score_log_empty)) }
                    } else {
                        item { YearSwitcher(value, value.year, actions.loadLog) }
                    }
                    for (month in value.months) {
                        item(key = "month-${month.month}") { MonthTitle(month) }
                        items(month.games, key = { it.id }) { game ->
                            GameCard(game, onClick = { actions.openGame(game.id) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun YearSwitcher(
    log: ScoreLog,
    year: Int,
    onChange: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(
            onClick = { log.olderYear?.let(onChange) },
            enabled = log.olderYear != null,
        ) { Text(stringResource(R.string.score_log_older_year)) }
        Text(
            text = stringResource(R.string.score_log_year, year),
            style = MaterialTheme.typography.titleLarge,
        )
        TextButton(
            onClick = { log.newerYear?.let(onChange) },
            enabled = log.newerYear != null,
        ) { Text(stringResource(R.string.score_log_newer_year)) }
    }
}

@Composable
private fun MonthTitle(month: ScoreLog.Month) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(
            text = stringArrayResource(R.array.months)[month.month - 1],
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = pluralStringResource(R.plurals.score_log_count, month.games.size, month.games.size),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun GameCard(
    game: ScoreLog.Game,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(
            modifier = Modifier.clickable(onClick = onClick).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.score_log_day, game.day),
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "#${game.id}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Figure(R.string.score_log_total, game.summary?.totalScore?.toString())
            Figure(R.string.score_log_end_average, game.summary?.endAverage?.let(::oneDecimal))
            Figure(R.string.score_log_point_average, game.summary?.pointAverage?.let(::oneDecimal))
        }
    }
}

private fun oneDecimal(value: Double): String = String.format(Locale.ROOT, "%.1f", value)

@Composable
private fun RowScope.Figure(
    label: Int,
    value: String?,
) {
    Column(Modifier.weight(1f)) {
        Text(
            text = stringResource(label),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value ?: stringResource(R.string.none),
            fontWeight = FontWeight.Bold,
        )
    }
}
