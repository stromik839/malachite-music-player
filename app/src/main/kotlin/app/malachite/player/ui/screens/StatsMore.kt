package app.malachite.player.ui.screens

import app.malachite.player.ui.components.gliding
import app.malachite.player.ui.components.songsCount
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import app.malachite.player.ui.components.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.malachite.core.i18n.tr
import app.malachite.core.library.TrackInfo
import app.malachite.player.MalachiteApp
import app.malachite.player.data.ChartStyle
import app.malachite.player.data.Stats
import app.malachite.player.ui.LocalNavigator
import app.malachite.player.ui.Screen
import app.malachite.player.ui.settings.Group
import app.malachite.player.ui.settings.Hint
import app.malachite.player.ui.settings.SettingsPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** For how long the lists count: the last week, the last month or everything. */
private enum class Period(val days: Int?, val title: String) {
    WEEK(7, tr("7 дней")), MONTH(30, tr("30 дней")), ALL(null, tr("Всё время")),
}

/** One row of a full list: what it is, its cover, its names, how often it was played. */
private class Entry(val cover: TrackInfo?, val title: String, val subtitle: String, val plays: Int, val open: () -> Unit)

/**
 * Detailed statistics: two weeks against the two before, a calendar of the last months, the
 * rhythm of the week, the shares of the artists and the full lists of songs, albums and artists
 * for a week, a month or all the time, with a search.
 */
