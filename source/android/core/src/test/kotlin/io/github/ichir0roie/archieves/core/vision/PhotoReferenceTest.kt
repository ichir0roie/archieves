package io.github.ichir0roie.archieves.core.vision

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.max

// Web の処理(source/front/src/lib/photo)が出した結果(source/testdata/photos.json)と、同じ写真で同じ結果に
// なるかを確かめる。photos.json は source/front/e2e/photos-testdata.spec.ts が書き出す(手で直さない)
class PhotoReferenceTest {
    @Serializable
    private data class Noise(
        val seed: Int,
        val amplitude: Int,
    )

    @Serializable
    private data class SegmentsCase(
        val photo: String,
        val noise: Noise?,
        val count: Int,
        val sum: Double,
    )

    @Serializable
    private data class Options(
        val nockColor: String?,
        val fletchColor: String?,
        val alignment: List<List<Double>>?,
        val targetDiameterCm: Double?,
    )

    @Serializable
    private data class Estimate(
        val x: Double,
        val y: Double,
        val confidence: Double,
    )

    @Serializable
    private data class AnalysisCase(
        val photo: String,
        val noise: Noise?,
        val originalWidth: Int,
        val options: Options,
        val rectified: Boolean,
        val homography: List<Double>?,
        val estimates: List<Estimate>,
        val displaySums: List<Long>?,
    )

    @Serializable
    private data class Color(
        val r: Int,
        val g: Int,
        val b: Int,
    )

    @Serializable
    private data class NockSample(
        val photo: String,
        val x: Double,
        val y: Double,
        val imagePxPerScreenPx: Double?,
        val color: Color?,
    )

    @Serializable
    private data class Reference(
        val segments: List<SegmentsCase>,
        val analyses: List<AnalysisCase>,
        val nockSamples: List<NockSample>,
    )

    private val reference = Json.decodeFromString<Reference>(File(TESTDATA, "photos.json").readText())

    private fun imageOf(
        photo: String,
        noise: Noise?,
    ): RgbImage {
        val image = loadSample(photo)
        return if (noise == null) image else withNoise(image, noise.seed, noise.amplitude)
    }

    @Test
    fun `Web と同じ線分を見つける`() {
        assertTrue(reference.segments.isNotEmpty())
        for (case in reference.segments) {
            val image = imageOf(case.photo, case.noise)
            val segments = findSegments(rgbToGray(image), image.width, image.height)
            assertEquals("$case", case.count, segments.size / 4)
            // 線分の端は Float。和まで同じなら、どの線分も同じ所にある
            var sum = 0.0
            for (value in segments) sum += value
            assertEquals("$case", case.sum, sum, 0.0)
        }
    }

    @Test
    fun `Web と同じ補正と推測になる`() {
        assertTrue(reference.analyses.isNotEmpty())
        var worstHomography = 0.0
        var worstEstimate = 0.0
        for (case in reference.analyses) {
            val where = "${case.photo} ${case.noise} ${case.options} ${case.originalWidth}"
            val result =
                analyzePixels(
                    imageOf(case.photo, case.noise),
                    case.originalWidth,
                    AnalyzeOptions(
                        nockColor = case.options.nockColor,
                        fletchColor = case.options.fletchColor,
                        alignment = case.options.alignment?.map { Point(it[0], it[1]) },
                        targetDiameterCm = case.options.targetDiameterCm,
                    ),
                )
            assertEquals(where, case.rectified, result is PixelAnalysis.Rectified)
            if (result !is PixelAnalysis.Rectified) continue
            val homography = checkNotNull(case.homography)
            for (i in 0 until 9) {
                val difference = abs(result.homography[i] - homography[i]) / max(1.0, abs(homography[i]))
                worstHomography = max(worstHomography, difference)
                assertTrue("$where homography[$i] differs by $difference", difference <= TOLERANCE)
            }
            assertEquals(where, case.estimates.size, result.estimates.size)
            for ((i, expected) in case.estimates.withIndex()) {
                val actual = result.estimates[i]
                val difference = max(abs(actual.x - expected.x), abs(actual.y - expected.y))
                worstEstimate = max(worstEstimate, difference)
                assertTrue("$where estimates[$i] differs by $difference", difference <= TOLERANCE)
                assertEquals("$where estimates[$i]", expected.confidence, actual.confidence, 0.0)
            }
            val sums = LongArray(3)
            for (i in result.display.indices step 4) {
                for (c in 0 until 3) sums[c] += (result.display[i + c].toInt() and 0xFF).toLong()
            }
            assertEquals("$where display", checkNotNull(case.displaySums), sums.toList())
        }
        println("photos.json: homography は最大 $worstHomography、推測の位置は最大 $worstEstimate の差")
    }

