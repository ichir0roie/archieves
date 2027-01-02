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

// 写真の中の矢を見つけ、刺さった点を推測する。Web の source/front/src/lib/photo/vision/arrows.ts と揃える。
//
// 矢は、色の目立つノックから軸(暗い直線)をたどって見つける。
// 1. ノックの色の小さな塊を取る。色はゲームのノックの色(本人の矢の写真から測った色)の近く。
//    決めていなければ(写真モードの前に始めた古いゲーム)、よくある蛍光の緑・オレンジ・ピンク。
//    測った色のときは、明度の下限を何段か変えて探し、合わせる(日陰のノックと、赤の帯の上のノック)
// 2. 塊ごとに、ノックの延長線上に乗った線分(LSD)を集め、線分の向きの多数決で軸の向きの候補を決める。
//    刺さった点はノックより的の側にあるので、ノックから的の中心への向きに近いものだけを見る。
//    いちばん重い向きが軸とは限らない(ノックの方を向いていない短い線分の寄せ集め)ので、
//    重い順に何本かたどり、いちばん確からしいものを採る。
//    たどれなかったノックは、たどれた軸の直線が集まる点(矢の向きの消失点)への向きでたどり直す。
//    的の中心の近くのノックは、中心への向きが軸の向きと大きくずれるため
// 3. 軸の向きは、乗った線分に直線を当て直して決める(粗い向きのままだと、遠くの軸が幅から外れて
//    途中で止まる)
// 4. 軸に沿って、軸と平行な線分で埋まった所を足し、空いた所を引いて、和がいちばん大きい所を
//    刺さった点とする。羽根・印字・黒の帯の上で途切れて見える軸を越え、的の面に出たら止まる。
//    軸と向きの違う短い線分(穴の縁)は数えないので、穴だらけの金・赤の帯で先まで行き過ぎない
// 5. 羽根の色が決まっていれば、ノックの近くに羽根の色があるものを確からしくする
// 6. 刺さった点が 1 点の帯の内の縁より外のものは、1 点の帯を含めて捨てる。1 点の矢と M は本人が手で入れる
// 7. 確からしい順に並べ、先に選んだものとほぼ同じ所の推測(同じ矢)を除く
//
// 長さ・大きさは的の半径に対する割合で決めているが、矢の実寸は的の大きさによらない。大きい的
// (122cm)では、軸の長さの上限(票を取る範囲・たどれる最短もこれに連なる)とノックの大きさの下限だけを、
// 的の直径の比(80cm / 直径)で縮める。軸の幅・確からしさの基準(confidenceOf)・ノックをまとめる距離・
// 羽根を探す窓・ノックの大きさの上限は、的の半径に対する割合のまま。
//
// 刺さった点は的に対する割合(Target.kt)に直して返す。人が直す下書きなので、
// 見つけたものを確からしい順に並べて返し、本数で切るのは呼ぶ側(画面)に任せる。
//
// 数字は Web の側で、手で付けた正解と比べて決めたもの。こちらだけを変えない。
//
// 点の並びは x, y の順に並べた DoubleArray、線分の端は x1, y1, x2, y2 の順に並べた FloatArray で持つ。
// 色の範囲は [色相・彩度・明度の下限, 色相・彩度・明度の上限] の 6 個を、範囲の数だけ並べた IntArray

/** 色の範囲(OpenCV の HSV。色相は 0〜180)。ノックは蛍光色が多いので、彩度・明度を高く取る。名前は API の ArrowColor */
internal val COLOR_RANGES: Map<String, IntArray> =
    mapOf(
        "white" to intArrayOf(0, 0, 190, 180, 45, 255),
        "black" to intArrayOf(0, 0, 0, 180, 255, 55),
        "red" to intArrayOf(0, 170, 120, 4, 255, 255, 170, 170, 120, 180, 255, 255),
        "orange" to intArrayOf(0, 190, 150, 16, 255, 255),
        "yellow" to intArrayOf(22, 170, 190, 36, 255, 255),
        "green" to intArrayOf(45, 170, 120, 85, 255, 255),
        "blue" to intArrayOf(100, 120, 60, 128, 255, 255),
        "purple" to intArrayOf(128, 80, 60, 150, 255, 255),
        "pink" to intArrayOf(145, 150, 170, 172, 255, 255),
    )

/** ノックの色を決めていないときに探す色 */
private val DEFAULT_NOCK_COLORS = listOf("green", "orange", "pink")

/**
 * 測ったノックの色からの幅(OpenCV の HSV)。色相は光で変わりにくいので狭く、彩度・明度は日なた・
 * 日陰で大きく変わるので、測った値の割合を下限にする
 */
private const val NOCK_HUE_RANGE = 10
private const val NOCK_MIN_SATURATION_RATIO = 0.5

