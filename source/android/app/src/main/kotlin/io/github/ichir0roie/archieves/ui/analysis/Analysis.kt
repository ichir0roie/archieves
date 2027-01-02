package io.github.ichir0roie.archieves.ui.analysis

import io.github.ichir0roie.archieves.api.ArrowGroup
import io.github.ichir0roie.archieves.api.ConditionScore
import io.github.ichir0roie.archieves.api.EndScoreSummary
import io.github.ichir0roie.archieves.api.GameKindOptions
import io.github.ichir0roie.archieves.api.RoundScoreSummary
import io.github.ichir0roie.archieves.api.ScoreCount
import io.github.ichir0roie.archieves.api.StatisticsQuery
import io.github.ichir0roie.archieves.core.score.VENUES
import io.github.ichir0roie.archieves.core.score.WEATHERS
import io.github.ichir0roie.archieves.core.score.WIND_DIRECTIONS
import io.github.ichir0roie.archieves.core.score.WIND_SPEEDS
import io.github.ichir0roie.archieves.core.score.targetSizeCm
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

// 統計の画面の決まり。Web の lib/monthRange.ts・lib/score/trend.ts・lib/score/analysis.ts と揃える

// ---- 期間 ----

/** 期間の選び方。CUSTOM は開始月・終了月を選ぶ */
enum class Period {
    YEAR,
    MONTH,
    ALL,
    CUSTOM,
}

/**
 * 画面で選んだ絞り込み。
 *
 * @property startMonth CUSTOM の開始月。null なら、始まりを絞らない
 * @property endMonth CUSTOM の終了月。null なら、終わりを絞らない
 * @property kinds 種別と、場所・天気・風の絞り込み(start・end は使わない)
 */
data class AnalysisFilter(
    val period: Period = Period.ALL,
    val startMonth: YearMonth? = null,
    val endMonth: YearMonth? = null,
    val kinds: StatisticsQuery = StatisticsQuery(),
) {
    /** 選び直した期間。プリセットを選んだら、選んであった月は忘れる */
    fun withPeriod(next: Period): AnalysisFilter =
        if (next == Period.CUSTOM) {
            copy(period = next)
        } else {
            copy(
                period = next,
                startMonth = null,
                endMonth = null,
            )
        }

    // 逆さの範囲は何も当たらないので、後から選んだ方に、もう片方を合わせる

    fun withStartMonth(month: YearMonth?): AnalysisFilter =
        copy(
            period = Period.CUSTOM,
            startMonth = month,
            endMonth = endMonth?.let { if (month != null && month > it) month else it },
        )

    fun withEndMonth(month: YearMonth?): AnalysisFilter =
        copy(
            period = Period.CUSTOM,
            startMonth = startMonth?.let { if (month != null && month < it) month else it },
            endMonth = month,
        )

    /** API に送る絞り込み。期間は、手元の今日から決める */
    fun query(today: LocalDate): StatisticsQuery {
        val (start, end) = periodRange(this, today)
        return kinds.copy(
            start = start,
            end = end,
        )
    }
}

/**
 * 期間の始まりと終わり(yyyy-MM-dd。どちらの日も数える)。絞らない側は null。
 * 直近 1 か月・1 年の始まりは、無い日(3/31 の 1 か月前)なら、その月の末日にする
 */
fun periodRange(
    filter: AnalysisFilter,
    today: LocalDate,
): Pair<String?, String?> =
    when (filter.period) {
        Period.ALL -> null to null
        Period.YEAR -> today.minusYears(1).toString() to today.toString()
        Period.MONTH -> today.minusMonths(1).toString() to today.toString()
        Period.CUSTOM -> filter.startMonth?.atDay(1)?.toString() to filter.endMonth?.atEndOfMonth()?.toString()
    }

// ---- 絞り込みの欄 ----

/** 絞り込みの欄。並べる順 */
enum class FilterKey {
    BOW_TYPE,
    DISTANCE,
    TARGET_TYPE,
    END_SIZE,
    ROUND_SIZE,
    GAME_SIZE,
    PLACE,
    VENUE,
    WEATHER,
    WIND_SPEED,
    WIND_DIRECTION,
}

val KIND_KEYS: List<FilterKey> =
    listOf(
        FilterKey.BOW_TYPE,
        FilterKey.DISTANCE,
        FilterKey.TARGET_TYPE,
        FilterKey.END_SIZE,
        FilterKey.ROUND_SIZE,
        FilterKey.GAME_SIZE,
    )

