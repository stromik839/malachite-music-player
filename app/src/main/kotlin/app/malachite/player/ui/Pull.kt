package app.malachite.player.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import app.malachite.core.i18n.tr
import app.malachite.player.MalachiteApp
import app.malachite.player.ui.components.DotsBrush
import app.malachite.player.ui.components.LocalMotion
import app.malachite.player.ui.components.RollingText
import app.malachite.player.ui.components.rememberSeconds
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** What the last search found, said for a moment where the dots were. */
private val said = MutableStateFlow<String?>(null)

/** The gap over the list while the search runs. */
private val HELD = 56.dp

/** How far the finger goes until letting go starts the search, and how far the first dots wait. */
private val FAR = 150.dp
private val NEAR = 26.dp

/** The finger stays that long beyond [FAR], and slower than [FLICK] (dp in a millisecond): a flick is over before, or too fast. */
private const val HOLD_MS = 110L
private const val FLICK = 0.9f

/** A pull soon after the list was scrolled is the scrolling going on. */
private const val REST_MS = 450L

/**
 * A pull down from the top of a list looks for new songs. It used to happen by accident, whenever a
 * list was flicked up to its beginning. Now a pull counts only when it is meant as one: the finger
 * goes down on a list that rests at its top (nothing scrolled in this movement, nor just before it),
 * goes a good way down and stays there for a moment. Letting go earlier, or going back up, does nothing.
 */
@Stable
private class Pull(far: Float, private val fast: Float, private val may: () -> Boolean) : NestedScrollConnection {
    /** How far the finger has pulled, in pixels, and the same as a part of the way needed. */
    var raw by mutableFloatStateOf(0f)
        private set
    private val full = far
    val part get() = raw / full

    /** Where in their figures the dots are: the finger turns them, and they go on from where it let go. */
    var turned by mutableFloatStateOf(0f)
        private set

    /** Letting go now starts the search (and until the search has begun, that it was let go so). */
    var ready by mutableStateOf(false)

    /** What to do when the finger is lifted (true: the search is wanted); ends with [clear]. */
    var onRelease: (Boolean) -> Unit = {}

    /** Whether the finger is on the screen. */
    var held = false
        private set
    private var scrolled = false
    private var allowed = false
    private var scrolledAt = 0L

    private fun now() = android.os.SystemClock.uptimeMillis()

    fun down() {
        held = true
        scrolled = false
        allowed = may() && now() - scrolledAt > REST_MS
    }

    fun up() {
        if (!held) return
        held = false
        if (raw > 0f) onRelease(ready)
    }

    /** The finger is off: the gap no longer follows it. */
    fun clear() { raw = 0f }

    private var movedAt = 0L
    private var speed = 0f

    /** When the finger last went as fast as in a flick. */
    var fastAt = 0L
        private set

