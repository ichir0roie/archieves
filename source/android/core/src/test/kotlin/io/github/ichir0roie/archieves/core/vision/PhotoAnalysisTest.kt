package io.github.ichir0roie.archieves.core.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

// 写真の処理を、描いた写真(PhotoSamples.kt)で、刺さった点が分かる形で確かめる。
// Web の source/front/e2e/photo-vision.spec.ts と同じことを、同じ幅で確かめる
class PhotoAnalysisTest {
    private val truePoints =
        listOf(
            Point(0.5, 0.5),
            Point(0.42, 0.6),
            Point(0.62, 0.45),
            Point(0.55, 0.7),
        )

    private fun analyze(
        image: RgbImage,
        options: AnalyzeOptions = AnalyzeOptions(),
    ): PixelAnalysis = analyzePixels(image, image.width, options)

    private fun rectified(result: PixelAnalysis): PixelAnalysis.Rectified {
        assertTrue("not rectified", result is PixelAnalysis.Rectified)
        return result as PixelAnalysis.Rectified
    }

    private fun estimatesOf(result: PixelAnalysis): List<DetectedArrow> = rectified(result).estimates

    private fun nearest(
        estimates: List<DetectedArrow>,
        x: Double,
        y: Double,
    ): Double = estimates.minOfOrNull { hypot(it.x - x, it.y - y) } ?: Double.POSITIVE_INFINITY

    @Test
    fun `斜めから撮った写真を補正し、矢を推測する`() {
        val result = rectified(analyze(loadSample("four-arrows")))

        assertEquals(DISPLAY_MAX_PX * DISPLAY_MAX_PX * 4, result.display.size)
        assertEquals(truePoints.size, result.estimates.size)
        for (point in truePoints) assertTrue(nearest(result.estimates, point.x, point.y) < 0.02)
        for (estimate in result.estimates) {
            assertTrue(estimate.confidence > 0)
            assertTrue(estimate.confidence <= 1)
        }
        // 元の写真の px を、的に対する割合へ写す
        for (point in listOf(Point(0.2, 0.3), Point(0.7, 0.8))) {
            val photo = toPhoto(point.x, point.y)
            val target = project(result.homography, photo.x, photo.y)
            assertTrue(hypot(target[0] - point.x, target[1] - point.y) < 0.01)
        }
    }

    @Test
    fun `補正した表示の画像は、的がまっすぐ中央に写る`() {
        val result = rectified(analyze(loadSample("no-arrows")))
        val rgb = ByteArray(DISPLAY_MAX_PX * DISPLAY_MAX_PX * 3)
        for (i in 0 until DISPLAY_MAX_PX * DISPLAY_MAX_PX) result.display.copyInto(rgb, i * 3, i * 4, i * 4 + 3)
        val gold = ringMasks(rgbToHsv(RgbImage(DISPLAY_MAX_PX, DISPLAY_MAX_PX, rgb))).yellow.data
        val unit = DISPLAY_MAX_PX / (1 + 2 * DISPLAY_EXTENT)
        // 畳も金と同じ色相なので、中央の近くだけを見る
        val lo = jsRound(DISPLAY_MAX_PX / 2 - unit * 0.3)
        val hi = jsRound(DISPLAY_MAX_PX / 2 + unit * 0.3)
        val xs = ArrayList<Int>()
        val ys = ArrayList<Int>()
        for (y in lo until hi) {
            for (x in lo until hi) {
                if (gold[y * DISPLAY_MAX_PX + x].toInt() != 0) {
                    xs.add(x)
                    ys.add(y)
                }
            }
        }

        // 金の中心は表示の画像の中央、金の幅は的の 2 割
        assertTrue(abs(xs.average() - DISPLAY_MAX_PX / 2) < 10)
        assertTrue(abs(ys.average() - DISPLAY_MAX_PX / 2) < 10)
        assertTrue(abs(xs.max() - xs.min() - unit * 0.2) < 15)
        assertTrue(abs(ys.max() - ys.min() - unit * 0.2) < 15)
        assertEquals(emptyList<DetectedArrow>(), result.estimates)
    }

