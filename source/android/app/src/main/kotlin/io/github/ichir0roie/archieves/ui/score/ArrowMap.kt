package io.github.ichir0roie.archieves.ui.score

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.core.score.X_SCORE
import io.github.ichir0roie.archieves.core.score.zoneRadiusRatio
import io.github.ichir0roie.archieves.ui.RingLine
import io.github.ichir0roie.archieves.ui.ringColors
import kotlin.math.roundToInt

/**
 * 的の後ろに敷く、補正した写真。
 *
 * @property extent 的の外に写っている幅の、的の直径に対する割合(上下左右とも)
 */
class TargetPhoto(
    val image: ImageBitmap,
    val extent: Double,
)

/** 位置のある矢か。(0, 0) は位置の無い矢(かつて点数だけを入力した記録)、null は数字だけで入れた矢 */
fun hasPosition(
    x: Double?,
    y: Double?,
): Boolean = x != null && y != null && !(x == 0.0 && y == 0.0)

/**
 * 的の帯を、外側から順に重ねて描く。
 *
 * @param outlined 写真の上に重ねる。帯を塗らず、線だけを描く
 */
fun DrawScope.drawTargetRings(
    center: Offset,
    diameter: Float,
    lineWidth: Float,
    outlined: Boolean = false,
) {
    for (score in 1..X_SCORE) {
        val radius = diameter / 2 * zoneRadiusRatio(score).toFloat()
        if (!outlined) drawCircle(ringColors(score).first, radius, center)
        drawCircle(
            color = if (outlined) Color.White.copy(alpha = 0.6f) else RingLine,
            radius = radius,
            center = center,
            style = Stroke(lineWidth),
        )
    }
}

/**
 * 記録した矢の位置を、一枚の的に重ねて描く。位置の無い矢は描かない。
 *
 * @param points 矢の位置(的に対する割合。中心が 0.5)
 * @param label 読み上げの名前
 * @param photo 的の後ろに敷く補正した写真(一エンドの的)。敷いたときは帯を塗らず、線だけを描く
 */
@Composable
fun ArrowMap(
    points: List<Pair<Double?, Double?>>,
    modifier: Modifier = Modifier,
    label: String = stringResource(R.string.score_sheet_arrow_map),
    photo: TargetPhoto? = null,
) {
    Canvas(modifier.fillMaxWidth().aspectRatio(1f).semantics { contentDescription = label }) {
        val side = size.minDimension
        if (photo != null) {
            val spread = (side * (1 + 2 * photo.extent)).roundToInt()
            val offset = (-side * photo.extent).roundToInt()
            drawImage(
                image = photo.image,
                dstOffset = IntOffset(offset, offset),
                dstSize = IntSize(spread, spread),
            )
        }
        drawTargetRings(
            center = Offset(side / 2, side / 2),
            diameter = side,
            lineWidth = 0.5.dp.toPx(),
            outlined = photo != null,
        )
        val radius = (side * 0.012f).coerceAtLeast(2.dp.toPx())
        for ((x, y) in points) {
            if (x == null || y == null || !hasPosition(x, y)) continue
            val at = Offset((x * side).toFloat(), (y * side).toFloat())
            drawCircle(Color.White, radius, at)
            drawCircle(
                color = Color.Black,
                radius = radius,
                center = at,
                style = Stroke(side * 0.005f),
            )
        }
    }
}
