package app.malachite.player.ui.nowplaying

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import app.malachite.player.data.SongAhead
import app.malachite.player.ui.components.AlertDialog
import app.malachite.player.ui.components.Swap
import app.malachite.player.ui.components.rememberOwn
import app.malachite.player.ui.components.rememberSongSwap
import app.malachite.player.ui.components.gliding
import app.malachite.player.ui.components.Swapping
import app.malachite.player.ui.components.PlayPauseIcon
import app.malachite.player.ui.components.LocalMotion
import app.malachite.player.ui.components.Heart
import androidx.compose.animation.togetherWith
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.offset
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.progressSemantics
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import app.malachite.core.i18n.tr
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import app.malachite.player.ui.components.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import app.malachite.core.library.TrackInfo
import app.malachite.core.text.TextFold
import app.malachite.player.MalachiteApp
import app.malachite.player.playback.PlayerUiState
import app.malachite.player.ui.DialogRequest
import app.malachite.player.ui.LocalNavigator
import app.malachite.player.ui.theme.flowing
import app.malachite.player.ui.Screen
import app.malachite.player.ui.components.formatTime
import app.malachite.player.ui.theme.MalachiteTheme
import app.malachite.player.ui.theme.rememberCoverScheme
import app.malachite.player.ui.theme.rememberGlidingColor
import app.malachite.player.ui.components.FrostLayer
import app.malachite.player.ui.components.rememberFrost
import app.malachite.player.ui.components.rememberCoverState
import app.malachite.player.ui.theme.shade

/**
 * Where the player is: in which song, and how far in it. It changes every frame, so it is read only while
 * drawing or in derived states – what reads it is drawn again, not the whole screen composed.
 */
@androidx.compose.runtime.Stable
class PlayerPosition internal constructor(path: String?, ms: Long) {
    var path by mutableStateOf(path)
        internal set
    var ms by mutableLongStateOf(ms)
        internal set
}

/**
 * The place in the song [path]; once the player is in another one, the place this one was left at. So the words
 * of a song that is just leaving the screen stay where they were, and those of a new one stand at its start
 * until the player is there.
 */
@Composable
fun PlayerPosition.of(path: String): () -> Long = remember(this, path) {
    val last = longArrayOf(0L)
    val place = { if (this.path == path) ms.also { last[0] = it } else last[0] }
    place
}

/** The place of the player, renewed every frame while visible (smooth lyrics and slider). */
@Composable
fun rememberPlayerPositionState(): PlayerPosition {
    val g = MalachiteApp.graph
    val pos = remember { g.player.state.value.currentPath.let { PlayerPosition(it, g.player.positionIn(it) ?: 0L) } }
    LaunchedEffect(Unit) {
        // The player's position comes in steps (the sound is handed over in chunks): read as it is,
        // the colouring of a line now stood still, now jumped a letter or two. Between the steps the
        // position runs on by the clock and is drawn gently to the real one; a seek or a pause is
        // taken at once.
        var shown = pos.ms.toDouble()
        var lastT = -1L
        fun playing() = app.malachite.player.playback.PlaybackService.instance?.player?.isPlaying ?: (g.player.stand != null && g.player.state.value.isPlaying)
        while (true) {
            withFrameMillis { frame ->
                // the song does not wait for a busy screen: the phone's own time
                val t = frame + app.malachite.player.ui.SteadyClock.lostMs
                val path = g.player.state.value.currentPath
                val raw = g.player.positionIn(path)
                when {
                    // the player comes to a new song a moment later than the screen: it stands at its start …
                    path != pos.path -> shown = (raw ?: 0L).toDouble()
                    // … or it is in the next one already: this one stays where it was
                    raw == null -> {}
                    !playing() || lastT < 0 -> shown = raw.toDouble()
                    else -> {
                        val speed = app.malachite.player.playback.PlaybackService.instance?.player?.playbackParameters?.speed ?: 1f
                        shown += (t - lastT) * speed
                        val off = raw - shown
                        shown = if (kotlin.math.abs(off) > 120) raw.toDouble() else shown + off * 0.12
                    }
                }
                lastT = t
                pos.path = path
                pos.ms = shown.toLong()
            }
            // paused: nothing moves, so no frame is asked for on every refresh of the screen –
            // a look five times a second is enough to notice a seek or the play button (another song is seen at once)
            if (!playing()) {
                kotlinx.coroutines.withTimeoutOrNull(200) { g.player.state.first { it.currentPath != pos.path || playing() } }
                lastT = -1L
            }
        }
    }
    return pos
}

@Composable
fun rememberPlayerPosition(): Long = rememberPlayerPositionState().ms

@Composable
fun NowPlayingScreen() {
    val g = MalachiteApp.graph
    val settings by g.settings.state.collectAsState()
    val st by g.player.state.collectAsState()
    val t = st.currentPath?.let { g.library.track(it) } ?: return
    val dark = isSystemInDarkTheme()
    // the colours were worked out ahead (CoverPrefetch), never here while the screen slides in:
    // that work, the cover read only now and the blur together held the opening up for a fifth of
    // a second, and the screen showed "no cover" in the settings' colours in the meantime
    val menu = app.malachite.player.ui.theme.rememberMenuScheme(settings)
    val colors = app.malachite.player.ui.theme.rememberSettledScheme(
        rememberCoverScheme(t, settings.shade(dark), settings.coverColorsInPlayer || settings.coverColorsEverywhere),
    ) ?: menu
    // what all songs have in common: the letters and the sizes. The colours every part takes for itself (see [Part])
    MalachiteTheme(settings, remember(menu) { colors }) {
        // the background glides to the next song's colour while drawing; nothing is composed again
        val background = rememberGlidingColor(colors.background, settings.animations)
        // Surface: text and icons take the readable colour of this (cover) theme, never default black.
        androidx.compose.material3.Surface(
            Modifier.fillMaxSize().drawBehind { drawRect(background.value) },
            color = androidx.compose.ui.graphics.Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
        ) {
        Box(Modifier.fillMaxSize().clickable(enabled = false) {}) {
            if (settings.coverColorsInPlayer || settings.coverColorsEverywhere) FrostLayer(rememberFrost(t), 0.25f, settings.animations)
            NowPlayingContent(remember(t, colors) { SongLook(t, colors) }, st)
        }
        }
    }
}

/** A song as the screen shows it: with the colours of its cover. */
@androidx.compose.runtime.Immutable
private class SongLook(val track: TrackInfo, val colors: androidx.compose.material3.ColorScheme)

/**
 * A part of the song screen: [content] shows [value] in the colours of [look]. It goes on to the next song [after]
 * frames later than that comes. Composed all in one frame, the parts held the screen for eight frames of a phone at
 * every change of songs – just when everything should set off. What changes within a song is shown at once.
 */
@Composable
private fun <T> Part(look: SongLook, value: T, after: Int, animate: Boolean, content: @Composable (T) -> Unit) {
    // (not states: the composition itself puts here what it shows)
    val shown = remember { arrayOf<Any?>(look, value) }
    var turn by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    @Suppress("UNUSED_EXPRESSION") turn
    if (after == 0 || shown[0] === look) { shown[0] = look; shown[1] = value }
    LaunchedEffect(look) {
        if (shown[0] === look) return@LaunchedEffect
        repeat(after) { androidx.compose.runtime.withFrameNanos { } }
        shown[0] = look
        turn++
    }
    @Suppress("UNCHECKED_CAST")
    app.malachite.player.ui.theme.PartTheme((shown[0] as SongLook).colors, animate) { content(shown[1] as T) }
}

