package app.malachite.player.ui.nowplaying

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import app.malachite.player.data.VisualizerOrder
import app.malachite.player.data.VisualizerStyle
import app.malachite.player.playback.Spectrum
import app.malachite.player.ui.theme.flowing
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A bar falls from the very top in about 0.4 s, speeding up like a dropped thing (per ms²). */
private const val GRAVITY = 1.25e-5f

/** A cap stays at the highest point for a moment and then falls, slower than the bar. */
private const val PEAK_HOLD_MS = 450f
private const val PEAK_GRAVITY = 2.5e-6f

/** A bar rises to its height in about this long (ms), at the softest and at the sharpest. */
private const val SOFTEST_MS = 90f
private const val SHARPEST_MS = 6.0

/**
 * What makes hills of single bars. Every place leans on its neighbours ([kernel]: the shares of the bar
 * itself and of the ones further and further away), and where the strong ones stand together ([order]) the
 * picture stands on a [hill] with its top there: no lone peak in the middle with tiny ones beside it, no
 * walls at the sides. How far a loud place lifts the quiet ones beside it is [lift].
 *
 * By strength the bands stand as they sound at this very moment, the strongest first ([ranks]): always one even
 * slope from it down to the weakest. (For a day they stood by their loudness of the last seconds instead, and
 * the summit wandered about with humps beside it.) So that the summit is not at the top all the time – one band
 * or another always is at its loudest – the whole hill rises and sinks with how much there is to hear.
 */
private class Hills(n: Int, order: VisualizerOrder, style: VisualizerStyle) {
    private val strong = order == VisualizerOrder.STRONG_CENTER || order == VisualizerOrder.STRONG_LEFT || order == VisualizerOrder.STRONG_RIGHT
    private val round = style == VisualizerStyle.CIRCLE || style == VisualizerStyle.RING

    /** Where the strongest band stands, where the next one, and so on to the weakest; null when they stand by frequency. */
    val ranks: IntArray? = when (order) {
        VisualizerOrder.STRONG_LEFT -> IntArray(n) { it }
        VisualizerOrder.STRONG_RIGHT -> IntArray(n) { n - 1 - it }
        // around a circle "the strongest in the middle" is the middle of every petal: with one middle the
        // whole crown was pulled out to the left and to the right, like an eye
        VisualizerOrder.STRONG_CENTER -> if (round) petals(n) else centreOutwards(n)
        else -> null
    }
    val lift = when {
        strong -> 0.31f
        style == VisualizerStyle.WAVE -> 0.7f
        round -> 0.3f
        else -> 0.42f
    }
    /** (By frequency every place has a meaning of its own: they are only smoothed a little.) */
    val kernel = kernel(if (strong) BLUR else 0.7f)
    val hill: FloatArray? = if (!strong) null else FloatArray(n) {
        val far = when {
            // around a circle the hills are its petals
            round && order == VisualizerOrder.STRONG_CENTER -> return@FloatArray 0.5f + 0.5f * kotlin.math.cos(PETALS * Math.PI * (it + 0.5) / n).toFloat()
            order == VisualizerOrder.STRONG_LEFT -> (it + 0.5f) / n
            order == VisualizerOrder.STRONG_RIGHT -> (n - it - 0.5f) / n
            else -> kotlin.math.abs(it - (n - 1) / 2f) / (n / 2f)
        }
        if (far * HILL_WIDTH >= 1f) 0f else 0.5f + 0.5f * kotlin.math.cos(Math.PI * far * HILL_WIDTH).toFloat()
    }

    private fun kernel(sigma: Float): FloatArray {
        val w = FloatArray(ceil(3 * sigma).toInt() + 1) { kotlin.math.exp(-0.5f * it * it / (sigma * sigma)) }
        val sum = 2 * w.sum() - w[0]
        return FloatArray(w.size) { w[it] / sum }
    }

    companion object {
        const val BLUR = 2.4f
        /** How much of the picture is the hill itself, how steep it is, and how high for the mean of the bars. */
        const val HILL = 0.6f
        const val HILL_WIDTH = 0.77f
        const val HILL_HEIGHT = 1.9f
        /** How much lower the far places are. */
        const val EDGE = 0.05f
        /** How much of its height the hill gets from how much is heard now next to the fullest moment lately, and how sharply. */
        const val SWELL = 0.48f
        const val SWELL_CURVE = 2.2
    }
}

/**
 * How every band moves: up at once with the music, down with gravity; a cap marks where the band was
 * highest a moment ago. The heights heard are made [Hills] and fitted to the place: the tallest of the
 * last seconds just reach the top, whatever the song – neither cut off by it nor lying on the floor.
 */
private class Motion(val n: Int) {
    /** How fast the bars fall: 1 like a dropped thing, less slower, more faster (a setting). */
    var fall = 1f
    /** What is heard, every band on its place. */
    val target = FloatArray(n)
    val level = FloatArray(n)
    val peak = FloatArray(n)
    /** How the bars move and stand (a setting). */
    var tune = app.malachite.player.data.VisualizerTune()
    /** The height without the swinging, the swinging itself and its speed; every bar swings in its own time. */
    private val base = FloatArray(n)
    private val swing = FloatArray(n)
    private val swingSpeed = FloatArray(n)
    private val own = FloatArray(n) { 0.72f + 0.56f * ((it * 0.618034f) % 1f) }
    /** How far a bar stands from the strongest one (0…1). */
    private val away = FloatArray(n) { it / (n - 1f) }
    private val even = FloatArray(n)
    private val spread = FloatArray(n)
    private val falling = FloatArray(n)
    private val hold = FloatArray(n)
    private val peakFalling = FloatArray(n)
    private var tallest = 0.6f
    private var fullest = 0.2f

    /** The height as it is, and towards the top (over [from]) less and less higher: a summit stays round instead of being cut off flat. */
    private fun rounded(h: Float, from: Float): Float = when {
        h.isNaN() || h <= 0f -> 0f
        h <= from -> h
        else -> from + (1f - from) * (1f - kotlin.math.exp(-(h - from) / (1f - from)))
    }

