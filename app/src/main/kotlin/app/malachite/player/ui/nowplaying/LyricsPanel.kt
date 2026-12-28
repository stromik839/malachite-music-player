package app.malachite.player.ui.nowplaying

import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideOut
import androidx.compose.animation.slideIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.indication
import androidx.compose.foundation.gestures.detectTapGestures
import app.malachite.core.i18n.tr
import android.os.Build
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.text.drawText
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.malachite.core.library.TrackInfo
import app.malachite.core.lyrics.LyricLine
import app.malachite.core.lyrics.Lyrics
import app.malachite.core.lyrics.LyricsCleaner
import app.malachite.player.MalachiteApp
import app.malachite.player.data.LyricsAlign
import app.malachite.player.data.SongAhead
import app.malachite.player.ui.DialogRequest
import app.malachite.player.ui.LocalNavigator
import app.malachite.player.ui.Screen
import app.malachite.player.ui.components.rememberOwn
import app.malachite.player.ui.theme.fontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Lyrics of the current song. Lyrics are searched online only when this panel is opened
 * (the user tapped "lyrics") or the "find" button is pressed – never in the background.
 */
@Composable
fun LyricsPanel(t: TrackInfo, speed: Float = 1f, /** A tap beside the words of a line. */ onEmpty: () -> Unit = {}, pos: () -> Long) {
    val g = MalachiteApp.graph
    val nav = LocalNavigator.current
    val usual by g.settings.state.collectAsState()
    // a video keeps the look it was started with; while its look is being set, the video's own text size and line place
    val scene = LyricsGuide.LocalScene.current
    val settings = scene?.settings ?: if (!LyricsGuide.videoLook) usual else usual.copy(
        lyricsFontSize = usual.recordFontSize ?: usual.lyricsFontSize,
        lyricsAnchorShift = usual.recordAnchorShift ?: usual.lyricsAnchorShift,
    )
    val timing by rememberOwn(t.path) { LyricsTiming(it) }
    val noWords by rememberOwn(t.path) { it.noLyrics }
    // read ahead with the cover (SongAhead), they are there together with the song
    val ahead = remember(t.path) { if (scene != null || g.library.isOnline(t.path)) null else SongAhead.ready(t.path) }
    var lyrics by remember(t.path) { mutableStateOf(scene?.lyrics ?: ahead?.lyrics) }
    var loading by remember(t.path) { mutableStateOf(scene == null && ahead?.lyrics == null) }
    var searching by remember(t.path) { mutableStateOf(false) }
    var notFound by remember(t.path) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    var searchJob by remember(t.path) { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    var offline by remember(t.path) { mutableStateOf(false) }
    fun search() {
        searching = true
        notFound = false
        searchJob = scope.launch {
            app.malachite.player.data.Net.whenOnline({ offline = it }) {}
            val best = withContext(Dispatchers.IO) {
                runCatching {
                    // synced lyrics first; plain text only when no synced version exists
                    g.lyricsFinder.best(
                        t.displayTitle, t.displayArtist, t.album, t.durationMs,
                        LyricsCleaner.Options(removeAllParentheses = settings.lyricsRemoveAllParentheses),
                    )
                }.getOrNull()
            }
            if (best != null && best.lyrics.lines.isNotEmpty()) {
                // a song from the internet has no file to keep lyrics with: shown, not stored
                if (!g.library.isOnline(t.path)) withContext(Dispatchers.IO) { g.library.saveLyrics(t, best.lyrics, best.source) }
                lyrics = best.lyrics
            } else notFound = true
            searching = false
        }
    }

    val saved by SongAhead.revision.collectAsState()
    LaunchedEffect(t.path, timing, saved) {
        if (scene != null) return@LaunchedEffect
        if (lyrics == null) loading = true
        lyrics = if (g.library.isOnline(t.path)) lyrics else withContext(Dispatchers.IO) { SongAhead.read(t.path).lyrics }
        loading = false
        // (looked for once: it is read again after every change of the library)
        if (lyrics == null && settings.lyricsAutoSearch && !noWords && !searching && !notFound) search()
    }

    val found = lyrics
    // placing the line by the grid: a song without synced lyrics shows a made-up text instead
    val now = when {
        LyricsGuide.adjusting && (found == null || !found.synced || found.lines.isEmpty()) -> PanelState.DEMO
        // (read again after a shift of the timing they stay where they are)
        found != null && found.lines.isNotEmpty() -> PanelState.LINES
        loading -> PanelState.READING
        searching -> PanelState.SEARCHING
        else -> PanelState.NONE
    }
    app.malachite.player.ui.components.Swapping(now to found, Modifier.fillMaxSize(), align = Alignment.Center, key = { it.first }, resize = false) { (state, l) -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { when (state) {
        PanelState.DEMO -> {
            val family = remember(settings.lyricsFont, settings.lyricsFontFile) { fontFamily(settings.lyricsFont, settings.lyricsFontFile) }
            val demoLyrics = remember { LyricsGuide.demo() }
            LyricsLines(t, demoLyrics, speed, pos, settings, family, demo = true)
        }
        // (read in a moment; the dots are for a slow memory only, they flashed up at every new song)
        PanelState.READING -> {
            var slow by remember(t.path) { mutableStateOf(false) }
            LaunchedEffect(t.path) { kotlinx.coroutines.delay(400); slow = true }
            if (slow) app.malachite.player.ui.components.BusyDots()
        }
        PanelState.SEARCHING -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
            app.malachite.player.ui.components.BusyDots()
            Spacer(Modifier.height(8.dp))
            Text(if (offline) tr("Нет интернета. Поиск начнётся сам, как только появится связь.") else tr("Ищу текст «${t.displayTitle}»…"), textAlign = TextAlign.Center)
            // opened by mistake or simply too slow: the search can be dropped at any moment
            TextButton(onClick = { searchJob?.cancel(); searching = false; offline = false }) { Text(tr("Отмена")) }
        }
        PanelState.NONE -> BoxWithConstraints(contentAlignment = Alignment.Center) { Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // no lyrics: the cover keeps the place (an empty panel with two buttons looked broken), as big as the buttons leave it
            val side = minOf(this@BoxWithConstraints.maxHeight - 190.dp, 220.dp)
            if (side >= 72.dp) {
                app.malachite.player.ui.components.CoverImage(t, size = side, corner = 18.dp, sizePx = 600)
                Spacer(Modifier.height(4.dp))
            }
            Text(if (notFound) tr("Текст не найден автоматически") else if (noWords) tr("Отмечено: без текста") else tr("Текста пока нет"),
                style = MaterialTheme.typography.titleMedium)
            Button(onClick = { search() }) { Text(tr("Найти текст")) }
            if (!g.library.isOnline(t.path)) {
                TextButton(onClick = { nav.show(DialogRequest.FindLyrics(t)) }) { Text(tr("Выбрать вариант / вставить свой")) }
                TextButton(onClick = { g.library.setNoLyrics(t.path, true) }) { Text(tr("В песне нет слов")) }
            }
        } }
        PanelState.LINES -> if (l != null) {
            val family = remember(settings.lyricsFont, settings.lyricsFontFile) { fontFamily(settings.lyricsFont, settings.lyricsFontFile) }
            LyricsLines(t, l, speed, pos, settings, family, onEmpty = onEmpty)
        }
    } } }
}

/** The favourite lines: those the user marked; in an example, the third of every four. */
private fun marksOf(l: Lyrics, keys: List<String>, marked: Collection<String>): Set<String> =
    if (l.source == EXAMPLE_WORDS) keys.filterIndexed { i, _ -> i % 4 == 2 }.toSet() else marked.toSet()

/** What the lyrics panel shows. */
private enum class PanelState { DEMO, READING, SEARCHING, NONE, LINES }

