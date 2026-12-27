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
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.launch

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
    val grey = app.malachite.player.MalachiteApp.graph.settings.state.collectAsStateValue().greyTint
    // the accent as hue / saturation / brightness; a new song's accent is reached along the colour
    // wheel the short way round (blended as red-green-blue it passed through grey and jumped)
    val target = remember(accent, grey) {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(accent.toArgb(), hsv)
        if (hsv[1] < 0.18f) when (grey) {
            app.malachite.player.data.GreyTint.COLD -> { hsv[0] = 200f; hsv[1] = 0.45f }
            app.malachite.player.data.GreyTint.WARM -> { hsv[0] = 32f; hsv[1] = 0.45f }
            app.malachite.player.data.GreyTint.NEUTRAL -> {}
        }
        hsv
    }
    val hue = remember { androidx.compose.animation.core.Animatable(target[0]) }
    val sat = remember { androidx.compose.animation.core.Animatable(target[1]) }
    val bri = remember { androidx.compose.animation.core.Animatable(target[2]) }
    androidx.compose.runtime.LaunchedEffect(target) {
        val now = hue.value
        var to = target[0]
        while (to - now > 180f) to -= 360f
        while (now - to > 180f) to += 360f
        // in step with the rest of the menu: the big surfaces glide to a new song's colour over
        // 450 ms (rememberGlidingColor), so the visualizer reaches it then too, not a second later
        val spec = tween<Float>(450, easing = androidx.compose.animation.core.FastOutSlowInEasing)
        kotlinx.coroutines.coroutineScope {
            launch { hue.animateTo(to, spec) }
            launch { sat.animateTo(target[1], spec) }
            launch { bri.animateTo(target[2], spec) }
        }
    }
    // The place in the round is taken from the phone's clock, the same for every part: parts that
    // appeared at different moments went round each on its own and stood in different colours.
    val phase = remember(mode, periodMs) { androidx.compose.runtime.mutableFloatStateOf(flowPhase(mode, periodMs, android.os.SystemClock.uptimeMillis())) }
    androidx.compose.runtime.LaunchedEffect(phase) {
        while (true) androidx.compose.runtime.withFrameMillis { phase.floatValue = flowPhase(mode, periodMs, it) }
    }
    return remember(mode) {
        androidx.compose.runtime.derivedStateOf(androidx.compose.runtime.structuralEqualityPolicy()) {
            val p = phase.floatValue
            val (h, s, v) = if (mode == ShimmerMode.RAINBOW) {
                Triple(hue.value + p * 360f, sat.value.coerceIn(0.6f, 0.9f), bri.value.coerceIn(0.75f, 1f))
            } else {
                // a smooth swing from one neighbour to the other through the accent itself
                val swing = kotlin.math.sin((p - 0.5f) * Math.PI.toFloat())
                Triple(hue.value + 32f * swing, sat.value.coerceIn(0.4f, 0.95f), (bri.value + 0.06f * swing).coerceIn(0.55f, 1f))
            }
            // rounded a little: the colour moves slowly, and a whole degree of hue is too small to see;
            // the parts that follow it are drawn anew some ten times a second, not on every frame
            val hq = kotlin.math.round(((h % 360f) + 360f) % 360f)
            val sq = kotlin.math.round(s * 100f) / 100f
            val vq = kotlin.math.round(v * 100f) / 100f
            Color(android.graphics.Color.HSVToColor(floatArrayOf(hq, sq, vq)))
        }
    }
}

/** Where in its round the flow is at [ms]: 0…1, there and back for the matched hues, round and round for the rainbow. */
private fun flowPhase(mode: ShimmerMode, periodMs: Int, ms: Long): Float =
    if (mode == ShimmerMode.RAINBOW) (ms % (periodMs * 2L)) / (periodMs * 2f)
    else 1f - kotlin.math.abs((ms % (periodMs * 2L)) / periodMs.toFloat() - 1f)

@Composable
private fun <T> kotlinx.coroutines.flow.StateFlow<T>.collectAsStateValue(): T = collectAsState().value

/** [content] with the theme's accent replaced by the flowing colour (icons, buttons, bars inside take it). */
@Composable
fun FlowAccent(mode: ShimmerMode, content: @Composable () -> Unit) {
    val scheme = androidx.compose.material3.MaterialTheme.colorScheme
    val flow = rememberFlowColor(scheme.primary, mode)
    if (flow == null) { content(); return }
    val c = flow.value
    androidx.compose.material3.MaterialTheme(
        colorScheme = scheme.copy(
            primary = c,
            secondaryContainer = androidx.compose.ui.graphics.lerp(scheme.secondaryContainer, c, 0.35f),
            // the visualizer's second colour goes along, a little further round the wheel
            tertiary = run {
                val hsv = FloatArray(3); android.graphics.Color.colorToHSV(c.toArgb(), hsv)
                Color(android.graphics.Color.HSVToColor(floatArrayOf((hsv[0] + 40f) % 360f, hsv[1], hsv[2])))
            },
        ),
        typography = androidx.compose.material3.MaterialTheme.typography,
        shapes = androidx.compose.material3.MaterialTheme.shapes,
        content = content,
    )
}