/**
 * 明度の下限(測った値の割合)。低い段だけでは、赤の帯の上のオレンジ・赤のノックが帯とつながり、
 * 塊が大きすぎて捨てられる(曇りの日は影で切れないので起きやすい)。高い段でも探して合わせる。
 *
 * 帯とノックを分けるのは明度の絶対値(帯は曇りで 160〜195、晴れると 185〜237)なのに、下限は測った
 * 色の明度の割合で決まる。測った色が暗い・晴れて帯が明るい日は 0.8 の段でも帯の中に入るので、
 * 測った色より明るい段まで重ねる。帯が測った色よりも明るい写真では、どの段でも分かれない
 */
private val NOCK_MIN_VALUE_RATIOS =
    doubleArrayOf(
        0.45,
        0.8,
        1.0,
        1.08,
    )

/** これより彩度の低い色(白・黒・灰)は色相が決まらないので、明るさで探す */
internal const val ACHROMATIC_SATURATION: Int = 60

/**
 * 刺さった点が的の中心からこれより遠い(的に対する割合)ものは捨てる。0.45 は 1 点の帯の内の縁。
 * 外周に刺さった推測は、ほとんどが矢でない(畳などノックに似た色の塊から、的紙の縁や外周の
 * 円の線をたどったもの)。外周の矢と M は本人が手で入れる
 */
private const val MAX_ENTRY_DISTANCE = 0.45

/** 軸をたどるときの刻み(px)と、軸の見えない所 1 刻みの重み(見えている所は 1) */
private const val TRACE_STEP_PX = 2.0
private const val SHAFT_GAP_COST = 0.4

/** これより近い推測は同じ矢とみなす(的に対する割合)。80cm の的で 8mm、矢の太さほど */
private const val DUPLICATE_DISTANCE = 0.01

/** たどる向きと、ノックから的の中心への向きの差の上限(度) */
private const val MAX_OUTWARD_ANGLE = 60

/**
 * 写真の上の軸の長さの上限と、線分を軸に乗っているとみなす幅(的の半径に対する割合)。
 * 長さは 80cm の的でのもの(大きい的では的の直径の比で縮める)
 */
private const val MAX_SHAFT_LENGTH = 1.3
private const val SHAFT_TOLERANCE = 0.011

/** 線分を軸の縁とみなす、軸の向きとの角の上限(度)。3〜8 度で結果はほとんど変わらない */
private const val SHAFT_ALIGN_DEGREES = 5

/**
 * 軸の直線を当て直すときの、線分を拾う幅の倍率(広めから狭めへ)。広げすぎると、まとまって
 * 刺さった隣の矢の軸まで拾い、そちらへ乗り換える
 */
private val SHAFT_REFIT_WIDENING = doubleArrayOf(1.5, 1.0)

/**
 * 消失点を求める直線の広がりの下限(重みの和に対する、いちばん弱い向きの割合)。
 * 軸がほぼ平行なら求めない
 */
private const val VANISHING_MIN_SPREAD = 0.02

/** 消失点からこれより近い(的の半径に対する割合)ノックは、カメラの方を向いた矢で、軸の向きが決まらない */
private const val VANISHING_NEAR = 0.1

/**
 * 軸の向きの候補を、多数決の重い順にいくつたどるか。隣り合う向き(MIN_VOTE_PEAK_GAP 刻み以内)は
 * 同じ山とみなして飛ばす
 */
private const val MAX_VOTE_PEAKS = 3
private const val MIN_VOTE_PEAK_GAP = 2

/** 向きの多数決の刻みの数(5 度刻みで一周) */
private const val BUCKETS = 72

/** ノックの塊の面積の下限・上限(的の半径に対する割合の 2 乗)。下限は 80cm の的でのもの */
private const val MIN_NOCK_SIZE = 0.012
private const val MAX_NOCK_SIZE = 0.12

/** 長さ・大きさの基準の的の直径(cm)。これより小さい的は確かめていないので、80cm の的と同じに見る */
private const val REFERENCE_TARGET_CM = 80.0

/** LSD の線分のうち、これより短いものは軸に使わない(px) */
private const val MIN_SEGMENT_PX = 12

/**
 * 推測した矢。
 *
 * @property x 刺さった点(的に対する割合。左上が 0、中心が 0.5)。y も同じ
 * @property confidence 確からしさ(0〜1)
 */
public data class DetectedArrow(
    val x: Double,
    val y: Double,
    val confidence: Double,
)

/** JavaScript の sort に渡す比べ方(差の符号)。差が 0・NaN なら並びを変えない */
private fun signOf(difference: Double): Int = if (difference > 0) 1 else if (difference < 0) -1 else 0

private fun inRanges(
    ranges: IntArray,
    h: Int,
    s: Int,
    v: Int,
): Boolean {
    var k = 0
    while (k < ranges.size) {
        if (
            h >= ranges[k] &&
            h <= ranges[k + 3] &&
            s >= ranges[k + 1] &&
            s <= ranges[k + 4] &&
            v >= ranges[k + 2] &&
            v <= ranges[k + 5]
        ) {
            return true
        }
        k += 6
    }
    return false
}

