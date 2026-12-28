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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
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
 * The accent of a part whose colour flows: the part is composed once, in [base], and turned to the
 * colour of the moment ([now]) while it is drawn (see [flowing]). It used to be composed anew at
 * every step of the colour, a dozen times a second, and that took most of the time of the song screen.
 */
@androidx.compose.runtime.Stable
class Flow internal constructor(val base: Color, val now: State<Color>) {
    private val turn = AccentTurn(base)
    private var made: Color? = null
    private val matrix = android.graphics.ColorMatrix()

    /** Whether the colour of the moment is the one the part is composed in: nothing has to be turned. */
    internal fun rests() = now.value == base

    /** What turns [base] into the colour of the moment (read while drawing). */
    internal fun matrix(): android.graphics.ColorMatrix {
        val c = now.value
        if (c != made) { matrix.set(turn.to(c)); made = c }
        return matrix
    }
}

/**
 * Colours turned so that [from] becomes another colour exactly: white, grey and black stay as they
 * are, hues beside the accent stay beside it, blends of the accent with grey become the same blends.
 */
internal class AccentTurn(from: Color) {
    /** The inverse of the three directions of [from]: grey, the colour itself, and across both. */
    private val back = inverse(directions(from))

    fun to(c: Color): FloatArray {
        val d = directions(c)
        val m = FloatArray(20)
        for (r in 0..2) for (k in 0..2) m[r * 5 + k] = d[r * 3] * back[k] + d[r * 3 + 1] * back[3 + k] + d[r * 3 + 2] * back[6 + k]
        m[18] = 1f
        return m
    }

    /** Columns: (1, 1, 1), the colour, their cross product. */
    private fun directions(c: Color) = floatArrayOf(
        1f, c.red, c.blue - c.green,
        1f, c.green, c.red - c.blue,
        1f, c.blue, c.green - c.red,
    )

    private fun inverse(a: FloatArray): FloatArray {
        val x = a[4] * a[8] - a[5] * a[7]
        val y = a[5] * a[6] - a[3] * a[8]
        val z = a[3] * a[7] - a[4] * a[6]
        val det = a[0] * x + a[1] * y + a[2] * z
        // a grey has no direction of its own: nothing is turned
        if (kotlin.math.abs(det) < 1e-5f) return floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        return floatArrayOf(
            x / det, (a[2] * a[7] - a[1] * a[8]) / det, (a[1] * a[5] - a[2] * a[4]) / det,
            y / det, (a[0] * a[8] - a[2] * a[6]) / det, (a[2] * a[3] - a[0] * a[5]) / det,
            z / det, (a[1] * a[6] - a[0] * a[7]) / det, (a[0] * a[4] - a[1] * a[3]) / det,
        )
    }
}

/** The flow of the part being composed; null where the colours stand still. */
val LocalFlow = androidx.compose.runtime.staticCompositionLocalOf<Flow?> { null }

/**
 * Draws this in the flowing colour (inside [FlowAccent]): only drawing is done again as the colour goes
 * round. [and]: one more change of the colours, made in the same go (the light of loud moments), null while there is none.
 */
@Composable
fun Modifier.flowing(and: (() -> android.graphics.ColorMatrix?)? = null): Modifier {
    val flow = LocalFlow.current
    if (flow == null && and == null) return this
    val paint = remember { android.graphics.Paint() }
    val both = remember { android.graphics.ColorMatrix() }
    return this
        // its own layer: a new colour redraws this part and nothing around it
        .graphicsLayer { }
        .drawWithContent {
            val more = and?.invoke()
            val turns = flow != null && !flow.rests()
            if (!turns && more == null) { drawContent(); return@drawWithContent }
            both.reset()
            if (turns) both.set(flow!!.matrix())
            if (more != null) both.preConcat(more)
            paint.colorFilter = android.graphics.ColorMatrixColorFilter(both)
            // room for what reaches over the edge (the bars grow and shake in loud moments)
            val over = 24f * density
            val canvas = drawContext.canvas.nativeCanvas
            val saved = canvas.saveLayer(-over, -over, size.width + over, size.height + over, paint)
            drawContent()
            canvas.restoreToCount(saved)
        }
        // what is inside is kept drawn
        .graphicsLayer { }
}

/**
 * One colour for a whole part, gliding round: «Подобранные» – the accent's nearest hues on both sides
 * (red: orange – red – pink; blue: light blue – blue – turquoise), «Радуга» – the whole wheel. A new
 * song's accent is reached smoothly, never at once. Null when the part keeps its usual colour.
 */