    private fun shape(h: Hills, dt: Float, gain: Float) {
        val kernel = h.kernel
        // how much there is to hear now: the whole hill rises and sinks with it
        var swell = 1f
        if (h.ranks != null) {
            val full = target.sum() / n
            fullest = max(full, fullest * (1f - FORGET_HILL * dt / 1000f))
            swell = 1f - tune.breathe + tune.breathe * Math.pow((full / max(fullest, 0.05f)).toDouble(), Hills.SWELL_CURVE).toFloat()
        }
        var mean = 0f
        for (i in 0 until n) {
            var v = target[i] * kernel[0]
            for (d in 1 until kernel.size) v += kernel[d] * (target[max(0, i - d)] + target[min(n - 1, i + d)])
            if (h.hill != null) v *= swell * (1f - Hills.EDGE * (1f - h.hill[i]))
            even[i] = v
            mean += v / n
        }
        if (h.hill != null) for (i in 0 until n) even[i] = even[i] * (1f - Hills.HILL) + Hills.HILL * Hills.HILL_HEIGHT * mean * h.hill[i]
        // the five tallest: one alone may be a click
        var top = 0f
        var limit = Float.MAX_VALUE
        var left = 5
        while (left > 0) {
            var next = -1f
            var same = 0
            for (v in even) if (v < limit) { if (v > next) { next = v; same = 1 } else if (v == next) same++ }
            if (next < 0f) break
            val take = min(left, same)
            top += next * take / 5f
            left -= take
            limit = next
        }
        val hill = h.ranks != null
        tallest = max(top, tallest * (1f - (if (hill) FORGET_HILL else FORGET) * dt / 1000f))
        val k = min((if (hill) TALLEST_HILL_AT else TALLEST_AT) / max(tallest, 0.25f), 2.6f) * gain
        for (i in 0 until n) even[i] = rounded(even[i] * k, if (hill) 0.85f else 0.8f)
        // a loud place lifts its neighbours a little: hills instead of single bars flickering
        for (i in 0 until n) {
            var v = even[i]
            var f = h.lift
            var d = 1
            while (f > 0.03f && d < n) {
                val a = if (i - d >= 0) even[i - d] else 0f
                val b = if (i + d < n) even[i + d] else 0f
                v = max(v, max(a, b) * f)
                f *= h.lift
                d++
            }
            // the bar as it sounds by itself, as much of it as is wanted
            spread[i] = v * tune.smooth + rounded(target[i] * k * 0.8f, 0.85f) * (1f - tune.smooth)
        }
    }

    /** One frame [dt] ms long; [gain]: how high the bars go for the same sound (a setting). Returns whether anything moved. */
    fun step(fresh: Boolean, dt: Float, hills: Hills, gain: Float): Boolean {
        if (fresh) shape(hills, dt, gain) else spread.fill(0f)
        var moving = false
        val rise = SOFTEST_MS * Math.pow(SHARPEST_MS / SOFTEST_MS.toDouble(), tune.rise.toDouble()).toFloat()
        hills.ranks?.let { r -> for (k in 0 until n) away[r[k]] = k / (n - 1f) }
        for (i in 0 until n) {
            val t = spread[i]
            val was = base[i]
            var l = was
            if (t >= l) {
                l += (t - l) * min(1f, dt / (rise * (1f + 7f * tune.lag * away[i])))
                falling[i] = 0f
            } else {
                falling[i] += GRAVITY * fall * dt
                l = max(t, l - falling[i] * dt)
                if (l == t) falling[i] = 0f
            }
            base[i] = l
            // a jump sets the bar swinging, like a thing on a spring
            if (tune.spring > 0f) {
                val step = min(dt, 34f)
                val w = 0.0377f * own[i]
                swingSpeed[i] += max(0f, l - was) * 0.0125f - (w * w * swing[i] + 0.36f * w * swingSpeed[i]) * step
                swing[i] += swingSpeed[i] * step
                if (kotlin.math.abs(swing[i]) < 1e-4f && kotlin.math.abs(swingSpeed[i]) < 1e-6f) { swing[i] = 0f; swingSpeed[i] = 0f }
                l = (l + swing[i] * tune.spring).coerceIn(0f, 1f)
            }
            var p = peak[i]
            if (l >= p) {
                p = l
                hold[i] = PEAK_HOLD_MS
                peakFalling[i] = 0f
            } else if (hold[i] > 0f) {
                hold[i] -= dt
            } else {
                peakFalling[i] += PEAK_GRAVITY * fall * dt
                p = max(l, p - peakFalling[i] * dt)
            }
            if (l != level[i] || p != peak[i]) moving = true
            level[i] = l
            peak[i] = p
        }
        // each falls by itself, but none may stand (much) higher than the one that is stronger than it
        val slack = 0.1f * tune.spring + 0.1f * (1f - tune.smooth)
        val ranks = hills.ranks
        if (ranks != null) for (k in n - 2 downTo 0) {
            val a = ranks[k]
            val b = ranks[k + 1]
            if (level[b] - slack > level[a]) level[a] = level[b] - slack
            if (peak[b] > peak[a]) peak[a] = peak[b]
        }
        return moving
    }

    private companion object {
        /** Where the tallest places of the last seconds stand (before they are [rounded]), and how quickly they are forgotten (a second). */
        const val TALLEST_AT = 1.05f
        const val FORGET = 0.15f
        const val TALLEST_HILL_AT = 1.1f
        const val FORGET_HILL = 0.1f
    }
}

/**
 * How close this moment is to the loudest ones, 0…1: how far the sound stands between its usual loudness of
 * the last seconds and the loudest lately. (By the picture itself it was lit half of the time: the picture
 * is fitted to its place, whatever the song.) In a song that is loud all the time nothing stands out, and
 * nothing is lit without need.
 */
private class Blaze {
    private var level = SILENCE
    private var usual = SILENCE
    private var loudest = SILENCE

    /** [loud]: how loud all the sound is now (dB); [rare]: 0 often … 1 only the very loudest. */
    fun step(fresh: Boolean, loud: Float, dt: Float, rare: Float): Float {
        if (!fresh || loud < SILENCE) return 0f
        if (usual <= SILENCE) usual = loud
        level = if (loud > level) loud else level + (loud - level) * (1f - kotlin.math.exp(-dt / 60f))
        loudest = max(level, loudest - 0.4f * dt / 1000f)
        usual += (level - usual) * (1f - kotlin.math.exp(-dt / 4000f))
        val from = 0.15f + 0.2f * rare + 0.5f * rare * rare
        return (((level - usual) / max(loudest - usual, 2.5f) - from) / (1f - from)).coerceIn(0f, 1f)
    }

    private companion object { const val SILENCE = -55f }
}

/** A share [a] of the way at every 1/45 of a second, as the same movement over [dt] ms: it looks alike on any screen. */
private fun per(a: Float, dt: Float): Float = 1f - Math.pow((1f - a).toDouble(), (dt / 22.2f).toDouble()).toFloat()

/** The oscilloscope: the wave heard now, smoothed between pictures, and its own sensitivity. */
private class Scope {
    val shown = FloatArray(Spectrum.WAVE_POINTS)
    var gain = 1f

    private val soft = FloatArray(Spectrum.WAVE_POINTS)
    /** The line as it stood a moment ago, two moments ago… ([TRAIL] of them, the newest at [newest]), with its height. */
    val trail = Array(TRAIL) { FloatArray(Spectrum.WAVE_POINTS) }
    var newest = 0
        private set
    private var since = 0f

