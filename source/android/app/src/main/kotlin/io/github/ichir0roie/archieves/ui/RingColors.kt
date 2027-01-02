package io.github.ichir0roie.archieves.ui

import androidx.compose.ui.graphics.Color

// Web の globals.css の .ring-* と揃える。的の色なので、暗い配色でも変えない
private val LightInk = Color(0xFFFFFFFF)
private val DarkInk = Color(0xFF1D2027)

/** 帯の境の線と、点を載せた丸の縁 */
val RingLine = Color(0xFF6A7080)

/** 帯の色と、その上に載せる文字の色 */
fun ringColors(score: Int): Pair<Color, Color> =
    when {
        score >= 9 -> Color(0xFFF2C230) to DarkInk
        score >= 7 -> Color(0xFFE2463A) to LightInk
        score >= 5 -> Color(0xFF3A8FE0) to LightInk
        score >= 3 -> DarkInk to LightInk
        score >= 1 -> LightInk to DarkInk
        else -> Color(0xFFD4D7DD) to DarkInk
    }
