package app.malachite.player.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import app.malachite.player.ui.components.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.malachite.core.i18n.tr
import app.malachite.player.MalachiteApp
import app.malachite.player.data.ChartStyle
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * The charts of the statistics. One accent per chart (the theme's main colour) for what is being
 * looked at; everything else – the earlier period, the empty cells, the track of a ring – is the
 * text colour made faint, so the chart reads at once and nothing competes with it.
 */

/** The choice of chart style, as a row of chips that scrolls when the screen is narrow. */
@Composable
fun ChartStyleChips(value: ChartStyle, onPick: (ChartStyle) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ChartStyle.entries.forEach { c -> FilterChip(value == c, { onPick(c) }, label = { Text(c.title) }) }
    }
}

/** A small chart with made-up numbers, to see a style before going to the statistics. */
@Composable
fun ChartPreview(style: ChartStyle) {
    val sample = remember { listOf(20L, 35, 28, 50, 44, 70, 62, 38, 55, 80, 66, 48, 58, 74) }
    val before = remember { listOf(30L, 22, 40, 34, 26, 45, 50, 42, 30, 36, 52, 40, 35, 44) }
    var picked by remember { mutableStateOf<Int?>(null) }
    Chart(sample, picked, { picked = it }, if (style == ChartStyle.RING) 160.dp else 80.dp, style, compare = before)
}

/**
 * The finger on a chart: a tap picks a value (the same again: unpicks it); held for a moment (as
 * long as the tab panel wants) the finger slides over the values, the one under it is picked and
 * each step is felt, and the page does not scroll meanwhile. [indexAt] tells which value is under
 * a point (null: none).
 */
@Composable
fun Modifier.pickByFinger(key: Any?, picked: Int?, onPick: (Int?) -> Unit, indexAt: (Offset, androidx.compose.ui.unit.IntSize) -> Int?): Modifier {
    val settings by MalachiteApp.graph.settings.state.collectAsState()
    val hold = settings.tabSlideDelayMs.toLong().coerceIn(150L, 1000L)
    val haptics = LocalHapticFeedback.current
    val pick by rememberUpdatedState(onPick)
    val current by rememberUpdatedState(picked)
    val where by rememberUpdatedState(indexAt)
    return pointerInput(key, hold) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            // released early: a tap; moved early: the page is being scrolled
            val early: Boolean? = withTimeoutOrNull(hold) {
                var result: Boolean? = null
                while (result == null) {
                    val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                    result = when {
                        c == null -> false
                        !c.pressed -> true
                        (c.position - down.position).getDistance() > viewConfiguration.touchSlop -> false
                        else -> null
                    }
                }
                result
            }
            when (early) {
                true -> {
                    val i = where(down.position, size)
                    pick(if (i == null || current == i) null else i)
                    return@awaitEachGesture
                }
                false -> return@awaitEachGesture
                null -> Unit
            }
            // held: from now on the finger belongs to the chart
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            var now = where(down.position, size)
            if (now != null) pick(now)
            while (true) {
                val ev = awaitPointerEvent()
                val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                c.consume()
                if (!c.pressed) break
                val i = where(c.position, size)
                if (i != null && i != now) {
                    now = i
                    pick(i)
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }
        }
    }
}

/**
 * One series of values in the chosen [style]: a tap on a value picks it (its number is shown
 * above the chart by the caller), held for a moment the finger slides over the values and each
 * step is felt. [compare] is the period before, drawn faint (as a mirror below in «Волна»).
 */
