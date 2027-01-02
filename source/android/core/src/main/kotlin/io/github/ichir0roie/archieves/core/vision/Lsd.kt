package io.github.ichir0roie.archieves.core.vision

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// 線分の検出(LSD: Line Segment Detector)。Web の source/front/src/lib/photo/vision/lsd.ts と揃える
// (もとは OpenCV の modules/imgproc/src/lsd.cpp を移したもの)。
//
// OpenCV・Web と同じ線分を返すことを目指し、途中の計算も合わせている。
// - ぼかし(GaussianBlur)と縮小(resize の INTER_LINEAR_EXACT)は、OpenCV の 8 ビットの固定小数点の
//   計算(ビット単位で同じ結果になる)をそのまま整数でなぞる
// - 勾配の向きは cv::fastAtan2(float の多項式近似)を Float の計算でなぞる。向きのわずかな違いでも
//   領域の伸び方が変わるため。Web が Math.fround で丸めている所は Float、そうでない所は Double で計算する
// - 領域の種の順(勾配の強さのビンの降順、同じビンの中は行の順)も OpenCV の stable_sort と同じにする
// LSD_REFINE_STD では NFA を計算しない(OpenCV の実装がそうなっている)ので、log_eps は使わない。

private const val SCALE = 0.8
private const val SIGMA_SCALE = 0.6
private const val QUANT = 2.0
private const val ANG_TH = 22.5
private const val DENSITY_TH = 0.7
private const val N_BINS = 1024

private const val DEG_TO_RADS = PI / 180
private const val M_3_2_PI = (3 * PI) / 2
private const val M_2__PI = 2 * PI

// 勾配の向きが決まらない画素の印。fastAtan2 は 0〜360 度を返すので重ならない
private const val NOTDEF = -1024f

private val ATAN2_P1 = 0.9997878412794807.toFloat() * (180 / PI).toFloat()
private val ATAN2_P3 = (-0.3258083974640975).toFloat() * (180 / PI).toFloat()
private val ATAN2_P5 = 0.1555786518463281.toFloat() * (180 / PI).toFloat()
private val ATAN2_P7 = (-0.04432655554792128).toFloat() * (180 / PI).toFloat()
private val FLT_DBL_EPSILON = 2.220446049250313e-16.toFloat()

/** cv::fastAtan2(度、0〜360)。OpenCV と同じく、どの段も float で計算する */
private fun fastAtan2(
    y: Float,
    x: Float,
): Float {
    val ax = abs(x)
    val ay = abs(y)
    var a: Float
    if (ax >= ay) {
        val c = ay / (ax + FLT_DBL_EPSILON)
        val c2 = c * c
        a = (((ATAN2_P7 * c2 + ATAN2_P5) * c2 + ATAN2_P3) * c2 + ATAN2_P1) * c
    } else {
        val c = ax / (ay + FLT_DBL_EPSILON)
        val c2 = c * c
        a = 90f - (((ATAN2_P7 * c2 + ATAN2_P5) * c2 + ATAN2_P3) * c2 + ATAN2_P1) * c
    }
    if (x < 0) a = 180f - a
    if (y < 0) a = 360f - a
    return a
}

private fun angleDiffSigned(
    a: Double,
    b: Double,
): Double {
    var diff = a - b
    while (diff <= -PI) diff += M_2__PI
    while (diff > PI) diff -= M_2__PI
    return diff
}

/**
 * GaussianBlur が 8 ビットの画像に使う固定小数点のカーネル(和が 256)。
 * OpenCV の getGaussianKernelBitExact と getGaussianKernelFixedPoint_ED(誤差拡散で丸める)をなぞる
 */
private fun gaussianKernelFixed(
    n: Int,
    sigma: Double,
): IntArray {
    val scale2X = -0.125 / (sigma * sigma)
    val half = (n - 1) / 2
    val values = DoubleArray(half)
    var sum = 0.0
    var x = 1 - n
    for (i in 0 until half) {
        values[i] = exp(x * x * scale2X)
        sum += values[i]
        x += 2
    }
    sum = sum * 2 + 1
    val mul = 1 / sum
    val result = IntArray(n)
    var err = 0.0
    var total = 0
    for (i in 0 until half) {
        val adj = values[i] * mul * 256 + err
        // cvRound は偶数への丸め
        var v = jsRound(adj)
        if (abs(adj % 1) == 0.5 && v % 2 != 0) v -= 1
        err = adj - v
        result[i] = v
        result[n - 1 - i] = v
        total += v
    }
    result[half] = 256 - total * 2
    return result
}

