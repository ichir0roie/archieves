package io.github.ichir0roie.archieves.photo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.exifinterface.media.ExifInterface
import io.github.ichir0roie.archieves.core.vision.ANALYZER_VERSION
import io.github.ichir0roie.archieves.core.vision.AnalyzeOptions
import io.github.ichir0roie.archieves.core.vision.DISPLAY_EXTENT
import io.github.ichir0roie.archieves.core.vision.DISPLAY_JPEG_QUALITY
import io.github.ichir0roie.archieves.core.vision.DISPLAY_MAX_PX
import io.github.ichir0roie.archieves.core.vision.MAX_DECODED_PIXELS
import io.github.ichir0roie.archieves.core.vision.PREVIEW_JPEG_QUALITY
import io.github.ichir0roie.archieves.core.vision.PREVIEW_MAX_PX
import io.github.ichir0roie.archieves.core.vision.PixelAnalysis
import io.github.ichir0roie.archieves.core.vision.Point
import io.github.ichir0roie.archieves.core.vision.RgbImage
import io.github.ichir0roie.archieves.core.vision.analyzePixels
import io.github.ichir0roie.archieves.core.vision.decodeScale
import io.github.ichir0roie.archieves.core.vision.fitWithin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

// 写真のファイルを画素にする・画素を JPEG にする(端末の API を使う所)。画素の計算は core の vision。
// Web の source/front/src/lib/photo/vision/decode.ts と揃える

/**
 * 写真として読めない(壊れたファイル・画像でないファイル)。撮り直すしかない失敗だけに使う。
 * メモリが一時的に足りないだけの失敗は PhotoAnalysisFailedException で投げ、あとでやり直させる
 */
class PhotoUnreadableException(
    message: String,
) : Exception(message)

/** 写真のせいではない、一時的な失敗(メモリ切れなど)。あとでやり直す */
class PhotoAnalysisFailedException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/** API に送る元の写真の、JPEG への描き直しの品質(Web の toUploadable と同じ) */
private const val CONVERTED_JPEG_QUALITY = 92

/**
 * 処理のあいだに要るメモリの、読み込んだ画素 1 つあたりの見積り(バイト)。読み込んだ RGB(3)・線分を探す
 * 作業の配列(10 ほど)が同時に要る。実測より少し多めに取る
 */
private const val ANALYSIS_BYTES_PER_PIXEL = 14

/** 処理に使ってよい、アプリのメモリの上限に対する割合 */
private const val ANALYSIS_MEMORY_RATIO = 0.75

/** 表示の画像(16MB の RGBA)など、画素の数によらずに要る分(バイト) */
private const val ANALYSIS_FIXED_BYTES = 40L * 1024 * 1024

/**
 * 写真の大きさと形式。
 *
 * @property width 向きを直したあとの幅。height も同じ
 * @property orientation EXIF の向き(ExifInterface.ORIENTATION_*)
 */
class PhotoInfo(
    val width: Int,
    val height: Int,
    val mimeType: String?,
    val orientation: Int,
)

/** 90 度回す向き(縦と横が入れ替わる) */
private fun isTurned(orientation: Int): Boolean =
    orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
        orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
        orientation == ExifInterface.ORIENTATION_TRANSVERSE ||
        orientation == ExifInterface.ORIENTATION_ROTATE_270

private fun orientationOf(file: File): Int =
    try {
        ExifInterface(file).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    } catch (_: IOException) {
        // EXIF を持たない形式・読めないヘッダー。向きはそのままとして扱う
        ExifInterface.ORIENTATION_NORMAL
    }

/** ファイルを読み込まずに、大きさと形式だけを読む。画像でなければ null */
fun readPhotoInfo(file: File): PhotoInfo? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val orientation = orientationOf(file)
    val turned = isTurned(orientation)
    return PhotoInfo(
        width = if (turned) bounds.outHeight else bounds.outWidth,
        height = if (turned) bounds.outWidth else bounds.outHeight,
        mimeType = bounds.outMimeType,
        orientation = orientation,
    )
}