@Composable
fun Chart(
    values: List<Long>,
    selected: Int?,
    onSelect: (Int?) -> Unit,
    height: Dp,
    style: ChartStyle,
    compare: List<Long>? = null,
    /** Labels drawn around a ring (index to text); the other styles have theirs under the chart. */
    ringLabels: List<Pair<Int, String>> = emptyList(),
) {
    val settings by MalachiteApp.graph.settings.state.collectAsState()
    val n = values.size
    val max = maxOf(values.maxOrNull() ?: 0L, if (style == ChartStyle.TILES) 0L else compare?.maxOrNull() ?: 0L).takeIf { it > 0 } ?: 1L
    val accent = MaterialTheme.colorScheme.primary
    val ink = MaterialTheme.colorScheme.onSurface
    val faint = ink.copy(alpha = 0.16f)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val haptics = LocalHapticFeedback.current
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = labelColor)
    // where the light is: it glides to the picked value like the pill of the tab panel
    val at = remember { Animatable(selected?.toFloat() ?: Float.NaN) }
    val shown by animateFloatAsState(if (selected != null) 1f else 0f, tween(220), label = "chartLight")
    val anim = if (settings.animations) settings.tabSlideAnim else app.malachite.player.data.TabSlideAnim.NONE
    val spec: AnimationSpec<Float> = when (anim) {
        app.malachite.player.data.TabSlideAnim.SPRING -> spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow)
        app.malachite.player.data.TabSlideAnim.SMOOTH -> tween(320, easing = FastOutSlowInEasing)
        app.malachite.player.data.TabSlideAnim.FAST -> tween(120, easing = FastOutSlowInEasing)
        app.malachite.player.data.TabSlideAnim.NONE -> tween(0)
    }
    // the chart grows into place when it is first shown or its style is changed
    val grow = remember(style) { Animatable(if (settings.animations) 0f else 1f) }
    LaunchedEffect(style) { grow.animateTo(1f, tween(520, easing = FastOutSlowInEasing)) }
    LaunchedEffect(selected) {
        val to = selected?.toFloat() ?: return@LaunchedEffect
        if (at.value.isNaN()) at.snapTo(to) else at.animateTo(to, spec)
    }
    val ring = style == ChartStyle.RING
    Column {
        Canvas(
            Modifier.fillMaxWidth().then(
                // tiles: as tall as they are wide (one row, or two with the period before)
                if (style == ChartStyle.TILES) Modifier.aspectRatio(n.coerceAtLeast(1) / (if (compare != null) 2.15f else 1f))
                else Modifier.height(height),
            ).pickByFinger(Triple(n, style, compare != null), selected, onSelect) { p, sz ->
                if (n == 0) null
                else if (!ring) (p.x / sz.width * n).toInt().coerceIn(0, n - 1)
                else {
                    // a ring: by the angle from its top, clockwise
                    val a = atan2(p.y - sz.height / 2f, p.x - sz.width / 2f) * 180f / PI.toFloat() + 90f
                    (((a + 360f) % 360f) / 360f * n).toInt().coerceIn(0, n - 1)
                }
            },
        ) {
            if (n == 0) return@Canvas
            val k = grow.value
            val light = at.value
            val lit = shown
            fun frac(v: Long) = (v.toFloat() / max).coerceIn(0f, 1f) * k
            // how much the picked value stands out: the others dim a little while one is picked
            fun nearness(i: Int) = if (light.isNaN()) 0f else (1f - abs(i - light)).coerceIn(0f, 1f)
            fun tone(i: Int) = lerp(accent, lerp(accent.copy(alpha = 0.4f), accent, nearness(i)), lit)
            when (style) {
                ChartStyle.BARS -> drawBars(values, compare, ::frac, ::tone, faint, light, lit, accent)
                ChartStyle.LINE -> drawCurve(values, compare, ::frac, accent, faint, light, lit, wave = false)
                ChartStyle.WAVE -> drawCurve(values, compare, ::frac, accent, faint, light, lit, wave = true)
                ChartStyle.DOTS -> drawDots(values, compare, ::frac, ::tone, faint)
                ChartStyle.TILES -> drawTiles(values, compare, max, k, accent, faint, light, lit, ink)
                ChartStyle.RING -> {
                    drawRing(values, compare, ::frac, ::tone, faint)
                    val r = min(size.width, size.height) / 2f
                    ringLabels.forEach { (i, text) ->
                        val ang = (i.toFloat() / n * 360f - 90f) * PI.toFloat() / 180f
                        val lay = measurer.measure(text, labelStyle)
                        val rr = r - 7.dp.toPx()
                        drawText(lay, topLeft = Offset(
                            size.width / 2f + cos(ang) * rr - lay.size.width / 2f,
                            size.height / 2f + sin(ang) * rr - lay.size.height / 2f,
                        ))
                    }
                }
            }
        }
        if (!ring && style != ChartStyle.WAVE && style != ChartStyle.TILES) Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
    }
}

