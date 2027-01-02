package io.github.ichir0roie.archieves.ui.photo

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.api.EndPhotoRead
import io.github.ichir0roie.archieves.api.downloadPhotoBytes
import io.github.ichir0roie.archieves.photo.decodeBitmap
import io.github.ichir0roie.archieves.photo.decodeOrientedBitmap
import io.github.ichir0roie.archieves.photo.storedOriginal
import io.github.ichir0roie.archieves.state.Attempt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

// 写真を、画面に出す形で読む。画像を読むライブラリは使わない(API の道の画像はログインを付けて読むので、
// ArchievesApi を通す)。どれも、出す大きさに縮めて読む

/** 元の写真を画面に出すときの長い辺(的を合わせる画面・写真を大きく見る画面)。拡大して線を見比べられる大きさ */
const val ORIGINAL_VIEW_MAX_PX = 2560

/** 置き場に無い・URL の期限が切れた。画面は写真なしで続けるので、エラーの集積には送らない */
private val MISSING_STATUSES = setOf(403, 404)

/** 端末の画像のファイルを、向きを直して読む。読めなければ null */
suspend fun loadImageFile(
    file: File,
    maxPx: Int,
): ImageBitmap? = withContext(Dispatchers.IO) { decodeOrientedBitmap(file, maxPx)?.asImageBitmap() }

/** 置き場の表示の画像を読む。読めなければ null(画面は写真なしで続ける) */
suspend fun AppContainer.loadStoredImage(
    url: String,
    maxPx: Int,
): ImageBitmap? =
    when (val read = calls.attempt("置き場の写真を読めなかった", MISSING_STATUSES) { api.downloadPhotoBytes(url) }) {
        is Attempt.Done -> withContext(Dispatchers.Default) { decodeBitmap(read.value, maxPx)?.asImageBitmap() }
        is Attempt.Failed -> null
    }

/** 置き場の元の写真を、端末に読んでから画面に出す形にする(向きは EXIF で直す)。読めなければ null */
suspend fun AppContainer.loadStoredOriginal(
    photo: EndPhotoRead,
    maxPx: Int = ORIGINAL_VIEW_MAX_PX,
): ImageBitmap? {
    val cacheDir = photos?.cacheDir ?: return null
    return when (val read = calls.attempt("置き場の元の写真を読めなかった", MISSING_STATUSES) { api.storedOriginal(photo, cacheDir) }) {
        is Attempt.Done -> loadImageFile(read.value, maxPx)
        is Attempt.Failed -> null
    }
}
