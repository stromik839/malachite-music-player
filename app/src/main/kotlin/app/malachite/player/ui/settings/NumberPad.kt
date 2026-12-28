package app.malachite.player.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.malachite.core.i18n.tr
import app.malachite.player.data.AppSettings
import app.malachite.player.ui.components.AlertDialog

/** What every setting is before anything is changed: where «back» of a single slider leads. */
internal val DEFAULTS = AppSettings()

private val NUMBER = Regex("[-+−]?\\d+(?:[.,]\\d+)?")

/** The number in a label as a person reads it: «65 %» → 65. */
internal fun numberIn(text: String): Float? = NUMBER.find(text)?.value?.replace('−', '-')?.replace(',', '.')?.toFloatOrNull()

/** At most two digits after the point, and none that say nothing. */
internal fun neat(v: Float): String = "%.2f".format(java.util.Locale.ROOT, v).trimEnd('0').trimEnd('.').let { if (it == "-0") "0" else it }

/** [label] with the number [real] in it where it says a rounded one. */
internal fun exactly(label: String, real: Float): String {
    val n = numberIn(label) ?: return label
    val off = kotlin.math.abs(n - real)
    return if (off > 0.004f && off < 1f) label.replaceFirst(NUMBER, neat(real)) else label
}

/** A small keyboard of the player's own for an exact value: a finger on a slider hits only about where it is. */
@Composable
internal fun NumberPad(title: String, now: Float, from: Float, to: Float, percent: Boolean, onSet: (Float) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val typed = text.toFloatOrNull()
    val fits = typed != null && typed >= from - 0.005f && typed <= to + 0.005f
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text.ifEmpty { neat(now) } + if (percent) " %" else "", style = MaterialTheme.typography.headlineMedium,
                    color = if (text.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else if (fits) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
                Text(tr("От ${neat(from)} до ${neat(to)}"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                listOf("123", "456", "789", ".0<").forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { c ->
                            FilledTonalButton(
                                onClick = {
                                    text = when {
                                        c == '<' -> text.dropLast(1)
                                        c == '.' -> if ('.' in text) text else if (text.isEmpty() || text == "-") text + "0." else "$text."
                                        text.length < 8 -> text + c
                                        else -> text
                                    }
                                },
                                modifier = Modifier.weight(1f).height(50.dp),
                            ) { Text(if (c == '<') "⌫" else c.toString(), style = MaterialTheme.typography.titleLarge) }
                        }
                    }
                }
                if (from < 0f) TextButton(onClick = { text = if (text.startsWith("-")) text.drop(1) else "-$text" }) { Text("+ / −") }
            }
        },
        confirmButton = { TextButton(enabled = fits, onClick = { onSet(typed!!); onDismiss() }) { Text(tr("Готово")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Отмена")) } },
    )
}
