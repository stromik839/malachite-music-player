package app.malachite.player.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.launch

/**
 * How things come, go and change places: the same few movements everywhere, all of them off with
 * «Анимации» in the settings.
 *
 * What changes at every frame is read while drawing ([drawWithContent] with a turned canvas), not in
 * a graphicsLayer: while any accessibility service is on, a layer that changes makes Compose build
 * its copy of the whole screen anew, 20 ms every tenth of a second, in the middle of the movement.
 */
val LocalMotion = staticCompositionLocalOf { true }

/**
 * Whether this place is in sight now – asked when something is about to move. The page under the song screen goes on
 * to another song just before that one slides away: what changes there out of sight has nothing to show and is ready at once.
 */
val LocalSeen = staticCompositionLocalOf<() -> Boolean> { { true } }

/** The same, asked while composing (nothing is composed again when it changes). */
@Composable
fun inSight(): Boolean { val seen = LocalSeen.current; return androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { seen() } }

private const val QUICK = 150
private const val USUAL = 240

/** Fast at first, a long soft end: what comes in. */
private val Arrive = CubicBezierEasing(0.16f, 0.84f, 0.3f, 1f)

private val Settle = spring(dampingRatio = 0.9f, stiffness = 260f, visibilityThreshold = IntSize.VisibilityThreshold)
private val Glide = spring(dampingRatio = 0.88f, stiffness = 230f, visibilityThreshold = IntOffset.VisibilityThreshold)
private val Come = tween<Float>(260, delayMillis = 70, easing = FastOutSlowInEasing)
private val Leave = tween<Float>(130, easing = FastOutSlowInEasing)

/** Overshoots a little and comes back: 0 → 1.1 → 1. */
private fun backOut(t: Float): Float { val u = t.coerceIn(0f, 1f) - 1f; return 1f + 2.6f * u * u * u + 1.6f * u * u }

// ---- rows of a list ------------------------------------------------------------------------------

/** A row that glides to its new place when the list is sorted, and comes and goes softly when it is filtered. */
@Composable
fun LazyItemScope.gliding(on: Boolean = true): Modifier = if (on && LocalMotion.current) Modifier.animateItem(Come, Glide, Leave) else Modifier

/** The same for a tile of a grid. */
@Composable
fun LazyGridItemScope.gliding(on: Boolean = true): Modifier = if (on && LocalMotion.current) Modifier.animateItem(Come, Glide, Leave) else Modifier

/** A key for each row of a list whose rows may repeat (one song twice in a queue): the name and which one of them it is. */
fun uniqueKeys(names: List<String>): List<String> {
    val seen = HashMap<String, Int>()
    return names.map { n -> "$n#${seen.merge(n, 1, Int::plus)}" }
}

/** A card that glides to its new height when something in it comes or goes. */
@Composable
fun Modifier.growing(): Modifier = if (LocalMotion.current) animateContentSize(Settle) else this

/** A few words that appear in a list's place (nothing matches): they come softly. */
@Composable
fun Arriving(content: @Composable () -> Unit) {
    val at = remember { androidx.compose.animation.core.MutableTransitionState(false) }
    at.targetState = true
    AnimatedVisibility(at, enter = if (LocalMotion.current) fadeIn(tween(260, delayMillis = 120)) + slideInVertically(tween(320, delayMillis = 120, easing = Arrive)) { it / 4 } else EnterTransition.None) { content() }
}

/** Drawn at [scale] of its size (read while drawing); at 0 nothing is drawn. */
fun Modifier.popped(scale: () -> Float): Modifier = drawWithContent {
    val s = scale()
    if (s > 0.995f && s < 1.005f) drawContent()
    else if (s > 0.01f) scale(s) { this@drawWithContent.drawContent() }
}

/**
 * 0…1, gliding when [on] changes. For the rows of a list: it is made of nothing but a number where it never
 * changes (most rows, while the list is scrolled).
 */
