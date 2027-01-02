package io.github.ichir0roie.archieves.core.vision

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// 写真の中の的を見つけ、的を正面から見た形へ写すホモグラフィを求める。
// Web の source/front/src/lib/photo/vision/target.ts と揃える。
//
// 1. 色の帯(金・赤・青)の塊を取る。畳は金と同じ色相なので、「丸く詰まっていて、
//    まわりを赤が囲む」金の塊を的の中心として選ぶ(両隣の的が写っていても、画像の中央に近いもの)
// 2. 金・金+赤・金+赤+青 の外形に楕円を当てはめる。矢・穴で欠けた所は凸包で埋める。
//    大きさの比が合わない帯(紙が破れて金が欠けた・日陰で青が白い紙まで広がった)は使わない
// 3. 同心円の像の性質で、斜めから撮った歪み(射影)を戻す。本当の中心の像は、二つの楕円の極線が
//    同じになる点(一般化固有ベクトル)で、その極線が消失線になる。消失線を無限遠へ送ってから、
//    外側の楕円を円にする
// 4. 回転は決まらないので、画像の上が的の上になるよう回す
//
// 座標は、的に対する割合(左上が 0、中心が 0.5、的の縁までが 0.5)。入力の画面の矢の x・y と同じ。

/** 帯。配列の添字に使う */
private const val YELLOW = 0
private const val RED = 1
private const val BLUE = 2

/** 帯の外側の半径(的の半径に対する割合)。金の外は 9 点の外、赤の外は 7 点の外、青の外は 5 点の外 */
private val RING_RADIUS = doubleArrayOf(0.2, 0.4, 0.6)

/**
 * 二つの帯の大きさの比の、受ける幅(本当の比に対する割合)。外れた当てはめ(帯が矢・影で切れた)を捨てる。
 * 青と組むときは狭くする。決まった色の幅だけで青を取ったときの実測で、正しく取れた写真では赤との比が
 * 本当の 0.95〜1.04 倍に収まり、青が黒い帯や白い紙まで広がった写真では 1.24 倍以上だった
 */
private const val RING_RATIO_LOW = 0.75
private const val RING_RATIO_HIGH = 1.3
private const val BLUE_RATIO_LOW = 0.88
private const val BLUE_RATIO_HIGH = 1.13

/**
 * 金・赤の帯から出した二つの中心の差の上限(的に対する割合)。崩れていない写真では 0.016 以下で、
 * 崩れた写真(赤の楕円が帯の上の矢で歪んだ)では 0.05 ほど離れる
 */
private const val MAX_CENTER_DISAGREEMENT = 0.02

/**
 * 青の帯をつなぐ幅(px)。赤との境の細い線をまたげればよい。黒・白の帯に印刷された細い線は日陰では青に
 * 見えるので、広くつなぐと、青の帯がその線まで片側へ広がる
 */
private const val BLUE_GAP = 5

/** 青とみなす彩度・明度の下限(青の帯の中央値に対する割合)。明度は、帯に人の影が落ちた所も残るよう低くする */
private const val BLUE_MIN_SATURATION_RATIO = 0.8
private const val BLUE_MIN_VALUE_RATIO = 0.5

/**
 * @property homography 画像の px を、的に対する割合へ写す 3x3
 * @property centerX 画像の上での、的の中心の像(px)。centerY も同じ
 * @property radius 画像の上での、的の半径のおよその px
 */
internal class TargetFit(
    val homography: DoubleArray,
    val centerX: Double,
    val centerY: Double,
    val radius: Double,
)

/** 画像を factor 倍した(大きさを変えた)ときの的 */
internal fun scaleFit(
    fit: TargetFit,
    factor: Double,
): TargetFit =
    TargetFit(
        homography = multiply(fit.homography, diagonal(1 / factor, 1 / factor, 1.0)),
        centerX = fit.centerX * factor,
        centerY = fit.centerY * factor,
        radius = fit.radius * factor,
    )

/** 金・赤・青の帯の色の画素 */
internal class RingMasks(
    val yellow: Mask,
    val red: Mask,
    val blue: Mask,
)

