package io.github.ichir0roie.archieves.ui.photo

import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.EndPhotoRead
import io.github.ichir0roie.archieves.api.gamePhotos
import io.github.ichir0roie.archieves.core.score.ArrowEstimate
import io.github.ichir0roie.archieves.core.score.PhotoPhase
import io.github.ichir0roie.archieves.core.score.ScoreDraft
import io.github.ichir0roie.archieves.core.vision.AnalyzeOptions
import io.github.ichir0roie.archieves.core.vision.DISPLAY_MAX_PX
import io.github.ichir0roie.archieves.core.vision.PREVIEW_MAX_PX
import io.github.ichir0roie.archieves.core.vision.Point
import io.github.ichir0roie.archieves.core.vision.alignmentPointsOf
import io.github.ichir0roie.archieves.photo.CaptureError
import io.github.ichir0roie.archieves.photo.PhotoPicker
import io.github.ichir0roie.archieves.photo.Photos
import io.github.ichir0roie.archieves.photo.QueuedAnalysis
import io.github.ichir0roie.archieves.photo.QueuedPhoto
import io.github.ichir0roie.archieves.photo.analysisSettingsOf
import io.github.ichir0roie.archieves.photo.reanalyzeStoredPhoto
import io.github.ichir0roie.archieves.photo.toPoints
import io.github.ichir0roie.archieves.state.Attempt
import io.github.ichir0roie.archieves.ui.ErrorText
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.ScreenModel
import io.github.ichir0roie.archieves.ui.score.TargetPhoto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.min

// 写真モードの、入力の画面の写真。Web の source/front/src/lib/photo/usePhotoQueue.ts の画面に出す所と、
// components の PhotoCaptureInput・PhotoCaptureButtons・TargetCircleInput の写真の所と揃える

private const val TAG = "PhotoEntry"

/**
 * 写真の処理の結果のうち、画面に要るもの。端末で処理したものと、API から読んだもののどちらでも同じ形。
 *
 * @property rectified 画像が、的を正面から見た形に補正したもの
 * @property displayExtent 補正した画像が、的に対する割合で -displayExtent から 1 + displayExtent までを写す
 * @property estimates 推測した矢(確からしい順。x・y は的に対する割合)
 */
data class PhotoResult(
    val rectified: Boolean,
    val displayExtent: Double?,
    val estimates: List<ArrowEstimate>,
)

/**
 * 今のエンドの写真。
 *
 * @property imageKey 出す画像を見分ける鍵。処理を終えるまでは null
 * @property result 処理の結果。処理を終えるまでは null
 * @property unreadable 写真を読めなかった(撮り直してもらう)
 * @property alignment 前に合わせた 4 点(元の写真の幅・高さに対する割合)
 * @property local 端末に置いた写真(送り終えるまで)
 * @property stored 送り終えた、置き場の写真
 */
data class EndPhotoView(
    val imageKey: String?,
    val result: PhotoResult?,
    val unreadable: Boolean,
    val alignment: List<Point>?,
    val local: QueuedPhoto? = null,
    val stored: EndPhotoRead? = null,
) {
    /** 端末で処理している途中。推測した矢は矢の無いエンドにだけ入るので、処理し終えるまで的には矢を入れさせない */
    val processing: Boolean get() = result == null && !unreadable
}

private fun QueuedAnalysis.toResult() = PhotoResult(rectified, displayExtent, estimates.map { ArrowEstimate(it.x, it.y) })

/**
 * 端末の写真の、合わせる 4 点。手で合わせていなければ、自動の補正の行列から求める。
 * 無いと、的を合わせる画面が写真の中央から始まる
 */
private fun alignmentOf(analysis: QueuedAnalysis): List<Point>? {
    analysis.alignmentPoints?.let { return it.toPoints() }
    val homography = analysis.homography ?: return null
    return alignmentPointsOf(homography.flatten().toDoubleArray(), analysis.width, analysis.height)
}

/**
 * 今のエンドの写真を、端末の写真・置き場の写真から決める。写真モードでない・写真が無ければ null
 *
 * @param queued 端末に置いた写真
 * @param failedIds 処理が一時的な失敗で止まった写真
 * @param stored エンドの id から引く、置き場の写真
 */
