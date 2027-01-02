package io.github.ichir0roie.archieves.ui.goal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.PracticeWeek

// Web の WeeklyArrowsChart.tsx と同じ縦横の比で描く
private const val ASPECT = 360f / 170f
private val LABEL_GAP = 5.dp
private val RIGHT_PADDING = 6.dp
private val BAR_WIDTH = 16.dp
private val BAR_CORNER = 4.dp

/** 縦軸の上限。2 等分の目盛りが整数になるよう、上から 2 桁目の位で 2 の倍数に切り上げる */
internal fun axisMax(highest: Int): Int {
    val step = generateSequence(1) { it * 10 }.first { it * 100 > highest }
    return (highest + 2 * step - 1) / (2 * step) * 2 * step
}

/**
 * 週ごとの射数の棒グラフ。目標は、その週の棒に掛かる線で出す(目標は途中で変えられるため)。
 * 棒を押すと、その週の本数と目標を下に出す
 *
 * @param weeks 古い週が先。最後が今週
 */
@Composable
fun WeeklyArrowsChart(
    weeks: List<PracticeWeek>,
    modifier: Modifier = Modifier,
) {
    if (weeks.isEmpty()) return
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val currentStyle =
        labelStyle.copy(
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Bold,
        )
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val axisColor = MaterialTheme.colorScheme.onSurfaceVariant
    val barColor = MaterialTheme.colorScheme.primary
    val goalColor = MaterialTheme.colorScheme.onSurface
    val selectedColor = MaterialTheme.colorScheme.surfaceVariant
    val description = stringResource(R.string.goal_chart_label)
    val thisWeek = stringResource(R.string.goal_chart_this_week)

    val top = axisMax(maxOf(1, weeks.maxOf { maxOf(it.arrows, it.goal ?: 0) }))
    val ticks = listOf(0, top / 2, top)
    val tickLabels = remember(measurer, top, labelStyle) { ticks.map { measurer.measure(it.toString(), labelStyle) } }
    val last = weeks.lastIndex
    val bottomLabels: List<TextLayoutResult?> =
        remember(measurer, weeks, labelStyle, thisWeek) {
            weeks.mapIndexed { index, week ->
                when {
                    (last - index) % 3 != 0 -> null
                    index == last -> measurer.measure(thisWeek, labelStyle)
                    else -> measurer.measure(monthDay(week.start), labelStyle)
                }
            }
        }
    val currentLabel = remember(measurer, weeks, currentStyle) { measurer.measure(weeks.last().arrows.toString(), currentStyle) }
    // 押した棒の位置を決めるのにも使うので、描く前に左の余白を決めておく
    val plotLeft = tickLabels.maxOf { it.size.width } + with(LocalDensity.current) { LABEL_GAP.toPx() }
    var selected by rememberSaveable(weeks.first().start) { mutableStateOf<Int?>(null) }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .aspectRatio(ASPECT)
                .semantics { contentDescription = description }
                .pointerInput(plotLeft, weeks.size) {
                    detectTapGestures { offset ->
                        val slot = (size.width - plotLeft - RIGHT_PADDING.toPx()) / weeks.size
                        val index = ((offset.x - plotLeft) / slot).toInt()
                        selected = index.takeIf { offset.x >= plotLeft && it in weeks.indices && it != selected }
                    }
                },
        ) {
            val gap = LABEL_GAP.toPx()
            val textHeight = tickLabels.first().size.height
            // 上は、今週の本数を棒の上に書く分を空ける
            val plotTop = textHeight + gap
            val plotHeight = (size.height - plotTop - textHeight - gap).coerceAtLeast(0f)
            val plotRight = size.width - RIGHT_PADDING.toPx()
            val slot = (plotRight - plotLeft) / weeks.size

            fun yOf(arrows: Int) = plotTop + (1 - arrows.toFloat() / top) * plotHeight

            /** 文字を、中心を x に合わせて置く。端の週でも、はみ出させない */
            fun centered(
                text: TextLayoutResult,
                x: Float,
            ) = (x - text.size.width / 2f).coerceIn(0f, (size.width - text.size.width).coerceAtLeast(0f))

            selected?.takeIf { it in weeks.indices }?.let {
                drawRect(
                    color = selectedColor,
                    topLeft = Offset(plotLeft + slot * it, plotTop),
                    size = Size(slot, plotHeight),
                )
            }
            ticks.forEachIndexed { index, tick ->
                val y = yOf(tick)
                drawLine(
                    color = if (tick == 0) axisColor else gridColor,
                    start = Offset(plotLeft, y),
                    end = Offset(plotRight, y),
                    strokeWidth = 1.dp.toPx(),
                )
                val label = tickLabels[index]
                drawText(
                    textLayoutResult = label,
                    topLeft = Offset(plotLeft - gap - label.size.width, y - label.size.height / 2f),
                )
            }
            val barWidth = minOf(BAR_WIDTH.toPx(), slot * 0.6f)
            weeks.forEachIndexed { index, week ->
                val left = plotLeft + slot * index
                val center = left + slot / 2
                if (week.arrows > 0) {
                    val y = yOf(week.arrows)
                    // 上の角だけを丸める。低い棒は丸みを高さに合わせる
                    val corner = CornerRadius(minOf(BAR_CORNER.toPx(), plotTop + plotHeight - y))
                    drawPath(
                        path =
                            Path().apply {
                                addRoundRect(
                                    RoundRect(
                                        rect = Rect(center - barWidth / 2, y, center + barWidth / 2, plotTop + plotHeight),
                                        topLeft = corner,
                                        topRight = corner,
                                    ),
                                )
                            },
                        color = barColor,
                    )
                }
                week.goal?.let {
                    drawLine(
                        color = goalColor,
                        start = Offset(left, yOf(it)),
                        end = Offset(left + slot, yOf(it)),
                        strokeWidth = 1.5.dp.toPx(),
                    )
                }
                if (index == last) {
                    drawText(
                        textLayoutResult = currentLabel,
                        topLeft =
                            Offset(
                                x = centered(currentLabel, center),
                                y = yOf(maxOf(week.arrows, week.goal ?: 0)) - gap - currentLabel.size.height,
                            ),
                    )
                }
                bottomLabels[index]?.let {
                    drawText(
                        textLayoutResult = it,
                        topLeft = Offset(centered(it, center), size.height - it.size.height),
                    )
                }
            }
        }
        selected?.let(weeks::getOrNull)?.let { week ->
            val start = monthDay(week.start)
            val arrows = pluralStringResource(R.plurals.goal_arrows, week.arrows, week.arrows)
            Text(
                text =
                    if (week.goal == null) {
                        stringResource(R.string.goal_chart_bar, start, arrows)
                    } else {
                        stringResource(R.string.goal_chart_bar_goal, start, arrows, week.goal)
                    },
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
