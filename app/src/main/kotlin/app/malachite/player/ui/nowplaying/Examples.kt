package app.malachite.player.ui.nowplaying

import app.malachite.core.library.TrackInfo
import app.malachite.player.ui.theme.rememberCoverScheme
import app.malachite.player.ui.components.FrostLayer
import app.malachite.player.ui.components.rememberFrost
import app.malachite.player.ui.theme.shade
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.malachite.core.i18n.tr
import app.malachite.core.lyrics.LyricLine
import app.malachite.core.lyrics.Lyrics
import app.malachite.player.MalachiteApp
import app.malachite.player.data.SongAhead
import app.malachite.player.ui.components.CoverImage
import app.malachite.player.ui.theme.MalachiteTheme
import app.malachite.player.ui.theme.fontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Live examples for the pages of the settings: made of the parts of the song screen themselves, so that they
// always look as those do.

/** The [Lyrics.source] of the words made up for an example: one line in four is a favourite there. */
internal const val EXAMPLE_WORDS = "example"

/** Four lines, three seconds each, and a rest after them long enough for its note to be seen; and so on. */
private fun exampleWords(): Lyrics {
    val words = listOf(
        tr("Это пример текста для настройки"), tr("Строка, которая поётся, светится ярче"),
        tr("Эта строка отмечена как любимая"), tr("Меняйте настройки — всё видно сразу"),
    )
    return Lyrics((0 until 400).map { i -> LyricLine(i / 4 * 20_000L + i % 4 * 3_000L, null, words[i % 4]) }, synced = true, source = EXAMPLE_WORDS)
}

/**
 * The words of the song playing as they look now; without a song playing, or without words of its own, made-up ones
 * that run by themselves. [small]: as they stand in the visualizer's place.
 */
@Composable
internal fun LyricsExample(small: Boolean = false) {
    val g = MalachiteApp.graph
    val s by g.settings.state.collectAsState()
    val st by g.player.state.collectAsState()
    val t = st.currentPath?.let { g.library.track(it) }
    val saved by SongAhead.revision.collectAsState()
    var own by remember(t?.path) { mutableStateOf<Lyrics?>(null) }
    var read by remember(t?.path) { mutableStateOf(t == null) }
    LaunchedEffect(t?.path, saved) {
        own = t?.let { withContext(Dispatchers.IO) { SongAhead.read(it.path).lyrics } }?.takeIf { it.synced && it.lines.isNotEmpty() }
        read = true
    }
    if (!read) return
    val real = if (st.isPlaying) own else null
    val place = rememberPlayerPositionState()
    val since = remember(real == null) { android.os.SystemClock.uptimeMillis() }
    val made = remember { exampleWords() }
    val song = t ?: remember { TrackInfo("") }
    val at: () -> Long = if (real != null) place.of(song.path) else ({ android.os.SystemClock.uptimeMillis() - since })
    val speed = if (real != null) st.speed else 1f
    if (small) MiniLyrics(song, real ?: made, speed, Modifier.fillMaxSize(), at) {}
    else LyricsLines(song, real ?: made, speed, at, s, remember(s.lyricsFont, s.lyricsFontFile) { fontFamily(s.lyricsFont, s.lyricsFontFile) }, small = {})
}

/** The song screen made small: its colours, letters and shimmer, with buttons and a bar that work. */
@Composable
internal fun SongExample() {
    val g = MalachiteApp.graph
    val s by g.settings.state.collectAsState()
    val st by g.player.state.collectAsState()
    val t = st.currentPath?.let { g.library.track(it) } ?: return
    val fromCover = s.coverColorsInPlayer || s.coverColorsEverywhere
    val colors = app.malachite.player.ui.theme.rememberSettledScheme(rememberCoverScheme(t, s.shade(isSystemInDarkTheme()), fromCover))
        ?: app.malachite.player.ui.theme.rememberMenuScheme(s)
    val place = rememberPlayerPositionState()
    MalachiteTheme(s, colors) {
        Surface(Modifier.fillMaxSize(), color = colors.background, contentColor = colors.onBackground) {
            if (fromCover) FrostLayer(rememberFrost(t), 0.25f, s.animations)
            Column(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CoverImage(t, size = 52.dp, corner = 10.dp)
                    Spacer(Modifier.width(12.dp))
                    SongTitle(t, app.malachite.player.ui.components.rememberSongSwap(st.index), 1, false, true, s.shimmerTitle ?: s.shimmerPlay) {}
                }
                app.malachite.player.ui.theme.FlowAccent(s.shimmerSeek) {
                    SeekBar(t.path, place.of(t.path), st.durationMs, null, true, s.animations) { g.player.seekTo(it) }
                }
                Transport(st.isPlaying, st.shuffle, st.repeatMode, 0.62f, s.shimmerPlay, s.animations)
            }
        }
    }
}
