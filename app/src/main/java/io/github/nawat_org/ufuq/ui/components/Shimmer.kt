package io.github.nawat_org.ufuq.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.LayoutDirection

/** One sweep of the loading shimmer, 0 → 1, repeating. Share it between the blocks of one skeleton. */
@Composable
fun rememberShimmer(): State<Float> = rememberInfiniteTransition(label = "shimmer").animateFloat(
    initialValue = 0f,
    targetValue = 1f,
    animationSpec = infiniteRepeatable(tween(SHIMMER_MILLIS, easing = LinearEasing), RepeatMode.Restart),
    label = "shimmer",
)

/**
 * A placeholder block with a light band sweeping across it, start to end (mirrored in RTL). The
 * progress is read only while drawing, so the sweep redraws without recomposing.
 */
@Composable
fun ShimmerBlock(progress: State<Float>, shape: Shape, modifier: Modifier = Modifier) {
    val base = MaterialTheme.colorScheme.surfaceContainerHighest
    val highlight = MaterialTheme.colorScheme.surfaceContainerLow
    Box(modifier.clip(shape).drawBehind { drawShimmer(progress.value, base, highlight) })
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawShimmer(progress: Float, base: Color, highlight: Color) {
    val band = size.width.coerceAtLeast(size.height)
    // The band starts fully before the block and ends fully after it.
    val travel = -band + progress * (size.width + band)
    val x = if (layoutDirection == LayoutDirection.Rtl) size.width - travel - band else travel
    drawRect(base)
    drawRect(
        Brush.linearGradient(
            colors = listOf(Color.Transparent, highlight, Color.Transparent),
            start = Offset(x, 0f),
            end = Offset(x + band, size.height),
        ),
    )
}

private const val SHIMMER_MILLIS = 1200
