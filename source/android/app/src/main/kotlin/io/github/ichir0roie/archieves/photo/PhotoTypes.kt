package io.github.ichir0roie.archieves.photo

import io.github.ichir0roie.archieves.api.EstimatedArrowWrite
import io.github.ichir0roie.archieves.api.PhotoAnalysisWrite
import io.github.ichir0roie.archieves.core.score.EndPosition
import io.github.ichir0roie.archieves.core.score.ScoreDraft
import io.github.ichir0roie.archieves.core.vision.ANALYZER_VERSION
import kotlinx.serialization.Serializable

// 写真モードで端末に置く写真の形。Web の source/front/src/lib/photo/photoStore.ts・queuedAnalysis.ts と揃える

/**
 * 送る写真の大きさの上限(API の app/core/photos.py の PHOTO_MAX_BYTES と揃える)。超える写真は API が
 * 受け付けで弾き、送り直しても通らないので、撮ったときに断る
 */
const val PHOTO_MAX_BYTES = 30L * 1024 * 1024

/** 送る写真の形式。API が受けるもの(app/core/photos.py の PHOTO_EXTENSIONS) */
val PHOTO_CONTENT_TYPES = setOf("image/jpeg", "image/png", "image/webp")

/**
 * 写真を処理するときに渡す、ゲームの設定。
 *
 * @property nockColor ほかの人の矢と見分ける、ゲームの矢の色(#rrggbb)
 * @property fletchColor 羽根の色の名前
 * @property targetDiameterCm 的の直径(cm)。分からなければ null
 */
@Serializable
data class AnalysisSettings(
    val nockColor: String? = null,
    val fletchColor: String? = null,
    val targetDiameterCm: Double? = null,
)

/** 推測した矢。x・y は的に対する割合 */
@Serializable
data class QueuedEstimate(
    val x: Double,
    val y: Double,
    val confidence: Double,
)

/**
 * 端末で処理した結果(画像はファイルに分けて置く)。API に書く形(PhotoAnalysisWrite)と同じ中身。
 *
 * @property width 向きを直したあとの元の写真の大きさ。height も同じ
 * @property displayExtent 補正した表示の画像が写す、的の外の幅(的に対する割合)。補正しなければ null
 * @property homography 元の写真の px を、的に対する割合へ写す 3x3(行の順)。補正しなければ null
 * @property alignmentPoints 手で合わせた 4 点(元の写真の幅・高さに対する割合)。合わせていなければ null
 */
@Serializable
data class QueuedAnalysis(
    val analyzerVersion: String,
    val width: Int,
    val height: Int,
    val rectified: Boolean,
    val displayExtent: Double? = null,
    val homography: List<List<Double>>? = null,
    val estimates: List<QueuedEstimate> = emptyList(),
    val alignmentPoints: List<List<Double>>? = null,
)

/**
 * 端末に置いた写真。
 *
 * settings は、この写真を処理するときに使うゲームの設定。撮ったときの値を入れ、ゲームの設定が変わったら
 * 合わせ直す(PhotoQueue)。終了したあとに送るときにも使う
 *
 * @property analysis 端末で処理した結果。処理を終えるまでは null
 * @property analyzedWith analysis を出したときの設定。今の設定と違えば処理し直す
 */
data class QueuedPhoto(
    val id: String,
    val userId: String,
    val gameKey: String,
    val roundIndex: Int,
    val endIndex: Int,
    val endId: Int?,
    val contentType: String,
    val takenAt: Long,
    val settings: AnalysisSettings,
    val analysis: QueuedAnalysis? = null,
    val analyzedWith: AnalysisSettings? = null,
    val unreadable: Boolean = false,
    val endMissing: Boolean = false,
) {
    val position: EndPosition get() = EndPosition(roundIndex, endIndex)

    /** 済んだ結果が、今の処理(ANALYZER_VERSION)とこの設定で出したものか。違えば処理し直す */
    fun isAnalysisCurrent(with: AnalysisSettings = settings): Boolean =
        analysis != null && analysis.analyzerVersion == ANALYZER_VERSION && analyzedWith == with

    /** 送り待ち(終了したゲームの写真)。ゴミ箱のエンドの写真は、戻すまで数に入れない */
    val isWaitingToSend: Boolean get() = endId != null && !endMissing
}

/** 撮った写真を端末に置けなかったわけ */
enum class CaptureError {
    /** 読み込めなかった */
    CONVERT_FAILED,

    /** 大きすぎた */
    TOO_LARGE,

    /** カメラ・写真の選択を開けなかった */
    NO_CAMERA,
}

/**
 * 写真の送りの進み具合。
 *
 * @property remaining 送り待ちの数
 * @property failed 前に送ろうとして、送れなかったものがある(次の機会に送り直す)
 */
data class UploadStatus(
    val remaining: Int = 0,
    val failed: Boolean = false,
)

private val SIZE_CM = Regex("""^(\d+(?:\.\d+)?)cm$""")

/** 的の種類の直径(cm)。読めない名前なら null(処理は 80cm とみなす) */
fun targetDiameterCmOf(targetType: String): Double? =
    SIZE_CM
        .find(targetType)
        ?.groupValues
        ?.get(1)
        ?.toDouble()

/**
 * ゲームの今の、写真の処理に使う設定。ゲームの中のラウンドは同じ的にする(ScoreDraft.applySetup が
 * すべてのラウンドに当てる)ので、的の大きさは今のラウンドのものを、どのエンドの写真にも使う
 */
fun analysisSettingsOf(draft: ScoreDraft): AnalysisSettings =
    AnalysisSettings(
        nockColor = draft.sheet.nockColor,
        fletchColor = draft.sheet.fletchColor,
        targetDiameterCm = targetDiameterCmOf(draft.round.targetType),
    )

/** 処理の結果を、API に書く形にする(表示の画像は送ったキーで指す) */
fun QueuedAnalysis.toWrite(displayKey: String): PhotoAnalysisWrite =
    PhotoAnalysisWrite(
        displayKey = displayKey,
        analyzerVersion = analyzerVersion,
        width = width,
        height = height,
        rectified = rectified,
        displayExtent = displayExtent,
        homography = homography,
        estimates = estimates.map { EstimatedArrowWrite(it.x, it.y, it.confidence) },
        alignmentPoints = alignmentPoints,
    )
