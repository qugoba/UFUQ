package io.github.nawat_org.ufuq.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Material 3 schemes around the brand seed dusk orange #E8743B (DESIGN_BRIEF §7B). Primary, primary
// container and surface use the brief's reference values; the other roles follow Material 3's tonal
// relationships. Text/background pairs were checked for WCAG AA (lowest: 5.98). Replace with the
// exported tokens once design/DESIGN.md exists (see design/NOTES.md).

val LightColors = lightColorScheme(
    primary = Color(0xFFA3420E),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDBCB),
    onPrimaryContainer = Color(0xFF370E00),
    inversePrimary = Color(0xFFFFB691),
    secondary = Color(0xFF77574A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFDBCF),
    onSecondaryContainer = Color(0xFF2C160C),
    tertiary = Color(0xFF675F30),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFEFE3A9),
    onTertiaryContainer = Color(0xFF201C00),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFFF8F5),
    onBackground = Color(0xFF231917),
    surface = Color(0xFFFFF8F5),
    onSurface = Color(0xFF231917),
    surfaceVariant = Color(0xFFF5DED5),
    onSurfaceVariant = Color(0xFF53433D),
    outline = Color(0xFF85736C),
    outlineVariant = Color(0xFFD8C2BA),
    inverseSurface = Color(0xFF392E2B),
    inverseOnSurface = Color(0xFFFFEDE7),
    surfaceDim = Color(0xFFE8D6D0),
    surfaceBright = Color(0xFFFFF8F5),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFF1EC),
    surfaceContainer = Color(0xFFFCEAE4),
    surfaceContainerHigh = Color(0xFFF6E5DE),
    surfaceContainerHighest = Color(0xFFF1DFD9),
)

val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB691),
    onPrimary = Color(0xFF5A1C00),
    primaryContainer = Color(0xFF7E2C00),
    onPrimaryContainer = Color(0xFFFFDBCB),
    inversePrimary = Color(0xFFA3420E),
    secondary = Color(0xFFE7BEAD),
    onSecondary = Color(0xFF442A1F),
    secondaryContainer = Color(0xFF5D4034),
    onSecondaryContainer = Color(0xFFFFDBCF),
    tertiary = Color(0xFFD3C78F),
    onTertiary = Color(0xFF363106),
    tertiaryContainer = Color(0xFF4E471A),
    onTertiaryContainer = Color(0xFFEFE3A9),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF1A120E),
    onBackground = Color(0xFFF1DFD9),
    surface = Color(0xFF1A120E),
    onSurface = Color(0xFFF1DFD9),
    surfaceVariant = Color(0xFF53433D),
    onSurfaceVariant = Color(0xFFD8C2BA),
    outline = Color(0xFFA08D86),
    outlineVariant = Color(0xFF53433D),
    inverseSurface = Color(0xFFF1DFD9),
    inverseOnSurface = Color(0xFF392E2B),
    surfaceDim = Color(0xFF1A120E),
    surfaceBright = Color(0xFF423733),
    surfaceContainerLowest = Color(0xFF140C09),
    surfaceContainerLow = Color(0xFF231917),
    surfaceContainer = Color(0xFF271D1A),
    surfaceContainerHigh = Color(0xFF322824),
    surfaceContainerHighest = Color(0xFF3D322F),
)
