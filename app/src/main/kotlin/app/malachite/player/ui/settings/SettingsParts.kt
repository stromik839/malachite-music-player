package app.malachite.player.ui.settings

import androidx.compose.material.icons.filled.Restore
import app.malachite.player.ui.components.AlertDialog
import app.malachite.player.ui.components.growing
import app.malachite.player.ui.components.Chips
import app.malachite.core.i18n.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import app.malachite.player.ui.components.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import app.malachite.player.data.AppSettings
import app.malachite.player.data.FontChoice
import app.malachite.player.data.FontPlace
import app.malachite.player.data.fontOf

@Composable
fun SettingsPage(content: @Composable ColumnScope.() -> Unit) {
    // centred and not wider than a comfortable line of text – on tablets and laptops too
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

@Composable
fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        // what a switch brings along rolls out, the cards below glide down
        Column(Modifier.fillMaxWidth().growing().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

/**
 * A description under a setting: a long one is shown in two lines, «Подробнее» under them opens
 * the rest (see ExpandableText); a short one is shown whole.
 */
@Composable
fun Hint(text: String) = app.malachite.player.ui.components.ExpandableText(text)

@Composable
fun SwitchRow(title: String, checked: Boolean, subtitle: String? = null, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Hint(subtitle)
        }
        Switch(checked, onChange)
    }
}

@Composable
fun <T> RadioRow(title: String, selected: T, value: T, onSelect: (T) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .selectable(selected == value, role = androidx.compose.ui.semantics.Role.RadioButton) { onSelect(value) }.padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // the row itself is pressed: the circle stands in line with the words above it
        RadioButton(selected == value, null)
        Spacer(Modifier.width(12.dp))
        Text(title, style = MaterialTheme.typography.bodyLarge)
    }
}

/**
 * A value on a slider. It changes as the finger goes, not when it lets go, so whatever shows it is a live example.
 * A tap on the number opens a small keyboard for an exact one; the arrow beside it brings back [default], this one value only.
 */
@Composable
fun SliderRow(
    title: String, value: Float, range: ClosedFloatingPointRange<Float>, label: (Float) -> String, steps: Int = 0,
    default: Float? = null, /** Changed while the finger goes; not where every step would start some work. */ live: Boolean = true,
    /** An exact value can be typed; not where the slider goes through a list. */ typed: Boolean = true, onChange: (Float) -> Unit,
) {
    var v by remember { mutableFloatStateOf(value) }
    var held by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) }
    val set by androidx.compose.runtime.rememberUpdatedState(onChange)
    var typings by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(value, held, typings) { if (!held) v = value }
    androidx.compose.runtime.LaunchedEffect(held) {
        var last = Float.NaN
        while (held && live) {
            if (v != last) {
                last = v
                val from = android.os.SystemClock.uptimeMillis()
                set(v)
                // what the change costs to show decides how often it is made: the finger is never held up by it
                repeat(2) { androidx.compose.runtime.withFrameNanos { } }
                kotlinx.coroutines.delay(((android.os.SystemClock.uptimeMillis() - from - 32) * 2).coerceIn(0, 300))
            } else androidx.compose.runtime.withFrameNanos { }
        }
    }
    // «65 %» is 0.65 inside: the keyboard speaks as the label does
    val percent = remember(range) { (range.endInclusive.takeIf { it != 0f } ?: range.start).let { e -> numberIn(label(e))?.let { kotlin.math.abs(it / e - 100f) < 2f } == true } }
    val k = if (percent) 100f else 1f
    // a finger goes by neat steps, about a hundred of them; only a typed number is exact
    val grid = remember(range) { ((range.endInclusive - range.start) / 100f).let { x -> val ten = Math.pow(10.0, kotlin.math.floor(kotlin.math.log10(x.toDouble()))).toFloat(); listOf(5f, 2f, 1f).first { it * ten <= x * 1.001f } * ten } }
    Column {
        // what is set on the left, how much of it at the right end, where the slider ends too
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).padding(end = 8.dp), style = MaterialTheme.typography.bodyLarge)
            if (default != null && kotlin.math.abs(v - default) > 0.0005f) androidx.compose.material3.Icon(
                Icons.Filled.Restore, tr("Вернуть как было"),
                Modifier.size(34.dp).clip(CircleShape).clickable { v = default; set(default) }.padding(7.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                exactly(label(v), v * k), Modifier.widthIn(max = 190.dp).clip(RoundedCornerShape(8.dp)).clickable(enabled = typed) { typing = true }.padding(horizontal = 6.dp, vertical = 4.dp),
                style = app.malachite.player.ui.theme.LocalNumbers.current.bodyLarge,
                color = MaterialTheme.colorScheme.primary, textAlign = androidx.compose.ui.text.style.TextAlign.End,
            )
        }
        Slider(
            v, { held = true; v = if (steps > 0) it else (kotlin.math.round(it / grid) * grid).coerceIn(range.start, range.endInclusive) },
            valueRange = range, steps = steps, onValueChangeFinished = { held = false; set(v) },
        )
    }
    if (typing) NumberPad(title, v * k, range.start * k, range.endInclusive * k, percent, { x -> v = (x / k).coerceIn(range.start, range.endInclusive); set(v); typings++ }) { typing = false }
}

