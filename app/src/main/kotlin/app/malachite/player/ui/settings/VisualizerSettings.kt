package app.malachite.player.ui.settings

import app.malachite.core.i18n.tr
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.malachite.player.data.AppSettings
import app.malachite.player.data.FlareColor
import app.malachite.player.data.LyricsCome
import app.malachite.player.data.VisualizerOrder
import app.malachite.player.data.VisualizerReact
import app.malachite.player.data.VisualizerStyle
import app.malachite.player.data.ofBands
import app.malachite.player.data.round
import app.malachite.player.data.turns
import app.malachite.player.ui.components.Chips
import app.malachite.player.ui.components.FilterChip

private typealias Change = ((AppSettings) -> AppSettings) -> Unit

private fun percent(v: Float) = tr("%d %%").format(kotlin.math.round(v * 100).toInt())

/** The visualizer of the song screen: of its many settings only those that change something in the look chosen. */
@Composable
fun VisualizerGroup(s: AppSettings, up: Change) = Group(tr("Визуализатор")) {
    SwitchRow(
        tr("Показывать под обложкой"), s.visualizer,
        tr("Двигается вместе с музыкой. Звук берётся у самого плеера — микрофон и разрешения не нужны"),
    ) { v -> up { it.copy(visualizer = v) } }
    if (!s.visualizer) return@Group
    Chips {
        VisualizerStyle.entries.forEach { v -> FilterChip(s.visualizerStyle == v, { up { it.copy(visualizerStyle = v) } }, label = { Text(v.title) }) }
    }
    Hint(s.visualizerStyle.about)
    if (s.visualizerStyle != VisualizerStyle.LYRICS) LookRows(s.visualizerStyle, s, up)
    else {
        LineRows(s, up)
        // what a song without words by time shows instead
        Head(tr("Если у песни нет текста"))
        Chips {
            VisualizerStyle.entries.filter { it != VisualizerStyle.LYRICS }.forEach { v ->
                FilterChip(s.visualizerInstead == v, { up { it.copy(visualizerInstead = v) } }, label = { Text(v.title) })
            }
        }
        Hint(s.visualizerInstead.about)
        // its own settings are a tap away: they have nothing to do with the lines above
        var open by remember { mutableStateOf(false) }
        TextButton(onClick = { open = !open }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text(if (open) tr("Скрыть настройки замены") else tr("Настроить «${s.visualizerInstead.title}»")) }
        if (open) LookRows(s.visualizerInstead, s, up, height = false)
    }
}

@Composable
private fun Head(text: String) = Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))

/** The lines of the song in the visualizer's place. */
@Composable
private fun LineRows(s: AppSettings, up: Change) {
    SliderRow(tr("Размер строк"), s.visualizerLyricsSize, 0.5f..2.5f, { percent(it) }) { v -> up { it.copy(visualizerLyricsSize = kotlin.math.round(v * 20) / 20f) } }
    Text(tr("Как приходят строки"), style = MaterialTheme.typography.bodyLarge)
    Chips {
        LyricsCome.entries.forEach { c -> FilterChip(s.visualizerLyricsCome == c, { up { it.copy(visualizerLyricsCome = c) } }, label = { Text(c.title) }) }
    }
    if (s.visualizerLyricsCome == LyricsCome.SCROLL)
        SwitchRow(tr("Соседние строки"), s.visualizerLyricsAround, tr("Размытые строки сверху и снизу от той, что поётся")) { v -> up { it.copy(visualizerLyricsAround = v) } }
    HeightRow(s, up, 288f)
    Hint(tr("Шрифт, цвета, закрашивание и скорость смены строк — как в большом тексте. Строка, которой не хватает места, пишется мельче."))
}

@Composable
private fun HeightRow(s: AppSettings, up: Change, highest: Float = 192f) = SliderRow(
    tr("Высота"), s.visualizerHeightDp.toFloat().coerceAtMost(highest), 64f..highest, { tr("${it.toInt()} dp") }, steps = ((highest - 64f) / 16f).toInt() - 1,
) { v -> up { it.copy(visualizerHeightDp = kotlin.math.round(v).toInt()) } }