private fun DrawScope.slot(n: Int) = size.width / n

private fun DrawScope.drawBars(
    values: List<Long>, compare: List<Long>?, frac: (Long) -> Float, tone: (Int) -> Color, faint: Color,
    light: Float, lit: Float, accent: Color,
) {
    val n = values.size
    val s = slot(n)
    val gap = (s * 0.12f).coerceIn(1.dp.toPx(), 4.dp.toPx())
    val corner = CornerRadius(min(4.dp.toPx(), (s - 2 * gap) / 2f))
    if (!light.isNaN() && lit > 0.01f) {
        drawRoundRect(accent.copy(alpha = 0.14f * lit), Offset(light * s, 0f), Size(s, size.height), CornerRadius(4.dp.toPx()))
    }
    values.forEachIndexed { i, v ->
        if (v <= 0) return@forEachIndexed
        val h = size.height * frac(v).coerceAtLeast(0.03f)
        val r = Rect(i * s + gap, size.height - h, (i + 1) * s - gap, size.height)
        drawPath(Path().apply { addRoundRect(RoundRect(r, topLeft = corner, topRight = corner)) }, tone(i))
    }
    // the period before: a short dash at its height over each column (a whole faint column behind
    // made the chart muddy)
    val dash = 2.dp.toPx()
    compare?.forEachIndexed { i, v ->
        if (i >= n || v <= 0) return@forEachIndexed
        val y = size.height - size.height * frac(v).coerceAtLeast(0.03f)
        drawLine(faint.copy(alpha = (faint.alpha * 3.2f).coerceAtMost(0.75f)), Offset(i * s + gap, y), Offset((i + 1) * s - gap, y), dash, cap = StrokeCap.Round)
    }
}

/** A smooth curve through the points (no overshoot: the bends are halfway between them). */
private fun smooth(points: List<Offset>): Path = Path().apply {
    if (points.isEmpty()) return@apply
    moveTo(points[0].x, points[0].y)
    for (i in 1 until points.size) {
        val a = points[i - 1]
        val b = points[i]
        val mx = (a.x + b.x) / 2f
        cubicTo(mx, a.y, mx, b.y, b.x, b.y)
    }
}

