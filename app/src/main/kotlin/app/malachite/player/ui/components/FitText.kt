package app.malachite.player.ui.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.sp

/**
 * Text that never breaks inside a word: the biggest size, from the size of [style] (or [maxSize],
 * where there is room to fill) down to [minSize], at which every word fits the width and the whole
 * text takes at most [maxLines] lines. «Гражданская оборона» next to a playlist's cover came out as
 * «Гражда / нская / оборон / а». [measureAs]: the longest the words can get, so that they keep one
 * size while a number in them counts; [rolling]: that number rolls over (on one line only).
 */
@Composable
fun FitText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = 2,
    minSize: TextUnit = 12.sp,
    fontWeight: FontWeight? = null,
    color: Color = Color.Unspecified,
    textAlign: TextAlign? = null,
    maxSize: TextUnit = TextUnit.Unspecified,
    measureAs: String? = null,
    rolling: Boolean = false,
) {
    val measurer = rememberTextMeasurer(cacheSize = 8)
    val base = remember(style, fontWeight, textAlign) { style.merge(fontWeight = fontWeight, textAlign = textAlign ?: style.textAlign) }
    val fit = remember(measurer, text, measureAs, base, maxLines, minSize, maxSize) { Fit(measurer, text, measureAs ?: text, base, maxLines, minSize, maxSize) }
    if (rolling) {
        BoxWithConstraints(modifier, contentAlignment = if (textAlign == TextAlign.Center) Alignment.Center else Alignment.TopStart) {
            RollingText(text, remember(fit, constraints) { fit.styled(fit.size(constraints.maxWidth, constraints.maxHeight)) }, color = color)
        }
        return
    }
    // measured and drawn here, without a Text inside: how big it may be is known only while laying out
    // (and a row of buttons may ask for its widths beforehand, which a box that waits for its size cannot tell)
    val ink = color.takeOrElse { style.color.takeOrElse { LocalContentColor.current } }
    val laid = remember { mutableStateOf<TextLayoutResult?>(null, neverEqualPolicy()) }
    Layout(
        modifier.semantics { this.text = AnnotatedString(text) }.drawBehind { laid.value?.let { drawText(it, ink) } },
        remember(fit) { FitPolicy(fit) { laid.value = it } },
    )
}

/** Lays [text] out as big as it fits, and answers how wide and how high it would like to be. */
private class FitPolicy(private val fit: Fit, private val laid: (TextLayoutResult) -> Unit) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val r = fit.lay(constraints)
        laid(r)
        return layout(constraints.constrainWidth(r.size.width), constraints.constrainHeight(r.size.height)) {}
    }

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int = fit.wish()
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int = fit.least()
    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int = fit.lay(Constraints(maxWidth = width)).size.height
    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int = fit.lay(Constraints(maxWidth = width)).size.height
}

/** Finds the size for the words (see [FitText]); [asked] is what the size is measured by. */
private class Fit(
    private val measurer: TextMeasurer, private val text: String, private val asked: String, private val style: TextStyle,
    private val maxLines: Int, private val minSize: TextUnit, private val maxSize: TextUnit,
) {
    private val least = if (minSize.isSp) minSize.value else 12f
    private val most = if (maxSize.isSp) maxSize.value else if (style.fontSize.isSp) style.fontSize.value else 14f

    // the last answer: a text is laid out again and again in the same room
    private var room = -1L
    private var found = TextUnit.Unspecified

    /** The style at [size]: the lines come closer together with it. */
    fun styled(size: TextUnit): TextStyle =
        if (size == style.fontSize || !size.isSp || !style.fontSize.isSp) style
        else style.copy(fontSize = size, lineHeight = if (style.lineHeight.isSp) style.lineHeight * (size.value / style.fontSize.value) else style.lineHeight)

    /** How wide the words are at the biggest size: the widest one that cannot be broken, and all of them on one line. */
    private val widest: Pair<Float, Float> by lazy(LazyThreadSafetyMode.NONE) {
        measurer.measure(asked, styled(most.sp), maxLines = 1, softWrap = false).multiParagraph.let { it.minIntrinsicWidth to it.maxIntrinsicWidth }
    }

    /**
     * The biggest size (a point smaller each time) everything fits at. A text grows evenly with its size, so where
     * to look is reckoned from its width at the biggest one, and halving finds the rest: going down point by point
     * and measuring every word each time took a long name a tenth of a second of the change to its song.
     */
    fun size(width: Int, height: Int): TextUnit {
        if (!style.fontSize.isSp || width == Constraints.Infinity || width <= 0 || asked.isBlank()) return style.fontSize
        val here = width.toLong() * Int.MAX_VALUE + height
        if (here == room) return found
        val steps = kotlin.math.ceil(most - least).toInt().coerceAtLeast(0)
        fun at(k: Int) = maxOf(most - k, least)
        // the first step at which so many pixels of the biggest size stand in the width
        fun from(pixels: Float) = if (pixels <= width) 0 else kotlin.math.ceil(most - most * width / pixels - 0.01f).toInt().coerceIn(0, steps)
        val (word, all) = widest
        var low = from(if (maxLines == 1) maxOf(word, all) else word)
        var high = steps
        // where one line is enough, the very first look finds it
        if (low < high) {
            if (fits(at(low), width, height)) high = low
            else {
                low++
                val line = from(all)
                if (line in low until high && fits(at(line), width, height)) high = line
            }
        }
        while (low < high) {
            val mid = (low + high) / 2
            if (fits(at(mid), width, height)) high = mid else low = mid + 1
        }
        room = here
        found = at(low).sp
        return found
    }

    private fun fits(sp: Float, width: Int, height: Int): Boolean {
        val all = measurer.measure(asked, styled(sp.sp), maxLines = maxLines + 1, constraints = Constraints(maxWidth = width))
        // two lines have to fit into the height as well: else the second one was dropped and the first cut off
        return all.lineCount <= maxLines && all.size.height <= height && all.multiParagraph.minIntrinsicWidth <= width
    }

    fun lay(room: Constraints): TextLayoutResult =
        measurer.measure(text, styled(size(room.maxWidth, room.maxHeight)), TextOverflow.Ellipsis, maxLines = maxLines, constraints = room.copy(minHeight = 0))

    fun wish(): Int = measurer.measure(text, styled(most.sp), softWrap = false, maxLines = 1).size.width
    fun least(): Int = kotlin.math.ceil(measurer.measure(asked, styled(least.sp), softWrap = false, maxLines = 1).multiParagraph.minIntrinsicWidth).toInt()
}