@Composable
internal fun LyricsLines(
    t: TrackInfo,
    lFull: Lyrics,
    speed: Float,
    position: () -> Long,
    s: app.malachite.player.data.AppSettings,
    family: androidx.compose.ui.text.font.FontFamily,
    /** A made-up text shown only for placing the line: nothing in it is saved. */
    demo: Boolean = false,
    /** The small lyrics in the visualizer's place: nothing over them, and a tap on them does this. */
    small: (() -> Unit)? = null,
    /** Whether the lines before and after the one being sung are shown (the small lyrics can do without). */
    around: Boolean = true,
    onEmpty: () -> Unit = {},
) {
    val g = MalachiteApp.graph
    val nav = LocalNavigator.current
    val scene = LyricsGuide.LocalScene.current
    val rendering = scene != null
    val pos by rememberUpdatedState(position)
    // A line that is only a note ("♪", "(проигрыш)") is the player's own pause note written into the
    // text; with notes on it would show twice (the drawn one and the written one). Drop it and let
    // the gap it leaves carry the one drawn note. With notes off, keep it — it is the only sign then.
    val l = remember(lFull, s.lyricsPauseMode) {
        if (s.lyricsPauseMode == app.malachite.player.data.PauseNoteMode.OFF) lFull else lFull.withoutPauseLines()
    }
    val markedLines by rememberOwn(t.path) { it.markedLines }
    val lyricsTempo by rememberOwn(t.path) { it.lyricsTempo }
    // each line knows which repeat of its words it is: only the chosen one gets the mark
    val markKeys = remember(l) { app.malachite.core.lyrics.lineMarkKeys(l.lines.map { it.text }) }
    val marks = remember(markedLines, markKeys) { marksOf(l, markKeys, markedLines) }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val fontSize = s.lyricsFontSize * s.lyricsFont.size
    val textAlign = when (s.lyricsAlign) {
        LyricsAlign.CENTER -> TextAlign.Center
        LyricsAlign.START -> TextAlign.Start
        LyricsAlign.END -> TextAlign.End
    }
    if (!l.synced) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
                l.lines.forEach {
                    var lay by remember { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
                    Text(
                        it.text,
                        Modifier.fillMaxWidth().pointerInput(onEmpty) {
                            // the words themselves do nothing here; beside them is the empty place
                            detectTapGestures { at -> if (!onWords(lay, at, 0f, 3.dp.toPx(), 14.dp.toPx())) onEmpty() }
                        }.padding(vertical = 3.dp),
                        fontSize = (fontSize * 0.8f).sp, textAlign = textAlign, fontFamily = family, onTextLayout = { r -> lay = r },
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = { nav.push(Screen.LyricsSync(t.path)) }) { Text(tr("Текст без времени — синхронизировать")) }
            }
        }
        return
    }
    // The move to the next line starts a little before the line itself, so the line is already
    // in place and highlighted when it is sung (the animation is not sped up, it starts earlier).
    val leadMs = (s.lyricsAnim.ms * 0.6f * speed.coerceIn(0.25f, 3f)).toLong()
    // Derived states: this list is recomposed when the line changes, not on every frame.
    val active by remember(l, leadMs) { derivedStateOf { l.activeLineAhead(pos(), leadMs) } }
    val inGap by remember(l, leadMs) {
        derivedStateOf { val p = pos(); l.activeLineAhead(p, leadMs) == l.activeLine(p) && l.isInGap(p) }
    }
    // Breaks where only the music plays: a note takes the place of the line being sung there.
    // Each break is its own row between the lines, so the note sits where the music is.
    val noteMode = s.lyricsPauseMode
    val pauses = remember(l, noteMode) { if (noteMode != app.malachite.player.data.PauseNoteMode.OFF) l.pauses() else emptyList() }
    // a note that is always there takes over as soon as the words stop; one that appears waits a breath
    val appearMs = if (noteMode == app.malachite.player.data.PauseNoteMode.FILL) 250L else app.malachite.core.lyrics.Lyrics.PAUSE_APPEAR_MS
    val pause by remember(l, leadMs, pauses, appearMs) { derivedStateOf { l.pauseAt(pos(), pauses, leadMs, appearMs) } }
    // rows of the list: a line (its index) or a break (-1 - its index among the breaks)
    val rows = remember(l, pauses) {
        buildList {
            pauses.forEachIndexed { k, p -> if (p.after == -1) add(-1 - k) }
            l.lines.indices.forEach { i ->
                add(i)
                pauses.forEachIndexed { k, p -> if (p.after == i) add(-1 - k) }
            }
        }
    }
    val lineRow = remember(rows) { IntArray(l.lines.size).also { a -> rows.forEachIndexed { r, v -> if (v >= 0) a[v] = r } } }
    val focus = pause?.let { p -> rows.indexOf(-1 - pauses.indexOf(p)) } ?: if (active >= 0) lineRow[active] else -1
    val state = rememberLazyListState()
    val dragged by state.interactionSource.collectIsDraggedAsState()
    var lastUserScroll by remember { mutableLongStateOf(0L) }
    LaunchedEffect(dragged) { lastUserScroll = if (dragged || lastUserScroll != 0L) System.currentTimeMillis() else 0L }
    var panel by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var capsuleTop by remember { mutableFloatStateOf(Float.NaN) }
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { panel = it.boundsInRoot() }) {
        val density = LocalDensity.current
        val heightPx = constraints.maxHeight.toFloat()
        // a narrow panel (landscape, split screen): the capsule gets an icon instead of words
        val narrowPanel = maxWidth < 340.dp
        // The line being sung sits in the middle of the frame people see the lyrics in: from the
        // album line under "Сейчас играет" down to the top of the shift capsule (the capsule
        // covers the bottom of the panel, so the panel's own middle was too low). The setting
        // moves it higher or lower from there.
        // a rendered video takes the frame the screen had (its own window has no album line above)
        val (frameTop, frameBottom) = scene?.frame ?: if (small != null) 0f to heightPx else LyricsGuide.frame(panel, capsuleTop, heightPx, 24 * density.density)
        // the size of the panel, its frame and the part of it a video keeps
        androidx.compose.runtime.SideEffect {
            if (rendering || small != null) return@SideEffect
            val p = panel ?: return@SideEffect
            // from a low or a narrow place – a small window, a phone on its side – the video is as on a phone held
            // upright: a strip as wide and as low as that place would be no video
            if (heightPx < p.width * 0.8f || p.width < 300 * density.density) {
                val w = android.content.res.Resources.getSystem().displayMetrics.let { minOf(it.widthPixels, it.heightPixels) }
                val h = w * 6 / 5
                val at = h * (0.5f + (LyricsGuide.videoShift() ?: s.lyricsAnchorShift).coerceIn(-0.4f, 0.4f))
                val half = minOf(at, h - at)
                app.malachite.player.record.VideoRender.frameInPanel = 0f to h.toFloat()
                app.malachite.player.record.VideoRender.panelSize = android.util.Size(w, h)
                app.malachite.player.record.VideoRender.cropInPanel = android.graphics.Rect(0, (at - half).toInt(), w, (at + half).toInt())
                return@SideEffect
            }
            // the frame's top is the album line's baseline: the tails of its letters (у, д, р) hang
            // below it, so the video starts a little lower
            val tails = 10 * density.density
            // the same room above and below the line being sung, so it sits right in the middle of the
            // video (a video may have a place of its own for the line)
            val at = (LyricsGuide.videoShift() ?: s.lyricsAnchorShift).coerceIn(-0.4f, 0.4f)
            val anchor = (frameTop + (frameBottom - frameTop) * (0.5f + at)).coerceIn(0f, heightPx)
            val half = minOf(anchor - (frameTop + tails), frameBottom - anchor).coerceAtLeast(40 * density.density)
            app.malachite.player.record.VideoRender.frameInPanel = frameTop to frameBottom
            app.malachite.player.record.VideoRender.panelSize = android.util.Size(p.width.toInt(), heightPx.toInt())
            app.malachite.player.record.VideoRender.cropInPanel = android.graphics.Rect(0, (anchor - half).toInt(), p.width.toInt(), (anchor + half).toInt())
        }
        val shift = s.lyricsAnchorShift.coerceIn(-0.4f, 0.4f)
        val anchorPx = (frameTop + (frameBottom - frameTop) * (0.5f + shift)).coerceIn(0f, heightPx)
        // half of an ordinary line, so the first and the last line can reach the anchor too
        val halfLinePx = with(density) { (fontSize * 0.65f + 8f).dp.toPx() }
        LaunchedEffect(focus, anchorPx) {
            if (focus < 0) return@LaunchedEffect
            // the user scrolled by hand: do not pull the text away for a few seconds
            if (dragged || System.currentTimeMillis() - lastUserScroll < 3500) return@LaunchedEffect
            // (A scroll still running from the previous line is simply continued from where it is.
            // It used to make this line skip its scroll, and the next one jumped two lines at once.)
            fun delta(): Float? = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == focus }
                ?.let { it.offset - state.layoutInfo.viewportStartOffset + it.size / 2f - anchorPx }
            val d = delta()
            if (d != null) {
                if (s.lyricsAnim.ms == 0) state.scrollBy(d)
                else state.animateScrollBy(d, tween(durationMillis = s.lyricsAnim.ms + 100, easing = FastOutSlowInEasing))
            } else {
                // far away (after seeking): jump there, then put the line exactly on its place
                state.scrollToItem(focus)
                delta()?.let { state.scrollBy(it) }
            }
        }
        // A note that appears grows its row (and shrinks it when it goes): the lines around move
        // apart smoothly with it, and the line being sung stays in the middle – every change of
        // the row's height is made up for by scrolling (half of it for the row in the middle,
        // all of it for a row above it).
        // (The list may not be scrolled while it is being measured – that crashed the app – so the
        // shifts are gathered and made on the next frame.)
        val focusNow by rememberUpdatedState(focus)
        val noteHeights = remember(l) { HashMap<Int, Int>() }
        val noteScope = rememberCoroutineScope()
        val pendingShift = remember { floatArrayOf(0f, 0f) } // [shift, scheduled]
        fun noteSized(row: Int, h: Int) {
            val old = noteHeights.put(row, h) ?: return
            val d = h - old
            if (d == 0 || noteMode != app.malachite.player.data.PauseNoteMode.APPEAR) return
            if (row < state.firstVisibleItemIndex) return // above the screen: nothing on it moves
            val f = focusNow
            pendingShift[0] += when {
                row == f -> d / 2f
                row < f -> d.toFloat()
                else -> return
            }
            if (pendingShift[1] != 0f) return
            pendingShift[1] = 1f
            noteScope.launch {
                androidx.compose.runtime.withFrameNanos { }
                val shift = pendingShift[0]
                pendingShift[0] = 0f
                pendingShift[1] = 0f
                if (shift != 0f) state.dispatchRawDelta(shift)
            }
        }
        // in a video (and while its look is being set) the lines above look exactly like the ones below
        val video = rendering || LyricsGuide.videoLook
        LazyColumn(
            Modifier
                .fillMaxSize()
                // soft fade at the top and bottom edges instead of a hard cut
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    // not in a video: the fade is uneven (short at the top, long at the bottom), so the
                    // lines above looked darker than the ones below; the video's frame has its own edges
                    if (small != null || !video) drawRect(
                        if (small != null) (if (around) 0.2f else 0.06f).let { e -> Brush.verticalGradient(0f to Color.Transparent, e to Color.Black, 1f - e to Color.Black, 1f to Color.Transparent) }
                        else Brush.verticalGradient(0f to Color.Transparent, 0.12f to Color.Black, 0.8f to Color.Black, 1f to Color.Transparent),
                        blendMode = BlendMode.DstIn,
                    )
                },
            state = state,
            userScrollEnabled = small == null,
            // equal room above and below so the first and last lines can also reach the centre
            contentPadding = with(density) {
                PaddingValues(
                    top = (anchorPx - halfLinePx).coerceAtLeast(0f).toDp(),
                    bottom = (heightPx - anchorPx - halfLinePx).coerceAtLeast(0f).toDp(),
                )
            },
        ) {
            itemsIndexed(rows) { rowIndex, row ->
                if (row < 0) {
                    val p = pauses[-1 - row]
                    // sung past: the line after it has been reached
                    val past = pause != p && active > p.after
                    Box(Modifier.fillMaxWidth().onSizeChanged { noteSized(rows.indexOf(row), it.height) }) {
                        // softened by its distance from what is being sung, like the lines («Размываются»)
                        val noteBlur = if (s.lyricsPass == app.malachite.player.data.LyricsPass.BLUR && pause != p && focus >= 0)
                            minOf(kotlin.math.abs(rowIndex - focus), BlurBaker.STEPS) else 0
                        PauseNote(p, pause == p, past, noteMode, { pos() - l.offsetMs }, s, textAlign, noteBlur)
                    }
                    return@itemsIndexed
                }
                val i = row
                val line = l.lines[i]
                val next = l.lines.getOrNull(i + 1)?.startMs
                val isActive = i == active && !inGap && pause == null
                // only the line being coloured (word by word, or swept letter by letter) follows the position on every frame
                val sweeping = s.lyricsWordFill == app.malachite.player.data.WordFill.SWEEP
                val wordPos: (() -> Long)? = if (isActive && (line.words.isNotEmpty() || sweeping)) ({ pos() - l.offsetMs }) else null
                // in the small place a line of too many rows is written smaller, so that all of it is seen
                val look = if (small == null) s else rememberFitting(shownText(line), s, family, constraints.maxWidth - with(density) { 12.dp.roundToPx() }, (heightPx * 0.86f - 16 * density.density).toInt())
                LyricRow(
                    line, next, isActive,
                    // in a video the sung lines look exactly like the coming ones (colour, softness)
                    !video && (i < active || (i == active && (inGap || pause != null))), wordPos, look, textAlign, family,
                    doneMs = l.doneMs(i, leadMs),
                    // counted from what is being sung – a line or, in a break, its note – so the lines
                    // around a note playing are softened too
                    distance = if (focus >= 0) kotlin.math.abs(rowIndex - focus) else 0,
                    marked = app.malachite.core.lyrics.isLineMarked(markKeys.getOrElse(i) { "" }, marks),
                    hidden = !around && !isActive,
                    onEmpty = if (small != null) small else if (LyricsGuide.adjusting) ({}) else onEmpty,
                    onLongClick = {
                        // a favourite line: press and hold to mark it, again to take the mark away
                        if (small != null) small()
                        else if (!demo && !g.library.isOnline(t.path)) {
                            haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                            val now = g.library.toggleLineMark(t.path, markKeys.getOrElse(i) { "" })
                            app.malachite.player.widget.WidgetUpdater.requestUpdate(MalachiteApp.instance)
                            nav.toast(if (now) tr("Строка отмечена как любимая") else tr("Отметка снята"))
                        }
                    },
                ) {
                    if (small != null) small() else g.player.seekTo(line.startMs + l.offsetMs)
                }
            }
        }
        // the grid for placing the line: the frame, its diagonals, its middle and where the line goes
        if (LyricsGuide.adjusting && small == null) {
            val gridColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            val anchorColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.8f)
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val stroke = 2.dp.toPx()
                val mid = (frameTop + frameBottom) / 2f
                drawRect(gridColor, androidx.compose.ui.geometry.Offset(stroke / 2, frameTop), androidx.compose.ui.geometry.Size(w - stroke, frameBottom - frameTop), style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
                drawLine(gridColor, androidx.compose.ui.geometry.Offset(0f, frameTop), androidx.compose.ui.geometry.Offset(w, frameBottom), stroke)
                drawLine(gridColor, androidx.compose.ui.geometry.Offset(w, frameTop), androidx.compose.ui.geometry.Offset(0f, frameBottom), stroke)
                drawLine(gridColor, androidx.compose.ui.geometry.Offset(0f, mid), androidx.compose.ui.geometry.Offset(w, mid), stroke)
                if (kotlin.math.abs(anchorPx - mid) > 1f) {
                    drawLine(
                        anchorColor, androidx.compose.ui.geometry.Offset(0f, anchorPx), androidx.compose.ui.geometry.Offset(w, anchorPx), stroke,
                        pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(18f, 12f)),
                    )
                }
            }
        }
        // fine-tuning of the timing, in its own capsule so it never merges with the text
        // (its top is the bottom of the frame the line being sung is centred in)
        // (in a small window the room is the words')
        val capsule = !rendering && small == null && maxHeight >= 200.dp
        if (!capsule) androidx.compose.runtime.SideEffect { capsuleTop = Float.NaN }
        if (capsule) Surface(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).onGloballyPositioned { capsuleTop = it.positionInParent().y },
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            shadowElevation = 6.dp,
        ) {
            // the shift itself can be tapped and typed in (tapping ±0.1 s thirty times is no fun)
            var typing by remember { mutableStateOf(false) }
            val tight = PaddingValues(horizontal = 8.dp)
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { g.library.setLyricsOffset(t, l.offsetMs - 100) }, enabled = !demo, contentPadding = tight) { Text(tr("−0.1 с")) }
                TextButton(onClick = { typing = true }, enabled = !demo, contentPadding = tight) {
                    Text(
                        (if (l.offsetMs == 0L) tr("сдвиг 0") else tr("сдвиг %+.1f с").format(l.offsetMs / 1000f)) +
                            (if (lyricsTempo != 1f) tr(" · темп %.1f %%").format(lyricsTempo * 100) else ""),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                    )
                }
                TextButton(onClick = { g.library.setLyricsOffset(t, l.offsetMs + 100) }, enabled = !demo, contentPadding = tight) { Text(tr("+0.1 с")) }
                // a narrow panel (landscape, split screen) gets an icon instead of the words, so no
                // button of the capsule is squeezed into an empty sliver
                if (narrowPanel) {
                    androidx.compose.material3.IconButton(onClick = { nav.playerOpen = false; nav.push(Screen.SettingsLyrics) }) {
                        androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.TextFields, tr("Вид текста"))
                    }
                } else {
                    TextButton(onClick = { nav.playerOpen = false; nav.push(Screen.SettingsLyrics) }, contentPadding = tight) { Text(tr("Вид текста"), maxLines = 1, softWrap = false) }
                }
            }
            if (typing) OffsetDialog(
                l.offsetMs, onSet = { g.library.setLyricsOffset(t, it) }, onDismiss = { typing = false },
                tempo = lyricsTempo, onTempo = if (l.synced) ({ v -> g.library.setLyricsTempo(t, v) }) else null,
            )
        }
    }
}

