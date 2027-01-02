package io.github.ichir0roie.archieves.state

import io.github.ichir0roie.archieves.api.ArchievesApi
import io.github.ichir0roie.archieves.api.deleteGame
import io.github.ichir0roie.archieves.api.gameSheet
import io.github.ichir0roie.archieves.api.saveGameSheet
import io.github.ichir0roie.archieves.api.toSheet
import io.github.ichir0roie.archieves.api.toWrite
import io.github.ichir0roie.archieves.core.score.CommentTarget
import io.github.ichir0roie.archieves.core.score.EndPosition
import io.github.ichir0roie.archieves.core.score.MatchStart
import io.github.ichir0roie.archieves.core.score.RoundSetup
import io.github.ichir0roie.archieves.core.score.ScoreDraft
import io.github.ichir0roie.archieves.core.score.Sheet
import io.github.ichir0roie.archieves.core.score.ShotTime
import io.github.ichir0roie.archieves.data.LocalStore
import io.github.ichir0roie.archieves.data.START_SETUP
import io.github.ichir0roie.archieves.data.StartSetup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.ZoneId

/**
 * 手元の記録を、そのままでは保存できない。CHANGED は、読んだあとにほかの画面・端末でゲームが変わった。
 * GONE は、ゲームが消されている(ゴミ箱の中も)。入力の画面が、どうするかを尋ねる
 */
enum class ConflictKind {
    CHANGED,
    GONE,
}

/** ほかの画面・端末で変わった・消えたゲームを、どうするか */
enum class ConflictChoice {
    /** 手元の記録で上書きする */
    OVERWRITE,

    /** 別のゲームとして保存する */
    SAVE_AS_NEW,

    /** 手元を捨てて読み直す */
    RELOAD,

    /** 手元を捨てて閉じる */
    DISCARD,
}

/**
 * @property loaded 端末から読み終えた。それまでは、途中のゲームが無いとは言えない
 * @property draft 端末にある、入力の途中のゲーム。送り終えるか捨てるまで残る
 * @property setup 設定の画面のはじめの値(前に始めたときの設定)
 * @property checking 入力の画面を開くときに、API の記録と合っているかを確かめている
 * @property sending 入力を終えて、記録を送っている
 * @property conflict 送ろうとしたら、ほかの画面・端末で変わって・消えていた
 */
data class DraftState(
    val loaded: Boolean = false,
    val draft: ScoreDraft? = null,
    val setup: StartSetup = StartSetup(),
    val checking: Boolean = false,
    val sending: Boolean = false,
    val sendFailure: LoadFailure? = null,
    val conflict: ConflictKind? = null,
) {
    /** 記録を変えられない間 */
    val busy: Boolean get() = checking || sending
}

sealed interface FinishResult {
    /**
     * 送れた。
     *
     * @property matchId 試合のゲームなら、その試合
     */
    data class Sent(
        val gameId: Int,
        val matchId: String?,
    ) : FinishResult

    /** 残すものが無かったので、送らずに捨てた */
    data object Discarded : FinishResult

    /** 送れなかった。記録は端末に残っている(理由は DraftState の sendFailure・conflict) */
    data object Kept : FinishResult
}

/** 写真モードが、入力の流れに挟むこと。写真を扱わないゲームでは何もしない */
interface DraftPhotos {
    /** 送る前に、端末の写真の推測を、まだ推測を入れていないエンドに入れる */
    suspend fun fillEstimates(draft: ScoreDraft): ScoreDraft = draft

    /** 記録を送り終えた。端末の写真を送り始める。saved が無ければ(ゲームが残らなかった)捨てる */
    suspend fun release(
        draft: ScoreDraft,
        saved: Sheet?,
    ) = Unit

    /** 端末の写真を、新しいゲームのキーに付け替える。写真のあるエンドを返す */
    suspend fun move(
        draft: ScoreDraft,
        clientKey: String,
    ): Set<EndPosition> = emptySet()

    /** まだ送っていない端末の写真を捨てる */
    suspend fun discard(draft: ScoreDraft) = Unit
}

// API の app/services/game_sheet.py・games.py の 404 の文。手元の id のものが API に無い
private const val GAME_NOT_FOUND = "Game not found"
private val PART_NOT_FOUND = setOf("Round not found", "End not found", "Point not found")

/** 入力の画面を開くときに、API の記録を待つ長さ。電波が弱ければ諦めて手元の記録で開く */
private const val RESUME_TIMEOUT_MS = 5_000L

/** ほかの画面・端末で変わっていた・消えていたときに API が返すステータス */
private val CONFLICT_STATUSES = setOf(404, 409)