private fun rangeMask(
    hsv: HsvImage,
    ranges: IntArray,
): Mask {
    val data = ByteArray(hsv.width * hsv.height)
    for (i in data.indices) {
        if (inRanges(ranges, hsv.h[i].toInt() and 0xFF, hsv.s[i].toInt() and 0xFF, hsv.v[i].toInt() and 0xFF)) data[i] = 1
    }
    return Mask(hsv.width, hsv.height, data)
}

/** #rrggbb を OpenCV の 8 ビットの HSV(色相 0〜180)にする。#rrggbb でなければ null */
private fun hexToHsv(hex: String): IntArray? {
    if (hex.length != 7 || hex[0] != '#') return null
    val r = hex.substring(1, 3).toIntOrNull(16) ?: return null
    val g = hex.substring(3, 5).toIntOrNull(16) ?: return null
    val b = hex.substring(5, 7).toIntOrNull(16) ?: return null
    val largest = max(r, max(g, b))
    val diff = largest - min(r, min(g, b))
    var hue = 0
    if (diff > 0) {
        val sixth =
            if (largest == r) {
                (g - b).toDouble() / diff
            } else if (largest == g) {
                (b - r).toDouble() / diff + 2
            } else {
                (r - g).toDouble() / diff + 4
            }
        hue = jsRound(sixth * 30)
        if (hue < 0) hue += 180
    }
    return intArrayOf(hue, if (largest == 0) 0 else jsRound((255.0 * diff) / largest), largest)
}

/** 測ったノックの色(#rrggbb)の近くの、HSV の範囲。#rrggbb でなければ空(どの画素も入らない) */
internal fun nockRanges(
    hex: String,
    valueRatio: Double = NOCK_MIN_VALUE_RATIOS[0],
): IntArray {
    val hsv = hexToHsv(hex) ?: return IntArray(0)
    val h = hsv[0]
    val s = hsv[1]
    val v = hsv[2]
    if (s < ACHROMATIC_SATURATION) {
        // 白は明るい所、黒は暗い所。間の灰は明るさの近くだけ
        return intArrayOf(0, 0, max(0, v - 60), 180, ACHROMATIC_SATURATION, min(255, v + 60))
    }
    val lowS = max(70, jsRound(s * NOCK_MIN_SATURATION_RATIO))
    val lowV = min(255, max(70, jsRound(v * valueRatio)))
    val lowH = h - NOCK_HUE_RANGE
    val highH = h + NOCK_HUE_RANGE
    // 色相は 0 と 180 がつながっている(赤)
    if (lowH < 0) {
        return intArrayOf(0, lowS, lowV, highH, 255, 255, 180 + lowH, lowS, lowV, 180, 255, 255)
    }
    if (highH > 180) {
        return intArrayOf(lowH, lowS, lowV, 180, 255, 255, 0, lowS, lowV, highH - 180, 255, 255)
    }
    return intArrayOf(lowH, lowS, lowV, highH, 255, 255)
}

/**
 * ノックらしい塊の中心。大きさは的の大きさとの比で絞り、光で割れた一つのノックはまとめる。
 * sizeRatio は的の直径の比(80cm / 直径)。大きい的ではノックが小さく写るので、下限を縮める
 */
internal fun findNocks(
    hsv: HsvImage,
    fit: TargetFit,
    ranges: IntArray,
    sizeRatio: Double = 1.0,
): DoubleArray {
    val components = connectedComponents(open2x2(rangeMask(hsv, ranges)))
    val low = (fit.radius * MIN_NOCK_SIZE * sizeRatio) * (fit.radius * MIN_NOCK_SIZE * sizeRatio)
    val high = (fit.radius * MAX_NOCK_SIZE) * (fit.radius * MAX_NOCK_SIZE)
    // 大きい順。同じ大きさなら見つけた順(安定なソート)
    val blobs =
        (1 until components.count)
            .filter { components.area[it] >= low && components.area[it] <= high }
            .sortedWith { a, b -> components.area[b] - components.area[a] }
    val merged = DoubleArray(blobs.size * 3)
    var count = 0
    for (label in blobs) {
        val x = components.centroidX[label]
        val y = components.centroidY[label]
        val area = components.area[label]
        // 的から遠すぎる塊(隣の的の矢・背景)は使わない
        if (hypot(x - fit.centerX, y - fit.centerY) > fit.radius * 2) continue
        var near = -1
        for (m in 0 until count) {
            if (hypot(merged[m * 3] - x, merged[m * 3 + 1] - y) < fit.radius * 0.04) {
                near = m * 3
                break
            }
        }
        if (near < 0) {
            merged[count * 3] = x
            merged[count * 3 + 1] = y
            merged[count * 3 + 2] = area.toDouble()
            count++
            continue
        }
        val total = merged[near + 2] + area
        merged[near] = (merged[near] * merged[near + 2] + x * area) / total
        merged[near + 1] = (merged[near + 1] * merged[near + 2] + y * area) / total
        merged[near + 2] = total
    }
    return DoubleArray(count * 2) { merged[(it / 2) * 3 + it % 2] }
}

