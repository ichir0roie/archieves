package io.github.ichir0roie.archieves.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.METRIC_AVERAGE_POINT_SCORE
import io.github.ichir0roie.archieves.api.METRIC_AVERAGE_ROUND_SCORE
import io.github.ichir0roie.archieves.api.METRIC_TOTAL_SCORE
import io.github.ichir0roie.archieves.api.OrganizationSummary
import io.github.ichir0roie.archieves.api.RANKING_METRICS
import io.github.ichir0roie.archieves.api.RankingQuery
import io.github.ichir0roie.archieves.api.UserRanking
import io.github.ichir0roie.archieves.api.ranking
import io.github.ichir0roie.archieves.core.score.BOW_TYPES
import io.github.ichir0roie.archieves.core.score.DISTANCE_PRESETS_M
import io.github.ichir0roie.archieves.state.Loadable
import io.github.ichir0roie.archieves.ui.Field
import io.github.ichir0roie.archieves.ui.LoadStatus
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.LocalNav
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.Route
import io.github.ichir0roie.archieves.ui.ScreenModel
import io.github.ichir0roie.archieves.ui.entry.bowLabel
import io.github.ichir0roie.archieves.ui.oneDecimal
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToLong

enum class RankingPeriod {
    MONTH,
    YEAR,
    TOTAL,
}

/**
 * ランキングの絞り込み。null の欄では絞らない。
 *
 * @property matchId その試合のゲームだけを数える(試合の画面から来たとき)
 */
data class RankingFilter(
    val period: RankingPeriod = RankingPeriod.MONTH,
    val metric: String = METRIC_TOTAL_SCORE,
    val bowType: String? = null,
    val distanceM: Int? = null,
    val organization: OrganizationSummary? = null,
    val matchId: String? = null,
)

/** 月間は今月、年間は今年(どちらも手元の日付で決める)。全期間は期間を絞らない */
fun RankingFilter.query(today: LocalDate): RankingQuery {
    val (start, end) =
        when (period) {
            RankingPeriod.MONTH -> today.withDayOfMonth(1) to today.withDayOfMonth(today.lengthOfMonth())
            RankingPeriod.YEAR -> today.withDayOfYear(1) to today.withDayOfYear(today.lengthOfYear())
            RankingPeriod.TOTAL -> null to null
        }
    return RankingQuery(
        metric = metric,
        start = start?.toString(),
        end = end?.toString(),
        bowType = bowType,
        distanceM = distanceM,
        matchId = matchId,
        organizationId = organization?.id,
    )
}

/** 合計は整数、平均は小数。矢平均は 1 本の点なので、ラウンド平均より細かく出す */
fun formatRankingValue(
    metric: String,
    value: Double,
): String =
    when (metric) {
        METRIC_TOTAL_SCORE -> value.roundToLong().toString()
        METRIC_AVERAGE_POINT_SCORE -> String.format(Locale.ROOT, "%.2f", value)
        else -> oneDecimal(value)
    }

/**
 * 読めた順位。
 *
 * @property metric 読んだときの基準。基準を替えて読み直している間も、前の順位を前の単位で出す
 */
data class RankingResult(
    val metric: String,
    val rows: List<UserRanking>,
)

class RankingModel(
    app: AppContainer,
    matchId: String?,
) : ScreenModel(app) {
    val filter =
        MutableStateFlow(
            RankingFilter(
                // 試合は今月とは限らないので、期間は全期間にする
                period = if (matchId == null) RankingPeriod.MONTH else RankingPeriod.TOTAL,
                matchId = matchId,
            ),
        )
    val ranking = MutableStateFlow(Loadable<RankingResult>())
    val organizations = OrganizationSearch(viewModelScope, app)
    private var job: Job? = null

    init {
        load()
    }

    fun change(next: RankingFilter) {
        filter.value = next
        load()
    }

    fun load() {
        val current = filter.value
        job?.cancel()
        job =
            ranking.load("ランキングを読めなかった") {
                RankingResult(current.metric, app.api.ranking(current.query(LocalDate.parse(app.clock().date))))
            }
    }
}

/**
 * ランキング。公開している人を、選んだ基準の高い順に並べる。
 *
 * @param matchId 試合の画面から来たとき。その試合で絞って開く(外すと全体のランキングに戻る)
 */