/** 向きを直す変換。BitmapFactory は EXIF の向きを見ないので、読み込んだあとに掛ける */
private fun orientationMatrix(orientation: Int): Matrix? =
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> Matrix().apply { setScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_180 -> Matrix().apply { setRotate(180f) }
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> Matrix().apply { setScale(1f, -1f) }
        ExifInterface.ORIENTATION_TRANSPOSE ->
            Matrix().apply {
                setRotate(90f)
                postScale(-1f, 1f)
            }
        ExifInterface.ORIENTATION_ROTATE_90 -> Matrix().apply { setRotate(90f) }
        ExifInterface.ORIENTATION_TRANSVERSE ->
            Matrix().apply {
                setRotate(270f)
                postScale(-1f, 1f)
            }
        ExifInterface.ORIENTATION_ROTATE_270 -> Matrix().apply { setRotate(270f) }
        else -> null
    }

/** 長い辺が maxPx を割らない範囲で、読み込むときに縮める倍率(2 の累乗) */
private fun sampleSizeFor(
    info: PhotoInfo,
    maxPx: Int,
): Int {
    var sample = 1
    while (max(info.width, info.height) / (sample * 2) >= maxPx) sample *= 2
    return sample
}

/**
 * 画面に出すための画像を、向きを直して読む(的を合わせる画面・色を測る画面・写真を大きく見る画面)。
 * 長い辺は maxPx ほどに縮める。読めなければ null
 */
fun decodeOrientedBitmap(
    file: File,
    maxPx: Int,
): Bitmap? {
    val info = readPhotoInfo(file) ?: return null
    return try {
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSizeFor(info, maxPx) }
        val decoded = BitmapFactory.decodeFile(file.path, options) ?: return null
        val size = fitWithin(decoded.width, decoded.height, maxPx)
        val scaled =
            if (size.width == decoded.width && size.height == decoded.height) {
                decoded
            } else {
                decoded.scale(size.width, size.height).also { if (it !== decoded) decoded.recycle() }
            }
        val matrix = orientationMatrix(info.orientation) ?: return scaled
        Bitmap.createBitmap(scaled, 0, 0, scaled.width, scaled.height, matrix, true).also { if (it !== scaled) scaled.recycle() }
    } catch (_: OutOfMemoryError) {
        null
    }
}

/** 画面に出す画像を、メモリの上の JPEG・PNG から読む(置き場から読んだ写真)。読めなければ null */
fun decodeBitmap(
    bytes: ByteArray,
    maxPx: Int,
): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
    return try {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    } catch (_: OutOfMemoryError) {
        null
    }
}

/**
 * 画像を RGB の画素にする。向きは、画素を並べるときに直す(回した画像をもう一枚作らない)。
 * 画素は一行ずつ読む(全部を一度に int で読むと、12MP の写真で 48MB 要る)
 */
fun Bitmap.toRgbImage(orientation: Int = ExifInterface.ORIENTATION_NORMAL): RgbImage {
    val w = width
    val h = height
    val turned = isTurned(orientation)
    val outWidth = if (turned) h else w
    val outHeight = if (turned) w else h
    // 出す位置は dx = ax*x + bx*y + cx、dy = ay*x + by*y + cy
    val (ax, bx, cx) =
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL, ExifInterface.ORIENTATION_ROTATE_180 -> Triple(-1, 0, w - 1)
            ExifInterface.ORIENTATION_TRANSPOSE, ExifInterface.ORIENTATION_ROTATE_270 -> Triple(0, 1, 0)
            ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSVERSE -> Triple(0, -1, h - 1)
            else -> Triple(1, 0, 0)
        }
    val (ay, by, cy) =
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_180, ExifInterface.ORIENTATION_FLIP_VERTICAL -> Triple(0, -1, h - 1)
            ExifInterface.ORIENTATION_TRANSPOSE, ExifInterface.ORIENTATION_ROTATE_90 -> Triple(1, 0, 0)
            ExifInterface.ORIENTATION_TRANSVERSE, ExifInterface.ORIENTATION_ROTATE_270 -> Triple(-1, 0, w - 1)
            else -> Triple(0, 1, 0)
        }
    val data = ByteArray(outWidth * outHeight * 3)
    val row = IntArray(w)
    val step = (ay * outWidth + ax) * 3
    for (y in 0 until h) {
        getPixels(row, 0, w, 0, y, w, 1)
        var p = ((by * y + cy) * outWidth + bx * y + cx) * 3
        for (x in 0 until w) {
            val color = row[x]
            data[p] = (color shr 16).toByte()
            data[p + 1] = (color shr 8).toByte()
            data[p + 2] = color.toByte()
            p += step
        }
    }
    return RgbImage(outWidth, outHeight, data)
}