@Composable
private fun NowPlayingContent(look: SongLook, st: PlayerUiState) {
    val t = look.track
    val g = MalachiteApp.graph
    val nav = LocalNavigator.current
    var showLyrics by remember { mutableStateOf(false) }
    var speedSheet by remember { mutableStateOf(false) }
    var queueSheet by remember { mutableStateOf(false) }
    var sleepDialog by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var recordDialog by remember { mutableStateOf(false) }
    val pos = rememberPlayerPositionState()
    val here = pos.of(t.path)
    // which way the next song comes from: the name, the album and the words all go that way
    val swap = rememberSongSwap(st.index)
    /** Not null while a song from the online section is playing (it is not a file of the library). */
    val online = g.library.onlineItem(t.path)

    // The parts of the screen; how they are placed depends on the shape of the window.
    // placing the line by the grid shows the lyrics; leaving the player ends it
    LaunchedEffect(LyricsGuide.adjusting) { if (LyricsGuide.adjusting) showLyrics = true }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { LyricsGuide.adjusting = false; LyricsGuide.videoLook = false } }

    // Each part is a function of its own with only what it shows: the player tells of itself five to eight times at
    // every change of songs (loading, playing, the length), and each time the whole screen was put together anew.
    val openMenu = { menu = true }
    val settings by g.settings.state.collectAsState()
    val header: @Composable () -> Unit = { Part(look, t, 1, settings.animations) { song -> PlayerHeader(song, swap, openMenu) } }
    // The visualizer under the cover (with the lyrics the screen is theirs). Its place is kept
    // while the music is paused too, so the cover does not jump when it starts; the bars fade.
    val barsShown by androidx.compose.animation.core.animateFloatAsState(
        if (st.isPlaying) 1f else 0f,
        androidx.compose.animation.core.tween(settings.visualizerFadeMs.coerceIn(0, 5000), easing = androidx.compose.animation.core.FastOutSlowInEasing),
        label = "bars",
    )
    // what stands under the cover: the look chosen or, for a song without timed lyrics, the one chosen instead of its lines
    val words = if (settings.visualizer && settings.visualizerStyle == app.malachite.player.data.VisualizerStyle.LYRICS) rememberSyncedLyrics(t) else null
    val style = rememberVisualizerStyle(settings, words)
    // the rays around the cover itself: drawn behind the (round) cover, nothing under it
    val ring = settings.visualizer && style == app.malachite.player.data.VisualizerStyle.RING
    // the round one under the cover takes all the room the cover leaves, between it and the title
    val circle = settings.visualizer && style == app.malachite.player.data.VisualizerStyle.CIRCLE
    val underNow = UnderCover(style, t, words?.value?.takeIf { style == app.malachite.player.data.VisualizerStyle.LYRICS })
    // what stood under the cover last: it fades away there while the rays come out around the cover
    val kept = remember { arrayOf(underNow) }
    val underLast = if (ring) kept[0] else underNow.also { kept[0] = it }
    val visualizer: @Composable (Modifier, UnderCover, Gap?) -> Unit = { place, live, gap -> Part(look, live, 2, settings.animations) { now -> app.malachite.player.ui.theme.FlowAccent(settings.shimmerVisualizer, glides = true) {
        // Its place is always there: it used to be gone until the next song's words were read, and the
        // cover jumped down and up again at every change of songs. Lines and pictures come and go softly in it.
        app.malachite.player.ui.components.Instead(
            now, place, key = { it.key }, keeps = true,
            // (a picture has its style for a key, words have their song)
            move = { from, to -> underCover(swap, from !is app.malachite.player.data.VisualizerStyle, to !is app.malachite.player.data.VisualizerStyle) },
        ) { shown ->
            if (shown.style == app.malachite.player.data.VisualizerStyle.LYRICS) {
                // the lines of the song before stay where they were while they go
                shown.lyrics?.let { l -> MiniLyrics(shown.track, l, st.speed, Modifier.fillMaxSize().flowing(), pos.of(shown.track.path)) { showLyrics = true } }
                    ?: Spacer(Modifier.fillMaxSize())
            } else Visualizer(
                shown.style,
                settings.visualizerOrder,
                // the words stand in the middle of all the room under the cover, a picture on the floor of its own place
                (if (gap != null) Modifier.standingIn(gap).padding(top = if (shown.style == app.malachite.player.data.VisualizerStyle.CIRCLE) 4.dp else 8.dp, bottom = if (shown.style == app.malachite.player.data.VisualizerStyle.CIRCLE) 4.dp else 0.dp) else Modifier).fillMaxSize(),
                low = MaterialTheme.colorScheme.primary,
                high = MaterialTheme.colorScheme.tertiary,
                tip = androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onSurface, 0.7f),
                alpha = { barsShown },
                react = settings.visualizerReact,
                sensitivity = settings.visualizerSensitivity,
                fall = settings.visualizerFall,
                flare = settings.visualizerFlare,
                flareStrength = settings.visualizerFlareStrength,
                flareLook = FlareLook(
                    settings.visualizerFlareColor, settings.visualizerFlareScale, settings.visualizerFlareShake, settings.visualizerFlareGlow,
                    settings.shimmerVisualizer == app.malachite.player.data.ShimmerMode.HARMONY || settings.shimmerVisualizer == app.malachite.player.data.ShimmerMode.RAINBOW,
                    rarity = settings.visualizerFlareRarity, fade = settings.visualizerFlareFade,
                    shakeAmount = settings.visualizerShakeAmount, shakeSpeed = settings.visualizerShakeSpeed, glowAmount = settings.visualizerGlowAmount,
                ),
            )
        }
    } } }
    // the cover, square or with the rays around it
    val cover: @Composable () -> Unit = {
        androidx.compose.animation.Crossfade(ring, Modifier.fillMaxSize(), if (settings.animations) tween(260) else androidx.compose.animation.core.snap(), label = "ring") { rays ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (rays) {
                    if (ring) visualizer(Modifier.fillMaxSize(), underNow, null)
                    Box(Modifier.fillMaxSize(RING_COVER), contentAlignment = Alignment.Center) { Part(look, t, 0, settings.animations) { CoverArea(it, round = true) { showLyrics = true } } }
                } else Part(look, t, 0, settings.animations) { CoverArea(it) { showLyrics = true } }
            }
        }
    }
    // the lyrics in the place of [other] (the cover, with what stands under it or without)
    val lyricsOr: @Composable (@Composable () -> Unit) -> Unit = { other ->
        androidx.compose.animation.AnimatedContent(
            showLyrics,
            transitionSpec = {
                if (!settings.animations) androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                else (androidx.compose.animation.fadeIn(tween(260)) + androidx.compose.animation.scaleIn(tween(260), initialScale = 0.96f)) togetherWith
                    (androidx.compose.animation.fadeOut(tween(180)) + androidx.compose.animation.scaleOut(tween(180), targetScale = 0.96f))
            },
            label = "coverLyrics",
        ) { lyricsNow ->
            // a tap on an empty place goes back to the cover, as a tap on the cover opens the lyrics
            if (lyricsNow) Box(
                Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { if (!LyricsGuide.adjusting) showLyrics = false } },
                contentAlignment = Alignment.Center,
            ) {
                // one song's words go as the next one's come; while they go they stay where they were
                Part(look, t, 2, settings.animations) { now ->
                    Swapping(now, Modifier.fillMaxSize(), swap, Alignment.Center, key = { it.path }, resize = false, keeps = true) { song ->
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LyricsPanel(song, st.speed, onEmpty = { showLyrics = false }, pos = pos.of(song.path)) }
                    }
                }
            }
            else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { other() }
        }
    }
    // the lines of the song made bigger get the room for two rows of them
    val visualizerHeight = if (style != app.malachite.player.data.VisualizerStyle.LYRICS) settings.visualizerHeightDp.coerceIn(48, 200).dp
        else with(androidx.compose.ui.platform.LocalDensity.current) { maxOf(settings.visualizerHeightDp.coerceIn(48, 320).dp, (smallLyricsSize(settings) * settings.lyricsFont.size * 2.6f).sp.toDp() + 34.dp) }
    // the artist's name and the heart flow with the buttons below (they stood in one colour among them)
    val title: @Composable (Int, Boolean, Boolean) -> Unit = { lines, dots, heart -> Part(look, t, 1, settings.animations) { song ->
        SongTitle(song, swap, lines, dots, heart, settings.shimmerTitle ?: settings.shimmerPlay, openMenu)
    } }
    // the best moment: marked by the user, or the chorus found in the synced lyrics. Kept for each
    // song apart: the previous song's chorus used to stay on the new song's bar until the new one was found
    val marked by rememberOwn(t.path) { it.bestMomentMs }
    val timing by rememberOwn(t.path) { LyricsTiming(it) }
    val chorus = remember(t.path) { BestFound().also { b -> if (online == null) SongAhead.ready(t.path)?.let { b.at = it.chorus; b.known = true } } }
    val saved by SongAhead.revision.collectAsState()
    LaunchedEffect(t.path, timing, saved) {
        chorus.at = if (online != null) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { SongAhead.read(t.path).chorus }
        chorus.known = true
    }
    val seek: @Composable () -> Unit = { Part(look, Unit, 0, settings.animations) {
        app.malachite.player.ui.theme.FlowAccent(settings.shimmerSeek) {
            SeekBar(t.path, here, st.durationMs, marked ?: chorus.at, marked != null || chorus.known, settings.animations) { g.player.seekTo(it) }
        }
    } }
    // [k]: how big its buttons are drawn (a narrow window has no room for five big ones)
    val transport: @Composable (Float) -> Unit = { k -> Part(look, Unit, 3, settings.animations) {
        Transport(st.isPlaying, st.shuffle, st.repeatMode, k, settings.shimmerPlay, settings.animations)
    } }
    val bottom: @Composable () -> Unit = { Part(look, Unit, 4, settings.animations) {
        LowerButtons(
            st.speed, st.pitchSemitones, showLyrics, st.sleepAtMs > 0 || st.sleepAfterTrack, settings.shimmerPlay, settings.animations,
            { speedSheet = true }, { showLyrics = !showLyrics }, { sleepDialog = true }, { queueSheet = true },
        )
    } }

    // the same sheet of tiles as the menu of a song in a list (it was a long drop-down list)
    if (menu || recordDialog) Part(look, Unit, 0, settings.animations) { app.malachite.player.ui.components.ActionSheet(
        menu, { menu = false }, t.displayTitle,
        listOf(t.displayArtist, t.album).filter { it.isNotBlank() }.joinToString(" • "),
        leading = { app.malachite.player.ui.components.CoverImage(t, size = 44.dp) },
    ) { nowPlayingActions(nav, t, online, { pos.ms }, { recordDialog = true }) { sleepDialog = true } }
    if (recordDialog) RecordDialog(t, { pos.ms }, { recordDialog = false }) { showLyrics = true }
    }

    // the cover with what stands under it, in the room there is
    val picture: @Composable (androidx.compose.ui.unit.Dp) -> Unit = { below ->
        CoverOver(
            { width, height ->
                when {
                    !settings.visualizer || ring -> 0.dp
                    // The cover as big as before, at the top of its place; the circle gets all the rest (at
                    // least its set height) and stands in the middle of it, between the cover and the title.
                    circle -> height - minOf(width, maxOf(height - settings.visualizerHeightDp.coerceIn(48, 200).dp - 16.dp, height * 0.5f))
                    // in a low place (a phone on its side) the cover keeps the larger part of it
                    else -> minOf(visualizerHeight, height * 0.36f)
                }
            },
            settings.animations, below, cover,
        ) { gap -> SoftPlace(settings.visualizer && !ring, fades = true) { visualizer(Modifier.fillMaxSize(), underLast, gap) } }
    }

    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        val letters = androidx.compose.ui.platform.LocalDensity.current.fontScale * settings.fontScale
        val stands = settings.visualizer && !ring
        val plan = remember(maxWidth, maxHeight, visualizerHeight, letters, stands, showLyrics) {
            plan(maxWidth.value, maxHeight.value, if (stands) visualizerHeight.value else 0f, letters, showLyrics)
        }
        val sides = plan.side.dp
        when (plan.shape) {
            // Landscape phones, tablets on their side, laptop windows: the buttons on the left, under the thumb
            // of a hand holding the side; on the right the cover with the lines or the visualizer under it.
            Shape.WIDE -> Row(Modifier.fillMaxSize().padding(horizontal = sides), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    // (scrolls should the letters be bigger than reckoned)
                    Column(
                        Modifier.widthIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                    ) {
                        if (plan.header) header()
                        title(plan.lines, !plan.header, true)
                        if (plan.seek) seek()
                        transport(plan.buttons)
                        if (plan.bottom) bottom()
                    }
                }
                Spacer(Modifier.width(18.dp))
                Box(Modifier.weight(1f).fillMaxHeight().padding(vertical = 8.dp), contentAlignment = Alignment.Center) { lyricsOr { picture(0.dp) } }
            }
            // A phone held upright: one under another, not wider than is comfortable.
            Shape.TALL -> Column(Modifier.widthIn(max = 640.dp).fillMaxHeight().padding(horizontal = sides)) {
                header()
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { lyricsOr { picture(TITLE_TOP) } }
                title(1, false, true)
                seek()
                transport(plan.buttons)
                bottom()
            }
            // A small or a square window, half of a split screen: the cover is small and stands beside the title, the
            // room between them and the seek bar is for the lines. What does not fit goes, the least needed first.
            Shape.SMALL -> Column(Modifier.widthIn(max = 640.dp).fillMaxHeight().padding(horizontal = sides, vertical = SMALL_EDGE.dp), verticalArrangement = Arrangement.Center) {
                if (plan.header) header()
                val thumb by androidx.compose.animation.core.animateFloatAsState(plan.thumb, if (settings.animations) tween(300, easing = androidx.compose.animation.core.FastOutSlowInEasing) else androidx.compose.animation.core.snap(), label = "thumb")
                Row(Modifier.fillMaxWidth().height(maxOf(thumb, plan.row).dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(thumb.dp).padding(vertical = 4.dp), contentAlignment = Alignment.Center) { Part(look, t, 0, settings.animations) { CoverArea(it, small = true) { showLyrics = !showLyrics } } }
                    Spacer(Modifier.width(12.dp))
                    Box(Modifier.weight(1f)) { title(plan.lines, !plan.header, plan.heart) }
                    if (!plan.transport) Part(look, Unit, 3, settings.animations) {
                        IconButton(onClick = { g.player.toggle() }) { PlayPauseIcon(st.isPlaying, if (st.isPlaying) tr("Пауза") else tr("Играть"), 30.dp, tint = MaterialTheme.colorScheme.primary) }
                        IconButton(onClick = { g.player.next() }) { Icon(Icons.Filled.SkipNext, tr("Дальше"), tint = MaterialTheme.colorScheme.primary) }
                    }
                }
                if (plan.middle) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    lyricsOr { if (settings.visualizer && !ring) visualizer(Modifier.fillMaxSize().padding(vertical = 4.dp), underLast, null) }
                }
                if (plan.seek) seek()
                if (plan.transport) transport(plan.buttons)
                if (plan.bottom) bottom()
            }
        }
        // the slider lies over the buttons, so the lyrics keep exactly the place they normally have
        // (on its side the lyrics are at the right, the buttons at the left; what does not fit scrolls)
        if (LyricsGuide.adjusting) Part(look, Unit, 0, settings.animations) { LyricsPositionPanel(
            if (plan.shape == Shape.WIDE) Modifier.align(Alignment.CenterStart).fillMaxWidth(0.5f)
            else Modifier.align(Alignment.BottomCenter).widthIn(max = 640.dp).heightIn(max = maxHeight * 0.62f),
        ) { recordDialog = true } }
    }

    if (speedSheet || queueSheet || sleepDialog) Part(look, Unit, 0, settings.animations) {
        if (speedSheet) SpeedPitchSheet(st) { speedSheet = false }
        if (queueSheet) QueueSheet(st) { queueSheet = false }
        if (sleepDialog) SleepDialog(st) { sleepDialog = false }
    }
}