@Composable
fun rememberLit(on: Boolean): androidx.compose.runtime.State<Float> {
    val motion = LocalMotion.current
    val seen = LocalSeen.current
    val at = remember { mutableFloatStateOf(if (on) 1f else 0f) }
    val born = remember { on }
    var touched by remember { mutableStateOf(false) }
    if (on != born) touched = true
    if (touched) LaunchedEffect(on) {
        val to = if (on) 1f else 0f
        if (motion && seen()) androidx.compose.animation.core.animate(at.floatValue, to, animationSpec = tween(USUAL, easing = FastOutSlowInEasing)) { v, _ -> at.floatValue = v } else at.floatValue = to
    }
    return at
}

/** Takes as much of its width as it is there ([at]: 0…1), and is drawn as big: its neighbours make room for it. */
fun Modifier.swelling(at: androidx.compose.runtime.State<Float>): Modifier = this.layout { it, room ->
    val p = it.measure(room)
    layout((p.width * at.value).roundToInt(), p.height) { p.place(((at.value - 1f) * p.width / 2f).roundToInt(), 0) }
}.popped { at.value }

// ---- choosing several ----------------------------------------------------------------------------

/**
 * How far a list has turned from a usual one into one where things are chosen: the dots at the end of
 * its rows shrink away and the boxes swell in their place, one row after another from the top.
 */
@Stable
class ChooseTurn(active: Boolean) {
    internal val at = Animatable(if (active) 1f else 0f)

    /** Whether some row still has its dots, and whether some has its box already. */
    val dots by derivedStateOf { at.value < 1f }
    val boxes by derivedStateOf { at.value > 0f }

    /** The same 0…1 for the row standing [place] rows below the first one shown: the lower, the later. */
    fun of(place: Int): Float = (at.value * (1f + LAG) - place.coerceIn(0, ROWS) / ROWS.toFloat() * LAG).coerceIn(0f, 1f)

    internal companion object {
        const val ROWS = 12
        const val LAG = 0.9f
        const val MS = 420
    }
}

@Composable
fun rememberChooseTurn(active: Boolean): ChooseTurn {
    val motion = LocalMotion.current
    val turn = remember { ChooseTurn(active) }
    LaunchedEffect(active) {
        val to = if (active) 1f else 0f
        if (motion) turn.at.animateTo(to, tween(ChooseTurn.MS, easing = LinearEasing)) else turn.at.snapTo(to)
    }
    return turn
}

/** How many rows below the first one shown the item [index] stands (asked once, the list may scroll on). */
fun androidx.compose.foundation.lazy.LazyListState.placeOf(index: Int): Int =
    androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { index - firstVisibleItemIndex }

/** The same for a tile of a grid. */
fun androidx.compose.foundation.lazy.grid.LazyGridState.placeOf(index: Int): Int =
    androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { index - firstVisibleItemIndex }

/** The right end of a row: its [dots], and in their place a box to tick while several are being chosen. */
@Composable
fun RowEnd(turn: ChooseTurn, place: Int, chosen: Boolean, onTick: () -> Unit, dots: @Composable () -> Unit) {
    Box(contentAlignment = Alignment.Center) {
        // both keep the room of an icon button, whichever is drawn
        Spacer(Modifier.size(48.dp))
        if (turn.dots) Box(Modifier.popped { 1f - FastOutSlowInEasing.transform((turn.of(place) * 1.9f).coerceIn(0f, 1f)) }) { dots() }
        if (turn.boxes) Box(Modifier.popped { backOut(turn.of(place) * 1.7f - 0.7f) }) { Checkbox(chosen, { onTick() }) }
    }
}

/** The mark of a tile that can be chosen, coming out like the boxes of the rows do. */
@Composable
fun TurnedMark(turn: ChooseTurn, place: Int, modifier: Modifier = Modifier, mark: @Composable () -> Unit) {
    if (turn.boxes) Box(modifier.popped { backOut(turn.of(place) * 1.7f - 0.7f) }) { mark() }
}

/** The soft backdrop of a chosen row. */
@Composable
fun Modifier.chosenTint(chosen: Boolean): Modifier {
    val color = MaterialTheme.colorScheme.primary
    val k = animateFloatAsState(if (chosen) 1f else 0f, if (LocalMotion.current) tween(QUICK) else snap(), label = "chosen")
    return drawBehind { if (k.value > 0f) drawRect(color.copy(alpha = 0.12f * k.value)) }
}

