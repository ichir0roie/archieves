package io.github.ichir0roie.archieves.ui.photo

import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.EndPhotoRead
import io.github.ichir0roie.archieves.api.gamePhotos
import io.github.ichir0roie.archieves.api.gameSheet
import io.github.ichir0roie.archieves.core.vision.AnalyzeOptions
import io.github.ichir0roie.archieves.core.vision.PREVIEW_MAX_PX
import io.github.ichir0roie.archieves.photo.reanalyzeStoredPhoto
import io.github.ichir0roie.archieves.photo.targetDiameterCmOf
import io.github.ichir0roie.archieves.state.Attempt
import io.github.ichir0roie.archieves.state.Loadable
import io.github.ichir0roie.archieves.ui.LoadStatus
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.ScreenModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "GamePhotos"

/**
 * 一覧の一枚。
 *
 * @property queued 端末に控えがあり、送り係が送っている・これから送る
 */
data class GamePhotoItem(
    val photo: EndPhotoRead,
    val roundNumber: Int,
    val endNumber: Int,
    val targetDiameterCm: Double?,
    val queued: Boolean,
)

private class GamePhotoList(
    val items: List<GamePhotoItem>,
    val nockColor: String?,
    val fletchColor: String?,
)

/**
 * ゲームの元の写真の一覧。Web の source/front/src/app/score-view/photos/page.tsx と揃える。
 *
 * 送り終えたのに結果の無い写真(撮った画面で結果を書けずに離れた・別の端末で撮った)は、ここでも元の写真を
 * 端末で処理して結果を書く。端末に控えのある写真は、送り係が手で合わせた結果ごと書くので触らない
 */
class GamePhotosModel(
    app: AppContainer,
    private val gameId: Int,
) : ScreenModel(app) {
    private val list = MutableStateFlow(Loadable<GamePhotoList>())
    private val mutableItems = MutableStateFlow(Loadable<List<GamePhotoItem>>())

    /** ラウンド・エンドの順 */
    val items = mutableItems.asStateFlow()

    /** 読んだ表示の画像。鍵は EndPhotoRead.imageKey */
    val images = mutableStateMapOf<String, ImageBitmap>()
    private val requestedImages = mutableSetOf<String>()

    /** 処理し直しを頼んだ写真。同じ写真を二度処理しない */
    private val reanalyzed = mutableSetOf<Int>()

    fun reload() {
        mutableItems.update { it.copy(loading = true, failure = null) }
        viewModelScope.launch {
            val userId = app.userId
            val read =
                app.calls.attempt("ゲームの写真を読めなかった") {
                    // 写真の一覧より先に読む。後に読むと、一覧を読んだ後に送り終えて控えの消えた写真を、
                    // 結果の無い写真と取り違える
                    val queuedEndIds = if (userId == null) emptySet() else app.photos?.store?.list(userId)?.mapNotNull { it.endId }?.toSet().orEmpty()
                    val sheet = app.api.gameSheet(gameId)
                    val photos = app.api.gamePhotos(gameId)
                    val items =
                        photos.mapNotNull { photo ->
                            sheet.rounds.firstNotNullOfOrNull { round ->
                                round.ends.firstOrNull { it.id == photo.endId }?.let { end ->
                                    GamePhotoItem(
                                        photo = photo,
                                        roundNumber = round.number,
                                        endNumber = end.number,
                                        targetDiameterCm = targetDiameterCmOf(round.targetType),
                                        queued = photo.endId in queuedEndIds,
                                    )
                                }
                            }
                        }
                    GamePhotoList(items, sheet.nockColor, sheet.fletchColor)
                }
            when (read) {
                is Attempt.Done -> {
                    list.value = Loadable(read.value)
                    mutableItems.value = Loadable(read.value.items)
                    reanalyzePending(read.value)
                }
                is Attempt.Failed -> mutableItems.update { it.copy(loading = false, failure = read.failure) }
            }
        }
    }

    /** 結果の無い写真を、一枚ずつ処理して結果を書く */
    private fun reanalyzePending(loaded: GamePhotoList) {
        val photos = app.photos ?: return
        val pending = loaded.items.filter { it.photo.status == PHOTO_UPLOADING && !it.queued && reanalyzed.add(it.photo.id) }
        if (pending.isEmpty()) return
        viewModelScope.launch {
            for (item in pending) {
                val options =
                    AnalyzeOptions(
                        nockColor = loaded.nockColor,
                        fletchColor = loaded.fletchColor,
                        targetDiameterCm = item.targetDiameterCm,
                    )
                try {
                    val written =
                        app.calls.attempt("置き場の写真を処理できなかった", setOf(403, 404, 409)) {
                            app.api.reanalyzeStoredPhoto(item.photo, options, photos.cacheDir, photos::analyzeStored)
                        }
                    if (written is Attempt.Done) replace(written.value)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // 置き場に届いていない・読めない写真。次に開いたときにまた試す
                    Log.w(TAG, "置き場の写真を処理できなかった", e)
                }
            }
        }
    }

    private fun replace(photo: EndPhotoRead) {
        mutableItems.update { loadable ->
            loadable.copy(value = loadable.value?.map { if (it.photo.id == photo.id) it.copy(photo = photo) else it })
        }
    }

    /** 一覧に出す表示の画像を読む */
    fun request(photo: EndPhotoRead) {
        val url = photo.displayUrl ?: return
        val key = photo.imageKey()
        if (!requestedImages.add(key)) return
        viewModelScope.launch {
            // 小さく出すので、荒い画像の大きさで足りる
            val image = app.loadStoredImage(url, PREVIEW_MAX_PX / 2)
            if (image == null) requestedImages.remove(key) else images[key] = image
        }
    }

    suspend fun original(photo: EndPhotoRead): ImageBitmap? = app.loadStoredOriginal(photo)
}

