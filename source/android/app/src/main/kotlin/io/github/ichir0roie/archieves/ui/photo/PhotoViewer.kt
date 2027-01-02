package io.github.ichir0roie.archieves.ui.photo

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.ichir0roie.archieves.R
import kotlin.math.min
import kotlin.math.roundToInt

private const val MAX_VIEW_ZOOM = 8f

/** 二度押したときに切り替える倍率 */
private const val DOUBLE_TAP_ZOOM = 3f

/** 読んでいる・読めた・読めなかった写真 */
private sealed interface Shown {
    data object Loading : Shown

    data object Failed : Shown

    class Ready(
        val image: ImageBitmap,
    ) : Shown
}

/** 枠の中に、縦横の比を保って収めた大きさ(倍率 1 のときの写真) */
internal fun fitSize(
    image: ImageBitmap,
    frame: Size,
): Size {
    val scale = min(frame.width / image.width, frame.height / image.height)
    return Size(image.width * scale, image.height * scale)
}

/**
 * 写真を画面いっぱいに出す。二本の指で拡大し、指でずらして見る。二度押すと、画面に合わせた大きさと拡大を
 * 切り替える。閉じるボタンか、端末の「戻る」で閉じる
 *
 * @param load 出す写真を読む。読めなければ null
 */
@Composable
fun PhotoViewer(
    load: suspend () -> ImageBitmap?,
    onClose: () -> Unit,
) {
    val shown by produceState<Shown>(Shown.Loading, load) { value = load()?.let { Shown.Ready(it) } ?: Shown.Failed }
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        // 写真は、明るい画面でも暗い地に出す
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            when (val current = shown) {
                Shown.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                Shown.Failed ->
                    Text(
                        text = stringResource(R.string.photo_convert_failed),
                        color = Color.White,
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    )
                is Shown.Ready -> ZoomableImage(current.image)
            }
            IconButton(
                onClick = onClose,
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .safeDrawingPadding()
                        .padding(8.dp)
                        .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                        .testTag("photo-viewer-close"),
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.close),
                    tint = Color.White,
                )
            }
        }
    }
}

@Composable
private fun ZoomableImage(image: ImageBitmap) {
    var zoom by remember(image) { mutableFloatStateOf(1f) }
    var pan by remember(image) { mutableStateOf(Offset.Zero) }
    val description = stringResource(R.string.photo_viewer)

    /** 写真の端が、画面の中まで入り込まないようにする */
    fun clamp(
        next: Offset,
        nextZoom: Float,
        frame: Size,
    ): Offset {
        val fitted = fitSize(image, frame)
        val overX = ((fitted.width * nextZoom - frame.width) / 2).coerceAtLeast(0f)
        val overY = ((fitted.height * nextZoom - frame.height) / 2).coerceAtLeast(0f)
        return Offset(next.x.coerceIn(-overX, overX), next.y.coerceIn(-overY, overY))
    }

    Canvas(
        Modifier
            .fillMaxSize()
            .testTag("photo-viewer")
            .semantics { contentDescription = description }
            .pointerInput(image) {
                detectTransformGestures { centroid, drag, change, _ ->
                    val frame = Size(size.width.toFloat(), size.height.toFloat())
                    val next = (zoom * change).coerceIn(1f, MAX_VIEW_ZOOM)
                    // 指の間にある所を、倍率を変えたあとも指の間に置く
                    val around = centroid - Offset(frame.width / 2, frame.height / 2)
                    pan = clamp(around - (around - pan) * (next / zoom) + drag, next, frame)
                    zoom = next
                }
            }.pointerInput(image) {
                detectTapGestures(
                    onDoubleTap = { at ->
                        val frame = Size(size.width.toFloat(), size.height.toFloat())
                        if (zoom > 1f) {
                            zoom = 1f
                            pan = Offset.Zero
                        } else {
                            val around = at - Offset(frame.width / 2, frame.height / 2)
                            pan = clamp(around - around * DOUBLE_TAP_ZOOM, DOUBLE_TAP_ZOOM, frame)
                            zoom = DOUBLE_TAP_ZOOM
                        }
                    },
                )
            },
    ) {
        val fitted = fitSize(image, size)
        withTransform({
            translate(pan.x, pan.y)
            scale(zoom, zoom, center)
        }) {
            drawImage(
                image = image,
                dstOffset = IntOffset(((size.width - fitted.width) / 2).roundToInt(), ((size.height - fitted.height) / 2).roundToInt()),
                dstSize = IntSize(fitted.width.roundToInt(), fitted.height.roundToInt()),
            )
        }
    }
}
