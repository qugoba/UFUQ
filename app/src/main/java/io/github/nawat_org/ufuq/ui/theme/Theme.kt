package io.github.nawat_org.ufuq.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import io.github.nawat_org.ufuq.R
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
    /** 16:9 thumbnail in list cards (Stitch: w-28). */
    val listThumbnailWidth: Dp = 112.dp,
    /** Thumbnails inside 16 dp cards use 12 dp so the corners stay concentric (DESIGN.md, Shapes). */
    val thumbnailCorner: Dp = 12.dp,
    val progressHeight: Dp = 4.dp,
    /** Queue cards have buttons beside the title, so their thumbnail is smaller (Stitch: w-24). */
    val queueThumbnailWidth: Dp = 96.dp,
    /** The box around an empty state's icon (Stitch: w-32). */
    val emptyIllustration: Dp = 128.dp,
    val emptyIcon: Dp = 56.dp,
    val chipIcon: Dp = 16.dp,
    /** The share sheet's logo (Stitch 03-share-sheet). */
    val shareLogo: Dp = 28.dp,
    /** The share popup's card: full width on phones, no wider than this on tablets. */
    val popupMaxWidth: Dp = 560.dp,
    val popupElevation: Dp = 6.dp,
)

val LocalDimens = staticCompositionLocalOf { Dimens() }

// DESIGN.md "rounded": sm 8, md 12, lg 16 (cards), xl 24. Buttons and chips are pills by default.
private val UfuqShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

// IBM Plex Sans Arabic (OFL, third_party/ibm-plex-sans-arabic/), which also covers Latin. Only the
// two weights the type scale uses are bundled; see design/NOTES.md.
private val PlexSansArabic = FontFamily(
    Font(R.font.ibm_plex_sans_arabic_regular, FontWeight.Normal),
    Font(R.font.ibm_plex_sans_arabic_semibold, FontWeight.SemiBold),
)

// DESIGN.md type scale: Material 3 sizes with semibold (600) titles, headlines and labels, and
// tabular figures in body and label text so live percentages and speeds don't jitter.
private val UfuqTypography = Typography().run {
    fun TextStyle.plex() = copy(fontFamily = PlexSansArabic)
    fun TextStyle.semibold() = plex().copy(fontWeight = FontWeight.SemiBold)
    fun TextStyle.tabular() = plex().copy(fontFeatureSettings = "tnum")
    copy(
        displayLarge = displayLarge.plex(),
        displayMedium = displayMedium.plex(),
        displaySmall = displaySmall.semibold(),
        headlineLarge = headlineLarge.plex(),
        headlineMedium = headlineMedium.semibold(),
        headlineSmall = headlineSmall.semibold(),
        titleLarge = titleLarge.semibold(),
        titleMedium = titleMedium.semibold(),
        titleSmall = titleSmall.semibold(),
        bodyLarge = bodyLarge.tabular(),
        bodyMedium = bodyMedium.tabular(),
        bodySmall = bodySmall.tabular(),
        labelLarge = labelLarge.semibold().tabular(),
        labelMedium = labelMedium.semibold().tabular(),
        labelSmall = labelSmall.semibold().tabular(),
    )
}

/**
 * The brand scheme is the default. Dynamic Color is an opt-in setting (default off) so the brand
 * stays recognizable (DESIGN_BRIEF §7B); it needs Android 12+.
 */
@Composable
fun UfuqTheme(darkTheme: Boolean = isSystemInDarkTheme(), dynamicColor: Boolean = false, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> DarkColors
        else -> LightColors
    }
    MaterialTheme(
        colorScheme = colorScheme,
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