/** LSD の線分のうち、軸に使える長さのもの */
internal fun findSegments(
    gray: ByteArray,
    width: Int,
    height: Int,
): FloatArray {
    val lines = detectLineSegments(gray, width, height)
    val kept = FloatArray(lines.size)
    var n = 0
    var i = 0
    while (i + 3 < lines.size) {
        // 差は Web と同じく Double で取る(Float 同士で引くと、そこで丸まる)
        val dx = lines[i + 2].toDouble() - lines[i].toDouble()
        val dy = lines[i + 3].toDouble() - lines[i + 1].toDouble()
        if (hypot(dx, dy) >= MIN_SEGMENT_PX) {
            lines.copyInto(kept, n, i, i + 4)
            n += 4
        }
        i += 4
    }
    return kept.copyOf(n)
}

private fun angleGap(
    a: Double,
    b: Double,
): Double {
    val degrees = ((a - b) * 180) / PI
    return abs((((degrees + 180) % 360) + 360) % 360 - 180)
}

/**
 * たどった軸。
 *
 * @property endX 刺さった点(画像の px)。endY も同じ
 * @property length ノックからの長さ(px)
 * @property covered 線分で埋まっている割合
 */
internal class Trace(
    val endX: Double,
    val endY: Double,
    val length: Double,
    val covered: Double,
)

/** 5 度刻みの向き。刻みは ±180 度でつながっている(真左の向きが -36 と 36 の二つに割れないよう、-36 は 36 に寄せる) */
private fun bucketOf(angle: Double): Int {
    val key = jsRound((angle * 180) / PI / 5)
    return if (key == -BUCKETS / 2) BUCKETS / 2 else key
}

private fun wrapBucket(key: Int): Int = if (key > BUCKETS / 2) key - BUCKETS else if (key <= -BUCKETS / 2) key + BUCKETS else key

private fun bucketGap(
    a: Int,
    b: Int,
): Int = min(abs(a - b), BUCKETS - abs(a - b))

/**
 * ノックから伸びる軸をたどる。たどれなければ null。
 * radius は、向きの候補ごとにたどった軸の確からしさ(confidenceOf)を比べる基準の的の半径(px)
 */
