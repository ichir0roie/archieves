package io.github.ichir0roie.archieves.core.vision

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

// 塗った領域の外形への楕円の当てはめ。Web の source/front/src/lib/photo/vision/ellipse.ts と揃える。
// 点の並びは、x, y の順に並べた DoubleArray で持つ

/** 楕円。a は angle(ラジアン)の向きの半径、b はそれと直交する向きの半径 */
internal class Ellipse(
    val cx: Double,
    val cy: Double,
    val a: Double,
    val b: Double,
    val angle: Double,
)

private fun cross(
    points: DoubleArray,
    o: Int,
    a: Int,
    b: Int,
): Double =
    (points[a * 2] - points[o * 2]) * (points[b * 2 + 1] - points[o * 2 + 1]) -
        (points[a * 2 + 1] - points[o * 2 + 1]) * (points[b * 2] - points[o * 2])

/** 凸包(Andrew の方法)。頂点を一周の順に */
internal fun convexHull(points: DoubleArray): DoubleArray {
    val n = points.size / 2
    val sorted =
        (0 until n).sortedWith { p, q ->
            val byX = points[p * 2].compareTo(points[q * 2])
            if (byX != 0) byX else points[p * 2 + 1].compareTo(points[q * 2 + 1])
        }
    if (n <= 2) return DoubleArray(n * 2) { points[sorted[it / 2] * 2 + it % 2] }
    val lower = IntArray(n)
    var lowerSize = 0
    for (p in sorted) {
        while (lowerSize >= 2 && cross(points, lower[lowerSize - 2], lower[lowerSize - 1], p) <= 0) lowerSize--
        lower[lowerSize++] = p
    }
    val upper = IntArray(n)
    var upperSize = 0
    for (i in n - 1 downTo 0) {
        val p = sorted[i]
        while (upperSize >= 2 && cross(points, upper[upperSize - 2], upper[upperSize - 1], p) <= 0) upperSize--
        upper[upperSize++] = p
    }
    // どちらも最後の点は、もう一方の最初の点
    val hull = DoubleArray((lowerSize - 1 + upperSize - 1) * 2)
    var k = 0
    for (i in 0 until lowerSize - 1) {
        hull[k++] = points[lower[i] * 2]
        hull[k++] = points[lower[i] * 2 + 1]
    }
    for (i in 0 until upperSize - 1) {
        hull[k++] = points[upper[i] * 2]
        hull[k++] = points[upper[i] * 2 + 1]
    }
    return hull
}

/**
 * 領域の外形の点(行ごとの左右の端など)の凸包に、楕円を当てはめる。矢・穴で欠けた所は凸包で埋まる。
 * 凸包の頂点はまばらなので、辺に沿って 3px おきに点を足してから当てはめる。当てはまらなければ null
 */
internal fun fitOuterEllipse(points: DoubleArray): Ellipse? {
    val hull = convexHull(points)
    val corners = hull.size / 2
    if (corners < 3) return null
    val steps = IntArray(corners)
    var total = 0
    for (i in 0 until corners) {
        val j = (i + 1) % corners
        val length = hypot(hull[j * 2] - hull[i * 2], hull[j * 2 + 1] - hull[i * 2 + 1])
        steps[i] = max(floor(length / 3).toInt(), 1)
        total += steps[i]
    }
    val dense = DoubleArray(total * 2)
    var n = 0
    for (i in 0 until corners) {
        val j = (i + 1) % corners
        val px = hull[i * 2]
        val py = hull[i * 2 + 1]
        val qx = hull[j * 2]
        val qy = hull[j * 2 + 1]
        for (k in 0 until steps[i]) {
            val t = k.toDouble() / steps[i]
            dense[n++] = px + (qx - px) * t
            dense[n++] = py + (qy - py) * t
        }
    }
    return fitEllipse(dense)
}

