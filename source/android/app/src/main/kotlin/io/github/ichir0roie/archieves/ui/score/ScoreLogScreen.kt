package io.github.ichir0roie.archieves.ui.score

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.gameScoresOfYear
import io.github.ichir0roie.archieves.api.gameYears
import io.github.ichir0roie.archieves.api.gamesOfYear
import io.github.ichir0roie.archieves.api.me
import io.github.ichir0roie.archieves.state.Loadable
import io.github.ichir0roie.archieves.ui.DatePickDialog
import io.github.ichir0roie.archieves.ui.DraftCard
import io.github.ichir0roie.archieves.ui.LoadStatus
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.LocalNav
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.Route
import io.github.ichir0roie.archieves.ui.ScreenModel
import io.github.ichir0roie.archieves.ui.YearSwitcher
import io.github.ichir0roie.archieves.ui.oneDecimal
import io.github.ichir0roie.archieves.ui.scoreShareUrl
import io.github.ichir0roie.archieves.ui.shareText
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ScoreLogModel(
    app: AppContainer,
) : ScreenModel(app) {
    val log = MutableStateFlow(Loadable<ScoreLog>())
    private var job: Job? = null

    init {
        // ゲームを足した・変えた・消したら読み直す(はじめの一回も、ここから読む)
        viewModelScope.launch { app.gamesChanged.collect { load(log.value.value?.year) } }
    }

    /** @param year null なら、ゲームのある一番新しい年 */
    fun load(year: Int?) {
        job?.cancel()
        job = log.load("一覧を読めなかった") { read(year) }
    }

    /** 閉じている月(ScoreLog.keyOf) */
    val collapsed = MutableStateFlow(emptySet<String>())

    fun toggle(key: String) = collapsed.update { if (key in it) it - key else it + key }

    private suspend fun read(requestedYear: Int?): ScoreLog =
        coroutineScope {
            // 公開 URL の共有は、スコアを全体公開している人にだけ出す
            val me = async { app.api.me() }
            val years = app.api.gameYears()
            val canShare = me.await().scoreVisibility == "public"
            val year = requestedYear?.takeIf { it in years } ?: years.firstOrNull()
            if (year == null) {
                ScoreLog(years, null, emptyList(), canShare)
            } else {
                val games = async { app.api.gamesOfYear(year) }
                val scores = async { app.api.gameScoresOfYear(year) }
                ScoreLog(years, year, monthsOf(games.await(), scores.await()), canShare)
            }
        }
}

@Composable
fun ScoreLogScreen() {
    val app = LocalApp.current
    val nav = LocalNav.current
    val model = viewModel { ScoreLogModel(app) }
    val log by model.log.collectAsStateWithLifecycle()
    val draft by app.drafts.state.collectAsStateWithLifecycle()
    val collapsed by model.collapsed.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val shareTitle = stringResource(R.string.score_log_share_title)
    // あとから入力の日付を選んでいる
    var pickingBackfill by rememberSaveable { mutableStateOf(false) }
    Page(
        title = stringResource(R.string.nav_score_log),
        onBack = null,
        actions = {
            IconButton(onClick = { pickingBackfill = true }) {
                Icon(
                    imageVector = Icons.Filled.DateRange,
                    contentDescription = stringResource(R.string.score_log_backfill),
                )
            }
            IconButton(onClick = { nav.go(Route.Trash) }) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.score_log_trash),
                )
            }
        },
        floatingActionButton = {
            // 入力の途中のゲームがあるうちは、上の知らせから続ける・捨てる
            if (draft.loaded && draft.draft == null) {
                ExtendedFloatingActionButton(onClick = { nav.go(Route.GameSetup()) }) { Text(stringResource(R.string.entry_open)) }
            }
        },
    ) { padding ->
        val value = log.value
        PullToRefreshBox(
            // 初めの読み込みは LoadStatus が出す
            isRefreshing = log.loading && value != null,
            onRefresh = { model.load(value?.year) },
            modifier = Modifier.padding(padding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                draft.draft?.let {
                    item(key = "draft") { DraftCard(it) }
                }
                if (value == null || log.failure != null) {
                    item { LoadStatus(log, onRetry = { model.load(value?.year) }) }
                }
                if (value != null) {
                    if (value.year == null) {
                        item { Text(stringResource(R.string.score_log_empty)) }
                    } else {
                        item { YearSwitcher(value.year, value.olderYear, value.newerYear, model::load) }
                    }
                    for (month in value.months) {
                        val key = value.keyOf(month)
                        val open = key !in collapsed
                        item(key = "month-${month.month}") {
                            MonthTitle(
                                month = month,
                                open = open,
                                onToggle = { model.toggle(key) },
                                onShare =
                                    if (value.canShare) {
                                        { context.shareText(scoreShareUrl(app.api.siteUrl, month.games.map { it.id }), shareTitle) }
                                    } else {
                                        null
                                    },
                            )
                        }
                        if (open) {
                            items(month.games, key = { it.id }) { game ->
                                GameCard(game, onClick = { nav.go(Route.ScoreSheet(game.id)) })
                            }
                        }
                    }
                }
            }
        }
    }
    if (pickingBackfill) {
        val today = app.clock().date
        DatePickDialog(
            selected = today,
            lastDate = today,
            confirmLabel = stringResource(R.string.score_log_backfill_next),
            onDismiss = { pickingBackfill = false },
            onPick = {
                pickingBackfill = false
                nav.go(Route.GameSetup(backfillDate = it))
            },
        )
    }
}

/**
 * 月の見出し。押すと、その月のゲームを畳む・開く。
 *
 * @param onShare その月のゲームの公開 URL を共有する。スコアを全体公開していなければ null
 */
@Composable
private fun MonthTitle(
    month: ScoreLog.Month,
    open: Boolean,
    onToggle: () -> Unit,
    onShare: (() -> Unit)?,
) {
    val name = stringArrayResource(R.array.months)[month.month - 1]
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier =
                Modifier
                    .weight(1f)
                    .clickable(
                        onClickLabel = stringResource(if (open) R.string.score_log_collapse else R.string.score_log_expand, name),
                        role = Role.Button,
                        onClick = onToggle,
                    ).padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = name,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = pluralStringResource(R.plurals.score_log_count, month.games.size, month.games.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (onShare != null) {
            IconButton(onClick = onShare) {
                Icon(
                    imageVector = Icons.Filled.Share,
                    contentDescription = stringResource(R.string.score_log_share, name),
                )
            }
        }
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
