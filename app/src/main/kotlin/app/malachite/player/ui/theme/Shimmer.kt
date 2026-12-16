package app.malachite.player.ui.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.toArgb
import app.malachite.player.data.ShimmerMode

/**
 * Colours that flow along a part of the screen. «Подобранные»: the accent's neighbours on the colour
 * wheel (a little to each side) and a touch of its split complement – a red accent flows through
 * coral, magenta and a hint of teal, not "red, lighter red, darker red". «Радуга»: the whole wheel.
 */
object Shimmer {
    fun colors(accent: Color, mode: ShimmerMode): List<Color> {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(accent.toArgb(), hsv)
        val s = hsv[1].coerceIn(0.55f, 0.9f)
        val v = hsv[2].coerceIn(0.7f, 1f)
        fun at(dh: Float, ds: Float = s, dv: Float = v) =
            Color(android.graphics.Color.HSVToColor(floatArrayOf((hsv[0] + dh + 360f) % 360f, ds, dv)))
        return when (mode) {
            ShimmerMode.RAINBOW -> List(7) { i -> at(i * 360f / 6f - hsv[0], 0.75f, 1f) }
            else -> listOf(at(0f), at(32f), at(150f, s * 0.7f), at(-32f), at(0f))
        }
    }

    /** A brush over [width] pixels, moved along by [phase] (0…1). */
    fun brush(colors: List<Color>, phase: Float, width: Float): Brush {
        val w = width.coerceAtLeast(1f)
        val shift = phase * w * 2f
        return Brush.linearGradient(colors, start = Offset(shift - w, 0f), end = Offset(shift + w, w * 0.25f), tileMode = TileMode.Mirror)
    }
}

/** 0…1, slowly round and round (one turn in [periodMs]). */
@Composable
fun rememberShimmerPhase(periodMs: Int = 7000): State<Float> {
    val t = rememberInfiniteTransition(label = "shimmer")
    return t.animateFloat(0f, 1f, infiniteRepeatable(tween(periodMs, easing = LinearEasing), RepeatMode.Reverse), label = "shimmerPhase")
}

@Composable
fun rememberShimmerColors(accent: Color, mode: ShimmerMode): List<Color> = remember(accent, mode) { Shimmer.colors(accent, mode) }
