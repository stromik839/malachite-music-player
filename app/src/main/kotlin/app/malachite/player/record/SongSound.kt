package app.malachite.player.record

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The song's sound from [fromUs] for [lengthUs], made into AAC for a video: decoded from the file
 * (whatever its format) and encoded again, its times starting at 0.
 *
 * The place is found by counting the samples from the start of the file wherever a jump would only
 * be a guess (an MP3 has no table of its frames: a jump into the middle of one with a changing
 * bitrate landed up to seconds away, and the words of the video ran apart from its sound). What the
 * decoder really gives is believed, not what the file says about itself: the sample rate and the
 * channels of its output are read when they change (an HE-AAC file says half its real rate).
 */
internal class SongSound(file: File, private val fromUs: Long, private val lengthUs: Long, private val fadeInUs: Long = 0, private val fadeOutUs: Long = 0) {
    class Sample(val us: Long, val data: ByteArray)

    val samples = ArrayList<Sample>()
    val format: MediaFormat

    // what the decoder gives
    private var rate = 44_100
    private var channels = 2
    private var float = false
    // what is encoded
    private var outRate = 0
    private var outChannels = 2
    private var resampler: Resampler? = null

    init {
        val ex = MediaExtractor().apply { setDataSource(file.path) }
        val index = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
        val inFormat = ex.getTrackFormat(index)
        val mime = inFormat.getString(MediaFormat.KEY_MIME)!!
        ex.selectTrack(index)
        val counted = mime == MediaFormat.MIMETYPE_AUDIO_MPEG || mime == "audio/mpeg-L2" || mime == "audio/aac-adts"
        // a table of samples: the jump is exact; a moment earlier, so the decoder is warmed up
        if (!counted) ex.seekTo((fromUs - 500_000).coerceAtLeast(0), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        rate = inFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        channels = inFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val dec = MediaCodec.createDecoderByType(mime).apply { configure(inFormat, null, null, 0); start() }
        var enc: MediaCodec? = null
        var encoded: MediaFormat? = null
        try {
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var decodeDone = false
            var encodeDone = false
            var endSent = false
            var frames = -1L // the song's own place (in samples) of the next decoded buffer
            var given = 0L // samples handed to the encoder so far
            val pending = java.util.ArrayDeque<ShortArray>()
            while (!encodeDone) {
                if (!inputDone) {
                    val i = dec.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        val n = ex.readSampleData(dec.getInputBuffer(i)!!, 0)
                        if (n < 0) { dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                        else { dec.queueInputBuffer(i, 0, n, ex.sampleTime.coerceAtLeast(0), 0); ex.advance() }
                    }
                }
                if (!decodeDone) {
                    val o = dec.dequeueOutputBuffer(info, 5_000)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val f = dec.outputFormat
                        rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    } else if (o >= 0) {
                        val b = dec.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN)
                        b.position(info.offset); b.limit(info.offset + info.size)
                        if (frames < 0) frames = if (counted) 0 else info.presentationTimeUs * rate / 1_000_000
                        val pcm = stereo(b)
                        val n = pcm.size / outChannels
                        // what is heard from AAC comes a moment late (the encoder's run-up): the song is
                        // taken that much further on, so its sound falls exactly on the words
                        val from = fromUs * rate / 1_000_000 + AAC_DELAY * rate / encodedRate()
                        val to = from + lengthUs * rate / 1_000_000
                        val a = (from - frames).coerceIn(0, n.toLong()).toInt()
                        val z = (to - frames).coerceIn(0, n.toLong()).toInt()
                        frames += n
                        dec.releaseOutputBuffer(o, false)
                        if (z > a) {
                            if (enc == null) {
                                outRate = encodedRate()
                                if (outRate != rate) resampler = Resampler(rate, outRate, outChannels)
                                enc = encoder()
                            }
                            val part = pcm.copyOfRange(a * outChannels, z * outChannels)
                            val out = resampler?.push(part) ?: part
                            if (out.isNotEmpty()) pending.add(out)
                        }
                        if (frames >= to || info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) decodeDone = true
                    }
                }
                val e = enc
                if (e == null) {
                    if (decodeDone) throw IllegalStateException("no sound in this part of the song")
                    continue
                }
                while (pending.isNotEmpty()) {
                    val i = e.dequeueInputBuffer(0)
                    if (i < 0) break
                    val data = pending.peek()!!
                    val b = e.getInputBuffer(i)!!.order(ByteOrder.LITTLE_ENDIAN)
                    b.clear()
                    val n = minOf(b.remaining() / 2 / outChannels * outChannels, data.size)
                    fade(data, n, given)
                    b.asShortBuffer().put(data, 0, n)
                    e.queueInputBuffer(i, 0, n * 2, given * 1_000_000 / outRate, 0)
                    given += n / outChannels
                    pending.poll()
                    if (n < data.size) pending.addFirst(data.copyOfRange(n, data.size))
                }
                if (decodeDone && pending.isEmpty() && !endSent) {
                    val i = e.dequeueInputBuffer(5_000)
                    if (i >= 0) { e.queueInputBuffer(i, 0, 0, given * 1_000_000 / outRate, MediaCodec.BUFFER_FLAG_END_OF_STREAM); endSent = true }
                }
                while (true) {
                    val o = e.dequeueOutputBuffer(info, 0)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { encoded = e.outputFormat; continue }
                    if (o < 0) break
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        val b = e.getOutputBuffer(o)!!
                        b.position(info.offset); b.limit(info.offset + info.size)
                        // an AAC frame is 1024 samples: their times are counted, never drifting
                        samples += Sample(samples.size * 1024L * 1_000_000 / outRate, ByteArray(info.size).also { b.get(it) })
                    }
                    e.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) { encodeDone = true; break }
                }
            }
        } finally {
            runCatching { dec.stop() }; dec.release()
            enc?.let { runCatching { it.stop() }; it.release() }
            ex.release()
        }
        format = encoded ?: throw IllegalStateException("no audio format")
    }

    private fun encodedRate() = if (rate in RATES) rate else 48_000

    private fun encoder(): MediaCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
        configure(
            MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, outRate, outChannels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                // as much as the format holds at a low rate
                setInteger(MediaFormat.KEY_BIT_RATE, minOf(256_000, outRate * outChannels * 5))
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
            },
            null, null, MediaCodec.CONFIGURE_FLAG_ENCODE,
        )
        start()
    }

    /** The decoder's samples as 16-bit, one or two channels (more are mixed into two). */
    private fun stereo(b: ByteBuffer): ShortArray {
        val c = channels.coerceAtLeast(1)
        outChannels = minOf(c, 2)
        val frames = b.remaining() / (if (float) 4 else 2) / c
        val out = ShortArray(frames * outChannels)
        val shorts = if (float) null else b.asShortBuffer()
        val floats = if (float) b.asFloatBuffer() else null
        val v = FloatArray(c)
        for (f in 0 until frames) {
            for (k in 0 until c) v[k] = shorts?.get()?.toFloat() ?: (floats!!.get() * 32767f)
            if (c <= 2) for (k in 0 until c) out[f * c + k] = clip(v[k])
            else {
                // front left, front right, centre, bass, back left, back right…
                val centre = v[2] * 0.7f
                val l = v[0] + centre + (4 until c step 2).sumOf { v[it].toDouble() }.toFloat() * 0.5f
                val r = v[1] + centre + (5 until c step 2).sumOf { v[it].toDouble() }.toFloat() * 0.5f
                out[f * 2] = clip(l * 0.6f)
                out[f * 2 + 1] = clip(r * 0.6f)
            }
        }
        return out
    }

    /** The sound comes up from silence and goes down into it with the picture. */
    private fun fade(data: ShortArray, n: Int, at: Long) {
        if (fadeInUs <= 0 && fadeOutUs <= 0) return
        for (f in 0 until n / outChannels) {
            val us = (at + f) * 1_000_000 / outRate
            var k = 1f
            if (fadeInUs > 0) k = minOf(k, us.toFloat() / fadeInUs)
            if (fadeOutUs > 0) k = minOf(k, (lengthUs - us).toFloat() / fadeOutUs)
            if (k >= 1f) continue
            for (c in 0 until outChannels) data[f * outChannels + c] = (data[f * outChannels + c] * k.coerceIn(0f, 1f)).toInt().toShort()
        }
    }

    private fun clip(x: Float): Short = x.coerceIn(-32768f, 32767f).toInt().toShort()

    /** Another sample rate for a sound the AAC encoder does not take (88.2, 96, 192 kHz…): a windowed sinc. */
    private class Resampler(from: Int, private val to: Int, private val ch: Int) {
        private val step = from.toDouble() / to
        private val cut = minOf(1.0, 1 / step) * 0.95
        private val half = kotlin.math.ceil(16 * maxOf(1.0, step)).toInt()
        private var kept = ShortArray(half * ch) // silence before the first sample
        private var at = half.toDouble() // the place of the next output sample in [kept] (frames)

        fun push(x: ShortArray): ShortArray {
            val all = kept + x
            val frames = all.size / ch
            val out = ArrayList<Short>((x.size / step).toInt() + 8)
            while (at + half < frames) {
                val mid = at.toInt()
                for (c in 0 until ch) {
                    var sum = 0.0
                    var norm = 0.0
                    for (i in mid - half + 1..mid + half) {
                        if (i < 0) continue
                        val d = i - at
                        val w = if (d == 0.0) cut else kotlin.math.sin(Math.PI * d * cut) / (Math.PI * d)
                        val k = w * (0.5 + 0.5 * kotlin.math.cos(Math.PI * d / half))
                        sum += all[i * ch + c] * k
                        norm += k
                    }
                    out += (sum / norm).coerceIn(-32768.0, 32767.0).toInt().toShort()
                }
                at += step
            }
            val drop = (at.toInt() - half).coerceAtLeast(0)
            kept = all.copyOfRange(drop * ch, all.size)
            at -= drop
            return out.toShortArray()
        }
    }

    private companion object {
        /** The first real sound comes back from AAC after this many samples (measured on videos made here). */
        const val AAC_DELAY = 2048L
        /** The sample rates every AAC encoder of Android takes. */
        val RATES = setOf(8_000, 11_025, 12_000, 16_000, 22_050, 24_000, 32_000, 44_100, 48_000)
    }
}