/** 保存・読み直しの失敗が、ほかの所で変わった・消えたためか */
private val Attempt.Failed.conflict: ConflictKind?
    get() =
        when {
            status == 409 -> ConflictKind.CHANGED
            status == 404 && detail == GAME_NOT_FOUND -> ConflictKind.GONE
            status == 404 && detail in PART_NOT_FOUND -> ConflictKind.CHANGED
            else -> null
        }

/** 送る途中で止まったわけ */
private class Stopped(
    val failure: Attempt.Failed,
) : Exception()

/**
 * 入力の途中のゲーム。アプリに一つで、ホーム・一覧・入力の画面が同じものを見る。
 * 操作のたびに端末へ書くので、圏外でも、アプリが落ちても続きから入れられる。
 * API には、終了のときに丸ごと一度に送る(PUT /games/sheet)
 */
class Drafts(
    private val store: LocalStore,
    private val api: ArchievesApi,
    private val calls: Calls,
    private val scope: CoroutineScope,
    private val clock: () -> ShotTime,
    private val newClientKey: () -> String,
    /** ゲームを足した・変えた・消した(一覧を読み直させる) */
    private val onGamesChanged: () -> Unit,
) {
    private val mutableState = MutableStateFlow(DraftState())
    val state: StateFlow<DraftState> = mutableState.asStateFlow()

    /** 写真モードの処理。写真の置き場ができてから差し込む */
    var photos: DraftPhotos = object : DraftPhotos {}

    /** ログインしている利用者。端末の記録はこの人のものとして読み書きする */
    private var userId: String? = null

    /** 端末への書き込みを、起こした順に一つずつ通す */
    private val storeWrites = Mutex()

    /** startEditing で読んだばかりのゲーム。続けて開く入力の画面では読み直さない */
    private var justOpened: Int? = null

    private val draft: ScoreDraft? get() = mutableState.value.draft

    /** 利用者が替わった。null はサインアウト(端末の記録は残し、画面からだけ外す) */
    suspend fun open(userId: String?) {
        this.userId = userId
        mutableState.value =
            if (userId == null) {
                DraftState()
            } else {
                val setup = store.load(userId, START_SETUP)
                DraftState(
                    loaded = true,
                    draft = store.loadDraft(userId),
                    setup = if (setup.round.isValid) setup else StartSetup(),
                )
            }
    }

    /**
     * 設定の画面から新しいゲームを始める。前の入力の途中のゲームは捨てる。
     *
     * @param backfillDate あとから入力の日付(yyyy-MM-dd)
     * @param match 参加する試合。setup の数は試合に合わせたもの
     */
    fun start(
        setup: StartSetup,
        backfillDate: String? = null,
        match: MatchStart? = null,
    ) {
        val id = userId ?: return
        val started = ScoreDraft.start(newClientKey(), setup.round, setup.inputMode, clock().date, backfillDate, match)
        // 参加した試合の数は、次に自分で始めるときの設定に残さない
        val previous = mutableState.value.setup.round
        val remembered =
            if (match == null) {
                setup
            } else {
                setup.copy(
                    round =
                        setup.round.copy(
                            gameSize = previous.gameSize,
                            roundSize = previous.roundSize,
                            endSize = previous.endSize,
                        ),
                )
            }
        mutableState.update { DraftState(loaded = true, draft = started, setup = remembered) }
        scope.launch { store.save(id, START_SETUP, remembered) }
        persist()
    }

    /**
     * 保存したゲームの編集を始める。API から丸ごと読んで、いちばん後ろのエンドを開く。
     * photoReview なら、写真を見ての補正として最初のエンドから開く
     */
    suspend fun startEditing(
        gameId: Int,
        photoReview: Boolean = false,
    ): Attempt<Unit> =
        when (val read = calls.attempt("編集するゲームを読めなかった") { api.gameSheet(gameId) }) {
            is Attempt.Done -> {
                val editing = ScoreDraft.edit(read.value.toSheet(), clock().date, photoReview)
                mutableState.update { it.copy(draft = editing, checking = false, sending = false, sendFailure = null, conflict = null) }
                justOpened = gameId
                persist()
                Attempt.Done(Unit)
            }
            is Attempt.Failed -> read
        }

    /**
     * 入力の画面を開くときに呼ぶ。保存していない変更の無いゲームは、あとからスコアの画面やほかの端末で
     * 変わっていることがあるので、API の記録に合わせる(古いまま続けると、終了でそれを消してしまう)。
     * 読めなければ手元のまま続ける(保存のときに API が確かめる)。ゲームが消されていれば、手元も捨てる
     */
    suspend fun resume() {
        val current = draft ?: return
        val gameId = current.sheet.id
        val isFresh = justOpened == gameId
        justOpened = null
        if (current.dirty || gameId == null || isFresh || mutableState.value.busy) return
        mutableState.update { it.copy(checking = true) }
        val read = withTimeoutOrNull(RESUME_TIMEOUT_MS) { calls.attempt("入力の途中のゲームを確かめられなかった", CONFLICT_STATUSES) { api.gameSheet(gameId) } }
        when {
            // 確かめている間に、捨てた・別のゲームに替わった
            draft !== current -> Unit
            read is Attempt.Done && read.value.revision != current.sheet.revision ->
                replace(current.adopt(read.value.toSheet(), clock().date))
            read is Attempt.Failed && read.conflict == ConflictKind.GONE -> discard()
        }
        mutableState.update { it.copy(checking = false) }
    }

    /** ゲームを消したときに、そのゲームの入力の途中の記録も捨てる。保存していない変更があれば残す */
    fun forgetGame(gameId: Int) {
        val current = draft ?: return
        if (!current.dirty && current.sheet.id == gameId) discard()
    }

    fun addPoint(
        score: Int,
        x: Double?,
        y: Double?,
    ) = edit { it.addPoint(score, x, y, shotTime(it)) }

    fun movePoint(
        index: Int,
        score: Int,
        x: Double,
        y: Double,
    ) = edit { it.movePoint(index, score, x, y) }

    fun removePointAt(index: Int) = edit { it.removePointAt(index) }

    fun backPoint() = edit { it.removeLastPoint() }

    fun forwardPoint() = edit { it.restorePoint() }

    fun backEnd() = edit { it.goBackEnd() }

    fun forwardEnd() = edit { it.goForwardEnd(clock().date) }

    fun saveComment(
        target: CommentTarget,
        body: String,
    ) = edit { it.saveComment(target, body) }

    /** ゲームの設定を変える。数は draft.setupMinSizes より小さくしない前提 */
    fun applySetup(setup: RoundSetup) = edit { it.applySetup(setup, clock().date) }

    /** 手元だけで済む操作。確かめている・送っている間は記録を変えない(応答の id を同じ位置に当てるため) */
    fun edit(change: (ScoreDraft) -> ScoreDraft) {
        val before = draft
        mutableState.update { if (it.draft == null || it.busy) it else it.copy(draft = change(it.draft), sendFailure = null) }
        if (draft != before) persist()
    }

    fun discard() {
        val id = userId ?: return
        mutableState.update { it.copy(draft = null, checking = false, sending = false, sendFailure = null, conflict = null) }
        scope.launch { storeWrites.withLock { store.deleteDraft(id) } }
    }

    /** 決めずに入力に戻る */
    fun closeConflict() = mutableState.update { it.copy(conflict = null) }

    /**
     * 入力を終えて、記録を送る。送れなければ記録は端末に残り、もう一度呼んで送り直せる。
     * 残すものが何も無ければ送らず、保存済みのゲームなら消す(矢をすべて外したゲームを空のまま残さない)
     */
    suspend fun finish(): FinishResult = finishAfter { it }

    suspend fun resolveConflict(choice: ConflictChoice): FinishResult {
        val kind = mutableState.value.conflict ?: return FinishResult.Kept
        mutableState.update { it.copy(conflict = null) }
        return when (choice) {
            ConflictChoice.OVERWRITE -> finishAfter { it.rebaseOnto(readLatest(it)) }
            ConflictChoice.SAVE_AS_NEW ->
                finishAfter {
                    val clientKey = newClientKey()
                    it.detach(clientKey, photos.move(it, clientKey), keepMatch = kind == ConflictKind.GONE)
                }
            ConflictChoice.RELOAD ->
                working {
                    val current = draft ?: return@working FinishResult.Discarded
                    replace(current.adopt(readLatest(current), clock().date))
                    photos.discard(current)
                    FinishResult.Kept
                }
            ConflictChoice.DISCARD ->
                working {
                    draft?.let { photos.discard(it) }
                    discard()
                    FinishResult.Discarded
                }
        }
    }

    /** @param prepare 送る前に済ませること(ほかの所で変わったゲームを、どう送るか) */
    private suspend fun finishAfter(prepare: suspend (ScoreDraft) -> ScoreDraft): FinishResult =
        working {
            val id = userId ?: return@working FinishResult.Kept
            var current = draft ?: return@working FinishResult.Discarded
            current = replace(prepare(current))
            // 端末の写真が読めなくても、記録の保存は止めない
            current = replace(photos.fillEstimates(current))
            val saved =
                if (current.isEmpty) {
                    current.sheet.id?.let { deleteEmptied(current, it) }
                    null
                } else {
                    sendFinished(current)
                }
            photos.release(saved?.first ?: current, saved?.second)
            storeWrites.withLock { store.deleteDraft(id) }
            mutableState.update { it.copy(draft = null) }
            if (saved != null || current.sheet.id != null) onGamesChanged()
            saved?.second?.let { FinishResult.Sent(checkNotNull(it.id), it.matchId) } ?: FinishResult.Discarded
        }

    /**
     * 記録を送る・読み直す間の枠。画面を離れても終えるよう、アプリの scope で回す。
     * 止まったわけ(Stopped)は、状態に写して Kept を返す
     */
    private suspend fun working(work: suspend () -> FinishResult): FinishResult {
        if (mutableState.value.busy) return FinishResult.Kept
        mutableState.update { it.copy(sending = true, sendFailure = null) }
        return scope
            .async {
                try {
                    work()
                } catch (stopped: Stopped) {
                    val conflict = stopped.failure.conflict
                    mutableState.update { it.copy(conflict = conflict, sendFailure = stopped.failure.failure.takeIf { conflict == null }) }
                    FinishResult.Kept
                } finally {
                    mutableState.update { it.copy(sending = false) }
                }
            }.await()
    }

    private suspend fun <T> call(
        what: String,
        request: suspend () -> T,
    ): T =
        // ほかで変わっていた(409)・消えていた(404)は、選び直してもらう。エラーの集積には送らない
        when (val result = calls.attempt(what, CONFLICT_STATUSES, request)) {
            is Attempt.Done -> result.value
            is Attempt.Failed -> throw Stopped(result)
        }

    private suspend fun readLatest(current: ScoreDraft): Sheet {
        val gameId = checkNotNull(current.sheet.id) { "保存していないゲームは読み直せない" }
        return call("ゲームの今の記録を読めなかった") { api.gameSheet(gameId) }.toSheet()
    }

    /** 送って、応答の id を手元に当てる */
    private suspend fun send(current: ScoreDraft): Pair<ScoreDraft, Sheet> {
        val saved = call("記録を送れなかった") { api.saveGameSheet(current.sheetToSend().toWrite(finished = true)) }.toSheet()
        return replace(current.applySaved(saved)) to saved
    }

    /** 終了の保存。手元で何も変えていなければ、ほかの所での変更を読み直してから終える(尋ねるまでもない) */
    private suspend fun sendFinished(current: ScoreDraft): Pair<ScoreDraft, Sheet> =
        try {
            send(current)
        } catch (stopped: Stopped) {
            if (stopped.failure.conflict != ConflictKind.CHANGED || current.dirty) throw stopped
            send(replace(current.adopt(readLatest(current), clock().date)))
        }

    /** 矢をすべて外した、保存済みのゲームを消す。ほかの所で書き足されていれば、消さずに尋ねる */
    private suspend fun deleteEmptied(
        current: ScoreDraft,
        gameId: Int,
    ) {
        val latest =
            try {
                readLatest(current)
            } catch (stopped: Stopped) {
                // もう消えている
                if (stopped.failure.conflict == ConflictKind.GONE) return
                throw stopped
            }
        if (current.sheet.revision != null && latest.revision != current.sheet.revision) {
            throw Stopped(Attempt.Failed(LoadFailure.REJECTED, status = 409))
        }
        call("空のゲームを消せなかった") { api.deleteGame(gameId) }
    }

    /** 矢に付ける時刻。あとから入力なら、その日の 0 時 */
    private fun shotTime(current: ScoreDraft): ShotTime {
        val date = current.backfillDate ?: return clock()
        return ShotTime(date, LocalDate.parse(date).atStartOfDay(ZoneId.systemDefault()).toInstant().toString())
    }

    /** 送っている間に変わった記録を、状態と端末に写す */
    private fun replace(next: ScoreDraft): ScoreDraft {
        mutableState.update { it.copy(draft = next) }
        persist()
        return next
    }

    /** 今の入力を端末に書く */
    private fun persist() {
        val id = userId ?: return
        scope.launch {
            storeWrites.withLock {
                // 待っている間に進んだ分もまとめて書く。捨てた・送り終えたあとなら書かない
                val current = draft ?: return@withLock
                if (userId == id) store.saveDraft(id, current)
            }
        }
    }
}