/** What stands above a list only for a while – the panel of choosing – rolls out from under the bar above it, and back. */
@Composable
fun RollOut(visible: Boolean, content: @Composable () -> Unit) {
    val motion = LocalMotion.current
    AnimatedVisibility(
        visible,
        enter = if (motion) expandVertically(Settle, expandFrom = Alignment.Bottom) + fadeIn(tween(QUICK)) else EnterTransition.None,
        exit = if (motion) shrinkVertically(tween(USUAL, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Bottom) + fadeOut(tween(USUAL)) else ExitTransition.None,
    ) { content() }
}

/** A button or a chip that is there only sometimes: it swells out and its neighbours make room for it. */
@Composable
fun SideSlot(visible: Boolean, before: Dp = 0.dp, after: Dp = 0.dp, content: @Composable () -> Unit) {
    val motion = LocalMotion.current
    AnimatedVisibility(
        visible,
        enter = if (motion) expandHorizontally(Settle, clip = false) + fadeIn(tween(QUICK, delayMillis = 60)) + scaleIn(tween(USUAL, delayMillis = 40, easing = Arrive), 0.4f) else EnterTransition.None,
        exit = if (motion) shrinkHorizontally(tween(USUAL, easing = FastOutSlowInEasing), clip = false) + fadeOut(tween(110)) + scaleOut(tween(QUICK), 0.4f) else ExitTransition.None,
        label = "slot",
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (before > 0.dp) Spacer(Modifier.width(before))
            content()
            if (after > 0.dp) Spacer(Modifier.width(after))
        }
    }
}

/** Something small beside the words – a mark, an icon of a bar – that swells out in its place and shrinks away. */
@Composable
fun Popping(visible: Boolean, content: @Composable () -> Unit) {
    val motion = LocalMotion.current
    AnimatedVisibility(
        visible,
        enter = if (motion) scaleIn(spring(dampingRatio = 0.6f, stiffness = 500f), 0.3f) + fadeIn(tween(QUICK)) else EnterTransition.None,
        exit = if (motion) scaleOut(tween(QUICK), 0.3f) + fadeOut(tween(110)) else ExitTransition.None,
        label = "pop",
    ) { content() }
}

// ---- one thing instead of another ----------------------------------------------------------------

/** How the next thing takes the place of the one before it. */
enum class Swap {
    /** Softly, in the same place. */
    FADE,

    /** The next one rises from below. */
    RISE,

    /** The next one comes from the right, the one before it leaves to the left. */
    FORTH,

    /** The other way round. */
    BACK,
}

/** [content] of [state]; when that changes the new one takes the place of the old one as [swap] says. */
@Composable
fun <T> Swapping(
    state: T, modifier: Modifier = Modifier, swap: Swap = Swap.FADE, align: Alignment = Alignment.TopStart, key: (T) -> Any? = { it },
    /** Whether the place glides to the size of the new content, or has it at once. */
    resize: Boolean = true,
    keeps: Boolean = false,
    content: @Composable (T) -> Unit,
) = Instead(state, modifier, align, key, resize, keeps, move = { _, _ -> swapping(swap) }, content = content)

private fun swapping(swap: Swap): Movement {
    val into = fadeIn(tween(USUAL, delayMillis = 60))
    val out = fadeOut(tween(130))
    val glide = tween<IntOffset>(300, easing = Arrive)
    val away = tween<IntOffset>(200, easing = FastOutSlowInEasing)
    return when (swap) {
        Swap.FADE -> Movement(into, out)
        Swap.RISE -> Movement(into + slideInVertically(glide) { it / 2 }, out + slideOutVertically(away) { -it / 2 })
        Swap.FORTH -> Movement(into + slideInHorizontally(glide) { it / 5 }, out + slideOutHorizontally(away) { -it / 6 })
        Swap.BACK -> Movement(into + slideInHorizontally(glide) { -it / 5 }, out + slideOutHorizontally(away) { it / 6 })
    }
}

/** How the next thing comes and the one before it leaves. */
class Movement(val come: EnterTransition, val leave: ExitTransition)

/** One of the things in the place: the one that belongs there now, or one that is still leaving. */
private class There(val key: Any?, var state: Any?, on: Boolean) {
    val on = MutableTransitionState(on)
    var come by mutableStateOf(EnterTransition.None)
    var leave by mutableStateOf(ExitTransition.None)

