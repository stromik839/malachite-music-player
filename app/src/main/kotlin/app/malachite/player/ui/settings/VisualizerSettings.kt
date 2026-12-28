package app.malachite.player.ui.settings

import app.malachite.player.data.VisualizerTune
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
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
    Head(tr("Какой визуализатор"))
    Chips {
        FilterChip(!s.visualizerOld, { up { it.copy(visualizerOld = false) } }, label = { Text(tr("Новый")) })
        FilterChip(s.visualizerOld, { up { it.copy(visualizerOld = true) } }, label = { Text(tr("Прежний")) })
    }
    if (s.visualizerOld) Hint(tr("Такой, каким был до конца декабря: со своим слухом и своим движением. Тонкая настройка есть только у нового"))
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
    SliderRow(tr("Размер строк"), s.visualizerLyricsSize, 0.5f..2.5f, { percent(it) }, default = DEFAULTS.visualizerLyricsSize) { v -> up { it.copy(visualizerLyricsSize = v) } }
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
    tr("Высота"), s.visualizerHeightDp.toFloat().coerceAtMost(highest), 64f..highest, { tr("${it.toInt()} dp") }, steps = ((highest - 64f) / 16f).toInt() - 1, default = DEFAULTS.visualizerHeightDp.toFloat().coerceAtMost(highest)) { v -> up { it.copy(visualizerHeightDp = kotlin.math.round(v).toInt()) } }

/** What can be set for [style]. */
@Composable
private fun LookRows(style: VisualizerStyle, s: AppSettings, up: Change, height: Boolean = true) {
    if (!s.visualizerOld) TuneRows(style, s, up)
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
        SliderRow(tr("Чувствительность"), s.visualizerSensitivity, 0.5f..2f, { percent(it) }, default = DEFAULTS.visualizerSensitivity) { v -> up { it.copy(visualizerSensitivity = v) } }
        SliderRow(
            tr("Скорость падения"), s.visualizerFall, 0.4f..2.5f,
            { v -> when { v < 0.8f -> tr("медленно"); v > 1.4f -> tr("быстро"); else -> tr("обычно") } }, default = DEFAULTS.visualizerFall) { v -> up { it.copy(visualizerFall = v) } }
        Head(tr("Расположение"))
        Chips { VisualizerOrder.entries.forEach { o -> FilterChip(s.visualizerOrder == o, { up { it.copy(visualizerOrder = o) } }, label = { Text(if (style.round) o.round else o.title) }) } }
        if (s.visualizerOrder.name.startsWith("STRONG")) Hint(tr("Полосы стоят не по частоте, а по силе звука в эту секунду: от самой сильной к самой слабой"))
    }
    // the rays around the cover have no place of their own under it
    if (height && style != VisualizerStyle.RING) HeightRow(s, up)
    SliderRow(tr("Появление и исчезание"), s.visualizerFadeMs / 1000f, 0.1f..3f, { tr("%.1f с").format(it) }, default = DEFAULTS.visualizerFadeMs / 1000f) { v -> up { it.copy(visualizerFadeMs = (v * 1000).toInt()) } }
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
    SliderRow(tr("Сила вспышки"), s.visualizerFlareStrength, 0.3f..2.5f, { percent(it) }, default = DEFAULTS.visualizerFlareStrength) { v -> up { it.copy(visualizerFlareStrength = v) } }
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
        { v -> when { v < 0.3f -> tr("часто"); v > 0.75f -> tr("только самое громкое"); else -> tr("на всплесках") } }, default = DEFAULTS.visualizerFlareRarity) { v -> up { it.copy(visualizerFlareRarity = v) } }
    SliderRow(tr("Как быстро гаснет"), s.visualizerFlareFade, 0.3f..3f, { percent(it) }, default = DEFAULTS.visualizerFlareFade) { v -> up { it.copy(visualizerFlareFade = v) } }
    SwitchRow(tr("Увеличение"), s.visualizerFlareScale) { v -> up { it.copy(visualizerFlareScale = v) } }
    // (the phone's graphics can do it from Android 12 on)
    val glows = android.os.Build.VERSION.SDK_INT >= 31
    if (glows) SwitchRow(tr("Свечение"), s.visualizerFlareGlow, tr("Мягкий свет вокруг визуализатора")) { v -> up { it.copy(visualizerFlareGlow = v) } }
    if (glows && s.visualizerFlareGlow) SliderRow(tr("Сила свечения"), s.visualizerGlowAmount, 0.1f..2f, { percent(it) }, default = DEFAULTS.visualizerGlowAmount) { v -> up { it.copy(visualizerGlowAmount = v) } }
    SwitchRow(tr("Встряска"), s.visualizerFlareShake, tr("Визуализатор чуть дрожит на самых сильных ударах")) { v -> up { it.copy(visualizerFlareShake = v) } }
    if (s.visualizerFlareShake) {
        SliderRow(tr("Сила встряски"), s.visualizerShakeAmount, 0.1f..2f, { percent(it) }, default = DEFAULTS.visualizerShakeAmount) { v -> up { it.copy(visualizerShakeAmount = v) } }
        SliderRow(tr("Скорость встряски"), s.visualizerShakeSpeed, 0.1f..2f, { percent(it) }, default = DEFAULTS.visualizerShakeSpeed) { v -> up { it.copy(visualizerShakeSpeed = v) } }
    }
}

