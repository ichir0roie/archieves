package io.github.ichir0roie.archieves.photo

import android.util.Log
import io.github.ichir0roie.archieves.api.ArchievesApi
import io.github.ichir0roie.archieves.core.score.ShotTime
import io.github.ichir0roie.archieves.core.vision.AnalyzeOptions
import io.github.ichir0roie.archieves.state.Drafts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val TAG = "Photos"

/** 終了したゲームの写真を、アプリを閉じたあとも送り続けるための予約(端末では WorkManager) */
fun interface UploadScheduler {
    fun schedule()
}

/**
 * 写真モードが端末に求めるもの。
 *
 * @param store 送り終えるまで写真を置く所
 * @param uploads アプリを閉じたあとの送りの予約
 * @param source カメラ・写真の選択
 * @param cacheDir 置き場から読んだ元の写真を、一時的に置くフォルダ
 * @param analyze 写真を処理する
 */
class PhotoEnvironment(
    val store: PhotoStore,
    val uploads: UploadScheduler,
    val source: PhotoSource,
    val cacheDir: File,
    val analyze: suspend (File, AnalyzeOptions) -> AnalyzedPhoto = ::analyzePhotoFile,
)

/**
 * 写真モードのまとめ役。アプリに一つ(AppContainer が持つ)。
 *
 * 送るのは、アプリを開いたとき・ゲームを終了したとき・ゲームをゴミ箱から戻したとき。その場で送ってみて、
 * あわせて WorkManager にも予約する(アプリを閉じた・圏外だったときに、電波のある所で続きを送る)
 *
 * @param gamesChanged ゲームを足した・変えた・消した・戻したたびに進む番号
 */
class Photos(
    environment: PhotoEnvironment,
    private val api: ArchievesApi,
    drafts: Drafts,
    private val scope: CoroutineScope,
    clock: () -> ShotTime,
    gamesChanged: Flow<Int>,
) {
    val store = environment.store
    val source = environment.source
    val cacheDir = environment.cacheDir
    private val uploads = environment.uploads

    val queue =
        PhotoQueue(
            store = store,
            drafts = drafts,
            scope = scope,
            clock = clock,
            analyzeFile = environment.analyze,
            onReleased = { requestUpload(includeMissing = false) },
        )

    private val uploader = PhotoUploader(store, api, queue)

    /** 一枚送り終えるたびに進む番号 */
    val sent: StateFlow<Int> get() = uploader.sent

    /** 送りの進み具合。送り待ちが無ければ remaining は 0 */
    val status: Flow<UploadStatus> =
        combine(queue.queued, uploader.failed) { queued, failed -> UploadStatus(queued.count { it.isWaitingToSend }, failed) }

    private var userId: String? = null

    /** 撮ったエンドがゴミ箱の中で待たせている写真も、次に送るときに送り直す */
    private var retryMissing = false

    init {
        scope.launch {
            // ゴミ箱から戻したゲームの写真を送り直す
            gamesChanged.drop(1).collect {
                if (queue.queued.value.any { it.endMissing }) requestUpload(includeMissing = true)
            }
        }
    }

    /**
     * 利用者が替わった。null はサインアウト(端末の写真は残し、画面からだけ外す)。
     * 入力の途中のゲーム(Drafts)を替える前に null で、替えたあとにその人で呼ぶ
     */
    suspend fun open(userId: String?) {
        this.userId = userId
        uploader.reset()
        queue.open(userId)
        if (userId == null) return
        try {
            // 置き場から読んだ元の写真は、開いている間だけ使う
            withContext(Dispatchers.IO) { cacheDir.deleteRecursively() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "写真のキャッシュを片付けられなかった", e)
        }
        if (queue.queued.value.any { it.endId != null }) requestUpload(includeMissing = true)
    }

    /** 送り待ちの写真を送り始める */
    fun requestUpload(includeMissing: Boolean) {
        if (includeMissing) retryMissing = true
        try {
            uploads.schedule()
        } catch (e: IllegalStateException) {
            // WorkManager を使えない(初期化できていない)。その場での送りだけにする
            Log.w(TAG, "写真の送りを予約できなかった", e)
        }
        scope.launch { upload() }
    }

    /**
     * 送り待ちの写真を送る。WorkManager の仕事(PhotoUploadWorker)からも呼ぶ。
     *
     * @return 送れなかった写真が無い
     */
    suspend fun upload(): Boolean =
        // 呼んだ側(WorkManager の仕事)が止められても、送りかけの一枚は送り終える
        scope
            .async {
                val id = userId ?: return@async true
                val includeMissing = retryMissing
                retryMissing = false
                uploader.pump(id, includeMissing)
            }.await()

    /** 置き場の写真を処理し直すときに渡す、一枚ずつの処理 */
    suspend fun analyzeStored(
        file: File,
        options: AnalyzeOptions,
    ): AnalyzedPhoto = queue.analyzeStored(file, options)
}