/** cv::GaussianBlur(8 ビットの画像に使う固定小数点の実装と同じ結果) */
private fun gaussianBlur(
    src: ByteArray,
    width: Int,
    height: Int,
    ksize: Int,
    sigma: Double,
): ByteArray {
    val k = gaussianKernelFixed(ksize, sigma)
    val r = (ksize - 1) / 2
    val dst = ByteArray(width * height)
    // 横にぼかした行(小数部 8 ビット)。縦に使う ksize 行だけを、行の番号 % ksize の所に持つ
    val rows = IntArray(ksize * width)
    val ready = IntArray(ksize) { -1 }
    val colIndex = IntArray(width + 2 * r) { reflect101(it - r, width) }
    val rowSlots = IntArray(ksize)
    val acc = IntArray(width)
    for (y in 0 until height) {
        for (j in 0 until ksize) {
            val sy = reflect101(y + j - r, height)
            val slot = sy % ksize
            if (ready[slot] != sy) {
                ready[slot] = sy
                val base = slot * width
                val srow = sy * width
                for (x in 0 until width) {
                    var sum = 0
                    for (i in 0 until ksize) sum += k[i] * (src[srow + colIndex[x + i]].toInt() and 0xFF)
                    rows[base + x] = sum
                }
            }
            rowSlots[j] = slot * width
        }
        acc.fill(0)
        for (j in 0 until ksize) {
            val w = k[j]
            if (w == 0) continue
            val base = rowSlots[j]
            for (x in 0 until width) acc[x] += w * rows[base + x]
        }
        val drow = y * width
        // 小数部 16 ビットを四捨五入して 8 ビットへ
        for (x in 0 until width) dst[drow + x] = min(255, (acc[x] + 32768) ushr 16).toByte()
    }
    return dst
}

/**
 * 縮めるときの、出力の画素ごとの係数(小数部 8 ビットの固定小数点)。
 *
 * @property ofs 使う入力の画素(その右・下の隣と混ぜる)
 * @property c1 隣の画素の重み(0〜256)
 * @property clamped 元の画像の端より外へ出た所(係数を使わず端の画素をそのまま使う)
 */
private class LinearCoefficients(
    val ofs: IntArray,
    val c1: IntArray,
    val clamped: BooleanArray,
)

private fun linearCoefficients(
    dstLen: Int,
    srcLen: Int,
    inv: Double,
): LinearCoefficients {
    val ofs = IntArray(dstLen)
    val c1 = IntArray(dstLen)
    val clamped = BooleanArray(dstLen)
    for (d in 0 until dstLen) {
        val fval = inv * (d + 0.5) - 0.5
        var ival = floor(fval).toInt()
        if (ival < 0) {
            ival = 0
            clamped[d] = true
        } else if (ival >= srcLen - 1 || srcLen <= 1) {
            ival = srcLen - 1
            clamped[d] = true
        }
        ofs[d] = ival
        c1[d] = jsRound((fval - floor(fval)) * 256)
    }
    return LinearCoefficients(ofs, c1, clamped)
}

/** 入力の 1 行を、横に縮める(小数部 8 ビット) */
private fun resizeRow(
    src: ByteArray,
    srow: Int,
    cx: LinearCoefficients,
    out: IntArray,
) {
    for (d in out.indices) {
        val o = cx.ofs[d]
        if (cx.clamped[d]) {
            out[d] = (src[srow + o].toInt() and 0xFF) shl 8
        } else {
            val c1 = cx.c1[d]
            out[d] = (src[srow + o].toInt() and 0xFF) * (256 - c1) + (src[srow + o + 1].toInt() and 0xFF) * c1
        }
    }
}

/**
 * cv::resize(INTER_LINEAR_EXACT)で fx = fy = scale に縮める。
 * 係数は小数部 8 ビットの固定小数点。scale = 0.8 なら係数は 1/8 刻みで、丸めの誤差は出ない
 */
