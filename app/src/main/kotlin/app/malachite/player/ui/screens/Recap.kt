package app.malachite.player.ui.screens

import android.content.ContentValues
import android.content.Intent
import android.provider.MediaStore
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.malachite.core.i18n.tr
import app.malachite.core.library.TrackInfo
import app.malachite.player.MalachiteApp
import app.malachite.player.data.Stats
import app.malachite.player.ui.LocalNavigator
import app.malachite.player.ui.components.CoverImage
import kotlinx.coroutines.launch
import java.time.LocalDate

/** What the summary is about: this month or this year. */
private class RecapData(
    val title: String,
    val minutes: Long,
    val minutesBefore: Long,
    val days: Int,
    val bestDay: Pair<LocalDate, Long>?,
    val topSongs: List<Pair<TrackInfo, Int>>,
    val topArtists: List<Pair<String, Int>>,
    val artistCover: Map<String, TrackInfo>,
    val hour: Int?,
    val weekday: Int?,
    val songsSince: LocalDate?,
    val year: Boolean = true,
    /** Albums: (album, its artist) with plays, and a song of each for the cover. */
    val topAlbums: List<Triple<String, String, Int>> = emptyList(),
    val albumCover: Map<String, TrackInfo> = emptyMap(),
)

private val GRADIENTS = listOf(
    listOf(Color(0xFF1B5E3C), Color(0xFF0B1F15)), listOf(Color(0xFF6A1B9A), Color(0xFF1A0526)),
    listOf(Color(0xFFD84315), Color(0xFF2B0A02)), listOf(Color(0xFF0277BD), Color(0xFF021826)),
    listOf(Color(0xFFC2185B), Color(0xFF2A0513)), listOf(Color(0xFF00897B), Color(0xFF021C19)),
    listOf(Color(0xFF283593), Color(0xFF070A24)), listOf(Color(0xFFF9A825), Color(0xFF2A1C02)),
    listOf(Color(0xFF2E7D32), Color(0xFF0A1F0B)),
)

private val MONTHS = listOf("январь", "февраль", "март", "апрель", "май", "июнь", "июль", "август", "сентябрь", "октябрь", "ноябрь", "декабрь")
private val WEEKDAYS = listOf("в понедельник", "во вторник", "в среду", "в четверг", "в пятницу", "в субботу", "в воскресенье")

/**
 * The month's or the year's summary as stories, like the music services' yearly summaries: full
 * screen cards one after another (a tap on the right – next, on the left – back, by themselves
 * every few seconds), the numbers counting up, and the last card to share as a picture.
 */