private fun DrawScope.drawCurve(
    values: List<Long>, compare: List<Long>?, frac: (Long) -> Float, accent: Color, faint: Color,
    light: Float, lit: Float, wave: Boolean,
) {
    val n = values.size
    val s = slot(n)
    val pad = 4.dp.toPx()
    // «Волна»: the period being looked at rises from the middle, the one before falls from it
    val base = if (wave) size.height / 2f else size.height
    val room = (if (wave) size.height / 2f else size.height) - pad
    fun x(i: Int) = i * s + s / 2f
    val up = values.mapIndexed { i, v -> Offset(x(i), base - room * frac(v)) }
    val stroke = 2.5.dp.toPx()
    if (wave) {
        val mirror = (compare ?: values).take(n).mapIndexed { i, v -> Offset(x(i), base + room * frac(v)) }
        val down = smooth(mirror)
        val downArea = Path().apply { addPath(down); lineTo(mirror.last().x, base); lineTo(mirror.first().x, base); close() }
        drawPath(downArea, Brush.verticalGradient(listOf(faint.copy(alpha = 0.05f), faint), startY = base, endY = size.height))
        drawPath(down, faint.copy(alpha = faint.alpha * 2f), style = Stroke(stroke * 0.8f, cap = StrokeCap.Round))
        drawLine(faint, Offset(0f, base), Offset(size.width, base), 1.dp.toPx())
    } else if (compare != null) {
        val before = compare.take(n).mapIndexed { i, v -> Offset(x(i), base - room * frac(v)) }
        drawPath(smooth(before), faint.copy(alpha = faint.alpha * 2.2f), style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()))))
    }
    val line = smooth(up)
    val area = Path().apply { addPath(line); lineTo(up.last().x, base); lineTo(up.first().x, base); close() }
    drawPath(area, Brush.verticalGradient(listOf(accent.copy(alpha = 0.38f), accent.copy(alpha = 0.03f)), startY = 0f, endY = base))
    drawPath(line, accent, style = Stroke(stroke, cap = StrokeCap.Round))
    if (!light.isNaN() && lit > 0.01f) {
        val i0 = light.toInt().coerceIn(0, n - 1)
        val i1 = (i0 + 1).coerceAtMost(n - 1)
        val t = light - i0
        val p = Offset(x(i0) + (x(i1) - x(i0)) * t, up[i0].y + (up[i1].y - up[i0].y) * t)
        drawLine(accent.copy(alpha = 0.35f * lit), Offset(p.x, 0f), Offset(p.x, if (wave) size.height else base), 1.dp.toPx())
        drawCircle(accent.copy(alpha = lit), 5.dp.toPx(), p)
        drawCircle(Color.Black.copy(alpha = 0.35f * lit), 2.dp.toPx(), p)
    }
}

private fun DrawScope.drawDots(values: List<Long>, compare: List<Long>?, frac: (Long) -> Float, tone: (Int) -> Color, faint: Color) {
    val n = values.size
    val s = slot(n)
    val r = (s * 0.28f).coerceIn(2.5.dp.toPx(), 6.dp.toPx())
    val top = r + 2.dp.toPx()
    val room = size.height - top - r
    fun y(v: Long) = size.height - r - room * frac(v)
    compare?.forEachIndexed { i, v ->
        if (i < n && v > 0) drawCircle(faint, r * 0.75f, Offset(i * s + s / 2f, y(v)), style = Stroke(1.5.dp.toPx()))
    }
    values.forEachIndexed { i, v ->
        val cx = i * s + s / 2f
        if (v <= 0) {
            drawCircle(faint, r * 0.45f, Offset(cx, size.height - r))
            return@forEachIndexed
        }
        val c = tone(i)
        drawLine(c.copy(alpha = c.alpha * 0.35f), Offset(cx, size.height - r), Offset(cx, y(v)), 1.5.dp.toPx())
        drawCircle(c, r, Offset(cx, y(v)))
    }
}

/**
 * One row of cells, each as bright as its value is big (zero: a faint cell); with [compare], a
 * second row under it for the period before, in the text colour.
 */
