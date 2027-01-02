package io.github.ichir0roie.archieves.core.vision

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

// 写真の処理で使う、画素の処理。Web の source/front/src/lib/photo/vision/image.ts と揃える
// (もとは OpenCV の同じ名前の処理に合わせたもの)。
//
// - 色の画像は RGB の 3 チャンネル、行の順
// - 塗った領域(マスク)は 1 チャンネルで、0 か 1
// - 画素は ByteArray で持つ。Kotlin の Byte は符号付きなので、読むときは 0〜255 に直す

/**
 * RGB の画像。
 *
 * @property data 行の順に、画素ごとに R・G・B の 3 バイト(width * height * 3 個)
 */
public class RgbImage(
    public val width: Int,
    public val height: Int,
    public val data: ByteArray,
) {
    init {
        require(width > 0 && height > 0) { "the image is empty: $width x $height" }
        require(data.size == width * height * 3) { "data must hold width * height * 3 bytes" }
    }
}

internal class Mask(
    val width: Int,
    val height: Int,
    val data: ByteArray,
)

/** HSV は OpenCV の 8 ビットと同じ幅(色相 0〜180、彩度・明度 0〜255)。チャンネルを分けて持つ */
internal class HsvImage(
    val width: Int,
    val height: Int,
    val h: ByteArray,
    val s: ByteArray,
    val v: ByteArray,
)

private const val HSV_SHIFT = 12
private const val HSV_ROUND = 1 shl (HSV_SHIFT - 1)

// OpenCV の RGB2HSV_b と同じ、割り算の表
private val SATURATION_DIVISORS = IntArray(256) { i -> if (i == 0) 0 else jsRound((255 shl HSV_SHIFT).toDouble() / i) }
private val HUE_DIVISORS = IntArray(256) { i -> if (i == 0) 0 else jsRound((180 shl HSV_SHIFT).toDouble() / (6 * i)) }

internal fun rgbToHsv(image: RgbImage): HsvImage {
    val count = image.width * image.height
    val h = ByteArray(count)
    val s = ByteArray(count)
    val v = ByteArray(count)
    val data = image.data
    var p = 0
    for (i in 0 until count) {
        val r = data[p].toInt() and 0xFF
        val g = data[p + 1].toInt() and 0xFF
        val b = data[p + 2].toInt() and 0xFF
        p += 3
        val largest = max(r, max(g, b))
        val diff = largest - min(r, min(g, b))
        var hue =
            if (largest == r) {
                g - b
            } else if (largest == g) {
                b - r + 2 * diff
            } else {
                r - g + 4 * diff
            }
        hue = (hue * HUE_DIVISORS[diff] + HSV_ROUND) shr HSV_SHIFT
        if (hue < 0) hue += 180
        h[i] = hue.toByte()
        s[i] = ((diff * SATURATION_DIVISORS[largest] + HSV_ROUND) shr HSV_SHIFT).toByte()
        v[i] = largest.toByte()
    }
    return HsvImage(image.width, image.height, h, s, v)
}

/** 灰色(OpenCV の BGR2GRAY と同じ重みと丸め) */
internal fun rgbToGray(image: RgbImage): ByteArray {
    val count = image.width * image.height
    val gray = ByteArray(count)
    val data = image.data
    var p = 0
    for (i in 0 until count) {
        val r = data[p].toInt() and 0xFF
        val g = data[p + 1].toInt() and 0xFF
        val b = data[p + 2].toInt() and 0xFF
        p += 3
        gray[i] = ((r * 9798 + g * 19235 + b * 3735 + 16384) shr 15).toByte()
    }
    return gray
}

/** BORDER_REFLECT_101(OpenCV の既定の縁の扱い) */
internal fun reflect101(
    index: Int,
    length: Int,
): Int {
    if (length == 1) return 0
    var i = index
    while (i < 0 || i >= length) i = if (i < 0) -i else 2 * length - 2 - i
    return i
}