internal fun ringMasks(hsv: HsvImage): RingMasks {
    val width = hsv.width
    val height = hsv.height
    val count = width * height
    val yellow = ByteArray(count)
    val red = ByteArray(count)
    val blue = ByteArray(count)
    for (i in 0 until count) {
        val hue = hsv.h[i].toInt() and 0xFF
        val sat = hsv.s[i].toInt() and 0xFF
        val value = hsv.v[i].toInt() and 0xFF
        // 蛍光の緑のノックを金に入れないよう、金の色相は狭くする
        if (hue in 15..34 && sat >= 70 && value >= 90) yellow[i] = 1
        if ((hue <= 8 || hue >= 165) && sat >= 80 && value >= 70) red[i] = 1
        if (hue in 88..112 && sat >= 80 && value >= 70) blue[i] = 1
    }
    return RingMasks(Mask(width, height, yellow), Mask(width, height, red), Mask(width, height, blue))
}

private fun union(vararg masks: Mask): Mask {
    val zero: Byte = 0
    val data = ByteArray(masks[0].width * masks[0].height)
    for (mask in masks) {
        for (i in data.indices) {
            if (mask.data[i] != zero) data[i] = 1
        }
    }
    return Mask(masks[0].width, masks[0].height, data)
}

/** 金の塊。丸く詰まっていて、まわりを赤が囲むもの。いくつもあれば画像の中央に近い大きいもの */
private fun findGold(
    yellow: Mask,
    red: Mask,
): Mask? {
    val width = yellow.width
    val height = yellow.height
    val components = connectedComponents(yellow)
    var best = 0
    var bestScore = 0.0
    for (label in 1 until components.count) {
        val area = components.area[label]
        if (area < 300) continue
        val ellipse = fitOuterEllipse(componentRowExtents(components, width, label)) ?: continue
        val a = ellipse.a
        val b = ellipse.b
        if (min(a, b) < 5 || max(a, b) / min(a, b) > 3 || area / (PI * a * b) < 0.5) continue
        // 金の外に、金と同じくらいの幅の帯を取り、赤の割合を見る
        val outer = EllipseShape(ellipse, 2.0)
        val inner = EllipseShape(ellipse, 1.15)
        val half = ellipseHalfExtent(ellipse, 2.0)
        var band = 0
        var redInBand = 0
        val x0 = max(0.0, floor(ellipse.cx - half[0])).toInt()
        val x1 = min(width - 1.0, ceil(ellipse.cx + half[0])).toInt()
        val y0 = max(0.0, floor(ellipse.cy - half[1])).toInt()
        val y1 = min(height - 1.0, ceil(ellipse.cy + half[1])).toInt()
        for (y in y0..y1) {
            for (x in x0..x1) {
                if (!outer.contains(x, y) || inner.contains(x, y)) continue
                band++
                redInBand += red.data[y * width + x]
            }
        }
        val redRatio = if (band > 0) redInBand.toDouble() / band else 0.0
        if (redRatio < 0.3) continue
        val distance = hypot(components.centroidX[label] - width / 2.0, components.centroidY[label] - height / 2.0)
        val score = (redRatio * sqrt(area.toDouble())) / (1 + distance / max(width, height))
        if (score > bestScore) {
            best = label
            bestScore = score
        }
    }
    if (best == 0) return null
    val data = ByteArray(width * height)
    for (i in data.indices) {
        if (components.labels[i] == best) data[i] = 1
    }
    return Mask(width, height, data)
}

/**
 * 同心円の像の、本当の中心の像。二つの円錐で極線が同じになる点(一般化固有ベクトル)のうち、
 * 楕円の中心に近いもの。見つからなければ楕円の中心。戻り値は [x, y]
 */
private fun trueCenter(
    outer: DoubleArray,
    inner: DoubleArray,
    guessX: Double,
    guessY: Double,
): DoubleArray {
    val innerInverse = invert(inner) ?: return doubleArrayOf(guessX, guessY)
    var best = doubleArrayOf(guessX, guessY)
    var bestDistance = Double.POSITIVE_INFINITY
    for (vector in realEigenvectors(multiply(innerInverse, outer))) {
        // 無限遠の点は使わない
        if (abs(vector[2]) <= 1e-12) continue
        val x = vector[0] / vector[2]
        val y = vector[1] / vector[2]
        val distance = hypot(x - guessX, y - guessY)
        if (distance < bestDistance) {
            best = doubleArrayOf(x, y)
            bestDistance = distance
        }
    }
    return best
}

