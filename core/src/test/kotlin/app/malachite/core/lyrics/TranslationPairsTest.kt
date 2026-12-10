package app.malachite.core.lyrics

import app.malachite.core.net.QueryVariants
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** Found texts with a translation under every line, and texts fitted to sped-up versions. */
class TranslationPairsTest {

    private fun synced(vararg lines: Pair<Long, String>) =
        Lyrics(lines.map { (t, text) -> LyricLine(t, null, text) }, synced = true, source = "LRCLIB")

    private val pairs = synced(
        1_000L to "Над крышами тихо гаснет свет",
        1_000L to "Above the roofs the light goes out",
        5_000L to "И город спит, и сна в нём нет",
        5_000L to "And the city sleeps without a dream",
        9_000L to "Шаги по лужам до утра",
        9_001L to "Steps through the puddles until dawn",
    )

    @Test
    fun `the line in the song's alphabet stays, the translation goes`() {
        val out = LyricsScript.withoutTranslations(pairs, "Огни", "Кто-то")
        assertEquals(
            listOf("Над крышами тихо гаснет свет", "И город спит, и сна в нём нет", "Шаги по лужам до утра"),
            out.lines.map { it.text },
        )
        assertEquals(listOf(1_000L, 5_000L, 9_000L), out.lines.map { it.startMs })
    }

    @Test
    fun `the song's alphabet wins even when the translation comes first`() {
        val swapped = synced(
            2_000L to "Stars are falling on the snow",
            2_000L to "Звёзды падают на снег",
            6_000L to "Nobody knows where they go",
            6_000L to "Никто не знает, где их нет",
        )
        assertEquals(
            listOf("Звёзды падают на снег", "Никто не знает, где их нет"),
            LyricsScript.withoutTranslations(swapped, "Звёзды", "").lines.map { it.text },
        )
    }

    @Test
    fun `a name in both alphabets keeps the first line of every moment`() {
        val out = LyricsScript.withoutTranslations(pairs, "Огни / Ogni", "Somebody")
        assertEquals(3, out.lines.size)
        assertEquals("Над крышами тихо гаснет свет", out.lines.first().text)
    }

    @Test
    fun `lines without a pair tell the alphabet when the name does not`() {
        val mixed = synced(
            500L to "Окна гаснут одно за другим",
            3_000L to "Мы молчим, и молчание с ним",
            6_000L to "Ветер носит обрывки газет",
            9_000L to "Rain is falling on the street",
            9_000L to "Дождь стучит по мостовой",
        )
        assertEquals(
            listOf("Окна гаснут одно за другим", "Мы молчим, и молчание с ним", "Ветер носит обрывки газет", "Дождь стучит по мостовой"),
            LyricsScript.withoutTranslations(mixed, "Okna", "Somebody").lines.map { it.text },
        )
    }

    @Test
    fun `two voices at one moment now and then are kept`() {
        val duet = synced(
            1_000L to "I walk alone tonight",
            4_000L to "Under the neon light",
            8_000L to "Hold on",
            8_000L to "Don't let go",
            12_000L to "We will be fine",
            16_000L to "Until the end of time",
        )
        assertSame(duet, LyricsScript.withoutTranslations(duet, "Neon", "Someone"))
    }

    @Test
    fun `a translation in the same alphabet under every line keeps the first one`() {
        val spanish = synced(
            1_000L to "Camino solo por la noche",
            1_000L to "I walk alone through the night",
            5_000L to "Bajo la luz de la ciudad",
            5_000L to "Under the light of the city",
            9_000L to "No me sueltes",
            9_000L to "Don't let me go",
        )
        assertEquals(
            listOf("Camino solo por la noche", "Bajo la luz de la ciudad", "No me sueltes"),
            LyricsScript.withoutTranslations(spanish, "Noche", "Alguien").lines.map { it.text },
        )
    }

    @Test
    fun `lyrics without shared moments are left as they are`() {
        val plain = synced(1_000L to "Один", 2_000L to "Два", 3_000L to "Три")
        assertSame(plain, LyricsScript.withoutTranslations(plain, "Счёт", ""))
    }

    @Test
    fun `a text saved from a service is known by its source`() {
        assertEquals(true, LyricsScript.fromService("LRCLIB"))
        assertEquals(true, LyricsScript.fromService("NetEase, выбран вручную"))
        assertEquals(true, LyricsScript.fromService("LRCLIB, chosen by hand"))
        assertEquals(false, LyricsScript.fromService("синхронизировано вручную"))
        assertEquals(false, LyricsScript.fromService(null))
    }

    @Test
    fun `the title tells a sped-up or slowed version`() {
        assertEquals(1, QueryVariants.tempoChange("Give Me Your Love - Reech ( Speed Up )"))
        assertEquals(1, QueryVariants.tempoChange("fakemink - Night, Blooming Jasmine . [SPED UP]"))
        assertEquals(1, QueryVariants.tempoChange("Rockefeller Street (Nightcore)"))
        assertEquals(1, QueryVariants.tempoChange("Song spedup"))
        assertEquals(-1, QueryVariants.tempoChange("NIGHT BLOOMING JASMINE HARDTEKK - SLOWED"))
        assertEquals(-1, QueryVariants.tempoChange("Song (slowed + reverb)"))
        assertEquals(0, QueryVariants.tempoChange("Speedway"))
        assertEquals(0, QueryVariants.tempoChange("Звёзды"))
    }

    @Test
    fun `a sped-up version gets the text's times divided by its tempo`() {
        assertEquals(1.25, LyricsFinder.tempoRate(1, 160.0, 200.0), 1e-9)
        assertEquals(0.8, LyricsFinder.tempoRate(-1, 250.0, 200.0), 1e-9)
        // not marked in the title, or the lengths do not agree with the mark: left alone
        assertEquals(1.0, LyricsFinder.tempoRate(0, 160.0, 200.0))
        assertEquals(1.0, LyricsFinder.tempoRate(1, 200.0, 201.0))
        assertEquals(1.0, LyricsFinder.tempoRate(1, 100.0, 200.0))
        assertEquals(1.0, LyricsFinder.tempoRate(-1, 160.0, 200.0))

        val fitted = synced(10_000L to "Первая", 100_000L to "Вторая").scaled(1.25)
        assertEquals(listOf(8_000L, 80_000L), fitted.lines.map { it.startMs })
    }

    @Test
    fun `a sped-up song finds its text with the lines on time`() {
        // the services answer from here: LRCLIB's search knows the song at its own length (200 s)
        val client = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url.toString()
            val body = if (url.startsWith(LyricsFinder.LRCLIB + "search")) {
                """[{"trackName":"Night Garden","artistName":"Somebody","albumName":"","duration":200,
                    "syncedLyrics":"[00:10.00]The first line\n[01:40.00]The second line","plainLyrics":"The first line\nThe second line"}]"""
            } else null
            okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(if (body != null) 200 else 404).message(if (body != null) "OK" else "Not Found")
                .body((body ?: "").toResponseBody(null))
                .build()
        }.build()
        val http = app.malachite.core.net.Http(client = client)
        val found = LyricsFinder(http).search("Night Garden (sped up)", "Somebody", durationMs = 160_000)
        val best = found.first { it.synced }
        assertEquals(1.25, best.rate, 1e-9)
        assertEquals(listOf(8_000L, 80_000L), best.lyrics.lines.map { it.startMs })
        // as sure as a length that agrees within a few seconds: put on the song by itself
        assertEquals(best, LyricsFinder.pick(found))
    }
}