@Composable
fun RecapScreen(year: Boolean) {
    val g = MalachiteApp.graph
    val nav = LocalNavigator.current
    // taken once on opening: while a song plays the numbers change every few seconds, and working the
    // whole summary out again each time made the cards stutter
    val stats = remember { Stats.state.value }
    val tracks by g.library.tracks.collectAsState()
    val data = remember(stats, tracks, year) {
        val today = LocalDate.now()
        val prefix = if (year) "${today.year}-" else "%d-%02d-".format(today.year, today.monthValue)
        val before = if (year) "${today.year - 1}-" else today.minusMonths(1).let { "%d-%02d-".format(it.year, it.monthValue) }
        val days = stats.dayMs.filter { it.key.startsWith(prefix) && it.value > 0 }
        val byPath = tracks.associateBy { it.path }
        val songs = HashMap<String, Int>()
        stats.songDays.forEach { (d, m) -> if (d.startsWith(prefix)) m.forEach { (p, n) -> songs[p] = (songs[p] ?: 0) + n } }
        // songs are counted by day only since some date; when that date falls inside this period, the
        // plays from before it (the song's whole count minus what the days hold) belong here too –
        // otherwise the summary showed 10 plays of a song the statistics count 75 times
        val since = stats.songDaysSince.takeIf { it > 0 }?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalDate() }
        val periodStart = if (year) today.withDayOfYear(1) else today.withDayOfMonth(1)
        if (since != null && since.isAfter(periodStart)) {
            val tracked = HashMap<String, Int>()
            stats.songDays.values.forEach { m -> m.forEach { (p, n) -> tracked[p] = (tracked[p] ?: 0) + n } }
            val lib = g.library.data.value
            tracks.forEach { t ->
                val before = lib.user(t.path).playCount - (tracked[t.path] ?: 0)
                if (before > 0) songs[t.path] = (songs[t.path] ?: 0) + before
            }
        }
        val topSongs = songs.entries.mapNotNull { e -> byPath[e.key]?.let { it to e.value } }.sortedByDescending { it.second }.take(5)
        val artistPlays = HashMap<String, Int>()
        val artistCover = HashMap<String, TrackInfo>()
        songs.forEach { (p, n) -> byPath[p]?.takeIf { it.displayArtist.isNotBlank() }?.let { t -> artistPlays[t.displayArtist] = (artistPlays[t.displayArtist] ?: 0) + n; artistCover.putIfAbsent(t.displayArtist, t) } }
        val albumPlays = HashMap<Pair<String, String>, Int>()
        val albumCover = HashMap<String, TrackInfo>()
        songs.forEach { (p, n) -> byPath[p]?.takeIf { it.album.isNotBlank() }?.let { t ->
            val k = t.album to t.albumArtist.ifBlank { t.displayArtist }
            albumPlays[k] = (albumPlays[k] ?: 0) + n; albumCover.putIfAbsent(t.album, t)
        } }
        val week = stats.weekHourMs
        val hours = (0 until 24).map { h -> (0 until 7).sumOf { d -> week.getOrElse(d * 24 + h) { 0L } } }
        val weekdays = (0 until 7).map { d -> (0 until 24).sumOf { h -> week.getOrElse(d * 24 + h) { 0L } } }
        RecapData(
            title = if (year) tr("Твой ${today.year}") else tr("Твой ${tr(MONTHS[today.monthValue - 1])}"),
            minutes = days.values.sum() / 60_000,
            minutesBefore = stats.dayMs.filter { it.key.startsWith(before) }.values.sum() / 60_000,
            days = days.size,
            bestDay = days.maxByOrNull { it.value }?.let { LocalDate.parse(it.key) to it.value },
            topSongs = topSongs,
            topArtists = artistPlays.entries.sortedByDescending { it.value }.take(5).map { it.key to it.value },
            artistCover = artistCover,
            hour = hours.withIndex().maxByOrNull { it.value }?.takeIf { it.value > 0 }?.index,
            weekday = weekdays.withIndex().maxByOrNull { it.value }?.takeIf { it.value > 0 }?.index,
            year = year,
            topAlbums = albumPlays.entries.sortedByDescending { it.value }.take(5).map { Triple(it.key.first, it.key.second, it.value) },
            albumCover = albumCover,
            songsSince = stats.songDaysSince.takeIf { it > 0 }?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalDate() },
        )
    }
    val cards = buildList<@Composable () -> Unit> {
        add { Intro(data, year) }
        add { Minutes(data, year) }
        if (data.topSongs.isNotEmpty()) { add { SongOne(data) }; add { TopSongs(data) } }
        if (data.topArtists.isNotEmpty()) { add { ArtistOne(data) }; add { TopArtists(data) } }
        if (data.topAlbums.isNotEmpty()) add { AlbumOne(data) }
        if (data.hour != null) add { Time(data) }
        if (data.bestDay != null) add { BestDay(data) }
        add { Final(data) }
    }
    var page by remember { mutableIntStateOf(0) }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(page) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(6500, easing = LinearEasing))
        if (page < cards.lastIndex) page++
    }
    val scope = rememberCoroutineScope()
    // the whole screen, over the player's own bars
    androidx.compose.ui.window.Dialog(
        onDismissRequest = { nav.back() },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
    val seed = remember(data.title, data.topSongs.firstOrNull()?.first?.path) { (data.topSongs.joinToString { it.first.path } + data.title).hashCode() }
    // its big letters are meant for a phone: in a smaller window all of it is smaller
    androidx.compose.foundation.layout.BoxWithConstraints { val room = this; val usual = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(
        usual.density * minOf(room.maxWidth.value / 340f, room.maxHeight.value / 560f).coerceIn(0.4f, 1f), usual.fontScale)) {
    Box(
        Modifier.fillMaxSize()
            .background(GRADIENTS[page % GRADIENTS.size][1])
            .pointerInput(cards.size) {
                detectTapGestures(
                    onTap = { o -> if (o.x > size.width * 0.33f) { if (page < cards.lastIndex) page++ else nav.back() } else if (page > 0) page-- },
                    onLongPress = { scope.launch { progress.stop() } },
                )
            },
    ) {
        MalachiteStone(GRADIENTS[page % GRADIENTS.size][0], seed + page)
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp, vertical = 12.dp)) {
            // the stories' bars
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                cards.indices.forEach { i ->
                    val f = when { i < page -> 1f; i > page -> 0f; else -> progress.value }
                    Box(Modifier.weight(1f).height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.3f))) {
                        Box(Modifier.fillMaxWidth(f).height(3.dp).background(Color.White))
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                androidx.compose.animation.AnimatedContent(page, transitionSpec = {
                    (androidx.compose.animation.fadeIn(tween(350)) + androidx.compose.animation.scaleIn(tween(350), initialScale = 0.94f))
                        .togetherWith(androidx.compose.animation.fadeOut(tween(200)))
                }, label = "recap") { p -> cards[p.coerceIn(0, cards.lastIndex)]() }
            }
            // above the phone's gesture bar (the full-screen window gets no insets to keep clear of)
            Spacer(Modifier.height(40.dp))
        }
    } } }
    }
}