/** 写真モードで撮ったゲームの、元の写真の一覧。押すと、元の写真を画面いっぱいに出す */
@Composable
fun GamePhotosScreen(gameId: Int) {
    val app = LocalApp.current
    val model = viewModel { GamePhotosModel(app, gameId) }
    val loadable by model.items.collectAsStateWithLifecycle()
    // 送り係が送り終えたら、写真が増える
    val sent = app.photos?.sent?.collectAsStateWithLifecycle()?.value
    var viewing by rememberSaveable { mutableStateOf<Int?>(null) }
    LaunchedEffect(model, sent) { model.reload() }

    Page(title = stringResource(R.string.score_sheet_photos)) { padding ->
        val items = loadable.value
        LazyVerticalGrid(
            columns = GridCells.Adaptive(150.dp),
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    PhotoUploadStatus()
                    LoadStatus(loadable, model::reload)
                    if (items != null && items.isEmpty()) Muted(stringResource(R.string.photo_list_empty))
                }
            }
            items(items.orEmpty(), key = { it.photo.id }) { item ->
                GamePhotoCard(
                    item = item,
                    image = model.images[item.photo.imageKey()],
                    onShown = { model.request(item.photo) },
                    onOpen = { viewing = item.photo.id },
                )
            }
        }
    }
    loadable.value?.firstOrNull { it.photo.id == viewing }?.let { item ->
        PhotoViewer(
            load = { model.original(item.photo) },
            onClose = { viewing = null },
        )
    }
}

@Composable
private fun GamePhotoCard(
    item: GamePhotoItem,
    image: ImageBitmap?,
    onShown: () -> Unit,
    onOpen: () -> Unit,
) {
    val caption = stringResource(R.string.photo_list_caption, item.roundNumber, item.endNumber)
    LaunchedEffect(item.photo.imageKey()) { onShown() }
    Card(
        // 読み上げで「(エンド)の元の写真を見る」と言わせる。押せる Card には、押したときの名前を付ける口が無い
        modifier =
            Modifier.clip(CardDefaults.shape).clickable(
                onClickLabel = stringResource(R.string.photo_list_open, caption),
                role = Role.Button,
                onClick = onOpen,
            ),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            when {
                image != null ->
                    Image(
                        bitmap = image,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                item.photo.displayUrl == null ->
                    Text(
                        text = stringResource(R.string.photo_list_not_processed),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(8.dp),
                    )
            }
        }
        Text(
            text = caption,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}
