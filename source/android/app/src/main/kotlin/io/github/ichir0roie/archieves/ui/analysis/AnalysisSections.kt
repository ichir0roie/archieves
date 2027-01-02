package io.github.ichir0roie.archieves.ui.analysis

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.ArrowGroup
import io.github.ichir0roie.archieves.api.ScoreAnalysis
import io.github.ichir0roie.archieves.api.ScoreStatistics
import io.github.ichir0roie.archieves.core.score.MAX_RING_SCORE
import io.github.ichir0roie.archieves.core.score.scoreToLabel
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.SectionTitle
import io.github.ichir0roie.archieves.ui.entry.bowLabel
import io.github.ichir0roie.archieves.ui.entry.targetLabel
import io.github.ichir0roie.archieves.ui.oneDecimal
import io.github.ichir0roie.archieves.ui.score.drawTargetRings
import kotlin.math.abs
import kotlin.math.roundToInt

// 統計の一枚ずつ。まとめの数(StatCard)と、改善のための分析(手法と式の説明は docs/analysis-methods.md)

/** 平均を大きく、最小・最大・中央値・件数を小さく出す */
@Composable
fun StatCard(
    title: String,
    stats: ScoreStatistics,
) {
    Panel {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = number(stats.average),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.alignByBaseline(),
                )
                Muted(
                    text = stringResource(R.string.analysis_average_unit),
                    modifier = Modifier.alignByBaseline(),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Metric(R.string.analysis_metric_min, number(stats.min?.toDouble()))
            Metric(R.string.analysis_metric_max, number(stats.max?.toDouble()))
            Metric(R.string.analysis_metric_median, number(stats.median))
            Metric(R.string.analysis_metric_count, stats.count.toString())
        }
    }
}

@Composable
private fun number(value: Double?): String = value?.let(::compactDecimal) ?: stringResource(R.string.none)

