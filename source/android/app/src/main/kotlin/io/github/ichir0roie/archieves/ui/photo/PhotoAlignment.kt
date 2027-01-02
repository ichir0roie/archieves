package io.github.ichir0roie.archieves.ui.photo

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.core.score.zoneRadiusRatio
import io.github.ichir0roie.archieves.core.vision.Point
import io.github.ichir0roie.archieves.core.vision.applyHomography
import io.github.ichir0roie.archieves.core.vision.defaultAlignment
import io.github.ichir0roie.archieves.core.vision.handlesFromPoints
import io.github.ichir0roie.archieves.core.vision.handlesHomography
import io.github.ichir0roie.archieves.core.vision.handlesToPoints
import io.github.ichir0roie.archieves.core.vision.moveHandles
import io.github.ichir0roie.archieves.ui.ErrorText
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// 写真の的を手で合わせる画面。Web の source/front/src/components/PhotoAlignment.tsx と揃える

/** 点を掴める、指からの距離。これより遠くを押すと、全体を動かす。指で狙える大きさ(48dp の的)より広く取る */
private val GRAB_RADIUS = 44.dp

/** 動かしている点の周りを出す拡大鏡の倍率と大きさ */
private const val LENS_ZOOM = 3f
private val LENS_SIZE = 140.dp

/** 輪を描くときの、円の分け方 */
private const val RING_STEPS = 96

/**
 * ガイドに描く線: 1 点の外(的の縁。上・右・下・左の点を置く線)・7 点の外(赤の外)・9 点の外(金の外)。
 * 全部の輪を描くと細かすぎて印刷の線と見比べにくい
 */
private val GUIDE_SCORES = listOf(1, 7, 9)

// 写真の上に描くので、画面の明るさ(テーマ)によらない色にする。明るい所でも暗い所でも見えるよう、黒で縁取る
private val GuideColor = Color(0xFFFFEB3B)
private val GuideOutline = Color.Black.copy(alpha = 0.7f)

/** 読んでいる・読めた・読めなかった元の写真 */
private sealed interface Original {
    data object Loading : Original

    data object Failed : Original

    class Ready(
        val image: ImageBitmap,
    ) : Original
}

private class Drag(
    /** 掴んだ点(0〜3 は上・右・下・左)。null なら全体を動かす */
    val index: Int?,
    val finger: Offset,
    val start: List<Point>,
)

/**
 * 写真の的を手で合わせる。元の写真の上に、的の縁(1 点の外)に置く上・右・下・左の 4 点を出し、そこから求めた
 * 的の輪と十字線を重ねて描く。
 *
 * - 点を動かすと、その点だけが動く。ほかの三点は動かさない
 * - 点の無い所をなぞると、全体を動かす
 *
 * 縁に置いた点も、縁に沿ってずれていると中の輪がずれる。十字線の交わる所が的の中心に来れば、斜めも合う。
 * 輪が印刷の線に重なったら、保存すると補正し直す。
 *
 * @param load 元の写真を読む。読めなければ null
 * @param initial 最初の 4 点(元の写真の幅・高さに対する割合)。無ければ写真の中央に置く
 * @param onSave 4 点で補正し直す。できなければ false(画面に残って、もう一度押せる)
 */
