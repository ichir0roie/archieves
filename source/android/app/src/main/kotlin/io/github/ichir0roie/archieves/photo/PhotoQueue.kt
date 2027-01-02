package io.github.ichir0roie.archieves.photo

import android.util.Log
import io.github.ichir0roie.archieves.core.score.ArrowEstimate
import io.github.ichir0roie.archieves.core.score.EndPosition
import io.github.ichir0roie.archieves.core.score.ScoreDraft
import io.github.ichir0roie.archieves.core.score.Sheet
import io.github.ichir0roie.archieves.core.score.ShotTime
import io.github.ichir0roie.archieves.core.vision.AnalyzeOptions
import io.github.ichir0roie.archieves.state.DraftPhotos
import io.github.ichir0roie.archieves.state.DraftState
import io.github.ichir0roie.archieves.state.Drafts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.util.UUID

private const val TAG = "PhotoQueue"

/** 撮った写真を置く前に、ログインと端末の記録が読めるのを待つ長さ */
private const val CAPTURE_WAIT_MS = 15_000L

/** 撮り直している途中のエンドと、撮った写真の id */
private class Retaking(
    val gameKey: String,
    val position: EndPosition,
    val id: String,
)

/** 入力の途中のゲームのうち、写真の処理に関わる所。ここが変わったら、端末の写真を合わせ直す */
private data class DraftPhotoKey(
    val loaded: Boolean,
    val gameKey: String?,
    val photoMode: Boolean,
    val settings: AnalysisSettings?,
)

/**
 * 端末に置いた写真モードの写真。Web の source/front/src/lib/photo/usePhotoQueue.ts・queuedAnalysis.ts と揃える。
 *
 * 撮ったら端末(PhotoStore)に置き、端末で処理する(推測した矢は、入力の画面が今のエンドに入れる)。処理の途中で
 * アプリを閉じたら、次に開いたときに続きを処理する。送るのはゲームを終了したあと(release で送り係に渡す)。
 * ノックの色や的を設定で変えたら、端末の写真を新しい設定で処理し直す。推測を入れるのは矢の無いエンドに
 * 一度だけ(ScoreDraft.applyEstimatesAt)なので、人が直したエンドの矢は変わらない。
 *
 * 状態は scope(画面と同じスレッド)の上でだけ触る。重い処理とファイルの読み書きだけを、ほかのスレッドへ出す
 *
 * @param analyzeFile 写真を処理する(analyzePhotoFile)
 * @param onReleased 送る写真が増えた(ゲームを終了した)
 */