@Composable
private fun RowScope.Metric(
    label: Int,
    value: String,
) {
    Column(
        Modifier
            .weight(1f)
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Muted(stringResource(label))
        Text(
            text = value,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/**
 * 横棒のグラフの一行。
 *
 * @property ratio 棒の長さ(0〜1)
 * @property note 値の横に小さく添える文(本数など)
 */
data class BarRow(
    val label: String,
    val ratio: Double,
    val value: String,
    val note: String? = null,
)

private val BAR_HEIGHT = 12.dp
private val BAR_COLUMN_GAP = 10.dp
private val BAR_ROW_GAP = 6.dp
private val BAR_MIN_WIDTH = 48.dp
private val BAR_LABEL_MAX_WIDTH = 144.dp

/**
 * 見出し・棒・値を一行ずつ並べた横棒のグラフ。見出しと値の幅を全部の行で揃え、残りを棒に使う。
 * 値は文字で出すので、棒は読み上げない
 */
@Composable
fun BarList(
    rows: List<BarRow>,
    modifier: Modifier = Modifier,
) {
    val barColor = MaterialTheme.colorScheme.primary
    val noteStyle =
        SpanStyle(
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = MaterialTheme.typography.bodySmall.fontSize,
            fontWeight = FontWeight.Normal,
        )
    Layout(
        content = {
            for (row in rows) {
                Text(
                    text = row.label,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Box(
                    Modifier.drawBehind {
                        drawRoundRect(
                            color = barColor,
                            size = Size(size.width * row.ratio.coerceIn(0.0, 1.0).toFloat(), size.height),
                            cornerRadius = CornerRadius(3.dp.toPx()),
                        )
                    },
                )
                Text(
                    text =
                        buildAnnotatedString {
                            append(row.value)
                            row.note?.let {
                                append(" ")
                                withStyle(noteStyle) { append(it) }
                            }
                        },
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        },
        modifier = modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val columnGap = BAR_COLUMN_GAP.roundToPx()
        val rowGap = BAR_ROW_GAP.roundToPx()
        val values = rows.indices.map { measurables[it * 3 + 2].measure(Constraints(maxWidth = width / 2)) }
        val valueWidth = values.maxOfOrNull { it.width } ?: 0
        // 長い見出し(場所の名前など)は折り返して、棒の幅を残す
        val labelLimit = (width - valueWidth - BAR_MIN_WIDTH.roundToPx() - columnGap * 2).coerceIn(0, BAR_LABEL_MAX_WIDTH.roundToPx())
        val labels = rows.indices.map { measurables[it * 3].measure(Constraints(maxWidth = labelLimit)) }
        val labelWidth = labels.maxOfOrNull { it.width } ?: 0
        val barWidth = (width - labelWidth - valueWidth - columnGap * 2).coerceAtLeast(0)
        val bars = rows.indices.map { measurables[it * 3 + 1].measure(Constraints.fixed(barWidth, BAR_HEIGHT.roundToPx())) }
        val heights = rows.indices.map { maxOf(labels[it].height, bars[it].height, values[it].height) }
        layout(width, heights.sum() + rowGap * (rows.size - 1).coerceAtLeast(0)) {
            var top = 0
            for (index in rows.indices) {
                val height = heights[index]
                labels[index].placeRelative(0, top + (height - labels[index].height) / 2)
                bars[index].placeRelative(labelWidth + columnGap, top + (height - bars[index].height) / 2)
                values[index].placeRelative(labelWidth + barWidth + columnGap * 2, top + (height - values[index].height) / 2)
                top += height + rowGap
            }
        }
    }
}

/** 改善のための分析。矢が一本も無ければ何も出さない */
@Composable
fun AnalysisSections(analysis: ScoreAnalysis) {
    if (analysis.arrowCount == 0) return
    val conditions = comparableConditions(analysis.conditions)

    Section(
        title = stringResource(R.string.analysis_distribution_title),
        lead = stringResource(R.string.analysis_distribution_lead),
    ) {
        val most = maxCount(analysis.distribution)
        Panel {
            BarList(
                analysis.distribution.map {
                    BarRow(
                        label = scoreToLabel(it.score),
                        ratio = it.count.toDouble() / most,
                        value = stringResource(R.string.analysis_distribution_count, it.count),
                        note = stringResource(R.string.analysis_percent, arrowPercent(it.count, analysis.arrowCount).roundToInt()),
                    )
                },
            )
        }
    }

    Section(
        title = stringResource(R.string.analysis_groups_title),
        lead = stringResource(R.string.analysis_groups_lead),
    ) {
        for (group in analysis.groups) {
            ArrowGroupCard(group)
        }
    }

    if (analysis.steadiness.isNotEmpty()) {
        Section(
            title = stringResource(R.string.analysis_steadiness_title),
            lead = stringResource(R.string.analysis_steadiness_lead),
        ) {
            Panel {
                for (row in analysis.steadiness) {
                    Column {
                        Muted(stringResource(R.string.analysis_steadiness_end_size, row.endSize, row.endCount))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                text = stringResource(R.string.analysis_steadiness_range, compactDecimal(row.lower), compactDecimal(row.upper)),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.alignByBaseline(),
                            )
                            Muted(
                                text = stringResource(R.string.analysis_steadiness_average, oneDecimal(row.average)),
                                modifier = Modifier.alignByBaseline(),
                            )
                        }
                    }
                }
            }
        }
    }

    // 一エンドしか無ければ、順番ごとに比べられない
    if (analysis.byEnd.size > 1) {
        Section(
            title = stringResource(R.string.analysis_by_end_title),
            lead = stringResource(R.string.analysis_by_end_lead),
        ) {
            Panel {
                analysis.halves?.let {
                    Text(stringResource(R.string.analysis_by_end_halves, perArrow(it.first), perArrow(it.second)))
                }
                BarList(
                    analysis.byEnd.map {
                        BarRow(
                            label = stringResource(R.string.analysis_by_end_number, it.number),
                            ratio = it.averageScore / MAX_RING_SCORE,
                            value = perArrow(it.averageScore),
                            note = stringResource(R.string.analysis_arrows, it.arrowCount),
                        )
                    },
                )
            }
        }
    }

    if (conditions.isNotEmpty()) {
        Section(
            title = stringResource(R.string.analysis_by_condition_title),
            lead = stringResource(R.string.analysis_by_condition_lead),
        ) {
            for ((condition, rows) in conditions) {
                val key = conditionKey(condition)
                Panel {
                    Text(
                        text = key?.let { stringResource(it.nameRes) } ?: condition,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    BarList(
                        rows.map {
                            BarRow(
                                label = key?.let { filterKey -> optionLabel(filterKey, it.value) } ?: it.value,
                                ratio = it.averageScore / MAX_RING_SCORE,
                                value = perArrow(it.averageScore),
                                note = stringResource(R.string.analysis_arrows, it.arrowCount),
                            )
                        },
                    )
                }
            }
        }
    }
}

/**
 * 分析の一節。
 *
 * @param lead 何が分かるか
 */
@Composable
private fun Section(
    title: String,
    lead: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier.padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SectionTitle(
            text = title,
            modifier = Modifier.semantics { heading() },
        )
        Muted(lead)
        content()
    }
}

/** 一つの弓・距離・的の、矢の集まりの中心と広がり。直すのが照準か射形かを言葉で添える */
@Composable
fun ArrowGroupCard(group: ArrowGroup) {
    val separator = stringResource(R.string.condition_separator)
    val onTarget = groupOnTarget(group)
    Panel {
        Column {
            Text(
                text =
                    listOfNotNull(
                        group.bowType?.let { bowLabel(it) },
                        stringResource(R.string.setup_distance_value, group.distanceM),
                        targetLabel(group.targetType),
                    ).joinToString(separator),
                fontWeight = FontWeight.Bold,
            )
            Muted(
                pluralStringResource(
                    R.plurals.analysis_group_average,
                    group.arrowCount,
                    oneDecimal(group.averageScore),
                    group.arrowCount,
                ),
            )
        }
        if (onTarget == null) {
            Muted(stringResource(R.string.analysis_group_no_positions))
            return@Panel
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GroupTarget(
                group = onTarget,
                modifier = Modifier.size(GROUP_TARGET_SIZE),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GroupValue(
                    label = stringResource(R.string.analysis_group_center),
                    value =
                        listOfNotNull(
                            offsetText(group.centerXCm, R.string.analysis_group_right, R.string.analysis_group_left),
                            offsetText(group.centerYCm, R.string.analysis_group_low, R.string.analysis_group_high),
                        ).ifEmpty { listOf(stringResource(R.string.analysis_group_no_offset)) }.joinToString(separator),
                )
                GroupValue(
                    label = stringResource(R.string.analysis_group_spread),
                    value = stringResource(R.string.analysis_group_radius, oneDecimal(group.spreadCm ?: 0.0)),
                )
            }
        }
        Text(
            text =
                when (group.isOffCenter) {
                    null -> stringResource(R.string.analysis_group_too_few, group.positionedCount)
                    true -> stringResource(R.string.analysis_group_off_center)
                    false -> stringResource(R.string.analysis_group_on_center)
                },
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** 中心のずれの、横か縦の分。右と下が正(cm)。0.05cm に満たなければ、ずれていない */
@Composable
private fun offsetText(
    cm: Double?,
    positive: Int,
    negative: Int,
): String? =
    if (cm == null || abs(cm) < 0.05) {
        null
    } else {
        stringResource(if (cm > 0) positive else negative, oneDecimal(abs(cm)))
    }

@Composable
private fun GroupValue(
    label: String,
    value: String,
) {
    Column {
        Muted(label)
        Text(
            text = value,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

private val GROUP_TARGET_SIZE = 128.dp

// 的の直径を 100 とした枠。的の外に集まりがはみ出しても見えるよう、周りに余白を付ける
private const val TARGET_UNITS = 100f
private const val TARGET_MARGIN_UNITS = 6f

/** 集まりの中心と広がりを重ねた的 */
@Composable
private fun GroupTarget(
    group: GroupOnTarget,
    modifier: Modifier = Modifier,
) {
    val label = stringResource(R.string.analysis_group_map)
    Canvas(modifier.clipToBounds().semantics { contentDescription = label }) {
        val unit = size.minDimension / (TARGET_UNITS + TARGET_MARGIN_UNITS * 2)
        val diameter = unit * TARGET_UNITS
        val origin = unit * TARGET_MARGIN_UNITS
        drawTargetRings(
            center = Offset(size.minDimension / 2, size.minDimension / 2),
            diameter = diameter,
            lineWidth = 0.5.dp.toPx(),
        )
        val center = Offset(origin + (group.x * diameter).toFloat(), origin + (group.y * diameter).toFloat())
        val radius = (group.radius * diameter).toFloat()
        // どの帯の上でも見えるよう、白い線に黒い線を重ねる。的は暗い配色でも同じ色なので、色を変えない
        drawCircle(
            color = Color.White,
            radius = radius,
            center = center,
            style = Stroke(unit * 2.4f),
        )
        drawCircle(
            color = Color.Black,
            radius = radius,
            center = center,
            style =
                Stroke(
                    width = unit,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(unit * 3, unit * 2)),
                ),
        )
        drawCircle(Color.White, unit * 2.2f, center)
        drawCircle(
            color = Color.Black,
            radius = unit * 2.2f,
            center = center,
            style = Stroke(unit * 0.9f),
        )
    }
}