/** 5x5 のガウスぼかし(cv2.GaussianBlur(image, (5, 5), 0))。端は BORDER_REFLECT_101 */
internal fun gaussianBlur5(image: RgbImage): RgbImage {
    val width = image.width
    val height = image.height
    val data = image.data
    val kernel = doubleArrayOf(1.0 / 16, 4.0 / 16, 6.0 / 16, 4.0 / 16, 1.0 / 16)
    val columns = IntArray(width + 4) { reflect101(it - 2, width) * 3 }
    // Web は横にぼかした行を Float32Array に持つ。同じ丸めになるよう FloatArray に置く
    val rows = FloatArray(width * height * 3)
    for (y in 0 until height) {
        val row = y * width * 3
        for (x in 0 until width) {
            for (c in 0 until 3) {
                var sum = 0.0
                for (k in 0 until 5) sum += kernel[k] * (data[row + columns[x + k] + c].toInt() and 0xFF)
                rows[row + x * 3 + c] = sum.toFloat()
            }
        }
    }
    val out = ByteArray(width * height * 3)
    val lines = IntArray(5)
    for (y in 0 until height) {
        for (k in 0 until 5) lines[k] = reflect101(y + k - 2, height) * width * 3
        val row = y * width * 3
        for (i in 0 until width * 3) {
            var sum = 0.0
            for (k in 0 until 5) sum += kernel[k] * rows[lines[k] + i]
            out[row + i] = jsRound(sum).toByte()
        }
    }
    return RgbImage(width, height, out)
}

/**
 * 一つの軸の、面積で平均して縮めるときの重み。出力の画素 i に、入力の画素 index[start[i] 〜 start[i + 1]) を
 * weight の重みで足す
 */
private class AreaWeights(
    val start: IntArray,
    val index: IntArray,
    val weight: DoubleArray,
)

private fun areaWeights(
    source: Int,
    target: Int,
): AreaWeights {
    val ratio = source.toDouble() / target
    val start = IntArray(target + 1)
    // 出力の 1 画素にかかる入力の画素は、多くても ratio + 2 個
    val capacity = target * (ratio.toInt() + 2)
    val index = IntArray(capacity)
    val weight = DoubleArray(capacity)
    var n = 0
    for (i in 0 until target) {
        start[i] = n
        val from = i * ratio
        val to = min((i + 1) * ratio, source.toDouble())
        var j = floor(from).toInt()
        while (j < to) {
            val overlap = min(to, j + 1.0) - max(from, j.toDouble())
            if (overlap > 1e-9) {
                index[n] = j
                weight[n] = overlap / (to - from)
                n++
            }
            j++
        }
    }
    start[target] = n
    return AreaWeights(start, index, weight)
}

/** 面積で平均して縮める(cv2.resize の INTER_AREA)。factor は 1 以下 */
internal fun resizeArea(
    image: RgbImage,
    factor: Double,
): RgbImage {
    val width = max(1, jsRound(image.width * factor))
    val height = max(1, jsRound(image.height * factor))
    val xs = areaWeights(image.width, width)
    val ys = areaWeights(image.height, height)
    val data = image.data
    // Web は横に縮めた行を Float32Array に持つ。同じ丸めになるよう FloatArray に置く
    val rows = FloatArray(width * image.height * 3)
    for (y in 0 until image.height) {
        val sourceRow = y * image.width * 3
        var q = y * width * 3
        for (x in 0 until width) {
            var r = 0.0
            var g = 0.0
            var b = 0.0
            for (k in xs.start[x] until xs.start[x + 1]) {
                val p = sourceRow + xs.index[k] * 3
                val w = xs.weight[k]
                r += (data[p].toInt() and 0xFF) * w
                g += (data[p + 1].toInt() and 0xFF) * w
                b += (data[p + 2].toInt() and 0xFF) * w
            }
            rows[q] = r.toFloat()
            rows[q + 1] = g.toFloat()
            rows[q + 2] = b.toFloat()
            q += 3
        }
    }
    val out = ByteArray(width * height * 3)
    for (y in 0 until height) {
        var q = y * width * 3
        for (x in 0 until width) {
            var r = 0.0
            var g = 0.0
            var b = 0.0
            for (k in ys.start[y] until ys.start[y + 1]) {
                val p = (ys.index[k] * width + x) * 3
                val w = ys.weight[k]
                r += rows[p] * w
                g += rows[p + 1] * w
                b += rows[p + 2] * w
            }
            out[q] = jsRound(r).toByte()
            out[q + 1] = jsRound(g).toByte()
            out[q + 2] = jsRound(b).toByte()
            q += 3
        }
    }
    return RgbImage(width, height, out)
}