@Composable
fun NavRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        Hint(subtitle)
    }
}

@Composable
fun ColorDot(color: Color?, selected: Boolean, size: Int = 36, onClick: () -> Unit) {
    Box(
        Modifier.size(size.dp).clip(CircleShape)
            .background(color ?: MaterialTheme.colorScheme.surfaceVariant)
            .border(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (color == null) Text("A", style = MaterialTheme.typography.labelSmall)
    }
}

/** Colour row: shows the colour and opens a picker. null = "from theme". */
@Composable
fun ColorSetting(title: String, value: Long?, allowDefault: Boolean = true, onChange: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable { open = true }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        // a colour of one's own stays when the theme changes – say so right here
        if (allowDefault) Text(
            if (value == null) tr("как в теме") else tr("свой цвет"),
            Modifier.padding(end = 8.dp),
            style = MaterialTheme.typography.labelSmall,
            color = if (value == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
        )
        ColorDot(value?.let { Color(it.toInt()) }, false, 28) { open = true }
    }
    if (open) ColorPickerDialog(value, allowDefault, { open = false }) { onChange(it); open = false }
}

private val SWATCHES = listOf(
    0xFF2E8B57, 0xFF1B5E20, 0xFF0B3D2E, 0xFF43A047, 0xFF00897B, 0xFF29B6F6, 0xFF1E88E5, 0xFF3949AB, 0xFF8E24AA,
    0xFFD81B60, 0xFFE53935, 0xFFFB8C00, 0xFFFDD835, 0xFF6D4C41, 0xFF546E7A, 0xFF000000, 0xFF101512, 0xFF1E1E1E,
    0xFF2B2B2B, 0xFFFFFFFF, 0xFFF1F8F3,
)

/** Simple HSV picker: hue / saturation / brightness sliders plus ready-made swatches. */
@Composable
fun ColorPickerDialog(initial: Long?, allowDefault: Boolean, onDismiss: () -> Unit, onPick: (Long?) -> Unit) {
    // Starts from the colour of the current theme. It used to start from green, so opening the
    // picker and pressing "choose" pinned green there for good, whatever theme came later.
    val themeColor = MaterialTheme.colorScheme.primary.toArgb()
    val hsv = remember {
        FloatArray(3).also { android.graphics.Color.colorToHSV(initial?.toInt() ?: themeColor, it) }
    }
    var h by remember { mutableFloatStateOf(hsv[0]) }
    var s by remember { mutableFloatStateOf(hsv[1]) }
    var v by remember { mutableFloatStateOf(hsv[2]) }
    val color = Color(android.graphics.Color.HSVToColor(floatArrayOf(h, s, v)))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Цвет")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp)).background(color))
                Text(tr("Оттенок")); Slider(h, { h = it }, valueRange = 0f..360f)
                Text(tr("Насыщенность")); Slider(s, { s = it })
                Text(tr("Яркость")); Slider(v, { v = it })
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SWATCHES.forEach { sw ->
                        ColorDot(Color(sw.toInt()), false, 30) {
                            val arr = FloatArray(3)
                            android.graphics.Color.colorToHSV(sw.toInt(), arr)
                            h = arr[0]; s = arr[1]; v = arr[2]
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                val lum = ColorUtils.calculateLuminance(color.toArgb())
                Hint(if (lum > 0.6) tr("Светлый цвет") else if (lum < 0.08) tr("Очень тёмный цвет") else "")
            }
        },
        confirmButton = { TextButton(onClick = { onPick(color.toArgb().toLong() and 0xFFFFFFFFL) }) { Text(tr("Выбрать")) } },
        dismissButton = {
            Row {
                if (allowDefault) TextButton(onClick = { onPick(null) }) { Text(tr("Как в теме")) }
                TextButton(onClick = onDismiss) { Text(tr("Отмена")) }
            }
        },
    )
}

