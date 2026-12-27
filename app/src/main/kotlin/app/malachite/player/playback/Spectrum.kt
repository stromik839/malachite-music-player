package app.malachite.player.playback

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The sound being played as bands (0…1) for the visualizer, and the level of each channel for the
 * mixer's meter. It is taken from the player's own decoded sound on its way to the speaker – no
 * microphone, no permission. Nothing is computed unless something on the screen shows it ([watching]).
 *
 * How a band gets its height (tuned on thirty pieces of real songs: a concert recording, folk, pop,
 * hardtekk – and tried on as many others):
 *  - the energy of the whole band is taken, and higher bands get 3 dB more per octave: music has far
 *    more energy in the bass, and without this only the first bars ever move;
 *  - the bass is measured over a long window (it needs one to tell its notes apart), everything above
 *    it over a window half as long: a drum lasts a few milliseconds, and a long window smears it;
 *  - every band is heard for itself, next to its own loudest of the last seconds, not next to the loudest
 *    of all: whatever plays the rhythm – a drum, a guitar, a clap, a voice – is seen, in every song. (Next
 *    to the loudest band of all, a quieter instrument was simply not there.) Only a band far below all the
 *    others is not blown up to their height;
 *  - most of the height is a beginning: how far the band stands above its own level of the last half a
 *    second. Three dB are plain to see, six are nearly the full height. A sound that goes on without a
 *    change sinks to its lasting part, and the next one has where to rise from;
 *  - how loud each band has been over the last seconds is told too: it gives the bands their places when
 *    the strong ones stand together, and how loud all of it is lights the picture up.
 *
 * The numbers were found by trying thousands of them on those pieces: a loud beginning is noticed four
 * times out of five (two out of three before), the picture is not cut off by the top for long, and in no
 * song does it lie on the floor. [react] says how much of a band's height is the sound itself and how
 * much its beginnings.
 *
 * The sound is decoded well before it is heard (the phone keeps a fraction of a second of it in its
 * output buffer, more or less on every phone). So every window is stamped with its place in the
 * stream (the time the player gave its sound), and the audio output says which place is coming out
 * of the speaker now ([heard]): the screen shows that window, and a beat is seen when it is heard.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
object Spectrum : TeeAudioProcessor.AudioBufferSink {
    const val BANDS = 32
    /** The pictures kept: about a second and a half of sound decoded before it is heard. */
    private const val KEEP = 128
    private const val LONGEST = 4096

    /** Bands below this are measured over the long window, the others over the short one. */
    private const val SPLIT_HZ = 300.0

    /**
     * The picture shown is this much ahead of the sound: a frame needs about two turns of the screen
     * to be seen, and a bar one more to rise. The bars reached their height about 40 ms after the beat.
     */
    private const val AHEAD_US = 34_000L

    /** How many points of the sound wave each window keeps (for the oscilloscope). */
    const val WAVE_POINTS = 96

    /** How many things on the screen show the sound now (the visualizer, the mixer's meter). */
    private val watchers = java.util.concurrent.atomic.AtomicInteger()

    /** Something on the screen shows the sound: only then is it computed. */
    val watching get() = watchers.get() > 0

    /** Call when a view of the sound appears; [stopWatching] when it goes. */
    fun startWatching() { watchers.incrementAndGet() }

    fun stopWatching() { watchers.updateAndGet { max(0, it - 1) } }

    /** The playback speed: at 2x a window is heard in half the time. */
    @Volatile var speed = 1f

    /** What the bands follow: 0 all the sound, 1 balance (own ranges and hits), 2 mostly the hits. */
    @Volatile var react = 1

