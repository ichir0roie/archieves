package io.github.ichir0roie.archieves.core.vision

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

// 写真の処理で使う、小さな行列の計算。Web の source/front/src/lib/photo/vision/matrix.ts と揃える。
// 3x3 は行の順に 9 個の数(DoubleArray)で持つ

/**
 * JavaScript の Math.round(.5 は正の無限大の側へ)。kotlin.math.round は .5 を偶数へ丸めるので使わない。
 * NaN は 0 にする
 */
internal fun jsRound(x: Double): Int {
    val below = floor(x)
    return (if (x - below >= 0.5) below + 1.0 else below).toInt()
}

/**
 * 2 つの数の二乗和の平方根。V8 の Math.hypot と同じ手順(大きい方で割ってから、Kahan の和)で求め、
 * Web と最後の桁まで同じ値にする。長さを 3 で割って切り捨てる所などで、最後の桁が結果を分けるため
 */
internal fun hypot(
    x: Double,
    y: Double,
): Double {
    val ax = abs(x)
    val ay = abs(y)
    if (ax == Double.POSITIVE_INFINITY || ay == Double.POSITIVE_INFINITY) return Double.POSITIVE_INFINITY
    if (ax.isNaN() || ay.isNaN()) return Double.NaN
    val largest = if (ay > ax) ay else ax
    if (largest == 0.0) return 0.0
    val nx = ax / largest
    val ny = ay / largest
    return sqrt(nx * nx + ny * ny) * largest
}

/** 3 つの数の二乗和の平方根(V8 の Math.hypot と同じ手順) */
internal fun hypot(
    x: Double,
    y: Double,
    z: Double,
): Double {
    val ax = abs(x)
    val ay = abs(y)
    val az = abs(z)
    if (ax == Double.POSITIVE_INFINITY || ay == Double.POSITIVE_INFINITY || az == Double.POSITIVE_INFINITY) {
        return Double.POSITIVE_INFINITY
    }
    if (ax.isNaN() || ay.isNaN() || az.isNaN()) return Double.NaN
    val largest = max(ax, max(ay, az))
    if (largest == 0.0) return 0.0
    var sum = 0.0
    var compensation = 0.0
    for (value in doubleArrayOf(ax, ay, az)) {
        val n = value / largest
        val summand = n * n - compensation
        val preliminary = sum + summand
        compensation = (preliminary - sum) - summand
        sum = preliminary
    }
    return sqrt(sum) * largest
}

internal fun multiply(
    a: DoubleArray,
    b: DoubleArray,
): DoubleArray {
    val out = DoubleArray(9)
    for (r in 0 until 3) {
        for (c in 0 until 3) {
            out[r * 3 + c] = a[r * 3] * b[c] + a[r * 3 + 1] * b[3 + c] + a[r * 3 + 2] * b[6 + c]
        }
    }
    return out
}

internal fun multiplyAll(
    a: DoubleArray,
    b: DoubleArray,
    c: DoubleArray,
): DoubleArray = multiply(multiply(a, b), c)

internal fun transpose(m: DoubleArray): DoubleArray =
    doubleArrayOf(
        m[0],
        m[3],
        m[6],
        m[1],
        m[4],
        m[7],
        m[2],
        m[5],
        m[8],
    )

internal fun determinant(m: DoubleArray): Double =
    m[0] * (m[4] * m[8] - m[5] * m[7]) -
        m[1] * (m[3] * m[8] - m[5] * m[6]) +
        m[2] * (m[3] * m[7] - m[4] * m[6])

/** 逆行列。特異なら null */
internal fun invert(m: DoubleArray): DoubleArray? {
    val det = determinant(m)
    if (!det.isFinite() || abs(det) < 1e-300) return null
    return doubleArrayOf(
        (m[4] * m[8] - m[5] * m[7]) / det,
        (m[2] * m[7] - m[1] * m[8]) / det,
        (m[1] * m[5] - m[2] * m[4]) / det,
        (m[5] * m[6] - m[3] * m[8]) / det,
        (m[0] * m[8] - m[2] * m[6]) / det,
        (m[2] * m[3] - m[0] * m[5]) / det,
        (m[3] * m[7] - m[4] * m[6]) / det,
        (m[1] * m[6] - m[0] * m[7]) / det,
        (m[0] * m[4] - m[1] * m[3]) / det,
    )
}

internal fun apply(
    m: DoubleArray,
    x: Double,
    y: Double,
    z: Double,
): DoubleArray =
    doubleArrayOf(
        m[0] * x + m[1] * y + m[2] * z,
        m[3] * x + m[4] * y + m[5] * z,
        m[6] * x + m[7] * y + m[8] * z,
    )

/** 点を射影で写す。戻り値は [x, y] */
internal fun project(
    m: DoubleArray,
    x: Double,
    y: Double,
): DoubleArray {
    val v = apply(m, x, y, 1.0)
    return doubleArrayOf(v[0] / v[2], v[1] / v[2])
}

internal fun diagonal(
    a: Double,
    b: Double,
    c: Double,
): DoubleArray =
    doubleArrayOf(
        a,
        0.0,
        0.0,
        0.0,
        b,
        0.0,
        0.0,
        0.0,
        c,
    )

/**
 * 3x3 の(対称とは限らない)行列の、実数の固有ベクトル(長さ 1)。複素数の固有値の分は返さない。
 * 特性多項式の実根ごとに、A - λI の行の外積で零空間を求める
 */
