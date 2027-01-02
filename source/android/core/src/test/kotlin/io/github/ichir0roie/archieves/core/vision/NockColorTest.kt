package io.github.ichir0roie.archieves.core.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// ノックの色を測る計算。Web と同じ色になることは PhotoReferenceTest が photos.json で確かめる
class NockColorTest {
    /** color の一色の画像。patch があれば、(cx, cy) のまわりの half の四角だけその色にする */
    private fun image(
        width: Int,
        height: Int,
        color: Rgb,
        patch: Rgb? = null,
        cx: Int = 0,
        cy: Int = 0,
        half: Int = 0,
    ): RgbImage {
        val data = ByteArray(width * height * 3)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val inPatch = patch != null && x in cx - half..cx + half && y in cy - half..cy + half
                val c = if (inPatch) checkNotNull(patch) else color
                val i = (y * width + x) * 3
                data[i] = c.r.toByte()
                data[i + 1] = c.g.toByte()
                data[i + 2] = c.b.toByte()
            }
        }
        return RgbImage(width, height, data)
    }

    private val tatami = Rgb(176, 138, 80)
    private val green = Rgb(57, 255, 20)

    @Test
    fun `押した所のノックの色を測る`() {
        // 畳の上の、6px 四方ほどの小さなノック。まわりの畳を混ぜない
        val photo = image(400, 300, tatami, green, cx = 200, cy = 150, half = 3)

        assertEquals(green, sampleColor(photo, 200.0, 150.0))
        assertEquals(green, sampleColor(photo, 200.4, 149.6, imagePxPerScreenPx = 0.1))
    }

    @Test
    fun `拡大して押したときは、狭い四角から取る`() {
        // ノックのすぐ隣に、もっと鮮やかな同じ色相の帯がある。画像の大きさで決めた四角(半分の幅 6px)には入るが、
        // 拡大して押したときの四角(半分の幅 2px)には入らない
        val vivid = Rgb(0, 255, 0)
        val pale = Rgb(120, 200, 120)
        val data = image(1600, 1200, pale).data
        for (y in 0 until 1200) {
            for (x in 804 until 810) {
                val i = (y * 1600 + x) * 3
                data[i] = vivid.r.toByte()
                data[i + 1] = vivid.g.toByte()
                data[i + 2] = vivid.b.toByte()
            }
        }
        val photo = RgbImage(1600, 1200, data)

        // 広い四角では、鮮やかな方の半分(85 画素)に帯の 39 画素が入り、色が帯へ寄る
        assertEquals(Rgb(65, 225, 65), sampleColor(photo, 800.0, 600.0))
        assertEquals(pale, sampleColor(photo, 800.0, 600.0, imagePxPerScreenPx = 0.2))
    }

    @Test
    fun `色の薄い所を押したら、四角の全部から取る`() {
        val gray = Rgb(128, 128, 128)

        assertEquals(gray, sampleColor(image(100, 100, gray), 50.0, 50.0))
    }

    @Test
    fun `画像の外を押したら測れない`() {
        val photo = image(100, 100, tatami)

        assertNull(sampleColor(photo, -40.0, -40.0))
        assertNull(sampleColor(photo, 300.0, 50.0))
        assertNull(sampleColor(photo, Double.NaN, 50.0))
        // 角は、画像に入っている分だけから取る
        assertEquals(tatami, sampleColor(photo, 0.0, 0.0))
    }

    @Test
    fun `何本かの色を平均し、API の形にする`() {
        assertEquals(Rgb(128, 128, 21), averageColor(listOf(Rgb(255, 0, 20), Rgb(0, 255, 21))))
        assertEquals(Rgb(0, 0, 0), averageColor(emptyList()))
        assertEquals("#3cff28", toHex(Rgb(60, 255, 40)))
        assertEquals("#00000a", toHex(Rgb(0, 0, 10)))
    }
}