@Composable
fun RankingScreen(matchId: String? = null) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val model = viewModel(key = "ranking-$matchId") { RankingModel(app, matchId) }
    val filter by model.filter.collectAsStateWithLifecycle()
    val ranking by model.ranking.collectAsStateWithLifecycle()
    val value = ranking.value
    Page(title = stringResource(R.string.nav_ranking)) { padding ->
        PullToRefreshBox(
            // 初めの読み込みは LoadStatus が出す
            isRefreshing = ranking.loading && value != null,
            onRefresh = model::load,
            modifier = Modifier.padding(padding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 16.dp),
            ) {
                item(key = "filters") {
                    RankingFilters(
                        filter = filter,
                        organizations = model.organizations,
                        onChange = model::change,
                    )
                }
                item(key = "note") {
                    Muted(
                        text =
                            stringResource(
                                if (filter.matchId == null) R.string.ranking_visibility_note else R.string.ranking_match_note,
                            ),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
                if (value == null || ranking.failure != null) {
                    item { LoadStatus(ranking, onRetry = model::load) }
                }
                if (value != null && value.rows.isEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.ranking_empty),
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                items(value?.rows.orEmpty(), key = { it.user.id }) { entry ->
                    RankingRow(
                        entry = entry,
                        metric = value?.metric ?: METRIC_TOTAL_SCORE,
                        // プロフィールを見せない人の行は、押せなくする
                        onOpen =
                            if (entry.user.profileVisible) {
                                { nav.go(Route.Profile(entry.user.id)) }
                            } else {
                                null
                            },
                    )
                    HorizontalDivider()
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RankingFilters(
    filter: RankingFilter,
    organizations: OrganizationSearch,
    onChange: (RankingFilter) -> Unit,
) {
    var pickingOrganization by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Field(label = stringResource(R.string.ranking_period)) {
            Segments(
                options =
                    listOf(
                        RankingPeriod.MONTH to stringResource(R.string.ranking_period_month),
                        RankingPeriod.YEAR to stringResource(R.string.ranking_period_year),
                        RankingPeriod.TOTAL to stringResource(R.string.ranking_period_total),
                    ),
                selected = filter.period,
                onSelect = { onChange(filter.copy(period = it)) },
            )
        }
        Field(label = stringResource(R.string.ranking_metric)) {
            Segments(
                options = RANKING_METRICS.map { it to stringResource(metricLabel(it)) },
                selected = filter.metric,
                onSelect = { onChange(filter.copy(metric = it)) },
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MenuChip(
                name = stringResource(R.string.ranking_bow_type),
                options = BOW_TYPES.map { it to bowLabel(it) },
                value = filter.bowType,
                onChange = { onChange(filter.copy(bowType = it)) },
            )
            MenuChip(
                name = stringResource(R.string.ranking_distance),
                options = DISTANCE_PRESETS_M.map { it to stringResource(R.string.ranking_distance_value, it) },
                value = filter.distanceM,
                onChange = { onChange(filter.copy(distanceM = it)) },
            )
            FilterChip(
                selected = filter.organization != null,
                onClick = { pickingOrganization = true },
                label = {
                    Text(
                        filter.organization?.let {
                            stringResource(R.string.ranking_filter_value, stringResource(R.string.ranking_organization), it.name)
                        } ?: stringResource(R.string.ranking_organization),
                    )
                },
            )
            filter.matchId?.let { matchId ->
                // 押すと絞り込みを外す
                InputChip(
                    selected = true,
                    onClick = { onChange(filter.copy(matchId = null)) },
                    label = { Text(stringResource(R.string.ranking_match_filter, matchId)) },
                    trailingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.ranking_match_clear),
                            modifier = Modifier.size(InputChipDefaults.IconSize),
                        )
                    },
                )
            }
        }
    }
    if (pickingOrganization) {
        OrganizationDialog(
            title = stringResource(R.string.ranking_organization),
            hint = stringResource(R.string.ranking_organization_hint),
            initial = filter.organization?.name.orEmpty(),
            search = organizations,
            onDismiss = { pickingOrganization = false },
            onPick = {
                pickingOrganization = false
                onChange(filter.copy(organization = it))
            },
            clearLabel = stringResource(R.string.ranking_all).takeIf { filter.organization != null },
            onClear = {
                pickingOrganization = false
                onChange(filter.copy(organization = null))
            },
        )
    }
}

private fun metricLabel(metric: String): Int =
    when (metric) {
        METRIC_AVERAGE_ROUND_SCORE -> R.string.ranking_metric_round
        METRIC_AVERAGE_POINT_SCORE -> R.string.ranking_metric_point
        else -> R.string.ranking_metric_total
    }

private fun valueText(metric: String): Int =
    when (metric) {
        METRIC_AVERAGE_ROUND_SCORE -> R.string.ranking_value_round
        METRIC_AVERAGE_POINT_SCORE -> R.string.ranking_value_point
        else -> R.string.ranking_value_total
    }

@Composable
private fun RankingRow(
    entry: UserRanking,
    metric: String,
    onOpen: (() -> Unit)?,
) {
    val rank: @Composable () -> Unit = {
        Text(
            text = entry.rank.toString(),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 32.dp),
        )
    }
    val figures: @Composable () -> Unit = {
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = stringResource(valueText(metric), formatRankingValue(metric, entry.value)),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = pluralStringResource(R.plurals.ranking_rounds, entry.roundCount, entry.roundCount),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
    if (onOpen == null) {
        ListItem(
            leadingContent = rank,
            trailingContent = figures,
        ) { Text(entry.user.name) }
    } else {
        ListItem(
            onClick = onOpen,
            leadingContent = rank,
            trailingContent = figures,
        ) { Text(entry.user.name) }
    }
}