internal fun traceShaft(
    nockX: Double,
    nockY: Double,
    segments: FloatArray,
    maxLength: Double,
    tolerance: Double,
    centerX: Double,
    centerY: Double,
    radius: Double = maxLength / MAX_SHAFT_LENGTH,
): Trace? {
    // 刺さった点はノックより的の側にある。的から遠ざかる向き(畳の筋・台の縁)はたどらない
    val inward = atan2(centerY - nockY, centerX - nockX)
    // 軸の向きを決める線分の票。angle は線分そのものの向き(ノックから遠ざかる向き)、
    // towardFar はノックから線分の遠い端への向き
    val capacity = segments.size / 4
    val voteAngle = DoubleArray(capacity)
    val voteTowardFar = DoubleArray(capacity)
    val voteLength = DoubleArray(capacity)
    val voteBucket = IntArray(capacity)
    var votes = 0
    var i = 0
    while (i < segments.size) {
        val x1 = segments[i].toDouble()
        val y1 = segments[i + 1].toDouble()
        val x2 = segments[i + 2].toDouble()
        val y2 = segments[i + 3].toDouble()
        i += 4
        val d1 = hypot(x1 - nockX, y1 - nockY)
        val d2 = hypot(x2 - nockX, y2 - nockY)
        val firstIsNear = d1 < d2
        val nearX = if (firstIsNear) x1 else x2
        val nearY = if (firstIsNear) y1 else y2
        val farX = if (firstIsNear) x2 else x1
        val farY = if (firstIsNear) y2 else y1
        if (min(d1, d2) > maxLength * 0.5 || max(d1, d2) > maxLength) continue
        val angle = atan2(farY - nockY, farX - nockX)
        // 線分の近い端が、ノックから遠い端へ向かう直線の近くにある(ノックの延長線上の線分)
        val offset = abs((nearX - nockX) * sin(angle) - (nearY - nockY) * cos(angle))
        if (offset > tolerance || angleGap(angle, inward) > MAX_OUTWARD_ANGLE) continue
        // 投票は線分そのものの向きで行う。ノックから遠い端への角は、ノックの近くの線分ほど軸から振れ、
        // 多数決の向きが数度ずれる
        voteAngle[votes] = atan2(farY - nearY, farX - nearX)
        voteTowardFar[votes] = angle
        voteLength[votes] = max(d1, d2) - min(d1, d2)
        voteBucket[votes] = bucketOf(voteAngle[votes])
        votes++
    }
    if (votes == 0) return null
    // 5 度刻みの向きごとに線分の長さを足し、隣の刻みの半分を足したものを重さとする。
    // 刻みの番号は -35〜36 なので、BUCKETS / 2 を足して添字にする
    val offsetKey = BUCKETS / 2
    val weights = DoubleArray(BUCKETS + 1)
    val seen = BooleanArray(BUCKETS + 1)
    val keys = IntArray(BUCKETS + 1)
    var keyCount = 0
    for (v in 0 until votes) {
        val key = voteBucket[v]
        if (!seen[key + offsetKey]) {
            seen[key + offsetKey] = true
            keys[keyCount++] = key
        }
        weights[key + offsetKey] += voteLength[v]
    }
    val peakWeight =
        DoubleArray(keyCount) {
            val key = keys[it]
            weights[key + offsetKey] +
                (weights[wrapBucket(key - 1) + offsetKey] + weights[wrapBucket(key + 1) + offsetKey]) / 2
        }
    // 安定なソートなので、同じ重さなら先に見つけた向き
    val peaks = (0 until keyCount).sortedWith { a, b -> signOf(peakWeight[b] - peakWeight[a]) }
    // いちばん重い向きが軸とは限らない(ノックの方を向いていない短い線分の寄せ集め)。重い順に
    // いくつかたどり、いちばん確からしいものを採る
    val tried = IntArray(MAX_VOTE_PEAKS)
    var triedCount = 0
    var best: Trace? = null
    var bestConfidence = Double.NEGATIVE_INFINITY
    for (peak in peaks) {
        val key = keys[peak]
        if (triedCount >= MAX_VOTE_PEAKS) break
        var close = false
        for (t in 0 until triedCount) {
            if (bucketGap(tried[t], key) <= MIN_VOTE_PEAK_GAP) close = true
        }
        if (close) continue
        tried[triedCount++] = key
        // 票の向きの平均。長い線分ほど向きが確かなので、長さで重み付けする
        var sinAngle = 0.0
        var cosAngle = 0.0
        var sinTowardFar = 0.0
        var cosTowardFar = 0.0
        for (v in 0 until votes) {
            if (bucketGap(voteBucket[v], key) > 1) continue
            sinAngle += voteLength[v] * sin(voteAngle[v])
            cosAngle += voteLength[v] * cos(voteAngle[v])
            sinTowardFar += voteLength[v] * sin(voteTowardFar[v])
            cosTowardFar += voteLength[v] * cos(voteTowardFar[v])
        }
        // 線分の向きの直線はノックを通すので、ノックの塊の中心が軸から数 px ずれると、軸と平行に外れて
        // 軸の線分を拾わない。そのときはノックから線分の遠い端への向きでたどり直す
        val trace =
            followShaft(
                nockX,
                nockY,
                segments,
                maxLength,
                tolerance,
                atan2(sinAngle, cosAngle),
            ) ?: followShaft(
                nockX,
                nockY,
                segments,
                maxLength,
                tolerance,
                atan2(sinTowardFar, cosTowardFar),
            ) ?: continue
        val confidence = confidenceOf(trace.length, trace.covered, radius)
        if (confidence > bestConfidence) {
            best = trace
            bestConfidence = confidence
        }
    }
    return best
}

/** ノックから angle の向きに軸をたどる。たどれなければ null */
private fun followShaft(
    nockX: Double,
    nockY: Double,
    segments: FloatArray,
    maxLength: Double,
    tolerance: Double,
    angle: Double,
): Trace? {
    var ux = cos(angle)
    var uy = sin(angle)
    // 多数決の向きは刻みの中の線分の平均で、軸から少しずれることがある。ずれたままだと遠くの軸が
    // 幅から外れて途中で止まるので、直線に乗った線分の端へ直線を当て直す(広めの幅で拾ってから、狭めの幅で)
    var ox = nockX
    var oy = nockY
    val on = IntArray(segments.size / 4)
    for (widen in SHAFT_REFIT_WIDENING) {
        val count = onLine(segments, ox, oy, ux, uy, tolerance * widen, maxLength, on)
        if (count < 2) break
        val line = fitLine(segments, on, count, ux, uy)
        ox = line[0]
        oy = line[1]
        ux = line[2]
        uy = line[3]
        // ノックを当て直した直線に落とした所を、たどる始まりにする
        val t = (nockX - ox) * ux + (nockY - oy) * uy
        ox += ux * t
        oy += uy * t
    }
    // その直線に乗った線分で、ノックからの距離ごとに軸が見えている所を塗る。
    // Web は maxLength の分の刻みを持つが、いちばん遠い線分より先は空きが続くだけで、軸の終わりは変わらない。
    // 的の半径が桁外れに大きい(合わせた 4 点がつぶれている)ときに配列が膨らまないよう、そこで切る
    val count = onLine(segments, ox, oy, ux, uy, tolerance, maxLength, on)
    val spans = IntArray(count * 2)
    var farthest = 1
    for (n in 0 until count) {
        val i = on[n]
        val t1 = (segments[i] - ox) * ux + (segments[i + 1] - oy) * uy
        val t2 = (segments[i + 2] - ox) * ux + (segments[i + 3] - oy) * uy
        spans[n * 2] = floor(min(t1, t2) / TRACE_STEP_PX).toInt()
        spans[n * 2 + 1] = ceil(max(t1, t2) / TRACE_STEP_PX).toInt()
        farthest = max(farthest, spans[n * 2 + 1])
    }
    val bins = ByteArray(farthest)
    for (n in 0 until count) {
        if (spans[n * 2] in 0 until spans[n * 2 + 1]) bins.fill(1, spans[n * 2], spans[n * 2 + 1])
    }
    // 軸は羽根・印字・黒の帯の上で途切れて見える。見えている所を +1、空いた所を -SHAFT_GAP_COST と
    // して足し、和がいちばん大きい所を軸の終わりとする。隙間の先にまた軸が続けば越え、
    // 刺さった点より先(的の面)は空きが続くので止まる
    val zero: Byte = 0
    var gain = 0.0
    var bestGain = Double.NEGATIVE_INFINITY
    var last = 0
    for (b in bins.indices) {
        gain += if (bins[b] != zero) 1.0 else -SHAFT_GAP_COST
        if (gain > bestGain) {
            bestGain = gain
            last = b
        }
    }
    val reach = (last + 1) * TRACE_STEP_PX
    if (bestGain <= 0 || reach < maxLength * 0.1) return null
    var covered = 0
    for (b in 0..last) covered += bins[b]
    return Trace(
        endX = ox + ux * reach,
        endY = oy + uy * reach,
        length = reach,
        covered = (covered * TRACE_STEP_PX) / reach,
    )
}

