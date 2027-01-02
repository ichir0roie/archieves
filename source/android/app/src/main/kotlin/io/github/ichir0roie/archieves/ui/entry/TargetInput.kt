package io.github.ichir0roie.archieves.ui.entry

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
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
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.core.score.MISS_SCORE
import io.github.ichir0roie.archieves.core.score.ScoringRules
import io.github.ichir0roie.archieves.core.score.SheetPoint
import io.github.ichir0roie.archieves.core.score.X_SCORE
import io.github.ichir0roie.archieves.core.score.scoreAtPosition
import io.github.ichir0roie.archieves.core.score.scoreToLabel
import io.github.ichir0roie.archieves.core.score.zoneRadiusRatio
import io.github.ichir0roie.archieves.ui.RingLine
import io.github.ichir0roie.archieves.ui.ringColors
import io.github.ichir0roie.archieves.ui.score.TargetPhoto
import io.github.ichir0roie.archieves.ui.score.drawTargetRings
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// 的を押して矢を入れる。決まりは Web の TargetCircleInput.tsx・arrowPress.ts と揃える

/** 的の周りの余白。的は枠の下に寄せ、上に空いた所へズームを出す。外れは余白か、的の外へ狙う点を動かして入れる */
private val FACE_PADDING = 24.dp

/** 的の上に描く矢の印の、最小の直径。実寸は 1〜2px で見えない。点数は実寸の円で決める */
private val MIN_ARROW_MARK = 8.dp

/** エンドが満ちたあと、印からこの距離まで外して押しても、その矢を掴む(指は印より太い) */
private val GRAB_RADIUS = 28.dp

/** 掴んだ矢を、指がこれより動かずに離したら、タップとみなして外す */
private val TAP_SLOP = 6.dp

/**
 * 狙い方。
 *
 * @property lensZoom 押しているあいだのズームの倍率
 * @property aimDivisor 狙う点は、指の動きの 1/aimDivisor だけ動く(指より細かく狙える)
 * @property lensSizeRatio ズームの円の直径の、枠の横幅に対する割合
 * @property alwaysShowSight 押していないあいだも、ズームの出る所にサイトを出しておく
 */
data class AimSettings(
    val lensZoom: Float = 4f,
    val aimDivisor: Float = 3f,
    val lensSizeRatio: Float = 0.5f,
    val alwaysShowSight: Boolean = false,
)

private data class Press(
    /** 押した所。指の動きはここから測る */
    val finger: Offset,
    /** 狙う点の動き始め。新しい矢は押した所、掴んだ矢はその矢の今の位置 */
    val origin: Offset,
    /** 狙う点(ズームの中央) */
    val aim: Offset,
    /** エンドが満ちたあとに掴んだ矢の番号。新しい矢を入れるときは null */
    val moving: Int?,
)

/** 枠の中の的の置き方(px) */
private class Face(
    size: Size,
    padding: Float,
) {
    val width = size.width
    val diameter = max(min(size.width, size.height) - padding * 2, 0f)
    val center = Offset(size.width / 2, size.height - padding - diameter / 2)
    val top = center.y - diameter / 2

    /** 的そのものに対する割合(中心が 0.5)。的の外は 0〜1 の外の値のまま返す */
    fun toTarget(position: Offset): Pair<Double, Double> =
        if (diameter == 0f) {
            0.5 to 0.5
        } else {
            0.5 + (position.x - center.x).toDouble() / diameter to 0.5 + (position.y - center.y).toDouble() / diameter
        }

    /** 矢の位置(px)。位置の無い矢(数字だけで入れた矢・古い記録の 0,0)は null */
    fun toOffset(point: SheetPoint): Offset? {
        val x = point.x ?: return null
        val y = point.y ?: return null
        if (x == 0.0 && y == 0.0) return null
        return Offset(center.x + ((x - 0.5) * diameter).toFloat(), center.y + ((y - 0.5) * diameter).toFloat())
    }
}

/**
 * @param points 今のエンドの矢
 * @param locked 入れられない(送っている間など)
 * @param photo 的の後ろに敷く、補正した写真(写真モード)。敷いたときは帯を塗らず、線だけを描く
 */
