package io.github.ichir0roie.archieves.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.RoundSheetRead
import io.github.ichir0roie.archieves.api.SharedGameRead
import io.github.ichir0roie.archieves.api.sharedScores
import io.github.ichir0roie.archieves.core.score.MAX_RING_SCORE
import io.github.ichir0roie.archieves.core.score.MISS_SCORE
import io.github.ichir0roie.archieves.core.score.X_SCORE
import io.github.ichir0roie.archieves.core.score.scoreToInt
import io.github.ichir0roie.archieves.core.score.scoreToLabel
import io.github.ichir0roie.archieves.state.Loadable
import io.github.ichir0roie.archieves.ui.LoadStatus
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.LocalNav
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.ScreenModel
import io.github.ichir0roie.archieves.ui.entry.bowLabel
import io.github.ichir0roie.archieves.ui.formatDate
import io.github.ichir0roie.archieves.ui.score.ArrowMap
import io.github.ichir0roie.archieves.ui.score.RoundScoreSheet
import io.github.ichir0roie.archieves.ui.score.hasPosition
import kotlinx.coroutines.flow.MutableStateFlow

class SharedScoreModel(
    app: AppContainer,
    private val gameIds: List<Int>,
) : ScreenModel(app) {
    val games = MutableStateFlow(Loadable<List<SharedGameRead>>())

    init {
        load()
    }

    fun load() {
        games.load("公開のスコアを読めなかった") { app.api.sharedScores(gameIds) }
    }
}

/**
 * ほかの人も見られる、読むだけのスコア。ゲームごとに、合計・点数表・的中の図・コメントを並べる。
 * 見せるかどうかは API が持ち主のスコアの公開範囲で決め、見せないゲームは返ってこない。
 *
 * @param gameIds 出すゲーム。空では呼ばない(API が受け付けない)
 */
@Composable
fun SharedScoreScreen(gameIds: List<Int>) {
    val app = LocalApp.current
    val onBack = LocalNav.current::back
    val model = viewModel(key = "shared-scores-${gameIds.joinToString(",")}") { SharedScoreModel(app, gameIds) }
    val games by model.games.collectAsStateWithLifecycle()
    val value = games.value
    Page(
        title = stringResource(R.string.profile_shared_title),
        onBack = onBack,
    ) { padding ->
        PullToRefreshBox(
            // 初めの読み込みは LoadStatus が出す
            isRefreshing = games.loading && value != null,
            onRefresh = model::load,
            modifier = Modifier.padding(padding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (value == null || games.failure != null) {
                    item { LoadStatus(games, onRetry = model::load) }
                }
                if (value != null) {
                    item(key = "count") {
                        if (value.isEmpty()) {
                            Text(stringResource(R.string.profile_shared_empty))
                        } else {
                            Muted(pluralStringResource(R.plurals.profile_shared_count, value.size, value.size))
                        }
                    }
                    items(value, key = { it.id }) { SharedGame(it) }
                }
            }
        }
    }
}

private val TARGET_SIZE = Regex("""^\d+cm$""")

/** 的の大きさ。取り込んだ記録の的は "unknown" で大きさが分からないので出さない */
private fun targetSize(round: RoundSheetRead): String? = round.targetType.takeIf(TARGET_SIZE::matches)

/** 距離と的はラウンドごとに持つので、ゲームの欄にはラウンドで違う値を順に並べる */
private fun distinctValues(values: List<String?>): String? = values.filterNotNull().distinct().takeIf { it.isNotEmpty() }?.joinToString("・")

/** 一ゲーム。見出し(日付・持ち主)、合計と X・10・M、距離・的の大きさ・弓の種類、コメント、ラウンドごとの点数表と的中の図 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SharedGame(game: SharedGameRead) {
    val scores = game.rounds.flatMap { round -> round.ends.flatMap { end -> end.points.map { it.score } } }
    val endComments = game.rounds.flatMap { it.ends }.associate { it.id to it.comment }
    val details =
        listOfNotNull(
            distinctValues(game.rounds.map { stringResource(R.string.ranking_distance_value, it.distanceM) })
                ?.let { R.string.profile_shared_distance to it },
            distinctValues(game.rounds.map(::targetSize))?.let { R.string.profile_shared_target_size to it },
            game.bowType?.let { R.string.profile_shared_bow_type to bowLabel(it) },
        )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                text = formatDate(game.recordedAt),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            Muted(game.ownerName)
        }
        Panel {
            Row(Modifier.fillMaxWidth()) {
                Figure(stringResource(R.string.score_sheet_game_total), scores.sumOf(::scoreToInt))
                for (label in listOf(X_SCORE, MAX_RING_SCORE, MISS_SCORE).map(::scoreToLabel)) {
                    Figure(label, scores.count { scoreToLabel(it) == label })
                }
            }
            if (details.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    for ((label, value) in details) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Muted(stringResource(label))
                            Text(
                                text = value,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
            game.comment?.let { Text(it) }
        }
        if (game.rounds.isEmpty()) {
            Muted(stringResource(R.string.profile_shared_no_scores))
        }
        for (round in game.rounds) {
            RoundScoreSheet(
                round = round,
                roundComment = round.comment,
                endComment = { endComments[it] },
            )
            val points = round.ends.flatMap { it.points }
            if (points.any { hasPosition(it.x, it.y) }) {
                Panel {
                    ArrowMap(
                        points = points.map { it.x to it.y },
                        modifier = Modifier.widthIn(max = 420.dp).align(Alignment.CenterHorizontally),
                    )
                }
            }
        }
    }
}

@Composable
private fun RowScope.Figure(
    label: String,
    value: Int,
) {
    Column(Modifier.weight(1f)) {
        Muted(label)
        Text(
            text = value.toString(),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
    }
}