    /** A band's level goes up by [RISE] at once and down in about [SMOOTH_S]. */
    private const val RISE = 0.7f
    private const val SMOOTH_S = 0.065f
    /** How many dB below its own loudest of the last seconds a band's lasting part begins, and its curve. */
    private const val RANGE_DB = 22f
    private const val LASTING_CURVE = 1.8f
    /** That loudest is forgotten this quickly (dB a second), and is taken as at least so near the loudest of all bands. */
    private const val OWN_FALL_DB = 2f
    private const val OWN_BELOW_DB = 19f
    /** The loudest of all bands is forgotten this quickly when the music gets quieter (dB a second). */
    private const val TOP_FALL_DB = 3f
    /** The level of the last moments, which a beginning stands above: how quickly it follows up and down. */
    private const val USUAL_UP_S = 0.45f
    private const val USUAL_DOWN_S = 0.33f
    /** So many dB above it is two thirds of a beginning's height, and the curve of it. */
    private const val BEGIN_DB = 3.5f
    private const val BEGIN_CURVE = 1.8f
    /** The level that gives a band its place goes over about this many seconds. */
    private const val SLOW_S = 2.5f
    /** For each [react]: the shares of the lasting sound and of the beginnings. */
    private val PARTS = arrayOf(floatArrayOf(1f, 0.25f), floatArrayOf(0.7f, 0.65f), floatArrayOf(0.25f, 0.93f))

    // of each band (dB): its loudest lately, its level over the last moments and over the last seconds
    private val bandTop = FloatArray(BANDS) { -40f }
    private val bandUsual = FloatArray(BANDS)
    private val bandSlow = FloatArray(BANDS)

    private var rate = 44_100
    private var channels = 2
    private var encoding = C.ENCODING_PCM_16BIT
    private val window = FloatArray(LONGEST)
    private var filled = 0

    /** The long window (about 46 ms), the short one in its middle, and the step to the next picture (about 12 ms), in samples. */
    private var size = 2048
    private var short = 1024
    private var hop = 512
    private var mono = 0f
    private var monoCount = 0
    // the channels' energy and peaks since the last picture (for the meter)
    private var sumL = 0.0
    private var sumR = 0.0
    private var peakL = 0f
    private var peakR = 0f
    private var counted = 0
    /** The same of the picture before: the meter shows two steps, about 23 ms. */
    private val before = DoubleArray(5)

    private val re = FloatArray(LONGEST)
    private val im = FloatArray(LONGEST)
    private var hannLong = FloatArray(0)
    private var hannShort = FloatArray(0)
    /** The turns of the transform of [size] points (the shorter one takes every second). */
    private var turnRe = FloatArray(0)
    private var turnIm = FloatArray(0)

    // the bands as bins of the transform and their tilt (made again when the sample rate changes)
    private var edgesRate = 0
    private val edges = IntArray(BANDS + 1)
    private val tilt = FloatArray(BANDS)
    private val tiltPower = FloatArray(BANDS)
    /** The bands of the long window, and the edges of the others in the short one. */
    private var lowBands = 0
    private val shortFrom = IntArray(BANDS)
    private val shortTo = IntArray(BANDS)
    // each band's power in this window, and the same smoothed a little (up quickly, down in about 35 ms)
    private val power = FloatArray(BANDS)
    private val smooth = FloatArray(BANDS)
    private var fresh = true
    /** The level (dB) the top of the picture stands for: follows the music. */
    private var top = -20f

    // worked out for every picture (kept here so that nothing is made anew eighty times a second)
    private val level = FloatArray(BANDS)
    private val slices = FloatArray(256)
    private val lastShape = FloatArray(WAVE_POINTS)

    /**
     * Guards what is shown (the arrays below) for the moment of copying only. The measuring itself is
     * done outside of it: the screen used to wait for the sound's thread, up to 20 ms at a time.
     */
    private val shown = Any()
    private val newBands = FloatArray(BANDS)
    private val newMeter = FloatArray(4)
    private val newWave = FloatArray(WAVE_POINTS)

    // the computed windows: their place in the stream (µs, the middle of the window), bands,
    // channel levels and the shape of the sound wave
    private val times = LongArray(KEEP)
    private val bands = Array(KEEP) { FloatArray(BANDS) }
    /** Per window: how loud each band has been over the last seconds (dB). */
    private val slows = Array(KEEP) { FloatArray(BANDS) }
    /** Per window: how loud all of it is (dB). */
    private val louds = FloatArray(KEEP)
    /** Per window: RMS left, RMS right, peak left, peak right (0…1 of the meter). */
    private val meters = Array(KEEP) { FloatArray(4) }
    /** Per window: the sound wave of its newest part, [WAVE_POINTS] values -1…1. */
    private val waves = Array(KEEP) { FloatArray(WAVE_POINTS) }
    @Volatile private var written = 0L