private fun DrawScope.drawTiles(values: List<Long>, compare: List<Long>?, max: Long, k: Float, accent: Color, faint: Color, light: Float, lit: Float, ink: Color) {
    val n = values.size
    val s = slot(n)
    val gap = (s * 0.1f).coerceIn(1.dp.toPx(), 3.dp.toPx())
    val rows = if (compare != null) 2 else 1
    val rowGap = if (rows == 2) s * 0.15f else 0f
    val side = min(s - gap * 2, (size.height - rowGap) / rows)
    val corner = CornerRadius(min(5.dp.toPx(), side / 4f))
    fun row(list: List<Long>, top: Float, color: Color) = list.take(n).forEachIndexed { i, v ->
        val f = sqrt((v.toFloat() / max).coerceIn(0f, 1f)) * k
        val c = if (v <= 0) faint.copy(alpha = faint.alpha * 0.6f) else color.copy(alpha = (0.18f + 0.82f * f) * color.alpha)
        drawRoundRect(c, Offset(i * s + gap, top), Size(s - gap * 2, side), corner)
    }
    row(values, 0f, accent)
    if (compare != null) {
        val cmax = compare.maxOrNull()?.takeIf { it > 0 } ?: 1L
        compare.take(n).forEachIndexed { i, v ->
            val f = sqrt((v.toFloat() / maxOf(max, cmax)).coerceIn(0f, 1f)) * k
            val c = if (v <= 0) faint.copy(alpha = faint.alpha * 0.6f) else ink.copy(alpha = 0.1f + 0.45f * f)
            drawRoundRect(c, Offset(i * s + gap, side + rowGap), Size(s - gap * 2, side), corner)
        }
    }
    if (!light.isNaN() && lit > 0.01f) {
        drawRoundRect(ink.copy(alpha = 0.8f * lit), Offset(light * s + gap / 2f, -gap / 2f + 0f).let { Offset(it.x, 0f) },
            Size(s - gap, side * rows + rowGap), corner, style = Stroke(1.5.dp.toPx()))
    }
}

/**
 * A rose: each value a slice of the circle, as long from the middle as the value is big, the
 * first at the top, clockwise – a clock for the hours of the day. The period before is a faint
 * outline of the same slices.
 */
private fun DrawScope.drawRing(values: List<Long>, compare: List<Long>?, frac: (Long) -> Float, tone: (Int) -> Color, faint: Color) {
    val n = values.size
    val c = Offset(size.width / 2f, size.height / 2f)
    val outer = min(size.width, size.height) / 2f - 16.dp.toPx()
    val hole = outer * 0.16f
    val step = 360f / n
    val gap = (step * 0.08f).coerceAtMost(3f)
    // the whole circle, faint, so the empty slices still read as a clock
    drawCircle(faint.copy(alpha = faint.alpha * 0.45f), outer, c)
    drawCircle(faint.copy(alpha = faint.alpha * 1.2f), hole, c, style = Stroke(1.dp.toPx()))
    fun slice(i: Int, f: Float, color: Color, outline: Boolean) {
        val r = hole + (outer - hole) * f
        if (r <= hole + 0.5f) return
        val start = i * step - 90f + gap / 2f
        val sweep = step - gap
        val path = Path().apply {
            arcTo(Rect(c, r), start, sweep, forceMoveTo = true)
            arcTo(Rect(c, hole), start + sweep, -sweep, forceMoveTo = false)
            close()
        }
        if (outline) drawPath(path, color, style = Stroke(1.5.dp.toPx())) else drawPath(path, color)
    }
    values.forEachIndexed { i, v -> if (v > 0) slice(i, frac(v), tone(i), false) }
    compare?.forEachIndexed { i, v -> if (i < n && v > 0) slice(i, frac(v), faint.copy(alpha = (faint.alpha * 3f).coerceAtMost(0.7f)), true) }
}

/**
 * A calendar of the last [weeks] weeks, a column a week and a row a weekday (Monday at the top):
 * each day as bright as it was long listened. Tap a day to see it.
 */