@Composable
fun StatsMoreScreen(startTab: Int) {
    val g = MalachiteApp.graph
    val nav = LocalNavigator.current
    val stats by Stats.state.collectAsState()
    val settings by g.settings.state.collectAsState()
    val tracks by g.library.tracks.collectAsState()
    val albums by g.library.albums.collectAsState()
    val artists by g.library.artists.collectAsState()
    val data by g.library.data.collectAsState()
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { Stats.ensureLoaded() } }
    val style = settings.statsChart

    var period by rememberSaveable { mutableStateOf(Period.ALL) }
    var tab by rememberSaveable { mutableIntStateOf(startTab.coerceIn(0, 2)) }
    var query by rememberSaveable { mutableStateOf("") }

    // plays of each song for the period: the play counts for all the time, the days for the rest
    val plays: Map<String, Int> = remember(period, stats, data, tracks) {
        val d = period.days
        if (d == null) tracks.associate { it.path to data.user(it.path).playCount }.filterValues { it > 0 }
        else Stats.playsInLast(stats, d)
    }

    val entries: List<Entry> = remember(tab, plays, tracks, albums, artists) {
        when (tab) {
            0 -> {
                val ordered = tracks.filter { (plays[it.path] ?: 0) > 0 }.sortedByDescending { plays[it.path] ?: 0 }
                ordered.mapIndexed { i, t ->
                    Entry(t, t.displayTitle, t.displayArtist, plays[t.path] ?: 0) { g.player.play(ordered, i) }
                }
            }
            1 -> albums.filter { !it.hasNoAlbum() }.map { a -> a to a.tracks.sumOf { plays[it.path] ?: 0 } }
                .filter { it.second > 0 }.sortedByDescending { it.second }
                .map { (a, n) -> Entry(a.cover, a.title, a.artist, n) { nav.push(Screen.AlbumDetail(a.key)) } }
            else -> artists.map { a -> a to a.tracks.sumOf { plays[it.path] ?: 0 } }
                .filter { it.second > 0 }.sortedByDescending { it.second }
                .map { (a, n) -> Entry(a.albums.firstOrNull()?.cover, a.name, songsCount(a.tracks.size), n) { nav.push(Screen.ArtistDetail(a.key)) } }
        }
    }
    val q = query.trim()
    val shown = remember(entries, q) { if (q.isEmpty()) entries else entries.filter { it.title.contains(q, true) || it.subtitle.contains(q, true) } }
    val keys = remember(shown) { app.malachite.player.ui.components.uniqueKeys(shown.map { "$tab|${it.title}|${it.subtitle}" }) }
    val max = shown.maxOfOrNull { it.plays } ?: 1

    // A list, not one long column: only the rows on the screen are made (a thousand songs laid
    // out at once froze the screen for a second)
    androidx.compose.foundation.lazy.LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
    ) {
        item("head") {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Period.entries.forEach { p -> FilterChip(period == p, { period = p }, label = { Text(p.title, maxLines = 1, softWrap = false) }) }
        }
        val periodDays = period.days
        if (periodDays != null && stats.songDaysSince > 0) {
            val since = Instant.ofEpochMilli(stats.songDaysSince).atZone(ZoneId.systemDefault()).toLocalDate()
            if (since.isAfter(LocalDate.now().minusDays(periodDays.toLong()))) {
                Hint(tr("Песни по дням считаются с ${since.dayOfMonth}.%02d — до этого видно только «Всё время»").format(since.monthValue))
            }
        }

        // ---- the month or the year in a few numbers
        Group(tr("Итоги")) {
            // the summary as stories, like the music services' yearly ones
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.Button(onClick = { nav.push(Screen.Recap(false)) }, modifier = Modifier.weight(1f)) { Text(tr("Итоги месяца"), maxLines = 1) }
                androidx.compose.material3.Button(onClick = { nav.push(Screen.Recap(true)) }, modifier = Modifier.weight(1f)) { Text(tr("Итоги года"), maxLines = 1) }
            }
            var year by rememberSaveable { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(!year, { year = false }, label = { Text(tr("Этот месяц"), maxLines = 1, softWrap = false) })
                FilterChip(year, { year = true }, label = { Text(tr("Этот год"), maxLines = 1, softWrap = false) })
            }
            val today = LocalDate.now()
            val prefix = if (year) "${today.year}-" else "%d-%02d-".format(today.year, today.monthValue)
            val days = stats.dayMs.filter { it.key.startsWith(prefix) && it.value > 0 }
            val best = days.maxByOrNull { it.value }
            val songs = HashMap<String, Int>().also { m -> stats.songDays.forEach { (d, pm) -> if (d.startsWith(prefix)) pm.forEach { (pth, n) -> m[pth] = (m[pth] ?: 0) + n } } }
            val byPath = remember(tracks) { tracks.associateBy { it.path } }
            val topSong = songs.maxByOrNull { it.value }?.let { byPath[it.key] }
            val topArtist = songs.entries.groupBy { byPath[it.key]?.displayArtist }.filterKeys { !it.isNullOrBlank() }
                .mapValues { e -> e.value.sumOf { it.value } }.maxByOrNull { it.value }?.key
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tile(tr("Музыки"), duration(days.values.sum()), Modifier.weight(1f))
                Tile(tr("Дней с музыкой"), days.size.toString(), Modifier.weight(1f))
            }
            if (best != null) Text(
                tr("Самый музыкальный день") + ": " + LocalDate.parse(best.key).let { "${it.dayOfMonth}.%02d".format(it.monthValue) } + " — " + duration(best.value),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (topSong != null) Text(tr("Песня номер один") + ": «${topSong.displayTitle}» — ${topSong.displayArtist}", style = MaterialTheme.typography.bodyMedium)
            if (topArtist != null) Text(tr("Исполнитель номер один") + ": $topArtist", style = MaterialTheme.typography.bodyMedium)
            if (songs.isEmpty()) Hint(tr("Песни по дням начали считаться недавно: песня и исполнитель номер один появятся, когда вы что-нибудь послушаете."))
        }

        // ---- the last 7 days against the 7 before
        Group(tr("Неделя к неделе")) {
            val today = LocalDate.now()
            val days = (6 downTo 0).map { today.minusDays(it.toLong()) }
            val now = days.map { stats.dayMs[it.toString()] ?: 0L }
            val before = days.map { stats.dayMs[it.minusDays(7).toString()] ?: 0L }
            var picked by rememberSaveable { mutableStateOf<Int?>(null) }
            val p = picked
            val sumNow = now.sum()
            val sumBefore = before.sum()
            Text(
                if (p != null) "${days[p].dayOfMonth}.%02d: ".format(days[p].monthValue) + duration(now[p]) +
                    " · " + tr("неделей раньше") + " " + duration(before[p])
                else duration(sumNow) + "  " + compareText(sumNow, sumBefore),
                style = MaterialTheme.typography.bodyMedium,
            )
            Chart(now, picked, { picked = it }, if (style == ChartStyle.RING) 220.dp else 140.dp,
                style, compare = before)
            if (style != ChartStyle.RING) AxisLabels(days.mapIndexed { i, d -> i to dayName(d) }, 7)
            Hint(
                if (style == ChartStyle.WAVE) tr("Сверху — эта неделя, снизу — прошлая")
                else if (style == ChartStyle.TILES) tr("Верхний ряд — эта неделя, нижний — прошлая")
                else if (style == ChartStyle.BARS) tr("Столбцы — эта неделя, чёрточки — прошлая")
                else tr("Ярким — эта неделя, бледным — прошлая"),
            )
        }

        // ---- a calendar of the last months
        Group(tr("Календарь прослушивания")) {
            var picked by remember { mutableStateOf<LocalDate?>(null) }
            val p = picked
            val active = stats.dayMs.count { it.value > 0 }
            Text(
                if (p != null) "${p.dayOfMonth}.%02d.${p.year}: ".format(p.monthValue) + duration(stats.dayMs[p.toString()] ?: 0L)
                else tr("Дней с музыкой: $active"),
                style = MaterialTheme.typography.bodyMedium,
            )
            CalendarHeat(stats.dayMs, 20, picked) { picked = it }
        }

        // ---- the rhythm of the week
        Group(tr("Ритм недели")) {
            var picked by remember { mutableStateOf<Int?>(null) }
            val p = picked
            val week = stats.weekHourMs
            val names = listOf(tr("понедельник"), tr("вторник"), tr("среда"), tr("четверг"), tr("пятница"), tr("суббота"), tr("воскресенье"))
            Text(
                if (p != null) names[p / 24] + ", %02d:00 — ".format(p % 24) + duration(week.getOrElse(p) { 0L })
                else week.withIndex().maxByOrNull { it.value }?.takeIf { it.value > 0 }
                    ?.let { tr("Чаще всего") + ": " + names[it.index / 24] + ", %02d:00".format(it.index % 24) }
                    ?: tr("Начнёт заполняться, пока вы слушаете музыку"),
                style = MaterialTheme.typography.bodyMedium,
            )
            WeekHourHeat(week, picked) { picked = it }
        }

        // ---- whose music it is
        val byArtist = remember(plays, artists) {
            artists.map { a -> a.name to a.tracks.sumOf { plays[it.path] ?: 0 } }.filter { it.second > 0 }.sortedByDescending { it.second }
        }
        if (byArtist.isNotEmpty()) Group(tr("Доли исполнителей")) {
            ShareBar(byArtist.take(5), byArtist.drop(5).sumOf { it.second })
        }

                Group(tr("Вид графиков")) {
                    ChartStyleChips(style) { v -> g.settings.update { it.copy(statsChart = v) } }
                }
                // ---- the full lists
                Group(tr("Всё, что вы слушали")) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(tr("Песни"), tr("Альбомы"), tr("Исполнители")).forEachIndexed { i, t -> FilterChip(tab == i, { tab = i }, label = { Text(t, maxLines = 1, softWrap = false) }) }
                    }
                    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text(tr("Поиск")) })
                    Text(
                        if (shown.isEmpty()) tr("Ничего не найдено") else tr("${shown.size} · прослушиваний: ${shown.sumOf { it.plays }}"),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        items(shown.size, key = { keys[it] }) { i ->
            val e = shown[i]
            Row(gliding().widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 4.dp)) {
                Text(
                    "${i + 1}", style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(32.dp).align(androidx.compose.ui.Alignment.CenterVertically),
                )
                androidx.compose.foundation.layout.Box(Modifier.weight(1f)) { Ranked(e.cover, e.title, e.subtitle, e.plays, max, e.open) }
            }
        }
    }
}

/** «Пн», «Вт»… for a day under the chart. */
private fun dayName(d: LocalDate): String = when (d.dayOfWeek.value) {
    1 -> tr("Пн"); 2 -> tr("Вт"); 3 -> tr("Ср"); 4 -> tr("Чт"); 5 -> tr("Пт"); 6 -> tr("Сб"); else -> tr("Вс")
}

/** «+25 % к прошлой неделе», «на 10 % меньше, чем неделей раньше». */
private fun compareText(now: Long, before: Long): String = when {
    before <= 0L && now <= 0L -> ""
    before <= 0L -> tr("· неделей раньше музыки не было")
    else -> {
        val pct = ((now - before) * 100 / before).toInt()
        when {
            pct > 0 -> tr("· на $pct % больше, чем неделей раньше")
            pct < 0 -> tr("· на ${-pct} % меньше, чем неделей раньше")
            else -> tr("· столько же, сколько неделей раньше")
        }
    }
}