    /** The colours it was last seen in. */
    lateinit var colors: androidx.compose.material3.ColorScheme
    var ink = Color.Unspecified
    var flow: app.malachite.player.ui.theme.Flow? = null
}

/**
 * [content] of [state]; when its [key] changes, the new one comes and the old one leaves as [move] says (asked at
 * that moment: from which key to which).
 *
 * Each thing leaves by itself, however many of them there are. AnimatedContent knows only two, the one before
 * and the one now: as soon as a third one came – the next song tapped before the name of the one before had
 * gone, or its words read a moment after its name – the oldest was thrown out in one frame. That is how the
 * movements were "sometimes" not there.
 */
@Composable
fun <T> Instead(
    state: T, modifier: Modifier = Modifier, align: Alignment = Alignment.TopStart, key: (T) -> Any? = { it },
    /** Whether the place glides to the size of the new content, or has it at once. */
    resize: Boolean = false,
    /**
     * What is leaving keeps the colours it had: else it takes those of the next song for its last moments (a line
     * just sung turned white). Not inside a part whose colours are turned as a whole ([Modifier.flowing] around this).
     */
    keeps: Boolean = false,
    /** It has a switch of its own: «Анимации интерфейса» does not stop it. */
    always: Boolean = false,
    move: (Any?, Any?) -> Movement,
    content: @Composable (T) -> Unit,
) {
    val motion = always || LocalMotion.current
    val now = key(state)
    val all = remember { mutableStateListOf(There(now, state, true)) }
    val before = remember { arrayOf(now) }
    if (before[0] != now) {
        val how = if (motion && inSight()) move(before[0], now) else Movement(EnterTransition.None, ExitTransition.None)
        before[0] = now
        all.forEach { if (it.on.targetState) { it.leave = how.leave; it.on.targetState = false } }
        // back to what is still leaving: it turns round where it is
        val here = all.firstOrNull { it.key == now } ?: There(now, state, false).also { all += it }
        here.come = how.come
        here.on.targetState = true
    }
    LaunchedEffect(all) {
        snapshotFlow { all.filter { it.on.isIdle && !it.on.currentState && !it.on.targetState } }.collect { gone -> if (gone.isNotEmpty()) all.removeAll(gone) }
    }
    val colors = MaterialTheme.colorScheme
    val ink = LocalContentColor.current
    val flow = app.malachite.player.ui.theme.LocalFlow.current
    val size = remember { Animatable(IntSize.Zero, IntSize.VectorConverter) }
    val goal = remember { arrayOf(IntSize.Zero) }
    val scope = rememberCoroutineScope()
    Layout(
        content = {
            all.forEach { one ->
                androidx.compose.runtime.key(one.key) {
                    AnimatedVisibility(one.on, Modifier.layoutId(if (one.key == now) 1 else 0), one.come, one.leave, label = "instead") {
                        // what is leaving keeps the last thing that had its key
                        if (one.key == now) { one.state = state; one.colors = colors; one.ink = ink; one.flow = flow }
                        @Suppress("UNCHECKED_CAST")
                        if (!keeps) content(one.state as T)
                        else CompositionLocalProvider(LocalContentColor provides one.ink, app.malachite.player.ui.theme.LocalFlow provides one.flow) {
                            MaterialTheme(one.colors, MaterialTheme.shapes, MaterialTheme.typography) { content(one.state as T) }
                        }
                    }
                }
            }
        },
        modifier,
    ) { things, room ->
        val placed = things.map { it.measure(room) }
        val main = placed.getOrNull(things.indexOfFirst { it.layoutId == 1 })
        val want = if (main == null) IntSize(room.minWidth, room.minHeight) else IntSize(main.width, main.height)
        val shown = if (!resize || !motion) want else {
            if (goal[0] != want) {
                val known = size.value != IntSize.Zero
                goal[0] = want
                scope.launch { if (known) size.animateTo(want, Settle) else size.snapTo(want) }
            }
            // (nothing is known yet the first time: it simply has the size it needs)
            if (size.value == IntSize.Zero) want else size.value
        }
        val w = room.constrainWidth(shown.width)
        val h = room.constrainHeight(shown.height)
        layout(w, h) { placed.forEach { p -> p.place(align.align(IntSize(p.width, p.height), IntSize(w, h), layoutDirection)) } }
    }
}

