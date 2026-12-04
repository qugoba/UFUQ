package io.github.nawat_org.ufuq.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Spacing and size tokens. Screens use these instead of raw dp values (CLAUDE.md rule 8). */
@Immutable
data class Dimens(
    val spaceXs: Dp = 4.dp,
    val spaceS: Dp = 8.dp,
    val spaceM: Dp = 12.dp,
    val spaceL: Dp = 16.dp,
    val spaceXl: Dp = 24.dp,
    val spaceXxl: Dp = 32.dp,
    val minTouchTarget: Dp = 48.dp,
    val thumbnailWidth: Dp = 128.dp,
    val thumbnailHeight: Dp = 72.dp,
    val listThumbnail: Dp = 56.dp,
)

val LocalDimens = staticCompositionLocalOf { Dimens() }

// Rounded cards of 16 dp (DESIGN_BRIEF §7B).
private val UfuqShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

// Material 3's type scale in the system font, which renders Arabic with the system's Noto fonts.
private val UfuqTypography = Typography()

/**
 * The brand scheme is the default. Dynamic Color is an opt-in setting (default off) so the brand
 * stays recognizable (DESIGN_BRIEF §7B); the switch arrives with the Settings screen.
 */
@Composable
fun UfuqTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = UfuqTypography,
        shapes = UfuqShapes,
    ) {
        androidx.compose.runtime.CompositionLocalProvider(LocalDimens provides Dimens(), content = content)
    }
}

object UfuqTheme {
    val dimens: Dimens
        @Composable get() = LocalDimens.current
}
