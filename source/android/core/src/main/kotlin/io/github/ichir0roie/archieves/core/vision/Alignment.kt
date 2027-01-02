package io.github.ichir0roie.archieves.core.vision

import kotlin.math.min

// 写真の的を手で合わせる 4 点と、その 4 点から求める射影(ホモグラフィ)。
// Web の source/front/src/lib/photo/alignment.ts と揃える。
//
// 4 点は、赤の帯の外の線(7 点の外)の上・右・下・左。写真の上の位置は、向きを直した元の写真の
// 幅・高さに対する割合で持つ(API の PhotoAnalysisWrite の alignment_points)。
// 射影は 3x3 の行列を、行の順に 9 個の数(DoubleArray)で持つ

public data class Point(
    val x: Double,
    val y: Double,
)

/** 赤の帯の外の線の半径(的に対する割合。的の縁は 0.5) */
public const val ALIGNMENT_RADIUS: Double = 0.2

/** 4 点の、的の上の位置(的に対する割合)。上・右・下・左 */
public val ALIGNMENT_TARGET_POINTS: List<Point> =
    listOf(
        Point(0.5, 0.5 - ALIGNMENT_RADIUS),
        Point(0.5 + ALIGNMENT_RADIUS, 0.5),
        Point(0.5, 0.5 + ALIGNMENT_RADIUS),
        Point(0.5 - ALIGNMENT_RADIUS, 0.5),
    )

/**
 * 手で掴む 4 点の、的の上の位置(的に対する割合)。十字線(的の縦と横の直径)の端の、上・右・下・左。
 *
 * 画面では、保存する 4 点(7 点の外)でなく、一番大きい輪(的の縁)の上の 4 点を写真の px で持つ。手のぶれが
 * 内の輪では小さくなる。4 点だけで射影が一つに決まるので、一点を動かしてもほかの三点は動かない。
 * 十字線は向かい合う点を結ぶ直線で、交わる所が的の中心になる
 */
public val EDGE_POINTS: List<Point> =
    listOf(
        Point(0.5, 0.0),
        Point(1.0, 0.5),
        Point(0.5, 1.0),
        Point(0.0, 0.5),
    )

/** 的の縁の上の、奥行きの下限(中心を 1 とする)。60° 傾けて 80cm から撮っても 0.44 ほど */
private const val MIN_EDGE_DEPTH = 0.1

/** 点を x, y の順に並べた数にする */
internal fun flatten(points: List<Point>): DoubleArray =
    DoubleArray(points.size * 2) { if (it % 2 == 0) points[it / 2].x else points[it / 2].y }

/**
 * 4 組の対応から、from を to へ写す射影を求める。4 点がつぶれていて決まらなければ null
 */
public fun solveHomography(
    from: List<Point>,
    to: List<Point>,
): DoubleArray? {
    if (from.size != 4 || to.size != 4) return null
    return perspectiveTransform(flatten(from), flatten(to))
}

public fun applyHomography(
    h: DoubleArray,
    point: Point,
): Point {
    val w = h[6] * point.x + h[7] * point.y + h[8]
    return Point((h[0] * point.x + h[1] * point.y + h[2]) / w, (h[3] * point.x + h[4] * point.y + h[5]) / w)
}

/** 上 → 右 → 下 → 左 が、画像の上で時計回りの凸な四角になっている(補正が決まる) */
public fun isUsableAlignment(points: List<Point>): Boolean {
    if (points.size != 4) return false
    return points.indices.all { i ->
        val a = points[i]
        val b = points[(i + 1) % 4]
        val c = points[(i + 2) % 4]
        (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x) > 1e-6
    }
}

/** 合わせたことのない写真の、最初の 4 点。写真の中央に、短い辺の 3 割の円の上・右・下・左を置く */
public fun defaultAlignment(
    width: Int,
    height: Int,
): List<Point> {
    val radius = min(width, height) * 0.15
    val rx = radius / width
    val ry = radius / height
    return listOf(
        Point(0.5, 0.5 - ry),
        Point(0.5 + rx, 0.5),
        Point(0.5, 0.5 + ry),
        Point(0.5 - rx, 0.5),
    )
}

/**
 * 的の縁まで、写真の手前に写っている。4 点が凸な四角でも、つぶれ方によっては点と点の間の縁が地平線を越え、
 * 輪が双曲線に崩れる。縁の円の上で、射影の分母(奥行き)の一番小さい所を見る
 */
private fun keepsEdgeInFront(h: DoubleArray): Boolean {
    val atCenter = h[6] * 0.5 + h[7] * 0.5 + h[8]
    val nearest = atCenter - 0.5 * hypot(h[6], h[7])
    return nearest / atCenter > MIN_EDGE_DEPTH
}

/** 掴む 4 点(写真の px)から、的(的に対する割合)→ 写真の px の射影。並びが崩れていて決まらなければ null */
public fun handlesHomography(handles: List<Point>): DoubleArray? {
    if (!isUsableAlignment(handles)) return null
    val h = solveHomography(EDGE_POINTS, handles) ?: return null
    return if (keepsEdgeInFront(h)) h else null
}

/** 保存した 4 点(元の写真の幅・高さに対する割合)→ 掴む 4 点(写真の px)。決まらなければ null */
public fun handlesFromPoints(
    points: List<Point>,
    width: Int,
    height: Int,
): List<Point>? {
    if (!isUsableAlignment(points)) return null
    val h = solveHomography(ALIGNMENT_TARGET_POINTS, points.map { Point(it.x * width, it.y * height) }) ?: return null
    return if (keepsEdgeInFront(h)) EDGE_POINTS.map { applyHomography(h, it) } else null
}

/** 掴む 4 点(写真の px)→ 保存する 4 点(元の写真の幅・高さに対する割合)。決まらなければ null */
public fun handlesToPoints(
    handles: List<Point>,
    width: Int,
    height: Int,
): List<Point>? {
    val h = handlesHomography(handles) ?: return null
    val points =
        ALIGNMENT_TARGET_POINTS.map {
            val on = applyHomography(h, it)
            Point(on.x / width, on.y / height)
        }
    return if (isUsableAlignment(points)) points else null
}

/** index の点だけを delta だけ動かす。null なら 4 点とも動かす */
public fun moveHandles(
    handles: List<Point>,
    index: Int?,
    delta: Point,
): List<Point> =
    handles.mapIndexed { i, point ->
        if (index == null || i == index) Point(point.x + delta.x, point.y + delta.y) else point
    }
