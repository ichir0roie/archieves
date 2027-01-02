package io.github.ichir0roie.archieves.ui.photo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.api.EndPhotoRead
import io.github.ichir0roie.archieves.api.gamePhotos
import io.github.ichir0roie.archieves.core.vision.DISPLAY_MAX_PX
import io.github.ichir0roie.archieves.state.Attempt
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.ScreenModel
import io.github.ichir0roie.archieves.ui.score.TargetPhoto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// 置き場の写真のうち、補正した表示の画像を的の後ろに敷く。保存したゲームを見る・直す画面(写真モードの
// 補正でないもの)で使う。元の写真は読まない。Web の source/front/src/lib/photo/endPhotoBackground.ts と揃える

/** API の写真の status。結果を書き終えた写真 */
const val PHOTO_PROCESSED = "processed"

/** 元の写真は送ったが、結果をまだ書いていない写真 */
const val PHOTO_UPLOADING = "uploading"

/** 処理し終えて的を補正できた写真か。そうでなければ、的の後ろに敷けない */
fun EndPhotoRead.isBackground(): Boolean = status == PHOTO_PROCESSED && rectified && displayUrl != null && displayExtent != null

/** 置き場の画像を見分ける鍵。合わせ直すと表示の画像が替わるので、処理した時刻も入れる */
fun EndPhotoRead.imageKey(): String = "stored:$id:$processedAt"

/**
 * ゲームの写真の一覧と、読んだ表示の画像。
 *
 * @param maxPx 画像を読む大きさ(長い辺)
 */
class EndPhotosModel(
    app: AppContainer,
    private val gameId: Int,
    private val maxPx: Int,
) : ScreenModel(app) {
    private val mutablePhotos = MutableStateFlow<Map<Int, EndPhotoRead>>(emptyMap())

    /** エンドの id から引く、置き場の写真 */
    val photos: StateFlow<Map<Int, EndPhotoRead>> = mutablePhotos.asStateFlow()

    /** 読んだ画像。鍵は EndPhotoRead.imageKey */
    val images = mutableStateMapOf<String, ImageBitmap>()
    private val requested = mutableSetOf<String>()

    fun reload() {
        viewModelScope.launch {
            // 読めなければ前のまま(写真を敷かずに出す)
            val read = app.calls.attempt("ゲームの写真を読めなかった") { app.api.gamePhotos(gameId) }
            if (read is Attempt.Done) mutablePhotos.value = read.value.associateBy { it.endId }
        }
    }

    /** 敷く画像を読む。一覧は URL を返すだけなので、画像は敷いたエンドの分だけ読む */
    fun request(photo: EndPhotoRead) {
        val url = photo.displayUrl ?: return
        val key = photo.imageKey()
        if (!requested.add(key)) return
        viewModelScope.launch {
            val image = app.loadStoredImage(url, maxPx)
            // 読めなければ、次に開いたときに読み直す
            if (image == null) requested.remove(key) else images[key] = image
        }
    }
}

/**
 * ゲームの写真を読み、エンドの id から敷く画像を引く関数を返す。gameId が null なら読まない。
 *
 * @param maxPx 画像を読む大きさ。的を押して拡大する画面では、表示の画像のまま(DISPLAY_MAX_PX)
 */
@Composable
fun rememberEndPhotos(
    gameId: Int?,
    maxPx: Int = DISPLAY_MAX_PX / 2,
): @Composable (endId: Int) -> TargetPhoto? {
    if (gameId == null) return { null }
    val app = LocalApp.current
    val model = viewModel(key = "end-photos-$gameId") { EndPhotosModel(app, gameId, maxPx) }
    // 送り係が送り終えたら、置き場の写真が増える
    val sent = app.photos?.sent?.collectAsStateWithLifecycle()?.value
    LaunchedEffect(model, sent) { model.reload() }
    return remember(model) {
        { endId ->
            val photos by model.photos.collectAsStateWithLifecycle()
            val photo = photos[endId]?.takeIf { it.isBackground() }
            val extent = photo?.displayExtent
            if (photo == null || extent == null) {
                null
            } else {
                LaunchedEffect(photo.imageKey()) { model.request(photo) }
                model.images[photo.imageKey()]?.let { TargetPhoto(it, extent) }
            }
        }
    }
}