    @Test
    fun `Web と同じノックの色を測る`() {
        assertTrue(reference.nockSamples.isNotEmpty())
        for (case in reference.nockSamples) {
            val color = sampleColor(loadSample(case.photo), case.x, case.y, case.imagePxPerScreenPx)
            assertEquals("$case", case.color?.let { Rgb(it.r, it.g, it.b) }, color)
        }
    }

    @Test
    fun `1200x1600 の写真を処理する時間を測る`() {
        // 基準にする数字を出すだけで、時間では落とさない。1 回目は JIT が温まる前
        val image = loadSample("four-arrows")
        val times = List(6) { millis { analyzePixels(image, image.width) } }
        println("analyzePixels(four-arrows 1200x1600): ${times.joinToString(" ")} ms")

        // 段ごとの内訳(analyzePixels と同じ順)
        val scale = 1000.0 / 1600
        lateinit var work: RgbImage
        lateinit var fit: TargetFit
        lateinit var segments: FloatArray
        val stages =
            listOf(
                "resizeArea" to millis { work = resizeArea(image, scale) },
                "findTarget" to millis { fit = checkNotNull(findTarget(work)) },
                "warpPerspectiveRgba" to
                    millis {
                        val toDisplay = diagonal(DISPLAY_MAX_PX / 1.5, DISPLAY_MAX_PX / 1.5, 1.0)
                        val toDecoded = multiply(fit.homography, diagonal(scale, scale, 1.0))
                        warpPerspectiveRgba(image, multiply(toDisplay, toDecoded), DISPLAY_MAX_PX, DISPLAY_MAX_PX)
                    },
                "findSegments" to millis { segments = findSegments(rgbToGray(image), image.width, image.height) },
                "detectArrows" to millis { detectArrows(rgbToHsv(image), segments, scaleFit(fit, 1 / scale), null, null) },
            )
        println("stages: ${stages.joinToString(" ") { "${it.first}=${it.second}ms" }}")
    }

    @Test
    fun `12MP の写真を処理する時間を測る`() {
        // スマホの写真の大きさ(3000x4000)。描いた写真を 2.5 倍に引き伸ばしたもので、時間の目安だけを出す
        val small = loadSample("four-arrows")
        val width = 3000
        val height = 4000
        val data = ByteArray(width * height * 3)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val from = ((y * 2 / 5) * small.width + x * 2 / 5) * 3
                small.data.copyInto(data, (y * width + x) * 3, from, from + 3)
            }
        }
        val image = RgbImage(width, height, data)
        var estimates = 0
        val times =
            List(3) {
                millis {
                    val result = analyzePixels(image, image.width)
                    estimates = (result as PixelAnalysis.Rectified).estimates.size
                }
            }
        assertEquals(4, estimates)
        println("analyzePixels(four-arrows を引き伸ばした 3000x4000): ${times.joinToString(" ")} ms")
    }

    private fun millis(block: () -> Unit): Long {
        val start = System.nanoTime()
        block()
        return (System.nanoTime() - start) / 1_000_000
    }

    private companion object {
        /** Web との差の上限。sin・exp などの最後の桁が JavaScript と JVM で違いうる分だけを許す */
        const val TOLERANCE = 1e-9
    }
}
