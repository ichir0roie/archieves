package io.github.ichir0roie.archieves.ui.score

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.GameSheetRead
import io.github.ichir0roie.archieves.core.score.GameConditions
import io.github.ichir0roie.archieves.core.score.MAX_RING_SCORE
import io.github.ichir0roie.archieves.core.score.MISS_SCORE
import io.github.ichir0roie.archieves.core.score.X_SCORE
import io.github.ichir0roie.archieves.core.score.scoreToInt
import io.github.ichir0roie.archieves.ui.ConfirmDialog
import io.github.ichir0roie.archieves.ui.ErrorText
import io.github.ichir0roie.archieves.ui.LoadStatus
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.LocalNav
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.Route
import io.github.ichir0roie.archieves.ui.entry.conditionsText
import io.github.ichir0roie.archieves.ui.formatDate
import io.github.ichir0roie.archieves.ui.message
import io.github.ichir0roie.archieves.ui.photo.PhotoUploadStatus
import io.github.ichir0roie.archieves.ui.photo.hasPhotosToSend
import io.github.ichir0roie.archieves.ui.photo.rememberEndPhotos
import kotlinx.coroutines.launch

/** 編集へ進む前の確かめ */
private enum class EditAsk {
    /** 入力の途中の、保存していない記録を捨てる */
    DISCARD_DRAFT,

    /** 書けなかったコメントを捨てる */
    DISCARD_COMMENTS,
}

/** 右上のメニューから選んだ削除の確かめ */
private enum class DeleteAsk {
    GAME,
    AI_COMMENT,
}