/** The top of the song screen: the arrow that closes it, the album and the menu of the song. */
@Composable
private fun PlayerHeader(t: TrackInfo, swap: Swap, openMenu: () -> Unit) {
    val nav = LocalNavigator.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // moved out by the empty margin of a button, so that the arrow and the dots stand over the ends of the seek bar
        IconButton(onClick = { nav.playerOpen = false }, Modifier.offset(x = -ICON_MARGIN)) { Icon(Icons.Filled.KeyboardArrowDown, tr("Свернуть"), Modifier.size(30.dp)) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(tr("Сейчас играет"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // its lowest pixels (the baseline) are the top of the frame the lyrics are centred in
            var albumBaseline by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
            // (the place of the whole line, not of the name in it, which moves as the songs change)
            val measured = Modifier.fillMaxWidth().onGloballyPositioned { c ->
                val p = c.positionInRoot()
                LyricsGuide.headerText = androidx.compose.ui.geometry.Rect(p.x, p.y, p.x + c.size.width, p.y + albumBaseline)
            }
            Swapping(t, measured, swap, Alignment.TopCenter, key = { it.album }, resize = false, keeps = true) { song ->
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    Text(song.album.ifBlank { "—" }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                        onTextLayout = { albumBaseline = it.lastBaseline },
                        modifier = Modifier.clickable { nav.push(Screen.AlbumDetail(TextFold.strictKey(song.groupArtist) + "|" + TextFold.strictKey(song.album))) })
                }
            }
        }
        IconButton(onClick = openMenu, Modifier.offset(x = ICON_MARGIN)) { Icon(Icons.Filled.MoreVert, tr("Ещё")) }
    }

}