/**
 * Whether [at] (in a row with the margins [left] and [top] around its text) is on the words of [lay] or no
 * further than [near] from them. An empty line has no words.
 */
private fun onWords(lay: androidx.compose.ui.text.TextLayoutResult?, at: androidx.compose.ui.geometry.Offset, left: Float, top: Float, near: Float): Boolean {
    if (lay == null) return true
    if (lay.layoutInput.text.text.isBlank()) return false
    val x = at.x - left
    val y = at.y - top
    return (0 until lay.lineCount).any { n -> x > lay.getLineLeft(n) - near && x < lay.getLineRight(n) + near && y > lay.getLineTop(n) - near && y < lay.getLineBottom(n) + near }
}

@Composable
private fun LyricRow(
    line: LyricLine,
    nextStartMs: Long?,
    isActive: Boolean,
    passed: Boolean,
    position: (() -> Long)?,
    s: app.malachite.player.data.AppSettings,
    align: TextAlign,
    family: androidx.compose.ui.text.font.FontFamily,
    /** When the line is sung through (Lyrics.doneMs): its colour is complete by then. */
    doneMs: Long,
    marked: Boolean = false,
    /** How many lines away from the one being sung (for "blurs"). */
    distance: Int = 0,
    /** Not shown at all (its place stays). */
    hidden: Boolean = false,
    onLongClick: () -> Unit = {},
    /** A tap in the row, but beside its words. */
    onEmpty: () -> Unit = {},
    onClick: () -> Unit,
) {
    val fontSize = s.lyricsFontSize * s.lyricsFont.size
    val animMs = s.lyricsAnim.ms
    val rendering = LyricsGuide.LocalScene.current != null
    val video = rendering || LyricsGuide.videoLook
    // Size and weight never change (that made the lines jump); the active line is scaled and
    // brightened smoothly instead.
    val pass = s.lyricsPass
    val scale by animateFloatAsState(
        // only "smaller and dimmer" changes the size; the other ways keep it
        if (isActive || !s.lyricsScaleActive || pass != app.malachite.player.data.LyricsPass.SHRINK) 1f else 0.9f,
        if (animMs == 0) snap() else spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = if (animMs < 400) Spring.StiffnessMediumLow else Spring.StiffnessLow),
        label = "lyricScale",
    )
    val dimAlpha = s.lyricsInactiveAlpha.coerceIn(0.15f, 0.9f)
    val alpha by animateFloatAsState(
        when {
            isActive -> 1f
            hidden -> 0f
            // in a video the lines above look like the ones below (the past ones were darker)
            passed && video -> dimAlpha
            passed -> when (pass) {
                app.malachite.player.data.LyricsPass.SLIDE -> dimAlpha
                app.malachite.player.data.LyricsPass.FADE -> dimAlpha * 0.35f
                else -> dimAlpha * 0.8f
            }
            else -> dimAlpha
        },
        if (animMs == 0) snap() else tween(durationMillis = (animMs * 0.75f).toInt(), easing = FastOutSlowInEasing),
        label = "lyricAlpha",
    )
    // A line that has just been sung gives its colour back softly while it dims (it used to turn white
    // at once, a flash at every change of line); a line lit up as a whole takes it as softly.
    val glow = animateFloatAsState(
        if (isActive) 1f else 0f,
        if (animMs == 0) snap() else tween(durationMillis = (animMs * 0.75f).toInt(), easing = FastOutSlowInEasing),
        label = "lyricGlow",
    )
    // "blurs": the further from the line being sung, the softer. Each step of softness is made
    // once into a small picture (BlurBaker) and that picture is drawn: blurring ten lines anew on
    // every frame took the phone's graphics 20 ms a frame – the screen went at 30–45 frames
    // instead of 90. A change of line glides from one step to the next. The position is read only
    // where the line is drawn: reading it here re-composed every line on every frame of the change.
    val blurStep = if (pass == app.malachite.player.data.LyricsPass.BLUR && !isActive) minOf(distance, BlurBaker.STEPS) else 0
    val blur = animateFloatAsState(
        blurStep.toFloat(),
        if (animMs == 0) snap() else tween(durationMillis = animMs, easing = FastOutSlowInEasing),
        label = "lyricBlur",
    )
    /** A line among the others, and the line being sung (it may have a colour of its own). */
    val idle = MaterialTheme.colorScheme.onSurface
    val lit = s.lyricsActiveColor?.let { Color(it.toInt()) } ?: idle
    val base = if (isActive) lit else idle
    // the sung part stands out from the waiting one (a grey accent of a black-and-white cover did
    // not: the line looked all one grey); a colour chosen in the settings is kept as it is
    val own = s.lyricsSungColor?.let { Color(it.toInt()) }
    val themeSung = MaterialTheme.colorScheme.primary
    val background = MaterialTheme.colorScheme.background
    val fill = remember(own, themeSung, base, background) {
        if (own != null) app.malachite.player.ui.theme.LyricFill(own, app.malachite.player.ui.theme.WAITING_ALPHA)
        else app.malachite.player.ui.theme.lyricFill(themeSung, base, background)
    }
    val sung = fill.sung
    // what a line has when its turn is over: the colour of the sung words, if there were any to colour
    val leaves = if (line.words.isNotEmpty() || s.lyricsWordFill == app.malachite.player.data.WordFill.SWEEP || s.lyricsWordFill == app.malachite.player.data.WordFill.LINE) sung else lit
    // The line being sung word by word: its words take their colour while they are sung. The
    // text is laid out once; on every frame only the colours are painted again (a new text with
    // new colours on every frame meant laying the line out 60 times a second, which a modest
    // phone felt).
    // "letter by letter": the colour runs through the whole line at an even pace (words timed or not)
    val sweep = isActive && position != null && s.lyricsWordFill == app.malachite.player.data.WordFill.SWEEP
    val wholeLine = isActive && s.lyricsWordFill == app.malachite.player.data.WordFill.LINE
    val fillWords = isActive && line.words.isNotEmpty() && position != null && !sweep && !wholeLine
    // where the colour was seen last: a line left in the middle (a seek) gives back only what it had
    val edge = remember(line) { app.malachite.core.lyrics.LineSweep.Edge() }
    val joined = remember(line) { if (line.words.isNotEmpty()) shownText(line) else "" }
    val wordRanges = remember(line) {
        var at = 0
        line.words.map { w -> (at until at + w.text.length).also { at += w.text.length + 1 } }
    }
    // (the same words whether it is its turn or not: nothing may move when that comes)
    val text = if (line.words.isNotEmpty()) joined else line.text
    val dim = base.copy(alpha = fill.waitingAlpha)
    // a favourite line gets its mark under (or behind) the words, drawn line by line of the text
    val markColor = s.lineMarkColor?.let { Color(it.toInt()) } ?: MaterialTheme.colorScheme.primary
    var layout by remember { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
    // the blurred pictures of this line, one per step, for its present layout
    val baked = remember(layout) { androidx.compose.runtime.mutableStateMapOf<Int, BlurredLine>() }
    val density = LocalDensity.current
    val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
    if (blurStep > 0) LaunchedEffect(layout, blurStep) {
        val lay = layout ?: return@LaunchedEffect
        if (baked[blurStep] != null) return@LaunchedEffect
        // the text is drawn here, on the main thread (its paint is the screen's); blurred on another
        val made = BlurBaker.draw(lay, blurStep, density, direction) ?: return@LaunchedEffect
        // (a video waits for it: its frames have no hurry, and every one of them looks as it should)
        if (rendering) BlurBaker.blur(made, blurStep, density.density)
        else withContext(Dispatchers.Default) { BlurBaker.blur(made, blurStep, density.density) }
        // the step and its neighbours are enough for the glide between lines
        baked.keys.filter { kotlin.math.abs(it - blurStep) > 1 }.forEach { baked.remove(it) }
        baked[blurStep] = made
    }
    // where each word is, once per layout (a word broken over two rows gets a box on each)
    val wordBoxes = remember(layout, fillWords) {
        val lay = layout
        if (!fillWords || lay == null || lay.layoutInput.text.text != joined) emptyList()
        else wordRanges.map { r ->
            if (r.isEmpty()) emptyList()
            else {
                val first = lay.getLineForOffset(r.first)
                val last = lay.getLineForOffset(r.last)
                (first..last).map { n ->
                    val from = maxOf(r.first, lay.getLineStart(n))
                    val to = minOf(r.last + 1, lay.getLineEnd(n))
                    lay.getPathForRange(from, to).getBounds()
                }
            }
        }
    }
    /** The colour of the blurred pictures of the line: it comes to its turn with its words waiting and leaves it with them sung. */
    fun softColor(k: Float) = lerp(idle, if (isActive && (sweep || fillWords)) dim else if (isActive && !wholeLine) lit else leaves, k)
    // Only the words themselves are the line: a tap beside a short one is a tap on the empty place.
    val sidePad = if (video) 24.dp else 6.dp
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val tapNow by rememberUpdatedState(onClick)
    val holdNow by rememberUpdatedState(onLongClick)
    val besideNow by rememberUpdatedState(onEmpty)
    val hiddenNow by rememberUpdatedState(hidden)
    Box(
        Modifier.fillMaxWidth().then(app.malachite.player.ui.components.A11yGroup)
            .indication(press, androidx.compose.material3.ripple())
            .semantics(mergeDescendants = true) {
                this.onClick { tapNow(); true }
                this.onLongClick { holdNow(); true }
            }
            .pointerInput(Unit) {
                val near = 14.dp.toPx()
                fun onWords(at: androidx.compose.ui.geometry.Offset) = !hiddenNow && onWords(layout, at, sidePad.toPx(), 8.dp.toPx(), near)
                detectTapGestures(
                    onPress = { at ->
                        if (onWords(at)) {
                            val p = androidx.compose.foundation.interaction.PressInteraction.Press(at)
                            press.emit(p)
                            press.emit(if (tryAwaitRelease()) androidx.compose.foundation.interaction.PressInteraction.Release(p) else androidx.compose.foundation.interaction.PressInteraction.Cancel(p))
                        }
                    },
                    onLongPress = { if (onWords(it)) holdNow() },
                    onTap = { if (onWords(it)) tapNow() else besideNow() },
                )
            }
            .padding(vertical = 8.dp, horizontal = sidePad),
    ) {
        // the mark of a favourite line: its own layer, softened together with the words
        // (drawn with the words it stayed sharp over their ready blurred picture)
        if (marked) Box(
            Modifier.matchParentSize().graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.alpha = alpha
                transformOrigin = TransformOrigin(
                    when (align) {
                        TextAlign.Center -> 0.5f
                        TextAlign.End -> 1f
                        else -> 0f
                    },
                    0.5f,
                )
                if (Build.VERSION.SDK_INT >= 31) {
                    val v = blur.value
                    renderEffect = if (v > 0.01f) LineBlur.effect((v * BlurBaker.STEP_DP).dp.toPx()) else null
                    clip = false
                }
            }.drawBehind {
                val lay = layout
                if (lay != null) drawLineMark(lay, s.lineMarkStyle, markColor, s.lineMarkThickness.dp.toPx())
            },
        )
        Text(
            text,
            onTextLayout = { layout = it },
            modifier = Modifier.fillMaxWidth()
                .graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.alpha = alpha
                // the dimmed lines take their alpha in each drawing, not through a picture of their own:
                // ten lines, each drawn into an extra picture on every frame, were work for the graphics
                compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                // blurred by the graphics only while its picture is still being made
                if (Build.VERSION.SDK_INT >= 31) {
                    val v = blur.value
                    renderEffect = if (v > 0.01f && !BlurBaker.ready(baked, v)) LineBlur.effect((v * BlurBaker.STEP_DP).dp.toPx()) else null
                    clip = false
                }
                transformOrigin = TransformOrigin(
                    when (align) {
                        TextAlign.Center -> 0.5f
                        TextAlign.End -> 1f
                        else -> 0f
                    },
                    0.5f,
                )
            }.drawWithContent {
                // a blurred line: its ready pictures (two of them while it glides between steps)
                val v = blur.value
                if (v <= 0.01f || !BlurBaker.ready(baked, v)) {
                    drawContent()
                    return@drawWithContent
                }
                val lo = kotlin.math.floor(v).toInt()
                val hi = kotlin.math.ceil(v).toInt()
                val t = v - lo
                if (lo == 0) {
                    // from the sharp line: the text itself fades as the first step comes in
                    drawContext.canvas.saveLayer(
                        androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height),
                        androidx.compose.ui.graphics.Paint().apply { this.alpha = 1f - t },
                    )
                    drawContent()
                    drawContext.canvas.restore()
                } else BlurBaker.drawStep(this, baked[lo], 1f - t, softColor(glow.value))
                if (hi != lo) BlurBaker.drawStep(this, baked[hi], t, softColor(glow.value))
            }.drawWithContent {
                val lay = layout
                val read = position
                val k = glow.value
                val soft = fontSize.sp.toPx() * 0.9f
                val overhang = fontSize.sp.toPx() * 0.08f
                if (sweep && lay != null && read != null && lay.layoutInput.text.text == text) {
                    // it was one of the lines around and lights up as the one whose words are waiting: without a dip between
                    drawText(lay, color = lerp(idle, dim, k))
                    app.malachite.core.lyrics.LineSweep.edge(text, line, read(), doneMs, s.lyricsWordPace, edge)
                    sweepLine(lay, edge, sung, soft, overhang)
                    return@drawWithContent
                }
                if (!fillWords || lay == null || read == null || wordBoxes.size != line.words.size) {
                    if (!isActive && k > 0.01f && lay != null && s.lyricsWordFill == app.malachite.player.data.WordFill.SWEEP && edge.share < 1f && edge.from < text.length) {
                        // left before its end: what had no colour yet comes up to the lines around, the rest goes down to them
                        drawText(lay, color = lerp(idle, dim, k))
                        sweepLine(lay, edge, sung, soft, overhang, k)
                        return@drawWithContent
                    }
                    if (isActive && lit != idle && lay != null && k < 1f) drawText(lay, color = lerp(idle, lit, k)) else drawContent()
                    if ((wholeLine || !isActive) && k > 0.01f && lay != null) drawText(lay, color = leaves, alpha = k)
                    return@drawWithContent
                }
                // read here, in drawing: a new position repaints the line, nothing is laid out again
                val pos = read()
                val reach = fontSize.sp.toPx() * 0.08f
                line.words.indices.forEach { i ->
                    val p = app.malachite.player.data.wordFillProgress(line, i, pos, nextStartMs, s.lyricsWordFill, doneMs)
                    val color = lerp(lerp(idle, dim, k), sung, p)
                    wordBoxes[i].forEach { b ->
                        clipRect(b.left - reach, b.top, b.right + reach, b.bottom) { drawText(lay, color = color) }
                    }
                }
            },
            color = if (fillWords || sweep) dim else base,
            fontSize = fontSize.sp,
            fontWeight = if (s.lyricsBold) FontWeight.Bold else FontWeight.Medium,
            textAlign = align,
            fontFamily = family,
            lineHeight = (fontSize * 1.3f).sp,
        )
    }
}