/** 保存したゲームの点数表。コメントを書き、入力の画面へ戻って直し、AI コメントを頼み、ゲームを消す */
@Composable
fun ScoreSheetScreen(gameId: Int) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val model = viewModel { ScoreSheetModel(app, gameId) }
    val loadable by model.sheet.collectAsStateWithLifecycle()
    val comments by model.comments.collectAsStateWithLifecycle()
    val failedComments by model.failedComments.collectAsStateWithLifecycle()
    val aiState by model.aiState.collectAsStateWithLifecycle()
    val actionFailure by model.actionFailure.collectAsStateWithLifecycle()
    val working by model.working.collectAsStateWithLifecycle()
    val draft by app.drafts.state.collectAsStateWithLifecycle()
    var editAsk by remember { mutableStateOf<Pair<EditAsk, Boolean>?>(null) }
    var deleteAsk by rememberSaveable { mutableStateOf<DeleteAsk?>(null) }

    // 開いたとき・編集や裏から戻ったときに読む
    LifecycleResumeEffect(model) {
        model.reload()
        onPauseOrDispose { model.pause() }
    }

    fun edit(
        photoReview: Boolean,
        draftChecked: Boolean = false,
        commentsChecked: Boolean = false,
    ) {
        if (!draftChecked && draft.draft?.dirty == true) {
            editAsk = EditAsk.DISCARD_DRAFT to photoReview
            return
        }
        scope.launch {
            // 画面を移ると、書けなかったコメントの文は消える
            if (!commentsChecked && !model.commentsWritten()) {
                editAsk = EditAsk.DISCARD_COMMENTS to photoReview
                return@launch
            }
            if (model.startEditing(photoReview)) nav.go(Route.ScoreEntry)
        }
    }

    val sheet = loadable.value
    val gameTitle = stringResource(R.string.score_sheet_game_title)
    // 写真モードで撮ったゲームなら、エンドの的の後ろに補正した写真を敷く
    val endPhoto = rememberEndPhotos(sheet?.id?.takeIf { sheet.rounds.any { round -> round.ends.any { it.hasPhoto } } })
    val sendingPhotos = hasPhotosToSend()
    Page(
        title = stringResource(R.string.score_sheet),
        actions = {
            if (sheet != null) {
                IconButton(
                    onClick = { edit(photoReview = false) },
                    enabled = !working,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = stringResource(R.string.score_sheet_edit),
                    )
                }
                SheetMenu(
                    hasAiComment = sheet.aiComment != null,
                    enabled = !working,
                    onAsk = { deleteAsk = it },
                )
            }
        },
    ) { padding ->
        PullToRefreshBox(
            // 初めの読み込みは LoadStatus が出す
            isRefreshing = loadable.loading && sheet != null,
            onRefresh = model::reload,
            modifier = Modifier.padding(padding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (sheet == null || loadable.failure != null) {
                    item { LoadStatus(loadable, onRetry = model::reload) }
                }
                // 終了したばかりのゲームの写真を送っている間、残りの数を出す
                if (sendingPhotos) item { PhotoUploadStatus() }
                actionFailure?.let { failure ->
                    item {
                        ErrorText(
                            text = stringResource(R.string.score_sheet_action_failed, stringResource(failure.message)),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                }
                items(failedComments.entries.toList(), key = { "failed-${it.key}" }) { (key, failed) ->
                    FailedCommentPanel(
                        failed = failed,
                        onDiscard = { model.discardFailed(key) },
                        onRetry = { model.retry(failed) },
                    )
                }
                if (sheet == null) return@LazyColumn
                sheet.matchId?.let { matchId ->
                    item {
                        TextButton(onClick = { nav.go(Route.Match(matchId)) }) { Text(stringResource(R.string.score_sheet_match_result)) }
                    }
                }
                item {
                    GameSummary(
                        sheet = sheet,
                        title = gameTitle,
                        comment = comments.game,
                        onSaveComment = { body -> model.saveComment(CommentPlace.Game(sheet.id), gameTitle, body) },
                    )
                }
                val points = sheet.rounds.flatMap { round -> round.ends.flatMap { it.points } }
                if (points.any { hasPosition(it.x, it.y) }) {
                    item {
                        Panel {
                            ArrowMap(
                                points = points.map { it.x to it.y },
                                modifier = Modifier.widthIn(max = 420.dp).align(Alignment.CenterHorizontally),
                            )
                        }
                    }
                }
                if (sheet.rounds.isEmpty()) {
                    item { Muted(stringResource(R.string.score_sheet_no_scores)) }
                }
                items(sheet.rounds, key = { it.id }) { round ->
                    val roundTitle = stringResource(R.string.score_sheet_round, round.number)
                    val endTitles = round.ends.associate { it.id to stringResource(R.string.score_sheet_round_end, round.number, it.number) }
                    RoundScoreSheet(
                        round = round,
                        roundComment = comments.rounds[round.id],
                        endComment = { comments.ends[it] },
                        onSaveRoundComment = { body -> model.saveComment(CommentPlace.Round(round.id), roundTitle, body) },
                        onSaveEndComment = { endId, body -> model.saveComment(CommentPlace.End(endId), endTitles.getValue(endId), body) },
                        endPhoto = endPhoto,
                    )
                }
                // 写真モードで撮ったゲーム。写真を見ての補正と、元の写真の一覧へ行ける
                if (sheet.rounds.any { round -> round.ends.any { it.hasPhoto } }) {
                    item {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            OutlinedButton(
                                onClick = { edit(photoReview = true) },
                                enabled = !working,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.score_sheet_review_photos)) }
                            TextButton(onClick = { nav.go(Route.GamePhotos(sheet.id)) }) { Text(stringResource(R.string.score_sheet_photos)) }
                        }
                    }
                }
                item {
                    AiCommentPanel(
                        aiComment = sheet.aiComment,
                        state = aiState,
                        onRequest = model::requestAiComment,
                    )
                }
            }
        }
    }

    editAsk?.let { (ask, photoReview) ->
        ConfirmDialog(
            message =
                stringResource(
                    when (ask) {
                        EditAsk.DISCARD_DRAFT -> R.string.score_sheet_discard_unsaved
                        EditAsk.DISCARD_COMMENTS -> R.string.score_sheet_failed_comment_discard_confirm
                    },
                ),
            confirmLabel = stringResource(R.string.score_sheet_discard_unsaved_confirm),
            onConfirm = {
                editAsk = null
                edit(
                    photoReview = photoReview,
                    draftChecked = true,
                    commentsChecked = ask == EditAsk.DISCARD_COMMENTS,
                )
            },
            onDismiss = { editAsk = null },
        )
    }
    when (deleteAsk) {
        DeleteAsk.GAME ->
            ConfirmDialog(
                title = stringResource(R.string.score_sheet_delete_title),
                message = stringResource(R.string.score_sheet_delete_confirm),
                confirmLabel = stringResource(R.string.delete),
                onConfirm = {
                    deleteAsk = null
                    scope.launch { if (model.deleteGame()) nav.back() }
                },
                onDismiss = { deleteAsk = null },
            )
        DeleteAsk.AI_COMMENT ->
            ConfirmDialog(
                title = stringResource(R.string.ai_comment_delete),
                message = stringResource(R.string.ai_comment_delete_confirm),
                confirmLabel = stringResource(R.string.delete),
                onConfirm = {
                    deleteAsk = null
                    model.deleteAiComment()
                },
                onDismiss = { deleteAsk = null },
            )
        null -> Unit
    }
}