private fun resizeLinearExact(
    src: ByteArray,
    width: Int,
    height: Int,
    dstWidth: Int,
    dstHeight: Int,
    scale: Double,
): ByteArray {
    val inv = 1 / scale
    val cx = linearCoefficients(dstWidth, width, inv)
    val cy = linearCoefficients(dstHeight, height, inv)
    val dst = ByteArray(dstWidth * dstHeight)
    var bufA = IntArray(dstWidth)
    var bufB = IntArray(dstWidth)
    var rowA = -1
    var rowB = -1
    for (dy in 0 until dstHeight) {
        val o = cy.ofs[dy]
        val drow = dy * dstWidth
        if (cy.clamped[dy]) {
            if (rowA != o) {
                resizeRow(src, o * width, cx, bufA)
                rowA = o
            }
            for (x in 0 until dstWidth) dst[drow + x] = ((bufA[x] + 128) ushr 8).toByte()
            continue
        }
        if (rowA != o) {
            if (rowB == o) {
                val t = bufA
                bufA = bufB
                bufB = t
                rowA = o
                rowB = -1
            } else {
                resizeRow(src, o * width, cx, bufA)
                rowA = o
            }
        }
        if (rowB != o + 1) {
            resizeRow(src, (o + 1) * width, cx, bufB)
            rowB = o + 1
        }
        val c1 = cy.c1[dy]
        val c0 = 256 - c1
        for (x in 0 until dstWidth) {
            dst[drow + x] = min(255, (bufA[x] * c0 + bufB[x] * c1 + 32768) ushr 16).toByte()
        }
    }
    return dst
}

/**
 * 縮めた画像の上で、勾配の向きのそろった領域を伸ばし、長方形(線分)にする。
 * 領域の画素の並びは OpenCV の std::vector と同じに保つ(和の順が結果に効く)
 */
