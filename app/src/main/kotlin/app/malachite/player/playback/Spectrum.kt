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
 * How a band gets its height (tuned on real songs: a concert recording, folk, pop, hardtekk):
 *  - the energy of the whole band is taken, and higher bands get 3 dB more per octave: music has far
 *    more energy in the bass, and without this only the first bars ever move;
 *  - the bass is measured over a long window (it needs one to tell its notes apart), everything above
 *    it over a window half as long: a drum lasts a few milliseconds, and a long window smears it;
 *  - the sensitivity follows the music: the loudest band sets the top at once, and the top comes down
 *    slowly when the music gets quieter, so a quiet song and a loud one both use the height;
 *  - what is a hit is told by the band's median of the last fifth of a second (a held voice is no
 *    hit), and its strength is measured against the strongest hits of the last seconds. So a strong
 *    beat stands higher than a weak one, and the picture touches the top only at the strongest: the
 *    parts add up to little more than one. Before, they added up to one and a half, and the highest
 *    bar stood cut off at the top three quarters of the time, whatever the music did.
 *
 * [react] says how much of a band's height is the sound itself and how much the hits.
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

    /** How much room is left above the loudest band, and how many dB the height spans. */
    private const val HEADROOM_DB = 5.5f
    private const val RANGE_DB = 33f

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

    /** How many past levels of a band the "is this a hit" median looks at (about a quarter of a second). */
    private const val HISTORY = 20
    // Found by trying on 15 songs of different kinds (30 pieces): the height moves most with the beats
    // and flickers least. A band's level goes up by [RISE] at once and down in about [SMOOTH_S].
    private const val RISE = 0.7f
    private const val SMOOTH_S = 0.035f
    /** The top of the picture comes down this quickly when the music gets quieter (dB a second). */
    private const val TOP_FALL_DB = 2f
    /** A hit is this much above the median; the strongest hit is forgotten this quickly, and never counts less than this. */
    private const val HIT_FROM_DB = 1.5f
    private const val HIT_FALL_DB = 0.7f
    private const val HIT_LEAST_DB = 7f
    /**
     * For each [react]: the shares of the sound, of the band's hit and of the bass drum; the curve of the sound and
     * of the whole; how much a band's hit counts for less when the drum is silent (then everything moves with the beat).
     */
    private val PARTS = arrayOf(
        floatArrayOf(1.12f, 0.20f, 0.00f, 1.80f, 0.80f, 0.0f),
        floatArrayOf(0.60f, 0.36f, 0.28f, 1.20f, 0.79f, 0.5f),
        floatArrayOf(0.35f, 0.60f, 0.45f, 1.00f, 0.79f, 0.7f),
    )
    /** The bands of the bass (about 40–150 Hz): their hits kick all the bars. */
    private const val BASS_BANDS = 8
    private val history = Array(BANDS) { FloatArray(HISTORY) }
    private var historyAt = 0
    private var historyCount = 0
    private val sorting = FloatArray(HISTORY)
    // each band's own range: its loudest and its quietest of the last seconds (dB)
    private val bandTop = FloatArray(BANDS) { -40f }
    private val bandFloor = FloatArray(BANDS) { -80f }
    /** The strongest hit of each band in the last seconds (dB): slowly forgotten. */
    private val bandHit = FloatArray(BANDS)
    private var strongestKick = 0f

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
    private val raw = FloatArray(BANDS)
    private val whole = FloatArray(BANDS)
    private val body = FloatArray(BANDS)
    private val hit = FloatArray(BANDS)
    private val slices = FloatArray(256)
    private val lastShape = FloatArray(WAVE_POINTS)

    /**
     * Guards what is shown (the arrays below) for the moment of copying only. The measuring itself is
     * done outside of it: the screen used to wait for the sound's thread, up to 20 ms at a time.
     */
    private val shown = Any()
    private val newBands = FloatArray(BANDS)
    private val newTosses = FloatArray(BANDS)
    private val newMeter = FloatArray(4)
    private val newWave = FloatArray(WAVE_POINTS)

    // the computed windows: their place in the stream (µs, the middle of the window), bands,
    // channel levels and the shape of the sound wave
    private val times = LongArray(KEEP)
    private val bands = Array(KEEP) { FloatArray(BANDS) }
    /** Per window: how much higher than [bands] the hits of this moment throw each band. */
    private val tosses = Array(KEEP) { FloatArray(BANDS) }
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
            historyCount = 0
            historyAt = 0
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

    private fun compute() {
        prepare()
        measure()
        val out = newBands
        val toss = newTosses
        val secs = hop.toFloat() / rate
        val fallK = 1f - kotlin.math.exp(-secs / SMOOTH_S)
        var loudest = -120f
        for (k in 0 until BANDS) {
            val p = power[k]
            val s = smooth[k]
            smooth[k] = if (fresh) p else if (p > s) RISE * p + (1 - RISE) * s else fallK * p + (1 - fallK) * s
            level[k] = db(smooth[k]) + tilt[k]
            // the level of this very window, not smoothed: a hit is sharp
            raw[k] = db(p) + tilt[k]
            if (level[k] > loudest) loudest = level[k]
        }
        // the top follows the loudest band up at once and comes down slowly
        top = max(if (loudest > top) loudest else top - TOP_FALL_DB * secs, -45f)
        val floor = top + HEADROOM_DB - RANGE_DB
        var kick = 0f
        for (k in 0 until BANDS) {
            // the band's own range: up at once, down slowly; never narrower than 15 dB
            bandTop[k] = if (fresh || level[k] > bandTop[k]) level[k] else bandTop[k] - 4f * secs
            bandFloor[k] = if (fresh || level[k] < bandFloor[k]) level[k] else bandFloor[k] + 3f * secs
            if (bandTop[k] - bandFloor[k] < 15f) bandFloor[k] = bandTop[k] - 15f
            val w = ((level[k] - floor) / RANGE_DB).coerceIn(0f, 1f)
            // a band far below the loudest is not blown up to the full height by its own range
            val own = ((level[k] - bandFloor[k]) / (bandTop[k] - bandFloor[k])).coerceIn(0f, 1f) * (w / 0.25f).coerceIn(0f, 1f)
            whole[k] = w
            body[k] = 0.5f * w + 0.5f * own
            // a hit: louder than the band's median of the last moments, next to its strongest hits lately
            var rise = 0f
            if (historyCount >= 4) {
                val n = min(historyCount, HISTORY)
                for (i in 0 until n) sorting[i] = history[k][i]
                java.util.Arrays.sort(sorting, 0, n)
                rise = (raw[k] - sorting[n / 2] - HIT_FROM_DB).coerceAtLeast(0f) * (w / 0.15f).coerceIn(0f, 1f)
            }
            bandHit[k] = max(max(rise, bandHit[k] - HIT_FALL_DB * secs), HIT_LEAST_DB)
            hit[k] = rise / bandHit[k]
            history[k][historyAt] = raw[k]
            if (k < BASS_BANDS) kick += hit[k] * hit[k]
        }
        historyAt = (historyAt + 1) % HISTORY
        historyCount++
        // the common push of a bass drum, next to the strongest one lately
        kick = kotlin.math.sqrt(kick / BASS_BANDS)
        strongestKick = max(max(kick, strongestKick - 0.04f * secs), 0.35f)
        kick /= strongestKick
        val part = PARTS[react.coerceIn(0, 2)]
        for (k in 0 until BANDS) {
            val sound = if (react == 0) whole[k] else body[k]
            val lasting = part[0] * Math.pow(sound.toDouble(), part[3].toDouble()).toFloat()
            val sum = lasting + part[1] * hit[k] * (1f - part[5] + part[5] * kick) + part[2] * kick * (0.35f + 0.65f * body[k])
            fun curve(x: Float) = if (level[k] < -70f) 0f else Math.pow(x.coerceIn(0f, 1f).toDouble(), part[4].toDouble()).toFloat().let { if (it.isNaN()) 0f else it }
            // what lasts, and what the hits add to it for a moment (broken samples must not turn into NaN bars)
            out[k] = curve(lasting)
            toss[k] = curve(sum) - out[k]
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
            newTosses.copyInto(tosses[slot])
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

    /**
     * The bands heard now, between two pictures a mix of both: what lasts of the sound (into [into]) and
     * how much higher the hits of this moment throw each band (into [thrown]); false when there is nothing fresh.
     */
    fun now(into: FloatArray, thrown: FloatArray): Boolean = synchronized(shown) {
        val best = heardNow(AHEAD_US)
        if (best < 0) return false
        val next = (best + 1) % KEEP
        val a = times[best]
        val b = times[next]
        // the next picture is there already when the sound of it was decoded
        val f = if (b > a && b - a < 40_000) ((placeUs - a).toFloat() / (b - a)).coerceIn(0f, 1f) else 0f
        for (k in 0 until BANDS) {
            into[k] = bands[best][k] * (1 - f) + bands[next][k] * f
            // the hit itself is not blurred between two pictures: the stronger of the two
            thrown[k] = if (f > 0f) max(tosses[best][k], tosses[next][k] * f) else tosses[best][k]
        }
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