/**
 * "Letter by letter, with a soft edge" ([app.malachite.core.lyrics.LineSweep]): what stands before [edge] has the
 * sung colour, what it runs through – a word, or the whole line over all its rows – takes it up to the edge,
 * fading out over about one letter ([soft]). It sets off from before the first letter and goes on until it is past
 * the last one, always at one speed: so a word begins with nothing coloured and ends with all of it, without a
 * leap at either end. A right-to-left row is coloured from the right. The waiting text is already drawn.
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.sweepLine(
    lay: androidx.compose.ui.text.TextLayoutResult,
    edge: app.malachite.core.lyrics.LineSweep.Edge,
    sung: Color,
    soft: Float,
    overhang: Float,
    alpha: Float = 1f,
) {
    val n = lay.layoutInput.text.length
    if (n == 0 || (edge.from == 0 && edge.share <= 0f)) return
    if (edge.from >= n || (edge.from == 0 && edge.to >= n && edge.share >= 1f)) { drawText(lay, color = sung, alpha = alpha); return }
    /** The left and the right end of the characters [a] until [b] of [row]: of all of it, those of the row itself. */
    fun left(row: Int, a: Int, b: Int) = if (a <= lay.getLineStart(row) && b >= lay.getLineEnd(row, visibleEnd = true)) minOf(lay.getLineLeft(row), lay.getLineRight(row)) else minOf(lay.getBoundingBox(a).left, lay.getBoundingBox(b - 1).left)
    fun right(row: Int, a: Int, b: Int) = if (a <= lay.getLineStart(row) && b >= lay.getLineEnd(row, visibleEnd = true)) maxOf(lay.getLineLeft(row), lay.getLineRight(row)) else maxOf(lay.getBoundingBox(a).right, lay.getBoundingBox(b - 1).right)
    // the way of the edge, over all the rows it has to go through
    var way = 0f
    for (row in 0 until lay.lineCount) {
        val a = maxOf(edge.from, lay.getLineStart(row))
        val b = minOf(edge.to, lay.getLineEnd(row, visibleEnd = true))
        if (b > a) way += right(row, a, b) - left(row, a, b) + soft
    }
    var gone = edge.share * way
    for (row in 0 until lay.lineCount) {
        val start = lay.getLineStart(row)
        val end = lay.getLineEnd(row, visibleEnd = true)
        val top = lay.getLineTop(row)
        val bottom = lay.getLineBottom(row)
        val rowLeft = minOf(lay.getLineLeft(row), lay.getLineRight(row)) - overhang
        val rowRight = maxOf(lay.getLineLeft(row), lay.getLineRight(row)) + overhang
        if (end <= edge.from) { clipRect(rowLeft, top, rowRight, bottom) { drawText(lay, color = sung, alpha = alpha) }; continue }
        if (start > edge.from && gone <= 0f) return
        val a = maxOf(edge.from, start)
        val b = minOf(edge.to, end)
        val rtl = lay.getBidiRunDirection(a) == androidx.compose.ui.text.style.ResolvedTextDirection.Rtl
        // the words of this row that are sung already
        if (a > start) {
            val x = if (rtl) lay.getBoundingBox(a).right else lay.getBoundingBox(a).left
            clipRect(if (rtl) x else rowLeft, top, if (rtl) rowRight else x, bottom) { drawText(lay, color = sung, alpha = alpha) }
        }
        if (b <= a) return
        val l = left(row, a, b)
        val r = right(row, a, b)
        val long = r - l + soft
        clipRect(l - overhang, top, r + overhang, bottom) {
            if (gone >= long) drawText(lay, color = sung, alpha = alpha)
            else if (gone > 0f) {
                val clear = sung.copy(alpha = 0f)
                val brush = if (rtl) androidx.compose.ui.graphics.Brush.horizontalGradient(0f to clear, 1f to sung, startX = r - gone, endX = r - gone + soft)
                else androidx.compose.ui.graphics.Brush.horizontalGradient(0f to sung, 1f to clear, startX = l + gone - soft, endX = l + gone)
                drawText(lay, brush = brush, alpha = alpha)
            }
        }
        gone -= long
    }
}

