package io.github.ichir0roie.archieves.core.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

// 手で合わせる 4 点の計算。Web の source/front/e2e/photo-vision.spec.ts の同じテストと揃える
class AlignmentTest {
    /** 点 p から、a と b を通る直線までの距離 */
    private fun distanceToLine(
        p: Point,
        a: Point,
        b: Point,
    ): Double = abs((b.x - a.x) * (p.y - a.y) - (b.y - a.y) * (p.x - a.x)) / hypot(b.x - a.x, b.y - a.y)

    /** 斜めから撮った写真の、合っている 4 点(的の縁の上。写真の px) */
    private fun trueHandles(): List<Point> = checkNotNull(handlesFromPoints(trueAlignment(), CANVAS_WIDTH, CANVAS_HEIGHT))

    @Test
    fun `一点を動かしても、ほかの三点は動かない`() {
        val start = trueHandles()
        for (index in 0 until 4) {
            val moved = moveHandles(start, index, Point(24.0, -18.0))

            for ((i, point) in moved.withIndex()) {
                assertEquals(if (i == index) Point(start[i].x + 24, start[i].y - 18) else start[i], point)
            }
            // 輪と十字線は、動かした点も残った点も通る
            val h = checkNotNull(handlesHomography(moved))
            val middle = applyHomography(h, Point(0.5, 0.5))
            assertTrue(distanceToLine(middle, moved[0], moved[2]) < 0.01)
            assertTrue(distanceToLine(middle, moved[1], moved[3]) < 0.01)
            // 保存して開き直しても、同じ所から始まる
            val points = checkNotNull(handlesToPoints(moved, CANVAS_WIDTH, CANVAS_HEIGHT))
            val reopened = checkNotNull(handlesFromPoints(points, CANVAS_WIDTH, CANVAS_HEIGHT))
            for ((i, point) in reopened.withIndex()) {
                assertTrue(hypot(point.x - moved[i].x, point.y - moved[i].y) < 0.01)
            }
        }
    }

    @Test
    fun `4 点をまとめて動かせる`() {
        val start = trueHandles()

        assertEquals(start.map { Point(it.x + 5, it.y - 7) }, moveHandles(start, null, Point(5.0, -7.0)))
    }

    @Test
    fun `並びの崩れた・つぶれすぎた 4 点は保存できない`() {
        val start = trueHandles()
        val (top, right, bottom, left) = start
        val save = { handles: List<Point> -> handlesToPoints(handles, CANVAS_WIDTH, CANVAS_HEIGHT) }

        assertNotNull(save(start))
        // 上の点を、下の点の向こうまで引いた
        assertNull(save(listOf(Point(bottom.x, bottom.y + 50), right, bottom, left)))
        // 凸な四角のままでも、上の点が左右を結ぶ線のすぐそばだと、縁の輪が双曲線に崩れる
        val between = Point((left.x + right.x) / 2, (left.y + right.y) / 2)
        val nearLine = Point(between.x + (top.x - between.x) * 0.02, between.y + (top.y - between.y) * 0.02)
        assertNull(save(listOf(nearLine, right, bottom, left)))
        // 4 点でない
        assertNull(save(start.take(3)))
        assertNull(handlesFromPoints(trueAlignment().take(3), CANVAS_WIDTH, CANVAS_HEIGHT))
    }

    @Test
    fun `合わせたことのない写真の 4 点は、中央の円の上に時計回りに並ぶ`() {
        val points = defaultAlignment(CANVAS_WIDTH, CANVAS_HEIGHT)

        assertTrue(isUsableAlignment(points))
        // 短い辺の 3 割の円。px では縦横とも同じ半径
        assertEquals(0.15 * CANVAS_WIDTH, (points[1].x - 0.5) * CANVAS_WIDTH, 1e-9)
        assertEquals(0.15 * CANVAS_WIDTH, (0.5 - points[0].y) * CANVAS_HEIGHT, 1e-9)
        assertNotNull(handlesFromPoints(points, CANVAS_WIDTH, CANVAS_HEIGHT))
        assertFalse(isUsableAlignment(points.reversed()))
    }

    @Test
    fun `4 組の対応から射影を求める`() {
        val from = EDGE_POINTS
        val to = trueHandles()
        val h = checkNotNull(solveHomography(from, to))

        for ((i, point) in from.withIndex()) {
            val mapped = applyHomography(h, point)
            assertTrue(hypot(mapped.x - to[i].x, mapped.y - to[i].y) < 1e-6)
        }
        assertEquals(1.0, h[8], 0.0)
        // 4 点が一つの直線の上につぶれていると決まらない
        assertNull(solveHomography(from, List(4) { Point(it.toDouble(), it.toDouble()) }))
        assertNull(solveHomography(from.take(3), to.take(3)))
    }

    @Test
    fun `的の上の 4 点は、赤の帯の外の線の上・右・下・左`() {
        assertEquals(
            listOf(Point(0.5, 0.3), Point(0.7, 0.5), Point(0.5, 0.7), Point(0.3, 0.5)),
            ALIGNMENT_TARGET_POINTS,
        )
    }
}
