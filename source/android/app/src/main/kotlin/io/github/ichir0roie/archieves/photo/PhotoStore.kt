package io.github.ichir0roie.archieves.photo

import android.util.Log
import io.github.ichir0roie.archieves.data.PhotoDao
import io.github.ichir0roie.archieves.data.PhotoRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.util.UUID

private const val TAG = "PhotoStore"

/** 撮っている途中のファイルを、これより古ければ捨てる。カメラを開いたまま落ちたときの残り */
private const val STALE_CAPTURE_MS = 24L * 60 * 60 * 1000

/**
 * 写真モードで撮った写真を、送り終えるまで端末に置く。
 *
 * 行(どのエンドの写真か・処理の結果)は Room、画像はアプリのファイル(filesDir の下)に置く。キャッシュには
 * 置かない(端末の空きが減ると OS が消すので、送る前の写真が無くなる)。画像は写真ごとのフォルダに
 * 元の写真(original)・表示の画像(display.jpg)・荒い画像(preview.jpg)を並べる
 *
 * @param root 写真を置くフォルダ
 */
class PhotoStore(
    private val dao: PhotoDao,
    private val root: File,
) {
    // 後のバージョンが足した欄を、前のバージョンに戻したアプリでも読み飛ばせるようにする
    private val json = Json { ignoreUnknownKeys = true }

    /** 読んでから書くまでの間に、ほかの書き込みを挟まない */
    private val writes = Mutex()

    private val captureDir = File(root, "capture")

    private fun dirOf(id: String) = File(root, id)

    /** 撮った元の写真 */
    fun original(id: String) = File(dirOf(id), "original")

    /** 処理で作った表示の画像(置き場へ送る)。処理を終えるまでは無い */
    fun display(id: String) = File(dirOf(id), "display.jpg")

    /** 記入画面ではじめに出す荒い画像。処理を終えるまでは無い */
    fun preview(id: String) = File(dirOf(id), "preview.jpg")

    /** カメラ・写真の選択が、撮った写真を書き込むファイル。置くとき(add)にここから移す */
    fun newCaptureFile(): File {
        captureDir.mkdirs()
        return File(captureDir, "${UUID.randomUUID()}.jpg")
    }

    /** 撮った写真を置く。captured は写真のフォルダへ移す */
    suspend fun add(
        photo: QueuedPhoto,
        captured: File,
    ) = writes.withLock {
        withContext(Dispatchers.IO) {
            val target = original(photo.id)
            dirOf(photo.id).mkdirs()
            if (!captured.renameTo(target)) {
                captured.copyTo(target, overwrite = true)
                captured.delete()
            }
        }
        dao.put(photo.toRow())
    }

    /**
     * 行を書き換え、画像を渡せば置く。その間に消えた(撮り直した・送り終えた)写真は書き戻さない。消えていれば null。
     * change が null を返せば何も書かず、今の写真を返す
     */
    suspend fun update(
        id: String,
        display: ByteArray? = null,
        preview: ByteArray? = null,
        change: (QueuedPhoto) -> QueuedPhoto?,
    ): QueuedPhoto? =
        writes.withLock {
            val current = dao.photo(id)?.toPhoto() ?: return@withLock null
            val next = change(current) ?: return@withLock current
            withContext(Dispatchers.IO) {
                display?.let { replace(display(id), it) }
                preview?.let { replace(preview(id), it) }
            }
            dao.put(next.toRow())
            next
        }

    suspend fun get(id: String): QueuedPhoto? = dao.photo(id)?.toPhoto()

    suspend fun delete(id: String) =
        writes.withLock {
            dao.delete(id)
            withContext(Dispatchers.IO) { dirOf(id).deleteRecursively() }
        }

    /** その人の置いた写真。gameKey を渡せばそのゲームの分だけ。撮った順 */
    suspend fun list(
        userId: String,
        gameKey: String? = null,
    ): List<QueuedPhoto> = dao.photos(userId).filter { gameKey == null || it.gameKey == gameKey }.map { it.toPhoto() }

    /**
     * 行の無い写真のフォルダ(アカウントを消した・置く途中で落ちた)と、古い撮りかけのファイルを片付ける
     */
    suspend fun sweep(now: Long = System.currentTimeMillis()) =
        writes.withLock {
            val ids = dao.ids().toSet()
            withContext(Dispatchers.IO) {
                for (file in root.listFiles().orEmpty()) {
                    if (file == captureDir) {
                        file.listFiles().orEmpty().filter { now - it.lastModified() > STALE_CAPTURE_MS }.forEach { it.delete() }
                    } else if (file.name !in ids) {
                        file.deleteRecursively()
                    }
                }
            }
        }

    /** 読んでいる途中の画面に、書きかけの画像を見せない */
    private fun replace(
        file: File,
        bytes: ByteArray,
    ) {
        val writing = File(file.parentFile, "${file.name}.tmp")
        writing.writeBytes(bytes)
        if (!writing.renameTo(file)) throw IOException("could not replace ${file.name}")
    }

    private fun QueuedPhoto.toRow() =
        PhotoRow(
            id = id,
            userId = userId,
            gameKey = gameKey,
            roundIndex = roundIndex,
            endIndex = endIndex,
            endId = endId,
            contentType = contentType,
            takenAt = takenAt,
            settingsJson = json.encodeToString(settings),
            analysisJson = analysis?.let { json.encodeToString(it) },
            analyzedWithJson = analyzedWith?.let { json.encodeToString(it) },
            unreadable = unreadable,
            endMissing = endMissing,
        )

    private fun PhotoRow.toPhoto(): QueuedPhoto {
        // 読めない結果(決まりを変える前のアプリが書いたもの)は、処理していないものとして処理し直す
        val analysis = analysisJson?.let { decode<QueuedAnalysis>(it) }
        return QueuedPhoto(
            id = id,
            userId = userId,
            gameKey = gameKey,
            roundIndex = roundIndex,
            endIndex = endIndex,
            endId = endId,
            contentType = contentType,
            takenAt = takenAt,
            settings = decode<AnalysisSettings>(settingsJson) ?: AnalysisSettings(),
            analysis = analysis,
            analyzedWith = analyzedWithJson?.takeIf { analysis != null }?.let { decode<AnalysisSettings>(it) },
            unreadable = unreadable,
            endMissing = endMissing,
        )
    }

    private inline fun <reified T> decode(text: String): T? =
        try {
            json.decodeFromString<T>(text)
        } catch (e: SerializationException) {
            Log.w(TAG, "写真の控えを読めなかった", e)
            null
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "写真の控えを読めなかった", e)
            null
        }
}
