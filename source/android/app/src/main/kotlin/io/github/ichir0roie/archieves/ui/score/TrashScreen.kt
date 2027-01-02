package io.github.ichir0roie.archieves.ui.score

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.GameRead
import io.github.ichir0roie.archieves.api.deletedGames
import io.github.ichir0roie.archieves.api.restoreGame
import io.github.ichir0roie.archieves.state.Attempt
import io.github.ichir0roie.archieves.state.LoadFailure
import io.github.ichir0roie.archieves.state.Loadable
import io.github.ichir0roie.archieves.ui.ErrorText
import io.github.ichir0roie.archieves.ui.LoadMoreButton
import io.github.ichir0roie.archieves.ui.LoadStatus
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.PagedLoader
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.ScreenModel
import io.github.ichir0roie.archieves.ui.formatDate
import io.github.ichir0roie.archieves.ui.message
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** 削除したゲームの一覧。戻したゲームは一覧から外し、スコアの一覧に出る */
class TrashModel(
    app: AppContainer,
) : ScreenModel(app) {
    val games =
        PagedLoader(
            scope = viewModelScope,
            calls = app.calls,
            what = "ゴミ箱を読めなかった",
            idOf = GameRead::id,
        ) { skip, limit -> app.api.deletedGames(skip, limit) }

    /** 戻している最中のゲーム。ほかの「戻す」も押せなくする */
    val restoringId = MutableStateFlow<Int?>(null)
    val restoreFailure = MutableStateFlow<LoadFailure?>(null)

    init {
        games.reload()
    }

    fun restore(gameId: Int) {
        if (restoringId.value != null) return
        restoreFailure.value = null
        restoringId.value = gameId
        viewModelScope.launch {
            when (val result = app.calls.attempt("ゲームを戻せなかった") { app.api.restoreGame(gameId) }) {
                is Attempt.Done -> {
                    games.remove(gameId)
                    app.notifyGamesChanged()
                }
                is Attempt.Failed -> restoreFailure.value = result.failure
            }
            restoringId.value = null
        }
    }
}

@Composable
fun TrashScreen() {
    val app = LocalApp.current
    val model = viewModel { TrashModel(app) }
    val paged by model.games.state.collectAsStateWithLifecycle()
    val restoringId by model.restoringId.collectAsStateWithLifecycle()
    val restoreFailure by model.restoreFailure.collectAsStateWithLifecycle()
    val games = paged.items
    Page(title = stringResource(R.string.trash_title)) { padding ->
        PullToRefreshBox(
            // 初めの読み込みは LoadStatus が出す
            isRefreshing = paged.loading && games != null,
            onRefresh = model.games::reload,
            modifier = Modifier.padding(padding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (games == null || paged.failure != null) {
                    item {
                        LoadStatus(
                            loadable = Loadable(games, paged.loading && games == null, paged.failure),
                            onRetry = model.games::reload,
                        )
                    }
                }
                restoreFailure?.let { failure ->
                    item {
                        ErrorText(
                            text = stringResource(R.string.trash_restore_failed, stringResource(failure.message)),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                }
                if (games != null && games.isEmpty() && !paged.hasMore && paged.failure == null) {
                    item { Muted(stringResource(R.string.trash_empty)) }
                }
                items(games.orEmpty(), key = { it.id }) { game ->
                    DeletedGame(
                        game = game,
                        enabled = restoringId == null,
                        onRestore = { model.restore(game.id) },
                    )
                }
                if (paged.hasMore) {
                    item {
                        LoadMoreButton(
                            loading = paged.loading,
                            onClick = model.games::loadMore,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DeletedGame(
    game: GameRead,
    enabled: Boolean,
    onRestore: () -> Unit,
) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = formatDate(game.recordedAt),
                    fontWeight = FontWeight.Bold,
                )
                Muted(stringResource(R.string.trash_game_id, game.id))
                game.deletedAt?.let { Muted(stringResource(R.string.trash_deleted_at, formatDate(it))) }
            }
            OutlinedButton(
                onClick = onRestore,
                enabled = enabled,
            ) { Text(stringResource(R.string.trash_restore)) }
        }
    }
}