fun endPhotoView(
    draft: ScoreDraft,
    queued: List<QueuedPhoto>,
    failedIds: Set<String>,
    stored: Map<Int, EndPhotoRead>,
): EndPhotoView? {
    if (draft.photoPhase == null) return null
    val local = queued.firstOrNull { it.gameKey == draft.photoQueueKey && it.position == draft.position }
    if (local != null) {
        val current = local.isAnalysisCurrent(analysisSettingsOf(draft))
        // 処理し直しに失敗したまま処理中の形で出すと、エンドが的を押せないまま残る。前の結果があれば
        // それを出し、無ければ読めなかった写真と同じに出して、撮り直すか手で入れてもらう
        val failed = !current && local.id in failedIds
        // 推測がまだ入っていないエンドは、今の設定で処理し直すまで処理中として出す(前の設定の推測を入れない)。
        // 入れ終えたエンドには推測が入り直らないので、前の結果を出したままにして、的を押せるようにする
        val showResult = current || failed || !draft.needsEstimatesAt(local.position)
        return EndPhotoView(
            // 合わせ直すと画像が替わるので、結果ごとに別の鍵にする
            imageKey = local.analysis?.let { "local:${local.id}:${it.hashCode()}" },
            result = local.analysis?.takeIf { showResult }?.toResult(),
            unreadable = local.unreadable || (failed && local.analysis == null),
            alignment = local.analysis?.let(::alignmentOf),
            local = local,
        )
    }
    val photo = draft.end.id?.let { stored[it] }?.takeIf { it.status == PHOTO_PROCESSED } ?: return null
    return EndPhotoView(
        imageKey = photo.displayUrl?.let { photo.imageKey() },
        result = PhotoResult(photo.rectified, photo.displayExtent, photo.estimates.map { ArrowEstimate(it.x, it.y) }),
        unreadable = false,
        alignment = photo.alignmentPoints?.toPoints(),
        stored = photo,
    )
}