/** The mark of a favourite line: a line under every row of the text, a marker behind it, or both. */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawLineMark(
    layout: androidx.compose.ui.text.TextLayoutResult,
    style: app.malachite.player.data.LineMarkStyle,
    color: Color,
    thickness: Float,
) {
    val pad = 4.dp.toPx()
    for (n in 0 until layout.lineCount) {
        val left = layout.getLineLeft(n)
        val right = layout.getLineRight(n)
        if (right <= left) continue
        val top = layout.getLineTop(n)
        val bottom = layout.getLineBottom(n)
        val baseline = layout.getLineBaseline(n)
        if (style != app.malachite.player.data.LineMarkStyle.UNDERLINE) {
            val h = bottom - top
            drawRoundRect(
                color.copy(alpha = 0.28f),
                topLeft = androidx.compose.ui.geometry.Offset(left - pad, top + h * 0.12f),
                size = androidx.compose.ui.geometry.Size(right - left + pad * 2, h * 0.8f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(pad, pad),
            )
        }
        if (style != app.malachite.player.data.LineMarkStyle.MARKER) {
            val y = baseline + thickness * 1.2f
            drawRoundRect(
                color,
                topLeft = androidx.compose.ui.geometry.Offset(left, y),
                size = androidx.compose.ui.geometry.Size(right - left, thickness),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(thickness / 2, thickness / 2),
            )
        }
    }
}

/**
 * The note grows and shrinks a little ([beat]) and rocks ([sway], -1…1) while its break is played. Only
 * drawn so: as a setting of the layer, changed on every frame, it made Compose tell the accessibility
 * services ten times a second that things had moved, and the lyrics stopped for a moment each time.
 */
private fun Modifier.breathing(beat: androidx.compose.runtime.State<Float>?, sway: androidx.compose.runtime.State<Float>? = null): Modifier =
    if (beat == null && sway == null) this else drawWithContent {
        val b = beat?.value ?: 1f
        val k = sway?.value ?: 0f
        val down = k * 3.dp.toPx()
        withTransform({
            translate(0f, down)
            rotate(k * 8f)
            scale(b, b)
        }) { this@drawWithContent.drawContent() }
    }

/** What is written of a line: its words as they were timed, or the line as it is. */
private fun shownText(line: LyricLine): String = if (line.words.isNotEmpty()) line.words.joinToString(" ") { it.text } else line.text

/** [s] with letters as big as set, or as much smaller as it takes for all of [text] to stand in [width] × [height] pixels. */
@Composable
private fun rememberFitting(text: String, s: app.malachite.player.data.AppSettings, family: androidx.compose.ui.text.font.FontFamily, width: Int, height: Int): app.malachite.player.data.AppSettings {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer(cacheSize = 2)
    // measured in the very style the row is written in: what it takes from around (its letters stand half a point
    // apart) made a line that just fitted one row here take two there, and the second one was cut off
    val around = androidx.compose.material3.LocalTextStyle.current
    return remember(text, s, family, width, height, around) {
        fun stands(sp: Int): Boolean {
            val f = sp * s.lyricsFont.size
            val style = around.merge(fontSize = f.sp, lineHeight = (f * 1.3f).sp, fontFamily = family, fontWeight = if (s.lyricsBold) FontWeight.Bold else FontWeight.Medium)
            val lay = measurer.measure(text, style, constraints = androidx.compose.ui.unit.Constraints(maxWidth = width.coerceAtLeast(1)))
            // no row too many, and no word broken in two
            return lay.size.height <= height && lay.multiParagraph.minIntrinsicWidth <= width
        }
        if (stands(s.lyricsFontSize)) return@remember s
        var least = 9
        var most = s.lyricsFontSize
        while (most - least > 1) {
            val mid = (least + most) / 2
            if (stands(mid)) least = mid else most = mid
        }
        s.copy(lyricsFontSize = least)
    }
}

/** From where the line [k] of the song flies in: across and down, -1…1 (see [LyricsCome]). */
private fun side(k: Int, come: app.malachite.player.data.LyricsCome): androidx.compose.ui.geometry.Offset = when (come) {
    app.malachite.player.data.LyricsCome.SIDES -> androidx.compose.ui.geometry.Offset(if (k % 2 == 0) -1f else 1f, 0f)
    // never twice from one side, and in no order one could learn
    app.malachite.player.data.LyricsCome.AROUND -> AROUND[(k * 3 + k / 4).mod(AROUND.size)]
    else -> androidx.compose.ui.geometry.Offset(0f, 1f)
}

private val AROUND = listOf(
    androidx.compose.ui.geometry.Offset(-1f, 0f), androidx.compose.ui.geometry.Offset(0.7f, 1f), androidx.compose.ui.geometry.Offset(0f, -1f), androidx.compose.ui.geometry.Offset(1f, 0f),
    androidx.compose.ui.geometry.Offset(-0.7f, 1f), androidx.compose.ui.geometry.Offset(0.7f, -1f), androidx.compose.ui.geometry.Offset(0f, 1f), androidx.compose.ui.geometry.Offset(-0.7f, -1f),
)

/**
 * The lines of the song one at a time in the visualizer's place: each flies in from its side a moment
 * before it is sung, takes its colour word by word just as in the full lyrics, and flies on when the
 * next one comes. There are no other lines around it. A line too long for the place is written smaller.
 */
@Composable
internal fun FlyingLyrics(
    t: TrackInfo, lFull: Lyrics, speed: Float, position: () -> Long, s: app.malachite.player.data.AppSettings,
    family: androidx.compose.ui.text.font.FontFamily, come: app.malachite.player.data.LyricsCome, open: () -> Unit,
) {
    val pos by rememberUpdatedState(position)
    val noteMode = s.lyricsPauseMode
    val l = remember(lFull, noteMode) { if (noteMode == app.malachite.player.data.PauseNoteMode.OFF) lFull else lFull.withoutPauseLines() }
    val markedLines by rememberOwn(t.path) { it.markedLines }
    val markKeys = remember(l) { app.malachite.core.lyrics.lineMarkKeys(l.lines.map { it.text }) }
    val marks = remember(markedLines, markKeys) { marksOf(l, markKeys, markedLines) }
    // as fast as the lines of the full lyrics change («Прокрутка и смена строки»)
    val fly = when (s.lyricsAnim) {
        app.malachite.player.data.LyricsAnim.OFF -> 0
        app.malachite.player.data.LyricsAnim.FAST -> 300
        app.malachite.player.data.LyricsAnim.NORMAL -> 460
        app.malachite.player.data.LyricsAnim.SLOW -> 760
    }
    val leadMs = (fly * 0.7f * speed.coerceIn(0.25f, 3f)).toLong()
    val active by remember(l, leadMs) { derivedStateOf { l.activeLineAhead(pos(), leadMs) } }
    val inGap by remember(l, leadMs) { derivedStateOf { val p = pos(); l.activeLineAhead(p, leadMs) == l.activeLine(p) && l.isInGap(p) } }
    val pauses = remember(l, noteMode) { if (noteMode != app.malachite.player.data.PauseNoteMode.OFF) l.pauses() else emptyList() }
    val pause by remember(l, leadMs, pauses) { derivedStateOf { l.pauseAt(pos(), pauses, leadMs, 250L) } }
    // a line (its number), a break (-2 and down), or nothing yet (-1)
    val now = pause?.let { -2 - pauses.indexOf(it) } ?: active
    // they fly in from the very edge of the screen, but not over the cover above or the name below
    BoxWithConstraints(Modifier.fillMaxSize().drawWithContent { clipRect(-24.dp.toPx(), 0f, size.width + 24.dp.toPx(), size.height) { this@drawWithContent.drawContent() } }) {
        val width = constraints.maxWidth - with(LocalDensity.current) { 12.dp.roundToPx() }
        val height = constraints.maxHeight - with(LocalDensity.current) { 16.dp.roundToPx() }
        app.malachite.player.ui.components.Instead(
            now, Modifier.fillMaxSize(), Alignment.Center, always = true,
            move = { _, to ->
                if (fly == 0) app.malachite.player.ui.components.Movement(androidx.compose.animation.EnterTransition.None, androidx.compose.animation.ExitTransition.None)
                else {
                    val from = side((to as Int).coerceAtLeast(0), come)
                    // a little past its place and back, like a thing that has weight
                    val land = spring(dampingRatio = 0.72f, stiffness = 210f * (460f / fly) * (460f / fly), visibilityThreshold = androidx.compose.ui.unit.IntOffset(1, 1))
                    app.malachite.player.ui.components.Movement(
                        slideIn(land) { androidx.compose.ui.unit.IntOffset((from.x * it.width * 0.75f).toInt(), (from.y * it.height * 0.95f).toInt()) } +
                            fadeIn(tween(fly / 2)) + scaleIn(tween(fly, easing = FastOutSlowInEasing), 0.82f),
                        // the line before makes way to the other side
                        slideOut(tween(fly * 2 / 3, easing = FastOutSlowInEasing)) { androidx.compose.ui.unit.IntOffset((-from.x * it.width * 0.35f).toInt(), (-from.y * it.height * 0.5f).toInt()) } +
                            fadeOut(tween(fly / 2)) + scaleOut(tween(fly / 2), 0.9f),
                    )
                }
            },
        ) { k ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (k <= -2) pauses.getOrNull(-2 - k)?.let { PauseNote(it, k == now, false, noteMode, { pos() - l.offsetMs }, s, TextAlign.Center) }
                else l.lines.getOrNull(k)?.let { line ->
                    val look = rememberFitting(shownText(line), s, family, width, height)
                    val isActive = k == now && !inGap
                    val sweeping = s.lyricsWordFill == app.malachite.player.data.WordFill.SWEEP
                    LyricRow(
                        line, l.lines.getOrNull(k + 1)?.startMs, isActive, false,
                        if (isActive && (line.words.isNotEmpty() || sweeping)) ({ pos() - l.offsetMs }) else null,
                        look, TextAlign.Center, family,
                        marked = app.malachite.core.lyrics.isLineMarked(markKeys.getOrElse(k) { "" }, marks),
                        doneMs = l.doneMs(k, leadMs), onLongClick = open, onEmpty = open, onClick = open,
                    )
                }
            }
        }
    }
}