@Composable
fun PhotoAlignment(
    load: suspend () -> ImageBitmap?,
    initial: List<Point>?,
    onSave: suspend (List<Point>) -> Boolean,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val original by produceState<Original>(Original.Loading) { value = load()?.let { Original.Ready(it) } ?: Original.Failed }
    var moved by remember { mutableStateOf<List<Point>?>(null) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var showSteps by rememberSaveable { mutableStateOf(true) }
    val image = (original as? Original.Ready)?.image
    // 4 点は写真の px で持つ(点の並びが凸かどうかは、縦横の比を保った所で見る)
    val placed =
        remember(image) {
            image?.let {
                initial?.let { points -> handlesFromPoints(points, it.width, it.height) }
                    ?: handlesFromPoints(defaultAlignment(it.width, it.height), it.width, it.height)
            }
        }
    val handles = moved ?: placed
    val usable = handles?.let(::handlesHomography) != null

    fun save() {
        val current = handles ?: return
        val size = image ?: return
        val points = handlesToPoints(current, size.width, size.height) ?: return
        if (saving) return
        saving = true
        failed = false
        scope.launch {
            val ok = onSave(points)
            saving = false
            if (!ok) failed = true
        }
    }

    Dialog(
        // 補正し直している間は、端末の「戻る」でも閉じない
        onDismissRequest = { if (!saving) onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding()) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.photo_align),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f).semantics { heading() },
                        )
                        TextButton(onClick = { showSteps = !showSteps }) {
                            Text(stringResource(if (showSteps) R.string.photo_align_steps_hide else R.string.photo_align_steps_show))
                        }
                    }
                    if (showSteps) {
                        val steps = listOf(R.string.photo_align_step_1, R.string.photo_align_step_2, R.string.photo_align_step_3)
                        steps.forEachIndexed { index, step ->
                            Text(
                                text = "${index + 1}. ${stringResource(step)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (handles != null && !usable) {
                        ErrorText(
                            text = stringResource(R.string.photo_align_invalid),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    if (failed) {
                        ErrorText(
                            text = stringResource(R.string.photo_align_failed),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                }
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth().background(Color.Black),
                    contentAlignment = Alignment.Center,
                ) {
                    val current = handles
                    when {
                        original == Original.Loading -> CircularProgressIndicator()
                        image == null || current == null ->
                            Text(
                                text = stringResource(R.string.photo_convert_failed),
                                color = Color.White,
                                modifier = Modifier.padding(24.dp),
                            )
                        else ->
                            AlignmentFrame(
                                image = image,
                                handles = current,
                                locked = saving,
                                onChange = { moved = it },
                            )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onClose,
                        enabled = !saving,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.photo_align_cancel)) }
                    Button(
                        onClick = ::save,
                        enabled = usable && !saving,
                        modifier = Modifier.weight(2f).heightIn(min = 48.dp),
                    ) { Text(stringResource(if (saving) R.string.photo_align_saving else R.string.photo_align_save)) }
                }
            }
        }
    }
}

/** 写真を枠に収めて描く所 */
private fun imageRect(
    image: ImageBitmap,
    frame: Size,
): Rect {
    val fitted = fitSize(image, frame)
    return Rect(Offset((frame.width - fitted.width) / 2, (frame.height - fitted.height) / 2), fitted)
}

/** 元の写真と、掴む 4 点・的の輪・十字線。動かしている点の周りは、指に隠れない上の方に拡大して出す */
@Composable
private fun AlignmentFrame(
    image: ImageBitmap,
    handles: List<Point>,
    locked: Boolean,
    onChange: (List<Point>) -> Unit,
) {
    var drag by remember { mutableStateOf<Drag?>(null) }
    val current =
        rememberUpdatedState(
            object {
                val handles = handles
                val locked = locked
                val onChange = onChange
            },
        )
    val textMeasurer = rememberTextMeasurer()
    val labels =
        listOf(
            stringResource(R.string.photo_align_top),
            stringResource(R.string.photo_align_right),
            stringResource(R.string.photo_align_bottom),
            stringResource(R.string.photo_align_left),
        )
    val description = stringResource(R.string.photo_align_frame)
    Canvas(
        Modifier
            .fillMaxSize()
            .testTag("alignment-frame")
            .semantics { contentDescription = description }
            .pointerInput(image) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val now = current.value
                    if (now.locked) return@awaitEachGesture
                    val rect = imageRect(image, Size(size.width.toFloat(), size.height.toFloat()))

                    fun toScreen(point: Point) =
                        Offset(
                            rect.left + (point.x / image.width * rect.width).toFloat(),
                            rect.top + (point.y / image.height * rect.height).toFloat(),
                        )
                    var nearest: Int? = null
                    var nearestDistance = GRAB_RADIUS.toPx()
                    now.handles.forEachIndexed { index, handle ->
                        val distance = (toScreen(handle) - down.position).getDistance()
                        if (distance <= nearestDistance) {
                            nearest = index
                            nearestDistance = distance
                        }
                    }
                    val started = Drag(nearest, down.position, now.handles)
                    down.consume()
                    drag = started
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            val moved = change.position - started.finger
                            val released = change.changedToUp()
                            change.consume()
                            val delta = Point(moved.x.toDouble() / rect.width * image.width, moved.y.toDouble() / rect.height * image.height)
                            current.value.onChange(moveHandles(started.start, started.index, delta))
                            if (released) break
                        }
                    } finally {
                        drag = null
                    }
                }
            },
    ) {
        val rect = imageRect(image, size)

        fun toScreen(point: Point) =
            Offset(
                rect.left + (point.x / image.width * rect.width).toFloat(),
                rect.top + (point.y / image.height * rect.height).toFloat(),
            )
        drawImage(
            image = image,
            dstOffset = IntOffset(rect.left.roundToInt(), rect.top.roundToInt()),
            dstSize = IntSize(rect.width.roundToInt(), rect.height.roundToInt()),
        )
        val on = handles.map(::toScreen)
        val homography = handlesHomography(handles)
        // 的の縦と横の直径(縁から縁まで)。射影でも直線のまま写るので、向かい合う点を結ぶ
        guideLine(on[0], on[2])
        guideLine(on[3], on[1])
        if (homography != null) {
            for (score in GUIDE_SCORES) {
                val radius = zoneRadiusRatio(score) / 2
                val ring = Path()
                for (step in 0..RING_STEPS) {
                    val angle = step.toDouble() / RING_STEPS * PI * 2
                    val at = toScreen(applyHomography(homography, Point(0.5 + radius * cos(angle), 0.5 + radius * sin(angle))))
                    if (step == 0) ring.moveTo(at.x, at.y) else ring.lineTo(at.x, at.y)
                }
                drawPath(ring, GuideOutline, style = Stroke(4.dp.toPx()))
                drawPath(ring, GuideColor, style = Stroke(2.dp.toPx()))
            }
            val center = toScreen(applyHomography(homography, Point(0.5, 0.5)))
            drawCircle(GuideOutline, 10.dp.toPx(), center, style = Stroke(4.dp.toPx()))
            drawCircle(GuideColor, 10.dp.toPx(), center, style = Stroke(2.dp.toPx()))
        }
        val dragging = drag?.index
        on.forEachIndexed { index, at ->
            // 動かしている点は小さくして、下の線を見せる
            val radius = if (dragging == index) 7.dp.toPx() else 10.dp.toPx()
            drawCircle(GuideColor, radius, at)
            drawCircle(Color.Black, radius, at, style = Stroke(2.dp.toPx()))
            drawHandleLabel(textMeasurer, labels[index], at)
        }
        if (dragging != null) drawLens(image, rect, on[dragging])
    }
}