/**
 * The background: a slice of malachite – wavy bands around a few centres, light and dark shades of
 * the card's colour, slowly moving. The bands come from the person's own listening (the seed), so
 * every summary has its own stone.
 */
@Composable
private fun MalachiteStone(tone: Color, seed: Int) {
    // java.util.Random gives nearly the same first numbers for neighbouring seeds: mixed first,
    // so every page gets a stone of its own
    val mixed = remember(seed) { (seed.toLong() * -7046029254386353131L) xor 0x5DEECE66DL }
    val move = androidx.compose.animation.core.rememberInfiniteTransition(label = "stone")
    val t by move.animateFloat(0f, 6.2832f, androidx.compose.animation.core.infiniteRepeatable(tween(30000, easing = LinearEasing)), label = "stoneT")
    // the bands are made once for a size; only the finished picture glides a little (no redrawing)
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            scaleX = 1.18f; scaleY = 1.18f
            translationX = kotlin.math.sin(t) * size.width * 0.05f
            translationY = kotlin.math.cos(t * 1f) * size.height * 0.03f
        }.drawWithCache {
            val r = java.util.Random(mixed)
            val dark = androidx.compose.ui.graphics.lerp(tone, Color.Black, 0.72f)
            val light = androidx.compose.ui.graphics.lerp(tone, Color.White, 0.08f)
            val maxR = size.maxDimension * (0.9f + r.nextFloat() * 0.4f)
            val bands = ArrayList<Pair<androidx.compose.ui.graphics.Path, Color>>()
            repeat(2 + r.nextInt(3)) { ci ->
                val cx = r.nextFloat() * size.width
                val cy = r.nextFloat() * size.height
                val f1 = 2 + r.nextInt(4)
                val f2 = 5 + r.nextInt(5)
                val p1 = r.nextFloat() * 6.28f
                val p2 = r.nextFloat() * 6.28f
                val stretch = 0.75f + r.nextFloat() * 0.5f
                var radius = maxR * (0.45f + 0.2f * r.nextFloat())
                var k = 0
                while (radius > 10f && k < 40) {
                    val path = androidx.compose.ui.graphics.Path()
                    val steps = 72
                    for (i in 0..steps) {
                        val a = i / steps.toFloat() * 6.2832f
                        val wob = 1f + 0.07f * kotlin.math.sin(a * f1 + p1 + k * 0.35f) + 0.035f * kotlin.math.sin(a * f2 + p2 - k * 0.2f)
                        val x = cx + kotlin.math.cos(a) * radius * wob * stretch
                        val y = cy + kotlin.math.sin(a) * radius * wob
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    path.close()
                    val shade = if (k % 2 == 0) light else androidx.compose.ui.graphics.lerp(tone, Color.Black, 0.3f + 0.3f * r.nextFloat())
                    bands += path to shade.copy(alpha = 0.18f + 0.14f * r.nextFloat())
                    radius *= 0.8f + 0.1f * r.nextFloat()
                    k++
                }
            }
            val shadeOver = Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.15f), Color.Black.copy(alpha = 0.55f)))
            // a hundred see-through bands drawn over each other on every frame were too much for the
            // graphics: they are painted once into a picture, and each frame draws only that picture
            val w = size.width.toInt().coerceAtLeast(1)
            val h = size.height.toInt().coerceAtLeast(1)
            val picture = androidx.compose.ui.graphics.ImageBitmap(w, h)
            androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(
                this, layoutDirection, androidx.compose.ui.graphics.Canvas(picture), size,
            ) {
                drawRect(dark)
                bands.forEach { (path, c) -> drawPath(path, c) }
                drawRect(shadeOver)
            }
            onDrawBehind { drawImage(picture) }
        },
    )
}