/** The name of the song and its artist, with the heart ([heart]) and the menu ([dots]: there is no header above) beside them. */
@Composable
private fun SongTitle(
    t: TrackInfo, swap: Swap, lines: Int, dots: Boolean, heart: Boolean,
    shimmer: app.malachite.player.data.ShimmerMode, openMenu: () -> Unit,
) = app.malachite.player.ui.theme.FlowAccent(shimmer, glides = true) {
    val g = MalachiteApp.graph
    val nav = LocalNavigator.current
    val fav by rememberOwn(t.path) { it.favorite }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).flowing(), verticalAlignment = Alignment.CenterVertically) {
        // the next song's name comes from the side it lies on in the queue
        Swapping(t, Modifier.weight(1f), swap, key = { it.path }, resize = false) { song ->
            Column(Modifier.fillMaxWidth()) {
                // a long name is written smaller before it is cut, in a row as high as always
                // (a very long one in two small rows there; no word is ever broken in two)
                if (lines > 1) app.malachite.player.ui.components.FitText(song.displayTitle, MaterialTheme.typography.titleLarge.copy(lineBreak = androidx.compose.ui.text.style.LineBreak.Heading), Modifier.fillMaxWidth(), maxLines = lines, minSize = 12.sp, fontWeight = FontWeight.Bold)
                else Box(Modifier.height(with(androidx.compose.ui.platform.LocalDensity.current) { MaterialTheme.typography.headlineSmall.lineHeight.toDp() } + 2.dp), contentAlignment = Alignment.CenterStart) {
                    app.malachite.player.ui.components.FitText(song.displayTitle, MaterialTheme.typography.headlineSmall.copy(lineBreak = androidx.compose.ui.text.style.LineBreak.Heading), Modifier.fillMaxWidth(), maxLines = 2, minSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                app.malachite.player.ui.components.FitText(
                    song.displayArtist, MaterialTheme.typography.titleMedium, Modifier.clickable { nav.push(Screen.ArtistDetail(TextFold.strictKey(song.groupArtist))) },
                    maxLines = 1, minSize = 11.sp, color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        if (heart && g.library.onlineItem(t.path) == null) IconButton(onClick = { g.library.toggleFavorite(t.path) }, Modifier.offset(x = ICON_MARGIN)) {
            // another song's heart is softly blended in, only a tap makes it beat
            Heart(fav, tr("Избранное"), of = t.path)
        }
        // (no header above: the menu of the song stands here)
        if (dots) IconButton(onClick = openMenu, Modifier.offset(x = ICON_MARGIN)) { Icon(Icons.Filled.MoreVert, tr("Ещё")) }
    }
}

/** Shuffle, back, play, on, repeat; [k]: how big they are drawn (a narrow window has no room for five big ones). */
@Composable
private fun Transport(playing: Boolean, shuffle: Boolean, repeat: Int, k: Float, shimmer: app.malachite.player.data.ShimmerMode, animate: Boolean) =
    app.malachite.player.ui.theme.FlowAccent(shimmer, glides = true) {
        val g = MalachiteApp.graph
        Row(Modifier.fillMaxWidth().flowing(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            val small = Modifier.size(48.dp * k)
            ModeButton(shuffle, Icons.Filled.Shuffle, tr("Перемешать"), animate, k) { g.player.setShuffle(!shuffle) }
            IconButton(onClick = { g.player.previous() }, small) { Icon(Icons.Filled.SkipPrevious, tr("Назад"), Modifier.size(36.dp * k), tint = MaterialTheme.colorScheme.primary) }
            val playShimmer = shimmer
            val playColors = app.malachite.player.ui.theme.rememberShimmerColors(MaterialTheme.colorScheme.primary, playShimmer)
            val playPhase = if (playShimmer == app.malachite.player.data.ShimmerMode.FLOW) app.malachite.player.ui.theme.rememberShimmerPhase(5000) else null
            FilledIconButton(
                onClick = { g.player.toggle() },
                modifier = Modifier.size(72.dp * k).then(
                    if (playPhase == null) Modifier
                    else Modifier.drawBehind { drawCircle(app.malachite.player.ui.theme.Shimmer.brush(playColors, playPhase.value, size.width)) },
                ),
                shape = CircleShape,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = if (playPhase == null) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                PlayPauseIcon(playing, if (playing) tr("Пауза") else tr("Играть"), 40.dp * k)
            }
            IconButton(onClick = { g.player.next() }, small) { Icon(Icons.Filled.SkipNext, tr("Дальше"), Modifier.size(36.dp * k), tint = MaterialTheme.colorScheme.primary) }
            ModeButton(
                repeat != Player.REPEAT_MODE_OFF,
                if (repeat == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                when (repeat) {
                    Player.REPEAT_MODE_ONE -> tr("Повтор одной песни")
                    Player.REPEAT_MODE_ALL -> tr("Повтор очереди")
                    else -> tr("Повтор")
                },
                animate, k,
            ) { g.player.cycleRepeat() }
        }
    }

/** The four buttons at the bottom: speed and pitch, the lyrics, the sleep timer, the queue. */
@Composable
private fun LowerButtons(
    speed: Float, pitch: Float, lyrics: Boolean, sleeping: Boolean, shimmer: app.malachite.player.data.ShimmerMode, animate: Boolean,
    openSpeed: () -> Unit, turnLyrics: () -> Unit, openSleep: () -> Unit, openQueue: () -> Unit,
) = app.malachite.player.ui.theme.FlowAccent(shimmer, glides = true) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).flowing(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val pitched = kotlin.math.abs(pitch) > 0.01f
        LowerButton(pitched || kotlin.math.abs(speed - 1f) > 0.001f, tr("Скорость и тон"), animate, openSpeed) { tint ->
            // "1×", "1,25×": the number itself is the picture
            app.malachite.player.ui.components.FitText(
                "%.2f".format(speed).trimEnd('0').trimEnd(',', '.') + "×" + if (pitched) " %+.1f".format(pitch) else "",
                app.malachite.player.ui.theme.LocalNumbers.current.titleMedium, maxLines = 1, minSize = 10.sp, fontWeight = FontWeight.Bold, color = tint,
            )
        }
        LowerButton(lyrics, tr("Текст"), animate, turnLyrics) { Icon(Icons.Filled.Lyrics, null, tint = it) }
        LowerButton(sleeping, tr("Таймер сна"), animate, openSleep) { Icon(Icons.Filled.Bedtime, null, tint = it) }
        LowerButton(null, tr("Очередь"), animate, openQueue) { Icon(Icons.Filled.QueueMusic, null, tint = it) }
    }
}

private enum class Shape { TALL, WIDE, SMALL }

/** How the song screen is put together in a window: its [shape] and what of it there is room for. */
private class Plan(
    val shape: Shape,
    /** The margin at the left and the right (dp). */
    val side: Float,
    val header: Boolean = true, val seek: Boolean = true, val transport: Boolean = true, val bottom: Boolean = true,
    /** Rows for the name of the song. */
    val lines: Int = 1,
    /** How big the buttons are drawn. */
    val buttons: Float = 1f,
    /** In a small window: the cover beside the title (dp), and whether there is a place for the lines or the lyrics under them. */
    val thumb: Float = 0f, val middle: Boolean = false,
    /** The heart beside the title: not where the title itself has no room. */
    val heart: Boolean = true,
    /** The least height of the row with the title (dp). */
    val row: Float = 0f,
)

/** What a small window leaves free at its top and its bottom (dp). */
private const val SMALL_EDGE = 4f

/**
 * What fits a window [w] × [h] dp, so that nothing ever lies over anything else: [under] is the height of what
 * stands under the cover (0: nothing does), [letters] how much bigger than usual the letters are, [lyrics]
 * whether the words of the song are open.
 */
private fun plan(w: Float, h: Float, under: Float, letters: Float, lyrics: Boolean): Plan {
    val side = if (w < 300f) 12f else 18f
    val inside = minOf(w - 2 * side, 640f - 2 * side)
    val header = maxOf(48f, 38f * letters)
    val title = 10f + 58f * letters
    val seek = 44f + 17f * letters
    // five buttons beside one another, the middle one half as big again
    fun buttons(width: Float) = (width / 290f).coerceIn(0.55f, 1f)
    val all = header + title + seek + 72f + 60f
    if (w >= 560f && w >= h * 1.3f) {
        val k = minOf(buttons((w - 2 * side - 18f) / 2), ((h - 16f - title) / 72f).coerceIn(0.55f, 1f))
        // the least needed goes first: the header (its menu goes to the title), the four buttons at the bottom, the seek bar
        var left = h - 8f - title - 72f * k - 4 * 2f
        val hasSeek = left >= seek
        if (hasSeek) left -= seek
        val bottom = left >= 60f
        if (bottom) left -= 60f
        val hasHeader = left >= header
        if (hasHeader) left -= header
        return Plan(Shape.WIDE, side, hasHeader, hasSeek, true, bottom, if (left >= 30f * letters) 2 else 1, k)
    }
    // the cover has to stay a cover: about half as wide as the window
    if (h - all - under >= maxOf(150f, inside * 0.45f)) return Plan(Shape.TALL, side, buttons = buttons(inside))
    val k = buttons(inside)
    val row = maxOf(64f, title - 2f)
    var left = h - 2 * SMALL_EDGE - row
    val hasTransport = left >= 72f * k
    if (hasTransport) left -= 72f * k
    val hasSeek = left >= seek
    if (hasSeek) left -= seek
    // open words need the room more than the buttons under them (a tap beside the words or on the cover closes them)
    val words = 60f * letters
    val least = if (under > 0f || lyrics) 48f * letters else 0f
    val bottom = left - (if (lyrics) 2.4f * words else least) >= 60f
    if (bottom) left -= 60f
    val middle = least > 0f && left >= least
    val hasHeader = left - (if (middle) (if (lyrics) 3f * words else words) else 0f) >= header
    if (hasHeader) left -= header
    // what is left makes the cover bigger, once the lines have as much as was set for them
    val more = if (lyrics) 0f else if (middle) (left - maxOf(under, words)).coerceAtLeast(0f) else left.coerceAtLeast(0f)
    // the name of the song keeps the width of a dozen letters beside the cover and the buttons
    val buttonsThere = (if (hasHeader) 0f else 40f) + (if (hasTransport) 0f else 96f)
    val heart = inside - 12f - row - buttonsThere - 40f >= 100f * letters
    val widest = minOf(inside * 0.45f, inside - 12f - buttonsThere - (if (heart) 40f else 0f) - 110f * letters)
    val thumb = (row + more).coerceIn(minOf(row, maxOf(44f, widest)), maxOf(minOf(row, maxOf(44f, widest)), widest))
    return Plan(Shape.SMALL, side, hasHeader, hasSeek, hasTransport, bottom, if (thumb >= title + 28f * letters) 3 else 1, k, thumb, middle, heart, row)
}

/** The empty margin of an icon button around its icon. */
private val ICON_MARGIN = 12.dp

/**
 * One of the four buttons at the bottom: all of one size on one backdrop. Switched on ([on]) the
 * accent fills it, as it fills the play button; off, only its picture has the accent. Both flow
 * with the rest of the controls. [on] is null for a button that switches nothing.
 */
@Composable
private fun androidx.compose.foundation.layout.RowScope.LowerButton(
    on: Boolean?, label: String, animate: Boolean, onClick: () -> Unit, content: @Composable (androidx.compose.ui.graphics.Color) -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    val k by androidx.compose.animation.core.animateFloatAsState(
        if (on == true) 1f else 0f, if (animate) androidx.compose.animation.core.tween(180) else androidx.compose.animation.core.snap(), label = "lower",
    )
    val state = when (on) { null -> null; true -> tr("Включено"); false -> tr("Выключено") }
    val plain = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    Box(
        Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(14.dp))
            .drawBehind { drawRect(androidx.compose.ui.graphics.lerp(plain, accent, k)) }
            .clickable(onClickLabel = label, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = label; if (state != null) stateDescription = state }
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) { content(androidx.compose.ui.graphics.lerp(accent, MaterialTheme.colorScheme.onPrimary, k)) }
}

/** What the cover place shows while the file is still read, and when it is known there is no cover. */
private object CoverReading
private object CoverMissing

/** What the menu ⋮ of the song screen offers: the song's own actions, then the player's. */
private fun nowPlayingActions(
    nav: app.malachite.player.ui.Navigator,
    t: TrackInfo,
    online: app.malachite.core.online.OnlineCatalog.Item?,
    position: () -> Long,
    record: () -> Unit,
    sleep: () -> Unit,
): List<app.malachite.player.ui.components.MenuAction> {
    val g = MalachiteApp.graph
    val icons = app.malachite.player.ui.components.ActionIcons
    fun action(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, run: () -> Unit) =
        app.malachite.player.ui.components.MenuAction(title, icon, action = run)
    val player = listOf(
        action(tr("Эквалайзер и микшер"), icons.equalizer) { nav.push(Screen.Equalizer) },
        action(tr("Таймер сна"), icons.sleep) { sleep() },
        action(tr("Видео с текстом"), icons.video) { record() },
    )
    if (online != null) {
        // a song from the internet is not a file of the library yet: no playlists, tags or covers
        val download = if (online.downloadUrl != null) action(tr("Скачать в главную папку"), icons.download) {
            app.malachite.player.ui.screens.downloadOnline(online) { nav.toast(it) }
        } else action(if (online.preview) tr("Это отрывок 30 секунд") else tr("Автор не открыл скачивание"), icons.info) {
            nav.toast(if (online.preview) tr("Это отрывок 30 секунд") else tr("Автор не открыл скачивание"))
        }
        return listOf(download) + player
    }
    val u = g.library.data.value.user(t.path)
    val at = position()
    return listOfNotNull(
        action(tr("Найти текст"), icons.lyrics) { nav.show(DialogRequest.FindLyrics(t)) },
        action(tr("Синхронизация текста"), icons.sync) { nav.push(Screen.LyricsSync(t.path)) },
        action(tr("Исправить строки текста"), icons.editLines) { nav.push(Screen.LyricsEdit(t.path)) },
        action(if (t.hasArtwork) tr("Заменить обложку") else tr("Найти обложку"), icons.cover) { nav.show(DialogRequest.FindCover(listOf(t))) },
        action(tr("Изменить теги"), icons.tags) { nav.show(DialogRequest.EditTags(t)) },
        action(tr("Исцелить"), icons.heal) { nav.show(DialogRequest.HealSelected(listOf(t.path))) },
        action(tr("В плейлист…"), icons.playlist) { nav.show(DialogRequest.AddToPlaylist(listOf(t.path))) },
        app.malachite.player.ui.screens.shareAction(nav, listOf(t)),
        action(tr("Лучший момент здесь (${formatTime(at)})"), icons.best) {
            g.library.setBestMoment(t.path, at)
            nav.toast(tr("Лучший момент отмечен чертой на полосе перемотки: задержите ползунок у неё на пару секунд — он встанет точно на неё"))
        },
        if (u.bestMomentMs != null) action(tr("Убрать лучший момент"), icons.bestOff) { g.library.setBestMoment(t.path, null) } else null,
        action(if (u.disliked) tr("Снова нравится") else tr("Не нравится"), if (u.disliked) icons.dislikeOff else icons.dislike) {
            g.library.setDisliked(listOf(t.path), !u.disliked)
            nav.toast(if (u.disliked) tr("Песня снова играет вперемешку") else tr("Не нравится: песня не играет вперемешку и не попадает в умные плейлисты"))
        },
    ) + player + listOf(
        action(tr("К исполнителю"), icons.artist) { nav.push(Screen.ArtistDetail(TextFold.strictKey(t.groupArtist))) },
        action(tr("К альбому"), icons.album) { nav.push(Screen.AlbumDetail(TextFold.strictKey(t.groupArtist) + "|" + TextFold.strictKey(t.album))) },
        action(tr("Сведения о файле"), icons.info) { nav.show(DialogRequest.Info(t)) },
    )
}

/** What stands under the cover now: a look of the visualizer or, with [lyrics], the lines of [track] (null: not read yet). */
private class UnderCover(val style: app.malachite.player.data.VisualizerStyle, val track: TrackInfo, val lyrics: app.malachite.core.lyrics.Lyrics?) {
    val key: Any get() = if (style != app.malachite.player.data.VisualizerStyle.LYRICS) style else lyrics?.let { track.path to it.lines.size } ?: "reading"
}

/** The chorus found in the words of a song: [known] once it has been looked for. */
@androidx.compose.runtime.Stable
private class BestFound {
    var at by mutableStateOf<Long?>(null)
    var known by mutableStateOf(false)
}

/**
 * How what stands under the cover changes: the words of a song leave the way its name does and those of the
 * next one come from the other side ([leave], [come]: whether it is words that do); a look of the visualizer
 * fades in and out in its place.
 */
private fun underCover(swap: app.malachite.player.ui.components.Swap, leave: Boolean, come: Boolean): app.malachite.player.ui.components.Movement {
    val way = if (swap == app.malachite.player.ui.components.Swap.BACK) -1 else 1
    val ease = androidx.compose.animation.core.FastOutSlowInEasing
    // (the words before are nearly gone when the new ones can be read: two texts over one another are none)
    var into = androidx.compose.animation.fadeIn(tween(280, delayMillis = 100))
    var out = androidx.compose.animation.fadeOut(tween(180))
    if (come) into += androidx.compose.animation.slideInHorizontally(tween(380, easing = ease)) { way * it / 5 }
    if (leave) out += androidx.compose.animation.slideOutHorizontally(tween(240, easing = ease)) { -way * it / 6 }
    return app.malachite.player.ui.components.Movement(into, out)
}

/**
 * Which look stands under the cover: with "the lines of the song" a song without timed lyrics has the one
 * chosen instead. Until the words of the next song are read it stays as it was.
 */
@Composable
private fun rememberVisualizerStyle(s: app.malachite.player.data.AppSettings, words: SongLyrics?): app.malachite.player.data.VisualizerStyle {
    val last = remember { arrayOf(s.visualizerStyle) }
    val style = when {
        words == null -> s.visualizerStyle
        !words.settled -> last[0]
        words.value?.let { it.synced && it.lines.isNotEmpty() } == true -> app.malachite.player.data.VisualizerStyle.LYRICS
        else -> s.visualizerInstead.takeIf { it != app.malachite.player.data.VisualizerStyle.LYRICS } ?: app.malachite.player.data.VisualizerStyle.WAVE
    }
    androidx.compose.runtime.SideEffect { last[0] = style }
    return style
}

/** What is there only sometimes: it comes and goes softly, by itself ([fades]) or making room for itself in a column. */
@Composable
private fun SoftPlace(visible: Boolean, fades: Boolean = false, content: @Composable () -> Unit) {
    val motion = LocalMotion.current
    androidx.compose.animation.AnimatedVisibility(
        visible,
        enter = if (!motion) androidx.compose.animation.EnterTransition.None else androidx.compose.animation.fadeIn(tween(260)).let { if (fades) it else it + androidx.compose.animation.expandVertically(tween(300)) },
        exit = if (!motion) androidx.compose.animation.ExitTransition.None else androidx.compose.animation.fadeOut(tween(200)).let { if (fades) it else it + androidx.compose.animation.shrinkVertically(tween(300)) },
        label = "place",
    ) { content() }
}

/** The room under the cover: how much of it lies above the place of a picture and how much below, among the title's own margin (pixels, known while laying out). */
private class Gap { var above = 0; var below = 0 }

/** Takes only the picture's own place in the room of [gap]. */
private fun Modifier.standingIn(gap: Gap): Modifier = layout { it, room ->
    val h = (room.maxHeight - gap.above - gap.below).coerceAtLeast(0)
    val p = it.measure(room.copy(minHeight = h, maxHeight = h))
    layout(p.width, room.maxHeight) { p.place(0, gap.above) }
}

/** The free margin of the cover in its place, above and below. */
private val COVER_MARGIN = 8.dp

/** From the end of the cover's place to the letters of the title. */
private val TITLE_TOP = 16.dp

/**
 * [cover] with [under] standing under it; [height]: how high that is, of the width and the height there
 * are. A new height is reached smoothly: only this place is laid out anew, nothing is composed again.
 * [under] gets all the room from the edge of the cover to the letters of the title, so that what stands in
 * the middle of it stands in the middle for the eye: the cover is the biggest square its place has room for,
 * and the words used to stand lower by half of what was left of it.
 */
@Composable
private fun CoverOver(
    height: (androidx.compose.ui.unit.Dp, androidx.compose.ui.unit.Dp) -> androidx.compose.ui.unit.Dp, animate: Boolean,
    /** How far below this place the next letters begin: that much of the empty room there belongs to it too. */
    below: androidx.compose.ui.unit.Dp,
    cover: @Composable () -> Unit, under: @Composable (Gap) -> Unit,
) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val wanted = height(maxWidth, maxHeight).value
        val now = remember { androidx.compose.animation.core.Animatable(wanted) }
        val gap = remember { Gap() }
        LaunchedEffect(wanted) { if (animate) now.animateTo(wanted, tween(320, easing = androidx.compose.animation.core.FastOutSlowInEasing)) else now.snapTo(wanted) }
        androidx.compose.ui.layout.Layout(content = { Box(propagateMinConstraints = true) { cover() }; Box(propagateMinConstraints = true) { under(gap) } }, Modifier.fillMaxSize()) { (a, b), room ->
            val low = now.value.dp.roundToPx().coerceIn(0, room.maxHeight)
            val high = room.maxHeight - low
            val top = a.measure(androidx.compose.ui.unit.Constraints.fixed(room.maxWidth, high))
            val side = minOf(room.maxWidth, high - 2 * COVER_MARGIN.roundToPx()).coerceAtLeast(0)
            gap.above = (high - side) / 2
            gap.below = below.roundToPx()
            val bottom = b.measure(androidx.compose.ui.unit.Constraints.fixed(room.maxWidth, gap.above + low + gap.below))
            layout(room.maxWidth, room.maxHeight) { top.place(0, 0); bottom.place(0, high - gap.above) }
        }
    }
}

@Composable
private fun CoverArea(t: TrackInfo, round: Boolean = false, /** Beside the title in a small window: no room for words on it. */ small: Boolean = false, onLyrics: () -> Unit) {
    val nav = LocalNavigator.current
    val animate = MalachiteApp.graph.settings.state.collectAsState().value.animations
    val cover = rememberCoverState(t, 900)
    // The picture (for a moment a smaller copy while the big one is read), a quiet empty square
    // while the file is still read, and "no cover" only once it is known there is none – it used to
    // flash up on every opening before the picture came.
    val look: Any = cover.bitmap ?: if (cover.settled) CoverMissing else CoverReading
    // round when the visualizer's rays go around it
    val shape = if (round) androidx.compose.foundation.shape.CircleShape else RoundedCornerShape(if (small) 12.dp else 22.dp)
    // the biggest square that fits: also when the place is wider than it is tall
    // as wide as the seek bar and the words under it
    Box((if (small) Modifier.fillMaxSize() else Modifier.padding(vertical = COVER_MARGIN).aspectRatio(1f)), contentAlignment = Alignment.Center) {
        androidx.compose.animation.Crossfade(
            look,
            animationSpec = if (animate) androidx.compose.animation.core.tween(260) else androidx.compose.animation.core.snap(),
            label = "cover",
        ) { shown ->
            when (shown) {
                is android.graphics.Bitmap -> Image(
                    shown.asImageBitmap(), tr("Обложка"),
                    Modifier.fillMaxSize().clip(shape).clickable(onClick = onLyrics),
                    contentScale = ContentScale.Crop,
                )
                CoverMissing -> if (small) Box(
                    Modifier.fillMaxSize().clip(shape).background(MaterialTheme.colorScheme.secondaryContainer).clickable(onClick = onLyrics), contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.MusicNote, null, Modifier.fillMaxSize(0.45f), tint = MaterialTheme.colorScheme.onSecondaryContainer) }
                else {
                    // No cover in the file: offer to find one and embed it into the file itself.
                    Card(
                        Modifier.fillMaxSize(), shape = shape,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    ) {
                        if (round) Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            // a circle has no room in its corners: only the note and the way to a cover
                            Icon(Icons.Filled.MusicNote, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                            TextButton(onClick = { nav.show(DialogRequest.FindCover(listOf(t))) }) { Text(tr("Найти обложку")) }
                        } else Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Icon(Icons.Filled.MusicNote, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                            Spacer(Modifier.height(10.dp))
                            Text(tr("В файле нет обложки"), style = MaterialTheme.typography.titleMedium)
                            Text(tr("Найти обложку?"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = { nav.show(DialogRequest.FindCover(listOf(t))) }) {
                                Icon(Icons.Filled.ImageSearch, null); Spacer(Modifier.width(6.dp)); Text(tr("Найти и вшить в файл"))
                            }
                            TextButton(onClick = onLyrics) { Text(tr("Показать текст")) }
                        }
                    }
                }
                else -> Box(
                    Modifier.fillMaxSize().clip(shape)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                )
            }
        }
    }
}

@Composable
private fun SeekBar(
    song: String, position: () -> Long, duration: Long,
    /** The best moment of the song; [bestKnown]: whether it has been looked for already. */
    best: Long?, bestKnown: Boolean,
    animate: Boolean, onSeek: (Long) -> Unit,
) {
    // where a finger holds the bar (0..1), or -1
    var held by remember { mutableFloatStateOf(-1f) }
    // Where the bar was let go: shown until the player has got there (or a moment has passed).
    // The player needs a little time to start from the new place, and the bar must not jump back
    // to the old one meanwhile.
    var target by remember { mutableLongStateOf(-1L) }
    LaunchedEffect(target) {
        if (target < 0) return@LaunchedEffect
        val until = android.os.SystemClock.uptimeMillis() + 1500
        while (android.os.SystemClock.uptimeMillis() < until && kotlin.math.abs(position() - target) > 700) {
            withFrameMillis { }
        }
        target = -1L
    }
    val durationNow = androidx.compose.runtime.rememberUpdatedState(duration)
    val positionNow = androidx.compose.runtime.rememberUpdatedState(position)
    val animateNow = androidx.compose.runtime.rememberUpdatedState(animate)
    // The place the bar stands for. It is read while drawing, every frame: the bar itself is not
    // composed again sixty times a second, only the time under it, once a second.
    val place: () -> Long = {
        when {
            held >= 0f -> (held * durationNow.value).toLong()
            target >= 0 -> target
            else -> positionNow.value()
        }
    }
    val live: () -> Float = { durationNow.value.let { d -> if (d > 0) (place().toFloat() / d).coerceIn(0f, 1f) else 0f } }
    // A screen reader hears where the song is every second; any other accessibility service gets it
    // in tenths: each change makes such a service's copy of the whole screen be built anew.
    val a11yFraction by remember {
        androidx.compose.runtime.derivedStateOf {
            val d = durationNow.value
            if (d <= 0) 0f else {
                val f = (place().toFloat() / d).coerceIn(0f, 1f)
                if (app.malachite.player.data.A11y.screenReader.value) ((place() / 1000) * 1000f / d).coerceIn(0f, 1f) else (f * 10).toInt() / 10f
            }
        }
    }

    // A jump – the next song, "to the start", a seek from the notification or the headset, a tap on
    // the bar – is not shown as a jump: the thumb glides there and keeps up with the music meanwhile.
    // A finger holding the bar always wins at once.
    val glide = remember { androidx.compose.animation.core.Animatable(1f) }
    val drawn = remember { SeekGlide(song) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun startGlide(ms: Int = SEEK_GLIDE_MS) {
        if (!animateNow.value) return
        if (!drawn.holds()) drawn.from = drawn.shown
        // started at once, not at the next turn of the main thread: no frame shows the jump itself
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            glide.snapTo(0f)
            drawn.go()
            glide.animateTo(1f, androidx.compose.animation.core.tween(ms, easing = androidx.compose.animation.core.FastOutSlowInEasing))
        }
    }
    // What starts a glide runs a frame after the jump: until then the thumb waits where it was. (That one
    // frame used to be drawn at the new place already, and the glide then began there – there was none.)
    if (drawn.song != song) { drawn.song = song; if (animate) drawn.hold() }
    LaunchedEffect(song) { if (drawn.holds()) startGlide() }
    LaunchedEffect(Unit) {
        var last = positionNow.value()
        var lastSong = song
        androidx.compose.runtime.snapshotFlow { positionNow.value() }.collect { now ->
            // the position moved by more than the music could have: a seek made elsewhere
            if (held < 0f && target < 0 && lastSong == drawn.song && kotlin.math.abs(now - last) > SEEK_JUMP_MS) startGlide()
            last = now
            lastSong = drawn.song
        }
    }
    /** Where the thumb is on its way: at [l], or between where it set off and there. */
    fun onTheWay(l: Float): Float {
        val g = glide.value
        return if (held >= 0f) l else if (drawn.holds()) drawn.from else if (g < 1f) drawn.from + (l - drawn.from) * g else l
    }
    val shown: () -> Float = {
        val l = live()
        // a jump seen for the first time here, while drawing: a seek from the headset, "to the start"
        if (animateNow.value && held < 0f && target < 0 && !drawn.holds() && drawn.live >= 0f && kotlin.math.abs(l - drawn.live) * durationNow.value > SEEK_JUMP_MS) drawn.hold()
        drawn.live = l
        onTheWay(l).also { drawn.shown = it }
    }
    // the time under the bar runs along with the thumb, back to the start of a new song too (read only
    // while drawing: nothing here is composed again every second)
    val seconds by remember {
        androidx.compose.runtime.derivedStateOf { (if (held < 0f && (drawn.holds() || glide.value < 1f)) (onTheWay(live()) * durationNow.value).toLong() else place()) / 1000 }
    }

    // The best moment's notch rides to where the next song has its own, together with the thumb. Until that
    // is known it waits where it is; where there is none it goes out, and comes again out of nothing.
    val bestFraction = if (best != null && duration > 0) (best.toFloat() / duration).coerceIn(0f, 1f) else -1f
    val notchAlpha = remember { androidx.compose.animation.core.Animatable(if (bestFraction >= 0f) 1f else 0f) }
    val notchAt = remember { androidx.compose.animation.core.Animatable(bestFraction.coerceAtLeast(0f)) }
    LaunchedEffect(song, bestFraction, bestKnown, animate) {
        when {
            bestFraction < 0f && !bestKnown -> {}
            !animate -> { if (bestFraction >= 0f) notchAt.snapTo(bestFraction); notchAlpha.snapTo(if (bestFraction >= 0f) 1f else 0f) }
            bestFraction < 0f -> notchAlpha.animateTo(0f, tween(NOTCH_OUT_MS))
            else -> kotlinx.coroutines.coroutineScope {
                if (notchAlpha.value < 0.01f) notchAt.snapTo(bestFraction)
                launch { notchAt.animateTo(bestFraction, tween(NOTCH_RIDE_MS, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
                launch { notchAlpha.animateTo(1f, tween(NOTCH_IN_MS)) }
            }
        }
    }

    Column {
        SeekTrack(
            fraction = shown,
            a11yFraction = a11yFraction,
            enabled = duration > 0,
            animate = animate,
            onMove = { held = it },
            onDone = { f ->
                val to = (f * duration).toLong()
                target = to
                held = -1f
                // a tap far from the thumb: it runs there quickly (let go after a drag, it is there already)
                startGlide(SEEK_TAP_GLIDE_MS)
                onSeek(to)
            },
            onCancel = { held = -1f },
            best = bestFraction,
            notchAt = { notchAt.value },
            notchAlpha = { notchAlpha.value },
        )
        Row(Modifier.fillMaxWidth()) {
            app.malachite.player.ui.components.TickingTime({ seconds * 1000 }, duration, app.malachite.player.ui.theme.LocalNumbers.current.labelMedium)
            Spacer(Modifier.weight(1f))
            app.malachite.player.ui.components.RollingText(formatTime(duration), app.malachite.player.ui.theme.LocalNumbers.current.labelMedium)
        }
    }
}

/** What the seek bar keeps between frames: the song it showed, where the thumb was drawn, where a glide started. */
private class SeekGlide(var song: String) {
    var shown = 0f
    var from = 0f

    /** The place of the music at the last drawing (-1: not drawn yet). */
    var live = -1f
    private var since = 0L

    /** The thumb stays where it is until its glide has begun (a moment; should none begin, it goes on by itself). */
    fun hold() { from = shown; since = android.os.SystemClock.uptimeMillis() }
    fun holds() = since > 0L && android.os.SystemClock.uptimeMillis() - since < 150
    fun go() { since = 0L }
}

/** The thumb glides this long after a jump (another song, "to the start"), and this long to a tapped place. */
private const val SEEK_GLIDE_MS = 420
private const val SEEK_TAP_GLIDE_MS = 240
/** A move of the position larger than this between two frames is a jump, not the music playing on. */
private const val SEEK_JUMP_MS = 1500L
private const val NOTCH_OUT_MS = 220
private const val NOTCH_IN_MS = 320
private const val NOTCH_RIDE_MS = 520

/**
 * The seek bar itself, drawn like the standard one. The standard slider sometimes ended a tap
 * without reporting the new place, and the song then jumped to where the previous seek had gone
 * ("it jumps back"). Here every tap and every drag takes the place under the finger itself, so
 * nothing from an earlier touch can be used. Seen by TalkBack (and by the device checks) as a
 * seek bar that can be set. Everything that moves ([fraction], the notch, the colours) is read
 * while drawing.
 */
@Composable
private fun SeekTrack(
    fraction: () -> Float,
    a11yFraction: Float,
    enabled: Boolean,
    animate: Boolean,
    onMove: (Float) -> Unit,
    onDone: (Float) -> Unit,
    onCancel: () -> Unit,
    best: Float = -1f,
    notchAt: () -> Float = { -1f },
    notchAlpha: () -> Float = { 0f },
) {
    // the colours glide to the next song's ones together with the backgrounds
    val shimmerMode = MalachiteApp.graph.settings.state.collectAsState().value.shimmerSeek
    // a flowing colour is reached while drawing (Modifier.flowing), with a glide of its own to a new song's
    val flowing = shimmerMode == app.malachite.player.data.ShimmerMode.HARMONY || shimmerMode == app.malachite.player.data.ShimmerMode.RAINBOW
    val active = rememberGlidingColor(MaterialTheme.colorScheme.primary, animate && !flowing)
    val shimmerColors = app.malachite.player.ui.theme.rememberShimmerColors(MaterialTheme.colorScheme.primary, shimmerMode)
    val shimmerPhase = if (shimmerMode == app.malachite.player.data.ShimmerMode.FLOW) app.malachite.player.ui.theme.rememberShimmerPhase() else null
    // the best moment: the accent mixed with the text colour – of the theme, yet unlike the progress
    val mark = rememberGlidingColor(androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onSurface, 0.6f), animate && !flowing)
    val inactive = rememberGlidingColor(MaterialTheme.colorScheme.secondaryContainer, animate && !flowing)
    val bestNow by androidx.compose.runtime.rememberUpdatedState(best)
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val move by androidx.compose.runtime.rememberUpdatedState(onMove)
    val done by androidx.compose.runtime.rememberUpdatedState(onDone)
    val cancel by androidx.compose.runtime.rememberUpdatedState(onCancel)
    val density = androidx.compose.ui.platform.LocalDensity.current
    val inset = with(density) { SEEK_THUMB_W.toPx() / 2 }
    val near = with(density) { 28.dp.toPx() }
    val jitter = with(density) { 4.dp.toPx() }
    // the place under the finger: the track runs from half a thumb to half a thumb from the edges
    fun at(x: Float, width: Int): Float {
        val track = (width - 2 * inset).coerceAtLeast(1f)
        return ((x - inset) / track).coerceIn(0f, 1f)
    }
    // The best moment catches the thumb only when the finger stays still near it for a while: a
    // place close to the chorus but not on it can be chosen as before.
    val drag = remember { SeekDrag() }
    var holding by remember { mutableStateOf(false) }
    LaunchedEffect(holding) {
        while (holding) {
            kotlinx.coroutines.delay(100)
            val b = bestNow
            val still = android.os.SystemClock.uptimeMillis() - drag.stillSince
            if (!drag.caught && b in 0f..1f && kotlin.math.abs(drag.at - b) * drag.track <= near && still >= BEST_HOLD_MS) {
                drag.caught = true
                drag.at = b
                haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                move(b)
            }
        }
    }
    androidx.compose.foundation.Canvas(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .flowing()
            .semantics {
                setProgress { v ->
                    if (enabled) done(v.coerceIn(0f, 1f))
                    enabled
                }
            }
            .progressSemantics(a11yFraction)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(onTap = { done(at(it.x, size.width)) })
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = {
                        drag.track = (size.width - 2 * inset).coerceAtLeast(1f)
                        drag.at = at(it.x, size.width)
                        drag.stillX = it.x
                        drag.stillSince = android.os.SystemClock.uptimeMillis()
                        drag.caught = false
                        holding = true
                        move(drag.at)
                    },
                    onDragEnd = { holding = false; done(drag.at) },
                    onDragCancel = { holding = false; cancel() },
                ) { change, _ ->
                    change.consume()
                    val x = change.position.x
                    // the finger moved (more than a tremble): the wait starts again, a caught moment lets go
                    if (kotlin.math.abs(x - drag.stillX) > jitter) {
                        drag.stillX = x
                        drag.stillSince = android.os.SystemClock.uptimeMillis()
                        drag.caught = false
                    }
                    if (!drag.caught) {
                        drag.at = at(x, size.width)
                        move(drag.at)
                    }
                }
            },
    ) {
        val trackH = 16.dp.toPx()
        val thumbW = SEEK_THUMB_W.toPx()
        val thumbH = 44.dp.toPx()
        val gap = 6.dp.toPx()
        val cy = size.height / 2
        val track = size.width - 2 * inset
        val x = inset + track * fraction()
        val activeColor = active.value
        val outer = androidx.compose.ui.geometry.CornerRadius(trackH / 2)
        val inner = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx())
        val activeBrush: androidx.compose.ui.graphics.Brush = shimmerPhase?.let { app.malachite.player.ui.theme.Shimmer.brush(shimmerColors, it.value, size.width) }
            ?: androidx.compose.ui.graphics.SolidColor(activeColor)
        fun part(from: Float, to: Float, leftR: androidx.compose.ui.geometry.CornerRadius, rightR: androidx.compose.ui.geometry.CornerRadius, color: androidx.compose.ui.graphics.Color, brush: androidx.compose.ui.graphics.Brush? = null) {
            if (to - from < 1f) return
            val r = androidx.compose.ui.geometry.RoundRect(
                left = from, top = cy - trackH / 2, right = to, bottom = cy + trackH / 2,
                topLeftCornerRadius = leftR, topRightCornerRadius = rightR,
                bottomRightCornerRadius = rightR, bottomLeftCornerRadius = leftR,
            )
            val path = androidx.compose.ui.graphics.Path().apply { addRoundRect(r) }
            if (brush != null) drawPath(path, brush) else drawPath(path, color)
        }
        part(0f, x - thumbW / 2 - gap, outer, inner, activeColor, activeBrush)
        val restFrom = x + thumbW / 2 + gap
        part(restFrom, size.width, inner, outer, inactive.value)
        // the small dot at the end of the track, as on the standard bar
        if (size.width - restFrom > trackH) drawCircle(activeColor, radius = 2.dp.toPx(), center = androidx.compose.ui.geometry.Offset(size.width - trackH / 2, cy))
        // the best moment: a slim notch across the track; the thumb jumps onto it when held still near
        // it. It fades as the thumb comes close and back as the thumb has passed, instead of blinking.
        val shownAlpha = notchAlpha()
        val b = notchAt()
        if (shownAlpha > 0.01f && b in 0f..1f) {
            val bx = inset + track * b
            val clear = ((kotlin.math.abs(bx - x) - thumbW / 2 - gap) / NOTCH_CLEAR.toPx()).coerceIn(0f, 1f)
            if (clear > 0f) {
                val w = 3.dp.toPx()
                val h = trackH + 12.dp.toPx()
                drawRoundRect(
                    mark.value,
                    topLeft = androidx.compose.ui.geometry.Offset(bx - w / 2, cy - h / 2),
                    size = androidx.compose.ui.geometry.Size(w, h),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(w / 2),
                    alpha = shownAlpha * clear,
                )
            }
        }
        drawRoundRect(
            activeColor,
            topLeft = androidx.compose.ui.geometry.Offset(x - thumbW / 2, cy - thumbH / 2),
            size = androidx.compose.ui.geometry.Size(thumbW, thumbH),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(thumbW / 2),
        )
    }
}

