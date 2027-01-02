package io.github.ichir0roie.archieves.ui

import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.google.zxing.WriterException
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.ByteMatrix
import com.google.zxing.qrcode.encoder.Encoder
import kotlin.math.floor

private const val TAG = "QrCode"

/** QR の周りに空ける白地(点の数)。規格が決めている幅で、これより狭いと読み取りにくい */
private const val QUIET_ZONE = 4

const val QR_CODE_TAG = "qr-code"

/** 文を QR の点の並びにする。作れなければ null(QR に収まらない長さ) */
fun qrModules(text: String): ByteMatrix? =
    try {
        Encoder.encode(text, ErrorCorrectionLevel.M).matrix
    } catch (e: WriterException) {
        Log.w(TAG, "QR を作れなかった", e)
        null
    }

/**
 * QR コード。作れなければ何も出さない(呼ぶ側が、文字でも渡せるようにしておく)。
 *
 * @param description 読み上げの名前
 */
@Composable
fun QrCode(
    text: String,
    description: String,
    modifier: Modifier = Modifier,
) {
    val modules = remember(text) { qrModules(text) } ?: return
    Canvas(
        modifier =
            modifier
                .aspectRatio(1f)
                .testTag(QR_CODE_TAG)
                .semantics {
                    contentDescription = description
                    role = Role.Image
                },
    ) {
        // 暗い地に明るい点の QR は、読めない読み取り機がある。ダークテーマでも白地に黒で描く
        drawRect(Color.White)
        // 点の境目が画素の途中に来るとにじむので、点の一辺を画素の整数倍にして、余りは周りの白地に回す
        val cell = floor(size.minDimension / (modules.width + QUIET_ZONE * 2))
        if (cell < 1f) return@Canvas
        val left = floor((size.width - cell * modules.width) / 2)
        val top = floor((size.height - cell * modules.height) / 2)
        for (y in 0 until modules.height) {
            for (x in 0 until modules.width) {
                if (modules.get(x, y).toInt() == 1) {
                    drawRect(
                        color = Color.Black,
                        topLeft = Offset(left + x * cell, top + y * cell),
                        size = Size(cell, cell),
                    )
                }
            }
        }
    }
}
