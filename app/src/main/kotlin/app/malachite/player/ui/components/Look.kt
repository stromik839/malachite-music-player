package app.malachite.player.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.hypot
import kotlin.math.roundToInt

/** The distances every screen keeps, so that things stand under each other when one goes from screen to screen. */
object Edge {
    /** From the window to whatever has a shape of its own: covers, cards, buttons, chips. */
    val side = 12.dp

    /** From the window to a bare icon button (48 dp): all of them stand in one column, those of the top bar too. */
    val icon = 4.dp

    /** The picture of a row, and the room between it and the words. */
    val cover = 46.dp
    val gap = 12.dp
}

/** The words of a button, on one line: smaller rather than cut off («Впере…»). */
@Composable
fun ButtonText(text: String, modifier: Modifier = Modifier) = FitText(text, LocalTextStyle.current, modifier, maxLines = 1, minSize = 10.sp)

/** A few words about what is below – how many songs, which folder – on a backdrop of their own, as high as the chips. */
@Composable
fun InfoPill(text: String, icon: ImageVector? = null, modifier: Modifier = Modifier, maxLines: Int = 1) {
    Row(
        modifier.heightIn(min = 32.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { AccentIcon(icon, 16.dp); Spacer(Modifier.width(6.dp)) }
        // a count rolls over when a filter leaves fewer songs
        if (maxLines == 1) RollingText(text, MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

/** Words that would stand alone on the background (nothing found, what a list is for), as a card. */
@Composable
fun NoteCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp), content = content,
    )
}

@Composable
fun NoteCard(text: String, modifier: Modifier = Modifier) = NoteCard(modifier) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** An icon button beside other buttons: with a backdrop and as high as they are. */
@Composable
fun SideButton(icon: ImageVector, label: String, tint: Color? = null, onClick: () -> Unit) {
    FilledTonalIconButton(onClick, Modifier.size(40.dp).backed(app.malachite.player.ui.theme.tonalNow, androidx.compose.foundation.shape.CircleShape), colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = Color.Transparent)) {
        Icon(icon, label, Modifier.size(20.dp), tint = tint ?: MaterialTheme.colorScheme.onSecondaryContainer)
    }
}

/** [color] behind this, read while drawing: it may be on its way to another one (see Glides). */
fun Modifier.backed(color: androidx.compose.runtime.State<Color>, shape: androidx.compose.ui.graphics.Shape, alpha: Float = 1f): Modifier =
    clip(shape).drawBehind { color.value.let { drawRect(if (alpha == 1f) it else it.copy(alpha = it.alpha * alpha)) } }

/** A picture in the accent that glides to the next song's (an icon of the standard kind has it in one frame). */
@Composable
fun AccentIcon(icon: ImageVector, size: Dp, modifier: Modifier = Modifier) {
    val accent = app.malachite.player.ui.theme.accentNow
    val picture = androidx.compose.ui.graphics.vector.rememberVectorPainter(icon)
    Box(modifier.size(size).drawBehind { with(picture) { draw(this@drawBehind.size, colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(accent.value)) } })
}

/** An icon in place of a cover: on a square of the same size, so that such rows stand in line with the songs. */
@Composable
fun IconSquare(icon: ImageVector, size: Dp = Edge.cover, tint: Color = MaterialTheme.colorScheme.primary) {
    Box(Modifier.size(size).backed(app.malachite.player.ui.theme.tonalNow, RoundedCornerShape(10.dp), 0.6f), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(size * 0.5f), tint = tint)
    }
}

/**
 * A row of a list that is not a song – an artist, a playlist, a folder: the picture, the words and
 * the icon at the right stand exactly where they do in a row of a song (see [TrackRow]).
 */
@Composable
fun ItemRow(title: String, subtitle: String? = null, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null, leading: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth().padding(start = Edge.side, end = Edge.icon, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(Edge.cover), contentAlignment = Alignment.Center) { leading() }
        Spacer(Modifier.width(Edge.gap))
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            if (!subtitle.isNullOrBlank()) Text(
                subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        trailing?.invoke()
    }
}

/** A mark at the right end of a row (a heart): in the column of the icon buttons. */
@Composable
fun RowMark(icon: ImageVector, label: String, tint: Color = MaterialTheme.colorScheme.primary) {
    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Icon(icon, label, Modifier.size(18.dp), tint = tint) }
}

/**
 * Buttons that belong together: all of one size, sharing the width between them. As many stand in a
 * row as the longest words allow; a button left over takes the whole row.
 */
@Composable
fun Buttons(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    // the room between them is made here, not by the empty margins of the buttons
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        androidx.compose.ui.layout.Layout(content, modifier.fillMaxWidth().padding(vertical = 4.dp)) { all, limits ->
            val gap = 8.dp.roundToPx()
            val width = limits.maxWidth
            if (all.isEmpty()) return@Layout layout(limits.minWidth, 0) {}
            val widest = all.maxOf { it.maxIntrinsicWidth(Constraints.Infinity) }.coerceIn(1, width)
            val perRow = ((width + gap) / (widest + gap)).coerceIn(1, all.size)
            val rows = all.chunked(perRow).map { row ->
                val w = (width - gap * (row.size - 1)) / row.size
                val h = row.maxOf { it.minIntrinsicHeight(w) }
                row.map { it.measure(Constraints(minWidth = w, maxWidth = w, minHeight = h)) }
            }
            val heights = rows.map { r -> r.maxOf { it.height } }
            layout(width, heights.sum() + gap * (rows.size - 1)) {
                var y = 0
                rows.forEachIndexed { n, r ->
                    var x = 0
                    for (p in r) { p.placeRelative(x, y); x += p.width + gap }
                    y += heights[n] + gap
                }
            }
        }
    }
}