/**
 * 点に楕円を当てはめる(Fitzgibbon の直接の最小二乗を、Halir と Flusser の数値に強い形で)。
 * 数値が安定するよう、点の重心を原点に、広がりを 1 くらいにしてから解く
 */
internal fun fitEllipse(points: DoubleArray): Ellipse? {
    val n = points.size / 2
    if (n < 5) return null
    var mx = 0.0
    var my = 0.0
    for (i in 0 until n) {
        mx += points[i * 2]
        my += points[i * 2 + 1]
    }
    mx /= n
    my /= n
    var spread = 0.0
    for (i in 0 until n) {
        val dx = points[i * 2] - mx
        val dy = points[i * 2 + 1] - my
        spread += dx * dx + dy * dy
    }
    val root = sqrt(spread / n / 2)
    val s = if (root == 0.0 || root.isNaN()) 1.0 else root

    // S1 = D1ᵀD1, S2 = D1ᵀD2, S3 = D2ᵀD2(D1 = [x², xy, y²], D2 = [x, y, 1])
    val s1 = DoubleArray(9)
    val s2 = DoubleArray(9)
    val s3 = DoubleArray(9)
    val d1 = DoubleArray(3)
    val d2 = DoubleArray(3)
    for (p in 0 until n) {
        val x = (points[p * 2] - mx) / s
        val y = (points[p * 2 + 1] - my) / s
        d1[0] = x * x
        d1[1] = x * y
        d1[2] = y * y
        d2[0] = x
        d2[1] = y
        d2[2] = 1.0
        for (i in 0 until 3) {
            for (j in 0 until 3) {
                s1[i * 3 + j] += d1[i] * d1[j]
                s2[i * 3 + j] += d1[i] * d2[j]
                s3[i * 3 + j] += d2[i] * d2[j]
            }
        }
    }
    val s3Inverse = invert3(s3) ?: return null
    // T = -S3⁻¹ S2ᵀ、M = S1 + S2 T
    val t = DoubleArray(9)
    for (i in 0 until 3) {
        for (j in 0 until 3) {
            var sum = 0.0
            for (k in 0 until 3) sum += s3Inverse[i * 3 + k] * s2[j * 3 + k]
            t[i * 3 + j] = -sum
        }
    }
    val m = DoubleArray(9)
    for (i in 0 until 3) {
        for (j in 0 until 3) {
            var sum = s1[i * 3 + j]
            for (k in 0 until 3) sum += s2[i * 3 + k] * t[k * 3 + j]
            m[i * 3 + j] = sum
        }
    }
    // 楕円の拘束 4ac - b² = 1 の行列の逆を掛ける
    val reduced =
        doubleArrayOf(
            m[6] / 2,
            m[7] / 2,
            m[8] / 2,
            -m[3],
            -m[4],
            -m[5],
            m[0] / 2,
            m[1] / 2,
            m[2] / 2,
        )
    val quadratic = realEigenvectors(reduced).firstOrNull { 4 * it[0] * it[2] - it[1] * it[1] > 0 } ?: return null
    val qa = quadratic[0]
    val qb = quadratic[1]
    val qc = quadratic[2]
    val qd = t[0] * qa + t[1] * qb + t[2] * qc
    val qe = t[3] * qa + t[4] * qb + t[5] * qc
    val qf = t[6] * qa + t[7] * qb + t[8] * qc
    // 正規化した座標の円錐を、元の座標へ戻す(x' = (x - m) / s)
    val normalized =
        doubleArrayOf(
            qa,
            qb / 2,
            qd / 2,
            qb / 2,
            qc,
            qe / 2,
            qd / 2,
            qe / 2,
            qf,
        )
    val back =
        doubleArrayOf(
            1 / s,
            0.0,
            -mx / s,
            0.0,
            1 / s,
            -my / s,
            0.0,
            0.0,
            1.0,
        )
    return ellipseFromConic(congruent(normalized, back))
}

