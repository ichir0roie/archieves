package io.github.ichir0roie.archieves.ui.photo

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.core.vision.Rgb
import io.github.ichir0roie.archieves.core.vision.RgbImage
import io.github.ichir0roie.archieves.core.vision.SAMPLE_IMAGE_MAX_PX
import io.github.ichir0roie.archieves.core.vision.averageColor
import io.github.ichir0roie.archieves.core.vision.sampleColor
import io.github.ichir0roie.archieves.core.vision.toHex
import io.github.ichir0roie.archieves.photo.decodeOrientedBitmap
import io.github.ichir0roie.archieves.photo.toRgbImage
import io.github.ichir0roie.archieves.ui.ErrorText
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.Muted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

// 矢の色の登録。Web の source/front/src/components/NockColorRegistration.tsx と揃える

private const val MIN_ZOOM = 1f
private const val MAX_ZOOM = 12f

/** ボタンの一回で変える倍率 */
private const val ZOOM_STEP = 1.5f

/** 押した所がこれより印に近ければ、その印(押した所)を消す(印の大きさより少し広く) */
private val REMOVE_RADIUS = 20.dp

/** 写真の上に描く印の半径 */
private val MARK_RADIUS = 9.dp

/** 写真の見え方。倍率と、ずらした量(枠の px) */
private data class View(
    val zoom: Float = 1f,
    val pan: Offset = Offset.Zero,
) {
    /** 枠の上の at を中心に、倍率を next にする(at の下にある写真の所を、倍率を変えたあとも at の下に置く) */
    fun zoomAround(
        next: Float,
        at: Offset,
    ): View {
        val clamped = next.coerceIn(MIN_ZOOM, MAX_ZOOM)
        return View(clamped, at - (at - pan) / zoom * clamped)
    }
}

/** 押した所(写真の px)と、測った色 */
private class Sample(
    val x: Double,
    val y: Double,
    val color: Rgb,
)

/** 色を測る写真。描く画像と、色を読む画素 */
private class SamplePhoto(
    val image: ImageBitmap,
    val pixels: RgbImage,
)

private fun Rgb.toColor() = Color(r, g, b)