/** Which way the next song comes in: from the right when it stands further on in the queue ([index]), from the left when before. */
@Composable
fun rememberSongSwap(index: Int): Swap {
    // what it was, and which way the last change went
    val last = remember { intArrayOf(index, 1) }
    if (index != last[0]) { last[1] = if (index > last[0]) 1 else -1; last[0] = index }
    return if (last[1] > 0) Swap.FORTH else Swap.BACK
}

// ---- words with numbers --------------------------------------------------------------------------

private class Roll(val from: TextLayoutResult?, val to: TextLayoutResult) {
    private val a = from?.layoutInput?.text?.text.orEmpty()
    private val b = to.layoutInput.text.text

    /** How many letters are the same at the start and at the end of both. */
    val head = if (from == null) 0 else a.commonPrefixWith(b).length
    val tail = if (from == null) 0 else min(a.commonSuffixWith(b).length, min(a.length, b.length) - head)

    /** The digits roll up to a larger number, down to a smaller one. */
    val up = number(b) >= number(a)

    val headX = to.at(head)
    val oldEnd = from?.at(a.length - tail) ?: 0f
    val newEnd = to.at(b.length - tail)

    private fun number(s: String): Long {
        var i = min(head, s.length)
        while (i > 0 && s[i - 1].isDigit()) i--
        return s.substring(i).takeWhile { it.isDigit() }.take(17).toLongOrNull() ?: 0L
    }

    private fun TextLayoutResult.at(i: Int) = if (i >= layoutInput.text.length) size.width.toFloat() else getHorizontalPosition(i, true)
}

/**
 * Words with a number in them, on one line: when the number changes, the digits that differ roll over
 * and the words after them glide to their new place. The width follows.
 */
@Composable
fun RollingText(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    val measurer = rememberTextMeasurer(cacheSize = 4)
    val ink = color.takeOrElse { style.color.takeOrElse { LocalContentColor.current } }
    val now = remember(measurer, text, style, ink) { measurer.measure(AnnotatedString(text), style.copy(color = ink), softWrap = false, maxLines = 1) }
    val motion = LocalMotion.current
    var roll by remember { mutableStateOf(Roll(null, now)) }
    val at = remember { Animatable(1f) }
    LaunchedEffect(now) {
        val before = roll.to
        if (before === now) return@LaunchedEffect
        if (!motion || before.layoutInput.text == now.layoutInput.text) { roll = Roll(null, now); at.snapTo(1f); return@LaunchedEffect }
        // counting fast (a finger drawn over the rows) the digits are half way at once: they can be read all the time
        val hurry = at.value < 1f
        roll = Roll(before, now)
        at.snapTo(if (hurry) 0.45f else 0f)
        at.animateTo(1f, tween(if (hurry) 160 else 280, easing = Arrive))
        roll = Roll(null, now)
    }
    Layout(
        {},
        modifier.semantics { this.text = AnnotatedString(text) }.drawBehind {
            val r = roll
            val old = r.from
            if (old == null) { drawText(r.to); return@drawBehind }
            val k = at.value
            val h = size.height
            val way = if (r.up) 1f else -1f
            clipRect(right = r.headX) { drawText(r.to) }
            clipRect(left = r.headX, right = max(r.headX, r.oldEnd)) { translate(top = -way * h * 0.8f * k) { drawText(old, alpha = (1f - k * 1.6f).coerceAtLeast(0f)) } }
            clipRect(left = r.headX, right = max(r.headX, r.newEnd)) { translate(top = way * h * 0.8f * (1f - k)) { drawText(r.to, alpha = k) } }
            val end = r.oldEnd + (r.newEnd - r.oldEnd) * k
            translate(left = end - r.newEnd) { clipRect(left = r.newEnd, right = r.to.size.width + 4f) { drawText(r.to) } }
        },
    ) { _, limits ->
        val r = roll
        val w = r.from?.let { it.size.width + (r.to.size.width - it.size.width) * at.value } ?: r.to.size.width.toFloat()
        layout(limits.constrainWidth(w.roundToInt()), limits.constrainHeight(r.to.size.height)) {}
    }
}

