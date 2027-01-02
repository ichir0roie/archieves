package io.github.ichir0roie.archieves.ui.score

import androidx.lifecycle.viewModelScope
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.api.AiCommentStateRead
import io.github.ichir0roie.archieves.api.GameComments
import io.github.ichir0roie.archieves.api.GameSheetRead
import io.github.ichir0roie.archieves.api.aiCommentState
import io.github.ichir0roie.archieves.api.deleteAiComment
import io.github.ichir0roie.archieves.api.deleteGame
import io.github.ichir0roie.archieves.api.gameComments
import io.github.ichir0roie.archieves.api.gameSheet
import io.github.ichir0roie.archieves.api.requestAiComment
import io.github.ichir0roie.archieves.api.saveEndComment
import io.github.ichir0roie.archieves.api.saveGameComment
import io.github.ichir0roie.archieves.api.saveRoundComment
import io.github.ichir0roie.archieves.state.Attempt
import io.github.ichir0roie.archieves.state.LoadFailure
import io.github.ichir0roie.archieves.state.Loadable
import io.github.ichir0roie.archieves.ui.ScreenModel
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** コメントを付ける場所 */
sealed interface CommentPlace {
    /** 同じ場所への書き込みを順に流すためのキー */
    val key: String

    data class Game(
        val gameId: Int,
    ) : CommentPlace {
        override val key: String get() = "game"
    }

    data class Round(
        val roundId: Int,
    ) : CommentPlace {
        override val key: String get() = "round:$roundId"
    }

    data class End(
        val endId: Int,
    ) : CommentPlace {
        override val key: String get() = "end:$endId"
    }
}

/** 画面に出すコメントの文。ラウンド・エンドは id ごと */
data class CommentTexts(
    val game: String? = null,
    val rounds: Map<Int, String> = emptyMap(),
    val ends: Map<Int, String> = emptyMap(),
) {
    fun at(place: CommentPlace): String? =
        when (place) {
            is CommentPlace.Game -> game
            is CommentPlace.Round -> rounds[place.roundId]
            is CommentPlace.End -> ends[place.endId]
        }

    /** @param body null は消す */
    fun with(
        place: CommentPlace,
        body: String?,
    ): CommentTexts =
        when (place) {
            is CommentPlace.Game -> copy(game = body)
            is CommentPlace.Round -> copy(rounds = rounds.withBody(place.roundId, body))
            is CommentPlace.End -> copy(ends = ends.withBody(place.endId, body))
        }
}

private fun Map<Int, String>.withBody(
    id: Int,
    body: String?,
): Map<Int, String> = if (body == null) this - id else this + (id to body)

fun GameSheetRead.commentTexts(): CommentTexts =
    CommentTexts(
        game = comment,
        rounds = rounds.mapNotNull { round -> round.comment?.let { round.id to it } }.toMap(),
        ends = rounds.flatMap { it.ends }.mapNotNull { end -> end.comment?.let { end.id to it } }.toMap(),
    )

private fun GameComments.texts(): CommentTexts =
    CommentTexts(
        game = game?.body,
        rounds = rounds.associate { it.roundId to it.body },
        ends = ends.associate { it.endId to it.body },
    )

/**
 * API に書けなかったコメント。
 *
 * @property title 場所の名前(「ラウンド 1 エンド 2」など)
 * @property body 書こうとした文。null は消そうとした
 */
data class FailedComment(
    val place: CommentPlace,
    val title: String,
    val body: String?,
)

fun isWritingAiComment(state: AiCommentStateRead?): Boolean = state?.status == "pending" || state?.status == "running"

private const val AI_POLL_INTERVAL_MS = 5_000L

