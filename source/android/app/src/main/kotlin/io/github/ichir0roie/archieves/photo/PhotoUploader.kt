package io.github.ichir0roie.archieves.photo

import android.util.Log
import io.github.ichir0roie.archieves.api.ApiException
import io.github.ichir0roie.archieves.api.ArchievesApi
import io.github.ichir0roie.archieves.api.PhotoUploadRead
import io.github.ichir0roie.archieves.api.savePhotoAnalysis
import io.github.ichir0roie.archieves.api.startPhotoUpload
import io.github.ichir0roie.archieves.api.uploadPhotoFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val TAG = "PhotoUploader"

/** 送っている間に手で合わせ直されたら送り直す。これを超えて変わり続けるときは、次の機会に回す */
private const val MAX_SEND_ATTEMPTS = 3

/**
 * 送った結果。DONE は端末から片付いた(送り終えた・送る先がもう無い)、FAILED は送れなかった(次の機会に
 * 送り直す)、WAITING は撮ったエンドがゴミ箱の中(戻すまで待つ。QueuedPhoto.endMissing)
 */
enum class SendResult {
    DONE,
    FAILED,
    WAITING,
}

/**
 * 終了したゲームの写真(エンドの id が付いたもの)を、端末(PhotoStore)から撮った順に一枚ずつ送る。
 * Web の source/front/src/lib/photo/photoUploader.ts・components/PhotoUploadStatus.tsx と揃える。
 *
 * 処理を終えていなければ処理してから、写真を受け付けてもらい、元の写真と表示の画像を置き場へ送って
 * 結果を書き、端末から消す。途中で止まったら、次は受け付けからやり直す(受け付けは前の写真と置き換える)
 */
class PhotoUploader(
    private val store: PhotoStore,
    private val api: ArchievesApi,
    private val queue: PhotoQueue,
) {
    private val mutableFailed = MutableStateFlow(false)

    /** 前に送ろうとして、送れなかったものがある(次の機会に送り直す) */
    val failed: StateFlow<Boolean> = mutableFailed.asStateFlow()

    private val mutableSent = MutableStateFlow(0)

    /** 一枚送り終えるたびに進む番号。開いている画面が、置き場の写真を読み直す */
    val sent: StateFlow<Int> = mutableSent.asStateFlow()

    /** 送るのは一度に一巡だけ(アプリを開いたとき・終了したとき・WorkManager のどれから呼ばれても) */
    private val pumping = Mutex()

    fun reset() {
        mutableFailed.value = false
    }

    /**
     * その人の送り待ちの写真を、すべて送ろうとする。
     *
     * @param includeMissing 撮ったエンドがゴミ箱の中で待たせている写真も送り直す(アプリを開いたとき・ゲームを戻したとき)
     * @return 送れなかった写真が無い
     */
    suspend fun pump(
        userId: String,
        includeMissing: Boolean,
    ): Boolean =
        pumping.withLock {
            val photos =
                try {
                    store.list(userId).filter { it.endId != null && (includeMissing || !it.endMissing) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "送る写真を読めなかった", e)
                    return@withLock false
                }
            var unsent = 0
            for (photo in photos) {
                val result = send(photo)
                queue.reload()
                // 待たせていた写真は、数にも失敗にも入れない(ゲームがゴミ箱にある間、開くたびに出てしまう)
                if (!photo.endMissing && result == SendResult.FAILED) unsent += 1
            }
            mutableFailed.value = unsent > 0
            unsent == 0
        }

    /** エンドが無くて受け付けられなかった写真を片付ける。エンドが無いほかの失敗なら null */
    private suspend fun settleMissingEnd(
        photo: QueuedPhoto,
        error: ApiException,
    ): SendResult? =
        when (error.status) {
            // エンドの行ごと消えた。戻ることは無いので捨てる
            410 -> {
                store.delete(photo.id)
                SendResult.DONE
            }
            404 -> {
                store.update(photo.id) { it.copy(endMissing = true) }
                SendResult.WAITING
            }
            else -> null
        }

    /**
     * 一枚送る。送れなければ端末に残す。
     * 処理し直しが一時的な失敗(メモリ切れなど)で投げても、前のバージョン・設定で済んだ結果があれば
     * それで送る。処理し直せるまで送りを止めると、その端末で毎回落ちる写真がいつまでも届かない
     */
    private suspend fun send(queued: QueuedPhoto): SendResult {
        try {
            repeat(MAX_SEND_ATTEMPTS) {
                // 一覧を読んだ時点の控えをそのまま使うと、その後に記入画面で処理・合わせ直した結果を取りこぼす
                val latest = store.get(queued.id)
                if (latest?.endId == null) return SendResult.DONE
                var fellBack = false
                val photo =
                    try {
                        queue.analyzeQueued(latest)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (latest.analysis == null) throw e
                        Log.w(TAG, "処理し直せなかったので、前の結果で送る", e)
                        fellBack = true
                        latest
                    }
                val endId = photo?.endId ?: return SendResult.DONE
                if (photo.unreadable) {
                    // 読めない写真は送っても使えないので捨てる
                    store.delete(photo.id)
                    return SendResult.DONE
                }
                // 処理している間に記入画面で設定が変わると、結果の無いまま・前の設定の結果のまま返ってくる。
                // 捨てずに読み直し、今の設定で処理し直す
                val analysis = photo.analysis
                if (analysis == null || (!fellBack && !photo.isAnalysisCurrent())) return@repeat
                val original = store.original(photo.id)
                val display = store.display(photo.id)
                if (!original.exists() || !display.exists()) {
                    // 表示の画像は結果と一緒に置くので、無いのは壊れた控え。送っても使えないので捨てる
                    store.delete(photo.id)
                    return SendResult.DONE
                }
                val started: PhotoUploadRead =
                    try {
                        api.startPhotoUpload(endId, photo.contentType, original.length().toInt(), display.length().toInt())
                    } catch (e: ApiException) {
                        return settleMissingEnd(photo, e) ?: throw e
                    }
                api.uploadPhotoFile(started.uploadUrl, started.uploadHeaders, original)
                api.uploadPhotoFile(started.display.uploadUrl, started.display.uploadHeaders, display)
                api.savePhotoAnalysis(started.photo.id, analysis.toWrite(started.display.displayKey))
                // 送っている間に合わせ直されていたら、消さずに新しい結果で送り直す(受け付けは前の写真と置き換える)
                val after = store.get(queued.id)
                if (after != null && after.analysis != analysis) return@repeat
                store.delete(photo.id)
                mutableSent.update { it + 1 }
                return SendResult.DONE
            }
            return SendResult.FAILED
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 圏外・ログイン切れ・API の失敗。画面には知らせず、次の機会に送り直す
            Log.w(TAG, "写真を送れなかった", e)
            return SendResult.FAILED
        }
    }
}