private fun DrawScope.guideLine(
    from: Offset,
    to: Offset,
) {
    drawLine(GuideOutline, from, to, 4.dp.toPx())
    drawLine(GuideColor, from, to, 2.dp.toPx())
}

private fun DrawScope.drawHandleLabel(
    textMeasurer: TextMeasurer,
    label: String,
    at: Offset,
) {
    val style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Bold)
    val text = textMeasurer.measure(label, style.copy(color = GuideColor))
    val topLeft = Offset(at.x - text.size.width / 2f, at.y - 14.dp.toPx() - text.size.height)
    // 写真の明るい所でも読めるよう、黒い地を敷く
    drawRoundRect(
        color = GuideOutline,
        topLeft = topLeft - Offset(4.dp.toPx(), 0f),
        size = Size(text.size.width + 8.dp.toPx(), text.size.height.toFloat()),
        cornerRadius = CornerRadius(4.dp.toPx()),
    )
    drawText(text, topLeft = topLeft)
}

/** 動かしている点の周りの拡大鏡。指に隠れないよう枠の上の端に、点が左にあれば右へ、右にあれば左へ寄せて出す */
private fun DrawScope.drawLens(
    image: ImageBitmap,
    rect: Rect,
    active: Offset,
) {
    val radius = LENS_SIZE.toPx() / 2
    val margin = 12.dp.toPx()
    val center = Offset(if (active.x < size.width / 2) size.width - radius - margin else radius + margin, radius + margin)
    val lens = Path().apply { addOval(Rect(center, radius)) }
    drawCircle(Color.Black, radius, center)
    clipPath(lens) {
        val topLeft = center - (active - rect.topLeft) * LENS_ZOOM
        drawImage(
            image = image,
            dstOffset = IntOffset(topLeft.x.roundToInt(), topLeft.y.roundToInt()),
            dstSize = IntSize((rect.width * LENS_ZOOM).roundToInt(), (rect.height * LENS_ZOOM).roundToInt()),
        )
        // 点の置かれる所
        val arm = 12.dp.toPx()
        drawLine(GuideColor, center - Offset(arm, 0f), center + Offset(arm, 0f), 1.dp.toPx())
        drawLine(GuideColor, center - Offset(0f, arm), center + Offset(0f, arm), 1.dp.toPx())
    }
    drawCircle(Color.White, radius, center, style = Stroke(2.dp.toPx()))
}