private class RingCenter(
    val ring: Int,
    val x: Double,
    val y: Double,
)

private class Rectification(
    val homography: DoubleArray,
    val centerX: Double,
    val centerY: Double,
)

private fun elongation(ellipse: Ellipse): Double = max(ellipse.a, ellipse.b) / min(ellipse.a, ellipse.b)

/** 帯の楕円(YELLOW・RED・BLUE の順。使わない帯は null)から、的を正面へ写す行列と中心。求まらなければ null */
private fun homographyFrom(
    ellipses: Array<Ellipse?>,
    size: Int,
): Rectification? {
    val outerKey = if (ellipses[BLUE] != null) BLUE else RED
    val outerEllipse = ellipses[outerKey] ?: return null
    val outer = conicOf(outerEllipse)
    val guessX = outerEllipse.cx
    val guessY = outerEllipse.cy
    // 外れた中心(帯の当てはめが崩れた)は使わない
    val reach = 0.2 * 2 * max(outerEllipse.a, outerEllipse.b)
    var near = ArrayList<RingCenter>(2)
    for (ring in intArrayOf(YELLOW, RED)) {
        val ellipse = ellipses[ring]
        if (ring == outerKey || ellipse == null) continue
        val center = trueCenter(outer, conicOf(ellipse), guessX, guessY)
        if (hypot(center[0] - guessX, center[1] - guessY) < reach) near.add(RingCenter(ring, center[0], center[1]))
    }
    // 二つの中心が食い違うときは、どちらかの帯の当てはめが崩れている(穴だらけの帯・帯の上の矢)。平均すると
    // 的全体がずれるので、楕円の縦横の比が外側の楕円に近い(崩れていない)方だけを使う
    val targetPx = ((outerEllipse.a + outerEllipse.b) / 2 / RING_RADIUS[outerKey]) * 2
    if (near.size == 2) {
        val first = near[0]
        val second = near[1]
        val gap = hypot(first.x - second.x, first.y - second.y) / targetPx
        if (gap > MAX_CENTER_DISAGREEMENT) {
            val skew = { center: RingCenter ->
                val ellipse = ellipses[center.ring]
                if (ellipse == null) Double.NaN else abs(elongation(ellipse) - elongation(outerEllipse))
            }
            near = arrayListOf(if (skew(first) <= skew(second)) first else second)
        }
    }
    var centerX = guessX
    var centerY = guessY
    if (near.isNotEmpty()) {
        var sumX = 0.0
        var sumY = 0.0
        for (center in near) {
            sumX += center.x
            sumY += center.y
        }
        centerX = sumX / near.size
        centerY = sumY / near.size
    }

    // 消失線(中心の極線)を無限遠へ送る。数値が安定するよう、画像の大きさで割ってから
    val normalize = diagonal(1.0 / size, 1.0 / size, 1.0)
    val normalizeInverse = diagonal(size.toDouble(), size.toDouble(), 1.0)
    val polar = apply(outer, centerX, centerY, 1.0)
    val scaled = apply(transpose(normalizeInverse), polar[0], polar[1], polar[2])
    val projective =
        multiply(
            doubleArrayOf(
                1.0,
                0.0,
                0.0,
                0.0,
                1.0,
                0.0,
                scaled[0] / scaled[2],
                scaled[1] / scaled[2],
                scaled[2] / scaled[2],
            ),
            normalize,
        )
    val projectiveInverse = invert(projective) ?: return null
    // 送ったあとの外側の楕円を、単位円にするアフィン
    val conic = multiplyAll(transpose(projectiveInverse), outer, projectiveInverse)
    val m00 = conic[0]
    val m01 = conic[1]
    val m11 = conic[4]
    val det = m00 * m11 - m01 * m01
    val ex = -(m11 * conic[2] - m01 * conic[5]) / det
    val ey = -(m00 * conic[5] - m01 * conic[2]) / det
    val k = ex * (m00 * ex + m01 * ey) + ey * (m01 * ex + m11 * ey) - conic[8]
    val eigen = symmetricEigen2(m00 / k, m01 / k, m11 / k)
    // 鏡映にならないよう、固有ベクトルの向きをそろえる(行列式を正に)
    val orientation = eigen.v00 * eigen.v11 - eigen.v01 * eigen.v10
    val sign = if (orientation < 0) -1.0 else 1.0
    val s0 = sqrt(eigen.value0)
    val s1 = sqrt(eigen.value1)
    // linear = diag(sqrt(values)) @ vectorsᵀ
    val l00 = s0 * eigen.v00
    val l01 = s0 * eigen.v10
    val l10 = s1 * (eigen.v01 * sign)
    val l11 = s1 * (eigen.v11 * sign)
    val affine =
        doubleArrayOf(
            l00,
            l01,
            -(l00 * ex + l01 * ey),
            l10,
            l11,
            -(l10 * ex + l11 * ey),
            0.0,
            0.0,
            1.0,
        )
    // 外側の帯の半径に合わせ、中心を 0.5 に置く
    val r = RING_RADIUS[outerKey] / 2
    val homography =
        multiplyAll(
            doubleArrayOf(
                r,
                0.0,
                0.5,
                0.0,
                r,
                0.5,
                0.0,
                0.0,
                1.0,
            ),
            affine,
            projective,
        )

    // 画像で中心の真上の点が、的でも真上に来るよう回す
    val middle = project(homography, centerX, centerY)
    val above = project(homography, centerX, centerY - size * 0.05)
    val angle = atan2(above[0] - middle[0], middle[1] - above[1])
    val c = cos(angle)
    val s = sin(angle)
    val rotate =
        doubleArrayOf(
            c,
            s,
            0.5 - 0.5 * c - 0.5 * s,
            -s,
            c,
            0.5 + 0.5 * s - 0.5 * c,
            0.0,
            0.0,
            1.0,
        )
    return Rectification(multiply(rotate, homography), centerX, centerY)
}