    @Test
    fun `ゲームのノックの色の矢だけを取る`() {
        val image = loadSample("two-nock-colors")

        val everyone = estimatesOf(analyze(image))
        // ノックの色は、矢の写真から測った色(描いたノックの色)
        val green = estimatesOf(analyze(image, AnalyzeOptions(nockColor = "#3cff28")))
        val orange = estimatesOf(analyze(image, AnalyzeOptions(nockColor = "#ff7800")))

        assertEquals(4, everyone.size)
        assertEquals(2, green.size)
        assertTrue(nearest(green, 0.5, 0.5) < 0.02)
        assertTrue(nearest(green, 0.42, 0.6) < 0.02)
        assertEquals(2, orange.size)
        assertTrue(nearest(orange, 0.62, 0.45) < 0.02)
        assertTrue(nearest(orange, 0.55, 0.7) < 0.02)
    }

    @Test
    fun `測ったノックの色は、その色相のまわりで探す`() {
        val hues = { ranges: IntArray -> (ranges.indices step 3).map { ranges[it] }.toSet() }
        // 赤は色相の 0 と 180 をまたぐので、両側を探す
        val red = nockRanges("#e02020")
        assertEquals(2 * 6, red.size)
        assertTrue(0 in hues(red) && 180 in hues(red))
        // 赤紫は色相の 180 をまたぐ
        val magenta = nockRanges("#ff2050")
        assertEquals(2 * 6, magenta.size)
        assertTrue(0 in hues(magenta) && 180 in hues(magenta))
        // 白は色相が決まらないので、明るさで探す
        val white = nockRanges("#f5f5f5")
        assertEquals(6, white.size)
        assertEquals(0, white[0])
        assertEquals(180, white[3])
        assertTrue(white[4] <= ACHROMATIC_SATURATION)
        assertTrue(white[2] > 150)
    }

    @Test
    fun `色として読めないノックの色では、矢を取らない`() {
        assertEquals(0, nockRanges("green").size)
        assertEquals(0, nockRanges("#12345").size)
        assertEquals(0, nockRanges("#gggggg").size)

        val estimates = estimatesOf(analyze(loadSample("two-arrows"), AnalyzeOptions(nockColor = "green")))
        assertEquals(emptyList<DetectedArrow>(), estimates)
    }

    @Test
    fun `羽根の色で確からしさが上がる・下がる`() {
        val image = loadSample("two-arrows")

        val plain = estimatesOf(analyze(image))
        val matching = estimatesOf(analyze(image, AnalyzeOptions(fletchColor = "white")))
        // オレンジの羽根は写っていない(青は的の帯にあるので使わない)
        val other = estimatesOf(analyze(image, AnalyzeOptions(fletchColor = "orange")))
        // 知らない名前の色は、決めていないのと同じ
        val unknown = estimatesOf(analyze(image, AnalyzeOptions(fletchColor = "turquoise")))

        assertTrue(matching.minOf { it.confidence } > other.maxOf { it.confidence })
        assertTrue(plain.sumOf { it.confidence } > other.sumOf { it.confidence })
        assertEquals(plain, unknown)
    }

    @Test
    fun `的のまわりの、矢に似たものは取らない`() {
        // 軸の短すぎる矢(ノックの直後で途切れる)・的から離れすぎた所で終わる軸(台・背景の色の塊からたどった線)・
        // 赤に囲まれない黄の丸・細長い黄の帯・的から遠い緑の塊・軸の無い緑の塊・光で割れた一つのノックは、推測にしない
        val estimates = estimatesOf(analyze(loadSample("lookalikes")))

        assertEquals(1, estimates.size)
        assertTrue(nearest(estimates, 0.5, 0.5) < 0.02)
    }

    @Test
    fun `青い背景の上の的は、赤の帯から補正する`() {
        val estimates = estimatesOf(analyze(loadSample("blue-background")))

        assertTrue(nearest(estimates, 0.5, 0.5) < 0.03)
    }