    private fun go(by: Float) {
        val t = now()
        speed = if (raw <= 0f) 0f else speed * 0.5f + 0.5f * kotlin.math.abs(by) / (t - movedAt).coerceAtLeast(1L)
        movedAt = t
        if (speed > fast) fastAt = t
        raw += by
        turned = part * 0.9f
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        // back up: first the gap closes, then the list goes on
        if (raw <= 0f || available.y >= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
        val back = max(available.y, -raw)
        go(back)
        return Offset(0f, back)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (consumed.y != 0f) { scrolledAt = now(); if (held) scrolled = true }
        if (source != NestedScrollSource.UserInput || available.y <= 0f || scrolled || !allowed || !held) return Offset.Zero
        go(available.y)
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity = if (raw > 0f) available else Velocity.Zero
}

/** The screens whose lists can be pulled say the result themselves; elsewhere it is a message below. */
private fun Navigator.showsPull() = (current as? Screen.TabRoot)?.tab in PULLED && !playerOpen

/** The tabs with a list that can be pulled (see [PullToSearch]). */
val PULLED = setOf(
    app.malachite.player.data.Tab.SONGS, app.malachite.player.data.Tab.ALBUMS, app.malachite.player.data.Tab.ARTISTS,
    app.malachite.player.data.Tab.PLAYLISTS, app.malachite.player.data.Tab.FAVORITES, app.malachite.player.data.Tab.FOLDERS,
)

/**
 * [content] with a list that can be pulled down to look for new songs: the list gives way like a
 * rubber band, and in the gap over it dots fly out one after another (see Dots). Once they are all
 * out and busy with one another, letting go starts the search; the dots go on in the gap, beside them
 * what is being done, then what was found.
 */
@Composable
fun PullToSearch(content: @Composable () -> Unit) {
    val g = MalachiteApp.graph
    val nav = LocalNavigator.current
    val density = LocalDensity.current
    val motion = LocalMotion.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    // the search belongs to the app, not to the list: another tab may be looked at meanwhile
    val doing by g.scanScheduler.searching.collectAsState()
    val result by said.collectAsState()
    val open = doing != null || result != null
    val far = with(density) { FAR.toPx() }
    val near = with(density) { NEAR.toPx() }
    val held = with(density) { HELD.toPx() }
    val pull = remember(far) { Pull(far, with(density) { FLICK.dp.toPx() }) { g.scanScheduler.searching.value == null && said.value == null } }
    // the gap that does not follow the finger: kept open by the search, closing after a pull
    val rest = remember { Animatable(if (open) held else 0f) }
    fun gap(): Float = max(rest.value, rubber(pull.raw, held))
    pull.onRelease = { go ->
        val from = rubber(pull.raw, held)
        scope.launch {
            rest.snapTo(max(rest.value, from))
            pull.clear()
            // (a search that did not begin after all: another one was under way)
            if (go) delay(700) else rest.animateTo(0f, spring(dampingRatio = 1f, stiffness = 300f))
            if (!pull.held) pull.ready = false
        }
        if (go) search(g, nav)
    }
    LaunchedEffect(open, motion) {
        if (open) pull.ready = false
        val to = if (open) held else 0f
        if (motion) rest.animateTo(to, if (open) spring(dampingRatio = 0.75f, stiffness = 300f) else tween(300, delayMillis = 220, easing = FastOutSlowInEasing)) else rest.snapTo(to)
    }
    LaunchedEffect(pull) {
        snapshotFlow { pull.raw >= far }.collectLatest { beyond ->
            if (!beyond) { if (pull.held) pull.ready = false; return@collectLatest }
            val since = android.os.SystemClock.uptimeMillis()
            while (true) {
                val quiet = android.os.SystemClock.uptimeMillis() - max(since, pull.fastAt)
                if (quiet >= HOLD_MS) break
                delay(HOLD_MS - quiet)
            }
            pull.ready = true
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }
    val words = result ?: doing ?: if (pull.ready) tr("Отпустите — поищу новые песни") else null
    Box(
        Modifier.fillMaxSize().clipToBounds()
            .pointerInput(pull) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    pull.down()
                    do { val e = awaitPointerEvent(PointerEventPass.Final) } while (e.changes.any { it.pressed })
                    pull.up()
                }
            }
            .nestedScroll(pull),
    ) {
        Box(
            Modifier.fillMaxSize().layout { box, limits ->
                // while the gap stays open the list is that much lower, so that its last rows can still be reached
                val less = if (open) held.roundToInt() else 0
                val p = box.measure(limits.offset(vertical = -less))
                layout(limits.constrainWidth(p.width), limits.constrainHeight(p.height + less)) { p.place(0, gap().roundToInt()) }
            },
        ) { content() }
        PullStrip(words, doing != null || pull.ready, ended = result != null, gap = ::gap, out = {
            // the finger draws the dots out one after another; with the search on they are all there
            if (open) 1f else if (pull.raw > 0f) ((pull.raw - near) / (far - near)).coerceIn(0f, 1f) else min(1f, rest.value / held)
        }, turn = { pull.turned })
    }
}

/** How far the list gives way when the finger went [raw]: with it at first, less and less further on. */
private fun rubber(raw: Float, held: Float): Float = if (raw <= 0f) 0f else held * 1.62f * (1f - exp(-raw / (held * 2.6f)))

/** The dots in the gap over the list, and in a pill with them the [words]. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.PullStrip(
    words: String?, busy: Boolean, ended: Boolean, gap: () -> Float, out: () -> Float, turn: () -> Float,
) {
    val motion = LocalMotion.current
    val brush = remember { DotsBrush() }
    val time = rememberSeconds(busy && motion)
    // the last words stay while the pill goes
    var last by remember { mutableStateOf("") }
    if (words != null) last = words
    val pill = remember { Animatable(if (words != null) 1f else 0f) }
    LaunchedEffect(words != null, motion) {
        val to = if (words != null) 1f else 0f
        if (motion) pill.animateTo(to, tween(if (words != null) 260 else 200, easing = FastOutSlowInEasing)) else pill.snapTo(to)
    }
    // at the end of the search the dots gather into one
    val gather = remember { Animatable(1f) }
    LaunchedEffect(ended, motion) {
        val to = if (ended) 0f else 1f
        if (ended && motion) gather.animateTo(to, tween(420, easing = FastOutSlowInEasing)) else { if (!ended) delay(500); gather.snapTo(to) }
    }
    // a beat when they are all out: now it can be let go
    val beat = remember { Animatable(1f) }
    LaunchedEffect(busy, motion) { if (busy && motion) { beat.snapTo(1.22f); beat.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 260f)) } }
    val accent = MaterialTheme.colorScheme.primary
    val back = MaterialTheme.colorScheme.surfaceContainerHighest
    Box(
        Modifier.align(Alignment.TopCenter).fillMaxWidth().layout { box, limits ->
            val p = box.measure(limits.copy(minHeight = 0))
            // in the middle of the gap; without a gap it is not there at all
            layout(limits.maxWidth, 0) { if (gap() > 1f) p.place((limits.maxWidth - p.width) / 2, ((gap() - p.height) / 2f).roundToInt()) }
        },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp).height(42.dp)
                .drawBehind { if (pill.value > 0f) drawRoundRect(back.copy(alpha = back.alpha * pill.value), cornerRadius = CornerRadius(size.height / 2f)) }
                .semantics { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(
                Modifier.padding(horizontal = 6.dp).size(36.dp).drawBehind {
                    val o = out()
                    scale(beat.value) { brush.draw(this, turn() + time.value, accent, out = o, open = gather.value) }
                },
            )
            // the words roll out from behind the dots
            if (words != null || pill.value > 0f) Box(
                Modifier.clipToBounds().layout { w, limits ->
                    val p = w.measure(limits.copy(minWidth = 0))
                    layout((p.width * pill.value).roundToInt(), p.height) { p.place(0, 0) }
                }.padding(start = 2.dp, end = 16.dp),
            ) { RollingText(last, MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface) }
        }
    }
}

/** Reads the main folder again and looks for new songs on the phone, as «Найти сейчас» in the settings does; then says what came of it. */
private fun search(g: app.malachite.player.AppGraph, nav: Navigator) {
    g.background.launch {
        /** In the gap of the list where the dots are, or as a message when another screen is looked at. */
        suspend fun tell(text: String) {
            if (!nav.showsPull()) { nav.toast(text); return }
            said.value = text
            delay(TOLD_MS)
            said.value = null
        }
        val r = runCatching { g.scanScheduler.searchNow() }.getOrElse { e ->
            app.malachite.player.data.AppLog.e("scan", "Поиск песен жестом не удался", e)
            tell(tr("Поиск не удался: ${e.message ?: e.javaClass.simpleName}"))
            return@launch
        } ?: return@launch
        when {
            r.found == 0 -> tell(tr("Новых песен нет"))
            r.added > 0 -> tell(tr("Добавлено новых песен: ${r.added}"))
            r.failed > 0 -> tell(tr("Не удалось добавить песен: ${r.failed}"))
            // adding by itself is switched off: what was found is shown to choose from
            nav.showsPull() -> nav.push(Screen.ImportScreen)
            else -> nav.toast(tr("Нашлись новые песни: ${r.found}"))
        }
    }
}

private const val TOLD_MS = 2200L