/**
 * 大きさの比が合う帯だけを残す。金は真ん中で矢が集まって最初に破れるので、金が合わなくても、
 * 赤と青が合えばその二つで決める。二つそろわなければ null
 */
private fun agreedRings(ellipses: Array<Ellipse?>): Array<Ellipse?>? {
    val yellow = ellipses[YELLOW]
    val red = ellipses[RED]
    val blue = ellipses[BLUE]
    val agrees = { outer: Int, inner: Int, low: Double, high: Double ->
        val o = ellipses[outer]
        val i = ellipses[inner]
        if (o == null || i == null) {
            false
        } else {
            val ratio = (o.a + o.b) / RING_RADIUS[outer] / ((i.a + i.b) / RING_RADIUS[inner])
            low < ratio && ratio < high
        }
    }
    val goldFitsRed = agrees(RED, YELLOW, RING_RATIO_LOW, RING_RATIO_HIGH)
    if (agrees(BLUE, RED, BLUE_RATIO_LOW, BLUE_RATIO_HIGH)) {
        return if (goldFitsRed) arrayOf(yellow, red, blue) else arrayOf(null, red, blue)
    }
    if (agrees(BLUE, YELLOW, BLUE_RATIO_LOW, BLUE_RATIO_HIGH)) return arrayOf(yellow, null, blue)
    return if (goldFitsRed) arrayOf(yellow, red, null) else null
}

/** 数えた値(0〜255 ごとの個数)の中央の値。個数が偶数なら、上の方 */
private fun median(
    histogram: IntArray,
    count: Int,
): Int {
    var seen = 0
    for (value in histogram.indices) {
        seen += histogram[value]
        if (seen > count / 2) return value
    }
    return 0
}

/**
 * 青の帯の画素。日陰の写真では白い紙も黒い帯の照り返しも青くかぶり、決まった色の幅では青に入るので、
 * 赤のすぐ外(青の帯の中)の青の濃さ・明るさを測り、それに近い画素だけを残す
 */