    /** 日陰で青くかぶった写真にする。色の薄い所(白い紙・黒い帯)だけが、決まった色の幅では青に入る色になる */
    private fun inShade(image: RgbImage): RgbImage {
        val data = image.data.copyOf()
        for (i in data.indices step 3) {
            val r = data[i].toInt() and 0xFF
            val g = data[i + 1].toInt() and 0xFF
            val b = data[i + 2].toInt() and 0xFF
            val high = maxOf(r, g, b)
            val low = minOf(r, g, b)
            if (high - low > 40) continue
            data[i] = jsRound(18 + high * 0.42).toByte()
            data[i + 1] = jsRound(35 + high * 0.53).toByte()
            data[i + 2] = jsRound(60 + high * 0.74).toByte()
        }
        return RgbImage(image.width, image.height, data)
    }

    /** 矢が集まって破れた的にする。金の左下を破れた紙の白で抜き、右上だけを残す */
    private fun withTornGold(image: RgbImage): RgbImage {
        val data = image.data.copyOf()
        var y = 0.38
        while (y <= 0.62) {
            var x = 0.38
            while (x <= 0.62) {
                if (!(hypot(x - 0.5, y - 0.5) > 0.102 || x - y > 0.03)) {
                    val photo = toPhoto(x, y)
                    val p = (jsRound(photo.y) * image.width + jsRound(photo.x)) * 3
                    data.fill(245.toByte(), p, p + 3)
                }
                x += 0.0005
            }
            y += 0.0005
        }
        return RgbImage(image.width, image.height, data)
    }

    private fun assertRectifiedInPlace(image: RgbImage) {
        val fit = checkNotNull(findTarget(image))
        val points = checkNotNull(alignmentPointsOf(fit.homography, image.width, image.height))
        for ((i, truth) in trueAlignment().withIndex()) {
            val off = hypot((points[i].x - truth.x) * CANVAS_WIDTH, (points[i].y - truth.y) * CANVAS_HEIGHT)
            assertTrue("point $i is $off px off", off < 12)
        }
    }

    @Test
    fun `金の破れた的を、ずれずに補正する`() {
        assertRectifiedInPlace(withTornGold(loadSample("no-arrows")))
    }

    @Test
    fun `日陰の、金の破れた的を、ずれずに補正する`() {
        assertRectifiedInPlace(inShade(withTornGold(loadSample("no-arrows"))))
    }

    @Test
    fun `的の無い写真・赤い背景の上の黄の丸は補正しない`() {
        assertEquals(PixelAnalysis.NotRectified, analyze(loadSample("no-target")))
        assertEquals(PixelAnalysis.NotRectified, analyze(loadSample("gold-on-red")))
    }

    @Test
    fun `何も写っていない画像からは線分が出ない`() {
        assertEquals(0, findSegments(ByteArray(50 * 50), 50, 50).size)
        // LSD が縮めると 2px に満たない画像
        assertEquals(0, findSegments(ByteArray(2 * 2), 2, 2).size)
    }

    @Test
    fun `所々隠れた軸を、的に刺さる所までたどる`() {
        // ノック (0, 0) から上(的の中心の側)へ伸びる軸。途中の 80px は羽根・印字で見えず、
        // 300px で的に刺さる。その先に離れて一つある短い線分(的の線・穴の縁)までは行かない
        val segments = floatArrayOf(0f, -20f, 0f, -100f, 0f, -180f, 0f, -300f, 0f, -360f, 0f, -372f)

        val traced = checkNotNull(traceShaft(0.0, 0.0, segments, 500.0, 3.0, 0.0, -1000.0))

        assertTrue(abs(traced.endX) < 1)
        assertTrue(abs(traced.length - 300) <= 4)
    }

    @Test
    fun `軸の直線を横切る短い縁は、軸とみなさない`() {
        // 軸は 200px で的に刺さる。その先の穴の縁(短く、軸と向きの違う線分)が軸の延長の幅の中に
        // 並んでいても、軸が続いているとはみなさない
        val holes = (0 until 8).flatMap { listOf(-6f, -215f - 15 * it, 6f, -224f - 15 * it) }
        val segments = (listOf(0f, -20f, 0f, -200f) + holes).toFloatArray()

        val traced = checkNotNull(traceShaft(0.0, 0.0, segments, 500.0, 8.0, 0.0, -1000.0))

        assertTrue(abs(traced.length - 200) <= 4)
    }