    fun step(fresh: Boolean, wave: FloatArray, dt: Float, tune: app.malachite.player.data.VisualizerTune): Boolean {
        var moved = false
        var peak = 0f
        val n = shown.size
        // the thorns are what is quick in the sound: averaged over the neighbours only the slow waves stay
        val sigma = 9f * tune.scopeSmooth * tune.scopeSmooth
        if (sigma < 0.3f) wave.copyInto(soft) else {
            val reach = (sigma * 2.5f).toInt() + 1
            for (i in 0 until n) {
                var v = 0f
                var all = 0f
                for (d in -reach..reach) { val w = kotlin.math.exp(-d * d / (2f * sigma * sigma)); v += w * wave[(i + d).coerceIn(0, n - 1)]; all += w }
                soft[i] = v / all
            }
        }
        val span = 1f - 0.75f * tune.scopeZoom.coerceIn(0f, 1f)
        val k = per(tune.scopeSpeed.coerceIn(0.05f, 0.98f), dt)
        since += dt
        if (since > 45f) { since = 0f; newest = (newest + 1) % TRAIL; for (i in 0 until n) trail[newest][i] = shown[i] * gain }
        for (i in shown.indices) {
            val at = (n - 1) * (0.5f + (i / (n - 1f) - 0.5f) * span)
            val from = at.toInt().coerceIn(0, n - 2)
            val end = kotlin.math.sin(Math.PI.toFloat() * i / (n - 1f)).coerceAtLeast(0f)
            val target = if (fresh) (soft[from] + (soft[from + 1] - soft[from]) * (at - from)) * (1f - tune.scopeEdges * (1f - end)) else 0f
            val before = shown[i]
            shown[i] = before + (target - before) * k
            if (kotlin.math.abs(shown[i]) < 1e-4f) shown[i] = 0f
            if (shown[i] != before) moved = true
            peak = max(peak, kotlin.math.abs(shown[i]))
        }
        // a quiet song fills the height too: the wave is lifted until its peaks touch 90 %
        gain = if (!tune.scopeAuto) 1.6f else if (peak * gain > 0.95f) 0.95f / peak else min(gain * (1f + 0.03f * dt / 22.2f), 30f)
        return moved
    }

    companion object { const val TRAIL = 6 }
}

/**
 * The pulse: the last [COLUMNS] moments (one every [STEP_MS]), the newest last, running from right
 * to left. A column is as high as the sound stands in its own range of the last seconds, higher when
 * it has just risen: loud music, always near the ceiling, gave an almost even band before.
 */
private class Pulse {
    companion object {
        const val COLUMNS = 48
        const val STEP_MS = 60L
    }

    private val values = FloatArray(COLUMNS)
    private var head = 0
    private var lastAt = 0L
    private var level = 0f
    // of the loudness (0…1 is 48 dB): the top and the bottom of the last seconds, and what it was lately
    private var top = 0f
    private var bottom = 1f
    private var usual = 0f
    /** How far the columns have run since the newest one came (0…1 of a column). */
    var run = 0f
        private set

    /** Column [c] from the left (0 is the oldest). */
    fun value(c: Int) = values[(head + c) % COLUMNS]

    fun step(fresh: Boolean, meter: FloatArray, now: Long, dt: Float): Boolean {
        val s = dt / 1000f
        val loud = if (fresh) max(meter[0], meter[1]) else 0f
        if (fresh) {
            top = max(loud, top - 0.052f * s)
            bottom = min(loud, bottom + 0.063f * s)
        }
        val low = min(bottom, top - 0.29f)
        val body = ((loud - low) / (top - low).coerceAtLeast(0.01f)).coerceIn(0f, 1f)
        val rise = ((loud - usual) * 6f).coerceIn(0f, 1f)
        usual += (loud - usual) * (1f - kotlin.math.exp(-s / 0.18f))
        val target = if (!fresh) 0f else
            (Math.pow(loud.toDouble(), 0.7).toFloat() * (0.12f + 0.62f * Math.pow(body.toDouble(), 1.6).toFloat() + 0.35f * rise)).coerceIn(0f, 1f)
        level = if (target > level) target else level + (target - level) * per(0.35f, dt)
        // the newest column grows while it comes in
        val newest = (head + COLUMNS - 1) % COLUMNS
        if (now - lastAt >= STEP_MS) {
            // after a pause it starts anew instead of running through the time that has passed
            lastAt = if (now - lastAt > 5 * STEP_MS) now else lastAt + STEP_MS
            values[head] = level
            head = (head + 1) % COLUMNS
        } else if (level > values[newest]) values[newest] = level
        run = ((now - lastAt).toFloat() / STEP_MS).coerceIn(0f, 1f)
        // all quiet and nothing left on the screen: no need to draw again
        return values.any { it > 0.001f }
    }
}

/** "Around the cover": the share of the place the round cover takes; the rays go from its edge. */
const val RING_COVER = 0.64f

/**
 * The music as a picture under the cover, its bands in the chosen [order]. [low] and [high] are
 * the colours of the two ends (the theme's), [tip] the bright tops and caps; [alpha] is how far it
 * has appeared (the bars also grow out of the floor with it). Nothing is computed while it is not
 * on the screen, and a still picture is not drawn again.
 */