@Composable
private fun Big(text: String, size: Int = 64) =
    Text(text, color = Color.White, fontSize = size.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, lineHeight = (size * 1.1f).sp)

@Composable
private fun Small(text: String, alpha: Float = 0.85f) =
    Text(text, color = Color.White.copy(alpha = alpha), fontSize = 18.sp, textAlign = TextAlign.Center, lineHeight = 24.sp)

/** A number that counts up when its card appears. */
@Composable
private fun CountUp(target: Long, suffix: String = "", size: Int = 72) {
    val a = remember(target) { Animatable(0f) }
    LaunchedEffect(target) { a.animateTo(1f, tween(1400, easing = FastOutSlowInEasing)) }
    Big("%,d".format((target * a.value).toLong()).replace(',', ' ') + suffix, size)
}

@Composable
private fun Card(content: @Composable () -> Unit) =
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) { content() }

@Composable
private fun Intro(d: RecapData, year: Boolean) = Card {
    Small("Malachite", 0.7f)
    Big(d.title, 54)
    Small(if (year) tr("Год в музыке: сколько, что и когда ты слушал") else tr("Месяц в музыке: сколько, что и когда ты слушал"))
}

@Composable
private fun Minutes(d: RecapData, year: Boolean) = Card {
    Small(tr("Ты слушал музыку"))
    CountUp(d.minutes, size = 80)
    Small(tr("минут — это ${d.minutes / 60} ч ${d.minutes % 60} мин, ${d.days} дн. с музыкой"))
    if (d.minutesBefore > 0) {
        val pct = ((d.minutes - d.minutesBefore) * 100 / d.minutesBefore).toInt()
        val minus = -pct
        Small(when {
            pct >= 0 && year -> tr("на $pct % больше, чем в прошлом году")
            pct >= 0 -> tr("на $pct % больше, чем в прошлом месяце")
            year -> tr("на $minus % меньше, чем в прошлом году")
            else -> tr("на $minus % меньше, чем в прошлом месяце")
        }, 0.7f)
    }
}

@Composable
private fun SongOne(d: RecapData) = Card {
    val (t, n) = d.topSongs.first()
    Small(tr("Песня номер один"))
    CoverImage(t, size = 220.dp, corner = 22.dp, sizePx = 700)
    Big(t.displayTitle, 34)
    Small(t.displayArtist)
    Small(tr("$n раз"), 0.7f)
}

@Composable
private fun TopSongs(d: RecapData) = Card {
    Small(tr("Твои песни"))
    d.topSongs.forEachIndexed { i, (t, n) -> RankRow(i + 1, t, t.displayTitle, t.displayArtist, n) }
}

@Composable
private fun ArtistOne(d: RecapData) = Card {
    val (a, n) = d.topArtists.first()
    val total = d.topArtists.sumOf { it.second }.coerceAtLeast(1)
    Small(tr("Исполнитель номер один"))
    CoverImage(d.artistCover[a], size = 220.dp, corner = 110.dp, sizePx = 700)
    Big(a, 38)
    Small(tr("$n прослушиваний — ${n * 100 / total} % твоей музыки"), 0.75f)
}

@Composable
private fun AlbumOne(d: RecapData) = Card {
    val (album, artist, n) = d.topAlbums.first()
    Small(tr("Альбом номер один"))
    CoverImage(d.albumCover[album], size = 220.dp, corner = 20.dp, sizePx = 700)
    Big(album, 34)
    Small(artist, 0.85f)
    Small(tr("$n прослушиваний"), 0.75f)
    d.topAlbums.drop(1).take(3).forEachIndexed { i, (a, ar, _) -> Small("${i + 2}. $a — $ar", 0.6f) }
}