/**
 * 矢の色登録。矢の写真を撮り、拡大してノックを押すと、その色を測る。何本かのノックを押すと、その平均を
 * 登録する(日なた・日陰の違いをならす)。測り方は core の vision の NockColor.kt
 *
 * @param onSave 測った色(#rrggbb)
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NockColorRegistration(
    onClose: () -> Unit,
    onSave: (String) -> Unit,
) {
    val source = LocalApp.current.photos?.source
    val scope = rememberCoroutineScope()
    var photo by remember { mutableStateOf<SamplePhoto?>(null) }
    var loading by remember { mutableStateOf(false) }
    var loadFailed by remember { mutableStateOf(false) }
    var view by remember { mutableStateOf(View()) }
    var samples by remember { mutableStateOf(emptyList<Sample>()) }
    var frame by remember { mutableStateOf(Size.Zero) }

    fun pick(file: File) {
        loadFailed = false
        loading = true
        scope.launch {
            // 押した所の色だけを使うので、元の写真の大きさは要らない。測り終えた写真は残さない
            val loaded =
                withContext(Dispatchers.IO) {
                    try {
                        decodeOrientedBitmap(file, SAMPLE_IMAGE_MAX_PX)?.let { SamplePhoto(it.asImageBitmap(), it.toRgbImage()) }
                    } finally {
                        file.delete()
                    }
                }
            loading = false
            if (loaded == null) {
                loadFailed = true
            } else {
                photo = loaded
                view = View()
                samples = emptyList()
            }
        }
    }
    val picker =
        source?.rememberPicker(
            onPhoto = ::pick,
            onFailure = { loadFailed = true },
        )
    val current = photo
    val registered = if (samples.isEmpty()) null else toHex(averageColor(samples.map { it.color }))

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding()) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.setup_nock_color_register),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.semantics { heading() },
                    )
                    Muted(stringResource(if (current == null) R.string.photo_nock_take_hint else R.string.photo_nock_pick_hint))
                    if (loadFailed || picker == null) {
                        ErrorText(
                            text = stringResource(if (picker == null) R.string.photo_no_camera else R.string.photo_nock_load_failed),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                }
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth().background(Color.Black),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        loading -> CircularProgressIndicator()
                        current != null ->
                            SampleFrame(
                                photo = current,
                                view = view,
                                samples = samples,
                                onView = { view = it },
                                onSamples = { samples = it },
                                onFrame = { frame = it },
                            )
                        picker != null ->
                            // 最初にすることなので、写真を撮るまでは枠の真ん中に大きく出す
                            Column(
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Button(
                                    onClick = picker::takePhoto,
                                    modifier = Modifier.widthIn(min = 240.dp).heightIn(min = 64.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.photo_nock_take),
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                }
                                Button(
                                    onClick = picker::pickImage,
                                    modifier = Modifier.widthIn(min = 240.dp).heightIn(min = 48.dp),
                                ) { Text(stringResource(R.string.photo_pick)) }
                            }
                    }
                }
                if (current != null && picker != null) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = picker::takePhoto) { Text(stringResource(R.string.photo_retake)) }
                        TextButton(onClick = picker::pickImage) { Text(stringResource(R.string.photo_pick)) }
                        val middle = Offset(frame.width / 2, frame.height / 2)
                        ZoomButton(
                            label = "−",
                            description = stringResource(R.string.photo_nock_zoom_out),
                            enabled = view.zoom > MIN_ZOOM,
                            onClick = { view = view.zoomAround(view.zoom / ZOOM_STEP, middle) },
                        )
                        TextButton(onClick = { view = View() }) { Text(stringResource(R.string.photo_nock_zoom_fit)) }
                        ZoomButton(
                            label = "+",
                            description = stringResource(R.string.photo_nock_zoom_in),
                            enabled = view.zoom < MAX_ZOOM,
                            onClick = { view = view.zoomAround(view.zoom * ZOOM_STEP, middle) },
                        )
                    }
                }
                if (current != null) {
                    // 押した所が増えても写真の枠の大きさがなるべく変わらない(押した写真が指の下から動かない)よう、
                    // 写真を撮ったら一覧の場所を取っておく
                    Column(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp).padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (samples.isEmpty()) Muted(stringResource(R.string.photo_nock_no_samples))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            samples.forEachIndexed { index, sample ->
                                val description = stringResource(R.string.photo_nock_remove_sample, index + 1)
                                InputChip(
                                    selected = false,
                                    onClick = { samples = samples.filterIndexed { i, _ -> i != index } },
                                    label = { Text("${index + 1} ×") },
                                    leadingIcon = { Swatch(sample.color.toColor(), 18) },
                                    modifier = Modifier.semantics { contentDescription = description },
                                )
                            }
                        }
                        if (registered != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                            ) {
                                Swatch(averageColor(samples.map { it.color }).toColor(), 28)
                                Text(pluralStringResource(R.plurals.photo_nock_result, samples.size, samples.size))
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onClose,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.photo_nock_cancel)) }
                    Button(
                        onClick = { registered?.let(onSave) },
                        enabled = registered != null,
                        modifier = Modifier.weight(2f).heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.photo_nock_save)) }
                }
            }
        }
    }
}

@Composable
private fun Swatch(
    color: Color,
    sizeDp: Int,
) {
    Box(
        Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(color)
            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
    )
}

@Composable
private fun ZoomButton(
    label: String,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.semantics { contentDescription = description },
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleLarge,
        )
    }
}

/**
 * 写真と、押した所の印。一本の指でずらし、二本の指で拡大する。動かさずに離すと、そこの色を測る
 * (印の近くなら、その印を消す)
 */