private fun blueBand(
    hsv: HsvImage,
    blue: Mask,
    red: Ellipse,
): Mask {
    val width = hsv.width
    val height = hsv.height
    val zero: Byte = 0
    // 青の外は赤の外の 1.5 倍
    val outer = EllipseShape(red, 1.38)
    val inner = EllipseShape(red, 1.12)
    val saturations = IntArray(256)
    val values = IntArray(256)
    var count = 0
    for (y in 0 until height) {
        for (x in 0 until width) {
            val i = y * width + x
            if (blue.data[i] == zero || !outer.contains(x, y) || inner.contains(x, y)) continue
            saturations[hsv.s[i].toInt() and 0xFF]++
            values[hsv.v[i].toInt() and 0xFF]++
            count++
        }
    }
    val data = ByteArray(width * height)
    if (count > 0) {
        val minSaturation = median(saturations, count) * BLUE_MIN_SATURATION_RATIO
        val minValue = median(values, count) * BLUE_MIN_VALUE_RATIO
        for (i in data.indices) {
            if (
                blue.data[i] != zero &&
                (hsv.s[i].toInt() and 0xFF) >= minSaturation &&
                (hsv.v[i].toInt() and 0xFF) >= minValue
            ) {
                data[i] = 1
            }
        }
    }
    return Mask(width, height, data)
}

/** 帯の外形の楕円。region をつなぎ、金の塊と重なる塊を選ぶ(畳の黄は使わない)。当てはまらなければ null */
private fun outline(
    region: Mask,
    gold: Mask,
    gapPx: Int,
): Ellipse? {
    val zero: Byte = 0
    val components = connectedComponents(closeEllipse(region, gapPx))
    val overlap = IntArray(components.count)
    for (i in gold.data.indices) {
        if (gold.data[i] != zero) overlap[components.labels[i]]++
    }
    var label = 0
    for (l in 1 until components.count) {
        if (overlap[l] > overlap[label]) label = l
    }
    return fitOuterEllipse(componentRowExtents(components, region.width, label))
}

/** 画像の中の的。見つからなければ null */
internal fun findTarget(image: RgbImage): TargetFit? {
    val width = image.width
    val height = image.height
    val hsv = rgbToHsv(gaussianBlur5(image))
    val masks = ringMasks(hsv)
    // 矢・穴で切れた帯をつなぐ幅
    val gap = max(9, max(height, width) / 60)
    val gold = findGold(closeEllipse(masks.yellow, gap), masks.red) ?: return null
    val yellow = outline(gold, gold, gap)
    val red = outline(union(gold, masks.red), gold, gap)
    val blue = if (red == null) null else outline(union(gold, masks.red, blueBand(hsv, masks.blue, red)), gold, BLUE_GAP)
    val agreed = agreedRings(arrayOf(yellow, red, blue)) ?: return null
    val rectification = homographyFrom(agreed, max(height, width)) ?: return null
    val outerKey = if (agreed[BLUE] != null) BLUE else RED
    val outer = agreed[outerKey] ?: return null
    return TargetFit(
        homography = rectification.homography,
        centerX = rectification.centerX,
        centerY = rectification.centerY,
        radius = (outer.a + outer.b) / 2 / RING_RADIUS[outerKey],
    )
}

/** 人が合わせた 4 点(画像の px。ALIGNMENT_TARGET_POINTS の順)からの的。決まらなければ null */
internal fun fitFromPoints(points: List<Point>): TargetFit? {
    val homography = solveHomography(points, ALIGNMENT_TARGET_POINTS) ?: return null
    val inverse = invert(homography) ?: return null
    val center = project(inverse, 0.5, 0.5)
    // 4 点は的の半径の 4 割の所にある
    var spread = 0.0
    for (point in points) spread += hypot(point.x - center[0], point.y - center[1])
    spread /= points.size
    // 4 点がほとんどつぶれていると、中心が無限遠へ飛ぶ
    if (!center[0].isFinite() || !center[1].isFinite() || !spread.isFinite()) return null
    return TargetFit(
        homography = homography,
        centerX = center[0],
        centerY = center[1],
        radius = spread / (ALIGNMENT_RADIUS * 2),
    )
}

/**
 * 的を写す行列([PixelAnalysis.Rectified.homography])から、合わせる 4 点の画像の上の位置
 * (画像の幅・高さに対する割合)。求まらなければ null
 */
public fun alignmentPointsOf(
    homography: DoubleArray,
    width: Int,
    height: Int,
): List<Point>? {
    val inverse = invert(homography) ?: return null
    return ALIGNMENT_TARGET_POINTS.map {
        val on = project(inverse, it.x, it.y)
        Point(on[0] / width, on[1] / height)
    }
}