@Composable
fun TargetInput(
    points: List<SheetPoint>,
    rules: ScoringRules,
    isEndFull: Boolean,
    locked: Boolean,
    aim: AimSettings,
    onAdd: (score: Int, x: Double, y: Double) -> Unit,
    onMove: (index: Int, score: Int, x: Double, y: Double) -> Unit,
    onRemove: (index: Int) -> Unit,
    modifier: Modifier = Modifier,
    photo: TargetPhoto? = null,
) {
    var press by remember { mutableStateOf<Press?>(null) }
    // 押している間に変わった値を、押し始めに掴んだ古い値で扱わない
    val current =
        rememberUpdatedState(
            object {
                val points = points
                val rules = rules
                val isEndFull = isEndFull
                val locked = locked
                val aim = aim
                val onAdd = onAdd
                val onMove = onMove
                val onRemove = onRemove
            },
        )
    val textMeasurer = rememberTextMeasurer()
    val lensBackground = MaterialTheme.colorScheme.surface
    val lensBorder = MaterialTheme.colorScheme.outline
    val idleSight = MaterialTheme.colorScheme.onBackground
    val description = stringResource(R.string.entry_target)

    Canvas(
        modifier =
            modifier
                .fillMaxSize()
                .testTag("target")
                .semantics { contentDescription = description }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val now = current.value
                        val face = Face(Size(size.width.toFloat(), size.height.toFloat()), FACE_PADDING.toPx())
                        // 満ちるまでは、押すと新しい矢を入れる(まとまった矢のすぐ横にも重ねて入れられる)。
                        // 満ちたら、押した近くの矢を掴む
                        val moving =
                            when {
                                now.locked -> return@awaitEachGesture
                                now.isEndFull ->
                                    nearestPoint(face, now.points, down.position, max(GRAB_RADIUS.toPx(), (now.rules.arrowRatio * face.diameter).toFloat()))
                                        ?: return@awaitEachGesture
                                else -> null
                            }
                        val origin = moving?.let { face.toOffset(now.points[it]) } ?: down.position
                        var pressed = Press(down.position, origin, origin, moving)
                        down.consume()
                        press = pressed
                        try {
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                pressed = pressed.copy(aim = pressed.origin + (change.position - pressed.finger) / current.value.aim.aimDivisor)
                                press = pressed
                                // 離したかどうかは、consume する前に見る(consume したあとは、離したことにならない)
                                val released = change.changedToUp()
                                change.consume()
                                if (!released) continue
                                val latest = current.value
                                if (latest.locked) break
                                val (x, y) = face.toTarget(pressed.aim)
                                val score = if (face.diameter == 0f) MISS_SCORE else scoreAtPosition(x, y, latest.rules)
                                when {
                                    moving == null -> latest.onAdd(score, x, y)
                                    (change.position - pressed.finger).getDistance() < TAP_SLOP.toPx() -> latest.onRemove(moving)
                                    else -> latest.onMove(moving, score, x, y)
                                }
                                break
                            }
                        } finally {
                            press = null
                        }
                    }
                },
    ) {
        val face = Face(size, FACE_PADDING.toPx())
        if (face.diameter == 0f) return@Canvas
        val pressed = press
        val arrowPx = (rules.arrowRatio * face.diameter).toFloat()
        // 動かしている矢は、狙う点に描く
        val marks = points.mapIndexedNotNull { index, point -> if (pressed?.moving == index) pressed.aim else face.toOffset(point) }

        // 写真は的の外まで写っているので、枠からはみ出す分を切る
        clipRect { drawFace(face.center, face.diameter, photo) }
        marks.forEach { drawArrowMark(it, max(arrowPx, MIN_ARROW_MARK.toPx()), 2.dp.toPx()) }

        // ズームは的の上の余白の中央に置いたまま動かさない。見る所をいつも同じにして、慣れれば目を動かさずに狙える
        val lensRadius = face.width * aim.lensSizeRatio / 2
        val lensCenter = Offset(face.center.x, face.top / 2)
        val sightRadius = arrowPx * aim.lensZoom / 2
        if (pressed == null) {
            if (aim.alwaysShowSight) drawSight(lensCenter, sightRadius, idleSight)
            return@Canvas
        }
        val (x, y) = face.toTarget(pressed.aim)
        val score = scoreAtPosition(x, y, rules)
        val (ring, ink) = ringColors(score)
        val lens = Path().apply { addOval(Rect(lensCenter, lensRadius)) }
        // 影の代わりに、外に薄い縁を重ねる
        drawCircle(Color.Black.copy(alpha = 0.18f), lensRadius + 3.dp.toPx(), lensCenter)
        drawCircle(lensBackground, lensRadius, lensCenter)
        clipPath(lens) {
            // 狙う点がズームの中央に来るよう、枠の中身を倍率で描く
            fun zoomed(position: Offset) = lensCenter + (position - pressed.aim) * aim.lensZoom
            drawFace(zoomed(face.center), face.diameter * aim.lensZoom, photo)
            // ズームの中では矢を実寸の倍率で描き、帯の線とのかかり具合が見えるようにする
            marks.forEach { drawArrowMark(zoomed(it), arrowPx * aim.lensZoom, 2.dp.toPx()) }
            // 十字は、下の帯の色を反転した色(帯と同じ色で埋もれないように)
            drawSight(lensCenter, sightRadius, Color(1f - ring.red, 1f - ring.green, 1f - ring.blue))
            drawScoreChip(textMeasurer, scoreToLabel(score), ring, ink, Offset(lensCenter.x, lensCenter.y + lensRadius - 8.dp.toPx()))
        }
        drawCircle(lensBorder, lensRadius, lensCenter, style = Stroke(2.dp.toPx()))
    }
}