@Composable
private fun SampleFrame(
    photo: SamplePhoto,
    view: View,
    samples: List<Sample>,
    onView: (View) -> Unit,
    onSamples: (List<Sample>) -> Unit,
    onFrame: (Size) -> Unit,
) {
    val current =
        rememberUpdatedState(
            object {
                val view = view
                val samples = samples
                val onView = onView
                val onSamples = onSamples
            },
        )
    val textMeasurer = rememberTextMeasurer()
    val description = stringResource(R.string.photo_nock_image)
    val image = photo.image
    Canvas(
        Modifier
            .fillMaxSize()
            .testTag("nock-frame")
            .onSizeChanged { onFrame(it.toSize()) }
            .semantics { contentDescription = description }
            .pointerInput(photo) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val frame = Size(size.width.toFloat(), size.height.toFloat())
                    val fitted = fitSize(image, frame)
                    val origin = Offset((frame.width - fitted.width) / 2, (frame.height - fitted.height) / 2)
                    // 指を動かした(押しただけではない)。押しただけなら色を測る
                    var moved = false
                    var travelled = Offset.Zero
                    var lifted = false
                    while (!lifted) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.count { it.pressed }
                        if (pressed >= 2) moved = true
                        val pan = event.calculatePan()
                        travelled += pan
                        if (!moved && travelled.getDistance() > viewConfiguration.touchSlop) moved = true
                        val centroid = event.calculateCentroid(useCurrent = false)
                        if (moved && pressed > 0 && centroid.isSpecified) {
                            val now = current.value.view
                            val zoomed = now.zoomAround(now.zoom * event.calculateZoom(), centroid)
                            current.value.onView(zoomed.copy(pan = zoomed.pan + pan))
                        }
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                        lifted = pressed == 0
                    }
                    if (moved) return@awaitEachGesture
                    val now = current.value
                    val at = down.position

                    /** 写真の画素の所を、枠の上の所へ */
                    fun toFrame(sample: Sample) =
                        now.view.pan +
                            (origin + Offset((sample.x * fitted.width / image.width).toFloat(), (sample.y * fitted.height / image.height).toFloat())) *
                            now.view.zoom
                    // 印の近くを押したら、その印を消す(押し間違えた所を、拡大したまま消せる)
                    val nearest = now.samples.indices.minByOrNull { (toFrame(now.samples[it]) - at).getDistance() }
                    if (nearest != null && (toFrame(now.samples[nearest]) - at).getDistance() <= REMOVE_RADIUS.toPx()) {
                        now.onSamples(now.samples.filterIndexed { index, _ -> index != nearest })
                        return@awaitEachGesture
                    }
                    val onPhoto = ((at - now.view.pan) / now.view.zoom - origin)
                    val x = onPhoto.x.toDouble() * image.width / fitted.width
                    val y = onPhoto.y.toDouble() * image.height / fitted.height
                    if (x < 0 || y < 0 || x >= image.width || y >= image.height) return@awaitEachGesture
                    val imagePxPerScreenPx = image.width.toDouble() / (fitted.width * now.view.zoom)
                    val color = sampleColor(photo.pixels, x, y, imagePxPerScreenPx) ?: return@awaitEachGesture
                    now.onSamples(now.samples + Sample(x, y, color))
                }
            },
    ) {
        val fitted = fitSize(image, size)
        val origin = Offset((size.width - fitted.width) / 2, (size.height - fitted.height) / 2)
        withTransform({
            translate(view.pan.x, view.pan.y)
            scale(view.zoom, view.zoom, Offset.Zero)
        }) {
            drawImage(
                image = image,
                dstOffset = IntOffset(origin.x.roundToInt(), origin.y.roundToInt()),
                dstSize = IntSize(fitted.width.roundToInt(), fitted.height.roundToInt()),
                // 拡大したときに、画素の色がにじんで見えないようにする
                filterQuality = if (view.zoom > 4f) FilterQuality.None else FilterQuality.Low,
            )
        }
        samples.forEachIndexed { index, sample ->
            val at =
                view.pan +
                    (origin + Offset((sample.x * fitted.width / image.width).toFloat(), (sample.y * fitted.height / image.height).toFloat())) * view.zoom
            drawCircle(sample.color.toColor(), MARK_RADIUS.toPx(), at)
            drawCircle(Color.Black, MARK_RADIUS.toPx() + 1.dp.toPx(), at, style = Stroke(1.dp.toPx()))
            drawCircle(Color.White, MARK_RADIUS.toPx(), at, style = Stroke(2.dp.toPx()))
            val label = textMeasurer.measure((index + 1).toString(), TextStyle(color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold))
            val topLeft = Offset(at.x - label.size.width / 2f, at.y - MARK_RADIUS.toPx() - 4.dp.toPx() - label.size.height)
            drawRect(Color.Black.copy(alpha = 0.6f), topLeft - Offset(3.dp.toPx(), 0f), Size(label.size.width + 6.dp.toPx(), label.size.height.toFloat()))
            drawText(label, topLeft = topLeft)
        }
    }
}