/**
 * 射影で写した画像(cv2.warpPerspective、双線形の補間)。m は入力の px → 出力の px。
 * 入力の外は黒。出力は RGBA(width * height * 4 バイト)
 */
internal fun warpPerspectiveRgba(
    image: RgbImage,
    m: DoubleArray,
    width: Int,
    height: Int,
): ByteArray {
    val out = ByteArray(width * height * 4)
    val inverse = invert(m) ?: return out
    val sw = image.width
    val sh = image.height
    val data = image.data
    for (y in 0 until height) {
        var q = y * width * 4
        for (x in 0 until width) {
            val w = inverse[6] * x + inverse[7] * y + inverse[8]
            val sx = (inverse[0] * x + inverse[1] * y + inverse[2]) / w
            val sy = (inverse[3] * x + inverse[4] * y + inverse[5]) / w
            out[q + 3] = 255.toByte()
            val floorX = floor(sx)
            val floorY = floor(sy)
            // 入力から外れた所(NaN・無限大も)は黒のまま。Int に直す前に比べる
            if (!(floorX >= -1 && floorY >= -1 && floorX < sw && floorY < sh)) {
                q += 4
                continue
            }
            val x0 = floorX.toInt()
            val y0 = floorY.toInt()
            val fx = sx - floorX
            val fy = sy - floorY
            // 入力の外の画素は黒として混ぜる(BORDER_CONSTANT)。外なら重みを 0 にする
            val inLeft = x0 >= 0
            val inRight = x0 + 1 < sw
            val inTop = y0 >= 0
            val inBottom = y0 + 1 < sh
            val w00 = if (inLeft && inTop) (1 - fx) * (1 - fy) else 0.0
            val w10 = if (inRight && inTop) fx * (1 - fy) else 0.0
            val w01 = if (inLeft && inBottom) (1 - fx) * fy else 0.0
            val w11 = if (inRight && inBottom) fx * fy else 0.0
            val top = (if (inTop) y0 else 0) * sw
            val bottom = (if (inBottom) y0 + 1 else 0) * sw
            val left = if (inLeft) x0 else 0
            val right = if (inRight) x0 + 1 else 0
            val p00 = (top + left) * 3
            val p10 = (top + right) * 3
            val p01 = (bottom + left) * 3
            val p11 = (bottom + right) * 3
            for (c in 0 until 3) {
                out[q + c] =
                    jsRound(
                        (data[p00 + c].toInt() and 0xFF) * w00 +
                            (data[p10 + c].toInt() and 0xFF) * w10 +
                            (data[p01 + c].toInt() and 0xFF) * w01 +
                            (data[p11 + c].toInt() and 0xFF) * w11,
                    ).toByte()
            }
            q += 4
        }
    }
    return out
}

/** cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (size, size)) の、行ごとの半幅(中心の列から) */
private fun ellipseKernelRows(size: Int): IntArray {
    val r = size / 2
    val inverseR2 = if (r > 0) 1.0 / (r * r) else 0.0
    return IntArray(size) { i ->
        val dy = i - r
        if (abs(dy) > r) -1 else jsRound(r * sqrt((r * r - dy * dy) * inverseR2))
    }
}