private class RegionDetector(
    private val img: ByteArray,
    private val w: Int,
    private val ht: Int,
) {
    private val prec = (PI * ANG_TH) / 180
    private val rho = QUANT / sin(prec)

    /** 勾配の向き(度)。決まらない画素は NOTDEF */
    private val deg = FloatArray(w * ht) { NOTDEF }
    private val used = ByteArray(w * ht)

    /** 領域の画素(画素の番号) */
    private var reg = IntArray(1024)
    private var regSize = 0
    private var regAngle = 0.0

    // 領域を囲む長方形(region2rect)
    private var rx1 = 0.0
    private var ry1 = 0.0
    private var rx2 = 0.0
    private var ry2 = 0.0
    private var rWidth = 0.0

    private fun pixel(i: Int): Int = img[i].toInt() and 0xFF

    private fun gradNorm(i: Int): Double {
        val da = pixel(i + w + 1) - pixel(i)
        val bc = pixel(i + 1) - pixel(i + w)
        val gx = da + bc
        val gy = da - bc
        return sqrt((gx * gx + gy * gy) / 4.0)
    }

    private fun isAligned(
        i: Int,
        theta: Double,
        tol: Double,
    ): Boolean {
        val a = deg[i]
        if (a == NOTDEF) return false
        var nTheta = theta - a * DEG_TO_RADS
        if (nTheta < 0) nTheta = -nTheta
        if (nTheta > M_3_2_PI) {
            nTheta -= M_2__PI
            if (nTheta < 0) nTheta = -nTheta
        }
        return nTheta <= tol
    }

    private fun regionGrow(
        seed: Int,
        tol: Double,
    ) {
        val one: Byte = 1
        regSize = 0
        reg[regSize++] = seed
        regAngle = deg[seed] * DEG_TO_RADS
        var sumdx = cos(regAngle).toFloat()
        var sumdy = sin(regAngle).toFloat()
        used[seed] = 1
        var r = 0
        while (r < regSize) {
            val pi = reg[r]
            val px = pi % w
            val py = (pi - px) / w
            val xMin = if (px > 0) px - 1 else 0
            val xMax = if (px < w - 1) px + 1 else w - 1
            val yMin = if (py > 0) py - 1 else 0
            val yMax = if (py < ht - 1) py + 1 else ht - 1
            for (yy in yMin..yMax) {
                for (xx in xMin..xMax) {
                    val j = yy * w + xx
                    if (used[j] != one && isAligned(j, regAngle, tol)) {
                        used[j] = 1
                        if (regSize == reg.size) reg = reg.copyOf(reg.size * 2)
                        reg[regSize++] = j
                        // OpenCV は float の角度の cos・sin を float で足し込む
                        val fa = (deg[j] * DEG_TO_RADS).toFloat()
                        sumdx += cos(fa.toDouble()).toFloat()
                        sumdy += sin(fa.toDouble()).toFloat()
                        regAngle = fastAtan2(sumdy, sumdx) * DEG_TO_RADS
                    }
                }
            }
            r++
        }
    }

    private fun region2rect(angle: Double) {
        var x = 0.0
        var y = 0.0
        var sum = 0.0
        for (r in 0 until regSize) {
            val i = reg[r]
            val px = i % w
            val py = (i - px) / w
            val weight = gradNorm(i)
            x += px * weight
            y += py * weight
            sum += weight
        }
        x /= sum
        y /= sum

        // get_theta: 慣性の主軸の向き
        var ixx = 0.0
        var iyy = 0.0
        var ixy = 0.0
        for (r in 0 until regSize) {
            val i = reg[r]
            val px = i % w
            val py = (i - px) / w
            val weight = gradNorm(i)
            val dx = px - x
            val dy = py - y
            ixx += dy * dy * weight
            iyy += dx * dx * weight
            ixy -= dx * dy * weight
        }
        val lambda = 0.5 * (ixx + iyy - sqrt((ixx - iyy) * (ixx - iyy) + 4.0 * ixy * ixy))
        val degrees =
            if (abs(ixx) > abs(iyy)) {
                fastAtan2((lambda - ixx).toFloat(), ixy.toFloat())
            } else {
                fastAtan2(ixy.toFloat(), (lambda - iyy).toFloat())
            }
        var theta = degrees * DEG_TO_RADS
        if (abs(angleDiffSigned(theta, angle)) > prec) theta += PI

        val dx = cos(theta)
        val dy = sin(theta)
        var lMin = 0.0
        var lMax = 0.0
        var wMin = 0.0
        var wMax = 0.0
        for (r in 0 until regSize) {
            val i = reg[r]
            val px = i % w
            val regdx = px - x
            val regdy = (i - px) / w - y
            val l = regdx * dx + regdy * dy
            val wd = -regdx * dy + regdy * dx
            // OpenCV と同じく else if(最大を更新したら最小は見ない)
            if (l > lMax) {
                lMax = l
            } else if (l < lMin) {
                lMin = l
            }
            if (wd > wMax) {
                wMax = wd
            } else if (wd < wMin) {
                wMin = wd
            }
        }
        rx1 = x + lMin * dx
        ry1 = y + lMin * dy
        rx2 = x + lMax * dx
        ry2 = y + lMax * dy
        rWidth = wMax - wMin
        if (rWidth < 1.0) rWidth = 1.0
    }

    private fun density(): Double = regSize / (sqrt((rx2 - rx1) * (rx2 - rx1) + (ry2 - ry1) * (ry2 - ry1)) * rWidth)

    private fun reduceRegionRadius(): Boolean {
        val seed = reg[0]
        val xc = seed % w
        val yc = (seed - xc) / w
        val radSq1 = (rx1 - xc) * (rx1 - xc) + (ry1 - yc) * (ry1 - yc)
        val radSq2 = (rx2 - xc) * (rx2 - xc) + (ry2 - yc) * (ry2 - yc)
        var radSq = if (radSq1 > radSq2) radSq1 else radSq2
        while (density() < DENSITY_TH) {
            radSq *= 0.75 * 0.75
            var r = 0
            while (r < regSize) {
                val i = reg[r]
                val px = i % w
                val py = (i - px) / w
                if ((px - xc) * (px - xc) + (py - yc) * (py - yc) > radSq) {
                    used[i] = 0
                    // 末尾と入れ替えて消す(OpenCV と同じ並びの変わり方)。入れ替えた画素を同じ位置で見直す
                    reg[r] = reg[regSize - 1]
                    regSize--
                } else {
                    r++
                }
            }
            if (regSize < 2) return false
            region2rect(regAngle)
        }
        return true
    }

    private fun refine(): Boolean {
        if (density() >= DENSITY_TH) return true

        // 種の近くの角度のばらつきから、角度の許容を狭めて領域を作り直す
        val seed = reg[0]
        val xc = seed % w
        val yc = (seed - xc) / w
        val angC = deg[seed] * DEG_TO_RADS
        var sum = 0.0
        var sSum = 0.0
        var n = 0
        for (r in 0 until regSize) {
            val i = reg[r]
            used[i] = 0
            val px = i % w
            val py = (i - px) / w
            if (sqrt(((px - xc) * (px - xc) + (py - yc) * (py - yc)).toDouble()) < rWidth) {
                val angD = angleDiffSigned(deg[i] * DEG_TO_RADS, angC)
                sum += angD
                sSum += angD * angD
                n++
            }
        }
        val meanAngle = sum / n
        val tau = 2.0 * sqrt((sSum - 2.0 * meanAngle * sum) / n + meanAngle * meanAngle)

        regionGrow(seed, tau)
        if (regSize < 2) return false
        region2rect(regAngle)
        if (density() < DENSITY_TH) return reduceRegionRadius()
        return true
    }

    /** 線分の端。[x1, y1, x2, y2, ...](縮める前の画像の px) */
    fun detect(): FloatArray {
        // ll_angle: 2x2 の差分で勾配を求める。下と右の端の 1 列は決まらない
        var maxGrad = -1.0
        var defined = 0
        for (y in 0 until ht - 1) {
            var i = y * w
            for (x in 0 until w - 1) {
                val da = pixel(i + w + 1) - pixel(i)
                val bc = pixel(i + 1) - pixel(i + w)
                val gx = da + bc
                val gy = da - bc
                val norm = sqrt((gx * gx + gy * gy) / 4.0)
                if (norm > rho) {
                    deg[i] = fastAtan2(gx.toFloat(), (-gy).toFloat())
                    if (norm > maxGrad) maxGrad = norm
                    defined++
                }
                i++
            }
        }

        // 勾配の強い順(ビンの降順)。同じビンの中は行の順で、OpenCV の stable_sort と同じ並び。
        // 向きの決まらない画素は種にならないので並べない
        val binCoef = if (maxGrad > 0) (N_BINS - 1) / maxGrad else 0.0
        val binStart = IntArray(N_BINS + 1)
        for (y in 0 until ht - 1) {
            var i = y * w
            for (x in 0 until w - 1) {
                if (deg[i] != NOTDEF) binStart[N_BINS - 1 - floor(gradNorm(i) * binCoef).toInt() + 1]++
                i++
            }
        }
        for (b in 0 until N_BINS) binStart[b + 1] += binStart[b]
        val order = IntArray(defined)
        for (y in 0 until ht - 1) {
            var i = y * w
            for (x in 0 until w - 1) {
                if (deg[i] != NOTDEF) order[binStart[N_BINS - 1 - floor(gradNorm(i) * binCoef).toInt()]++] = i
                i++
            }
        }

        val p = ANG_TH / 180
        val logNT = (5 * (log10(w.toDouble()) + log10(ht.toDouble()))) / 2 + log10(11.0)
        val minRegSize = floor(-logNT / log10(p)).toInt()

        val zero: Byte = 0
        var out = FloatArray(1024)
        var outSize = 0
        for (seed in order) {
            if (used[seed] != zero) continue
            regionGrow(seed, prec)
            if (regSize < minRegSize) continue
            region2rect(regAngle)
            if (!refine()) continue
            if (outSize + 4 > out.size) out = out.copyOf(out.size * 2)
            out[outSize++] = ((rx1 + 0.5) / SCALE).toFloat()
            out[outSize++] = ((ry1 + 0.5) / SCALE).toFloat()
            out[outSize++] = ((rx2 + 0.5) / SCALE).toFloat()
            out[outSize++] = ((ry2 + 0.5) / SCALE).toFloat()
        }
        return out.copyOf(outSize)
    }
}

/**
 * OpenCV の createLineSegmentDetector() の既定(LSD_REFINE_STD, scale 0.8, sigma_scale 0.6, quant 2.0,
 * ang_th 22.5, log_eps 0, density_th 0.7, n_bins 1024)と同じ線分を返す。戻り値は [x1, y1, x2, y2, ...]
 */
internal fun detectLineSegments(
    gray: ByteArray,
    width: Int,
    height: Int,
): FloatArray {
    val sigma = SIGMA_SCALE / SCALE
    val h = ceil(sigma * sqrt(2 * 3 * ln(10.0))).toInt()
    val blurred = gaussianBlur(gray, width, height, 1 + 2 * h, sigma)
    val w = jsRound(width * SCALE)
    val ht = jsRound(height * SCALE)
    if (w < 2 || ht < 2) return FloatArray(0)
    return RegionDetector(resizeLinearExact(blurred, width, height, w, ht, SCALE), w, ht).detect()
}