/** 入力の画面が開いている間の、置き場の写真と、読んだ画像 */
class PhotoEntryModel(
    app: AppContainer,
    private val photos: Photos,
) : ScreenModel(app) {
    private val mutableStored = MutableStateFlow<Map<Int, EndPhotoRead>>(emptyMap())

    /** エンドの id から引く、送り終えた写真 */
    val stored: StateFlow<Map<Int, EndPhotoRead>> = mutableStored.asStateFlow()

    /** 読んだ画像。鍵は EndPhotoView.imageKey。今のエンドの分だけを持つ */
    val images = mutableStateMapOf<String, ImageBitmap>()
    private var showing: String? = null

    fun reloadStored(gameId: Int?) {
        if (gameId == null) return
        viewModelScope.launch {
            // 読めなければ前のまま。次に開いたときに読み直す
            val read = app.calls.attempt("ゲームの写真を読めなかった") { app.api.gamePhotos(gameId) }
            if (read is Attempt.Done) mutableStored.value = read.value.associateBy { it.endId }
        }
    }

    /** 今のエンドの画像を読む。端末の写真は、荒い画像を先に出してから表示の画像に替える */
    fun show(view: EndPhotoView?) {
        val key = view?.imageKey
        if (key == showing) return
        showing = key
        // 表示の画像は大きい(16MB)ので、前のエンドの分は持たない
        images.keys.retainAll(setOfNotNull(key))
        if (view == null || key == null) return
        viewModelScope.launch {
            val local = view.local
            if (local != null) {
                for ((file, maxPx) in listOf(photos.store.preview(local.id) to PREVIEW_MAX_PX, photos.store.display(local.id) to DISPLAY_MAX_PX)) {
                    val image = loadImageFile(file, maxPx)
                    if (showing != key) return@launch
                    if (image != null) images[key] = image
                }
            } else {
                val image = view.stored?.displayUrl?.let { app.loadStoredImage(it, DISPLAY_MAX_PX) }
                if (showing == key && image != null) images[key] = image
            }
            // 読めなければ、次に開いたときに読み直す
            if (showing == key && key !in images) showing = null
        }
    }

    /** 今のエンドの元の写真(的を手で合わせるとき)。読めなければ null */
    suspend fun original(view: EndPhotoView): ImageBitmap? {
        view.local?.let { return loadImageFile(photos.store.original(it.id), ORIGINAL_VIEW_MAX_PX) }
        return view.stored?.let { app.loadStoredOriginal(it) }
    }

    /**
     * 今のエンドの写真を、手で合わせた 4 点とゲームの今の設定で処理し直し、推測し直した矢を返す。
     * できなければ null
     */
    suspend fun realign(
        draft: ScoreDraft,
        view: EndPhotoView,
        points: List<Point>,
    ): List<ArrowEstimate>? {
        val settings = analysisSettingsOf(draft)
        return try {
            val local = view.local
            if (local != null) {
                val realigned = photos.queue.realign(local, points.map { listOf(it.x, it.y) }, settings)
                realigned.analysis?.toResult()?.estimates
            } else {
                val photo = view.stored ?: return null
                val options = AnalyzeOptions(settings.nockColor, settings.fletchColor, points, settings.targetDiameterCm)
                val written =
                    app.calls.attempt("写真を補正し直せなかった") {
                        app.api.reanalyzeStoredPhoto(photo, options, photos.cacheDir, photos::analyzeStored)
                    }
                when (written) {
                    is Attempt.Done -> {
                        mutableStored.update { it + (written.value.endId to written.value) }
                        written.value.estimates.map { ArrowEstimate(it.x, it.y) }
                    }
                    is Attempt.Failed -> null
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 写真を読めない・メモリが足りない・端末に書けない
            Log.w(TAG, "写真を補正し直せなかった", e)
            null
        }
    }
}

/** 入力の画面に重ねて開くもの */
internal enum class PhotoOverlay {
    VIEWER,
    ALIGNMENT,
}

/**
 * 入力の画面に渡す、写真モードの今のエンド。
 *
 * @property image 出す画像。読むまでは null
 * @property fillEstimates 推測を入れた扱いで矢の無いエンドに、押して推測を入れる。入れられないときは null
 */
class PhotoEntry internal constructor(
    val phase: PhotoPhase,
    val view: EndPhotoView?,
    val image: ImageBitmap?,
    val captureError: CaptureError?,
    val picker: PhotoPicker,
    val fillEstimates: (() -> Unit)?,
    private val open: (PhotoOverlay) -> Unit,
) {
    /** 処理している間は、的に矢を入れさせない。コメント・撮り直し・エンドの行き来などはできる */
    val processing: Boolean get() = view?.processing == true

    /** 撮影で、写真がまだ無い・読めなかったエンド。的の代わりに、撮るボタンを大きく出す */
    val needsCapture: Boolean get() = phase == PhotoPhase.RECORD && (view == null || view.unreadable)

    /** 的の後ろに敷く、補正できた写真 */
    val targetPhoto: TargetPhoto?
        get() {
            val extent = view?.result?.takeIf { it.rectified }?.displayExtent ?: return null
            return image?.let { TargetPhoto(it, extent) }
        }

    /** 推測し終えた写真なら、元の写真で的を手で合わせ直せる */
    val alignable: Boolean get() = view?.result != null

    /**
     * 撮影は推測した矢がエンドの本数に足りないこともあるので、最後のエンドの写真を推測し終えたら、
     * 撮り終えたとみなす(終了を目立たせる)
     */
    fun isRecordComplete(draft: ScoreDraft): Boolean = phase == PhotoPhase.RECORD && !draft.canForwardEnd && view?.result != null

    fun openViewer() = open(PhotoOverlay.VIEWER)

    fun openAlignment() = open(PhotoOverlay.ALIGNMENT)
}

/**
 * 写真モードのゲームなら、今のエンドの写真を用意する。推測した矢を今のエンドに入れ、重ねて開く画面
 * (写真を大きく見る・的を合わせる)もここで出す。写真モードでなければ null
 *
 * @param busy 記録を変えられない間(確かめている・送っている)
 */
@Composable
fun rememberPhotoEntry(
    draft: ScoreDraft,
    busy: Boolean,
): PhotoEntry? {
    val app = LocalApp.current
    val photos = app.photos ?: return null
    val phase = draft.photoPhase ?: return null
    val model = viewModel { PhotoEntryModel(app, photos) }
    val queued by photos.queue.queued.collectAsStateWithLifecycle()
    val failedIds by photos.queue.failedIds.collectAsStateWithLifecycle()
    val captureError by photos.queue.captureError.collectAsStateWithLifecycle()
    val stored by model.stored.collectAsStateWithLifecycle()
    val sent by photos.sent.collectAsStateWithLifecycle()
    var overlay by rememberSaveable { mutableStateOf<PhotoOverlay?>(null) }

    // 送り係が送り終えたら、端末の写真が消えて置き場の写真に替わる
    LaunchedEffect(draft.sheet.id, sent) { model.reloadStored(draft.sheet.id) }
    // 裏から戻ったときに、処理の続きをする
    LifecycleResumeEffect(photos) {
        photos.queue.analyzePending()
        onPauseOrDispose { }
    }

    val view = endPhotoView(draft, queued, failedIds, stored)
    LaunchedEffect(view?.imageKey) { model.show(view) }
    val image = view?.imageKey?.let { model.images[it] }

    // 写真の推測を、今のエンドの矢として入れる(人が直す下書き)。矢の無いエンドに一度だけ入れる
    // (ScoreDraft.applyEstimatesAt)ので、推測し終えたとき・エンドを開いたときのどちらでもここで入れる。
    // 保存の途中に推測し終えたら、保存が済んで busy が戻ったときに入れる
    val estimates = view?.result?.estimates.orEmpty()
    val gameKey = draft.photoQueueKey
    val position = draft.position
    LaunchedEffect(gameKey, position, estimates, busy) {
        if (estimates.isEmpty() || busy) return@LaunchedEffect
        app.drafts.edit {
            if (it.photoQueueKey == gameKey && it.position == position) it.applyEstimatesAt(position, estimates, app.clock().instant) else it
        }
    }

    /** 今のエンドの矢を外して、推測を入れ直す */
    fun replaceWith(arrows: List<ArrowEstimate>) {
        app.drafts.edit {
            if (it.photoQueueKey == gameKey && it.position == position) {
                it.resetEstimates().applyEstimatesAt(position, arrows, app.clock().instant)
            } else {
                it
            }
        }
    }

    // 推測を入れた扱いで矢の無いエンド。読み込んだエンドは全部入れた扱いなので、終了のときに処理できなかった
    // エンドもこうなる。人が全部外したエンドと見分けられないので、自動では入れず、押して入れてもらう
    val canFill = estimates.isNotEmpty() && draft.points.isEmpty() && !draft.needsEstimatesAt(position)
    val picker = photos.source.rememberPicker(onPhoto = photos.queue::capture, onFailure = photos.queue::reportCaptureError)

    when (overlay) {
        PhotoOverlay.VIEWER ->
            if (image != null) {
                PhotoViewer(
                    load = { image },
                    onClose = { overlay = null },
                )
            }
        PhotoOverlay.ALIGNMENT ->
            if (view != null) {
                AlignmentOverlay(
                    model = model,
                    draft = draft,
                    view = view,
                    onReplace = ::replaceWith,
                    onClose = { overlay = null },
                )
            }
        null -> Unit
    }
    // 出すものが無くなった(撮り直した・エンドを移った)のに、開いた印だけが残らないようにする
    val overlayGone = (overlay == PhotoOverlay.VIEWER && image == null) || (overlay == PhotoOverlay.ALIGNMENT && view == null)
    SideEffect { if (overlayGone) overlay = null }

    return PhotoEntry(
        phase = phase,
        view = view,
        image = image,
        captureError = captureError,
        picker = picker,
        fillEstimates = if (canFill && !busy) ({ replaceWith(estimates) }) else null,
        open = { overlay = it },
    )
}

/** 的を手で合わせる画面と、矢を置き換えるかの確かめ */
@Composable
private fun AlignmentOverlay(
    model: PhotoEntryModel,
    draft: ScoreDraft,
    view: EndPhotoView,
    onReplace: (List<ArrowEstimate>) -> Unit,
    onClose: () -> Unit,
) {
    val latestDraft by rememberUpdatedState(draft)
    val latestView by rememberUpdatedState(view)
    var asking by remember { mutableStateOf<CompletableDeferred<Boolean>?>(null) }
    // 合わせ直している間に結果が替わっても、開いたときの写真と 4 点で始める
    val opened = remember { view }
    PhotoAlignment(
        load = { model.original(opened) },
        initial = opened.alignment,
        onSave = { points ->
            // 矢が入っていれば、推測し直した矢で置き換えるかを聞く
            val replace = latestDraft.points.isEmpty() || CompletableDeferred<Boolean>().also { asking = it }.await()
            val arrows = model.realign(latestDraft, latestView, points)
            if (arrows != null) {
                if (replace) onReplace(arrows)
                onClose()
            }
            arrows != null
        },
        onClose = onClose,
    )
    asking?.let { ask ->
        fun answer(replace: Boolean) {
            asking = null
            ask.complete(replace)
        }
        AlertDialog(
            onDismissRequest = { answer(false) },
            text = { Text(stringResource(R.string.photo_replace_confirm)) },
            confirmButton = { TextButton(onClick = { answer(true) }) { Text(stringResource(R.string.photo_replace_yes)) } },
            dismissButton = { TextButton(onClick = { answer(false) }) { Text(stringResource(R.string.photo_replace_no)) } },
        )
    }
}

private val CaptureError.message: Int
    get() =
        when (this) {
            CaptureError.CONVERT_FAILED -> R.string.photo_convert_failed
            CaptureError.TOO_LARGE -> R.string.photo_too_large
            CaptureError.NO_CAMERA -> R.string.photo_no_camera
        }

/** 推測の結果(推測した矢の数・的を見つけられなかった)。処理を終えるまでは null */
@Composable
private fun statusText(
    view: EndPhotoView,
    endSize: Int,
): String? {
    val result = view.result ?: return null
    if (!result.rectified) return stringResource(R.string.photo_no_target)
    // 矢として入るのはエンドの本数までなので、数もそこで切る
    val count = min(result.estimates.size, endSize)
    return when {
        count == 0 -> stringResource(R.string.photo_no_estimates)
        count < endSize -> pluralStringResource(R.plurals.photo_estimates_partial, endSize, count, endSize)
        else -> pluralStringResource(R.plurals.photo_estimates, count, count)
    }
}

/**
 * 写真モードの撮影で、写真がまだ無い・読めなかったエンド。的の代わりに出し、撮ると的に替わる
 *
 * @param enabled 記録を変えられる(送っている間などでない)
 */
@Composable
fun PhotoCaptureArea(
    photo: PhotoEntry,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (photo.view?.unreadable == true) {
            ErrorText(
                text = stringResource(R.string.photo_failed),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        } else {
            Text(
                text = stringResource(R.string.photo_no_photo),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        photo.captureError?.let { ErrorText(stringResource(it.message)) }
        Button(
            onClick = photo.picker::takePhoto,
            enabled = enabled,
            modifier = Modifier.widthIn(min = 240.dp).heightIn(min = 64.dp),
        ) {
            Text(
                text = stringResource(if (photo.view == null) R.string.photo_take else R.string.photo_retake),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        OutlinedButton(
            onClick = photo.picker::pickImage,
            enabled = enabled,
            modifier = Modifier.widthIn(min = 240.dp).heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.photo_pick)) }
    }
}

/**
 * 撮ったエンドの、推測の結果と撮影のボタン。推測し終えたエンドでは「次のエンドを撮る」を主にし、進むのを
 * 忘れて前のエンドの写真を撮り直さないようにする。ゲームの最後のエンドは先が無いので、撮り直すだけにする。
 * 補正では、推測の結果だけを出す
 *
 * @param onForwardEnd 次のエンドへ進む
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhotoCaptureBar(
    photo: PhotoEntry,
    draft: ScoreDraft,
    enabled: Boolean,
    onForwardEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = photo.view ?: return
    if (photo.needsCapture) return
    val recording = photo.phase == PhotoPhase.RECORD
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        statusText(view, draft.endSize)?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (!recording) return@Column
        photo.captureError?.let { ErrorText(stringResource(it.message)) }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TextButton(
                onClick = photo.picker::pickImage,
                enabled = enabled,
            ) { Text(stringResource(R.string.photo_pick)) }
            OutlinedButton(
                onClick = photo.picker::takePhoto,
                enabled = enabled,
            ) { Text(stringResource(R.string.photo_retake)) }
            if (view.result != null && draft.canForwardEnd) {
                Button(
                    onClick = {
                        // 進めてからカメラを開く。撮った写真は、撮り終えたときに開いているエンド(進めた先)に付く
                        onForwardEnd()
                        photo.picker.takePhoto()
                    },
                    enabled = enabled,
                ) { Text(stringResource(R.string.photo_take_next)) }
            }
        }
    }
}

/**
 * 的の上に重ねる、写真の小さな絵(押すと大きく見る)・処理中の印・的を合わせる・推測した矢を入れる。
 * ズームの出る真ん中を避けて、左右の上の隅に置く
 *
 * @param enabled 記録を変えられる(送っている間などでない)
 */
@Composable
fun BoxScope.PhotoTargetOverlay(
    photo: PhotoEntry,
    enabled: Boolean,
) {
    val image = photo.image
    val shape = RoundedCornerShape(8.dp)
    Column(
        modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = stringResource(R.string.photo_open),
                contentScale = ContentScale.Crop,
                modifier =
                    Modifier
                        .size(64.dp)
                        .clip(shape)
                        .border(1.dp, MaterialTheme.colorScheme.outline, shape)
                        .clickable(role = Role.Button, onClick = photo::openViewer),
            )
        }
        if (photo.processing) {
            Row(
                modifier =
                    Modifier
                        .clip(shape)
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Text(
                    text = stringResource(R.string.photo_processing),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }
    Column(
        modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = Alignment.End,
    ) {
        if (photo.alignable) {
            FilledTonalButton(
                onClick = photo::openAlignment,
                enabled = enabled,
            ) { Text(stringResource(R.string.photo_align)) }
        }
        photo.fillEstimates?.let {
            FilledTonalButton(onClick = it) { Text(stringResource(R.string.photo_fill_estimates)) }
        }
    }
}