/** How far from the thumb the notch is fully seen: closer it fades. */
private val NOTCH_CLEAR = 6.dp

private val SEEK_THUMB_W = 4.dp

/** How long the finger has to stay still near the best moment before the thumb jumps onto it. */
private const val BEST_HOLD_MS = 1800L

/** Where a drag on the seek bar is, and whether the finger rests near the best moment. */
private class SeekDrag {
    var at = 0f
    var track = 1f
    var stillX = 0f
    var stillSince = 0L
    var caught = false
}

@Composable
fun SpeedPitchSheet(st: PlayerUiState, onDismiss: () -> Unit) {
    val g = MalachiteApp.graph
    val settings by g.settings.state.collectAsState()
    var speed by remember { mutableFloatStateOf(st.speed) }
    var pitch by remember { mutableFloatStateOf(st.pitchSemitones) }
    app.malachite.player.ui.components.Sheet(onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Скорость: %.2fx").format(speed), style = MaterialTheme.typography.titleMedium)
            Slider(speed, { speed = (Math.round(it * 20) / 20f); g.player.setSpeedPitch(speed, pitch) }, valueRange = 0.25f..3f)
            // Wrapping rows of equal chips: nothing gets squeezed on narrow screens.
            app.malachite.player.ui.components.Chips {
                listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { v ->
                    FilterChip(
                        selected = speed == v,
                        onClick = { speed = v; g.player.setSpeedPitch(speed, pitch) },
                        label = { Text(speedLabel(v), Modifier.width(44.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1) },
                    )
                }
            }
            HorizontalDivider()
            // a pitch that follows the speed has nothing to be set by hand
            SoftPlace(!settings.linkPitchToSpeed) { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Питч: %+.1f полутона").format(pitch), style = MaterialTheme.typography.titleMedium)
                Slider(pitch, { pitch = (Math.round(it * 2) / 2f); g.player.setSpeedPitch(speed, pitch) }, valueRange = -12f..12f)
                app.malachite.player.ui.components.Chips {
                    listOf(-3f, -2f, -1f, 0f, 1f, 2f, 3f).forEach { v ->
                        FilterChip(
                            selected = pitch == v,
                            onClick = { pitch = v; g.player.setSpeedPitch(speed, pitch) },
                            label = {
                                Text(if (v > 0) "+${v.toInt()}" else "${v.toInt()}", Modifier.width(26.dp),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1)
                            },
                        )
                    }
                }
            } }
            app.malachite.player.ui.settings.SwitchRow(tr("Связать питч со скоростью (эффект «nightcore» / «slowed»)"), settings.linkPitchToSpeed) { v ->
                g.settings.update { it.copy(linkPitchToSpeed = v) }; g.player.setSpeedPitch(speed, pitch)
            }
            app.malachite.player.ui.settings.SwitchRow(tr("Запоминать скорость и питч для каждой песни"), settings.rememberSpeedPerSong) { v ->
                g.settings.update { it.copy(rememberSpeedPerSong = v) }
            }
            OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { speed = 1f; pitch = 0f; g.player.setSpeedPitch(1f, 0f) }) { Text(tr("Сбросить (1x, без питча)")) }
        }
    }
}