/** The fine tuning: how the bars or the line of the oscilloscope move and look. */
@Composable
private fun TuneRows(style: VisualizerStyle, s: AppSettings, up: Change) {
    val t = s.visualizerTune
    fun put(f: (VisualizerTune) -> VisualizerTune) = up { it.copy(visualizerTune = f(it.visualizerTune)) }
    @Composable fun row(name: String, of: (VisualizerTune) -> Float, about: String? = null, range: ClosedFloatingPointRange<Float> = 0f..1f, label: (Float) -> String = { percent(it) }, set: (VisualizerTune, Float) -> VisualizerTune) {
        SliderRow(name, of(t), range, label, default = of(VisualizerTune())) { x -> put { set(it, x) } }
        if (about != null) Hint(about)
    }
    val scope = style == VisualizerStyle.SCOPE
    if (!scope && !style.ofBands) return
    Head(tr("Тонкая настройка"))
    // (a set of the bars leaves the oscilloscope as it is, and the other way round)
    Chips {
        (if (scope) VisualizerTune.SCOPE else VisualizerTune.BARS).forEach { (name, p) ->
            val made = if (scope) p.copy(smooth = t.smooth, rise = t.rise, spring = t.spring, lag = t.lag, breathe = t.breathe)
            else t.copy(smooth = p.smooth, rise = p.rise, spring = p.spring, lag = p.lag, breathe = p.breathe)
            FilterChip(t == made, { put { made } }, label = { Text(name) })
        }
    }
    if (scope) {
        row(tr("Плавность линии"), { it.scopeSmooth }, tr("Больше — остаются только медленные волны, шипов нет в любой песне. Меньше — видно каждый звук")) { x, v -> x.copy(scopeSmooth = v) }
        row(tr("Крупность волны"), { it.scopeZoom }) { x, v -> x.copy(scopeZoom = v) }
        row(tr("Быстрота линии"), { it.scopeSpeed }, range = 0.06f..0.98f) { x, v -> x.copy(scopeSpeed = v) }
        row(tr("Размах"), { it.scopeSize }, range = 0.2f..1.6f) { x, v -> x.copy(scopeSize = v) }
        row(tr("Толщина линии"), { it.scopeWidth }, range = 0.6f..10f, label = { tr("%.1f dp").format(it) }) { x, v -> x.copy(scopeWidth = v) }
        row(tr("Сужение к краям"), { it.scopeEdges }) { x, v -> x.copy(scopeEdges = v) }
        row(tr("Свечение линии"), { it.scopeGlow }, range = 0f..2f) { x, v -> x.copy(scopeGlow = v) }
        row(tr("Заливка под линией"), { it.scopeFill }) { x, v -> x.copy(scopeFill = v) }
        row(tr("След за линией"), { it.scopeTrail }) { x, v -> x.copy(scopeTrail = v) }
        SwitchRow(tr("Отражение"), t.scopeMirror, tr("Вторая такая же линия навстречу первой")) { v -> put { it.copy(scopeMirror = v) } }
        SwitchRow(tr("Поднимать тихие песни"), t.scopeAuto, tr("Волна всегда занимает всю высоту, как бы тихо ни играла песня")) { v -> put { it.copy(scopeAuto = v) } }
    } else {
        row(tr("Плавность формы"), { it.smooth }, tr("Больше — один ровный холм. Меньше — каждая полоса сама по себе")) { x, v -> x.copy(smooth = v) }
        row(tr("Резкость прыжка"), { it.rise }) { x, v -> x.copy(rise = v) }
        row(tr("Упругость"), { it.spring }, tr("Полосы качаются после прыжка, каждая в своём ритме")) { x, v -> x.copy(spring = v) }
        row(tr("Волна от сильной полосы"), { it.lag }, tr("Дальние полосы подхватывают прыжок чуть позже")) { x, v -> x.copy(lag = v) }
        if (s.visualizerOrder.name.startsWith("STRONG")) row(tr("Общее дыхание"), { it.breathe }, tr("Насколько вся картинка поднимается и опадает разом"), range = 0f..0.9f) { x, v -> x.copy(breathe = v) }
    }
}

/** The page of the visualizer: a small one at the top goes with the song playing now and shows every change at once. */
@Composable
fun VisualizerScreen() {
    val g = app.malachite.player.MalachiteApp.graph
    val s by g.settings.state.collectAsState()
    val st by g.player.state.collectAsState()
    // the lines of the song have a visualizer beside them, for the songs without words: both are set here
    val lines = s.visualizerStyle == VisualizerStyle.LYRICS
    val style = if (lines) s.visualizerInstead else s.visualizerStyle
    WithExample(if (lines) 230.dp else if (style.round) 190.dp else 130.dp, shown = s.visualizer, example = {
        androidx.compose.foundation.layout.Column(Modifier.fillMaxSize().padding(10.dp)) {
            if (lines) androidx.compose.foundation.layout.Box(Modifier.weight(1f).fillMaxWidth()) { app.malachite.player.ui.nowplaying.LyricsExample(small = true) }
            androidx.compose.foundation.layout.Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                app.malachite.player.ui.nowplaying.OwnVisualizer(style, s, Modifier.fillMaxSize())
                if (!st.isPlaying) Text(tr("Включите песню — пример пойдёт вместе с ней"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }) {
        androidx.compose.foundation.layout.Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
            VisualizerGroup(s) { f -> g.settings.update(f) }
        }
    }
}

/** The way to it from the page of the sound. */
@Composable
fun VisualizerEntry(s: AppSettings, up: Change) = Group(tr("Визуализатор")) {
    val nav = app.malachite.player.ui.LocalNavigator.current
    SwitchRow(tr("Показывать под обложкой"), s.visualizer) { v -> up { it.copy(visualizer = v) } }
    androidx.compose.material3.Button(onClick = { nav.push(app.malachite.player.ui.Screen.SettingsVisualizer) }, modifier = Modifier.fillMaxWidth()) { Text(tr("Настроить с живым примером")) }
}