/** Chips in rows, with the same room between them across and down. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Chips(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    // a chip is 32 dp high: with 40 dp to touch, 8 dp are left between two rows
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 40.dp) {
        FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

/**
 * Chips on one line that scrolls, with the same room between them; one that comes or goes (see
 * [SideSlot]) takes its room along, so the others glide aside instead of jumping. Scrolled along, the
 * chips one looks at stay where they are whatever changes before them: a tapped one ran from under the finger.
 */
@Composable
fun ChipLine(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    // where each chip stood the last time, and how wide it was
    val before = remember { java.util.IdentityHashMap<androidx.compose.ui.layout.Measurable, androidx.compose.ui.unit.IntSize>() }
    androidx.compose.ui.layout.Layout(content, modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = Edge.side, vertical = 4.dp)) { all, limits ->
        val gap = 8.dp.roundToPx()
        val chips = all.map { it.measure(Constraints(maxHeight = limits.maxHeight)) }
        var width = 0
        val at = chips.map { c -> width.also { width += c.width + minOf(gap, c.width) } }
        chips.lastOrNull()?.let { width -= minOf(gap, it.width) }
        val height = chips.maxOfOrNull { it.height } ?: 0
        val gone = androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { scroll.value }
        // the first one in sight that is not itself just coming or going
        if (gone > 0) all.indices.firstOrNull { i -> before[all[i]]?.let { it.width + Edge.side.roundToPx() >= gone && it.height == chips[i].width } == true }?.let { i ->
            val by = at[i] - before.getValue(all[i]).width
            if (by != 0) scroll.dispatchRawDelta(by.toFloat())
        }
        before.clear()
        all.forEachIndexed { i, chip -> before[chip] = androidx.compose.ui.unit.IntSize(at[i], chips[i].width) }
        layout(width.coerceAtLeast(limits.minWidth), height) { chips.forEachIndexed { i, c -> c.placeRelative(at[i], (height - c.height) / 2) } }
    }
}

/**
 * A chip to switch on and off. Switched on, its colour spreads from under the finger; switched off,
 * it fades (in the standard chip it changed at once).
 */
@Composable
fun FilterChip(
    selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, leadingIcon: (@Composable () -> Unit)? = null,
) {
    val motion = LocalMotion.current
    val scheme = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    // where the finger was put down
    val touch = remember { arrayOf(Offset.Unspecified) }
    LaunchedEffect(source) { source.interactions.collect { if (it is PressInteraction.Press) touch[0] = it.pressPosition } }
    val fill = remember { Animatable(if (selected) 1f else 0f) }
    LaunchedEffect(selected) {
        val to = if (selected) 1f else 0f
        if (motion) fill.animateTo(to, tween(if (selected) 360 else 200, easing = FastOutSlowInEasing)) else fill.snapTo(to)
    }
    // the words go over in a few steps: they are composed at each of them
    val tone by remember { derivedStateOf { (fill.value * 5f).roundToInt() / 5f } }
    val shape = RoundedCornerShape(8.dp)
    val fade = if (enabled) 1f else 0.38f
    Row(
        // (higher when its words take two rows in a narrow window: the second one was cut off)
        modifier.minimumInteractiveComponentSize().heightIn(min = 32.dp).clip(shape)
            .drawBehind {
                val k = fill.value
                val line = 1.dp.toPx()
                if (k < 1f) drawRoundRect(
                    scheme.outline.copy(alpha = scheme.outline.alpha * (1f - k) * (if (enabled) 1f else 0.3f)), Offset(line / 2f, line / 2f),
                    Size(size.width - line, size.height - line), CornerRadius(8.dp.toPx() - line / 2f), Stroke(line),
                )
                if (k <= 0f) return@drawBehind
                val color = scheme.secondaryContainer.copy(alpha = scheme.secondaryContainer.alpha * fade)
                if (k >= 1f || !selected) { drawRect(color.copy(alpha = color.alpha * k)); return@drawBehind }
                val at = touch[0].takeIf { it.isSpecified } ?: center
                drawCircle(color, k * hypot(maxOf(at.x, size.width - at.x), size.height), at)
            }
            .selectable(selected, source, ripple(), enabled, Role.Checkbox, onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) CompositionLocalProvider(LocalContentColor provides lerp(scheme.primary, scheme.onSecondaryContainer, tone).copy(alpha = fade), content = leadingIcon)
        CompositionLocalProvider(
            LocalContentColor provides lerp(scheme.onSurfaceVariant, scheme.onSecondaryContainer, tone).copy(alpha = fade),
            LocalTextStyle provides MaterialTheme.typography.labelLarge,
        ) { Box(Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) { label() } }
    }
}

/** What can be written into a field, on one line: smaller rather than on two. */
@Composable
fun Placeholder(text: String) = FitText(text, LocalTextStyle.current, maxLines = 1, minSize = 11.sp)

/** The look of a field to search in: with a backdrop, as the cards have, and as round as they are. */
@Composable
fun searchFieldColors() = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
)
val SearchFieldShape = RoundedCornerShape(14.dp)