/** 場所・天気・風。数が多く、書いていない人には要らないので、別の窓にまとめる */
val CONDITION_KEYS: List<FilterKey> =
    listOf(
        FilterKey.PLACE,
        FilterKey.VENUE,
        FilterKey.WEATHER,
        FilterKey.WIND_SPEED,
        FilterKey.WIND_DIRECTION,
    )

/** 分析の「状況ごとの平均」の状況の名前(API の AnalysisCondition)を、絞り込みの欄にする */
fun conditionKey(condition: String): FilterKey? =
    when (condition) {
        "place" -> FilterKey.PLACE
        "venue" -> FilterKey.VENUE
        "weather" -> FilterKey.WEATHER
        "wind_speed" -> FilterKey.WIND_SPEED
        "wind_direction" -> FilterKey.WIND_DIRECTION
        else -> null
    }

/** 欄に選べる値。屋内外・天気・風は入力の画面と同じ並びで、記録にあるものだけにする */
fun GameKindOptions.valuesOf(key: FilterKey): List<String> =
    when (key) {
        FilterKey.BOW_TYPE -> bowTypes
        FilterKey.DISTANCE -> distancesM.map(Int::toString)
        FilterKey.TARGET_TYPE -> targetTypes
        FilterKey.END_SIZE -> endSizes.map(Int::toString)
        FilterKey.ROUND_SIZE -> roundSizes.map(Int::toString)
        FilterKey.GAME_SIZE -> gameSizes.map(Int::toString)
        FilterKey.PLACE -> places
        FilterKey.VENUE -> VENUES.filter { it in venues }
        FilterKey.WEATHER -> WEATHERS.filter { it in weathers }
        FilterKey.WIND_SPEED -> WIND_SPEEDS.filter { it in windSpeeds }
        FilterKey.WIND_DIRECTION -> WIND_DIRECTIONS.filter { it in windDirections }
    }

/** 欄に選んである値。選んでいなければ null */
fun StatisticsQuery.valueOf(key: FilterKey): String? =
    when (key) {
        FilterKey.BOW_TYPE -> bowType
        FilterKey.DISTANCE -> distanceM?.toString()
        FilterKey.TARGET_TYPE -> targetType
        FilterKey.END_SIZE -> endSize?.toString()
        FilterKey.ROUND_SIZE -> roundSize?.toString()
        FilterKey.GAME_SIZE -> gameSize?.toString()
        FilterKey.PLACE -> place
        FilterKey.VENUE -> venue
        FilterKey.WEATHER -> weather
        FilterKey.WIND_SPEED -> windSpeed
        FilterKey.WIND_DIRECTION -> windDirection
    }

/** 欄を選び直す。null なら、その欄では絞らない */
fun StatisticsQuery.with(
    key: FilterKey,
    value: String?,
): StatisticsQuery =
    when (key) {
        FilterKey.BOW_TYPE -> copy(bowType = value)
        FilterKey.DISTANCE -> copy(distanceM = value?.toIntOrNull())
        FilterKey.TARGET_TYPE -> copy(targetType = value)
        FilterKey.END_SIZE -> copy(endSize = value?.toIntOrNull())
        FilterKey.ROUND_SIZE -> copy(roundSize = value?.toIntOrNull())
        FilterKey.GAME_SIZE -> copy(gameSize = value?.toIntOrNull())
        FilterKey.PLACE -> copy(place = value)
        FilterKey.VENUE -> copy(venue = value)
        FilterKey.WEATHER -> copy(weather = value)
        FilterKey.WIND_SPEED -> copy(windSpeed = value)
        FilterKey.WIND_DIRECTION -> copy(windDirection = value)
    }

// ---- 点数の推移 ----

enum class TrendAxis {
    ROUND,
    END,
    POINT,
}

/**
 * グラフの 1 点。
 *
 * @property date yyyy-MM-dd
 * @property value その日の平均
 * @property count 平均を取った件数
 * @property smoothed その日までの、記録のある直近 SMOOTHING_DAYS 日ぶんの平均。一日の良し悪しを均して、流れを見る
 */
data class TrendPoint(
    val date: String,
    val value: Double,
    val count: Int,
    val smoothed: Double,
)

/** docs/analysis-methods.md の「点数の推移」と揃える */
const val SMOOTHING_DAYS = 5

private class Day(
    val date: String,
    val sum: Int,
    val denominator: Int,
    val count: Int,
)

/**
 * 日ごとの平均。ゲームごとの合計だとラウンド数・エンド数の違いで値が飛ぶので、
 * 1 ラウンド・1 エンド・1 本あたりに均して並べる
 */
