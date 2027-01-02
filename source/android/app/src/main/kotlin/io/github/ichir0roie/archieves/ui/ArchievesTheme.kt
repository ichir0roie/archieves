package io.github.ichir0roie.archieves.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// 色は Web の source/front/src/app/globals.css の変数と揃える
private val LightColors =
    lightColorScheme(
        primary = Color(0xFF3D5BD9),
        onPrimary = Color(0xFFFFFFFF),
        background = Color(0xFFF4F5F7),
        onBackground = Color(0xFF1D2027),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF1D2027),
        onSurfaceVariant = Color(0xFF6A7080),
        outline = Color(0xFFDDE0E6),
        error = Color(0xFFB5382A),
    )

private val DarkColors =
    darkColorScheme(
        primary = Color(0xFF7B93F2),
        onPrimary = Color(0xFF10131C),
        background = Color(0xFF15171B),
        onBackground = Color(0xFFECEEF2),
        surface = Color(0xFF1F2228),
        onSurface = Color(0xFFECEEF2),
        onSurfaceVariant = Color(0xFFA0A6B3),
        outline = Color(0xFF343844),
        error = Color(0xFFEC7A6A),
    )

@Composable
fun ArchievesTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
