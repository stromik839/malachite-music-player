package app.malachite.player.ui

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.collectAsState
import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import app.malachite.player.data.NavPosition
import app.malachite.player.data.PartStyle
import app.malachite.player.data.TabSlideAnim
import app.malachite.player.data.Tab
import app.malachite.player.ui.help.tourTarget
import app.malachite.player.ui.theme.flowing
import kotlinx.coroutines.launch

/**
 * The tab panel. A tap opens a tab, as always. Holding the finger on the panel for a moment
 * ([slideDelayMs]) lifts the pill: it follows the finger along the panel, the tab under it lights
 * up, and when the finger is lifted the pill glides to the nearest tab ([slideAnim]) and that tab
 * opens. The pill also glides when a tab is simply tapped.
 */
@Composable
fun TabBar(
    tabs: List<Tab>,
    selected: Tab?,
    position: NavPosition,
    style: PartStyle,
    labels: Boolean,
    /** The frosted cover of the song playing (see Frost), for a panel with its own frosted look. */
    frost: Bitmap?,
    compact: Boolean,
    labelScale: Float,
    slide: Boolean,
    slideDelayMs: Int,
    slideAnim: TabSlideAnim,
    onSelect: (Tab) -> Unit,
) {
    if (tabs.isEmpty()) return
    val scale = style.scale.coerceIn(0.7f, 1.6f)
    val vertical = position == NavPosition.LEFT || position == NavPosition.RIGHT
    val bg = MaterialTheme.colorScheme.surfaceContainer
    val pillColor = MaterialTheme.colorScheme.secondaryContainer
    val pillMode = app.malachite.player.MalachiteApp.graph.settings.state.collectAsState().value.shimmerTabs
    val pillColors = app.malachite.player.ui.theme.rememberShimmerColors(MaterialTheme.colorScheme.primary, pillMode)
    val pillPhase = if (pillMode == app.malachite.player.data.ShimmerMode.FLOW) app.malachite.player.ui.theme.rememberShimmerPhase() else null
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    // where each tab's icon is (window coordinates) and where the panel is
    val icons = remember { mutableStateMapOf<Int, Rect>() }
    // the tabs' places are kept inside the panel (not on the screen): the panel giving like jelly
    // moved them on the screen every frame, the pill's goal "moved" with them and it crawled
    val panelAt = Offset.Zero
    val panelCoords = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    val iconCoords = remember { HashMap<Int, androidx.compose.ui.layout.LayoutCoordinates>() }
    fun place(i: Int) {
        val panel = panelCoords[0]?.takeIf { it.isAttached } ?: return
        val c = iconCoords[i]?.takeIf { it.isAttached } ?: return
        // whole pixels: a tremble of a fraction is not a new place
        val b = panel.localBoundingBoxOf(c, clipBounds = false)
        val r = Rect(kotlin.math.round(b.left), kotlin.math.round(b.top), kotlin.math.round(b.right), kotlin.math.round(b.bottom))
        if (icons[i] != r) icons[i] = r
    }
    fun center(i: Int): Float? = icons[i]?.let { r -> if (vertical) r.center.y - panelAt.y else r.center.x - panelAt.x }

    val selectedIndex = tabs.indexOf(selected)
    var dragging by remember { mutableStateOf(false) }
    var hovered by remember { mutableIntStateOf(-1) }
    val pill = remember { Animatable(Float.NaN) }
    val lift by animateFloatAsState(if (dragging) 1.12f else 1f, spring(stiffness = Spring.StiffnessMediumLow), label = "pillLift")
    // Jelly: how fast the pill goes (0…1) stretches it along the way and squeezes it across, and it
    // springs back when it stops; past the first or the last tab it is pulled like rubber.
    // how fast the pill goes, felt from every move; it fades by itself frame by frame, and what is
    // drawn follows it on a spring (one animation, not a new one started on every frame – that
    // held the pill up when it was let go with «Плавно»)
    val speedFeel = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val stretchShown = animateFloatAsState(speedFeel.floatValue, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow), label = "jelly")
    // fades only while there is something to fade (a loop on every frame kept the app drawing for nothing)
    var fading by remember { mutableStateOf(false) }
    LaunchedEffect(fading) {
        if (!fading) return@LaunchedEffect
        while (speedFeel.floatValue > 0.001f) androidx.compose.runtime.withFrameMillis { speedFeel.floatValue *= 0.86f }
        speedFeel.floatValue = 0f
        fading = false
    }
    val stretch = object { val value get() = stretchShown.value }
    val feel = app.malachite.player.MalachiteApp.graph.settings.state.collectAsState().value
    val jelly = feel.tabJelly
    val jellyK = if (jelly == app.malachite.player.data.JellyStyle.OFF) 0f else feel.tabJellyStrength.coerceIn(0.2f, 2.5f)
    val pullAnim = remember { Animatable(0f) }
    fun feelSpeed(pxPerSec: Float) {
        val k = (kotlin.math.abs(pxPerSec) / 2600f).coerceIn(0f, 1f)
        if (k > speedFeel.floatValue) speedFeel.floatValue = k
        if (k > 0.001f) fading = true
    }
    val spec: AnimationSpec<Float> = when (slideAnim) {
        TabSlideAnim.SPRING -> spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMediumLow)
        TabSlideAnim.SMOOTH -> tween(380, easing = FastOutSlowInEasing)
        TabSlideAnim.FAST -> tween(140, easing = FastOutSlowInEasing)
        TabSlideAnim.NONE -> tween(0)
    }
    val currentSpec by rememberUpdatedState(spec)

    // The pill glides when another tab opens. When only the panel moved (the keyboard came up,
    // the window changed its size) it stays under its tab at once instead of flying after it.
    val target = center(selectedIndex)
    var placedFor by remember { mutableIntStateOf(-1) }
    // set when the finger lets the pill go: it glides back to a tab from wherever it was carried
    var released by remember { mutableStateOf(false) }
    LaunchedEffect(selectedIndex, target, dragging) {
        if (dragging || target == null) return@LaunchedEffect
        val glide = !pill.value.isNaN() && (selectedIndex != placedFor || released)
        released = false
        if (glide) pill.animateTo(target, currentSpec) { feelSpeed(velocity) } else pill.snapTo(target)
        placedFor = selectedIndex
    }

    fun nearest(at: Float): Int = tabs.indices.minByOrNull { i -> center(i)?.let { kotlin.math.abs(it - at) } ?: Float.MAX_VALUE } ?: -1

    /** Between the first and the last tab: the pill does not fly off into the empty ends of the panel. */
    fun onPanel(at: Float): Float {
        val ends = tabs.indices.mapNotNull { center(it) }
        return if (ends.isEmpty()) at else at.coerceIn(ends.min(), ends.max())
    }

    val onSelectNow by rememberUpdatedState(onSelect)
    // the tab open now: the gesture below lives longer than one tab being open
    val selectedNow by rememberUpdatedState(selected)
    val gesture = if (!slide) Modifier else Modifier.pointerInput(tabs, slideDelayMs, vertical) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // a tap or a scroll ends before the delay: it is left to the tabs and the panel
            // the pill is taken at once (a tap is a drag that did not move: it opens the tab under it)
            // the pill is taken as soon as the finger moves along the panel; a tap stays a tap
            // (the pill then glides to the tab, with its jelly, instead of jumping under the finger)
            fun along(p: Offset) = if (vertical) p.y else p.x
            var moved = false
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                if (!c.pressed) break
                if (kotlin.math.abs(along(c.position) - along(down.position)) > viewConfiguration.touchSlop) { moved = true; break }
            }
            if (!moved) return@awaitEachGesture
            dragging = true
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            hovered = nearest(along(down.position))
            scope.launch { pill.snapTo(onPanel(along(down.position))) }
            var lastAt = along(down.position)
            var lastT = down.uptimeMillis
            var last = down.position
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                // from here on the finger belongs to the pill: no tab is tapped, nothing scrolls
                c.consume()
                if (!c.pressed) break
                last = c.position
                val raw = along(last)
                val held = onPanel(raw)
                // past the ends the pill stretches after the finger instead of stopping dead
                scope.launch { pullAnim.snapTo(raw - held) }
                scope.launch { pill.snapTo(held) }
                val dt = (c.uptimeMillis - lastT).coerceAtLeast(1)
                feelSpeed((raw - lastAt) * 1000f / dt)
                lastAt = raw; lastT = c.uptimeMillis
                val now = nearest(along(last))
                if (now != hovered && now >= 0) {
                    hovered = now
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }
            val chosen = nearest(along(last))
            released = true
            dragging = false
            hovered = -1
            if (chosen >= 0) {
                // let go past an end: the rubber springs back
                scope.launch { pullAnim.animateTo(0f, spring(dampingRatio = 0.4f, stiffness = Spring.StiffnessMediumLow)) }
                // the glide back to a tab is the one in the LaunchedEffect above (released = true)
                if (tabs[chosen] != selectedNow) onSelectNow(tabs[chosen])
            }
        }
    }

    // the pill is drawn behind the icons: the tab it is under shows through it
    val pillDraw = Modifier.drawBehind {
        val at = pill.value
        val any = icons[if (hovered >= 0) hovered else selectedIndex] ?: icons.values.firstOrNull() ?: return@drawBehind
        if (at.isNaN() || (selectedIndex < 0 && !dragging)) return@drawBehind
        val st = stretch.value * jellyK
        val along0 = (if (vertical) any.height else any.width) * lift
        val across0 = (if (vertical) any.width else any.height) * lift
        // stretched along the way it goes, squeezed across it; pulled past an end, longer towards the finger
        val pull = if (jellyK == 0f) 0f else pullAnim.value.coerceIn(-along0 * 0.8f, along0 * 0.8f) * 0.45f * jellyK.coerceAtMost(1.5f)
        val shrink = jelly == app.malachite.player.data.JellyStyle.SHRINK
        // «stretch»: longer along the way, thinner across; «shrink»: smaller on the way, whole again at the tab
        val alongLen = along0 * (if (shrink) 1f - 0.32f * st.coerceAtMost(1.6f) else 1f + 0.28f * st) + kotlin.math.abs(pull)
        val acrossLen = across0 * (if (shrink) 1f - 0.32f * st.coerceAtMost(1.6f) else 1f - 0.2f * st.coerceAtMost(2f)) *
            (1f - 0.12f * (kotlin.math.abs(pull) / along0).coerceAtMost(1f))
        val mid = at + pull / 2
        val w = if (vertical) acrossLen else alongLen
        val h = if (vertical) alongLen else acrossLen
        val topLeft = if (vertical) Offset(any.center.x - panelAt.x - w / 2, mid - h / 2) else Offset(mid - w / 2, any.center.y - panelAt.y - h / 2)
        val phase = pillPhase
        if (phase != null) drawRoundRect(app.malachite.player.ui.theme.Shimmer.brush(pillColors, phase.value, w * 3), topLeft, Size(w, h), CornerRadius(minOf(w, h) / 2, minOf(w, h) / 2), alpha = 0.55f)
        else drawRoundRect(pillColor, topLeft, Size(w, h), CornerRadius(minOf(w, h) / 2, minOf(w, h) / 2))
    }
    val panelPlace = Modifier.onGloballyPositioned { panelCoords[0] = it; iconCoords.keys.toList().forEach { i -> place(i) } }

    // [side]: the room at both sides of an icon; many tabs in a narrow window have less of it (the icons themselves
    // were squeezed to dots instead); [words]: whether the names fit under them
    val item: @Composable (Int, Tab, Modifier, androidx.compose.ui.unit.Dp, Boolean) -> Unit = { i, tab, m, side, words ->
        val lit = if (dragging) i == hovered else tab == selected
        // the colours glide from tab to tab with the pill instead of jumping
        val tint by androidx.compose.animation.animateColorAsState(
            if (lit) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            tween(220), label = "tabTint",
        )
        Column(
            m.tourTarget("tab_${tab.name}").clip(RoundedCornerShape(if (compact) 50 else 30)).clickable { onSelect(tab) }.padding(vertical = 6.dp * scale, horizontal = if (side < 8.dp) 0.dp else 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                Modifier
                    .onGloballyPositioned { c -> iconCoords[i] = c; place(i) }
                    .padding(horizontal = side, vertical = 4.dp * scale),
            ) {
                Icon(
                    tab.icon(), tab.title,
                    Modifier.size(24.dp * scale),
                    tint = tint,
                )
            }
            if (words) {
                Text(
                    tab.title,
                    style = MaterialTheme.typography.labelSmall.let { t -> t.copy(fontSize = t.fontSize * labelScale.coerceIn(0.6f, 1.2f)) },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = tint,
                )
            }
        }
    }
    if (vertical) {
        val sideIsland = if (compact) Modifier.padding(horizontal = 6.dp, vertical = 12.dp).clip(RoundedCornerShape(28.dp)) else Modifier
        val gives = if (feel.tabPanelGives && jellyK > 0f) Modifier.graphicsLayer {
            translationY = pullAnim.value.coerceIn(-160f, 160f) * 0.18f * jellyK
            scaleX = 1f - 0.06f * (stretch.value * jellyK).coerceAtMost(1.5f)
            scaleY = 1f + 0.02f * (stretch.value * jellyK).coerceAtMost(1.5f)
        } else Modifier
        PartBackground(style, bg, frost, Modifier.fillMaxHeight().then(gives).then(sideIsland).width((if (labels) 84.dp else 64.dp) * scale).tourTarget("nav").then(app.malachite.player.ui.components.A11yGroup)) {
            // scrolls when the window is too low for all tabs (a phone on its side)
            Column(
                Modifier.fillMaxHeight().verticalScroll(rememberScrollState()).flowing().then(panelPlace).then(pillDraw).then(gesture).padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
            ) {
                tabs.forEachIndexed { i, t -> item(i, t, Modifier.fillMaxWidth(), 14.dp * scale, labels) }
            }
        }
    } else {
        // the compact look: an island with round ends, a little away from the edges
        val island = if (compact) Modifier.padding(horizontal = 12.dp, vertical = 6.dp).clip(RoundedCornerShape(28.dp)) else Modifier
        val gives = if (feel.tabPanelGives && jellyK > 0f) Modifier.graphicsLayer {
            // pulled past an end or flung, the panel itself gives a little and comes back
            translationX = pullAnim.value.coerceIn(-160f, 160f) * 0.18f * jellyK
            scaleY = 1f - 0.06f * (stretch.value * jellyK).coerceAtMost(1.5f)
            scaleX = 1f + 0.02f * (stretch.value * jellyK).coerceAtMost(1.5f)
        } else Modifier
        PartBackground(style, bg, frost, Modifier.fillMaxWidth().then(gives).then(island).tourTarget("nav").then(app.malachite.player.ui.components.A11yGroup)) {
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                val each = (maxWidth - 8.dp) / tabs.size
                val icon = 24.dp * scale
                if (each >= icon + 6.dp) Row(Modifier.fillMaxWidth().flowing().then(panelPlace).then(pillDraw).then(gesture).padding(horizontal = 4.dp, vertical = 2.dp)) {
                    val side = ((each - icon) / 2 - 4.dp).coerceIn(3.dp, 14.dp * scale)
                    tabs.forEachIndexed { i, t -> item(i, t, Modifier.weight(1f), side, labels && each >= 44.dp) }
                } else Row(
                    // more tabs than the window is wide: they scroll, and the finger scrolls them instead of carrying the pill
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).flowing().then(panelPlace).then(pillDraw).padding(horizontal = 4.dp, vertical = 2.dp),
                ) { tabs.forEachIndexed { i, t -> item(i, t, Modifier.width(icon + 20.dp), 8.dp, false) } }
            }
        }
    }
}