/**
 * (originX, originY) から (directionX, directionY) へ伸びる直線(長さ maxLength、幅 width)に乗った線分の位置
 * (segments の添字)を found に入れ、その数を返す。
 *
 * 軸の縁は軸と平行に長く続く。向きの違う短い線分(穴の縁・破れた紙)は、幅の中にあっても数えない。
 * 数えると、穴だらけの金・赤の帯の上で、刺さった点を越えて先まで軸が続いて見える
 */
private fun onLine(
    segments: FloatArray,
    originX: Double,
    originY: Double,
    directionX: Double,
    directionY: Double,
    width: Double,
    maxLength: Double,
    found: IntArray,
): Int {
    val minCos = cos((SHAFT_ALIGN_DEGREES * PI) / 180)
    var count = 0
    var i = 0
    while (i < segments.size) {
        val x1 = segments[i].toDouble()
        val y1 = segments[i + 1].toDouble()
        val x2 = segments[i + 2].toDouble()
        val y2 = segments[i + 3].toDouble()
        val t1 = (x1 - originX) * directionX + (y1 - originY) * directionY
        val t2 = (x2 - originX) * directionX + (y2 - originY) * directionY
        val o1 = abs((x1 - originX) * directionY - (y1 - originY) * directionX)
        val o2 = abs((x2 - originX) * directionY - (y2 - originY) * directionX)
        val length = max(hypot(x2 - x1, y2 - y1), 1e-9)
        // 線分の向きと直線の向きのなす角(向きの表裏は問わない)
        val aligned = abs((x2 - x1) * directionX + (y2 - y1) * directionY) / length >= minCos
        if (max(o1, o2) <= width && min(t1, t2) >= 0 && max(t1, t2) <= maxLength && aligned) found[count++] = i
        i += 4
    }
    return count
}

/**
 * 線分の端に当てた直線(線分の長さで重み付け)。向きは (directionX, directionY) の側にそろえる。
 * 戻り値は [通る点の x, y, 向きの x, y]
 */
private fun fitLine(
    segments: FloatArray,
    indices: IntArray,
    count: Int,
    directionX: Double,
    directionY: Double,
): DoubleArray {
    var total = 0.0
    var mx = 0.0
    var my = 0.0
    for (n in 0 until count) {
        val i = indices[n]
        val x1 = segments[i].toDouble()
        val y1 = segments[i + 1].toDouble()
        val x2 = segments[i + 2].toDouble()
        val y2 = segments[i + 3].toDouble()
        val w = hypot(x2 - x1, y2 - y1)
        total += 2 * w
        mx += w * (x1 + x2)
        my += w * (y1 + y2)
    }
    mx /= total
    my /= total
    var sxx = 0.0
    var sxy = 0.0
    var syy = 0.0
    for (n in 0 until count) {
        val i = indices[n]
        val x1 = segments[i].toDouble()
        val y1 = segments[i + 1].toDouble()
        val x2 = segments[i + 2].toDouble()
        val y2 = segments[i + 3].toDouble()
        val w = hypot(x2 - x1, y2 - y1)
        sxx += w * ((x1 - mx) * (x1 - mx))
        sxy += w * (x1 - mx) * (y1 - my)
        syy += w * ((y1 - my) * (y1 - my))
        sxx += w * ((x2 - mx) * (x2 - mx))
        sxy += w * (x2 - mx) * (y2 - my)
        syy += w * ((y2 - my) * (y2 - my))
    }
    // 広がりのいちばん大きい向き
    val angle = 0.5 * atan2(2 * sxy, sxx - syy)
    var dx = cos(angle)
    var dy = sin(angle)
    if (dx * directionX + dy * directionY < 0) {
        dx = -dx
        dy = -dy
    }
    return doubleArrayOf(mx, my, dx, dy)
}