/** One step of a blurred line: a small picture of its letters (white, tinted when drawn) and the margin the blur spreads into. */
private class BlurredLine(val image: androidx.compose.ui.graphics.ImageBitmap, val pad: Float)

/**
 * The blurred lines of "blurs", made once per step instead of on every frame: the line's letters
 * are drawn at half size into a picture, the picture is blurred by three box blurs (as good as
 * a Gaussian to the eye) and then drawn stretched back – cheap for the graphics, and the same on
 * every Android version. Only the shape of the letters is kept: the colour comes when drawing,
 * so a change of theme colours does not make them again.
 */
private object BlurBaker {
    /** How many steps of softness there are, and how much each adds (as the effect had: 1.4 dp). */
    const val STEPS = 4
    const val STEP_DP = 1.4f
    private const val SCALE = 0.5f

    /** Whether the pictures for blur position [v] are ready (the one or two steps it is between). */
    fun ready(baked: Map<Int, BlurredLine>, v: Float): Boolean {
        val lo = kotlin.math.floor(v).toInt()
        val hi = kotlin.math.ceil(v).toInt()
        return (lo == 0 || baked[lo] != null) && (hi == 0 || baked[hi] != null)
    }

    /** The letters of [lay], at half size, with room around them for the blur (main thread). */
    fun draw(
        lay: androidx.compose.ui.text.TextLayoutResult,
        step: Int,
        density: androidx.compose.ui.unit.Density,
        direction: androidx.compose.ui.unit.LayoutDirection,
    ): BlurredLine? = runCatching {
        val pad = kotlin.math.ceil(sigma(step, density.density) * 3f)
        val w = ((lay.size.width + 2 * pad) * SCALE).toInt().coerceAtLeast(1)
        val h = ((lay.size.height + 2 * pad) * SCALE).toInt().coerceAtLeast(1)
        if (w.toLong() * h > 4_000_000L) return null
        val image = androidx.compose.ui.graphics.ImageBitmap(w, h, androidx.compose.ui.graphics.ImageBitmapConfig.Argb8888)
        androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(
            density, direction, androidx.compose.ui.graphics.Canvas(image), androidx.compose.ui.geometry.Size(w.toFloat(), h.toFloat()),
        ) {
            scale(SCALE, SCALE, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                translate(pad, pad) { drawText(lay, color = Color.White) }
            }
        }
        BlurredLine(image, pad)
    }.getOrNull()

