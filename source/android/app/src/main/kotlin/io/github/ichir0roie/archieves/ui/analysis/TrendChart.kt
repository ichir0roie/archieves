package io.github.ichir0roie.archieves.ui.analysis

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.oneDecimal
import kotlin.math.ceil
import kotlin.math.roundToInt

private const val ASPECT = 1.6f
private val LABEL_GAP = 6.dp
private val RIGHT_PADDING = 10.dp
private val DOT_RADIUS = 4.dp
private val SELECTED_DOT_RADIUS = 6.dp

/** 日付(yyyy-MM-dd)を「12/27」にする。どの言語でも同じ書き方 */
private fun monthDay(date: String): String = "${date.substring(5, 7).toInt()}/${date.substring(8, 10).toInt()}"

/** 押した点の中身。読み上げの名前にも使う */
@Composable
private fun pointText(point: TrendPoint): String =
    stringResource(
        R.string.analysis_chart_point,
        monthDay(point.date),
        oneDecimal(point.value),
        point.count,
        oneDecimal(point.smoothed),
    )

/**
 * 日ごとの平均を点で、直近の記録日ぶんの平均を線で描く。点を押すと、その日の中身を下に出す
 * (はじめは一番新しい日)。
 *
 * @param points 古い日が先。一つ以上
 * @param axisLabel 軸の名前(「ラウンド平均」など)。読み上げに使う
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrendChart(
    points: List<TrendPoint>,
    axisLabel: String,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val lineColor = MaterialTheme.colorScheme.primary
    val surfaceColor = MaterialTheme.colorScheme.surface
    // その日の平均は薄い点にして、線(直近の平均)を目立たせる
    val dayColor = lerp(surfaceColor, lineColor, 0.6f)

    val ticks = remember(points) { axisTicks(points.map { it.value }) }
    val tickLabels = remember(measurer, ticks, labelStyle) { ticks.map { measurer.measure(tickLabel(it), labelStyle) } }
    val dateLabels = remember(measurer, points, labelStyle) { points.map { measurer.measure(monthDay(it.date), labelStyle) } }
    var selected by remember(points) { mutableIntStateOf(points.lastIndex) }
    val selectedPoint = points[selected.coerceIn(points.indices)]
    // 押した点を決めるのにも使うので、描く前に左右の余白を決めておく
    val density = LocalDensity.current
    val plotLeft = tickLabels.maxOf { it.size.width } + with(density) { LABEL_GAP.toPx() }
    val rightPadding = with(density) { RIGHT_PADDING.toPx() }
    val description = stringResource(R.string.analysis_chart_label, axisLabel) + "\n" + pointText(points.last())

    /** index 番目の点の横の位置。一つだけなら真ん中 */
    fun xOf(
        index: Int,
        width: Float,
    ): Float {
        val inner = width - plotLeft - rightPadding
        return plotLeft + if (points.size == 1) inner / 2 else inner * index / (points.size - 1)
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .aspectRatio(ASPECT)
                .semantics { contentDescription = description }
                .pointerInput(points, plotLeft) {
                    detectTapGestures { offset ->
                        val inner = size.width - plotLeft - rightPadding
                        selected =
                            if (points.size == 1 || inner <= 0) {
                                0
                            } else {
                                ((offset.x - plotLeft) / inner * (points.size - 1)).roundToInt().coerceIn(points.indices)
                            }
                    }
                },
        ) {
            val textHeight = tickLabels.first().size.height
            // 上下の端の目盛りの数が切れないよう、文字の半分を空ける
            val plotTop = textHeight / 2f
            val plotBottom = size.height - textHeight * 1.5f - LABEL_GAP.toPx()
            val plotRight = size.width - rightPadding
            val low = ticks.first()
            val high = ticks.last()

            fun yOf(value: Double) = plotTop + ((high - value) / (high - low)).toFloat() * (plotBottom - plotTop)

            ticks.forEachIndexed { index, tick ->
                val y = yOf(tick)
                drawLine(
                    color = gridColor,
                    start = Offset(plotLeft, y),
                    end = Offset(plotRight, y),
                    strokeWidth = 1.dp.toPx(),
                )
                val label = tickLabels[index]
                drawText(
                    textLayoutResult = label,
                    topLeft = Offset(plotLeft - LABEL_GAP.toPx() - label.size.width, y - label.size.height / 2f),
                )
            }
            if (points.size > 1) {
                val line = Path()
                points.forEachIndexed { index, point ->
                    val x = xOf(index, size.width)
                    val y = yOf(point.smoothed)
                    if (index == 0) line.moveTo(x, y) else line.lineTo(x, y)
                }
                drawPath(
                    path = line,
                    color = lineColor,
                    style =
                        Stroke(
                            width = 3.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                )
            }
            points.forEachIndexed { index, point ->
                val at = Offset(xOf(index, size.width), yOf(point.value))
                val isSelected = index == selected
                val radius = if (isSelected) SELECTED_DOT_RADIUS.toPx() else DOT_RADIUS.toPx()
                // 線や隣の点に重なっても見分けられるよう、地の色で縁を取る
                drawCircle(surfaceColor, radius + 1.dp.toPx(), at)
                drawCircle(if (isSelected) lineColor else dayColor, radius, at)
            }
            // 日付が重ならない数に間引く。新しい日を必ず出したいので、右端から数える
            val labelWidth = dateLabels.maxOf { it.size.width } + LABEL_GAP.toPx() * 2
            val fitting = ((plotRight - plotLeft) / labelWidth).toInt().coerceAtLeast(1)
            val labelEvery = ceil(points.size / fitting.toFloat()).toInt().coerceAtLeast(1)
            points.indices.forEach { index ->
                if ((points.lastIndex - index) % labelEvery != 0) return@forEach
                val label = dateLabels[index]
                val x = xOf(index, size.width)
                val left = if (points.size > 1 && index == points.lastIndex) x - label.size.width else x - label.size.width / 2f
                drawText(
                    textLayoutResult = label,
                    topLeft =
                        Offset(
                            x = left.coerceIn(0f, (size.width - label.size.width).coerceAtLeast(0f)),
                            y = size.height - label.size.height,
                        ),
                )
            }
        }
        Text(
            text = pointText(selectedPoint),
            style = MaterialTheme.typography.bodySmall,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Legend(stringResource(R.string.analysis_chart_legend_day)) {
                Box(Modifier.size(8.dp).background(dayColor, CircleShape))
            }
            Legend(pluralStringResource(R.plurals.analysis_chart_legend_smoothed, SMOOTHING_DAYS, SMOOTHING_DAYS)) {
                Box(Modifier.size(width = 16.dp, height = 3.dp).background(lineColor, RoundedCornerShape(2.dp)))
            }
        }
    }
}

@Composable
private fun Legend(
    text: String,
    mark: @Composable () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        mark()
        Muted(text)
    }
}