    /** The place in the stream (µs) of the first sample of the buffer being read, and how many came since. */
    private var startUs = Long.MIN_VALUE
    private var framesSince = 0L
    /** Set by [inputAt] before the player hands over a buffer: its first sample is at this place. */
    @Volatile private var inputUs = Long.MIN_VALUE

    /**
     * What the audio output plays now: its place in the stream (µs), when it last told it and when
     * that place last moved (uptime ms; a place that stands still is a pause).
     */
    @Volatile private var heardUs = Long.MIN_VALUE
    @Volatile private var heardAt = 0L
    @Volatile private var movedAt = 0L
    /** The place looked for by the last [heardNow]. */
    private var placeUs = 0L

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        synchronized(this) {
            rate = sampleRateHz.coerceAtLeast(8000)
            channels = channelCount.coerceAtLeast(1)
            this.encoding = encoding
            filled = 0
            monoCount = 0
            fresh = true
            synchronized(shown) { written = 0L }
            startUs = Long.MIN_VALUE
            framesSince = 0L
            sumL = 0.0; sumR = 0.0; peakL = 0f; peakR = 0f; counted = 0
            before.fill(0.0)
            // the same moments of time at any sample rate
            size = when { rate <= 26_000 -> 1024; rate <= 52_000 -> 2048; else -> LONGEST }
            short = size / 2
            hop = size / 4
        }
    }

    /** Called by the audio output before it takes a buffer whose first sample is at [presentationUs]. */
    fun inputAt(presentationUs: Long) {
        inputUs = presentationUs
    }

    /** Called by the audio output with the place of the stream it plays now. */
    fun heard(positionUs: Long) {
        val now = SystemClock.uptimeMillis()
        if (positionUs != heardUs) {
            heardUs = positionUs
            movedAt = now
        }
        heardAt = now
    }

    override fun handleBuffer(buffer: ByteBuffer) {
        // the place of this buffer's first sample (taken even when nothing is shown, to stay in step)
        val start = inputUs
        if (start != Long.MIN_VALUE) {
            inputUs = Long.MIN_VALUE
            synchronized(this) { startUs = start; framesSince = 0L }
        }
        if (!watching) {
            synchronized(this) { advance(buffer.remaining()) }
            return
        }
        synchronized(this) {
            val b = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            when (encoding) {
                C.ENCODING_PCM_16BIT -> while (b.remaining() >= 2) add(b.short / 32768f)
                C.ENCODING_PCM_FLOAT -> while (b.remaining() >= 4) add(b.float)
                else -> return
            }
        }
    }

    private fun add(sample: Float) {
        // the meter: the first channel is left, the second right (mono: both)
        val a = kotlin.math.abs(sample)
        if (monoCount == 0) { sumL += sample * sample; if (a > peakL) peakL = a }
        if (monoCount == 1 || channels == 1) { sumR += sample * sample; if (a > peakR) peakR = a }
        mono += sample
        if (++monoCount < channels) return
        window[filled++] = mono / channels
        mono = 0f
        monoCount = 0
        counted++
        framesSince++
        if (filled >= size) {
            compute()
            // the next picture overlaps this one by three quarters
            System.arraycopy(window, hop, window, 0, size - hop)
            filled = size - hop
        }
    }

    /** Moves the place in the stream past [bytes] of sound that is not looked at. */
    private fun advance(bytes: Int) {
        val frame = channels * (if (encoding == C.ENCODING_PCM_FLOAT) 4 else 2)
        framesSince += bytes / frame
    }

    /**
     * What depends on the sample rate: log-spaced bands from 40 Hz to 12 kHz (each has at least one bin
     * of its own: no doubled bass bars), the windows and the turns of the transform.
     */
    private fun prepare() {
        if (edgesRate == rate && hannLong.size == size) return
        edgesRate = rate
        val binHz = rate.toDouble() / size
        val lo = 40.0 / binHz
        val hi = min(12_000.0, rate / 2.0 - binHz) / binHz
        var prev = 0
        for (k in 0..BANDS) {
            var b = Math.round(lo * Math.pow(hi / lo, k.toDouble() / BANDS)).toInt()
            b = if (k == 0) max(1, b) else max(b, prev + 1)
            edges[k] = min(b, size / 2)
            prev = edges[k]
        }
        lowBands = 0
        for (k in 0 until BANDS) {
            val to = max(edges[k] + 1, edges[k + 1])
            val centre = (edges[k] + to) / 2.0 * binHz
            tilt[k] = (3.0 * log2(max(centre, 40.0) / 1000.0)).toFloat()
            tiltPower[k] = pow(10f, tilt[k] / 10f)
            if (centre < SPLIT_HZ) lowBands = k + 1
            shortFrom[k] = max(1, Math.round(edges[k] / 2.0).toInt())
            shortTo[k] = max(shortFrom[k] + 1, Math.round(to / 2.0).toInt()).coerceAtMost(short / 2)
        }
        hannLong = FloatArray(size) { (0.5 - 0.5 * cos(2 * PI * it / (size - 1))).toFloat() }
        hannShort = FloatArray(short) { (0.5 - 0.5 * cos(2 * PI * it / (short - 1))).toFloat() }
        turnRe = FloatArray(size / 2) { cos(2 * PI * it / size).toFloat() }
        turnIm = FloatArray(size / 2) { -sin(2 * PI * it / size).toFloat() }
    }

    private fun db(power: Float): Float = 10f * ln(power.coerceAtLeast(1e-12f)) / ln(10f)

    /** The power of each band in the window: the bass from the long one, the rest from the short one in its middle. */
    private fun measure() {
        transform(0, size, hannLong)
        // the power of a full-scale sine in one bin
        var ref = (size / 4f) * (size / 4f)
        for (k in 0 until lowBands) {
            var sum = 0f
            for (i in edges[k] until max(edges[k] + 1, edges[k + 1])) sum += powerAt(i, size)
            power[k] = sum / ref
        }
        transform((size - short) / 2, short, hannShort)
        ref = (short / 4f) * (short / 4f)
        for (k in lowBands until BANDS) {
            var sum = 0f
            for (i in shortFrom[k] until shortTo[k]) sum += powerAt(i, short)
            // half as many bins cover the same band: made even where the halves do not divide
            val width = 0.5f * (max(edges[k] + 1, edges[k + 1]) - edges[k]) / (shortTo[k] - shortFrom[k]).coerceAtLeast(1)
            power[k] = sum / ref * width
        }
    }

    /**
     * The transform of [n] samples of the window from [from] on. They are real numbers, so two of them
     * make one point: half the work. [powerAt] tells the bins of the two halves apart again.
     */
    private fun transform(from: Int, n: Int, shape: FloatArray) {
        for (k in 0 until n / 2) {
            re[k] = window[from + 2 * k] * shape[2 * k]
            im[k] = window[from + 2 * k + 1] * shape[2 * k + 1]
        }
        fft(re, im, n / 2)
    }

    /** The power of bin [k] (1 … n/2-1) after [transform] of [n] samples. */
    private fun powerAt(k: Int, n: Int): Float {
        val m = n / 2 - k
        val er = (re[k] + re[m]) / 2
        val ei = (im[k] - im[m]) / 2
        val or = (im[k] + im[m]) / 2
        val oi = (re[m] - re[k]) / 2
        val t = k * (size / n)
        val xr = er + turnRe[t] * or - turnIm[t] * oi
        val xi = ei + turnRe[t] * oi + turnIm[t] * or
        return xr * xr + xi * xi
    }

    private fun share(secs: Float, over: Float) = 1f - kotlin.math.exp(-secs / over)

    private fun pow(x: Float, y: Float) = Math.pow(x.toDouble(), y.toDouble()).toFloat()

    private fun compute() {
        prepare()
        measure()
        val out = newBands
        val secs = hop.toFloat() / rate
        val fallK = share(secs, SMOOTH_S)
        val upK = share(secs, USUAL_UP_S)
        val downK = share(secs, USUAL_DOWN_S)
        val slowK = share(secs, SLOW_S)
        var loudest = -120f
        var all = 0f
        for (k in 0 until BANDS) {
            // (a broken sample must not stay in the levels)
            val p = power[k].let { if (it.isNaN() || it.isInfinite()) 0f else it }
            all += p * tiltPower[k]
            val s = smooth[k]
            smooth[k] = if (fresh) p else if (p > s) RISE * p + (1 - RISE) * s else fallK * p + (1 - fallK) * s
            level[k] = db(smooth[k]) + tilt[k]
            if (level[k] > loudest) loudest = level[k]
            if (fresh) { bandTop[k] = -40f; bandUsual[k] = level[k]; bandSlow[k] = level[k] }
        }
        // the loudest of all lately: up at once, slowly down when the music gets quieter
        top = max(if (loudest > top) loudest else top - TOP_FALL_DB * secs, -48f)
        val part = PARTS[react.coerceIn(0, 2)]
        for (k in 0 until BANDS) {
            val l = level[k]
            // next to the band's own loudest lately, which is taken as at least so near the loudest of all
            bandTop[k] = max(l, bandTop[k] - OWN_FALL_DB * secs)
            val own = max(bandTop[k], top - OWN_BELOW_DB)
            val body = if (l < -70f) 0f else (1f + (l - own) / RANGE_DB).coerceIn(0f, 1f)
            // a beginning: how far above its level of the last moments
            val over = (l - bandUsual[k]).coerceAtLeast(0f)
            bandUsual[k] += (l - bandUsual[k]) * (if (l > bandUsual[k]) upK else downK)
            bandSlow[k] += (max(l, top - 40f) - bandSlow[k]) * slowK
            val begins = (1f - kotlin.math.exp(-pow(over / BEGIN_DB, BEGIN_CURVE))) * min(1f, body / 0.2f)
            out[k] = part[0] * pow(body, LASTING_CURVE) + part[1] * begins
        }
        fresh = false
        // the meter: -48 dB … 0 dB as 0 … 1, the RMS and the peak of each channel
        val m = newMeter
        val n = (counted + before[4]).coerceAtLeast(1.0)
        fun meter(x: Float) = ((x + 48f) / 48f).coerceIn(0f, 1f)
        val topL = max(peakL, before[2].toFloat())
        val topR = max(peakR, before[3].toFloat())
        m[0] = meter(db(((sumL + before[0]) / n).toFloat()))
        m[1] = meter(db(((sumR + before[1]) / n).toFloat()))
        m[2] = meter(db(topL * topL))
        m[3] = meter(db(topR * topR))
        before[0] = sumL; before[1] = sumR; before[2] = peakL.toDouble(); before[3] = peakR.toDouble(); before[4] = counted.toDouble()
        sumL = 0.0; sumR = 0.0; peakL = 0f; peakR = 0f; counted = 0
        shape(newWave)
        // its place in the stream: the middle of the window (its last sample came just now)
        val at = if (startUs == Long.MIN_VALUE) Long.MIN_VALUE else startUs + (framesSince - size / 2) * 1_000_000L / rate
        synchronized(shown) {
            val slot = (written % KEEP).toInt()
            newBands.copyInto(bands[slot])
            bandSlow.copyInto(slows[slot])
            louds[slot] = db(all)
            newMeter.copyInto(meters[slot])
            newWave.copyInto(waves[slot])
            times[slot] = at
            written++
        }
    }

    /**
     * The sound wave for the oscilloscope, about 22 ms of it. It begins where it looks most like the
     * wave shown before – what the trigger of a real oscilloscope is for: a note stands and breathes
     * instead of jumping to another place in every picture.
     */
    private fun shape(wave: FloatArray) {
        val per = max(1, short / WAVE_POINTS)
        val count = min(slices.size, size / per)
        for (p in 0 until count) {
            // the sample of the largest swing in each slice keeps the shape (peaks are not averaged away)
            var v = 0f
            for (i in p * per until (p + 1) * per) if (kotlin.math.abs(window[i]) > kotlin.math.abs(v)) v = window[i]
            slices[p] = v
        }
        var start = 0
        var best = Float.NEGATIVE_INFINITY
        for (from in 0..(count - WAVE_POINTS).coerceAtLeast(0)) {
            var like = 0f
            for (p in 0 until WAVE_POINTS) like += slices[from + p] * lastShape[p]
            if (like > best) { best = like; start = from }
        }
        for (p in 0 until WAVE_POINTS) {
            wave[p] = slices[start + p]
            // the wave it is compared with changes slowly, so that one odd picture does not lead it away
            lastShape[p] = 0.6f * lastShape[p] + 0.4f * wave[p]
        }
    }

    /** The window heard now; -1 when nothing plays. Call inside synchronized(shown). */
    private fun heardNow(aheadUs: Long = 0L): Int {
        val n = written
        if (n == 0L || heardUs == Long.MIN_VALUE) return -1
        val now = SystemClock.uptimeMillis()
        // the output tells its place many times a second while it plays; silence or a place that
        // stands still means paused
        if (now - heardAt > 300 || now - movedAt > 250) return -1
        val nowUs = heardUs + (((now - movedAt) * 1000 + aheadUs) * speed.coerceAtLeast(0.25f)).toLong()
        placeUs = nowUs
        var best = -1
        var bestUs = Long.MIN_VALUE
        val from = max(0L, n - KEEP)
        for (w in from until n) {
            val s = (w % KEEP).toInt()
            val t = times[s]
            if (t != Long.MIN_VALUE && t <= nowUs && t > bestUs) { bestUs = t; best = s }
        }
        // nothing of the place heard now was computed (just after a seek): nothing to show yet
        return if (best < 0 || nowUs - bestUs > 400_000) -1 else best
    }

    /** How loud all the sound is at the place the last [now] told (dB). */
    @Volatile var loud = -120f
        private set

    /**
     * The bands heard now, between two pictures a mix of both (into [into]), and how loud each of them has
     * been over the last seconds (dB, into [slow]); false when there is nothing fresh. The bands go from 0 to
     * about 1, now and then a little higher: whoever draws them fits them to the height.
     */
    fun now(into: FloatArray, slow: FloatArray): Boolean = synchronized(shown) {
        val best = heardNow(AHEAD_US)
        if (best < 0) return false
        val next = (best + 1) % KEEP
        val a = times[best]
        val b = times[next]
        // the next picture is there already when the sound of it was decoded
        val f = if (b > a && b - a < 40_000) ((placeUs - a).toFloat() / (b - a)).coerceIn(0f, 1f) else 0f
        for (k in 0 until BANDS) into[k] = bands[best][k] * (1 - f) + bands[next][k] * f
        slows[best].copyInto(slow)
        loud = louds[best]
        true
    }

    /** The sound wave heard now ([WAVE_POINTS] values -1…1, into [into]); false when nothing plays. */
    fun wave(into: FloatArray): Boolean = synchronized(shown) {
        val best = heardNow(AHEAD_US)
        if (best < 0) return false
        waves[best].copyInto(into)
        true
    }

    /** The channel levels heard now (RMS left, RMS right, peak left, peak right; 0…1); false when nothing plays. */
    fun meter(into: FloatArray): Boolean = synchronized(shown) {
        val best = heardNow(AHEAD_US)
        if (best < 0) return false
        meters[best].copyInto(into)
        true
    }

    /** In-place radix-2 FFT of the first [n] points (half of [size] or a quarter of it). */
    private fun fft(x: FloatArray, y: FloatArray, n: Int) {
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) {
                val tx = x[i]; x[i] = x[j]; x[j] = tx
                val ty = y[i]; y[i] = y[j]; y[j] = ty
            }
        }
        var len = 2
        while (len <= n) {
            val half = len / 2
            val step = size / len
            var i = 0
            while (i < n) {
                var t = 0
                for (a in i until i + half) {
                    val b = a + half
                    val cr = turnRe[t]
                    val ci = turnIm[t]
                    t += step
                    val tr = x[b] * cr - y[b] * ci
                    val ti = x[b] * ci + y[b] * cr
                    x[b] = x[a] - tr; y[b] = y[a] - ti
                    x[a] += tr; y[a] += ti
                }
                i += len
            }
            len = len shl 1
        }
    }
}