private fun speedLabel(v: Float): String = (if (v == v.toInt().toFloat()) v.toInt().toString() else v.toString()) + "x"

@Composable
fun QueueSheet(st: PlayerUiState, onDismiss: () -> Unit) {
    val g = MalachiteApp.graph
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (st.index - 2).coerceAtLeast(0))
    // a song may be in the queue twice: its rows are told apart by which one it is
    val rows = remember(st.queue) { app.malachite.player.ui.components.uniqueKeys(st.queue) }
    val window = androidx.compose.ui.platform.LocalConfiguration.current
    app.malachite.player.ui.components.Sheet(onDismiss) {
        app.malachite.player.ui.components.RollingText(tr("Очередь • ${st.queue.size}"), MaterialTheme.typography.titleMedium, Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        // (as high as the queue is, up to two thirds of the window)
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = (window.screenHeightDp * 0.66f).dp), state = state) {
            itemsIndexed(st.queue, key = { i, _ -> rows[i] }) { i, path ->
                val t = g.library.track(path)
                val current = i == st.index
                val mark = MaterialTheme.colorScheme.secondaryContainer
                val lit = androidx.compose.animation.core.animateFloatAsState(
                    if (current) 1f else 0f, if (LocalMotion.current) tween(260) else androidx.compose.animation.core.snap(), label = "current",
                )
                Row(
                    gliding().fillMaxWidth().clickable { g.player.skipTo(i) }
                        .drawBehind { if (lit.value > 0f) drawRect(mark.copy(alpha = mark.alpha * lit.value)) }
                        .padding(start = 20.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(t?.displayTitle ?: path, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge, fontWeight = if (current) FontWeight.Bold else FontWeight.Normal)
                        Text(t?.displayArtist.orEmpty(), maxLines = 1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    // (in a narrow window the name needs their room)
                    if (window.screenWidthDp >= 340) {
                        IconButton(onClick = { g.player.moveInQueue(i, i - 1) }, enabled = i > 0) { Icon(Icons.Filled.ArrowUpward, tr("Выше")) }
                        IconButton(onClick = { g.player.moveInQueue(i, i + 1) }, enabled = i < st.queue.size - 1) { Icon(Icons.Filled.ArrowDownward, tr("Ниже")) }
                    }
                    IconButton(onClick = { g.player.removeFromQueue(i) }) { Icon(Icons.Filled.Close, tr("Убрать")) }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun SleepDialog(st: PlayerUiState, onDismiss: () -> Unit) {
    val g = MalachiteApp.graph
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Таймер сна")) },
        text = {
            Column {
                if (st.sleepAtMs > 0) {
                    val left = ((st.sleepAtMs - System.currentTimeMillis()) / 60_000).coerceAtLeast(0)
                    Text(tr("Остановка через ~$left мин"), color = MaterialTheme.colorScheme.primary)
                }
                if (st.sleepAfterTrack) Text(tr("Остановка после текущей песни"), color = MaterialTheme.colorScheme.primary)
                app.malachite.player.ui.components.Buttons {
                    listOf(10, 15, 20, 30, 45, 60, 90, 120).forEach { m ->
                        androidx.compose.material3.FilledTonalButton(
                            onClick = { g.player.setSleepTimer(m); onDismiss() }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                        ) { Text(tr("$m мин"), maxLines = 1) }
                    }
                }
                androidx.compose.material3.FilledTonalButton(modifier = Modifier.fillMaxWidth(), onClick = { g.player.sleepAfterCurrentTrack(); onDismiss() }) { Text(tr("После этой песни")) }
            }
        },
        confirmButton = { TextButton(onClick = { g.player.setSleepTimer(0); onDismiss() }) { Text(tr("Выключить таймер")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Закрыть")) } },
    )
}

/** The slider for placing the line being sung, shown over the player's buttons together with the grid. */
@Composable
private fun LyricsPositionPanel(modifier: Modifier, makeVideo: () -> Unit) {
    val g = MalachiteApp.graph
    val settings by g.settings.state.collectAsState()
    val shift = settings.lyricsAnchorShift
    androidx.compose.material3.Card(
        modifier.fillMaxWidth().padding(12.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tr("Положение строки"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                tr("Рамка — от названия альбома вверху до «таблетки» сдвига внизу. Строка, которая поётся, встаёт на пунктир (или на середину рамки)."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val pct = kotlin.math.round(shift * 100).toInt()
            Text(
                when {
                    pct == 0 -> tr("Ровно посередине")
                    pct < 0 -> tr("Выше середины на ${-pct}%")
                    else -> tr("Ниже середины на ${pct}%")
                },
                style = MaterialTheme.typography.labelLarge,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Выше"), style = MaterialTheme.typography.labelMedium)
                androidx.compose.material3.Slider(
                    value = shift,
                    onValueChange = { v -> g.settings.update { it.copy(lyricsAnchorShift = (kotlin.math.round(v * 100) / 100f)) } },
                    valueRange = -0.4f..0.4f,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Text(tr("Ниже"), style = MaterialTheme.typography.labelMedium)
            }
            // the video's own look: set here once, the usual lyrics stay as they are
            Text(tr("Только для видео"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
            val vSize = settings.recordFontSize ?: settings.lyricsFontSize
            val vShift = settings.recordAnchorShift ?: shift
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Текст"), style = MaterialTheme.typography.labelMedium)
                androidx.compose.material3.Slider(
                    value = vSize.toFloat(),
                    onValueChange = { v -> LyricsGuide.videoLook = true; g.settings.update { it.copy(recordFontSize = v.toInt()) } },
                    valueRange = 14f..56f,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Text("$vSize", style = MaterialTheme.typography.labelMedium)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Выше"), style = MaterialTheme.typography.labelMedium)
                androidx.compose.material3.Slider(
                    value = vShift,
                    onValueChange = { v -> LyricsGuide.videoLook = true; g.settings.update { it.copy(recordAnchorShift = kotlin.math.round(v * 100) / 100f) } },
                    valueRange = -0.4f..0.4f,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Text(tr("Ниже"), style = MaterialTheme.typography.labelMedium)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Звук"), style = MaterialTheme.typography.labelMedium)
                androidx.compose.material3.Slider(
                    value = settings.videoSoundShiftMs.toFloat(),
                    onValueChange = { v -> g.settings.update { it.copy(videoSoundShiftMs = (kotlin.math.round(v / 20f) * 20).toInt()) } },
                    valueRange = -600f..600f,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Text(tr("%+.2f с").format(settings.videoSoundShiftMs / 1000f), style = MaterialTheme.typography.labelMedium)
            }
            if (settings.recordFontSize != null || settings.recordAnchorShift != null) {
                TextButton(onClick = { LyricsGuide.videoLook = false; g.settings.update { it.copy(recordFontSize = null, recordAnchorShift = null) } }) {
                    Text(tr("Как в обычном тексте"))
                }
            }
            app.malachite.player.ui.components.Buttons {
                OutlinedButton(onClick = { g.settings.update { it.copy(lyricsAnchorShift = 0f) } }) { Text(tr("Посередине")) }
                // the grid goes, the window of the video opens with the look just set
                OutlinedButton(onClick = { LyricsGuide.adjusting = false; LyricsGuide.videoLook = false; makeVideo() }) { Text(tr("Сделать видео…")) }
                androidx.compose.material3.Button(onClick = { LyricsGuide.adjusting = false; LyricsGuide.videoLook = false }) { Text(tr("Готово")) }
            }
        }
    }
}

/**
 * A button that turns a mode on and off: shuffle, repeat, the lyrics, the sleep timer. Its colour
 * alone told "on" from "off", and with a white or grey accent (the colours of a black-and-white
 * cover) the two looked the same. "On" now also has a soft round backdrop and a dot under the
 * icon, "off" is dimmed: the shape tells it whatever the colours are.
 */
@Composable
private fun ModeButton(
    on: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    animate: Boolean,
    size: Float = 1f,
    onClick: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    // off, it is still of the accent's family: it flows with the others when the colours flow
    val dim = androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.onSurfaceVariant, accent, 0.4f).copy(alpha = 0.6f)
    val k by androidx.compose.animation.core.animateFloatAsState(
        if (on) 1f else 0f,
        if (animate) androidx.compose.animation.core.tween(180) else androidx.compose.animation.core.snap(),
        label = "mode",
    )
    val state = if (on) tr("Включено") else tr("Выключено")
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(48.dp * size).semantics { stateDescription = state },
    ) {
        Box(Modifier.size(40.dp * size), contentAlignment = Alignment.Center) {
            Box(
                Modifier.matchParentSize()
                    .graphicsLayer { alpha = k }
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.2f)),
            )
            Swapping(icon, resize = false) { Icon(it, label, Modifier.size(24.dp * size), tint = androidx.compose.ui.graphics.lerp(dim, accent, k)) }
            Box(
                Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = 3.dp)
                    .size(4.dp)
                    .graphicsLayer { alpha = k; scaleX = k; scaleY = k }
                    .clip(CircleShape)
                    .background(accent),
            )
        }
    }
}

/**
 * Before a lyrics video: from which line to which, how it starts and ends. The video is then drawn in
 * the background, frame by frame ([app.malachite.player.record.VideoRender]).
 */
@Composable
private fun RecordDialog(t: TrackInfo, position: () -> Long, close: () -> Unit, showLyrics: () -> Unit) {
    val g = MalachiteApp.graph
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val settings by g.settings.state.collectAsState()
    var lyrics by remember { mutableStateOf<app.malachite.core.lyrics.Lyrics?>(null) }
    LaunchedEffect(t.path) { lyrics = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { g.library.loadLyrics(t) } }
    val offset = g.library.data.value.user(t.path).lyricsOffsetMs
    val lines = lyrics?.lines.orEmpty().filter { it.text.isNotBlank() }
    // where the song is now, kept up to date while the window is open
    val hereMs by androidx.compose.runtime.produceState(position()) { while (true) { value = position(); kotlinx.coroutines.delay(300) } }
    // the first and the last line of the video (-1: from where the song is now / to the end of the song)
    var from by remember(lines.size) { mutableStateOf(-1) }
    var to by remember(lines.size) { mutableStateOf(-1) }
    var choosingEnd by remember { mutableStateOf(false) }
    fun mmss(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)
    // a moment before the first line, so it comes in by itself; to the end of the last chosen line
    val fromMs = if (from < 0 || lines.isEmpty()) hereMs else (lines[from].startMs + offset - settings.recordLeadMs).coerceAtLeast(0)
    val toMs = if (to < 0 || lines.isEmpty()) t.durationMs else {
        val l = lines[to]
        val next = lines.getOrNull(to + 1)?.startMs
        ((l.endMs ?: next ?: (l.startMs + 4000)) + offset + settings.recordTailMs).coerceAtMost(if (t.durationMs > 0) t.durationMs else Long.MAX_VALUE)
    }
    val bad = toMs <= fromMs + 500
    app.malachite.player.ui.components.AlertDialog(
        onDismissRequest = close,
        title = { Text(tr("Видео с текстом")) },
        text = {
            Column {
                // which end is being chosen in the list below
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    app.malachite.player.ui.components.FilterChip(!choosingEnd, { choosingEnd = false }, label = { Text(tr("Начало: ") + if (from < 0) tr("сейчас") else mmss(lines[from].startMs)) })
                    app.malachite.player.ui.components.FilterChip(choosingEnd, { choosingEnd = true }, label = { Text(tr("Конец: ") + if (to < 0) tr("конец песни") else mmss(lines[to].startMs)) })
                }
                Row(
                    Modifier.fillMaxWidth().clickable { if (choosingEnd) to = -1 else from = -1 }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    androidx.compose.material3.RadioButton(if (choosingEnd) to == -1 else from == -1, { if (choosingEnd) to = -1 else from = -1 })
                    Text(
                        if (choosingEnd) tr("До конца песни") else tr("С того места, где песня сейчас") + " · " + mmss(hereMs),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (lines.isEmpty() || lyrics?.synced != true) Text(tr("У песни нет текста по времени: найдите его или отметьте строки сами («Синхронизация текста»)"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                val nowLine = lines.indexOfLast { it.startMs <= hereMs - offset }.coerceAtLeast(0)
                val list = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = (nowLine - 2).coerceAtLeast(0))
                androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().height(minOf(240.dp, (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.4f).dp)), state = list) {
                    items(lines.size) { i ->
                        val l = lines[i]
                        // the lines between the chosen ends are marked: what goes into the video
                        val inside = i >= (if (from < 0) nowLine else from) && (to < 0 || i <= to)
                        val picked = if (choosingEnd) to == i else from == i
                        Row(
                            Modifier.fillMaxWidth().clickable { if (choosingEnd) to = i else from = i }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            androidx.compose.material3.RadioButton(picked, { if (choosingEnd) to = i else from = i })
                            Text(mmss(l.startMs), style = app.malachite.player.ui.theme.LocalNumbers.current.labelMedium, modifier = Modifier.width(44.dp))
                            Text(
                                l.text, maxLines = 2, style = MaterialTheme.typography.bodyMedium,
                                color = if (inside) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            )
                        }
                    }
                }
                Text(
                    if (bad) tr("Конец раньше начала — выберите другую строку") else tr("Видео: с ${mmss(fromMs)} до ${mmss(toMs)} (${(toMs - fromMs) / 1000} с)"),
                    style = MaterialTheme.typography.titleSmall, color = if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 6.dp),
                )
                val firstWords = lines.firstOrNull()?.startMs?.plus(offset)
                if (firstWords != null && fromMs + 1000 < firstWords) Text(
                    tr("Слова начинаются только с ${mmss(firstWords)} — до этого в видео будет вступление с нотой"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary,
                )
                // a little more of the song around the chosen lines
                fun secs(ms: Int) = tr("%.1f с").format(ms / 1000f)
                // (only where a line was chosen: from «now» and to the end of the song there is nothing to add)
                SoftPlace(from >= 0) { Column {
                    Text(tr("Запас до первой строки: ") + secs(settings.recordLeadMs), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                    androidx.compose.material3.Slider(settings.recordLeadMs.toFloat(), { v -> g.settings.update { it.copy(recordLeadMs = (kotlin.math.round(v / 250f) * 250).toInt()) } }, valueRange = 0f..10_000f)
                } }
                SoftPlace(to >= 0) { Column {
                    Text(tr("Запас после последней строки: ") + secs(settings.recordTailMs), style = MaterialTheme.typography.labelLarge)
                    androidx.compose.material3.Slider(settings.recordTailMs.toFloat(), { v -> g.settings.update { it.copy(recordTailMs = (kotlin.math.round(v / 250f) * 250).toInt()) } }, valueRange = 0f..10_000f)
                } }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Плавно из черноты в начале"), Modifier.weight(1f))
                    androidx.compose.material3.Switch(settings.recordFadeIn, { v -> g.settings.update { it.copy(recordFadeIn = v) } })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Плавно в черноту в конце"), Modifier.weight(1f))
                    androidx.compose.material3.Switch(settings.recordFadeOut, { v -> g.settings.update { it.copy(recordFadeOut = v) } })
                }
                TextButton(onClick = { close(); showLyrics(); LyricsGuide.adjusting = true }) { Text(tr("Размер текста, место строки, сдвиг звука…")) }
                Text(tr("Кадров в секунду"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (f in listOf(30, 60, 90)) app.malachite.player.ui.components.FilterChip(settings.recordFps == f, { g.settings.update { it.copy(recordFps = f) } }, label = { Text("$f") })
                }
                Text(tr("Видео рисуется кадр за кадром в фоне, телефоном можно пользоваться; в конце придёт уведомление. 90 — самое плавное, 60 и 30 — меньше файл, их охотнее берут мессенджеры."), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            // without lines that go with the music there is nothing to make the video of
            androidx.compose.material3.Button(enabled = !bad && lyrics?.synced == true && lines.isNotEmpty(), onClick = {
                close()
                showLyrics()
                val start = fromMs
                val length = toMs - fromMs
                // the panel is measured first: its size and frame are what the video takes
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    val problem = app.malachite.player.record.VideoRender.start(ctx, t.path, start, length)
                    android.widget.Toast.makeText(ctx, problem ?: tr("Видео делается в фоне — придёт уведомление"), android.widget.Toast.LENGTH_LONG).show()
                }, 700)
            }) { Text(tr("Сделать видео")) }
        },
        dismissButton = { TextButton(onClick = close) { Text(tr("Отмена")) } },
    )
}

/** The synced lyrics of a song as they are read: [settled] once it is known whether there are any. */
@androidx.compose.runtime.Stable
private class SongLyrics {
    var value by mutableStateOf<app.malachite.core.lyrics.Lyrics?>(null)
    var settled by mutableStateOf(false)
}

@Composable
private fun rememberSyncedLyrics(t: TrackInfo): SongLyrics {
    val g = MalachiteApp.graph
    val timing by rememberOwn(t.path) { LyricsTiming(it) }
    // read ahead with the cover, they are there together with the song
    val kept = remember(t.path) { SongLyrics().also { k -> if (!g.library.isOnline(t.path)) SongAhead.ready(t.path)?.let { k.value = it.lyrics; k.settled = true } } }
    val saved by SongAhead.revision.collectAsState()
    LaunchedEffect(t.path, timing, saved) {
        kept.value = if (g.library.isOnline(t.path)) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { SongAhead.read(t.path).lyrics }
        kept.settled = true
    }
    return kept
}

/** Which words a song has and how they are timed: read again when that changes. */
internal data class LyricsTiming(val id: String?, val offsetMs: Long, val tempo: Float, val source: String?) {
    constructor(u: app.malachite.core.library.TrackUserData) : this(u.lyricsId, u.lyricsOffsetMs, u.lyricsTempo, u.lyricsSource)
}

/** The letters of the lines in the visualizer's place (sp): smaller than in the full lyrics, or as much bigger as set. */
private fun smallLyricsSize(s: app.malachite.player.data.AppSettings): Int =
    (s.lyricsFontSize * 0.72f * s.visualizerLyricsSize.coerceIn(0.5f, 2.5f)).toInt().coerceIn(10, 72)

/**
 * The lyrics in the visualizer's place: the very lines of the full lyrics (their font, colours, the
 * way they are filled, softened and moved), only smaller. A tap opens the full ones.
 */
@Composable
private fun MiniLyrics(t: TrackInfo, lyrics: app.malachite.core.lyrics.Lyrics, speed: Float, modifier: Modifier, position: () -> Long, open: () -> Unit) {
    val settings by MalachiteApp.graph.settings.state.collectAsState()
    val family = remember(settings.lyricsFont, settings.lyricsFontFile) { app.malachite.player.ui.theme.fontFamily(settings.lyricsFont, settings.lyricsFontFile) }
    // so that the line being sung (often of two rows) and its neighbours fit; as much bigger as set
    val look = remember(settings) { settings.copy(lyricsFontSize = smallLyricsSize(settings), lyricsAnchorShift = 0f) }
    // a tap between the lines or on the note opens the full lyrics too
    Box(modifier.fillMaxWidth().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClickLabel = tr("Показать текст"), onClick = open)) {
        if (settings.visualizerLyricsCome == app.malachite.player.data.LyricsCome.SCROLL) LyricsLines(t, lyrics, speed, position, look, family, small = open, around = settings.visualizerLyricsAround)
        else FlyingLyrics(t, lyrics, speed, position, look, family, settings.visualizerLyricsCome, open)
    }
}