    @Test
    fun `軸の直線は、乗った線分に当て直す`() {
        // ノックの中心が軸から少しずれていても、軸の線分に当てた直線で遠くまでたどる
        val segments = (0 until 7).flatMap { listOf(0f, -20f - 60 * it, 0.5f, -60f - 60 * it) }.toFloatArray()

        val traced = checkNotNull(traceShaft(5.0, 0.0, segments, 500.0, 3.0, 0.0, -1000.0))

        assertTrue(abs(traced.endX) < 2)
        assertTrue(abs(traced.endY + 420) <= 4)
    }

    @Test
    fun `的から遠ざかる線はたどらない`() {
        // ノックから的と逆の向きへ伸びる線(畳の筋・台の縁)はたどらない
        assertNull(traceShaft(0.0, 0.0, floatArrayOf(0f, 20f, 0f, 300f), 500.0, 3.0, 0.0, -1000.0))
        // 線分が一つも無い
        assertNull(traceShaft(0.0, 0.0, FloatArray(0), 500.0, 3.0, 0.0, -1000.0))
    }

    @Test
    fun `中心のそばのノックは、軸の集まる点へ向かってたどる`() {
        // 軸はどれも、左下の外(矢の向きの消失点)から放射状に伸びる。中心の真下のノックは、
        // 的の中心への向き(上)と軸の向き(左)が 60 度より大きくずれる
        val estimates = estimatesOf(analyze(loadSample("radiating")))

        assertEquals(4, estimates.size)
        assertTrue(nearest(estimates, 0.5, 0.8) < 0.02)
    }

    @Test
    fun `軸の集まる点は、広がった直線からだけ求める`() {
        val half = sqrt(0.5)
        val lines =
            doubleArrayOf(
                100.0, 0.0, -1.0, 0.0, 1.0,
                0.0, 100.0, 0.0, -1.0, 1.0,
                70.0, 70.0, -half, -half, 0.5,
            )

        val vanishing = checkNotNull(vanishingPoint(lines))

        assertTrue(abs(vanishing[0]) < 1e-6)
        assertTrue(abs(vanishing[1]) < 1e-6)
        // 1 本だけ・平行な軸からは決まらない
        assertNull(vanishingPoint(lines.copyOf(5)))
        assertNull(vanishingPoint((0 until 3).flatMap { listOf(0.0, it.toDouble(), 1.0, 0.0, 1.0) }.toDoubleArray()))
    }

    @Test
    fun `同じ所の推測は、確からしい順に一度だけ取る`() {
        val distinct =
            distinctArrows(
                listOf(
                    DetectedArrow(0.5, 0.5, 0.4),
                    DetectedArrow(0.505, 0.5, 0.9),
                    DetectedArrow(0.6, 0.4, 0.6),
                ),
            )

        assertEquals(listOf(Point(0.505, 0.5), Point(0.6, 0.4)), distinct.map { Point(it.x, it.y) })
    }

    @Test
    fun `同じ確からしさの推測は、見つけた順に並ぶ`() {
        val arrows = (0 until 5).map { DetectedArrow(0.1 * it, 0.2, 0.5) }

        assertEquals(arrows, distinctArrows(arrows))
    }

    @Test
    fun `合わせる 4 点は、自動の補正に沿う`() {
        val result = rectified(analyze(loadSample("no-arrows")))

        val points = checkNotNull(alignmentPointsOf(result.homography, CANVAS_WIDTH, CANVAS_HEIGHT))

        for ((i, truth) in trueAlignment().withIndex()) {
            assertTrue(hypot(points[i].x - truth.x, points[i].y - truth.y) < 0.01)
        }
        // 逆に写せない行列からは求まらない
        assertNull(alignmentPointsOf(DoubleArray(9), CANVAS_WIDTH, CANVAS_HEIGHT))
    }

    @Test
    fun `手で合わせた 4 点で、的の見つからない写真を補正する`() {
        // 色の帯の無い的(白黒に写った・色あせた)は見つからないが、手で合わせた 4 点で補正できる
        val gray = loadSample("grayscale")

        assertEquals(PixelAnalysis.NotRectified, analyze(gray))

        val result = rectified(analyze(gray, AnalyzeOptions(alignment = trueAlignment())))
        assertEquals(2, result.estimates.size)
        assertTrue(nearest(result.estimates, 0.5, 0.5) < 0.02)
        assertTrue(nearest(result.estimates, 0.42, 0.6) < 0.02)
        // 4 点から求めた写し方は、描いたときの写し方の逆
        val photo = toPhoto(0.3, 0.7)
        val target = project(result.homography, photo.x, photo.y)
        assertTrue(hypot(target[0] - 0.3, target[1] - 0.7) < 0.005)
    }

