package io.github.ichir0roie.archieves.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// 色は Web の source/front/src/app/globals.css の変数と揃える。変数に無い役の色(container など)は、
// 同じ色合いの薄い・濃いものを当てる(当てないと、部品が Material の既定の紫になる)
private val LightColors =
    lightColorScheme(
        primary = Color(0xFF3D5BD9),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFDDE3FA),
        onPrimaryContainer = Color(0xFF14235E),
        secondary = Color(0xFF3D5BD9),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFDDE3FA),
        onSecondaryContainer = Color(0xFF14235E),
        // Web の --ok。済んだ・次に押す、の印
        tertiary = Color(0xFF1F8A5B),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFD3EFE2),
        onTertiaryContainer = Color(0xFF0B3A25),
        background = Color(0xFFF4F5F7),
        onBackground = Color(0xFF1D2027),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF1D2027),
        surfaceVariant = Color(0xFFECEEF2),
        onSurfaceVariant = Color(0xFF6A7080),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFFFFFFF),
        surfaceContainer = Color(0xFFFFFFFF),
        surfaceContainerHigh = Color(0xFFFFFFFF),
        surfaceContainerHighest = Color(0xFFECEEF2),
        outline = Color(0xFFAEB4C0),
        outlineVariant = Color(0xFFDDE0E6),
        error = Color(0xFFB5382A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFF9DEDA),
        onErrorContainer = Color(0xFF5C150D),
    )

private val DarkColors =
    darkColorScheme(
        primary = Color(0xFF7B93F2),
        onPrimary = Color(0xFF10131C),
        primaryContainer = Color(0xFF2A3566),
        onPrimaryContainer = Color(0xFFDDE3FA),
        secondary = Color(0xFF7B93F2),
        onSecondary = Color(0xFF10131C),
        secondaryContainer = Color(0xFF2A3566),
        onSecondaryContainer = Color(0xFFDDE3FA),
        tertiary = Color(0xFF5CC493),
        onTertiary = Color(0xFF0B2418),
        tertiaryContainer = Color(0xFF1C4A35),
        onTertiaryContainer = Color(0xFFD3EFE2),
        background = Color(0xFF15171B),
        onBackground = Color(0xFFECEEF2),
        surface = Color(0xFF1F2228),
        onSurface = Color(0xFFECEEF2),
        surfaceVariant = Color(0xFF2A2E36),
        onSurfaceVariant = Color(0xFFA0A6B3),
        surfaceContainerLowest = Color(0xFF1F2228),
        surfaceContainerLow = Color(0xFF1F2228),
        surfaceContainer = Color(0xFF1F2228),
        surfaceContainerHigh = Color(0xFF1F2228),
        surfaceContainerHighest = Color(0xFF2A2E36),
        outline = Color(0xFF5A6070),
        outlineVariant = Color(0xFF343844),
        error = Color(0xFFEC7A6A),
        onError = Color(0xFF2B0B06),
        errorContainer = Color(0xFF5C1D14),
        onErrorContainer = Color(0xFFF9DEDA),
    )

/** Web の --warn。注意の文 */
val ColorScheme.warning: Color
    @Composable get() = if (isSystemInDarkTheme()) Color(0xFFD9B24F) else Color(0xFF9A6B12)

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