@Composable
private fun TopArtists(d: RecapData) = Card {
    Small(tr("Твои исполнители"))
    d.topArtists.forEachIndexed { i, (a, n) -> RankRow(i + 1, d.artistCover[a], a, "", n) }
}

@Composable
private fun RankRow(place: Int, cover: TrackInfo?, title: String, subtitle: String, n: Int) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("$place", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(40.dp))
        CoverImage(cover, size = 54.dp, corner = 10.dp, sizePx = 200)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotEmpty()) Text(subtitle, color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("$n", color = Color.White.copy(alpha = 0.8f), fontSize = 16.sp)
    }
}

@Composable
private fun Time(d: RecapData) = Card {
    val h = d.hour ?: 0
    val who = when (h) { in 0..4 -> tr("Ночной слушатель"); in 5..10 -> tr("Утренний слушатель"); in 11..16 -> tr("Дневной слушатель"); else -> tr("Вечерний слушатель") }
    Small(tr("Чаще всего музыка играет"))
    Big("%02d:00".format(h), 80)
    Big(who, 30)
    d.weekday?.let { Small(tr("а больше всего —") + " " + tr(WEEKDAYS[it]), 0.75f) }
}

@Composable
private fun BestDay(d: RecapData) = Card {
    val (day, ms) = d.bestDay ?: return@Card
    Small(tr("Самый музыкальный день"))
    Big("${day.dayOfMonth}.%02d".format(day.monthValue), 80)
    Small(tr("${ms / 3_600_000} ч ${ms / 60_000 % 60} мин музыки за один день"))
}

@Composable
private fun Final(d: RecapData) {
    val context = LocalContext.current
    val layer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        // the card that is shared as a picture
        Column(
            Modifier.fillMaxWidth().drawWithContent { layer.record { this@drawWithContent.drawContent() }; drawLayer(layer) }
                .clip(RoundedCornerShape(24.dp)).background(Color(0xFF0B1F15)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Box(Modifier.fillMaxWidth()) {
            Box(Modifier.matchParentSize()) { MalachiteStone(Color(0xFF1B5E3C), d.title.hashCode() * 31 + 7) }
            Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(d.title, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            // the top covers in a row: a summary of the person's own music, hard to fake
            Row(horizontalArrangement = Arrangement.spacedBy((-14).dp)) { d.topSongs.forEach { (t, _) -> CoverImage(t, size = 54.dp, corner = 27.dp, sizePx = 200) } }
            // each line says what it is: someone seeing the picture alone understands it
            Fact(if (d.year) tr("Музыки за год") else tr("Музыки за месяц"), tr("${d.minutes} минут · ${d.days} дн. с музыкой"))
            d.topSongs.firstOrNull()?.let { (t, n) -> Fact(tr("Песня, которая звучала чаще всего"), t.displayTitle + " — " + t.displayArtist + " · " + tr("$n раз")) }
            d.topArtists.firstOrNull()?.let { (a, _) -> Fact(tr("Любимый исполнитель"), a) }
            d.topAlbums.firstOrNull()?.let { (a, ar, _) -> Fact(tr("Любимый альбом"), "$a — $ar") }
            d.hour?.let { Fact(tr("Больше всего музыки звучит"), tr("около %02d:00").format(it)) }
            Spacer(Modifier.height(6.dp))
            Text(if (d.year) tr("Итоги года · Malachite") else tr("Итоги месяца · Malachite"), color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
            }
          }
        }
        Button(
            onClick = {
                scope.launch {
                    runCatching {
                        val bmp = layer.toImageBitmap().asAndroidBitmap()
                        val values = ContentValues().apply {
                            put(MediaStore.Images.Media.DISPLAY_NAME, "Malachite-recap-${System.currentTimeMillis()}.png")
                            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                            if (android.os.Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Malachite")
                        }
                        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching
                        context.contentResolver.openOutputStream(uri)?.use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), tr("Поделиться итогами")))
                    }
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
        ) { Text(tr("Поделиться")) }
    }
}

/** A line of the shared card: what it is (small) and the value itself. */
@Composable
private fun Fact(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, textAlign = TextAlign.Center)
        Text(value, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
    }
}