/** 軸が線分で埋まっている割合。短い軸(ノックの直後で途切れた)は下げる */
private fun confidenceOf(
    length: Double,
    covered: Double,
    radius: Double,
): Double = covered * min(1.0, length / (radius * 0.3))

/** ノックの近く(軸の手前側)に羽根の色があれば、確からしさに足す。color は API の ArrowColor(知らない名前は、無いのと同じ) */
private fun fletchBonus(
    hsv: HsvImage,
    nockX: Double,
    nockY: Double,
    trace: Trace,
    color: String?,
    radius: Double,
): Double {
    if (color == null) return 0.0
    val ranges = COLOR_RANGES[color] ?: return 0.0
    // 羽根はノックから軸に沿って少し先にある
    val cx = nockX + (trace.endX - nockX) * 0.15
    val cy = nockY + (trace.endY - nockY) * 0.15
    val half = max(4, jsRound(radius * 0.06))
    val x0 = max(0, jsRound(cx) - half)
    val y0 = max(0, jsRound(cy) - half)
    val x1 = min(hsv.width, jsRound(cx) + half)
    val y1 = min(hsv.height, jsRound(cy) + half)
    if (x1 <= x0 || y1 <= y0) return 0.0
    var hit = 0
    for (y in y0 until y1) {
        for (x in x0 until x1) {
            val i = y * hsv.width + x
            if (inRanges(ranges, hsv.h[i].toInt() and 0xFF, hsv.s[i].toInt() and 0xFF, hsv.v[i].toInt() and 0xFF)) hit++
        }
    }
    return if (hit.toDouble() / ((x1 - x0) * (y1 - y0)) >= 0.12) 0.3 else -0.2
}

/**
 * 確からしい順に並べ、先に選んだものとほぼ同じ所に刺さった推測(割れたノック・同じ軸に乗った
 * 別の塊からたどったもの)を除く。画面は先頭から本数だけ入れるので、同じ矢を二度数えないように
 */
internal fun distinctArrows(arrows: List<DetectedArrow>): List<DetectedArrow> {
    val kept = ArrayList<DetectedArrow>(arrows.size)
    for (arrow in arrows.sortedWith { a, b -> signOf(b.confidence - a.confidence) }) {
        if (kept.all { hypot(arrow.x - it.x, arrow.y - it.y) > DUPLICATE_DISTANCE }) kept.add(arrow)
    }
    return kept
}

/**
 * たどれた軸の直線が集まる点(矢の向きの消失点)。直線ごとに [通る点の x, y, 向きの x, y, 重み] を並べた
 * lines から最小二乗で求める。軸がほぼ平行(消失点が遠い)・2 本に満たないときは null。戻り値は [x, y]
 */
internal fun vanishingPoint(lines: DoubleArray): DoubleArray? {
    if (lines.size / 5 < 2) return null
    var a00 = 0.0
    var a01 = 0.0
    var a11 = 0.0
    var b0 = 0.0
    var b1 = 0.0
    var k = 0
    while (k < lines.size) {
        val px = lines[k]
        val py = lines[k + 1]
        val ux = lines[k + 2]
        val uy = lines[k + 3]
        val weight = lines[k + 4]
        k += 5
        // 直線に垂直な成分だけを測る射影
        val p00 = 1 - ux * ux
        val p01 = -ux * uy
        val p11 = 1 - uy * uy
        a00 += weight * p00
        a01 += weight * p01
        a11 += weight * p11
        b0 += weight * (p00 * px + p01 * py)
        b1 += weight * (p01 * px + p11 * py)
    }
    val smallest = (a00 + a11) / 2 - hypot((a00 - a11) / 2, a01)
    if (smallest < VANISHING_MIN_SPREAD * (a00 + a11)) return null
    val det = a00 * a11 - a01 * a01
    return doubleArrayOf((a11 * b0 - a01 * b1) / det, (a00 * b1 - a01 * b0) / det)
}

/**
 * 的の直径から、長さ・大きさを縮める比(80cm / 直径)。80cm より小さい的は確かめていないので縮めも
 * 伸ばしもしない。分からなければ 1
 */
internal fun targetSizeRatio(targetDiameterCm: Double?): Double {
    if (targetDiameterCm == null || !(targetDiameterCm > 0)) return 1.0
    return min(1.0, REFERENCE_TARGET_CM / targetDiameterCm)
}