private fun Constraints.constrainWidth(w: Int) = w.coerceIn(minWidth, maxWidth)
private fun Constraints.constrainHeight(h: Int) = h.coerceIn(minHeight, maxHeight)

// ---- icons that turn into one another --------------------------------------------------------------

/** "Play" and "pause" in one: the triangle opens into the two bars and closes again. */
@Composable
fun PlayPauseIcon(playing: Boolean, label: String, size: Dp, tint: Color = LocalContentColor.current) {
    val at = animateFloatAsState(if (playing) 1f else 0f, if (LocalMotion.current) tween(260, easing = FastOutSlowInEasing) else snap(), label = "play")
    val path = remember { Path() }
    Box(
        Modifier.size(size).semantics { contentDescription = label; role = Role.Image }.drawBehind {
            val t = at.value
            val u = this.size.width / 24f
            fun mix(a: Float, b: Float) = (a + (b - a) * t) * u
            path.rewind()
            // the upper half of the triangle becomes the right bar, the lower one the left (they turn a quarter on the way)
            path.moveTo(mix(8f, 5f), mix(5f, 6f)); path.lineTo(mix(19f, 19f), mix(12f, 6f)); path.lineTo(mix(19f, 19f), mix(12f, 10f)); path.lineTo(mix(8f, 5f), mix(12.05f, 10f)); path.close()
            path.moveTo(mix(8f, 5f), mix(12f, 14f)); path.lineTo(mix(19f, 19f), mix(12f, 14f)); path.lineTo(mix(19f, 19f), mix(12f, 18f)); path.lineTo(mix(8f, 5f), mix(19f, 18f)); path.close()
            rotate(90f * t) { drawPath(path, tint) }
        },
    )
}

/**
 * A heart to mark what one likes: filled, it swells and throws off sparks; emptied, it draws in for a moment.
 * [of]: whose heart it is – that of another song is only blended in, it does not beat.
 */
@Composable
fun Heart(on: Boolean, label: String, modifier: Modifier = Modifier, size: Dp = 24.dp, tint: Color = MaterialTheme.colorScheme.primary, offTint: Color = tint, of: Any? = null) {
    val motion = LocalMotion.current
    val beat = remember { Animatable(1f) }
    // how full it is drawn: between the empty heart and the full one while another song's comes in
    val full = remember { Animatable(if (on) 1f else 0f) }
    var before by remember { mutableStateOf(on to of) }
    LaunchedEffect(on, of) {
        val (was, whose) = before
        before = on to of
        val to = if (on) 1f else 0f
        if (whose != of) { beat.snapTo(1f); if (motion) full.animateTo(to, tween(USUAL)) else full.snapTo(to); return@LaunchedEffect }
        full.snapTo(to)
        if (on == was || !motion) return@LaunchedEffect
        beat.snapTo(0f)
        beat.animateTo(1f, tween(if (on) 520 else 220, easing = LinearEasing))
    }
    val filled = androidx.compose.ui.graphics.vector.rememberVectorPainter(Icons.Filled.Favorite)
    val empty = androidx.compose.ui.graphics.vector.rememberVectorPainter(Icons.Filled.FavoriteBorder)
    Box(
        modifier.drawBehind {
            val t = beat.value
            if (!on || t <= 0.12f || t >= 1f) return@drawBehind
            val k = (t - 0.12f) / 0.88f
            val r = size.toPx() * (0.42f + 0.42f * Arrive.transform(k))
            for (i in 0 until 9) {
                val a = 2f * Math.PI.toFloat() * i / 9f - 1.2f
                drawCircle(tint, size.toPx() * (if (i % 2 == 0) 0.075f else 0.05f) * (1f - k), center + Offset(cos(a) * r, sin(a) * r))
            }
        }.popped {
            val t = beat.value
            when {
                t >= 1f -> 1f
                on -> through(t, BEAT)
                else -> 1f - 0.3f * sin(t * Math.PI.toFloat())
            }
        }.size(size).semantics { contentDescription = label; role = Role.Image }.drawBehind {
            val k = full.value
            // the full heart lies over the empty one: only between two songs both are seen
            if (k < 1f) with(empty) { draw(this@drawBehind.size, 1f - k, androidx.compose.ui.graphics.ColorFilter.tint(offTint)) }
            if (k > 0f) with(filled) { draw(this@drawBehind.size, k, androidx.compose.ui.graphics.ColorFilter.tint(tint)) }
        },
    )
}