/** What can be set for [style]. */
@Composable
private fun LookRows(style: VisualizerStyle, s: AppSettings, up: Change, height: Boolean = true) {
    if (style.ofBands) {
        Head(tr("Что показывать"))
        Chips { VisualizerReact.entries.forEach { r -> FilterChip(s.visualizerReact == r, { up { it.copy(visualizerReact = r) } }, label = { Text(r.title) }) } }
        Hint(
            when (s.visualizerReact) {
                VisualizerReact.BEAT -> tr("Начала звуков: любой громкий звук, какой бы инструмент его ни играл, поднимает полосы, и они падают до следующего")
                VisualizerReact.SOUND -> tr("Протяжный голос и подложка тоже держат полосы")
                VisualizerReact.BALANCED -> tr("И начала звуков, и то, что тянется")
            },
        )
        SliderRow(tr("Чувствительность"), s.visualizerSensitivity, 0.5f..2f, { percent(it) }) { v -> up { it.copy(visualizerSensitivity = kotlin.math.round(v * 20) / 20f) } }
        SliderRow(
            tr("Скорость падения"), s.visualizerFall, 0.4f..2.5f,
            { v -> when { v < 0.8f -> tr("медленно"); v > 1.4f -> tr("быстро"); else -> tr("обычно") } },
        ) { v -> up { it.copy(visualizerFall = kotlin.math.round(v * 10) / 10f) } }
        Head(tr("Расположение"))
        Chips { VisualizerOrder.entries.forEach { o -> FilterChip(s.visualizerOrder == o, { up { it.copy(visualizerOrder = o) } }, label = { Text(if (style.round) o.round else o.title) }) } }
        if (s.visualizerOrder.name.startsWith("STRONG")) Hint(tr("Полосы стоят не по частоте, а по силе звука в эту секунду: от самой сильной к самой слабой"))
    }
    // the rays around the cover have no place of their own under it
    if (height && style != VisualizerStyle.RING) HeightRow(s, up)
    SliderRow(tr("Появление и исчезание"), s.visualizerFadeMs / 1000f, 0.1f..3f, { tr("%.1f с").format(it) }) { v -> up { it.copy(visualizerFadeMs = (v * 1000).toInt()) } }
    if (style.ofBands) FlareRows(s, up)
}

/** What the loudest moments do. */
@Composable
private fun FlareRows(s: AppSettings, up: Change) {
    SwitchRow(
        tr("Вспышка на самом громком"), s.visualizerFlare,
        tr("Когда звук доходит до самого сильного места песни, цвета становятся ярче и насыщеннее, а визуализатор чуть больше"),
    ) { v -> up { it.copy(visualizerFlare = v) } }
    if (!s.visualizerFlare) return
    SliderRow(tr("Сила вспышки"), s.visualizerFlareStrength, 0.3f..2.5f, { percent(it) }) { v -> up { it.copy(visualizerFlareStrength = kotlin.math.round(v * 10) / 10f) } }
    Text(tr("Цвет на вспышке"), style = MaterialTheme.typography.bodyLarge)
    // colours that go round by themselves have no opposite one: there it only gets brighter
    val turns = s.shimmerVisualizer.turns
    Chips {
        listOf(
            FlareColor.OPPOSITE to tr("Противоположный"), FlareColor.WARM to tr("Теплее"),
            FlareColor.COLD to tr("Холоднее"), FlareColor.NONE to tr("Только ярче"),
        ).filter { !turns || it.first != FlareColor.OPPOSITE }.forEach { (m, label) ->
            FilterChip(s.visualizerFlareColor == m || (turns && m == FlareColor.NONE && s.visualizerFlareColor == FlareColor.OPPOSITE), { up { it.copy(visualizerFlareColor = m) } }, label = { Text(label) })
        }
    }
    SliderRow(
        tr("Как часто"), s.visualizerFlareRarity, 0f..1f,
        { v -> when { v < 0.3f -> tr("часто"); v > 0.75f -> tr("только самое громкое"); else -> tr("на всплесках") } },
    ) { v -> up { it.copy(visualizerFlareRarity = kotlin.math.round(v * 20) / 20f) } }
    SliderRow(tr("Как быстро гаснет"), s.visualizerFlareFade, 0.3f..3f, { percent(it) }) { v -> up { it.copy(visualizerFlareFade = kotlin.math.round(v * 10) / 10f) } }
    SwitchRow(tr("Увеличение"), s.visualizerFlareScale) { v -> up { it.copy(visualizerFlareScale = v) } }
    // (the phone's graphics can do it from Android 12 on)
    val glows = android.os.Build.VERSION.SDK_INT >= 31
    if (glows) SwitchRow(tr("Свечение"), s.visualizerFlareGlow, tr("Мягкий свет вокруг визуализатора")) { v -> up { it.copy(visualizerFlareGlow = v) } }
    if (glows && s.visualizerFlareGlow) SliderRow(tr("Сила свечения"), s.visualizerGlowAmount, 0.1f..2f, { percent(it) }) { v -> up { it.copy(visualizerGlowAmount = kotlin.math.round(v * 10) / 10f) } }
    SwitchRow(tr("Встряска"), s.visualizerFlareShake, tr("Визуализатор чуть дрожит на самых сильных ударах")) { v -> up { it.copy(visualizerFlareShake = v) } }
    if (s.visualizerFlareShake) {
        SliderRow(tr("Сила встряски"), s.visualizerShakeAmount, 0.1f..2f, { percent(it) }) { v -> up { it.copy(visualizerShakeAmount = kotlin.math.round(v * 10) / 10f) } }
        SliderRow(tr("Скорость встряски"), s.visualizerShakeSpeed, 0.1f..2f, { percent(it) }) { v -> up { it.copy(visualizerShakeSpeed = kotlin.math.round(v * 10) / 10f) } }
    }
}
