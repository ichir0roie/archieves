package io.github.ichir0roie.archieves.core.vision

import java.io.File
import javax.imageio.ImageIO

// テスト用の、的と矢の写った写真(source/testdata/photos。Web のテストも同じものを使う)。
// 何が写っているかは source/front/e2e/photoSamples.ts の表。的(1x1)を CORNERS へ射影で歪めて
// 畳の色の背景に置き、矢は刺さった点から (70, 230) px 先のノックまで描いてある

internal const val CANVAS_WIDTH = 1200
internal const val CANVAS_HEIGHT = 1600

/** 的(1x1)の四隅を置いた所。上が狭い台形で、下から見上げて撮ったように歪めてある */
private val CORNERS =
    doubleArrayOf(
        260.0,
        330.0,
        980.0,
        360.0,
        1060.0,
        1250.0,
        170.0,
        1210.0,
    )

internal val TESTDATA = File(System.getProperty("archieves.testdata"))

private val samples = HashMap<String, RgbImage>()

/** 写真を読む。同じ写真を何度も使うので、読んだものは取っておく(中身は書き換えない) */
internal fun loadSample(name: String): RgbImage =
    synchronized(samples) {
        samples.getOrPut(name) {
            val image = ImageIO.read(File(File(TESTDATA, "photos"), "$name.png"))
            val argb = image.getRGB(0, 0, image.width, image.height, null, 0, image.width)
            val data = ByteArray(argb.size * 3)
            for (i in argb.indices) {
                data[i * 3] = (argb[i] shr 16).toByte()
                data[i * 3 + 1] = (argb[i] shr 8).toByte()
                data[i * 3 + 2] = argb[i].toByte()
            }
            RgbImage(image.width, image.height, data)
        }
    }

/** 的の割合 → 写真の px */
internal fun sampleHomography(): DoubleArray =
    checkNotNull(
        perspectiveTransform(
            doubleArrayOf(0.0, 0.0, 1.0, 0.0, 1.0, 1.0, 0.0, 1.0),
            CORNERS,
        ),
    )

/** 的の割合の点の、写真の上の px */
internal fun toPhoto(
    x: Double,
    y: Double,
): Point {
    val on = project(sampleHomography(), x, y)
    return Point(on[0], on[1])
}

/** 合わせる 4 点の本当の位置(写真の幅・高さに対する割合) */
internal fun trueAlignment(): List<Point> =
    listOf(
        Point(0.5, 0.3),
        Point(0.7, 0.5),
        Point(0.5, 0.7),
        Point(0.3, 0.5),
    ).map {
        val on = toPhoto(it.x, it.y)
        Point(on.x / CANVAS_WIDTH, on.y / CANVAS_HEIGHT)
    }

/**
 * 画素ごとに、線形合同法の乱数で -amplitude〜amplitude を足す。
 * source/front/e2e/photos-testdata.spec.ts の withNoise と同じ式(同じ写真になる)
 */
internal fun withNoise(
    image: RgbImage,
    seed: Int,
    amplitude: Int,
): RgbImage {
    val data = ByteArray(image.data.size)
    var state = seed
    for (i in data.indices) {
        state = state * 1664525 + 1013904223
        val delta = ((state ushr 16) % (2 * amplitude + 1)) - amplitude
        data[i] = ((image.data[i].toInt() and 0xFF) + delta).coerceIn(0, 255).toByte()
    }
    return RgbImage(image.width, image.height, data)
}
