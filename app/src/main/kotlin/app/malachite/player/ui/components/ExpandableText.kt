package app.malachite.player.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.malachite.core.i18n.tr
import app.malachite.player.MalachiteApp

/**
 * A long description shown short: its first [lines] lines, and under them «Подробнее» with an
 * arrow, which opens the whole text – the card it is in grows with it, softly when the interface
 * animations are on. «Свернуть» closes it again. A text that fits in those lines is shown whole,
 * without the button. Open or closed is kept while the screen lives (and after a turn of it).
 */
@Composable
fun ExpandableText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodySmall,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    lines: Int = 2,
) {
    var open by rememberSaveable(text) { mutableStateOf(false) }
    // whether the closed text had to be cut (known after it was laid out once)
    var cut by remember(text, lines) { mutableStateOf(false) }
    // Only a few words would be left under the button ("Подробнее" hid a single word): then the whole
    // text is shown at once, one line longer, and there is no button at all.
    var whole by remember(text, lines) { mutableStateOf(false) }
    val glide = MalachiteApp.graph.settings.value.animations
    Column(if (glide) modifier.animateContentSize() else modifier) {
        Text(
            text,
            style = style,
            color = color,
            maxLines = if (open || whole) Int.MAX_VALUE else lines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { r ->
                if (!open && !whole) {
                    if (!r.hasVisualOverflow) cut = false
                    else {
                        val shown = r.getLineEnd(minOf(lines, r.lineCount) - 1, visibleEnd = true)
                        if (text.length - shown <= SHORT_REST) whole = true else cut = true
                    }
                }
            },
        )
        if (open || (cut && !whole)) Row(
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button, onClickLabel = if (open) tr("Свернуть") else tr("Подробнее")) { open = !open }
                .padding(top = 2.dp, bottom = 2.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (open) tr("Свернуть") else tr("Подробнее"),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            Icon(
                if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                null,
                Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** Hidden text this short (about half a line) is not worth a button: it is shown right away. */
private const val SHORT_REST = 40