@Composable
fun CalendarHeat(dayMs: Map<String, Long>, weeks: Int, picked: LocalDate?, onPick: (LocalDate?) -> Unit) {
    val today = LocalDate.now()
    // the column of this week ends with Sunday; days after today are not drawn
    val lastMonday = today.minusDays((today.dayOfWeek.value - 1).toLong())
    val first = lastMonday.minusWeeks((weeks - 1).toLong())
    val max = remember(dayMs) { dayMs.values.maxOrNull()?.takeIf { it > 0 } ?: 1L }
    val accent = MaterialTheme.colorScheme.primary
    val ink = MaterialTheme.colorScheme.onSurface
    val faint = ink.copy(alpha = 0.08f)
    fun dateOf(i: Int): LocalDate = first.plusWeeks((i / 7).toLong()).plusDays((i % 7).toLong())
    val pickedIndex = picked?.let { (java.time.temporal.ChronoUnit.DAYS.between(first, it)).toInt() }
    BoxCells(weeks, 7, aspect = 1f, Modifier.fillMaxWidth(), pickedIndex, { i -> onPick(i?.let(::dateOf)) }, valid = { !dateOf(it).isAfter(today) }) { col, row ->
        val d = first.plusWeeks(col.toLong()).plusDays(row.toLong())
        if (d.isAfter(today)) null
        else {
            val v = dayMs[d.toString()] ?: 0L
            val f = sqrt(v.toFloat() / max)
            CellPaint(if (v <= 0) faint else accent.copy(alpha = 0.2f + 0.8f * f), outline = d == today || d == picked, outlineColor = ink)
        }
    }
    Legend(accent, faint)
}