/** When and how big the heart is while it beats: drawn in, swollen, a little small, itself. */
private val BEAT = floatArrayOf(0f, 1f, 0.16f, 0.6f, 0.46f, 1.28f, 0.72f, 0.93f, 1f, 1f)

/** The value at [t] of a line going smoothly through [points] (when, what, when, what…). */
private fun through(t: Float, points: FloatArray): Float {
    var i = 0
    while (i + 4 < points.size && t > points[i + 2]) i += 2
    val k = ((t - points[i]) / (points[i + 2] - points[i])).coerceIn(0f, 1f)
    return points[i + 1] + (points[i + 3] - points[i + 1]) * k * k * (3f - 2f * k)
}

/** The little arrow of a card that opens and closes: it turns over. */
@Composable
fun Chevron(open: Boolean, label: String? = null, tint: Color = LocalContentColor.current) {
    val at = animateFloatAsState(if (open) 180f else 0f, if (LocalMotion.current) spring(dampingRatio = 0.7f, stiffness = 400f) else snap(), label = "chevron")
    Icon(Icons.Filled.ExpandMore, label, Modifier.drawWithContent { rotate(at.value) { this@drawWithContent.drawContent() } }, tint = tint)
}

/** Three little bars beside the song being played, jumping while it sounds and at rest while it is paused. */
@Composable
fun PlayingBars(sounding: Boolean, modifier: Modifier = Modifier, size: Dp = 18.dp, tint: androidx.compose.runtime.State<Color> = app.malachite.player.ui.theme.accentNow) {
    val live = sounding && LocalMotion.current
    val time = remember { mutableFloatStateOf(0f) }
    val swing = animateFloatAsState(if (live) 1f else 0f, tween(350), label = "bars")
    LaunchedEffect(live) {
        if (!live) return@LaunchedEffect
        val from = time.floatValue
        val start = androidx.compose.runtime.withFrameMillis { it }
        // some twenty steps a second are enough for three little bars, and the screen rests between them
        while (true) {
            androidx.compose.runtime.withFrameMillis { time.floatValue = from + (it - start) / 1000f }
            kotlinx.coroutines.delay(40)
        }
    }
    Box(
        modifier.size(size).drawBehind {
            val t = time.floatValue
            val w = this.size.width / 24f
            val full = 16f * w
            for (i in 0 until 4) {
                val move = 0.55f + 0.28f * sin(t * (6.1f + 1.7f * i) + i * 2.1f) + 0.17f * sin(t * (10.3f - 1.3f * i) + i)
                val rest = REST[i]
                val h = full * (rest + (move - rest) * swing.value).coerceIn(0.16f, 1f)
                drawRoundRect(
                    tint.value, Offset((3f + 5f * i) * w, this.size.height / 2f + full / 2f - h),
                    androidx.compose.ui.geometry.Size(3f * w, h), androidx.compose.ui.geometry.CornerRadius(1.5f * w),
                )
            }
        },
    )
}

private val REST = floatArrayOf(0.4f, 0.75f, 0.55f, 0.3f)

// ---- bars of progress -----------------------------------------------------------------------------

/** How far something is: the bar glides to each new value instead of jumping there; from nothing it grows when it comes ([grow]). */
@Composable
fun GlidingBar(fraction: Float, modifier: Modifier = Modifier, grow: Boolean = false, color: Color = MaterialTheme.colorScheme.primary, track: Color = MaterialTheme.colorScheme.secondaryContainer) {
    val to = if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else 0f
    val motion = LocalMotion.current
    val at = remember { Animatable(if (grow && motion) 0f else to) }
    LaunchedEffect(to) { if (motion) at.animateTo(to, tween(if (grow) 600 else 350, easing = Arrive)) else at.snapTo(to) }
    LinearProgressIndicator(progress = { at.value }, modifier = modifier.fillMaxWidth(), color = color, trackColor = track)
}