/** ノックの色を探す範囲の組。測った色があれば明度の下限の段ごと、無ければよくある蛍光色をまとめて一つ */
private fun nockRangeSets(nockColor: String?): List<IntArray> {
    if (nockColor.isNullOrEmpty()) {
        var all = IntArray(0)
        for (color in DEFAULT_NOCK_COLORS) all += COLOR_RANGES.getValue(color)
        return listOf(all)
    }
    // 無彩色のノックは明度の段を使わず、明るいノックは上の段で明度の下限が 255 に揃うので、同じ範囲が並ぶ。
    // 同じ範囲は同じノックしか出さないので、一度だけ回す
    val sets = ArrayList<IntArray>(NOCK_MIN_VALUE_RATIOS.size)
    for (ratio in NOCK_MIN_VALUE_RATIOS) {
        val ranges = nockRanges(nockColor, ratio)
        if (sets.none { it.contentEquals(ranges) }) sets.add(ranges)
    }
    return sets
}

/**
 * 見つけた矢を、確からしい順に。nockColor は測ったノックの色(#rrggbb)、fletchColor は羽根の色の名前。
 * sizeRatio は的の直径の比(targetSizeRatio)
 */
internal fun detectArrows(
    hsv: HsvImage,
    segments: FloatArray,
    fit: TargetFit,
    nockColor: String?,
    fletchColor: String?,
    sizeRatio: Double = 1.0,
): List<DetectedArrow> {
    var nocks = DoubleArray(16)
    var count = 0
    for (ranges in nockRangeSets(nockColor)) {
        val found = findNocks(hsv, fit, ranges, sizeRatio)
        for (f in 0 until found.size / 2) {
            val x = found[f * 2]
            val y = found[f * 2 + 1]
            // 低い段で拾えたノックは、高い段でもほぼ同じ所に出る。同じノックを二度たどらない
            var isNew = true
            for (n in 0 until count) {
                if (!(hypot(nocks[n * 2] - x, nocks[n * 2 + 1] - y) >= fit.radius * 0.04)) isNew = false
            }
            if (!isNew) continue
            if (count * 2 == nocks.size) nocks = nocks.copyOf(nocks.size * 2)
            nocks[count * 2] = x
            nocks[count * 2 + 1] = y
            count++
        }
    }
    val maxLength = fit.radius * MAX_SHAFT_LENGTH * sizeRatio
    val tolerance = max(3.0, fit.radius * SHAFT_TOLERANCE)
    val entersTarget = { x: Double, y: Double ->
        val on = project(fit.homography, x, y)
        hypot(on[0] - 0.5, on[1] - 0.5) <= MAX_ENTRY_DISTANCE
    }

    val traced =
        Array(count) {
            traceShaft(
                nocks[it * 2],
                nocks[it * 2 + 1],
                segments,
                maxLength,
                tolerance,
                fit.centerX,
                fit.centerY,
                fit.radius,
            )
        }
    // 写真の軸は、どれも矢の向きの消失点へ向かって伸びる。的の中心の近くのノックは、中心への向きが
    // 軸の向きと大きくずれてたどれないので、たどれた軸から求めた消失点へ向かってたどり直す
    val lines = DoubleArray(count * 5)
    var lineCount = 0
    for (n in 0 until count) {
        val result = traced[n] ?: continue
        if (!entersTarget(result.endX, result.endY)) continue
        val nx = nocks[n * 2]
        val ny = nocks[n * 2 + 1]
        val length = max(hypot(result.endX - nx, result.endY - ny), 1e-9)
        lines[lineCount * 5] = nx
        lines[lineCount * 5 + 1] = ny
        lines[lineCount * 5 + 2] = (result.endX - nx) / length
        lines[lineCount * 5 + 3] = (result.endY - ny) / length
        lines[lineCount * 5 + 4] = confidenceOf(result.length, result.covered, fit.radius)
        lineCount++
    }
    val vanishing = vanishingPoint(lines.copyOf(lineCount * 5))
    if (vanishing != null) {
        for (n in 0 until count) {
            if (traced[n] != null) continue
            val nx = nocks[n * 2]
            val ny = nocks[n * 2 + 1]
            if (hypot(nx - vanishing[0], ny - vanishing[1]) <= fit.radius * VANISHING_NEAR) continue
            traced[n] =
                traceShaft(
                    nx,
                    ny,
                    segments,
                    maxLength,
                    tolerance,
                    vanishing[0],
                    vanishing[1],
                    fit.radius,
                )
        }
    }
    val arrows = ArrayList<DetectedArrow>(count)
    for (n in 0 until count) {
        val result = traced[n] ?: continue
        val on = project(fit.homography, result.endX, result.endY)
        if (hypot(on[0] - 0.5, on[1] - 0.5) > MAX_ENTRY_DISTANCE) continue
        var confidence = confidenceOf(result.length, result.covered, fit.radius)
        confidence += fletchBonus(hsv, nocks[n * 2], nocks[n * 2 + 1], result, fletchColor, fit.radius)
        arrows.add(DetectedArrow(on[0], on[1], jsRound(min(1.0, max(0.0, confidence)) * 1000) / 1000.0))
    }
    return distinctArrows(arrows)
}
