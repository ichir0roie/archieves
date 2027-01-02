package io.github.ichir0roie.archieves.core.vision

import kotlin.math.max
import kotlin.math.min

// 写真モードの写真を処理する。的を正面に補正し、矢の刺さった点を推測する(画素の計算だけ。
// 画像の読み書きはアプリの側)。Web の source/front/src/lib/photo/vision/analyze.ts と揃える。
// 同じ結果になることは source/testdata/photos.json で確かめる。
//
// - 的が見つかれば(Target.kt)、表示の画像は的を正面から見た形の正方形にする。
//   的に対する割合で -DISPLAY_EXTENT から 1 + DISPLAY_EXTENT まで(的紙の外に刺さった矢も写す)
// - 矢は Arrows.kt で探し、確からしい順に返す
// - 的が見つからなければ、補正も推測もしない(表示の画像は向きを直して縮めただけのもの)
//
// 処理を変えたら ANALYZER_VERSION を上げる。

/** API に結果と一緒に残す、処理のバージョン */
public const val ANALYZER_VERSION: String = "android-1"

/**
 * 表示の画像の長辺(px)。スマホの写真で的が写る幅(2000〜2500px)に見合い、入力の画面のズームで
 * 見ても粗くない。これより大きくしても、元の写真に無い細かさは出ない
 */
public const val DISPLAY_MAX_PX: Int = 2000

/** 的と矢を探す作業画像の長辺(px)。的を見つけるにはこれで足り、元の大きさで探すより速い */
private const val WORK_PX = 1000

/** 補正した表示の画像に、的の外をどこまで写すか(的に対する割合) */
public const val DISPLAY_EXTENT: Double = 0.25

/** 返す推測の数の上限(1 エンドの矢の数より多めに返し、画面が本数で切る) */
private const val MAX_ESTIMATES = 24

/**
 * @property nockColor 測ったノックの色(#rrggbb)。決めていなければ null(よくある蛍光色を探す)
 * @property fletchColor 羽根の色の名前(API の ArrowColor。white・black・red・orange・yellow・green・blue・purple・pink)
 * @property alignment 人が合わせた 4 点(向きを直した元の写真の幅・高さに対する割合)。あれば的を探さずにこれで補正する
 * @property targetDiameterCm 的の直径(cm。ラウンドの的の種類から)。矢の写り方は的の半径に対する割合で
 *   決めているので、大きい的ほど実寸で長く・大きく見てしまう。分からなければ 80cm とみなす
 */
public data class AnalyzeOptions(
    val nockColor: String? = null,
    val fletchColor: String? = null,
    val alignment: List<Point>? = null,
    val targetDiameterCm: Double? = null,
)

public sealed interface PixelAnalysis {
    /** 的が見つからず、補正できなかった */
    public data object NotRectified : PixelAnalysis

    /**
     * @property homography 元の写真の px を、的に対する割合へ写す 3x3(行の順に 9 個。右下を 1 にしたもの)
     * @property estimates 推測した矢。確からしい順
     * @property display 補正した表示の画像(DISPLAY_MAX_PX 四方の RGBA。行の順に、画素ごとに 4 バイト)
     */
    public class Rectified(
        public val homography: DoubleArray,
        public val estimates: List<DetectedArrow>,
        public val display: ByteArray,
    ) : PixelAnalysis
}

/**
 * decoded は、向きを直して読み込んだ写真(元の写真より小さく読み込んでもよい)。
 * originalWidth は、向きを直したあとの元の写真の幅(homography を元の写真の px からのものにする)
 */
public fun analyzePixels(
    decoded: RgbImage,
    originalWidth: Int,
    options: AnalyzeOptions = AnalyzeOptions(),
): PixelAnalysis {
    require(originalWidth > 0) { "originalWidth must be positive: $originalWidth" }
    val workScale = min(1.0, WORK_PX.toDouble() / max(decoded.width, decoded.height))
    val work = if (workScale < 1) resizeArea(decoded, workScale) else decoded
    val alignment = options.alignment
    val found =
        if (alignment != null) {
            fitFromPoints(alignment.map { Point(it.x * work.width, it.y * work.height) })
        } else {
            findTarget(work)
        }
    val fit = found ?: return PixelAnalysis.NotRectified

    // 作業画像の px → 的の割合 を、読み込んだ画像の px・元の写真の px からのものにする
    val toDecoded = multiply(fit.homography, diagonal(workScale, workScale, 1.0))
    val decodedScale = decoded.width.toDouble() / originalWidth
    val toOriginal = multiply(toDecoded, diagonal(decodedScale, decodedScale, 1.0))
    // 的の割合 → 表示の画像の px
    val side = DISPLAY_MAX_PX
    val unit = side / (1 + 2 * DISPLAY_EXTENT)
    val toDisplay =
        doubleArrayOf(
            unit,
            0.0,
            unit * DISPLAY_EXTENT,
            0.0,
            unit,
            unit * DISPLAY_EXTENT,
            0.0,
            0.0,
            1.0,
        )
    val display = warpPerspectiveRgba(decoded, multiply(toDisplay, toDecoded), side, side)
    // 矢の軸は細いので、的を探した作業画像でなく、読み込んだ大きさの画像で探す
    val segments = findSegments(rgbToGray(decoded), decoded.width, decoded.height)
    val estimates =
        detectArrows(
            rgbToHsv(decoded),
            segments,
            scaleFit(fit, 1 / workScale),
            options.nockColor,
            options.fletchColor,
            targetSizeRatio(options.targetDiameterCm),
        ).take(MAX_ESTIMATES)
    return PixelAnalysis.Rectified(
        homography = DoubleArray(9) { toOriginal[it] / toOriginal[8] },
        estimates = estimates,
        display = display,
    )
}