/** 押した所にいちばん近い、掴める距離の中の矢。同じ所に重なった矢は、上に描かれている後の矢 */
private fun nearestPoint(
    face: Face,
    points: List<SheetPoint>,
    finger: Offset,
    reach: Float,
): Int? {
    var nearest: Int? = null
    var nearestDistance = reach
    points.forEachIndexed { index, point ->
        val distance = face.toOffset(point)?.let { (it - finger).getDistance() } ?: return@forEachIndexed
        if (distance <= nearestDistance) {
            nearest = index
            nearestDistance = distance
        }
    }
    return nearest
}

/** 帯は高い点ほど内側。外の帯から順に重ねる。写真があれば写真を敷いて、帯は線だけにする */
private fun DrawScope.drawFace(
    center: Offset,
    diameter: Float,
    photo: TargetPhoto?,
) {
    if (photo == null) {
        for (score in 1..X_SCORE) {
            val radius = (diameter * zoneRadiusRatio(score) / 2).toFloat()
            drawCircle(ringColors(score).first, radius, center)
            drawCircle(RingLine, radius, center, style = Stroke(1.dp.toPx()))
        }
        return
    }
    val spread = diameter * (1 + 2 * photo.extent).toFloat()
    drawImage(
        image = photo.image,
        dstOffset = IntOffset((center.x - spread / 2).roundToInt(), (center.y - spread / 2).roundToInt()),
        dstSize = IntSize(spread.roundToInt(), spread.roundToInt()),
    )
    drawTargetRings(
        center = center,
        diameter = diameter,
        lineWidth = 1.dp.toPx(),
        outlined = true,
    )
}

private fun DrawScope.drawArrowMark(
    center: Offset,
    diameter: Float,
    lineWidth: Float,
) {
    drawCircle(Color.White, diameter / 2, center)
    drawCircle(Color.Black, diameter / 2, center, style = Stroke(lineWidth))
}

/** 狙う点のサイト。円はここに置く矢の太さで、円が帯の線にかかれば高い方の点(インサイドアウトなら低い方)になる */
private fun DrawScope.drawSight(
    center: Offset,
    radius: Float,
    color: Color,
) {
    val line = 2.dp.toPx()
    val arm = radius + 8.dp.toPx()
    drawCircle(color, radius, center, style = Stroke(line))
    drawLine(color, Offset(center.x - arm, center.y), Offset(center.x + arm, center.y), line)
    drawLine(color, Offset(center.x, center.y - arm), Offset(center.x, center.y + arm), line)
}

/** @param bottomCenter チップの下の辺の中央 */
private fun DrawScope.drawScoreChip(
    textMeasurer: TextMeasurer,
    label: String,
    ring: Color,
    ink: Color,
    bottomCenter: Offset,
) {
    val text = textMeasurer.measure(label, TextStyle(color = ink, fontSize = 18.sp, fontWeight = FontWeight.Bold))
    val chip = Size(max(text.size.width + 16.dp.toPx(), 36.dp.toPx()), text.size.height + 4.dp.toPx())
    val topLeft = Offset(bottomCenter.x - chip.width / 2, bottomCenter.y - chip.height)
    val corner = CornerRadius(chip.height / 2)
    drawRoundRect(ring, topLeft, chip, corner)
    drawRoundRect(RingLine, topLeft, chip, corner, style = Stroke(1.dp.toPx()))
    drawText(text, topLeft = Offset(bottomCenter.x - text.size.width / 2f, topLeft.y + 2.dp.toPx()))
}