/**
 * The fonts to choose from, each written with itself. "A file of my own" opens the picker of files:
 * the file is copied into the app under [name], and its path handed over with the choice.
 */
@Composable
fun FontChips(selected: FontChoice, file: String?, name: String, pick: (FontChoice, String?) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(app.malachite.player.ui.components.OpenFile()) { uri: android.net.Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val out = java.io.File(java.io.File(context.filesDir, "fonts").apply { mkdirs() }, "${name}_${System.currentTimeMillis()}.ttf")
        runCatching { context.contentResolver.openInputStream(uri)?.use { i -> out.outputStream().use { i.copyTo(it) } } }
        if (!out.isFile) return@rememberLauncherForActivityResult
        app.malachite.player.ui.theme.fontProblem(out)?.let { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show() }
        pick(FontChoice.CUSTOM, out.absolutePath)
    }
    // the fonts one meets everywhere stay behind one more tap (unless one of them is in use)
    var all by remember { mutableStateOf(selected.known) }
    Chips {
        FontChoice.entries.filter { all || !it.known }.forEach { f ->
            val family = remember(f, file) { app.malachite.player.ui.theme.fontFamily(f, if (f == FontChoice.CUSTOM && selected == f) file else null) }
            FilterChip(selected == f, { if (f == FontChoice.CUSTOM) picker.launch(arrayOf("*/*")) else pick(f, null) }, label = {
                Text(f.title, fontFamily = family, fontSize = MaterialTheme.typography.labelLarge.fontSize * f.size)
            })
        }
        if (!all) androidx.compose.material3.AssistChip(onClick = { all = true }, label = { Text(tr("Известные шрифты…")) })
    }
}

/** One place of the app and its font: a tap opens the fonts to choose from. */
@Composable
fun PlaceFontRow(s: AppSettings, place: FontPlace, up: ((AppSettings) -> AppSettings) -> Unit) {
    var open by androidx.compose.runtime.saveable.rememberSaveable(place) { mutableStateOf(false) }
    val (font, file) = s.fontOf(place)
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { open = !open }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(place.title, style = MaterialTheme.typography.bodyLarge)
            Hint(place.about)
        }
        Text(
            font.title, Modifier.padding(start = 12.dp), color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.bodyLarge.copy(fontFamily = remember(font, file) { app.malachite.player.ui.theme.fontFamily(font, file) }, fontSize = MaterialTheme.typography.labelLarge.fontSize * font.size),
        )
        androidx.compose.foundation.layout.Box(Modifier.padding(start = 4.dp)) { app.malachite.player.ui.components.Chevron(open, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    if (open) FontChips(font, file, "place_${place.name.lowercase()}") { f, path ->
        up {
            it.copy(
                placeFonts = if (f == place.picked) it.placeFonts - place else it.placeFonts + (place to f),
                placeFontFiles = if (path != null) it.placeFontFiles + (place to path) else it.placeFontFiles,
            )
        }
    }
}