    /** The blur of a step in screen pixels, as Android turns a radius into one (radius × 0.577 + 0.5). */
    private fun sigma(step: Int, density: Float) = step * STEP_DP * density * 0.57735f + 0.5f

    /** Blurs the letters of [line] in place: only their shape (alpha), three box blurs each way. */
    fun blur(line: BlurredLine, step: Int, density: Float) {
        val bmp = line.image.asAndroidBitmap()
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val a = IntArray(w * h) { px[it] ushr 24 }
        val tmp = IntArray(w * h)
        for (r in boxes(sigma(step, density) * SCALE)) {
            if (r <= 0) continue
            boxPass(a, tmp, w, h, r, horizontal = true)
            boxPass(tmp, a, w, h, r, horizontal = false)
        }
        for (i in px.indices) px[i] = (a[i].coerceIn(0, 255) shl 24) or 0xFFFFFF
        bmp.setPixels(px, 0, w, 0, 0, w, h)
    }

    /** The half-widths of three box blurs that together blur like a Gaussian of [sigma]. */
    private fun boxes(sigma: Float): IntArray {
        val ideal = kotlin.math.sqrt(12f * sigma * sigma / 3f + 1f)
        var wl = kotlin.math.floor(ideal).toInt()
        if (wl % 2 == 0) wl--
        val wu = wl + 2
        val m = Math.round((12f * sigma * sigma - 3 * wl * wl - 4 * 3 * wl - 3 * 3) / (-4f * wl - 4f))
        return IntArray(3) { i -> ((if (i < m) wl else wu) - 1) / 2 }
    }

    /** One box blur of half-width [r] along rows or columns: a running sum, edges counted as empty. */
    private fun boxPass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val len = if (horizontal) w else h
        val stride = if (horizontal) 1 else w
        val div = 2 * r + 1
        for (l in 0 until lines) {
            val start = if (horizontal) l * w else l
            var sum = 0
            for (k in -r..r) if (k in 0 until len) sum += src[start + k * stride]
            for (k in 0 until len) {
                dst[start + k * stride] = sum / div
                val out = k - r
                val inn = k + r + 1
                if (out >= 0) sum -= src[start + out * stride]
                if (inn < len) sum += src[start + inn * stride]
            }
        }
    }

    /** Draws one ready step at [alpha], in [color], stretched back to the line's size. */
    fun drawStep(scope: androidx.compose.ui.graphics.drawscope.DrawScope, line: BlurredLine?, alpha: Float, color: Color) {
        if (line == null || alpha <= 0.001f) return
        val pad = line.pad
        scope.drawImage(
            line.image,
            srcOffset = androidx.compose.ui.unit.IntOffset.Zero,
            srcSize = androidx.compose.ui.unit.IntSize(line.image.width, line.image.height),
            dstOffset = androidx.compose.ui.unit.IntOffset(-pad.toInt(), -pad.toInt()),
            dstSize = androidx.compose.ui.unit.IntSize((line.image.width / SCALE).toInt(), (line.image.height / SCALE).toInt()),
            alpha = alpha,
            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(color, BlendMode.SrcIn),
            filterQuality = androidx.compose.ui.graphics.FilterQuality.Low,
        )
    }
}

/**
 * Blur effects by whole pixels, made once: used only for the moment a line's blurred picture is
 * still being made (see BlurBaker).
 */
private object LineBlur {
    private val made = HashMap<Int, androidx.compose.ui.graphics.RenderEffect>()

    fun effect(px: Float): androidx.compose.ui.graphics.RenderEffect? {
        val r = Math.round(px)
        if (r < 1) return null
        return made.getOrPut(r) { androidx.compose.ui.graphics.BlurEffect(r.toFloat(), r.toFloat(), androidx.compose.ui.graphics.TileMode.Decal) }
    }
}

/** How long a note takes to grow into its row (and to go). */
private const val PAUSE_GROW_MS = 380

/** The shape of the note: one head and a flag (drawn, so it can be filled from the bottom). */
private fun notePath(w: Float, h: Float): androidx.compose.ui.graphics.Path = androidx.compose.ui.graphics.Path().apply {
    // a 24-unit drawing scaled to the box
    val sx = w / 24f
    val sy = h / 24f
    fun x(v: Float) = v * sx
    fun y(v: Float) = v * sy
    moveTo(x(11f), y(4.4f))
    cubicTo(x(11f), y(3.35f), x(11.9f), y(2.65f), x(12.9f), y(2.95f))
    cubicTo(x(15.9f), y(3.85f), x(18.6f), y(5.65f), x(19.35f), y(8.55f))
    cubicTo(x(19.6f), y(9.5f), x(18.95f), y(10.45f), x(17.95f), y(10.5f))
    cubicTo(x(17.25f), y(10.55f), x(16.65f), y(10.1f), x(16.4f), y(9.45f))
    cubicTo(x(15.85f), y(8.05f), x(14.75f), y(7.25f), x(13.5f), y(6.85f))
    lineTo(x(13.5f), y(16.8f))
    cubicTo(x(13.5f), y(19.25f), x(11.45f), y(21f), x(8.85f), y(21f))
    cubicTo(x(6.35f), y(21f), x(4.5f), y(19.4f), x(4.5f), y(17.25f))
    cubicTo(x(4.5f), y(15.1f), x(6.35f), y(13.5f), x(8.85f), y(13.5f))
    cubicTo(x(9.65f), y(13.5f), x(10.4f), y(13.68f), x(11f), y(14f))
    close()
}

