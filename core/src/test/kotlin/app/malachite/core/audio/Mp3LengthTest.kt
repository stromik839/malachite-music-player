package app.malachite.core.audio

import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The length of MP3 files with half the usual sample rate (it came out twice as long for stereo ones). */
class Mp3LengthTest {
    private fun seconds(name: String): Double {
        val f = File.createTempFile("length", ".mp3")
        try {
            javaClass.getResourceAsStream("/audio/$name")!!.use { i -> f.outputStream().use { i.copyTo(it) } }
            val t = TagIO.read(f)!!
            println("$name ${t.durationMs} ms ${t.sampleRate} Hz ${t.channels} ch ${t.bitrateKbps} kbps")
            return t.durationMs / 1000.0
        } finally {
            f.delete()
        }
    }

    @Test
    fun `three seconds are three seconds at any sample rate`() {
        for (name in listOf("stereo22.mp3", "stereo22vbr.mp3", "mono22.mp3", "stereo11.mp3")) {
            val s = seconds(name)
            assertTrue(abs(s - 3.0) < 0.25, "$name: $s s")
        }
    }

    @Test
    fun `a wrong length kept in the index is read once more, a right one is not`() {
        val root = java.nio.file.Files.createTempDirectory("lengths").toFile()
        try {
            val f = File(root, "A/B/half.mp3").also { it.parentFile.mkdirs() }
            javaClass.getResourceAsStream("/audio/stereo22.mp3")!!.use { i -> f.outputStream().use { i.copyTo(it) } }
            val scanner = app.malachite.core.library.LibraryScanner(root)
            val now = scanner.scan(emptyList()).single()
            // as an older version kept it
            val old = now.copy(durationMs = now.durationMs * 2, lengthChecked = false)
            assertEquals(now, scanner.scan(listOf(old)).single())
            // read right already: taken from the index as it is
            val known = now.copy(title = "kept")
            assertEquals(known, scanner.scan(listOf(known)).single())
        } finally {
            root.deleteRecursively()
        }
    }
}