/** Nᵀ Q N */
private fun congruent(
    q: DoubleArray,
    n: DoubleArray,
): DoubleArray {
    val out = DoubleArray(9)
    for (i in 0 until 3) {
        for (j in 0 until 3) {
            var sum = 0.0
            for (k in 0 until 3) {
                for (l in 0 until 3) sum += n[k * 3 + i] * q[k * 3 + l] * n[l * 3 + j]
            }
            out[i * 3 + j] = sum
        }
    }
    return out
}

/** 逆行列。invert と違い、行列式が有限でなくても割る(Web の当てはめと同じ) */
private fun invert3(m: DoubleArray): DoubleArray? {
    val det = determinant(m)
    if (abs(det) < 1e-300) return null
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

/** 円錐(楕円)の 3x3 から、中心・半径・向き。楕円でなければ null */
private fun ellipseFromConic(q: DoubleArray): Ellipse? {
    val a = q[0]
    val b = q[1]
    val c = q[4]
    val det = a * c - b * b
    if (!(det > 0)) return null
    val cx = (b * q[5] - c * q[2]) / det
    val cy = (b * q[2] - a * q[5]) / det
    // 中心での値。楕円は (x - c)ᵀ M (x - c) = -value
    val value = q[8] + q[2] * cx + q[5] * cy
    if (!(value * a < 0)) return null
    val eigen = symmetricEigen2(a / -value, b / -value, c / -value)
    if (!(eigen.value0 > 0)) return null
    // 小さい固有値の向きが長い半径
    return Ellipse(
        cx = cx,
        cy = cy,
        a = 1 / sqrt(eigen.value0),
        b = 1 / sqrt(eigen.value1),
        angle = atan2(eigen.v10, eigen.v00),
    )
}

/**
 * 楕円を factor 倍に広げたものの形。(x - c)ᵀ M (x - c) <= 1 が中(M = [[m00, m01], [m01, m11]])
 */
internal class EllipseShape(
    ellipse: Ellipse,
    factor: Double,
) {
    private val cx = ellipse.cx
    private val cy = ellipse.cy
    val m00: Double
    val m01: Double
    val m11: Double

    init {
        val cos = cos(ellipse.angle)
        val sin = sin(ellipse.angle)
        val ia = 1 / ((ellipse.a * factor) * (ellipse.a * factor))
        val ib = 1 / ((ellipse.b * factor) * (ellipse.b * factor))
        m00 = cos * cos * ia + sin * sin * ib
        m01 = cos * sin * (ia - ib)
        m11 = sin * sin * ia + cos * cos * ib
    }

    /** 画素 (x, y) が楕円の中にあるか */
    fun contains(
        x: Int,
        y: Int,
    ): Boolean {
        val dx = x - cx
        val dy = y - cy
        return m00 * dx * dx + 2 * m01 * dx * dy + m11 * dy * dy <= 1
    }
}

/** 楕円の 3x3 の円錐行列(点 x で xᵀ C x = 0) */
internal fun conicOf(ellipse: Ellipse): DoubleArray {
    val shape = EllipseShape(ellipse, 1.0)
    val cx = ellipse.cx
    val cy = ellipse.cy
    val mcx = shape.m00 * cx + shape.m01 * cy
    val mcy = shape.m01 * cx + shape.m11 * cy
    return doubleArrayOf(
        shape.m00,
        shape.m01,
        -mcx,
        shape.m01,
        shape.m11,
        -mcy,
        -mcx,
        -mcy,
        cx * mcx + cy * mcy - 1,
    )
}

/** 楕円の、外接する軸に平行な四角の半分の幅・高さ。戻り値は [幅の半分, 高さの半分] */
internal fun ellipseHalfExtent(
    ellipse: Ellipse,
    factor: Double,
): DoubleArray {
    val a = ellipse.a * factor
    val b = ellipse.b * factor
    val cos = cos(ellipse.angle)
    val sin = sin(ellipse.angle)
    return doubleArrayOf(hypot(a * cos, b * sin), hypot(a * sin, b * cos))
}