/**
 * A break with no words.
 *
 * [PauseNoteMode.FILL]: the note always stands between the lines, faint like a line still to come;
 * while its break is played it fills with colour from the bottom and gently breathes, and once the
 * words are back it stays full and dims like a sung line.
 *
 * [PauseNoteMode.APPEAR]: hidden (taking no room) until the break has begun; then it grows into its
 * row – the lines move apart smoothly – sways, and a thin ring around it closes as the next line
 * comes nearer.
 */
@Composable
private fun PauseNote(
    p: app.malachite.core.lyrics.Pause,
    shown: Boolean,
    past: Boolean,
    mode: app.malachite.player.data.PauseNoteMode,
    position: () -> Long,
    s: app.malachite.player.data.AppSettings,
    align: TextAlign,
    /** How soft the note is (0: sharp), as far as it is from what is being sung. */
    blurStep: Int = 0,
) {
    // the same colour the sung words get (the theme's accent was used raw: a red note under white words)
    val own = s.lyricsSungColor?.let { Color(it.toInt()) }
    val themeSung = MaterialTheme.colorScheme.primary
    val base = MaterialTheme.colorScheme.onSurface
    val background = MaterialTheme.colorScheme.background
    val color = remember(own, themeSung, base, background) {
        if (own != null) own else app.malachite.player.ui.theme.lyricFill(themeSung, base, background).sung
    }
    // A softened note is a small picture made once for its step (the graphics blurring every
    // note anew on every frame made the lyrics lag, like the lines did before BlurBaker).
    val density = LocalDensity.current
    val sizePx = with(density) { ((s.lyricsFontSize * 1.35f).coerceIn(26f, 56f)).dp.roundToPx() }
    val waiting = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.32f)
    val softened = remember(sizePx, blurStep, past, color, waiting) {
        if (blurStep <= 0 || sizePx <= 0) null
        else runCatching {
            val r = blurStep * BlurBaker.STEP_DP * density.density
            val pad = kotlin.math.ceil(r * 2f).toInt() + 2
            val bmp = android.graphics.Bitmap.createBitmap(sizePx + pad * 2, sizePx + pad * 2, android.graphics.Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(bmp)
            c.translate(pad.toFloat(), pad.toFloat())
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                this.color = (if (past) color else waiting).toArgb()
                maskFilter = android.graphics.BlurMaskFilter(r.coerceAtLeast(0.5f), android.graphics.BlurMaskFilter.Blur.NORMAL)
            }
            c.drawPath(notePath(sizePx.toFloat(), sizePx.toFloat()).asAndroidPath(), paint)
            bmp.asImageBitmap() to pad
        }.getOrNull()
    }
    val ink = MaterialTheme.colorScheme.onSurface
    val size = (s.lyricsFontSize * 1.35f).coerceIn(26f, 56f).dp
    val alignment = when (align) {
        TextAlign.Start -> Alignment.CenterStart
        TextAlign.End -> Alignment.CenterEnd
        else -> Alignment.Center
    }
    // how much of the break has gone, read on every frame only while it is being played
    var done by remember { mutableFloatStateOf(if (past) 1f else 0f) }
    var wavePhase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(p, shown, past) {
        if (!shown) { done = if (past) 1f else 0f; return@LaunchedEffect }
        while (true) {
            // (the frame's own time: a video has a clock of its own, slower or faster than the wall's)
            val frameMs = androidx.compose.runtime.withFrameMillis { it }
            done = ((position() - p.fromMs).toFloat() / (p.toMs - p.fromMs).coerceAtLeast(1)).coerceIn(0f, 1f)
            wavePhase = (frameMs % 100_000L) / 1000f * 5f
        }
    }
    // the breathing runs only for the note of the break being played (one running in every note of
    // the song re-drew the whole lyrics on every frame), and it is read only where it is drawn
    val beat: androidx.compose.runtime.State<Float>? = if (shown) {
        androidx.compose.animation.core.rememberInfiniteTransition(label = "note").animateFloat(
            1f, 1.07f,
            androidx.compose.animation.core.infiniteRepeatable(tween(700, easing = FastOutSlowInEasing), androidx.compose.animation.core.RepeatMode.Reverse),
            label = "noteBeat",
        )
    } else null
    if (mode == app.malachite.player.data.PauseNoteMode.FILL) {
        val dim = s.lyricsInactiveAlpha.coerceIn(0.15f, 0.9f)
        val alpha by animateFloatAsState(if (shown) 1f else if (past) dim * 0.8f else dim, tween(350), label = "noteAlpha")
        val grow by animateFloatAsState(if (shown) 1.15f else 1f, tween(350, easing = FastOutSlowInEasing), label = "noteGrow")
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 6.dp), contentAlignment = alignment) {
            androidx.compose.foundation.Canvas(
                Modifier.size(size).graphicsLayer {
                    scaleX = grow
                    scaleY = grow
                    this.alpha = alpha
                    clip = false
                }.breathing(beat),
            ) {
                val soft = softened
                if (soft != null && !shown) {
                    drawImage(soft.first, topLeft = androidx.compose.ui.geometry.Offset(-soft.second.toFloat(), -soft.second.toFloat()))
                    return@Canvas
                }
                val path = notePath(this.size.width, this.size.height)
                drawPath(path, waiting)
                val f = if (past) 1f else done
                if (f > 0f) {
                    // water: it rises through the note itself (not the empty room around it), its
                    // surface two waves, the far one lighter; the waves calm down as it fills up
                    val b = path.getBounds()
                    val level = b.bottom - b.height * f
                    val amp = b.height * 0.06f * (if (f > 0.9f) (1f - f) / 0.1f else 1f) * (if (shown) 1f else 0f)
                    val ph = wavePhase
                    fun wave(shift: Float, ofs: Float) = androidx.compose.ui.graphics.Path().apply {
                        val w = this@Canvas.size.width
                        moveTo(0f, level + ofs + amp * kotlin.math.sin(ph + shift))
                        var x = 0f
                        while (x <= w) {
                            lineTo(x, level + ofs + amp * kotlin.math.sin(ph + shift + x / w * 6.6f))
                            x += w / 20f
                        }
                        lineTo(w, this@Canvas.size.height); lineTo(0f, this@Canvas.size.height); close()
                    }
                    clipPath(path) {
                        drawPath(wave(1.9f, -amp * 0.4f), color.copy(alpha = color.alpha * 0.45f))
                        drawPath(wave(0f, amp * 0.3f), color)
                    }
                }
            }
        }
        return
    }
    androidx.compose.animation.AnimatedVisibility(
        visible = shown,
        enter = androidx.compose.animation.expandVertically(tween(PAUSE_GROW_MS, easing = FastOutSlowInEasing), expandFrom = Alignment.CenterVertically) +
            androidx.compose.animation.fadeIn(tween(PAUSE_GROW_MS)) +
            androidx.compose.animation.scaleIn(tween(PAUSE_GROW_MS, easing = FastOutSlowInEasing), initialScale = 0.5f),
        exit = androidx.compose.animation.shrinkVertically(tween(PAUSE_GROW_MS, easing = FastOutSlowInEasing), shrinkTowards = Alignment.CenterVertically) +
            androidx.compose.animation.fadeOut(tween(PAUSE_GROW_MS * 2 / 3)) +
            androidx.compose.animation.scaleOut(tween(PAUSE_GROW_MS), targetScale = 0.5f),
    ) {
        val ring = size * 1.35f
        val sway = androidx.compose.animation.core.rememberInfiniteTransition(label = "noteSway").animateFloat(
            -1f, 1f,
            androidx.compose.animation.core.infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), androidx.compose.animation.core.RepeatMode.Reverse),
            label = "noteSway",
        )
        Box(Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 6.dp), contentAlignment = alignment) {
            Box(
                Modifier.size(ring).drawBehind {
                    val stroke = 2.5.dp.toPx()
                    val inset = stroke / 2
                    val arc = androidx.compose.ui.geometry.Size(this.size.width - stroke, this.size.height - stroke)
                    val at = androidx.compose.ui.geometry.Offset(inset, inset)
                    val style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                    drawArc(ink.copy(alpha = 0.14f), 0f, 360f, false, at, arc, style = style)
                    drawArc(color, -90f, 360f * done, false, at, arc, style = style)
                },
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.material3.Icon(
                    androidx.compose.material.icons.Icons.Filled.MusicNote, contentDescription = tr("Проигрыш"),
                    tint = color,
                    modifier = Modifier.size(size * 0.7f).breathing(beat, sway),
                )
            }
        }
    }
}