@Composable
private fun rememberFlow(accent: Color, mode: ShimmerMode, periodMs: Int = 6000): Flow? {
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
    val seen = app.malachite.player.ui.components.LocalSeen.current
    androidx.compose.runtime.LaunchedEffect(target) {
        // out of sight there is nobody to show the way to it
        if (!seen()) { hue.snapTo(target[0]); sat.snapTo(target[1]); bri.snapTo(target[2]); return@LaunchedEffect }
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
    // (a video goes by the time of its own frames)
    val ownTime = app.malachite.player.ui.nowplaying.LyricsGuide.LocalScene.current != null
    androidx.compose.runtime.LaunchedEffect(phase) {
        // the colour goes slowly: thirty steps a second are as smooth as ninety, and between them the screen rests
        while (true) {
            androidx.compose.runtime.withFrameMillis { phase.floatValue = flowPhase(mode, periodMs, if (ownTime) it else it + app.malachite.player.ui.SteadyClock.lostMs) }
            kotlinx.coroutines.delay(FLOW_STEP_MS)
        }
    }
    val now = remember(mode, phase) {
        androidx.compose.runtime.derivedStateOf(androidx.compose.runtime.structuralEqualityPolicy()) {
            val p = phase.floatValue
            // a smooth swing from one neighbour to the other through the accent itself
            val swing = kotlin.math.sin((p - 0.5f) * Math.PI.toFloat())
            if (mode == ShimmerMode.RAINBOW) flowColor(mode, hue.value + p * 360f, sat.value, bri.value)
            else flowColor(mode, hue.value + 32f * swing, sat.value, bri.value + 0.06f * swing)
        }
    }
    return remember(target, now) { Flow(flowColor(mode, target[0], target[1], target[2]), now) }
}

/** No flow of its own: the part is drawn in [accent], and a new one is reached as softly as the big surfaces reach theirs. */
@Composable
private fun rememberStill(accent: Color): Flow {
    val now = rememberGlidingColor(accent, app.malachite.player.ui.components.LocalMotion.current)
    return remember(accent, now) { Flow(accent, now) }
}

/** A colour of the flow: never too pale or too dark to be seen flowing, its hue rounded to half a degree. */
private fun flowColor(mode: ShimmerMode, h: Float, s: Float, v: Float): Color {
    val rainbow = mode == ShimmerMode.RAINBOW
    return Color(
        android.graphics.Color.HSVToColor(
            floatArrayOf(
                (kotlin.math.round((((h % 360f) + 360f) % 360f) * 2f) / 2f) % 360f,
                if (rainbow) s.coerceIn(0.6f, 0.9f) else s.coerceIn(0.4f, 0.95f),
                if (rainbow) v.coerceIn(0.75f, 1f) else v.coerceIn(0.55f, 1f),
            ),
        ),
    )
}

private const val FLOW_STEP_MS = 26L

/** Where in its round the flow is at [ms]: 0…1, there and back for the matched hues, round and round for the rainbow. */
private fun flowPhase(mode: ShimmerMode, periodMs: Int, ms: Long): Float =
    if (mode == ShimmerMode.RAINBOW) (ms % (periodMs * 2L)) / (periodMs * 2f)
    else 1f - kotlin.math.abs((ms % (periodMs * 2L)) / periodMs.toFloat() - 1f)

@Composable
private fun <T> kotlinx.coroutines.flow.StateFlow<T>.collectAsStateValue(): T = collectAsState().value

/**
 * [content] in an accent that flows. What carries the accent inside has to be drawn with
 * [Modifier.flowing] – the row of buttons, the name with the heart, the visualizer.
 */
@Composable
fun FlowAccent(
    mode: ShimmerMode,
    /** A part whose colour stands still: the accent of a new song is reached softly there too (its buttons changed colour in one frame). */
    glides: Boolean = false,
    content: @Composable () -> Unit,
) {
    val scheme = androidx.compose.material3.MaterialTheme.colorScheme
    val flow = rememberFlow(scheme.primary, mode)
    if (flow == null) {
        androidx.compose.runtime.CompositionLocalProvider(LocalFlow provides if (glides) rememberStill(scheme.primary) else null, content = content)
        return
    }
    val own = remember(scheme, flow.base) {
        scheme.copy(
            primary = flow.base,
            secondaryContainer = androidx.compose.ui.graphics.lerp(scheme.secondaryContainer, flow.base, 0.35f),
            // the visualizer's second colour goes along, a little further round the wheel
            tertiary = run {
                val hsv = FloatArray(3); android.graphics.Color.colorToHSV(flow.base.toArgb(), hsv)
                Color(android.graphics.Color.HSVToColor(floatArrayOf((hsv[0] + 40f) % 360f, hsv[1], hsv[2])))
            },
        )
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalFlow provides flow) {
        androidx.compose.material3.MaterialTheme(
            colorScheme = own,
            typography = androidx.compose.material3.MaterialTheme.typography,
            shapes = androidx.compose.material3.MaterialTheme.shapes,
            content = content,
        )
    }
}