private fun RgbImage.toBitmap(): Bitmap {
    val bitmap = createBitmap(width, height)
    val row = IntArray(width)
    var p = 0
    for (y in 0 until height) {
        for (x in 0 until width) {
            row[x] =
                (0xFF shl 24) or
                ((data[p].toInt() and 0xFF) shl 16) or
                ((data[p + 1].toInt() and 0xFF) shl 8) or
                (data[p + 2].toInt() and 0xFF)
            p += 3
        }
        bitmap.setPixels(row, 0, width, 0, y, width, 1)
    }
    return bitmap
}

private fun Bitmap.toJpeg(quality: Int): ByteArray {
    val out = ByteArrayOutputStream()
    if (!compress(Bitmap.CompressFormat.JPEG, quality, out)) throw PhotoAnalysisFailedException("could not encode the image")
    return out.toByteArray()
}

/** 読み込んだ写真と、向きを直したあとの元の写真の大きさ */
private class Decoded(
    val image: RgbImage,
    val width: Int,
    val height: Int,
)

/** 今のメモリの上限で、処理に渡せる画素の数 */
private fun pixelBudget(): Long {
    val usable = (Runtime.getRuntime().maxMemory() * ANALYSIS_MEMORY_RATIO).toLong() - ANALYSIS_FIXED_BYTES
    return (usable / ANALYSIS_BYTES_PER_PIXEL).coerceIn(1_000_000L, MAX_DECODED_PIXELS.toLong())
}

/** 向きを直して読み込む。大きな写真は、Web と同じ決まり(decodeScale)と端末のメモリに合わせて縮める */
private fun decode(file: File): Decoded {
    val info = readPhotoInfo(file) ?: throw PhotoUnreadableException("not an image: ${file.name}")
    val options = BitmapFactory.Options().apply { inSampleSize = decodeScale(info.width, info.height) }
    var bitmap = BitmapFactory.decodeFile(file.path, options) ?: throw PhotoUnreadableException("could not decode: ${file.name}")
    try {
        val pixels = bitmap.width.toLong() * bitmap.height
        val budget = pixelBudget()
        if (pixels > budget) {
            val shrink = sqrt(pixels.toDouble() / budget)
            val scaled =
                bitmap.scale(
                    max(1, (bitmap.width / shrink).roundToInt()),
                    max(1, (bitmap.height / shrink).roundToInt()),
                )
            if (scaled !== bitmap) bitmap.recycle()
            bitmap = scaled
        }
        return Decoded(bitmap.toRgbImage(info.orientation), info.width, info.height)
    } finally {
        bitmap.recycle()
    }
}

/** 処理の結果と、置く画像(JPEG) */
class AnalyzedPhoto(
    val analysis: QueuedAnalysis,
    val display: ByteArray,
    val preview: ByteArray,
)

