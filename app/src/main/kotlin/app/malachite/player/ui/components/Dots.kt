package app.malachite.player.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The dots of the player: six of them, busy with one another while something is looked for. They go
 * round each other in one figure, then flow over into the next: three pairs on tilted rings, two
 * triangles turning against each other, a braid, a flower that opens and closes. The nearer dots are
 * bigger and pass in front.
 */
object Dots {
    const val COUNT = 6
    private const val TAU = 2f * PI.toFloat()

    /** Seconds one figure lasts, and how much of them it takes to flow over into the next one. */
    private const val FIGURE_S = 2.1f
    private const val FLOW_S = 0.75f
    private const val FIGURES = 4

    /** Where dot [i] is in [figure] at [t] seconds: across and down (-1…1) and how near (-1…1), into [out]. */
    private fun place(figure: Int, i: Int, t: Float, out: FloatArray) {
        when (figure) {
            // three pairs, each on a ring of its own; the rings are tilted and stand a third of a turn apart
            0 -> {
                val ring = i % 3
                val a = t * 3.4f + ring * TAU / 9f + if (i >= 3) PI.toFloat() else 0f
                val x = cos(a)
                val y = sin(a) * 0.36f
                val r = ring * TAU / 6f + t * 0.35f
                out[0] = x * cos(r) - y * sin(r); out[1] = x * sin(r) + y * cos(r); out[2] = sin(a)
            }
            // two triangles, one inside the other, turning against each other
            1 -> {
                val inner = i % 2 == 1
                val a = (i / 2) * TAU / 3f + if (inner) 0.6f - t * 3.6f else t * 2.4f
                val r = if (inner) 0.42f else 0.95f
                out[0] = cos(a) * r; out[1] = sin(a) * r; out[2] = if (inner) 0.5f else -0.1f
            }
            // a braid: they run one after another along an eight, over and under
            2 -> {
                val a = t * 2.9f + i * TAU / COUNT
                out[0] = sin(a) * 1.02f; out[1] = sin(2f * a) * 0.5f; out[2] = cos(a)
            }
            // a flower: the ring turns while its petals go out and in by turns
            else -> {
                val a = i * TAU / COUNT + t * 1.5f
                val r = 0.66f + 0.32f * sin(t * 5.2f + i * PI.toFloat())
                out[0] = cos(a) * r; out[1] = sin(a) * r; out[2] = sin(t * 5.2f + i * PI.toFloat()) * 0.8f
            }
        }
    }

    private fun smooth(k: Float) = k.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

    /** Where dot [i] is at [t] seconds, flowing from one figure into the next. */
    fun at(i: Int, t: Float, out: FloatArray, other: FloatArray) {
        val n = floor(t / FIGURE_S).toInt()
        place(n.mod(FIGURES), i, t, out)
        val left = (n + 1) * FIGURE_S - t
        if (left < FLOW_S) {
            place((n + 1).mod(FIGURES), i, t, other)
            // each dot sets off a little after the one before it
            val k = smooth((1f - left / FLOW_S) * 1.5f - 0.5f * i / (COUNT - 1))
            for (c in 0..2) out[c] += (other[c] - out[c]) * k
        }
    }
}

/** What the dots draw with: kept between frames, nothing is made anew while they move. */
class DotsBrush {
    private val p = FloatArray(3)
    private val q = FloatArray(3)
    private val x = FloatArray(Dots.COUNT)
    private val y = FloatArray(Dots.COUNT)
    private val z = FloatArray(Dots.COUNT)
    private val order = IntArray(Dots.COUNT)
    private var accent = Color.Unspecified
    private val colors = Array(Dots.COUNT) { Color.Unspecified }

    /** The accent and hues beside it, one for each dot: they can be told apart when they pass each other. */
    private fun tint(c: Color) {
        if (c == accent) return
        accent = c
        val hsv = FloatArray(3)
        for (i in 0 until Dots.COUNT) {
            android.graphics.Color.colorToHSV(c.toArgb(), hsv)
            hsv[0] = (hsv[0] + (i - 2.5f) * 11f + 360f) % 360f
            hsv[2] = (hsv[2] * (0.88f + 0.05f * i)).coerceIn(0f, 1f)
            colors[i] = Color(android.graphics.Color.HSVToColor(hsv))
        }
    }

    /**
     * Draws the dots around the middle of [scope] at [t] seconds. [out]: how many of them have come out
     * already (0…1 – they fly out of the middle one after another), [open]: how far from the middle they
     * go (0 – all of them in one).
     */
    fun draw(scope: DrawScope, t: Float, accent: Color, out: Float = 1f, open: Float = 1f, alpha: Float = 1f) = with(scope) {
        tint(accent)
        val r = min(size.width, size.height) / 2f
        val dot = r * 0.2f
        val reach = r - dot * 1.35f
        for (i in 0 until Dots.COUNT) {
            Dots.at(i, t, p, q)
            val mine = own(out, i) * open
            x[i] = p[0] * mine; y[i] = p[1] * mine; z[i] = p[2]
            order[i] = i
        }
        // the far ones first, the near ones over them
        for (a in 1 until Dots.COUNT) {
            val v = order[a]; var b = a - 1
            while (b >= 0 && z[order[b]] > z[v]) { order[b + 1] = order[b]; b-- }
            order[b + 1] = v
        }
        for (i in order) {
            val mine = own(out, i)
            if (mine <= 0.01f) continue
            val near = (z[i].coerceIn(-1f, 1f) + 1f) / 2f
            // together in the middle they are one dot, not six on top of one another growing darker
            val big = dot * (0.68f + 0.5f * near + 0.5f * (1f - open)) * min(1f, mine * 1.6f)
            drawCircle(colors[i].copy(alpha = alpha * (0.55f + 0.45f * max(near, 1f - open))), big, Offset(center.x + x[i] * reach, center.y + y[i] * reach))
        }
    }

    private fun own(out: Float, i: Int): Float {
        val k = (out * (1f + LAG) - LAG * i / (Dots.COUNT - 1)).coerceIn(0f, 1f)
        val u = k - 1f
        // out of the middle with a little swing over its place
        return 1f + 2.2f * u * u * u + 1.2f * u * u
    }

    private companion object { const val LAG = 1.2f }
}

/** Seconds that go on while something is on the screen, for what moves by itself. */
@Composable
fun rememberSeconds(run: Boolean = true): State<Float> {
    val time = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(run) {
        if (!run) return@LaunchedEffect
        val from = time.floatValue
        val start = withFrameNanos { it }
        while (true) withFrameNanos { time.floatValue = from + (it - start) / 1e9f }
    }
    return time
}

/** The dots going round one another while something is loaded or looked for (they stand still with the animations off). */
@Composable
fun BusyDots(modifier: Modifier = Modifier, size: Dp = 44.dp, color: Color = MaterialTheme.colorScheme.primary) {
    val brush = remember { DotsBrush() }
    val t by rememberSeconds(LocalMotion.current)
    Spacer(modifier.size(size).drawBehind { brush.draw(this, t, color) })
}