@Composable
private fun SheetMenu(
    hasAiComment: Boolean,
    enabled: Boolean,
    onAsk: (DeleteAsk) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    IconButton(
        onClick = { open = true },
        enabled = enabled,
    ) {
        Icon(
            imageVector = Icons.Filled.MoreVert,
            contentDescription = stringResource(R.string.score_sheet_menu),
        )
    }
    DropdownMenu(
        expanded = open,
        onDismissRequest = { open = false },
    ) {
        if (hasAiComment) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.ai_comment_delete)) },
                onClick = {
                    open = false
                    onAsk(DeleteAsk.AI_COMMENT)
                },
            )
        }
        DropdownMenuItem(
            text = { Text(stringResource(R.string.score_sheet_delete_game)) },
            onClick = {
                open = false
                onAsk(DeleteAsk.GAME)
            },
        )
    }
}

/** 書けなかったコメント。書き直せるまで画面に残す */
@Composable
private fun FailedCommentPanel(
    failed: FailedComment,
    onDiscard: () -> Unit,
    onRetry: () -> Unit,
) {
    Panel(Modifier.semantics { liveRegion = LiveRegionMode.Assertive }) {
        Text(
            text = stringResource(R.string.score_sheet_failed_comment, failed.title),
            fontWeight = FontWeight.Bold,
        )
        Text(failed.body ?: stringResource(R.string.score_sheet_failed_comment_deleting))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        ) {
            TextButton(onClick = onDiscard) { Text(stringResource(R.string.score_sheet_failed_comment_discard)) }
            Button(onClick = onRetry) { Text(stringResource(R.string.score_sheet_failed_comment_retry)) }
        }
    }
}

/** ゲーム全体の合計点・X・10・M の本数、場所と天気、ゲームのコメント */
@Composable
private fun GameSummary(
    sheet: GameSheetRead,
    title: String,
    comment: String?,
    onSaveComment: (String) -> Unit,
) {
    val scores = sheet.rounds.flatMap { round -> round.ends.flatMap { end -> end.points.map { it.score } } }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Muted(
                text = stringResource(R.string.score_sheet_date_id, formatDate(sheet.recordedAt), sheet.id),
                modifier = Modifier.weight(1f),
            )
            CommentButton(
                title = title,
                body = comment,
                onSave = onSaveComment,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
        ) {
            Figure(
                label = stringResource(R.string.score_sheet_game_total),
                value = scores.sumOf(::scoreToInt),
                large = true,
                modifier = Modifier.weight(2f),
            )
            Figure(stringResource(R.string.score_sheet_count_x), scores.count { it == X_SCORE }, Modifier.weight(1f))
            Figure(stringResource(R.string.score_sheet_count_ten), scores.count { it == MAX_RING_SCORE }, Modifier.weight(1f))
            Figure(stringResource(R.string.score_sheet_count_miss), scores.count { it == MISS_SCORE }, Modifier.weight(1f))
        }
        conditionsText(
            place = sheet.place,
            conditions = GameConditions(sheet.venue, sheet.weather, sheet.windSpeed, sheet.windDirection),
        )?.let { Muted(it) }
        comment?.let { Text(it) }
    }
}

@Composable
private fun Figure(
    label: String,
    value: Int,
    modifier: Modifier = Modifier,
    large: Boolean = false,
) {
    Column(modifier) {
        Muted(label)
        Text(
            text = value.toString(),
            style = if (large) MaterialTheme.typography.displaySmall else MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
    }
}