/** 行ごとの、塗った画素の数の累積(幅 + 1 ずつ) */
private fun rowPrefix(mask: Mask): IntArray {
    val width = mask.width
    val height = mask.height
    val data = mask.data
    val prefix = IntArray((width + 1) * height)
    for (y in 0 until height) {
        var sum = 0
        val base = y * (width + 1)
        for (x in 0 until width) {
            sum += data[y * width + x]
            prefix[base + x + 1] = sum
        }
    }
    return prefix
}

/**
 * 楕円の形の膨張(dilate)・収縮(erode)。行ごとの窓に塗った画素があるか(すべて塗られているか)を、
 * 行の累積で数える。画像の外は、膨張では塗っていない・収縮では塗っているものとする(OpenCV の既定)
 */
private fun morph(
    mask: Mask,
    size: Int,
    dilate: Boolean,
): Mask {
    val width = mask.width
    val height = mask.height
    val rows = ellipseKernelRows(size)
    val center = size / 2
    val prefix = rowPrefix(mask)
    val out = ByteArray(width * height)
    for (y in 0 until height) {
        for (x in 0 until width) {
            var hit = !dilate
            for (i in 0 until size) {
                val half = rows[i]
                if (half < 0) continue
                val sy = y + i - center
                if (sy < 0 || sy >= height) continue
                val cx0 = max(0, x - half)
                val cx1 = min(width - 1, x + half)
                val count = prefix[sy * (width + 1) + cx1 + 1] - prefix[sy * (width + 1) + cx0]
                if (if (dilate) count > 0 else count < cx1 - cx0 + 1) {
                    hit = dilate
                    break
                }
            }
            out[y * width + x] = if (hit) 1 else 0
        }
    }
    return Mask(width, height, out)
}

/** 楕円の形での閉じ(cv2.morphologyEx(mask, cv2.MORPH_CLOSE, 楕円の size)) */
internal fun closeEllipse(
    mask: Mask,
    size: Int,
): Mask = morph(morph(mask, size, true), size, false)

/**
 * 2x2 の開き(小さな点を消す)。cv2.morphologyEx(mask, cv2.MORPH_OPEN, np.ones((2, 2))) と同じく、
 * 収縮も膨張も左上の画素を見るので、残る塊は右下へ 1px ずれる(数字を決めたときの癖に合わせる)
 */
internal fun open2x2(mask: Mask): Mask {
    val width = mask.width
    val height = mask.height
    val data = mask.data
    val zero: Byte = 0
    val eroded = ByteArray(width * height)
    for (y in 0 until height) {
        for (x in 0 until width) {
            val i = y * width + x
            eroded[i] =
                if (
                    data[i] != zero &&
                    x > 0 &&
                    y > 0 &&
                    data[i - 1] != zero &&
                    data[i - width] != zero &&
                    data[i - width - 1] != zero
                ) {
                    1
                } else {
                    0
                }
        }
    }
    val out = ByteArray(width * height)
    for (y in 0 until height) {
        for (x in 0 until width) {
            val i = y * width + x
            out[i] =
                if (
                    eroded[i] != zero ||
                    (x > 0 && eroded[i - 1] != zero) ||
                    (y > 0 && eroded[i - width] != zero) ||
                    (x > 0 && y > 0 && eroded[i - width - 1] != zero)
                ) {
                    1
                } else {
                    0
                }
        }
    }
    return Mask(width, height, out)
}

/**
 * @property count 塊の数(背景の 0 を含む)
 * @property labels 画素ごとの塊の番号。0 は背景
 * @property left 塊を囲む四角(含む端)。top・right・bottom も同じ
 */
internal class Components(
    val count: Int,
    val labels: IntArray,
    val area: IntArray,
    val centroidX: DoubleArray,
    val centroidY: DoubleArray,
    val left: IntArray,
    val top: IntArray,
    val right: IntArray,
    val bottom: IntArray,
)

