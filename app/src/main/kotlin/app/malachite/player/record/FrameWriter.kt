package app.malachite.player.record

import android.graphics.Canvas
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import kotlinx.coroutines.CompletableDeferred
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Turns pictures drawn on an ordinary Android canvas into H.264, each with the time it is given.
 *
 * They used to be drawn straight into the encoder and to get their times by counting what came
 * out of it: a picture the encoder had left out under load (they came faster than it took them)
 * moved everything after it earlier – the lyrics ran ahead of the sound, skipped words and lost
 * their pauses. Now a picture goes through a texture into the encoder with its own time on it, and
 * the next one is not drawn before it is taken: none is lost, and if one ever were, the rest would
 * stay in their places.
 */
internal class FrameWriter(
    private val w: Int, private val h: Int, fps: Int, bitRate: Int,
    /** What the encoder makes, as it comes (on a thread of its own): its format, then every encoded picture. */
    private val onFormat: (MediaFormat) -> Unit,
    private val onSample: (ByteBuffer, MediaCodec.BufferInfo) -> Unit,
) {
    /** How many pictures came out of the encoder. */
    @Volatile var encoded = 0
        private set

    private val thread = HandlerThread("malachite-frames").also { it.start() }
    private val gl = Handler(thread.looper)
    private lateinit var encoder: MediaCodec
    private lateinit var input: Surface
    private lateinit var texture: SurfaceTexture
    private lateinit var canvasSurface: Surface
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var window: EGLSurface = EGL14.EGL_NO_SURFACE
    private var program = 0
    private val matrix = FloatArray(16)
    private val info = MediaCodec.BufferInfo()
    /** The picture on its way to the encoder. */
    private var going: CompletableDeferred<Unit>? = null
    @Volatile private var goingUs = 0L

    private val ready = CompletableDeferred<Unit>().also { d ->
        gl.post { runCatching { open(fps, bitRate) }.fold({ d.complete(Unit) }, { d.completeExceptionally(it) }) }
    }

    /** Draws one picture and sends it off; waits first until the one before it has been taken. */
    suspend fun put(us: Long, draw: (Canvas) -> Unit) {
        ready.await()
        going?.await()
        val d = CompletableDeferred<Unit>()
        going = d
        goingUs = us
        val c = canvasSurface.lockHardwareCanvas()
        try { draw(c) } finally { canvasSurface.unlockCanvasAndPost(c) }
    }

    /** The last picture is in; nothing more comes. */
    suspend fun finish() {
        going?.await()
        val d = CompletableDeferred<Unit>()
        gl.post { runCatching { encoder.signalEndOfInputStream(); drain(true) }.fold({ d.complete(Unit) }, { d.completeExceptionally(it) }) }
        d.await()
    }

    fun close() {
        gl.post {
            runCatching { canvasSurface.release(); texture.release() }
            runCatching {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                EGL14.eglDestroySurface(display, window); EGL14.eglDestroyContext(display, context); EGL14.eglTerminate(display)
            }
            runCatching { encoder.stop() }
            runCatching { encoder.release(); input.release() }
            thread.quitSafely()
        }
    }

    private fun open(fps: Int, bitRate: Int) {
        encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        // the plain wish first with everything asked for, then with less: an encoder that does not know a
        // level or a profile refuses the whole format
        var last: Throwable? = null
        for (wish in 0..2) {
            val r = runCatching { encoder.configure(videoFormat(fps, bitRate, wish), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE) }
            if (r.isSuccess) { last = null; break }
            last = r.exceptionOrNull()
            runCatching { encoder.release() }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        }
        last?.let { throw it }
        input = encoder.createInputSurface()
        encoder.start()

        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val v = IntArray(2)
        check(EGL14.eglInitialize(display, v, 0, v, 1)) { "EGL" }
        val attrs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, 0x3142 /* EGL_RECORDABLE_ANDROID */, 1, EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        EGL14.eglChooseConfig(display, attrs, 0, configs, 0, 1, IntArray(1), 0)
        context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        window = EGL14.eglCreateWindowSurface(display, configs[0], input, intArrayOf(EGL14.EGL_NONE), 0)
        check(EGL14.eglMakeCurrent(display, window, window, context)) { "EGL" }

        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, ids[0])
        // one pixel to one pixel: nothing is smoothed between them
        for (p in intArrayOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, p, GLES20.GL_NEAREST)
        for (p in intArrayOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T)) GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, p, GLES20.GL_CLAMP_TO_EDGE)
        program = program(
            "uniform mat4 uTex; attribute vec2 aPos; varying vec2 vUv;" +
                "void main() { gl_Position = vec4(aPos * 2. - 1., 0., 1.); vUv = (uTex * vec4(aPos, 0., 1.)).xy; }",
            "#extension GL_OES_EGL_image_external : require\nprecision highp float; varying vec2 vUv; uniform samplerExternalOES sTex;" +
                "void main() { gl_FragColor = texture2D(sTex, vUv); }",
        )
        texture = SurfaceTexture(ids[0]).apply {
            setDefaultBufferSize(w, h)
            setOnFrameAvailableListener({ took() }, gl)
        }
        canvasSurface = Surface(texture)
    }

    private fun videoFormat(fps: Int, bitRate: Int, wish: Int) = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
        setInteger(MediaFormat.KEY_FRAME_RATE, fps)
        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        // ordinary screen colours, said outright: without it some players showed the video darker
        setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
        setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
        setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
        // frames in their own order (an encoder that reorders them needs their times moved)
        if (Build.VERSION.SDK_INT >= 29) setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
        if (wish == 0) {
            val high = Build.VERSION.SDK_INT >= 29
            setInteger(MediaFormat.KEY_PROFILE, if (high) MediaCodecInfo.CodecProfileLevel.AVCProfileHigh else MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
            // the lowest level that holds this many blocks a second: more players can play it
            val blocks = ((w + 15) / 16) * ((h + 15) / 16) * fps
            setInteger(
                MediaFormat.KEY_LEVEL,
                when {
                    blocks <= 245_760 -> MediaCodecInfo.CodecProfileLevel.AVCLevel41
                    blocks <= 522_240 -> MediaCodecInfo.CodecProfileLevel.AVCLevel42
                    blocks <= 983_040 -> MediaCodecInfo.CodecProfileLevel.AVCLevel51
                    else -> MediaCodecInfo.CodecProfileLevel.AVCLevel52
                },
            )
        }
        // made for a file, not for a call: no frame is skipped to keep up with the clock
        if (wish <= 1) setInteger(MediaFormat.KEY_PRIORITY, 1)
    }

    /** A drawn picture has come: into the encoder with it, its own time on it. */
    private fun took() {
        val d = going
        runCatching {
            texture.updateTexImage()
            texture.getTransformMatrix(matrix)
            GLES20.glViewport(0, 0, w, h)
            GLES20.glUseProgram(program)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uTex"), 1, false, matrix, 0)
            val at = GLES20.glGetAttribLocation(program, "aPos")
            GLES20.glEnableVertexAttribArray(at)
            GLES20.glVertexAttribPointer(at, 2, GLES20.GL_FLOAT, false, 0, CORNERS.also { it.position(0) })
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            EGLExt.eglPresentationTimeANDROID(display, window, goingUs * 1000)
            check(EGL14.eglSwapBuffers(display, window)) { "swap ${EGL14.eglGetError()}" }
            drain(false)
        }.fold({ d?.complete(Unit) }, { d?.completeExceptionally(it) })
    }

    private fun drain(end: Boolean) {
        while (true) {
            val i = encoder.dequeueOutputBuffer(info, if (end) 10_000 else 0)
            when {
                i == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!end) return
                i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> onFormat(encoder.outputFormat)
                i >= 0 -> {
                    val out = encoder.getOutputBuffer(i)
                    if (out != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        onSample(out, info)
                        encoded++
                    }
                    encoder.releaseOutputBuffer(i, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    private companion object {
        val CORNERS: java.nio.FloatBuffer = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)) }

        fun program(vs: String, fs: String): Int {
            fun shader(type: Int, src: String) = GLES20.glCreateShader(type).also { GLES20.glShaderSource(it, src); GLES20.glCompileShader(it) }
            return GLES20.glCreateProgram().also {
                GLES20.glAttachShader(it, shader(GLES20.GL_VERTEX_SHADER, vs))
                GLES20.glAttachShader(it, shader(GLES20.GL_FRAGMENT_SHADER, fs))
                GLES20.glLinkProgram(it)
            }
        }
    }
}
