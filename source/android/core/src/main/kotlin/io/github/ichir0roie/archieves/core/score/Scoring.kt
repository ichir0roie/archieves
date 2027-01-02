package io.github.ichir0roie.archieves.core.score

import kotlin.math.hypot
import kotlin.math.max

// 点数の決まり。Web の source/front/src/lib/score/scoreFunctions.ts と揃える。
// 同じ結果になることは source/testdata/scoring.json で確かめる

/** 矢の入った帯。X は内側の 10 で、点数は 10(X の本数は同点のときに使う) */
public const val X_SCORE: Int = 11
public const val MISS_SCORE: Int = 0
public const val MAX_RING_SCORE: Int = 10

/**
 * @property arrowRatio 矢の直径 / 的の直径
 * @property allIn インサイドアウト: 矢の円が帯に完全に入らなければ、その帯の点にしない
 * @property innerTen インナー10(コンパウンド): X の外の 10 点の帯を 9 点にする
 */
public data class ScoringRules(
    val arrowRatio: Double,
    val allIn: Boolean,
    val innerTen: Boolean,
)

/** 帯の外側の半径(的の半径に対する割合)。X は独立した帯でなく、10 の帯の内側半分 */
public fun zoneRadiusRatio(score: Int): Double =
    if (score >= X_SCORE) {
        1.0 / (MAX_RING_SCORE * 2)
    } else {
        (MAX_RING_SCORE + 1 - score).toDouble() / MAX_RING_SCORE
    }

private fun scoreAtDistance(distanceRatio: Double): Int =
    (X_SCORE downTo 1).firstOrNull { distanceRatio <= zoneRadiusRatio(it) } ?: MISS_SCORE

/**
 * 矢の中心が (x, y)(的に対する割合。中心が 0.5)にあるときの帯。線にかかった矢は高い方、
 * インサイドアウトでは低い方にする。
 */
public fun scoreAtPosition(
    x: Double,
    y: Double,
    rules: ScoringRules,
): Int {
    val distance = hypot(x - 0.5, y - 0.5)
    val radius = rules.arrowRatio / 2
    val edge = if (rules.allIn) distance + radius else max(distance - radius, 0.0)
    // 割合は的の直径に対するもの。帯の半径は的の半径に対する割合なので 2 倍する
    val score = scoreAtDistance(edge * 2)
    return if (rules.innerTen && score == MAX_RING_SCORE) MAX_RING_SCORE - 1 else score
}

/** 帯を点数にする。古い記録には、帯の分からない矢が負の値で残っている */
public fun scoreToInt(score: Int): Int = score.coerceIn(MISS_SCORE, MAX_RING_SCORE)

/** 点数表に出す文字。内側の 10 は X、外れは M */
public fun scoreToLabel(score: Int): String =
    when {
        score <= MISS_SCORE -> "M"
        score >= X_SCORE -> "X"
        else -> score.toString()
    }