/** 塊の番号の根(途中の番号を根の近くへつなぎ直しながらたどる) */
private fun findRoot(
    parent: IntArray,
    start: Int,
): Int {
    var a = start
    while (parent[a] != a) {
        parent[a] = parent[parent[a]]
        a = parent[a]
    }
    return a
}

/** 8 近傍でつながった塊(cv2.connectedComponentsWithStats)。番号は、画像を行の順に読んで出会った順 */
internal fun connectedComponents(mask: Mask): Components {
    val width = mask.width
    val height = mask.height
    val data = mask.data
    val zero: Byte = 0
    val labels = IntArray(width * height)
    var parent = IntArray(1024)
    var parentSize = 1
    for (y in 0 until height) {
        for (x in 0 until width) {
            val i = y * width + x
            if (data[i] == zero) continue
            var label = 0
            // 左・左上・上・右上の順に見る(番号の付き方が Web と同じになる)
            for (k in 0 until 4) {
                val n =
                    when (k) {
                        0 -> if (x > 0) labels[i - 1] else 0
                        1 -> if (y > 0 && x > 0) labels[i - width - 1] else 0
                        2 -> if (y > 0) labels[i - width] else 0
                        else -> if (y > 0 && x + 1 < width) labels[i - width + 1] else 0
                    }
                if (n == 0) continue
                if (label == 0) {
                    label = n
                } else if (n != label) {
                    val ra = findRoot(parent, label)
                    val rb = findRoot(parent, n)
                    if (ra != rb) parent[max(ra, rb)] = min(ra, rb)
                }
            }
            if (label == 0) {
                label = parentSize
                if (parentSize == parent.size) parent = parent.copyOf(parent.size * 2)
                parent[parentSize++] = label
            }
            labels[i] = label
        }
    }
    // 根の番号を、出会った順の 1, 2, ... に付け直す
    val renumber = IntArray(parentSize)
    var count = 1
    for (i in 1 until parentSize) {
        if (findRoot(parent, i) == i) renumber[i] = count++
    }
    for (i in 1 until parentSize) renumber[i] = renumber[findRoot(parent, i)]
    val area = IntArray(count)
    val sumX = DoubleArray(count)
    val sumY = DoubleArray(count)
    val left = IntArray(count) { width }
    val top = IntArray(count) { height }
    val right = IntArray(count) { -1 }
    val bottom = IntArray(count) { -1 }
    for (y in 0 until height) {
        for (x in 0 until width) {
            val i = y * width + x
            val label = renumber[labels[i]]
            labels[i] = label
            if (label == 0) continue
            area[label]++
            sumX[label] += x.toDouble()
            sumY[label] += y.toDouble()
            if (x < left[label]) left[label] = x
            if (x > right[label]) right[label] = x
            if (y < top[label]) top[label] = y
            if (y > bottom[label]) bottom[label] = y
        }
    }
    val centroidX = DoubleArray(count)
    val centroidY = DoubleArray(count)
    for (label in 1 until count) {
        centroidX[label] = sumX[label] / area[label]
        centroidY[label] = sumY[label] / area[label]
    }
    return Components(count, labels, area, centroidX, centroidY, left, top, right, bottom)
}

/** 塊 label の、行ごとの左右の端の画素(凸包を取るのに足りる点)。x, y の順に並べた数 */
internal fun componentRowExtents(
    components: Components,
    width: Int,
    label: Int,
): DoubleArray {
    val points = DoubleArray(max(0, components.bottom[label] - components.top[label] + 1) * 4)
    var n = 0
    for (y in components.top[label]..components.bottom[label]) {
        var first = -1
        var last = -1
        for (x in components.left[label]..components.right[label]) {
            if (components.labels[y * width + x] != label) continue
            if (first < 0) first = x
            last = x
        }
        if (first < 0) continue
        points[n++] = first.toDouble()
        points[n++] = y.toDouble()
        if (last != first) {
            points[n++] = last.toDouble()
            points[n++] = y.toDouble()
        }
    }
    return points.copyOf(n)
}