/** 保存したゲームの点数表。コメントを書き、AI コメントを頼み、ゲームを消す */
class ScoreSheetModel(
    app: AppContainer,
    private val gameId: Int,
) : ScreenModel(app) {
    val sheet = MutableStateFlow(Loadable<GameSheetRead>())

    /** コメントは押した時点で画面に出す(API には裏で書く)ので、読んだものとは別に持つ。読み直したら読んだものに戻す */
    val comments = MutableStateFlow(CommentTexts())

    /** 書けなかったコメント。書き直せるまで画面に残す。キーは CommentPlace.key */
    val failedComments = MutableStateFlow<Map<String, FailedComment>>(emptyMap())

    /** AI コメントの進み具合。読めていなければ null */
    val aiState = MutableStateFlow<AiCommentStateRead?>(null)

    /** 画面での操作(コメント・編集・削除)の失敗。読み込みの失敗は sheet に入る */
    val actionFailure = MutableStateFlow<LoadFailure?>(null)

    /** 編集の用意・削除の最中。ボタンを押せなくする */
    val working = MutableStateFlow(false)

    // コメントの書き込みは置き場所ごとに順に流す。続けて書き換えたときに、古い書き込みが後から着いて
    // 新しい文を上書きしないように。書けたら true になる
    private val writes = mutableMapOf<String, Deferred<Boolean>>()
    private var loadJob: Job? = null
    private var pollJob: Job? = null

    // ゲームを消して一覧へ戻るまでの間。画面に戻っても読み直さない(消したゲームを読みに行く)
    private var deleted = false

    /** 画面を開いたとき・戻ったときに読む。終了から来る途中で裏に回したときは、古いまま戻るので読み直す */
    fun reload() {
        if (deleted) return
        actionFailure.value = null
        readSheet()
        watchAiComment()
    }

    /** 裏に回っている間は、AI コメントの進み具合を読まない。戻ったときに reload で読み直す */
    fun pause() {
        pollJob?.cancel()
    }

    private fun readSheet() {
        loadJob?.cancel()
        sheet.update { it.copy(loading = true, failure = null) }
        loadJob =
            viewModelScope.launch {
                // 裏で書いているコメントが API に届いてから読む。でないと押したばかりのコメントが古い文に戻る
                writes.values.toList().awaitAll()
                when (val result = app.calls.attempt("スコアを読めなかった") { app.api.gameSheet(gameId) }) {
                    is Attempt.Done -> {
                        sheet.value = Loadable(result.value)
                        comments.value = result.value.commentTexts()
                    }
                    is Attempt.Failed -> sheet.update { it.copy(loading = false, failure = result.failure) }
                }
            }
    }

    /** 書いている間は読み直しを続け、書き終わったら点数表を読み直す。読めなくても画面は使えるので、次の回に任せる */
    private fun watchAiComment() {
        pollJob?.cancel()
        pollJob =
            viewModelScope.launch {
                while (true) {
                    val wasWriting = isWritingAiComment(aiState.value)
                    val next = app.calls.attempt("AI コメントの進み具合を読めなかった") { app.api.aiCommentState(gameId) }
                    if (next is Attempt.Done) aiState.value = next.value
                    if (wasWriting && aiState.value?.status == "done") readSheet()
                    if (!isWritingAiComment(aiState.value)) break
                    delay(AI_POLL_INTERVAL_MS)
                }
            }
    }

    /**
     * コメントを、押した時点で画面に出し、API へは裏で書く(書き終わるまで待たせない)。空の文は消す。
     *
     * @param title 書けなかったときに出す、場所の名前
     */
    fun saveComment(
        place: CommentPlace,
        title: String,
        text: String,
    ) {
        val next = text.trim().ifEmpty { null }
        if (next != comments.value.at(place)) write(place, title, next)
    }

    fun retry(failed: FailedComment) = write(failed.place, failed.title, failed.body)

    fun discardFailed(key: String) {
        actionFailure.value = null
        writes.remove(key)
        failedComments.update { it - key }
    }

    /** 書けなかったときは、画面のコメントを書けている所に戻し、書けなかった文を「もう一度保存」と一緒に残す */
    private fun write(
        place: CommentPlace,
        title: String,
        body: String?,
    ) {
        val key = place.key
        actionFailure.value = null
        failedComments.update { it - key }
        comments.update { it.with(place, body) }
        val previous = writes[key]
        lateinit var queued: Deferred<Boolean>
        // 画面を閉じても書き終える。queued を入れる前に中身が走らないよう、あとから始める
        queued =
            app.scope.async(start = CoroutineStart.LAZY) {
                previous?.await()
                when (val result = app.calls.attempt("コメントを保存できなかった") { send(place, body) }) {
                    is Attempt.Done -> true
                    is Attempt.Failed -> {
                        // 同じ場所に続けて書いていれば、その文で置き換わるので、こちらの失敗は知らせない
                        if (writes[key] === queued) showFailed(FailedComment(place, title, body), result.failure, queued)
                        false
                    }
                }
            }
        writes[key] = queued
        queued.start()
    }

    private suspend fun showFailed(
        failed: FailedComment,
        failure: LoadFailure,
        queued: Deferred<Boolean>,
    ) {
        val key = failed.place.key
        actionFailure.value = failure
        failedComments.update { it + (key to failed) }
        // 読み直せなくても、書けなかった文は出ている
        val saved = app.calls.attempt("コメントを読み直せなかった") { app.api.gameComments(gameId) }
        if (saved is Attempt.Done && writes[key] === queued) {
            comments.update { it.with(failed.place, saved.value.texts().at(failed.place)) }
        }
    }

    private suspend fun send(
        place: CommentPlace,
        body: String?,
    ) = when (place) {
        is CommentPlace.Game -> app.api.saveGameComment(place.gameId, body)
        is CommentPlace.Round -> app.api.saveRoundComment(place.roundId, body)
        is CommentPlace.End -> app.api.saveEndComment(place.endId, body)
    }

    /**
     * 裏で書いているコメントが API に届くのを待つ。編集の前に待たないと、編集の保存でそのコメントを消してしまう。
     *
     * @return 全部書けた
     */
    suspend fun commentsWritten(): Boolean = writes.values.toList().awaitAll().all { it }

    /**
     * 入力の画面で編集する用意をする。API から丸ごと読んで、手元の記録を作り直す。
     *
     * @param photoReview 写真を見ての補正として、最初のエンドから開く
     * @return 入力の画面を開ける
     */
    suspend fun startEditing(photoReview: Boolean): Boolean =
        act {
            app.drafts.startEditing(gameId, photoReview)
        }

    fun requestAiComment() {
        viewModelScope.launch {
            actionFailure.value = null
            when (val result = app.calls.attempt("AI コメントを頼めなかった") { app.api.requestAiComment(gameId) }) {
                is Attempt.Done -> {
                    aiState.value = result.value
                    watchAiComment()
                }
                is Attempt.Failed -> actionFailure.value = result.failure
            }
        }
    }

    fun deleteAiComment() {
        viewModelScope.launch {
            if (act { app.calls.attempt("AI コメントを消せなかった") { app.api.deleteAiComment(gameId) } }) reload()
        }
    }

    /** @return 消せた。画面を閉じる */
    suspend fun deleteGame(): Boolean {
        val done = act { app.calls.attempt("ゲームを消せなかった") { app.api.deleteGame(gameId) } }
        if (done) {
            deleted = true
            loadJob?.cancel()
            pollJob?.cancel()
            // 消したゲームを「入力中のゲームを続ける」に残さない
            app.drafts.forgetGame(gameId)
            app.notifyGamesChanged()
        }
        return done
    }

    private suspend fun act(call: suspend () -> Attempt<Unit>): Boolean {
        actionFailure.value = null
        working.value = true
        try {
            return when (val result = call()) {
                is Attempt.Done -> true
                is Attempt.Failed -> {
                    actionFailure.value = result.failure
                    false
                }
            }
        } finally {
            working.value = false
        }
    }
}