class PhotoQueue(
    private val store: PhotoStore,
    private val drafts: Drafts,
    private val scope: CoroutineScope,
    private val clock: () -> ShotTime,
    private val analyzeFile: suspend (File, AnalyzeOptions) -> AnalyzedPhoto,
    private val onReleased: () -> Unit,
) : DraftPhotos {
    private val mutableQueued = MutableStateFlow<List<QueuedPhoto>>(emptyList())

    /** ログインしている人の、端末に置いた写真。撮った順 */
    val queued: StateFlow<List<QueuedPhoto>> = mutableQueued.asStateFlow()

    private val mutableFailedIds = MutableStateFlow<Set<String>>(emptySet())

    /** 処理が一時的な失敗(メモリ切れなど)で止まった写真。次の処理が済むまで、処理中の形で出さない */
    val failedIds: StateFlow<Set<String>> = mutableFailedIds.asStateFlow()

    private val mutableCaptureError = MutableStateFlow<CaptureError?>(null)
    val captureError: StateFlow<CaptureError?> = mutableCaptureError.asStateFlow()

    /** ログインしている人。null はサインアウト・確かめている途中 */
    private val user = MutableStateFlow<String?>(null)
    private val userId: String? get() = user.value

    /** 重い処理を一枚ずつにする(メモリを、一枚の分だけで済ませる)。記入画面・送り係・合わせ直しのどれも通す */
    private val analysis = Mutex()

    /** 写真と設定ごとの、処理の途中の結果。同じ写真を同じ設定で同時に二度処理しない */
    private val running = mutableMapOf<String, Deferred<QueuedPhoto?>>()

    private var analyzing = false

    /** 処理している間に、処理し直す写真が増えた(設定を変えた・撮った) */
    private var analyzeAgain = false

    // 読み直しの番号。後から始めた読み直しの結果を、先に始めた読み直しの結果で上書きしない
    private var reloadSeq = 0
    private var appliedSeq = 0

    private var retaking: Retaking? = null

    /** 別のゲームとして保存する途中で付け替えたキー。入力の記録が替わるまでの間に、捨てる写真と取り違えない */
    private val movedKeys = mutableSetOf<String>()

    init {
        scope.launch {
            drafts.state
                .map { state ->
                    val draft = state.draft
                    DraftPhotoKey(
                        loaded = state.loaded,
                        gameKey = draft?.photoQueueKey,
                        photoMode = draft?.photoPhase != null,
                        settings = draft?.let(::analysisSettingsOf),
                    )
                }.distinctUntilChanged()
                .collect { onDraftChanged() }
        }
    }

    /**
     * 利用者が替わった。null はサインアウト(端末の写真は残し、画面からだけ外す)。
     * 入力の途中のゲーム(Drafts)がその人のものになってから呼ぶ
     */
    suspend fun open(userId: String?) {
        user.value = userId
        mutableFailedIds.value = emptySet()
        mutableCaptureError.value = null
        if (userId == null) {
            mutableQueued.value = emptyList()
            return
        }
        guarded("端末の写真を片付けられなかった") { store.sweep() }
        onDraftChanged()
    }

    private suspend fun onDraftChanged() {
        if (userId == null) return
        guarded("端末の写真を今のゲームに合わせられなかった") {
            val state = drafts.state.value
            dropOrphans(state)
            state.draft?.takeIf { it.photoPhase != null }?.let { syncSettings(it) }
            reload()
        }
        analyzePending()
    }

    /**
     * 入力の途中のゲームが無くなった(捨てた・別のゲームを始めた)あとに残った、送り係に渡していない写真を捨てる。
     * どのゲームからも見えず、送られることも無い
     */
    private suspend fun dropOrphans(state: DraftState) {
        val id = userId ?: return
        if (!state.loaded) return
        val current = state.draft?.photoQueueKey
        movedKeys.remove(current)
        for (photo in store.list(id)) {
            if (photo.endId == null && photo.gameKey != current && photo.gameKey !in movedKeys) store.delete(photo.id)
        }
    }

    /**
     * 撮り直して消す写真なら、処理中の形にする(結果を出すとその推測が入り、的も押せる)。
     * 一覧から外すと、置き場の写真の結果が出てしまう
     */
    private fun hideRetaken(photo: QueuedPhoto): QueuedPhoto {
        val r = retaking ?: return photo
        if (photo.gameKey != r.gameKey || photo.position != r.position || photo.id == r.id) return photo
        return photo.copy(analysis = null, analyzedWith = null, unreadable = false)
    }

    /** 端末の写真を読み直す */
    suspend fun reload(): List<QueuedPhoto> {
        val id = userId ?: return emptyList()
        val seq = ++reloadSeq
        val photos = store.list(id)
        if (seq > appliedSeq && userId == id) {
            appliedSeq = seq
            mutableQueued.value = photos.map(::hideRetaken)
        }
        return photos
    }

    /** 端末の写真に持たせた処理の設定を、ゲームの今の設定にする。変わった写真は analyzePending が処理し直す */
    private suspend fun syncSettings(draft: ScoreDraft) {
        val id = userId ?: return
        val next = analysisSettingsOf(draft)
        for (photo in store.list(id, draft.photoQueueKey)) {
            if (photo.settings != next) store.update(photo.id) { it.copy(settings = next) }
        }
    }

    // ---- 撮る ----

    /** カメラ・写真の選択を開けなかった */
    fun reportCaptureError(error: CaptureError?) {
        mutableCaptureError.value = error
    }

    /**
     * 今のエンドの写真を撮った。撮り直しなら、前の写真とその推測で入れた矢を捨てる。
     * 写真は、撮り終えたときに開いているエンドに付く
     *
     * @param captured 撮った写真のファイル。置き場へ移す(置けなければ消す)
     */
    fun capture(captured: File) {
        scope.launch {
            try {
                place(captured)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "撮った写真を置けなかった", e)
                mutableCaptureError.value = CaptureError.CONVERT_FAILED
            } finally {
                // 置けた写真は置き場へ移っている
                withContext(Dispatchers.IO) { captured.delete() }
            }
            analyzePending()
        }
    }

    private suspend fun place(captured: File) {
        val contentType = withContext(Dispatchers.IO) { toUploadable(captured) }
        if (contentType == null || captured.length() > PHOTO_MAX_BYTES) {
            mutableCaptureError.value = if (contentType == null) CaptureError.CONVERT_FAILED else CaptureError.TOO_LARGE
            return
        }
        mutableCaptureError.value = null
        // カメラを開いている間にアプリが落とされると、戻ったときはログインと端末の記録を読み直している途中。
        // 確かめている・送っている間も記録を変えられない(Drafts.edit が捨てる)ので、済むまで待つ
        val (id, draft) =
            withTimeoutOrNull(CAPTURE_WAIT_MS) {
                val id = user.filterNotNull().first()
                id to drafts.state.first { it.loaded && !it.busy }.draft
            } ?: return
        if (draft?.photoPhase == null) return
        val position = draft.position
        val gameKey = draft.photoQueueKey
        val photoId = UUID.randomUUID().toString()
        if (draft.end.hasPhoto) drafts.edit { it.resetEstimates() }
        // 撮った写真を読み直すまでは、消す写真を処理中の形で出す(前の写真の推測を、空にしたエンドに入れ直さない)
        retaking = Retaking(gameKey, position, photoId)
        try {
            mutableQueued.update { it.map(::hideRetaken) }
            for (photo in store.list(id, gameKey)) {
                if (photo.position == position) store.delete(photo.id)
            }
            store.add(
                QueuedPhoto(
                    id = photoId,
                    userId = id,
                    gameKey = gameKey,
                    roundIndex = position.roundIndex,
                    endIndex = position.endIndex,
                    endId = null,
                    contentType = contentType,
                    takenAt = System.currentTimeMillis(),
                    settings = analysisSettingsOf(draft),
                ),
                captured,
            )
            drafts.edit { if (it.photoQueueKey == gameKey && it.position == position) it.markPhoto() else it }
            reload()
        } finally {
            retaking = null
        }
    }

    // ---- 処理 ----

    /**
     * 処理を終えていない写真と、今と違う設定・バージョンで処理した写真を処理する。今のエンドの写真を先に、
     * ほかは撮った順に。処理できなかった写真は、次に開いたときに処理し直す
     */
    fun analyzePending() {
        if (analyzing) {
            analyzeAgain = true
            return
        }
        analyzing = true
        scope.launch {
            try {
                do {
                    analyzeAgain = false
                    val tried = mutableSetOf<String>()
                    while (true) {
                        // 処理している間に撮った写真も続けて処理する
                        val pending = reload().filter { !it.unreadable && !it.isAnalysisCurrent() && it.id !in tried }
                        val draft = drafts.state.value.draft
                        val next =
                            pending.firstOrNull { it.gameKey == draft?.photoQueueKey && it.position == draft.position }
                                ?: pending.firstOrNull()
                                ?: break
                        tried += next.id
                        val failed =
                            try {
                                analyzeQueued(next)
                                false
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.w(TAG, "写真を処理できなかった", e)
                                true
                            }
                        mutableFailedIds.update { if (failed) it + next.id else it - next.id }
                        reload()
                    }
                } while (analyzeAgain)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "端末の写真を読めなかった", e)
            } finally {
                analyzing = false
            }
        }
    }

    /**
     * manual は、人が合わせた 4 点で処理し直すとき。そうでなければ、処理している間に手で合わせ直された
     * 結果や、設定が変わった写真を、前の 4 点・設定で出した結果で上書きしない
     */
    private suspend fun analyze(
        photo: QueuedPhoto,
        settings: AnalysisSettings,
        alignment: List<List<Double>>?,
        manual: Boolean,
    ): QueuedPhoto? {
        val original = store.original(photo.id)
        if (store.get(photo.id) == null) return null
        try {
            val result =
                analysis.withLock {
                    analyzeFile(
                        original,
                        AnalyzeOptions(
                            nockColor = settings.nockColor,
                            fletchColor = settings.fletchColor,
                            alignment = alignment?.toPoints(),
                            targetDiameterCm = settings.targetDiameterCm,
                        ),
                    )
                }
            return store.update(photo.id, display = result.display, preview = result.preview) { current ->
                if (!manual && (current.analysis?.alignmentPoints != alignment || current.settings != settings)) {
                    null
                } else {
                    current.copy(
                        settings = if (manual) settings else current.settings,
                        analysis = result.analysis,
                        analyzedWith = settings,
                        unreadable = false,
                    )
                }
            }
        } catch (e: PhotoUnreadableException) {
            Log.w(TAG, "写真を読めなかった", e)
            return store.update(photo.id) { current ->
                if (!manual && current.settings != settings) null else current.copy(unreadable = true)
            }
        }
    }

    /**
     * 写真を処理する。写真に持たせた設定で今の処理が済んでいれば(読めなかった写真も)そのまま返す。
     * 設定か ANALYZER_VERSION が違えば、手で合わせた 4 点があればそれを保って処理し直す。写真が消えていれば null。
     * 処理している間に写真の設定が変わったら、書かずに今の写真(結果の無い・前の設定の結果のまま)を返す。
     * 処理できなかった(メモリ切れなど)ときは投げる。手で合わせ直すのは realign
     */
    suspend fun analyzeQueued(photo: QueuedPhoto): QueuedPhoto? {
        if (photo.unreadable || photo.isAnalysisCurrent()) return photo
        val settings = photo.settings
        val key = "${photo.id} $settings"
        val task =
            running.getOrPut(key) {
                scope.async {
                    try {
                        analyze(photo, settings, photo.analysis?.alignmentPoints, manual = false)
                    } finally {
                        running.remove(key)
                    }
                }
            }
        return task.await()
    }

    /**
     * 手で合わせた 4 点と settings(ゲームの今の設定)で処理し直し、settings を写真の設定にする。
     * できなければ投げる
     *
     * @param points 4 点(向きを直した元の写真の幅・高さに対する割合)
     */
    suspend fun realign(
        photo: QueuedPhoto,
        points: List<List<Double>>,
        settings: AnalysisSettings,
    ): QueuedPhoto {
        val realigned = analyze(photo, settings, points, manual = true)
        reload()
        return realigned?.takeIf { it.analysis != null } ?: throw IOException("the photo is gone")
    }

    /** 置き場の写真を処理し直すときも、端末の写真と同じく一枚ずつにする */
    suspend fun analyzeStored(
        file: File,
        options: AnalyzeOptions,
    ): AnalyzedPhoto = analysis.withLock { analyzeFile(file, options) }

    // ---- 入力の流れに挟むこと(DraftPhotos) ----

    /**
     * 端末の写真の推測を、まだ推測を入れていないエンドに入れる。処理の途中の写真は、処理し終えるまで待つ。
     * 推測は開いているエンドにしか入れていないので、処理の途中に次のエンドへ進んだ・終了を押したエンドを、
     * 終了の保存の前にここで埋める
     */
    override suspend fun fillEstimates(draft: ScoreDraft): ScoreDraft {
        val id = userId ?: return draft
        if (draft.photoPhase == null) return draft
        var filled = draft
        // 端末の写真が読めなくても、記録の保存は止めない
        guarded("写真の推測を入れられなかった") {
            for (photo in store.list(id, draft.photoQueueKey)) {
                if (photo.unreadable || !filled.needsEstimatesAt(photo.position)) continue
                // 処理できなかった写真は飛ばす(矢 0 本のまま保存し、補正の画面の「推測した矢を入れる」で入る)
                val analyzed =
                    try {
                        analyzeQueued(photo)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "写真を処理できなかった", e)
                        null
                    }
                val estimates = analyzed?.analysis?.estimates ?: continue
                filled = filled.applyEstimatesAt(photo.position, estimates.map { ArrowEstimate(it.x, it.y) }, clock().instant)
            }
        }
        return filled
    }

    /**
     * ゲームを終了して記録を保存したあとに呼ばれる。撮ったエンドの id を写真に付けて、送り係に渡す。
     * 記録から無くなったエンドの写真・読めなかった写真と、ゲームが残らなかった(saved が無い)ときの写真は捨てる
     */
    override suspend fun release(
        draft: ScoreDraft,
        saved: Sheet?,
    ) {
        val id = userId ?: return
        if (draft.photoPhase == null) return
        guarded("写真を送り係に渡せなかった") {
            for (photo in store.list(id, draft.photoQueueKey)) {
                val endId =
                    if (saved == null) {
                        null
                    } else {
                        draft.sheet.rounds
                            .getOrNull(photo.roundIndex)
                            ?.ends
                            ?.getOrNull(photo.endIndex)
                            ?.id
                    }
                if (endId == null || photo.unreadable) {
                    store.delete(photo.id)
                } else {
                    store.update(photo.id) { it.copy(endId = endId, endMissing = false) }
                }
            }
            reload()
        }
        onReleased()
    }

    /** まだ送り係に渡していない、この入力で撮った写真(前に終了したときの、送り途中の写真は含まない) */
    private suspend fun unreleased(draft: ScoreDraft): List<QueuedPhoto> {
        val id = userId ?: return emptyList()
        return store.list(id, draft.photoQueueKey).filter { it.endId == null }
    }

    /** この入力で撮った写真を、別のゲームのキーに付け替える。付け替えた写真のエンドの位置を返す */
    override suspend fun move(
        draft: ScoreDraft,
        clientKey: String,
    ): Set<EndPosition> {
        var moved = emptySet<EndPosition>()
        guarded("写真を別のゲームに付け替えられなかった") {
            val photos = unreleased(draft)
            movedKeys += clientKey
            for (photo in photos) store.update(photo.id) { it.copy(gameKey = clientKey) }
            reload()
            moved = photos.map { it.position }.toSet()
        }
        return moved
    }

    /** この入力で撮った写真を捨てる(入力を捨てる・読み直すとき) */
    override suspend fun discard(draft: ScoreDraft) {
        guarded("写真を捨てられなかった") {
            for (photo in unreleased(draft)) store.delete(photo.id)
            reload()
        }
    }

    /** 端末の保存の失敗で、入力の流れ(記録の保存)を止めない */
    private suspend fun guarded(
        what: String,
        work: suspend () -> Unit,
    ) {
        try {
            work()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, what, e)
        }
    }
}