/** Listening by weekday (rows, Monday first) and hour (columns): when in the week music is on. */
@Composable
fun WeekHourHeat(weekHourMs: List<Long>, picked: Int?, onPick: (Int?) -> Unit) {
    val values = weekHourMs.take(168).let { it + List(168 - it.size) { 0L } }
    val max = values.maxOrNull()?.takeIf { it > 0 } ?: 1L
    val accent = MaterialTheme.colorScheme.primary
    val ink = MaterialTheme.colorScheme.onSurface
    val faint = ink.copy(alpha = 0.08f)
    val names = listOf(tr("Пн"), tr("Вт"), tr("Ср"), tr("Чт"), tr("Пт"), tr("Сб"), tr("Вс"))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(24.dp), verticalArrangement = Arrangement.SpaceEvenly) {
            names.forEach { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.height(14.dp)) }
        }
        // the grid counts column by column (hour, then weekday); the values go weekday by weekday
        BoxCells(
            24, 7, aspect = 0.0f, Modifier.weight(1f).height(14.dp * 7),
            picked?.let { (it % 24) * 7 + it / 24 }, { i -> onPick(i?.let { (it % 7) * 24 + it / 7 }) },
        ) { col, row ->
            val i = row * 24 + col
            val v = values[i]
            CellPaint(if (v <= 0) faint else accent.copy(alpha = 0.2f + 0.8f * sqrt(v.toFloat() / max)), outline = picked == i, outlineColor = ink)
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = 24.dp)) {
        listOf(0 to "0", 6 to "6", 12 to "12", 18 to "18").forEach { (h, t) ->
            Box(Modifier.weight(6f)) {
                Text(t, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

class CellPaint(val color: Color, val outline: Boolean = false, val outlineColor: Color = Color.Unspecified)

/**
 * A grid of [cols] × [rows] rounded cells. [aspect] 1: square cells (the height follows the width);
 * 0: the cells fill the height given by the modifier.
 */
@Composable
private fun BoxCells(
    cols: Int, rows: Int, aspect: Float, modifier: Modifier,
    /** The picked cell, counted column by column: column * [rows] + row. */
    picked: Int?,
    onPick: (Int?) -> Unit,
    /** Cells that can be picked (days still to come cannot). */
    valid: (Int) -> Boolean = { true },
    cell: (Int, Int) -> CellPaint?,
) {
    val ok by rememberUpdatedState(valid)
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        val side = maxWidth / cols
        val h = if (aspect > 0f) side * rows else maxHeight
        Canvas(
            // a tap picks a cell; held, the finger slides over the cells – no need to aim at each
            Modifier.fillMaxWidth().height(h).pickByFinger(Pair(cols, rows), picked, onPick) { p, sz ->
                val c = (p.x / sz.width * cols).toInt().coerceIn(0, cols - 1)
                val r = (p.y / sz.height * rows).toInt().coerceIn(0, rows - 1)
                (c * rows + r).takeIf { ok(it) }
            },
        ) {
            val w = size.width / cols
            val ch = size.height / rows
            val gap = (min(w, ch) * 0.14f).coerceIn(1.dp.toPx(), 3.dp.toPx())
            val corner = CornerRadius(min(w, ch) * 0.22f)
            for (c in 0 until cols) for (r in 0 until rows) {
                val p = cell(c, r) ?: continue
                val o = Offset(c * w + gap / 2f, r * ch + gap / 2f)
                val sz = Size(w - gap, ch - gap)
                drawRoundRect(p.color, o, sz, corner)
                if (p.outline) drawRoundRect(p.outlineColor.copy(alpha = 0.85f), o, sz, corner, style = Stroke(1.5.dp.toPx()))
            }
        }
    }
}

@Composable
private fun Legend(accent: Color, faint: Color) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
        Text(tr("меньше"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        listOf(faint, accent.copy(alpha = 0.3f), accent.copy(alpha = 0.55f), accent.copy(alpha = 0.8f), accent).forEach { c ->
            Box(Modifier.padding(horizontal = 2.dp).size(10.dp).background(c, androidx.compose.foundation.shape.RoundedCornerShape(2.dp)))
        }
        Text(tr("больше"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Shares of a whole as one bar: the first part in the accent, the others in steps of the text
 * colour, the rest («другие») faintest; under it a list with each part's share.
 */
@Composable
fun ShareBar(parts: List<Pair<String, Int>>, rest: Int) {
    val total = (parts.sumOf { it.second } + rest).takeIf { it > 0 } ?: return
    val accent = MaterialTheme.colorScheme.primary
    val ink = MaterialTheme.colorScheme.onSurface
    val steps = listOf(0.62f, 0.46f, 0.34f, 0.26f, 0.2f, 0.16f)
    val colors = parts.indices.map { if (it == 0) accent else ink.copy(alpha = steps[(it - 1).coerceAtMost(steps.lastIndex)]) }
    val restColor = ink.copy(alpha = 0.1f)
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(600, easing = FastOutSlowInEasing)) }
    val all = parts.map { it.second } + rest
    val cols = colors + restColor
    // a part can be picked on the bar too (tap, or hold and slide): it stands out, the others dim
    var picked by remember(parts, rest) { mutableStateOf<Int?>(null) }
    val p = picked
    Canvas(
        Modifier.fillMaxWidth().height(14.dp).pickByFinger(all, picked, { picked = it }) { o, sz ->
            var x = 0f
            all.indexOfFirst { v -> x += sz.width * v / total.toFloat(); o.x < x }.takeIf { it >= 0 } ?: all.lastIndex
        },
    ) {
        val gap = 2.dp.toPx()
        var x = 0f
        val corner = CornerRadius(size.height / 2f)
        drawRoundRect(restColor, Offset.Zero, size, corner)
        all.forEachIndexed { i, v ->
            if (v <= 0) return@forEachIndexed
            val w = size.width * v / total * grow.value
            val c = if (p == null || p == i) cols[i] else cols[i].copy(alpha = cols[i].alpha * 0.35f)
            drawRoundRect(c, Offset(x, 0f), Size((w - gap).coerceAtLeast(1f), size.height), CornerRadius(4.dp.toPx()))
            x += w
        }
    }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        (parts.mapIndexed { i, pt -> Triple(pt.first, pt.second, colors[i]) } + listOfNotNull(if (rest > 0) Triple(tr("Другие"), rest, restColor) else null))
            .forEachIndexed { i, (name, v, c) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(c, CircleShape))
                    Text(name, Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        fontWeight = if (p == i) androidx.compose.ui.text.font.FontWeight.SemiBold else null,
                        color = if (p == null || p == i) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("%.0f%%".format(v * 100f / total), style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
    }
}