/** 表示の画像と、それを縮めた荒い画像を JPEG にする。bitmap はここで手放す */
private fun encode(
    analysis: QueuedAnalysis,
    bitmap: Bitmap,
): AnalyzedPhoto {
    try {
        val display = bitmap.toJpeg(DISPLAY_JPEG_QUALITY)
        val size = fitWithin(bitmap.width, bitmap.height, PREVIEW_MAX_PX)
        val small = bitmap.scale(size.width, size.height)
        try {
            return AnalyzedPhoto(analysis, display, small.toJpeg(PREVIEW_JPEG_QUALITY))
        } finally {
            if (small !== bitmap) small.recycle()
        }
    } finally {
        bitmap.recycle()
    }
}

/**
 * 写真を処理する(的の補正と矢の推測)。重いので、画面を止めない所(Dispatchers.Default)で回す。
 * 読めなければ PhotoUnreadableException、メモリ切れなど一時的な失敗は PhotoAnalysisFailedException。
 * 取り消されたら、次の段(読み込み・計算・書き出し)に進まずに止まる
 */
suspend fun analyzePhotoFile(
    file: File,
    options: AnalyzeOptions,
): AnalyzedPhoto =
    withContext(Dispatchers.Default) {
        try {
            val decoded = decode(file)
            ensureActive()
            val result = analyzePixels(decoded.image, decoded.width, options)
            ensureActive()
            val base =
                QueuedAnalysis(
                    analyzerVersion = ANALYZER_VERSION,
                    width = decoded.width,
                    height = decoded.height,
                    rectified = false,
                    alignmentPoints = options.alignment?.map { listOf(it.x, it.y) },
                )
            when (result) {
                PixelAnalysis.NotRectified -> {
                    // 補正できなければ、向きを直して縮めただけの画像にする
                    val full = decoded.image.toBitmap()
                    val size = fitWithin(full.width, full.height, DISPLAY_MAX_PX)
                    val fitted = full.scale(size.width, size.height)
                    if (fitted !== full) full.recycle()
                    encode(base, fitted)
                }
                is PixelAnalysis.Rectified -> {
                    val bitmap = createBitmap(DISPLAY_MAX_PX, DISPLAY_MAX_PX)
                    bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(result.display))
                    val h = result.homography
                    encode(
                        base.copy(
                            rectified = true,
                            displayExtent = DISPLAY_EXTENT,
                            homography = listOf(listOf(h[0], h[1], h[2]), listOf(h[3], h[4], h[5]), listOf(h[6], h[7], h[8])),
                            estimates = result.estimates.map { QueuedEstimate(it.x, it.y, it.confidence) },
                        ),
                        bitmap,
                    )
                }
            }
        } catch (e: OutOfMemoryError) {
            throw PhotoAnalysisFailedException("out of memory while analyzing the photo", e)
        }
    }

/**
 * 撮った・選んだ写真を、API が受ける形式にする。JPEG・PNG・WebP はそのまま、HEIC などは JPEG に描き直して
 * file を置き換える。形式(Content-Type)を返す。画像として読めなければ null
 */
fun toUploadable(file: File): String? {
    val info = readPhotoInfo(file) ?: return null
    if (info.mimeType in PHOTO_CONTENT_TYPES) return info.mimeType
    // 描き直すときに EXIF は残らないので、向きを画素に焼き込む。端末で読み込める大きさまでは縮めない
    val limit = sqrt(min(pixelBudget(), MAX_DECODED_PIXELS.toLong()).toDouble() * max(info.width, info.height) / min(info.width, info.height))
    val bitmap = decodeOrientedBitmap(file, limit.toInt()) ?: return null
    return try {
        file.writeBytes(bitmap.toJpeg(CONVERTED_JPEG_QUALITY))
        "image/jpeg"
    } catch (_: PhotoAnalysisFailedException) {
        null
    } catch (_: OutOfMemoryError) {
        null
    } catch (_: IOException) {
        null
    } finally {
        bitmap.recycle()
    }
}

/** API の alignment_points・端末の控えの 4 点を、core の形にする */
fun List<List<Double>>.toPoints(): List<Point> = map { Point(it[0], it[1]) }
