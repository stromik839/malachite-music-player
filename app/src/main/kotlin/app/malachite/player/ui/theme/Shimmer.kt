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
            else -> listOf(at(-30f), at(0f), at(30f), at(0f), at(-30f))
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

/**
 * One colour for a whole part, gliding round: «Подобранные» – the accent's nearest hues on both sides
 * (red: orange – red – pink; blue: light blue – blue – turquoise), «Радуга» – the whole wheel. A new
 * song's accent is reached smoothly, never at once. Null when the part keeps its usual colour.
 */
@Composable
fun rememberFlowColor(accent: Color, mode: ShimmerMode, periodMs: Int = 6000): State<Color>? {
    if (mode != ShimmerMode.HARMONY && mode != ShimmerMode.RAINBOW) return null
    val base = androidx.compose.animation.animateColorAsState(accent, tween(1200), label = "flowBase")
    val greyNow = androidx.compose.runtime.rememberUpdatedState(app.malachite.player.MalachiteApp.graph.settings.state.value.greyTint)
    val t = rememberInfiniteTransition(label = "flow")
    val phase = t.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(if (mode == ShimmerMode.RAINBOW) periodMs * 2 else periodMs, easing = LinearEasing), if (mode == ShimmerMode.RAINBOW) RepeatMode.Restart else RepeatMode.Reverse),
        label = "flowPhase",
    )
    return remember(mode) {
        androidx.compose.runtime.derivedStateOf {
            val hsv = FloatArray(3)
            android.graphics.Color.colorToHSV(base.value.toArgb(), hsv)
            // a grey or white cover: turning its hue gave muddy colours; it leans as the settings say
            if (hsv[1] < 0.18f) when (greyNow.value) {
                app.malachite.player.data.GreyTint.COLD -> { hsv[0] = 200f; hsv[1] = 0.45f }
                app.malachite.player.data.GreyTint.WARM -> { hsv[0] = 32f; hsv[1] = 0.45f }
                app.malachite.player.data.GreyTint.NEUTRAL -> {}
            }
            val p = phase.value
            val (h, sat, v) = if (mode == ShimmerMode.RAINBOW) {
                Triple(hsv[0] + p * 360f, hsv[1].coerceIn(0.6f, 0.9f), hsv[2].coerceIn(0.75f, 1f))
            } else {
                // a smooth swing from one neighbour to the other through the accent itself
                val swing = kotlin.math.sin((p - 0.5f) * Math.PI.toFloat())
                Triple(hsv[0] + 32f * swing, hsv[1].coerceIn(0.5f, 0.95f), (hsv[2] + 0.06f * swing).coerceIn(0.55f, 1f))
            }
            Color(android.graphics.Color.HSVToColor(floatArrayOf(((h % 360f) + 360f) % 360f, sat, v)))
        }
    }
}

/** [content] with the theme's accent replaced by the flowing colour (icons, buttons, bars inside take it). */
@Composable
fun FlowAccent(mode: ShimmerMode, content: @Composable () -> Unit) {
    val scheme = androidx.compose.material3.MaterialTheme.colorScheme
    val flow = rememberFlowColor(scheme.primary, mode)
    if (flow == null) { content(); return }
    val c = flow.value
    androidx.compose.material3.MaterialTheme(
        colorScheme = scheme.copy(primary = c, secondaryContainer = androidx.compose.ui.graphics.lerp(scheme.secondaryContainer, c, 0.35f)),
        typography = androidx.compose.material3.MaterialTheme.typography,
        shapes = androidx.compose.material3.MaterialTheme.shapes,
        content = content,
    )
}