    @Test
    fun `4 点がそろっていない・つぶれているときは補正しない`() {
        val gray = loadSample("grayscale")
        val points = trueAlignment()

        assertEquals(PixelAnalysis.NotRectified, analyze(gray, AnalyzeOptions(alignment = points.take(3))))
        assertEquals(PixelAnalysis.NotRectified, analyze(gray, AnalyzeOptions(alignment = List(4) { points[0] })))
    }

    @Test
    fun `縮めて読み込んだ写真でも、元の写真の px から写す行列を返す`() {
        val image = loadSample("four-arrows")
        val full = rectified(analyzePixels(image, image.width))
        // 元の写真が 2 倍の大きさで、半分に縮めて読み込んだ
        val half = rectified(analyzePixels(image, image.width * 2))

        val inFull = project(full.homography, 600.0, 800.0)
        val inHalf = project(half.homography, 1200.0, 1600.0)
        assertEquals(inFull[0], inHalf[0], 1e-9)
        assertEquals(inFull[1], inHalf[1], 1e-9)
        assertEquals(full.estimates, half.estimates)
    }

    @Test
    fun `大きい写真は、Web と同じ倍率で縮めて読み込む`() {
        // 12MP は縮めない。48MP は半分。縦横のどちらも 2000px を割らない倍率だけ
        assertEquals(1, decodeScale(4000, 3000))
        assertEquals(2, decodeScale(8064, 6048))
        assertEquals(4, decodeScale(16320, 12240))
        assertEquals(1, decodeScale(1200, 1600))
        // 細長くて片方が 2000px を割る写真も、画素の数が 16MP に収まるまで縮める
        assertEquals(4, decodeScale(40000, 1900))
    }

    @Test
    fun `処理に渡す大きさ・表示の大きさを決める`() {
        assertEquals(ImageSize(4000, 3000), decodedSize(4000, 3000))
        val shrunk = decodedSize(8000, 6000)
        assertTrue(shrunk.width.toLong() * shrunk.height <= MAX_DECODED_PIXELS + shrunk.width)
        assertEquals(4.0 / 3, shrunk.width.toDouble() / shrunk.height, 1e-3)

        assertEquals(ImageSize(2000, 1500), fitWithin(4000, 3000, DISPLAY_MAX_PX))
        assertEquals(ImageSize(600, 800), fitWithin(1500, 2000, PREVIEW_MAX_PX))
        // 小さい写真は広げない。つぶれても 1px は残す
        assertEquals(ImageSize(1200, 1600), fitWithin(1200, 1600, DISPLAY_MAX_PX))
        assertEquals(ImageSize(800, 1), fitWithin(8000, 3, PREVIEW_MAX_PX))
    }

    @Test
    fun `画像は、幅と高さに合う数の画素を持つ`() {
        assertNotNull(RgbImage(2, 3, ByteArray(18)))
        assertThrows { RgbImage(2, 3, ByteArray(17)) }
        assertThrows { RgbImage(0, 3, ByteArray(0)) }
        // 元の写真の幅が分からないと、元の写真の px から写す行列を作れない
        assertThrows { analyzePixels(RgbImage(2, 3, ByteArray(18)), 0) }
    }

    @Test
    fun `1px の画像も落ちずに処理する`() {
        assertEquals(PixelAnalysis.NotRectified, analyzePixels(RgbImage(1, 1, ByteArray(3)), 1))
        assertFalse(analyzePixels(RgbImage(40, 30, ByteArray(40 * 30 * 3)), 40) is PixelAnalysis.Rectified)
    }

    private fun assertThrows(block: () -> Unit) {
        try {
            block()
        } catch (_: IllegalArgumentException) {
            return
        }
        throw AssertionError("expected an IllegalArgumentException")
    }
}