fun dailyTrend(
    axis: TrendAxis,
    rounds: List<RoundScoreSummary>,
    ends: List<EndScoreSummary>,
): List<TrendPoint> {
    // 日付・合計・割る数
    val samples =
        when (axis) {
            TrendAxis.END -> ends.map { Triple(it.recordedAt, it.totalScore, 1) }
            TrendAxis.ROUND -> rounds.map { Triple(it.recordedAt, it.totalScore, 1) }
            // 1 本平均は本数で重みを付ける(本数の少ないラウンドに引っ張られない)
            TrendAxis.POINT -> rounds.filter { it.arrowCount > 0 }.map { Triple(it.recordedAt, it.totalScore, it.arrowCount) }
        }
    val days =
        samples
            .groupBy { it.first }
            .toSortedMap()
            .map { (date, day) -> Day(date, day.sumOf { it.second }, day.sumOf { it.third }, day.size) }
    return days.mapIndexed { index, day ->
        val recent = days.subList(maxOf(0, index - SMOOTHING_DAYS + 1), index + 1)
        TrendPoint(
            date = day.date,
            value = day.sum.toDouble() / day.denominator,
            count = day.count,
            smoothed = recent.sumOf { it.sum }.toDouble() / recent.sumOf { it.denominator },
        )
    }
}

private val STEP_FACTORS = listOf(1, 2, 5, 10)
private const val TICK_INTERVALS = 4

/**
 * 縦軸の目盛り。値の動く範囲だけを、きりのよい刻みで挟む(0 から描くと、練習の良し悪しの差が
 * 線の太さに埋もれる)。点は負にならないので、0 より下には伸ばさない
 *
 * @param values 一つ以上
 */
fun axisTicks(values: List<Double>): List<Double> {
    val min = values.min()
    val max = values.max()
    // 値が一つ・ほとんど同じでも、軸の幅をつぶさない
    val span = maxOf(max - min, max * 0.05, 0.4)
    val magnitude = 10.0.pow(floor(log10(span / TICK_INTERVALS)))
    val step = magnitude * STEP_FACTORS.first { it * magnitude * TICK_INTERVALS >= span }
    val first = maxOf(0, floor(min / step).toInt())
    val last = maxOf(first + 1, ceil(max / step).toInt())
    // 刻みの倍数から作り、足し算の誤差をためない
    return (first..last).map { BigDecimal(it * step).setScale(6, RoundingMode.HALF_UP).toDouble() }
}

/** 目盛りの数。要らない 0 を付けない(50・7.5・0.25) */
fun tickLabel(value: Double): String = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()

// ---- 分析 ----

/**
 * 的の上の、矢の集まり。
 *
 * @property x 中心の位置(的の直径に対する割合。左上が 0、中心が 0.5)
 * @property radius 広がりの半径(的の直径に対する割合)
 */
data class GroupOnTarget(
    val x: Double,
    val y: Double,
    val radius: Double,
)

/** 矢の集まりの中心と半径を、的の直径に対する割合に直す。位置が無ければ null */
fun groupOnTarget(group: ArrowGroup): GroupOnTarget? {
    val x = group.centerXCm ?: return null
    val y = group.centerYCm ?: return null
    val spread = group.spreadCm ?: return null
    val sizeCm = targetSizeCm(group.targetType)
    return GroupOnTarget(
        x = 0.5 + x / sizeCm,
        y = 0.5 + y / sizeCm,
        radius = spread / sizeCm,
    )
}

fun arrowPercent(
    count: Int,
    total: Int,
): Double = if (total == 0) 0.0 else count.toDouble() / total * 100

/** いちばん多い点の本数。棒の長さの基準にする */
fun maxCount(distribution: List<ScoreCount>): Int = maxOf(distribution.maxOfOrNull { it.count } ?: 0, 1)

/** 状況ごとの平均を、状況の種類でまとめる。一つの値しか無い状況は、比べられないので出さない */
fun comparableConditions(rows: List<ConditionScore>): List<Pair<String, List<ConditionScore>>> =
    rows
        .groupBy { it.condition }
        .filterValues { it.size > 1 }
        .toList()

/** 整数なら小数を付けず、そうでなければ一桁で出す */
fun compactDecimal(value: Double): String = if (value % 1.0 == 0.0) value.toLong().toString() else String.format(Locale.ROOT, "%.1f", value)

/** 矢一本の平均。0.05 点の差でも 72 本で 4 点近くになるので、小数 2 桁まで出す */
fun perArrow(average: Double): String = String.format(Locale.ROOT, "%.2f", average)
