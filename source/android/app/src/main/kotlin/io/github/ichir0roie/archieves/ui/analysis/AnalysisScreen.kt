package io.github.ichir0roie.archieves.ui.analysis

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.EndScoreSummary
import io.github.ichir0roie.archieves.api.GameKindOptions
import io.github.ichir0roie.archieves.api.RoundScoreSummary
import io.github.ichir0roie.archieves.api.ScoreAnalysis
import io.github.ichir0roie.archieves.api.ScoreStatistics
import io.github.ichir0roie.archieves.api.StatisticsQuery
import io.github.ichir0roie.archieves.api.endScoreStatistics
import io.github.ichir0roie.archieves.api.endScores
import io.github.ichir0roie.archieves.api.gameKindOptions
import io.github.ichir0roie.archieves.api.pointScoreStatistics
import io.github.ichir0roie.archieves.api.roundScoreStatistics
import io.github.ichir0roie.archieves.api.roundScores
import io.github.ichir0roie.archieves.api.scoreAnalysis
import io.github.ichir0roie.archieves.state.Loadable
import io.github.ichir0roie.archieves.ui.Choices
import io.github.ichir0roie.archieves.ui.Field
import io.github.ichir0roie.archieves.ui.LoadStatus
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.ScreenModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * 統計の画面に出すもの。
 *
 * @property options 絞り込みに選べる種別の値
 */
data class Dashboard(
    val options: GameKindOptions,
    val roundStats: ScoreStatistics,
    val endStats: ScoreStatistics,
    val pointStats: ScoreStatistics,
    val rounds: List<RoundScoreSummary>,
    val ends: List<EndScoreSummary>,
    val analysis: ScoreAnalysis,
)

class AnalysisModel(
    app: AppContainer,
) : ScreenModel(app) {
    val filter = MutableStateFlow(AnalysisFilter())
    val axis = MutableStateFlow(TrendAxis.ROUND)
    val dashboard = MutableStateFlow(Loadable<Dashboard>())
    private var job: Job? = null

    init {
        // ゲームを足した・変えた・消したら読み直す(はじめの一回も、ここから読む)
        viewModelScope.launch { app.gamesChanged.collect { refresh() } }
    }

    /** 手元の今日。期間のプリセットの基準 */
    val today: LocalDate get() = LocalDate.parse(app.clock().date)

    /** 選べる種別の値から読み直す(ゲームが変わると、選べる値も変わる) */
    fun refresh() = load(options = null)

    fun change(next: AnalysisFilter) {
        if (next == filter.value) return
        filter.value = next
        load(options = dashboard.value.value?.options)
    }

    /** @param options 前に読んだ、選べる種別の値。null なら読み直す */
    private fun load(options: GameKindOptions?) {
        val query = filter.value.query(today)
        job?.cancel()
        job = dashboard.load("統計を読めなかった") { read(query, options) }
    }

    private suspend fun read(
        query: StatisticsQuery,
        options: GameKindOptions?,
    ): Dashboard =
        coroutineScope {
            val kinds = async { options ?: app.api.gameKindOptions() }
            val roundStats = async { app.api.roundScoreStatistics(query) }
            val endStats = async { app.api.endScoreStatistics(query) }
            val pointStats = async { app.api.pointScoreStatistics(query) }
            val rounds = async { app.api.roundScores(query) }
            val ends = async { app.api.endScores(query) }
            val analysis = async { app.api.scoreAnalysis(query) }
            Dashboard(
                options = kinds.await(),
                roundStats = roundStats.await(),
                endStats = endStats.await(),
                pointStats = pointStats.await(),
                rounds = rounds.await(),
                ends = ends.await(),
                analysis = analysis.await(),
            )
        }
}

@Composable
fun AnalysisScreen() {
    val app = LocalApp.current
    val model = viewModel { AnalysisModel(app) }
    val dashboard by model.dashboard.collectAsStateWithLifecycle()
    val filter by model.filter.collectAsStateWithLifecycle()
    val axis by model.axis.collectAsStateWithLifecycle()
    Page(
        title = stringResource(R.string.analysis_title),
        onBack = null,
    ) { padding ->
        val value = dashboard.value
        PullToRefreshBox(
            // 初めの読み込みは LoadStatus が出す
            isRefreshing = dashboard.loading && value != null,
            onRefresh = model::refresh,
            modifier = Modifier.padding(padding),
        ) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PeriodFilter(
                    filter = filter,
                    today = model.today,
                    onChange = model::change,
                )
                if (value != null) {
                    KindFilters(
                        options = value.options,
                        kinds = filter.kinds,
                        onChange = { model.change(filter.copy(kinds = it)) },
                    )
                }
                // 読めなかったときは、前の絞り込みの数を今の絞り込みのものに見せない
                if (value == null || dashboard.failure != null) {
                    LoadStatus(dashboard, onRetry = model::refresh)
                } else {
                    DashboardContent(
                        dashboard = value,
                        axis = axis,
                        onAxisChange = { model.axis.value = it },
                    )
                }
            }
        }
    }
}

@Composable
private fun DashboardContent(
    dashboard: Dashboard,
    axis: TrendAxis,
    onAxisChange: (TrendAxis) -> Unit,
) {
    if (dashboard.rounds.isEmpty()) {
        Panel { Text(stringResource(R.string.analysis_chart_empty)) }
        return
    }
    StatCard(stringResource(R.string.analysis_card_round), dashboard.roundStats)
    StatCard(stringResource(R.string.analysis_card_end), dashboard.endStats)
    StatCard(stringResource(R.string.analysis_card_point), dashboard.pointStats)

    val axisLabels =
        listOf(
            TrendAxis.ROUND to stringResource(R.string.analysis_axis_round),
            TrendAxis.END to stringResource(R.string.analysis_axis_end),
            TrendAxis.POINT to stringResource(R.string.analysis_axis_point),
        )
    val points = remember(axis, dashboard) { dailyTrend(axis, dashboard.rounds, dashboard.ends) }
    Panel {
        Field(stringResource(R.string.analysis_axis)) {
            Choices(
                options = axisLabels,
                selected = axis,
                onSelect = onAxisChange,
            )
        }
        if (points.isEmpty()) {
            Text(stringResource(R.string.analysis_chart_empty))
        } else {
            TrendChart(
                points = points,
                axisLabel = axisLabels.first { it.first == axis }.second,
            )
        }
    }
    AnalysisSections(dashboard.analysis)
}