internal fun realEigenvectors(m: DoubleArray): List<DoubleArray> {
    val trace = m[0] + m[4] + m[8]
    val minors = m[0] * m[4] - m[1] * m[3] + m[0] * m[8] - m[2] * m[6] + m[4] * m[8] - m[5] * m[7]
    val det = determinant(m)
    // λ^3 - trace λ^2 + minors λ - det = 0
    val roots = cubicRealRoots(-trace, minors, -det)
    val vectors = ArrayList<DoubleArray>(3)
    for (root in roots) {
        val rows =
            arrayOf(
                doubleArrayOf(m[0] - root, m[1], m[2]),
                doubleArrayOf(m[3], m[4] - root, m[5]),
                doubleArrayOf(m[6], m[7], m[8] - root),
            )
        var best: DoubleArray? = null
        var bestNorm = 0.0
        for (i in 0 until 3) {
            val v = cross(rows[i], rows[(i + 1) % 3])
            val norm = hypot(v[0], v[1], v[2])
            if (norm > bestNorm) {
                best = v
                bestNorm = norm
            }
        }
        if (best == null || bestNorm == 0.0) continue
        vectors.add(doubleArrayOf(best[0] / bestNorm, best[1] / bestNorm, best[2] / bestNorm))
    }
    return vectors
}

private fun cross(
    a: DoubleArray,
    b: DoubleArray,
): DoubleArray = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])

/** x^3 + a x^2 + b x + c = 0 の実根 */
private fun cubicRealRoots(
    a: Double,
    b: Double,
    c: Double,
): DoubleArray {
    val p = b - (a * a) / 3
    val q = (2 * a * a * a) / 27 - (a * b) / 3 + c
    val shift = -a / 3
    val discriminant = (q * q) / 4 + (p * p * p) / 27
    // 根が重なるときに誤差で複素数に振れないよう、判別式の 0 の近くは重根とみなす
    val tolerance = 1e-12 * max(1.0, max(abs((q * q) / 4), abs((p * p * p) / 27)))
    if (discriminant > tolerance) {
        val s = sqrt(discriminant)
        return doubleArrayOf(cbrt(-q / 2 + s) + cbrt(-q / 2 - s) + shift)
    }
    if (abs(p) < 1e-300) return doubleArrayOf(shift)
    if (discriminant >= -tolerance) {
        val u = cbrt(-q / 2)
        return doubleArrayOf(2 * u + shift, -u + shift)
    }
    val r = 2 * sqrt(-p / 3)
    val phi = acos(max(-1.0, min(1.0, (3 * q) / (p * r))))
    return DoubleArray(3) { k -> r * cos((phi - 2 * PI * k) / 3) + shift }
}

/**
 * 2x2 の対称行列の固有値(小さい順)と固有ベクトル。vRC は、固有ベクトルを列に並べた行列の R 行 C 列
 * (列 0 が小さい方の固有値、列 1 が大きい方。numpy の eigh と同じ並び)
 */
internal class SymmetricEigen2(
    val value0: Double,
    val value1: Double,
    val v00: Double,
    val v01: Double,
    val v10: Double,
    val v11: Double,
)

/** 2x2 の対称行列 [[a, b], [b, c]] の固有値と固有ベクトル */
internal fun symmetricEigen2(
    a: Double,
    b: Double,
    c: Double,
): SymmetricEigen2 {
    val mean = (a + c) / 2
    val radius = hypot((a - c) / 2, b)
    val value0 = mean - radius
    val value1 = mean + radius
    // 大きい方の固有値の向き。b が 0 なら軸の向き
    var ux: Double
    var uy: Double
    if (abs(b) > 1e-300) {
        ux = value1 - c
        uy = b
    } else if (a >= c) {
        ux = 1.0
        uy = 0.0
    } else {
        ux = 0.0
        uy = 1.0
    }
    val norm = hypot(ux, uy)
    ux /= norm
    uy /= norm
    return SymmetricEigen2(
        value0 = value0,
        value1 = value1,
        v00 = -uy,
        v01 = ux,
        v10 = ux,
        v11 = uy,
    )
}

/**
 * 4 組の対応で from を to へ写す射影(cv2.getPerspectiveTransform)。h33 = 1 とした 8 元の連立方程式を、
 * 部分ピボットのガウスの消去法で解く。点は x, y の順に並べた 8 個の数。決まらなければ null
 */
internal fun perspectiveTransform(
    from: DoubleArray,
    to: DoubleArray,
): DoubleArray? {
    val rows = ArrayList<DoubleArray>(8)
    for (i in 0 until 4) {
        val x = from[i * 2]
        val y = from[i * 2 + 1]
        val u = to[i * 2]
        val v = to[i * 2 + 1]
        rows.add(doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y, u))
        rows.add(doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y, v))
    }
    for (col in 0 until 8) {
        var pivot = col
        for (row in col + 1 until 8) {
            if (abs(rows[row][col]) > abs(rows[pivot][col])) pivot = row
        }
        if (abs(rows[pivot][col]) < 1e-12) return null
        val swapped = rows[col]
        rows[col] = rows[pivot]
        rows[pivot] = swapped
        for (row in 0 until 8) {
            if (row == col) continue
            val factor = rows[row][col] / rows[col][col]
            for (k in col until 9) rows[row][k] -= factor * rows[col][k]
        }
    }
    return DoubleArray(9) { i -> if (i < 8) rows[i][8] / rows[i][i] else 1.0 }
}
