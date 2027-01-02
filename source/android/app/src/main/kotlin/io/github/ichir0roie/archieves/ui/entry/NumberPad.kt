package io.github.ichir0roie.archieves.ui.entry

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import io.github.ichir0roie.archieves.core.score.MISS_SCORE
import io.github.ichir0roie.archieves.core.score.X_SCORE
import io.github.ichir0roie.archieves.core.score.scoreToLabel
import io.github.ichir0roie.archieves.ui.RingLine
import io.github.ichir0roie.archieves.ui.ringColors
import kotlin.math.cos
import kotlin.math.sin

// 数字のボタンで点数だけを入れる。並べ方は Web の NumberPadInput.tsx と揃える

/**
 * 利き手の親指の付け根(画面の下の角)を中心にした弧ごとの点数。よく撃つ高い点を、親指を伸ばさずに
 * 届く内側の弧に置く。radius は枠の一辺に対する割合
 */
private val ARCS: List<Pair<Double, List<Int>>> =
    listOf(
        0.3 to listOf(X_SCORE, 10, 9),
        0.56 to listOf(8, 7, 6, 5),
        0.82 to listOf(4, 3, 2, 1, MISS_SCORE),
    )

// 弧の上で使う角度(度)。0 が横、90 が真上。端のボタンが画面の縁で切れないよう少し内に寄せる
private const val MIN_ANGLE = 8.0
private const val MAX_ANGLE = 82.0

/**
 * @param enabled false なら押せない(エンドが満ちた・送っている)。満ちたことが分かるよう薄くする
 * @param rightHanded false なら左右を反転する
 * @param spread 親指の付け根からボタンまでの距離の、既定の並びに対する割合
 */
@Composable
fun NumberPad(
    enabled: Boolean,
    rightHanded: Boolean,
    onScore: (Int) -> Unit,
    modifier: Modifier = Modifier,
    spread: Float = 1f,
) {
    BoxWithConstraints(
        modifier = modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val side = min(min(maxWidth, maxHeight), 420.dp)
        val key = (side * 0.17f).coerceAtLeast(48.dp)
        Box(Modifier.size(side)) {
            for ((radius, scores) in ARCS) {
                scores.forEachIndexed { index, score ->
                    // 先頭(高い点)を真上の側に置き、横へ向かって下げていく
                    val angle = Math.toRadians(MAX_ANGLE - (MAX_ANGLE - MIN_ANGLE) * index / (scores.size - 1).coerceAtLeast(1))
                    val fromCorner = side * (radius * spread * cos(angle)).toFloat()
                    val fromBottom = side * (radius * spread * sin(angle)).toFloat()
                    val (ring, ink) = ringColors(score)
                    Box(
                        modifier =
                            Modifier
                                .offset(
                                    x = (if (rightHanded) side - fromCorner else fromCorner) - key / 2,
                                    y = side - fromBottom - key / 2,
                                ).size(key)
                                .alpha(if (enabled) 1f else 0.4f)
                                .clip(CircleShape)
                                .background(ring)
                                .border(1.dp, RingLine, CircleShape)
                                .clickable(enabled = enabled, role = Role.Button) { onScore(score) }
                                .testTag("key-${scoreToLabel(score)}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = scoreToLabel(score),
                            color = ink,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}