@Composable
fun Visualizer(
    style: VisualizerStyle,
    order: VisualizerOrder,
    modifier: Modifier,
    low: Color,
    high: Color,
    tip: Color,
    alpha: () -> Float = { 1f },
    react: app.malachite.player.data.VisualizerReact = app.malachite.player.data.VisualizerReact.BALANCED,
    /** How high the bars go for the same sound (1: as measured). */
    sensitivity: Float = 1f,
    /** How fast the bars fall (1: the usual). */
    fall: Float = 1f,
    /** The loudest moments light the picture up. */
    flare: Boolean = true,
    flareStrength: Float = 1f,
    flareLook: FlareLook = FlareLook(),
    tune: app.malachite.player.data.VisualizerTune = app.malachite.player.data.VisualizerTune(),
) {
    val n = Spectrum.BANDS
    val motion = remember { Motion(n) }
    motion.tune = tune
    val tuneNow = androidx.compose.runtime.rememberUpdatedState(tune)
    LaunchedEffect(tune.scopeSmooth) { Spectrum.softWave = (tune.scopeSmooth * 2f).coerceIn(0f, 1f) }
    motion.fall = fall.coerceIn(0.2f, 4f)
    LaunchedEffect(react) { Spectrum.react = react.ordinal }
    val gain = androidx.compose.runtime.rememberUpdatedState(sensitivity.coerceIn(0.25f, 4f))
    val scope = remember { Scope() }
    val pulse = remember { Pulse() }
    val frame = remember { mutableIntStateOf(0) }
    // every turn of a 60 or 90 Hz screen; of a faster one every second: more is not seen, only paid for
    val view = androidx.compose.ui.platform.LocalView.current
    val leastGap = remember(view) { if ((view.display?.refreshRate ?: 60f) > 100f) 15L else 0L }
    val light = remember { android.graphics.ColorMatrix() }
    /** The time of the picture, for what swings by itself (the shaking of loud moments). */
    val clock = remember { LongArray(1) }
    // 0…1: how close the sound is to the loudest this song has been (read only by the layer below)
    val hot = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val flareOn = androidx.compose.runtime.rememberUpdatedState(flare)
    val lookNow = androidx.compose.runtime.rememberUpdatedState(flareLook)
    val flareK = androidx.compose.runtime.rememberUpdatedState(flareStrength.coerceIn(0.3f, 2.5f))
    // the colour the loudest moments lean to: white or grey bars got no brighter, now they take it on
    // and warmer: the colour turns towards a hot white-orange, so a loud moment reads at once
    val flareTint = remember(high, flareLook.color) {
        // the opposite side of the colour wheel: cold bars flare warm, warm bars flare cold
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(android.graphics.Color.argb(255, (high.red * 255).toInt(), (high.green * 255).toInt(), (high.blue * 255).toInt()), hsv)
        val grey = hsv[1] < 0.15f
        if (flareLook.color == app.malachite.player.data.FlareColor.WARM) Color(0xFFFFB25E)
        else if (flareLook.color == app.malachite.player.data.FlareColor.COLD) Color(0xFF7FD4FF)
        else if (grey) when (app.malachite.player.MalachiteApp.graph.settings.value.greyTint) {
            app.malachite.player.data.GreyTint.COLD -> Color(0xFF7FD4FF)
            app.malachite.player.data.GreyTint.WARM -> Color(0xFFFFB25E)
            app.malachite.player.data.GreyTint.NEUTRAL -> Color.White
        }
        else Color(android.graphics.Color.HSVToColor(floatArrayOf((hsv[0] + 180f) % 360f, 0.8f, 1f)))
    }
    DisposableEffect(Unit) {
        Spectrum.startWatching()
        onDispose { Spectrum.stopWatching() }
    }
    LaunchedEffect(style, order) {
        val hills = Hills(n, order, style)
        val heard = FloatArray(n)
        val waveIn = FloatArray(Spectrum.WAVE_POINTS)
        val meter = FloatArray(4)
        var last = 0L
        var still = 0
        val blaze = Blaze()
        var heat = 0f
        while (true) {
            var moved = false
            var heardNow = false
            withFrameMillis { t ->
                if (last != 0L && t - last < leastGap) { moved = true; return@withFrameMillis }
                val dt = if (last == 0L) 16f else (t - last).coerceIn(1, 100).toFloat()
                last = t
                clock[0] = t
                moved = when (style) {
                    VisualizerStyle.SCOPE -> scope.step(Spectrum.wave(waveIn), waveIn, dt, tuneNow.value)
                    VisualizerStyle.PULSE -> pulse.step(Spectrum.meter(meter), meter, t, dt)
                    else -> {
                        val fresh = Spectrum.now(heard)
                        heardNow = fresh
                        if (fresh) arrange(heard, motion.target, order, hills.ranks)
                        motion.step(fresh, dt, hills, gain.value)
                    }
                }
                if (moved) frame.intValue++
                if (flareOn.value) {
                    val want = blaze.step(heardNow, Spectrum.loud, dt, lookNow.value.rarity.coerceIn(0f, 1f))
                    // quick to light up, slower to calm down
                    heat += (want - heat) * per(if (want > heat) 0.35f else (0.06f * lookNow.value.fade.coerceIn(0.2f, 3f)).coerceAtMost(0.5f), dt)
                    if (kotlin.math.abs(hot.floatValue - heat) > 0.01f) hot.floatValue = heat
                } else if (hot.floatValue != 0f) hot.floatValue = 0f
            }
            // nothing playing: look for the music a few times a second instead of on every frame
            still = if (moved) 0 else still + 1
            if (still > 30) { delay(150); last = 0L }
        }
    }
    // The glow is the graphics' own effect and goes with a layer. Whatever is read there and changes makes
    // Compose tell the accessibility services that things have moved (20 ms every tenth of a second while
    // one is on), so it goes in a few steps, and everything else about the light is only drawn.
    val glowStep = remember { androidx.compose.runtime.derivedStateOf(androidx.compose.runtime.structuralEqualityPolicy()) { kotlin.math.round((hot.floatValue * flareK.value).coerceAtMost(1.5f) * 6f) / 6f } }
    Spacer(
        modifier.then(if (!flareLook.glow || android.os.Build.VERSION.SDK_INT < 31) Modifier else Modifier.graphicsLayer {
            // a soft light of the same picture under it
            val h = glowStep.value
            renderEffect = if (h > 0.02f) {
                val r = (10.dp.toPx() * flareLook.glowAmount.coerceIn(0.1f, 2f) * h).coerceAtLeast(0.5f)
                android.graphics.RenderEffect.createBlendModeEffect(
                    android.graphics.RenderEffect.createBlurEffect(r, r, android.graphics.Shader.TileMode.DECAL),
                    android.graphics.RenderEffect.createOffsetEffect(0f, 0f),
                    android.graphics.BlendMode.SRC_OVER,
                ).asComposeRenderEffect()
            } else null
        }).flowing(and = {
            // the loudest moments: brighter, richer and leaning to the tint; in one go with the flowing colour
            // (as an effect of its own it kept the graphics busy, and the screen waited for it)
            val h = hot.floatValue * flareK.value
            if (h <= 0.02f) null else light.apply {
                setSaturation(1f + 0.8f * h)
                val lift = 1f + 0.25f * h
                // mixed towards the tint colour: seen on white bars too (not while the colours flow by
                // themselves: the flare kept fighting the rainbow)
                val recolour = flareLook.color != app.malachite.player.data.FlareColor.NONE && !(flareLook.flowing && flareLook.color == app.malachite.player.data.FlareColor.OPPOSITE)
                val a = if (recolour) (0.42f * h).coerceAtMost(0.8f) else 0f
                val k = (1 - a) * lift
                postConcat(android.graphics.ColorMatrix(floatArrayOf(
                    k, 0f, 0f, 0f, flareTint.red * 255f * a,
                    0f, k, 0f, 0f, flareTint.green * 255f * a,
                    0f, 0f, k, 0f, flareTint.blue * 255f * a,
                    0f, 0f, 0f, 1f, 0f,
                )))
            }
        }).drawWithContent {
            // the loudest moments: a little bigger, and shaking as chosen
            val h = (hot.floatValue * flareK.value).coerceAtMost(1.5f)
            @Suppress("UNUSED_EXPRESSION") frame.intValue
            if (h <= 0.02f || !(flareLook.scale || flareLook.shake)) { drawContent(); return@drawWithContent }
            val f = (clock[0] % 1_000_000L) / 22.2f
            val speed = flareLook.shakeSpeed.coerceIn(0.1f, 2f)
            val far = if (flareLook.shake && h > 0.05f) flareLook.shakeAmount.coerceIn(0.1f, 2f) * h else 0f
            val size = if (flareLook.scale) 1f + 0.06f * h else 1f
            val dx = kotlin.math.sin(f * 1.9f * speed) * 3.dp.toPx() * far
            val dy = kotlin.math.cos(f * 2.3f * speed) * 2.dp.toPx() * far
            withTransform({
                translate(dx, dy)
                scale(size, size)
            }) { this@drawWithContent.drawContent() }
        }.drawWithCache {
            val gap = 3.dp.toPx()
            val w = (size.width - gap * (n - 1)) / n
            when (style) {
                VisualizerStyle.LYRICS -> onDrawBehind { }
                VisualizerStyle.BARS -> {
                    val base = size.height * 0.76f
                    val capH = 2.dp.toPx()
                    val capGap = 2.dp.toPx()
                    val room = base - capH - capGap
                    val minH = 2.dp.toPx()
                    val mirrorTop = base + 2.dp.toPx()
                    val radius = CornerRadius(min(w / 2, 3.dp.toPx()))
                    val glow = 3.dp.toPx()
                    val glowRadius = CornerRadius(radius.x + glow)
                    // Few brushes shared by all bars, drawn layer after layer: the graphics chip gets a
                    // handful of draws per picture however many bars there are.
                    // the colours of the theme from the bass to the highs, across the whole width
                    val across = Brush.horizontalGradient(listOf(low, high), startX = 0f, endX = size.width)
                    // the tops of tall bars shine
                    val shine = Brush.verticalGradient(0f to tip.copy(alpha = 0.6f), 1f to tip.copy(alpha = 0f), startY = base - room, endY = base - room * 0.45f)
                    // the reflection fades out downwards
                    val mirror = Brush.verticalGradient(0f to low.copy(alpha = 0.3f), 1f to low.copy(alpha = 0f), startY = mirrorTop, endY = size.height)
                    val floor = Brush.horizontalGradient(listOf(low.copy(alpha = 0.25f), high.copy(alpha = 0.25f)), startX = 0f, endX = size.width)
                    onDrawBehind {
                        @Suppress("UNUSED_EXPRESSION") frame.intValue
                        val a = alpha()
                        if (a <= 0.01f) return@onDrawBehind
                        fun x(i: Int) = i * (w + gap)
                        // the bars rise out of the floor as the visualizer appears and sink back when it goes
                        fun h(i: Int) = max(minH, motion.level[i] * a * room)
                        drawRect(floor, Offset(0f, base), Size(size.width, 1.dp.toPx()), alpha = a)
                        for (i in 0 until n) {
                            val lv = motion.level[i]
                            if (lv > 0.15f) drawRoundRect(across, Offset(x(i) - glow, base - h(i) - glow), Size(w + 2 * glow, h(i) + 2 * glow), glowRadius, alpha = a * 0.18f * lv)
                        }
                        for (i in 0 until n) drawRoundRect(across, Offset(x(i), base - h(i)), Size(w, h(i)), radius, alpha = a)
                        for (i in 0 until n) {
                            if (motion.level[i] > 0.45f) drawRoundRect(shine, Offset(x(i), base - h(i)), Size(w, h(i)), radius, alpha = a)
                        }
                        for (i in 0 until n) {
                            val rh = min(size.height - mirrorTop, h(i) * 0.35f)
                            if (rh > 0.5f) drawRect(mirror, Offset(x(i), mirrorTop), Size(w, rh), alpha = a)
                        }
                        for (i in 0 until n) {
                            val p = motion.peak[i] * a
                            if (p > 0.03f) drawRect(tip, Offset(x(i), base - p * room - capGap - capH), Size(w, capH), alpha = a * 0.9f)
                        }
                    }
                }
                VisualizerStyle.LEDS -> {
                    val cell = 3.dp.toPx()
                    val cellGap = 2.dp.toPx()
                    val rows = max(4, ((size.height + cellGap) / (cell + cellGap)).toInt())
                    fun cellTop(r: Int) = size.height - (r + 1) * cell - r * cellGap
                    // the unlit cells, drawn faintly: the panel is seen even in silence
                    val ghost = Path().apply {
                        for (i in 0 until n) for (r in 0 until rows) {
                            val x = i * (w + gap)
                            addRect(Rect(x, cellTop(r), x + w, cellTop(r) + cell))
                        }
                    }
                    val warm = lerp(high, Color(0xFFFF5A4E), 0.75f)
                    val heat = Brush.verticalGradient(
                        0f to warm, 0.16f to warm, 0.2f to lerp(high, tip, 0.35f), 0.55f to low, 1f to low,
                        startY = cellTop(rows - 1), endY = size.height,
                    )
                    onDrawBehind {
                        @Suppress("UNUSED_EXPRESSION") frame.intValue
                        val a = alpha()
                        if (a <= 0.01f) return@onDrawBehind
                        drawPath(ghost, low, alpha = a * 0.09f)
                        for (i in 0 until n) {
                            val x = i * (w + gap)
                            val lv = motion.level[i] * a
                            val lit = if (lv < 0.01f) 0 else ceil(lv * rows - 0.25f).toInt().coerceIn(1, rows)
                            for (r in 0 until lit) drawRect(heat, Offset(x, cellTop(r)), Size(w, cell), alpha = a)
                            val pr = (motion.peak[i] * a * rows).roundToInt() - 1
                            if (pr >= lit && pr < rows) drawRect(tip, Offset(x, cellTop(pr)), Size(w, cell), alpha = a * 0.95f)
                        }
                    }
                }
                VisualizerStyle.MOUNTAINS -> {
                    // an area graph: hills of the spectrum standing on the floor, a bright ridge on top
                    val floorY = size.height - 1.dp.toPx()
                    val room = floorY - 4.dp.toPx()
                    val k = n + 2
                    val xs = FloatArray(k) { if (it == 0) 0f else if (it == k - 1) size.width else (it - 0.5f) * size.width / n }
                    val ys = FloatArray(k)
                    val caps = FloatArray(k)
                    val hill = Path()
                    val ridge = Path()
                    val trail = Path()
                    val fill = Brush.verticalGradient(
                        0f to lerp(high, tip, 0.3f).copy(alpha = 0.85f), 0.6f to low.copy(alpha = 0.45f), 1f to low.copy(alpha = 0.08f),
                        startY = floorY - room, endY = floorY,
                    )
                    val edge = Brush.horizontalGradient(listOf(lerp(low, tip, 0.5f), lerp(high, tip, 0.5f)))
                    val thick = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val thin = Stroke(1.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    onDrawBehind {
                        @Suppress("UNUSED_EXPRESSION") frame.intValue
                        val a = alpha()
                        if (a <= 0.01f) return@onDrawBehind
                        ys[0] = floorY; ys[k - 1] = floorY; caps[0] = floorY; caps[k - 1] = floorY
                        for (i in 0 until n) {
                            ys[i + 1] = floorY - motion.level[i] * a * room
                            caps[i + 1] = floorY - motion.peak[i] * a * room
                        }
                        hill.reset()
                        hill.smooth(xs, ys, start = true)
                        hill.lineTo(size.width, floorY)
                        hill.lineTo(0f, floorY)
                        hill.close()
                        ridge.reset()
                        ridge.smooth(xs, ys, start = true)
                        trail.reset()
                        trail.smooth(xs, caps, start = true)
                        drawPath(hill, fill, alpha = a)
                        drawPath(trail, tip, alpha = a * 0.4f, style = thin)
                        drawPath(ridge, edge, alpha = a, style = thick)
                    }
                }
                VisualizerStyle.DOTS -> {
                    // round lights in columns, like a matrix display; unlit ones glimmer faintly
                    val pitch = max(w + gap, 6.dp.toPx())
                    val radius = min(w, pitch - gap) / 2f
                    val rows = max(4, (size.height / pitch).toInt())
                    fun cy(r: Int) = size.height - pitch / 2 - r * pitch
                    val ghost = Path().apply {
                        for (i in 0 until n) for (r in 0 until rows) {
                            val cx = i * (w + gap) + w / 2
                            addOval(Rect(cx - radius, cy(r) - radius, cx + radius, cy(r) + radius))
                        }
                    }
                    val heat = Brush.verticalGradient(
                        0f to lerp(high, tip, 0.6f), 0.35f to high, 1f to low,
                        startY = cy(rows - 1) - radius, endY = size.height,
                    )
                    onDrawBehind {
                        @Suppress("UNUSED_EXPRESSION") frame.intValue
                        val a = alpha()
                        if (a <= 0.01f) return@onDrawBehind
                        drawPath(ghost, low, alpha = a * 0.1f)
                        for (i in 0 until n) {
                            val cx = i * (w + gap) + w / 2
                            val lv = motion.level[i] * a
                            val lit = if (lv < 0.01f) 0 else ceil(lv * rows - 0.25f).toInt().coerceIn(1, rows)
                            for (r in 0 until lit) drawCircle(heat, radius, Offset(cx, cy(r)), alpha = a)
                            val pr = (motion.peak[i] * a * rows).roundToInt() - 1
                            if (pr >= lit && pr < rows) drawCircle(tip, radius, Offset(cx, cy(pr)), alpha = a * 0.95f)
                        }
                    }
                }
                VisualizerStyle.SCOPE -> {
                    // the sound wave itself, as on an oscilloscope: a glowing line over a faint middle line
                    val mid = size.height / 2
                    val tu = tuneNow.value
                    val most = mid - 2.dp.toPx()
                    val amp = (mid - 4.dp.toPx()) * tu.scopeSize.coerceIn(0.2f, 1.6f)
                    val pts = Spectrum.WAVE_POINTS
                    val area = Path()
                    val xs = FloatArray(pts) { it * size.width / (pts - 1) }
                    val ys = FloatArray(pts)
                    val line = Path()
                    val edge = Brush.horizontalGradient(listOf(lerp(low, tip, 0.35f), lerp(high, tip, 0.35f)))
                    val thick = tu.scopeWidth.coerceIn(0.5f, 12f).dp.toPx()
                    val glow = Stroke(thick * 3f + 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val sharp = Stroke(thick, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    fun put(of: FloatArray, k: Float) {
                        for (i in 0 until pts) ys[i] = mid - (of[i] * k * amp).coerceIn(-most, most)
                        line.reset()
                        line.smooth(xs, ys, start = true)
                    }
                    onDrawBehind {
                        @Suppress("UNUSED_EXPRESSION") frame.intValue
                        val a = alpha()
                        if (a <= 0.01f) return@onDrawBehind
                        drawLine(low.copy(alpha = 0.18f), Offset(0f, mid), Offset(size.width, mid), 1.dp.toPx(), alpha = a)
                        for (side in if (tu.scopeMirror) BOTH else ONE) {
                            // where the line was a moment ago, fading out
                            if (tu.scopeTrail > 0.01f) for (age in Scope.TRAIL - 1 downTo 0) {
                                put(scope.trail[(scope.newest - age + Scope.TRAIL) % Scope.TRAIL], a * side)
                                drawPath(line, edge, alpha = a * tu.scopeTrail * 0.45f * (1f - age / Scope.TRAIL.toFloat()), style = sharp)
                            }
                            put(scope.shown, scope.gain * a * side)
                            if (tu.scopeFill > 0.01f) {
                                area.reset(); area.addPath(line); area.lineTo(size.width, mid); area.lineTo(0f, mid); area.close()
                                drawPath(area, edge, alpha = a * tu.scopeFill * 0.6f)
                            }
                            if (tu.scopeGlow > 0.01f) drawPath(line, edge, alpha = a * 0.36f * tu.scopeGlow, style = glow)
                            drawPath(line, edge, alpha = a, style = sharp)
                        }
                    }
                }
                VisualizerStyle.PULSE -> {
                    // the loudness of the last seconds running from right to left: every beat a spike
                    val mid = size.height / 2
                    val amp = mid - 2.dp.toPx()
                    val count = Pulse.COLUMNS
                    val colGap = 2.dp.toPx()
                    val colW = (size.width - colGap * (count - 1)) / count
                    val across = Brush.horizontalGradient(listOf(low, high), startX = 0f, endX = size.width)
                    val radius = CornerRadius(min(colW / 2, 2.dp.toPx()))
                    onDrawBehind {
                        @Suppress("UNUSED_EXPRESSION") frame.intValue
                        val a = alpha()
                        if (a <= 0.01f) return@onDrawBehind
                        // the columns run evenly to the left (they used to jump by one, 16 times a second)
                        clipRect {
                            for (c in 0 until count) {
                                val v = pulse.value(c) * a
                                val h = max(1.5.dp.toPx(), v * amp)
                                val at = c + 1 - pulse.run
                                // older columns fade towards the left and go out at the edge, the newest comes in at the right one
                                drawRoundRect(across, Offset(at * (colW + colGap), mid - h), Size(colW, 2 * h), radius, alpha = a * at.coerceIn(0f, 1f) * (0.3f + 0.7f * (at / count).coerceIn(0f, 1f)))
                            }
                        }
                    }
                }
                VisualizerStyle.CIRCLE, VisualizerStyle.RING -> {
                    // the bands around a circle, each twice (the right half and its mirror on the left),
                    // the bass at the top. "Circle": a disc in the middle breathes with the bass. "Ring":
                    // the round cover lies in the middle (drawn over this) and the rays start at its edge.
                    val ring = style == VisualizerStyle.RING
                    val cx = size.width / 2
                    val cy = size.height / 2
                    // never below a pixel: a gradient with a radius of 0 throws while the area is tiny
                    val outer = max(4f, min(size.width, size.height) / 2 - 2.dp.toPx())
                    val inner = if (ring) min(size.width, size.height) / 2 * RING_COVER + 6.dp.toPx() else outer * 0.3f
                    val room = max(0f, outer - inner - 3.dp.toPx())
                    // four rays a band (between two bands their height is shared): a full, dense crown
                    val count = n * 4
                    val cosA = FloatArray(count)
                    val sinA = FloatArray(count)
                    for (s in 0 until count) {
                        val angle = -Math.PI / 2 + 2 * Math.PI * (s + 0.5) / count
                        cosA[s] = kotlin.math.cos(angle).toFloat()
                        sinA[s] = kotlin.math.sin(angle).toFloat()
                    }
                    val spokeW = max(2.dp.toPx(), (2 * Math.PI * inner / count * 0.62).toFloat())
                    val lens = FloatArray(count)
                    val tipX = FloatArray(count + 1)
                    val tipY = FloatArray(count + 1)
                    val outline = Path()
                    val crownFill = Brush.radialGradient(
                        0f to low.copy(alpha = 0f), (inner / outer).coerceIn(0f, 0.99f) to low.copy(alpha = 0.35f), 1f to high.copy(alpha = 0.05f),
                        center = Offset(cx, cy), radius = outer,
                    )
                    val around = Brush.sweepGradient(listOf(low, high, low), Offset(cx, cy))
                    val disc = Brush.radialGradient(listOf(lerp(high, tip, 0.35f).copy(alpha = 0.55f), low.copy(alpha = 0.08f)), Offset(cx, cy), max(1f, inner))
                    val edgeLine = Stroke(1.5.dp.toPx())
                    val startGap = 2.dp.toPx()
                    // each ray a little like its neighbours: an even, round outline instead of a ragged one
                    val even = FloatArray(n)
                    // all the rays in one go, and all their dots (one by one they were 256 drawings a picture)
                    val rays = FloatArray(count * 4)
                    val dots = FloatArray(count * 2)
                    val rayPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        strokeCap = android.graphics.Paint.Cap.ROUND
                        strokeWidth = spokeW
                        shader = android.graphics.SweepGradient(cx, cy, intArrayOf(low.toArgb(), high.toArgb(), low.toArgb()), null)
                    }
                    val dotPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        strokeCap = android.graphics.Paint.Cap.ROUND
                        strokeWidth = spokeW
                        color = tip.toArgb()
                    }
                    onDrawBehind {
                        @Suppress("UNUSED_EXPRESSION") frame.intValue
                        val a = alpha()
                        if (a <= 0.01f) return@onDrawBehind
                        for (i in 0 until n) {
                            val l = motion.level[i]
                            val before = motion.level[if (i == 0) 0 else i - 1]
                            val after = motion.level[if (i == n - 1) n - 1 else i + 1]
                            even[i] = (before + 2 * l + after) / 4f
                        }
                        var bass = 0f
                        for (i in 0 until min(4, n)) bass += motion.level[i]
                        bass /= min(4, n).coerceAtLeast(1)
                        if (ring) {
                            // a thin light around the cover, a little wider with the bass
                            drawCircle(around, inner - startGap, Offset(cx, cy), alpha = a * (0.45f + 0.4f * bass), style = Stroke(1.5.dp.toPx() + 2.dp.toPx() * bass))
                        } else {
                            val r = inner * (0.82f + 0.18f * bass * a)
                            drawCircle(disc, r, Offset(cx, cy), alpha = a)
                            drawCircle(around, r, Offset(cx, cy), alpha = a * 0.7f, style = edgeLine)
                        }
                        val half = count / 2
                        for (s in 0 until count) {
                            // the right half from the bass at the top down to the highs, the left its mirror
                            val h = if (s < half) s else count - 1 - s
                            val f = h.toFloat() / (half - 1) * (n - 1)
                            val i0 = f.toInt().coerceIn(0, n - 1)
                            val i1 = (i0 + 1).coerceAtMost(n - 1)
                            val t = f - i0
                            lens[s] = max(1.dp.toPx(), (even[i0] * (1 - t) + even[i1] * t) * a * room)
                            val r = inner + startGap + lens[s]
                            tipX[s] = cx + cosA[s] * r
                            tipY[s] = cy + sinA[s] * r
                        }
                        tipX[count] = tipX[0]; tipY[count] = tipY[0]
                        // the outline through the tips of the rays, filled softly: the crown has a body
                        outline.reset()
                        outline.moveTo(tipX[0], tipY[0])
                        for (s in 1..count) {
                            val mx = (tipX[s - 1] + tipX[s]) / 2
                            val my = (tipY[s - 1] + tipY[s]) / 2
                            outline.quadraticTo(tipX[s - 1], tipY[s - 1], mx, my)
                        }
                        outline.close()
                        drawPath(outline, crownFill, alpha = a)
                        drawPath(outline, around, alpha = a * 0.5f, style = edgeLine)
                        var dotted = 0
                        val from = inner + startGap
                        for (s in 0 until count) {
                            val h = if (s < half) s else count - 1 - s
                            val i = (h.toFloat() / (half - 1) * (n - 1)).toInt().coerceIn(0, n - 1)
                            val to = from + lens[s]
                            rays[s * 4] = cx + cosA[s] * from; rays[s * 4 + 1] = cy + sinA[s] * from
                            rays[s * 4 + 2] = cx + cosA[s] * to; rays[s * 4 + 3] = cy + sinA[s] * to
                            val p = motion.peak[i] * a
                            if (p > 0.04f) {
                                val at = from + p * room + spokeW
                                dots[dotted++] = cx + cosA[s] * at
                                dots[dotted++] = cy + sinA[s] * at
                            }
                        }
                        rayPaint.alpha = (a * 255).toInt()
                        dotPaint.alpha = (a * 0.85f * tip.alpha * 255).toInt()
                        val canvas = drawContext.canvas.nativeCanvas
                        canvas.drawLines(rays, rayPaint)
                        if (dotted > 0) canvas.drawPoints(dots, 0, dotted, dotPaint)
                    }
                }
                VisualizerStyle.WAVE -> {
                    val mid = size.height / 2
                    val amp = mid - 3.dp.toPx()
                    val k = n + 2
                    val xs = FloatArray(k) { if (it == 0) 0f else if (it == k - 1) size.width else (it - 0.5f) * size.width / n }
                    val rx = FloatArray(k) { xs[k - 1 - it] }
                    val up = FloatArray(k)
                    val down = FloatArray(k)
                    val caps = FloatArray(k)
                    val body = Path()
                    val crest = Path()
                    val trail = Path()
                    val fill = Brush.horizontalGradient(listOf(low.copy(alpha = 0.55f), high.copy(alpha = 0.55f)))
                    val edge = Brush.horizontalGradient(listOf(lerp(low, tip, 0.45f), lerp(high, tip, 0.45f)))
                    val thick = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val thin = Stroke(1.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    onDrawBehind {
                        @Suppress("UNUSED_EXPRESSION") frame.intValue
                        val a = alpha()
                        if (a <= 0.01f) return@onDrawBehind
                        up[0] = mid; up[k - 1] = mid; caps[0] = mid; caps[k - 1] = mid
                        for (i in 0 until n) {
                            up[i + 1] = mid - motion.level[i] * a * amp
                            caps[i + 1] = mid - motion.peak[i] * a * amp
                        }
                        for (j in 0 until k) down[j] = 2 * mid - up[k - 1 - j]
                        body.reset()
                        body.smooth(xs, up, start = true)
                        body.smooth(rx, down, start = false)
                        body.close()
                        crest.reset()
                        crest.smooth(xs, up, start = true)
                        trail.reset()
                        trail.smooth(xs, caps, start = true)
                        drawLine(low.copy(alpha = 0.2f), Offset(0f, mid), Offset(size.width, mid), 1.dp.toPx(), alpha = a)
                        drawPath(body, fill, alpha = a)
                        drawPath(trail, tip, alpha = a * 0.45f, style = thin)
                        drawPath(crest, edge, alpha = a * 0.95f, style = thick)
                    }
                }
            }
        },
    )
}

/** Positions from the middle outwards: middle, left of it, right of it, and so on. */
private fun centreOutwards(n: Int): IntArray {
    val out = IntArray(n)
    val c = n / 2
    var k = 0
    out[k++] = c
    var d = 1
    while (k < n) {
        if (c - d >= 0) out[k++] = c - d
        if (k < n && c + d < n) out[k++] = c + d
        d++
    }
    return out
}

/**
 * Positions along half of a circle, from the middles of the petals (six around the whole circle, one
 * of them at the top) out to the hollows between them.
 */
private fun petals(n: Int): IntArray =
    (0 until n).sortedByDescending { kotlin.math.cos(PETALS * Math.PI * (it + 0.5) / n) }.toIntArray()

private const val PETALS = 6

/**
 * Puts the heard bands ([src], bass first) into the places of the picture ([dst]) in the chosen
 * [order]: by frequency (as heard, reversed, or mirrored with the bass in the middle) or by their
 * strength at this moment, the strongest to the first of [ranks]. ([src] is put in order by it.)
 */
private fun arrange(src: FloatArray, dst: FloatArray, order: VisualizerOrder, ranks: IntArray?) {
    val n = src.size
    if (ranks != null) {
        src.sort()
        for (k in 0 until n) dst[ranks[k]] = src[n - 1 - k]
        return
    }
    when (order) {
        VisualizerOrder.REVERSED -> for (i in 0 until n) dst[i] = src[n - 1 - i]
        VisualizerOrder.MIRROR -> {
            val c = (n - 1) / 2f
            for (i in 0 until n) dst[i] = src[(kotlin.math.abs(i - c) * 2).toInt().coerceIn(0, n - 1)]
        }
        else -> src.copyInto(dst)
    }
}

/**
 * A smooth line through the middles between neighbouring points, each point pulling it like a
 * magnet; it starts at the first point ([start]: a new figure) and ends at the last.
 */
private fun Path.smooth(x: FloatArray, y: FloatArray, start: Boolean) {
    val k = x.size
    if (start) moveTo(x[0], y[0]) else lineTo(x[0], y[0])
    var sx = (x[0] + x[1]) / 2
    var sy = (y[0] + y[1]) / 2
    lineTo(sx, sy)
    for (i in 1 until k - 1) {
        val ex = (x[i] + x[i + 1]) / 2
        val ey = (y[i] + y[i + 1]) / 2
        cubicTo(
            sx + 2f / 3f * (x[i] - sx), sy + 2f / 3f * (y[i] - sy),
            ex + 2f / 3f * (x[i] - ex), ey + 2f / 3f * (y[i] - ey),
            ex, ey,
        )
        sx = ex
        sy = ey
    }
    lineTo(x[k - 1], y[k - 1])
}

/** What the loudest moments do to the visualizer. */
data class FlareLook(
    val color: app.malachite.player.data.FlareColor = app.malachite.player.data.FlareColor.OPPOSITE,
    val scale: Boolean = true,
    val shake: Boolean = false,
    val glow: Boolean = true,
    /** The visualizer's colours flow by themselves (then «opposite» only lights up, never recolours). */
    val flowing: Boolean = false,
    val rarity: Float = 0.6f,
    val fade: Float = 1f,
    val shakeAmount: Float = 0.6f,
    val shakeSpeed: Float = 0.6f,
    val glowAmount: Float = 0.7f,
)

private val ONE = floatArrayOf(1f)
private val BOTH = floatArrayOf(1f, -1f)

/** The visualizer [style] with everything set for it in [s]: the new one or, if so chosen, the one from before. */
@Composable
fun OwnVisualizer(style: VisualizerStyle, s: app.malachite.player.data.AppSettings, modifier: Modifier, alpha: () -> Float = { 1f }) {
    val colors = androidx.compose.material3.MaterialTheme.colorScheme
    val tip = lerp(colors.primary, colors.onSurface, 0.7f)
    val flare = FlareLook(
        s.visualizerFlareColor, s.visualizerFlareScale, s.visualizerFlareShake, s.visualizerFlareGlow,
        s.shimmerVisualizer == app.malachite.player.data.ShimmerMode.HARMONY || s.shimmerVisualizer == app.malachite.player.data.ShimmerMode.RAINBOW,
        rarity = s.visualizerFlareRarity, fade = s.visualizerFlareFade,
        shakeAmount = s.visualizerShakeAmount, shakeSpeed = s.visualizerShakeSpeed, glowAmount = s.visualizerGlowAmount,
    )
    if (s.visualizerOld) app.malachite.player.ui.nowplaying.old.VisualizerOld(
        style, s.visualizerOrder, modifier, colors.primary, colors.tertiary, tip, alpha, s.visualizerReact, s.visualizerSensitivity, s.visualizerFall,
        s.visualizerFlare, s.visualizerFlareStrength, flare,
    ) else Visualizer(
        style, s.visualizerOrder, modifier, colors.primary, colors.tertiary, tip, alpha, s.visualizerReact, s.visualizerSensitivity, s.visualizerFall,
        s.visualizerFlare, s.visualizerFlareStrength, flare, s.visualizerTune,
    )
}
