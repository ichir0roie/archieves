package io.github.ichir0roie.archieves.core.vision

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

// 写真を読み込む・書き出すときの大きさの決め方。Web の source/front/src/lib/photo/vision/decode.ts の
// 計算だけの部分と揃える。ファイルを読む・向きを直す・JPEG に書くのは、アプリが端末の API で行う

/** 表示の画像(JPEG)の品質(0〜100) */
public const val DISPLAY_JPEG_QUALITY: Int = 85

/** 荒い画像の長い辺(px)。スマホの記入画面の的(横幅いっぱい)に重ねて、矢の刺さった所が分かる程度 */
public const val PREVIEW_MAX_PX: Int = 800

/** 荒い画像(JPEG)の品質(0〜100) */
public const val PREVIEW_JPEG_QUALITY: Int = 70

/**
 * 読み込む画素の数の上限。Web(iOS の Safari が描ける canvas の上限)と同じ大きさで処理するために揃える。
 * スマホの 12MP の写真はそのまま読み、大きな写真は縮めて収める
 */
public const val MAX_DECODED_PIXELS: Int = 16_000_000

public data class ImageSize(
    val width: Int,
    val height: Int,
)

/**
 * 写真を読み込むときに縮める倍率(1・2・4・8 など 2 の累乗)。width・height は向きを直したあとの大きさ。
 * 縦横のどちらも DISPLAY_MAX_PX を割らない倍率でだけ縮める(12MP の写真は縮めない)
 */
public fun decodeScale(
    width: Int,
    height: Int,
): Int {
    val most = min(width / DISPLAY_MAX_PX, height / DISPLAY_MAX_PX)
    var scale = 1
    for (candidate in intArrayOf(2, 4, 8)) {
        if (candidate <= most) scale = candidate
    }
    // 大きすぎる写真は、読み込める大きさまで縮める
    while ((width.toDouble() / scale) * (height.toDouble() / scale) > MAX_DECODED_PIXELS) scale *= 2
    return scale
}

/** 読み込んだ画像を処理に渡すときの大きさ。画素の数が MAX_DECODED_PIXELS を越えるなら、収まるまで縮める */
public fun decodedSize(
    width: Int,
    height: Int,
): ImageSize {
    val scale = max(1.0, sqrt((width.toDouble() * height) / MAX_DECODED_PIXELS))
    return ImageSize(jsRound(width / scale), jsRound(height / scale))
}

/**
 * 長い辺が maxPx に収まるよう縮めた大きさ(広げはしない)。補正できなかった写真の表示の画像
 * (DISPLAY_MAX_PX)・荒い画像(PREVIEW_MAX_PX)・色を測る画像(SAMPLE_IMAGE_MAX_PX)の大きさに使う
 */
public fun fitWithin(
    width: Int,
    height: Int,
    maxPx: Int,
): ImageSize {
    val scale = min(1.0, maxPx.toDouble() / max(width, height))
    return ImageSize(max(1, jsRound(width * scale)), max(1, jsRound(height * scale)))
}
