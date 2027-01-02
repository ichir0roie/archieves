package io.github.ichir0roie.archieves.core.vision

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// 矢の写真から、ノックの色を測る(矢の色の登録の画面)。Web の source/front/src/lib/photo/nockColor.ts と揃える。
//
// 押した所のまわりの小さな四角の画素から色を取る。ノックの縁には軸・羽根・背景・帯が混じるので、
// 押した所の真ん中の明るく鮮やかな画素の色相を基準にし、それに近い色相の画素のうち、鮮やかな方の
// 半分だけを平均する。ノックが小さく写ると四角に帯や羽根の鮮やかな色が入り、色相を問わずに
// 平均すると色相がずれる(赤のノックが紫に寄るなど)。色相の最頻値・中央値を基準にしても、
// 帯の画素の方が多いと帯の色になるので使わない。
// 何本かの矢のノックを押してもらい、それらを平均して登録の色にする。測った色は写真の処理が
// 探す色の幅に直す(Arrows.kt の nockRanges)。

/** 色。r・g・b は 0〜255 */
public data class Rgb(
    val r: Int,
    val g: Int,
    val b: Int,
)

/** 色を測る画像の長辺(px)。押した所の色だけを使うので、元の写真の大きさは要らない */
public const val SAMPLE_IMAGE_MAX_PX: Int = 1600

/** 押した所から取る四角の半分の幅(画像の長辺に対する割合)。ノックが写る大きさの半分ほど */
private const val PATCH_RATIO = 0.004

/** 押した所の四角の半分の幅(画面の px)。拡大して押したときは、画面でこれより広い所を取らない */
private const val PATCH_SCREEN_PX = 6

/** 基準の色相を取る、押した所の真ん中の四角の半分の幅(px) */
private const val CENTER_HALF = 1

/** 基準の色相からこれより離れた画素は、ノックでないとみなす(度) */
private const val HUE_TOLERANCE_DEG = 15

/** これより彩度の低い画素は色相が定まらないので、色相で選ばない */
private const val MIN_HUE_SATURATION = 0.25

/** 色相で選んだ画素がこれより少なければ、選ばずに四角の全部から平均する */
private const val MIN_HUE_PIXELS = 4

private fun saturation(color: Rgb): Double {
    val largest = max(color.r, max(color.g, color.b))
    return if (largest == 0) 0.0 else (largest - min(color.r, min(color.g, color.b))).toDouble() / largest
}

private fun chroma(color: Rgb): Int = max(color.r, max(color.g, color.b)) - min(color.r, min(color.g, color.b))

/** 色相(0〜360 度) */
private fun hue(color: Rgb): Double {
    val largest = max(color.r, max(color.g, color.b))
    val d = largest - min(color.r, min(color.g, color.b))
    if (d == 0) return 0.0
    val h =
        if (largest == color.r) {
            (color.g - color.b).toDouble() / d
        } else if (largest == color.g) {
            (color.b - color.r).toDouble() / d + 2
        } else {
            (color.r - color.g).toDouble() / d + 4
        }
    return (h * 60 + 360) % 360
}

private fun hueGap(
    a: Double,
    b: Double,
): Double {
    val d = abs(a - b) % 360
    return min(d, 360 - d)
}

/** 色相の平均。赤は 0 度と 360 度をまたぐので、円の上で平均する */
private fun meanHue(colors: List<Rgb>): Double {
    var x = 0.0
    for (color in colors) x += cos((hue(color) * PI) / 180)
    var y = 0.0
    for (color in colors) y += sin((hue(color) * PI) / 180)
    return ((atan2(y, x) * 180) / PI + 360) % 360
}

private fun collectPixels(
    image: RgbImage,
    x: Double,
    y: Double,
    half: Int,
): List<Rgb> {
    val pixels = ArrayList<Rgb>((2 * half + 1) * (2 * half + 1))
    for (py in jsRound(y) - half..jsRound(y) + half) {
        for (px in jsRound(x) - half..jsRound(x) + half) {
            if (px < 0 || py < 0 || px >= image.width || py >= image.height) continue
            val i = (py * image.width + px) * 3
            pixels.add(
                Rgb(
                    r = image.data[i].toInt() and 0xFF,
                    g = image.data[i + 1].toInt() and 0xFF,
                    b = image.data[i + 2].toInt() and 0xFF,
                ),
            )
        }
    }
    return pixels
}

/** JavaScript の sort に渡す比べ方(差の符号)。差が 0 なら並びを変えない */
private fun signOf(difference: Double): Int = if (difference > 0) 1 else if (difference < 0) -1 else 0

/**
 * 画像の (x, y)(px)のまわりの色。四角が画像の外なら null。
 * imagePxPerScreenPx は、画面の 1px に写る画像の px(拡大するほど小さい)。渡せば、四角を画面で
 * PATCH_SCREEN_PX より広くしない(拡大して小さなノックを押したとき、まわりの帯や羽根を拾わない)
 */
public fun sampleColor(
    image: RgbImage,
    x: Double,
    y: Double,
    imagePxPerScreenPx: Double? = null,
): Rgb? {
    if (!x.isFinite() || !y.isFinite()) return null
    val byImage = max(2, jsRound(max(image.width, image.height) * PATCH_RATIO))
    val half =
        if (imagePxPerScreenPx == null) {
            byImage
        } else {
            max(2, min(byImage, jsRound(PATCH_SCREEN_PX * imagePxPerScreenPx)))
        }
    val pixels = collectPixels(image, x, y, half)
    if (pixels.isEmpty()) return null
    val center = collectPixels(image, x, y, CENTER_HALF).sortedWith { a, b -> chroma(b) - chroma(a) }
    val centerHue = meanHue(center.take(max(1, (center.size + 1) / 2)))
    val near = pixels.filter { saturation(it) >= MIN_HUE_SATURATION && hueGap(hue(it), centerHue) <= HUE_TOLERANCE_DEG }
    // 押した所が軸・背景などの色の薄い所だと、色相で選べる画素がほとんど残らない
    val pool = if (near.size >= MIN_HUE_PIXELS) near else pixels
    val vivid =
        pool
            .sortedWith { a, b -> signOf(saturation(b) - saturation(a)) }
            .take(max(1, (pool.size + 1) / 2))
    return averageColor(vivid)
}

public fun averageColor(colors: List<Rgb>): Rgb {
    var r = 0
    var g = 0
    var b = 0
    for (color in colors) {
        r += color.r
        g += color.g
        b += color.b
    }
    val n = max(1, colors.size)
    return Rgb(
        r = jsRound(r.toDouble() / n),
        g = jsRound(g.toDouble() / n),
        b = jsRound(b.toDouble() / n),
    )
}

/** #rrggbb(小文字)。API が受けるノックの色の形 */
public fun toHex(color: Rgb): String =
    "#" + listOf(color.r, color.g, color.b).joinToString("") { it.coerceIn(0, 255).toString(16).padStart(2, '0') }
