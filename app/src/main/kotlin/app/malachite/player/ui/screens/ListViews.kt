package app.malachite.player.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.malachite.core.i18n.tr
import app.malachite.core.library.LibraryData
import app.malachite.core.library.TrackInfo
import app.malachite.core.text.TextFold
import app.malachite.player.MalachiteApp
import app.malachite.player.data.ListKind
import app.malachite.player.data.ListView
import app.malachite.player.data.Narrow
import app.malachite.player.data.Order
import app.malachite.player.data.setView
import app.malachite.player.ui.components.ChipLine
import app.malachite.player.ui.components.FilterChip
import app.malachite.player.ui.components.SideSlot
import app.malachite.player.ui.components.Swap
import app.malachite.player.ui.components.Swapping

/**
 * One row for every list: the order (a chip that opens the choice), "favourites first", and the
 * filters – the same chips doing the same thing in the songs, the favourites, the albums, the
 * artists and the playlists. [leading] goes first (the "choose" chip of the list).
 */
@Composable
fun ListViewBar(kind: ListKind, view: ListView, modifier: Modifier = Modifier, leading: @Composable () -> Unit = {}) {
    val g = MalachiteApp.graph
    // remembered after the app is closed, or only while it is open – as set for this list
    fun set(v: ListView) = g.settings.setView(kind, v)
    var open by remember { mutableStateOf(false) }
    ChipLine(modifier) {
        leading()
        Box {
            AssistChip(
                onClick = { open = true },
                label = { Swapping(kind.titleOf(view.order), swap = Swap.RISE) { Text(it) } },
                leadingIcon = { Icon(Icons.Filled.Sort, tr("Сортировка"), Modifier.size(18.dp)) },
            )
            DropdownMenu(open, { open = false }) {
                kind.orders.forEach { o ->
                    DropdownMenuItem(
                        text = { Text(kind.titleOf(o), fontWeight = if (o == view.order) FontWeight.Bold else FontWeight.Normal) },
                        leadingIcon = { if (o == view.order) Icon(Icons.Filled.Check, null) else Box(Modifier.size(24.dp)) },
                        onClick = { open = false; set(view.copy(order = o)) },
                    )
                }
                // the favourites, here as well as in the chips beside: on top, or only they
                val only = Narrow.FAVORITE in kind.narrows
                if (kind.favoritesFirst || only) HorizontalDivider(Modifier.padding(vertical = 4.dp))
                if (kind.favoritesFirst) DropdownMenuItem(
                    text = { Text(tr("Сначала избранные"), fontWeight = if (view.favoritesFirst) FontWeight.Bold else FontWeight.Normal) },
                    leadingIcon = { Icon(if (view.favoritesFirst) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, null) },
                    trailingIcon = { if (view.favoritesFirst) Icon(Icons.Filled.Check, null) },
                    onClick = { open = false; set(view.copy(favoritesFirst = !view.favoritesFirst)) },
                )
                if (only) {
                    val on = Narrow.FAVORITE in view.filters
                    DropdownMenuItem(
                        text = { Text(tr("Только избранные"), fontWeight = if (on) FontWeight.Bold else FontWeight.Normal) },
                        leadingIcon = { Icon(if (on) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, null) },
                        trailingIcon = { if (on) Icon(Icons.Filled.Check, null) },
                        onClick = { open = false; set(view.copy(filters = if (on) view.filters - Narrow.FAVORITE else view.filters + Narrow.FAVORITE)) },
                    )
                }
            }
        }
        // back to the usual order without filters, in one tap: a small cross right after the order
        SideSlot(view != kind.default) {
            AssistChip(onClick = { set(kind.default) }, label = { Icon(Icons.Filled.Close, tr("Сбросить"), Modifier.size(18.dp)) })
        }
        if (kind.favoritesFirst) FilterChip(
            view.favoritesFirst, { set(view.copy(favoritesFirst = !view.favoritesFirst)) },
            label = { Text(tr("Сначала избранные")) },
            leadingIcon = { Icon(Icons.Filled.Favorite, null, Modifier.size(16.dp)) },
        )
        kind.narrows.forEach { f ->
            FilterChip(
                f in view.filters,
                onClick = {
                    // "with lyrics" and "without lyrics" cannot both be on
                    val opposite = when (f) { Narrow.WITH_LYRICS -> Narrow.NO_LYRICS; Narrow.NO_LYRICS -> Narrow.WITH_LYRICS; else -> null }
                    val now = if (f in view.filters) view.filters - f else (view.filters + f).let { if (opposite != null) it - opposite else it }
                    set(view.copy(filters = now))
                },
                label = { Text(f.title) },
            )
        }
    }
}

/**
 * What of the player's data [view] reads: a list is filtered and sorted again only when that
 * changed. After every song the data changes (its play count, the time): all the songs were
 * sorted again on the main thread – into a new list, so every row was composed anew.
 * (It is one number, worked out of all the songs' values without making anything: maps of two
 * thousand songs, made and compared in the middle of a change of songs, held it for a tenth of a second.)
 */
fun viewDataKey(data: LibraryData, view: ListView): Long {
    val added = view.order == Order.ADDED
    val plays = view.order == Order.PLAYS
    val last = view.order == Order.LAST_PLAYED
    val hearts = view.favoritesFirst || Narrow.FAVORITE in view.filters
    val heard = Narrow.NEVER_PLAYED in view.filters
    val lyrics = Narrow.WITH_LYRICS in view.filters || Narrow.NO_LYRICS in view.filters
    if (!added && !plays && !last && !hearts && !heard && !lyrics) return 0L
    var key = data.tracks.size.toLong()
    fun mix(v: Long) { key = (key xor v) * -7046029254386353131L; key = key xor (key ushr 29) }
    for ((path, u) in data.tracks) {
        mix(path.hashCode().toLong())
        if (added) mix(u.addedAt)
        if (plays) mix(u.playCount.toLong())
        if (last) mix(u.lastPlayed)
        mix((if (hearts && u.favorite) 1L else 0L) or (if (heard && u.playCount > 0) 2L else 0L) or
            (if (lyrics && u.lyricsId != null) 4L else 0L) or (if (lyrics && u.noLyrics) 8L else 0L))
    }
    return key
}

/** Names turned into sort keys once each (many songs share an artist or an album). */
private class Keys {
    private val known = HashMap<String, String>()
    operator fun get(s: String): String = known.getOrPut(s) { TextFold.strictKey(s) }
}

private val YEAR = Regex("\\d{4}")
private val years = HashMap<String, Int>()

/** The year of a tag as a number ("2003-05-01" → 2003); 0 when there is none. */
fun yearOf(tag: String): Int = if (tag.isBlank()) 0 else synchronized(years) {
    years.getOrPut(tag) { YEAR.find(tag)?.value?.toIntOrNull() ?: 0 }
}

/** When a song came into the main folder (its import, or the file's date). */
private fun added(t: TrackInfo, data: LibraryData): Long = data.user(t.path).addedAt.takeIf { it > 0 } ?: t.lastModified

/** Whether one song passes [f]. */
private fun passes(f: Narrow, t: TrackInfo, data: LibraryData): Boolean {
    val u = data.user(t.path)
    return when (f) {
        Narrow.FAVORITE -> u.favorite
        Narrow.PINNED -> true
        Narrow.WITH_LYRICS -> u.lyricsId != null
        Narrow.NO_LYRICS -> u.lyricsId == null && !u.noLyrics
        Narrow.NO_COVER -> !t.hasArtwork
        Narrow.NO_ALBUM -> t.album.isBlank()
        Narrow.NEVER_PLAYED -> u.playCount == 0
    }
}

/**
 * The songs as [view] wants them. [titleRank]: the place of each song in the library (which
 * keeps them by title) – null when [tracks] is in that order already, as the song tab is.
 */
fun viewSongs(tracks: List<TrackInfo>, view: ListView, data: LibraryData, titleRank: Map<String, Int>? = null): List<TrackInfo> =
    viewIndices(tracks, view, data, titleRank).map { tracks[it] }

/**
 * The same as [viewSongs], told as the places in [tracks] of the songs shown, in the order they
 * are shown: a playlist may hold a song twice, and its rows are told apart by their place in it.
 * [Order.OWN] keeps the order of [tracks]; [Order.TRACK] is an album's (disc, then number).
 */
fun viewIndices(tracks: List<TrackInfo>, view: ListView, data: LibraryData, titleRank: Map<String, Int>? = null): List<Int> {
    var list: List<Int> = if (view.filters.isEmpty()) tracks.indices.toList()
    else tracks.indices.filter { i -> view.filters.all { passes(it, tracks[i], data) } }
    // without the library's ranks [tracks] is in title order itself
    val rank = { i: Int -> titleRank?.get(tracks[i].path) ?: i }
    val keys = Keys()
    fun t(i: Int) = tracks[i]
    /** From the greatest [key] to the least, equal ones as they stand; the key is worked out once for each song, not at every comparison. */
    fun down(key: (Int) -> Long): List<Int> {
        val of = LongArray(tracks.size)
        for (i in list) of[i] = key(i)
        return list.sortedWith { a, b -> of[b].compareTo(of[a]) }
    }
    list = when (view.order) {
        Order.TITLE -> if (titleRank == null) list else list.sortedBy(rank)
        Order.ARTIST -> list.sortedWith(compareBy<Int>({ keys[t(it).displayArtist] }, { keys[t(it).album] }, { t(it).disc }, { t(it).track }).thenBy(rank))
        Order.ALBUM -> list.sortedWith(compareBy<Int>({ keys[t(it).album] }, { t(it).disc }, { t(it).track }).thenBy(rank))
        Order.TRACK -> list.sortedWith(compareBy<Int>({ t(it).disc }, { t(it).track }).thenBy(rank))
        // songs without a year go to the end either way
        Order.NEWEST -> list.sortedWith(compareBy<Int> { yearOf(t(it).year) == 0 }.thenByDescending { yearOf(t(it).year) }.thenBy(rank))
        Order.OLDEST -> list.sortedWith(compareBy<Int> { yearOf(t(it).year) == 0 }.thenBy { yearOf(t(it).year) }.thenBy(rank))
        Order.ADDED -> down { added(t(it), data) }
        Order.PLAYS -> down { (data.user(t(it).path).playCount.toLong() shl 32) + (Int.MAX_VALUE - rank(it)) }
        Order.LAST_PLAYED -> down { data.user(t(it).path).lastPlayed }
        Order.DURATION -> down { t(it).durationMs }
        else -> list
    }
    // within the favourites and within the rest the order stays
    if (view.favoritesFirst) list = list.partition { data.user(t(it).path).favorite }.let { (hearts, rest) -> hearts + rest }
    return list
}

/** What a group of songs (an album, an artist, a playlist) is, worked out once for sorting and filtering. */
private class Facts(tracks: List<TrackInfo>, data: LibraryData) {
    var added = 0L
    var plays = 0
    var lastPlayed = 0L
    var duration = 0L
    var anyNoCover = false
    var allLyrics = tracks.isNotEmpty()
    var anyNoLyrics = false
    var anyNoAlbum = false
    val size = tracks.size

    init {
        for (t in tracks) {
            val u = data.user(t.path)
            added = maxOf(added, u.addedAt.takeIf { it > 0 } ?: t.lastModified)
            plays += u.playCount
            lastPlayed = maxOf(lastPlayed, u.lastPlayed)
            duration += t.durationMs
            if (!t.hasArtwork) anyNoCover = true
            if (u.lyricsId == null) allLyrics = false
            if (u.lyricsId == null && !u.noLyrics) anyNoLyrics = true
            if (t.album.isBlank()) anyNoAlbum = true
        }
    }

    fun passes(f: Narrow, favorite: Boolean, pinned: Boolean): Boolean = when (f) {
        Narrow.FAVORITE -> favorite
        Narrow.PINNED -> pinned
        Narrow.WITH_LYRICS -> allLyrics
        Narrow.NO_LYRICS -> anyNoLyrics
        Narrow.NO_COVER -> anyNoCover
        Narrow.NO_ALBUM -> anyNoAlbum
        Narrow.NEVER_PLAYED -> plays == 0
    }
}

/**
 * Albums, artists or playlists as [view] wants them: filtered by what their songs are, sorted
 * (keys worked out once per item, not at every comparison – that stalled the artist page),
 * favourites first when asked, the pinned ones always on top.
 */
fun <T> viewGroups(
    items: List<T>,
    view: ListView,
    data: LibraryData,
    title: (T) -> String,
    tracks: (T) -> List<TrackInfo>,
    favorite: (T) -> Boolean,
    pinned: (T) -> Boolean = { false },
    artist: (T) -> String = { "" },
    year: (T) -> Int = { 0 },
    albums: (T) -> Int = { 0 },
    created: (T) -> Long = { 0L },
    updated: (T) -> Long = { 0L },
    /** [items] are kept by title already (the library's albums and artists). */
    inTitleOrder: Boolean = false,
): List<T> {
    class Item(val item: T, val facts: Facts, val index: Int)
    var list = items.mapIndexed { i, t -> Item(t, Facts(tracks(t), data), i) }
    if (view.filters.isNotEmpty()) list = list.filter { x -> view.filters.all { f -> x.facts.passes(f, favorite(x.item), pinned(x.item)) } }
    val keys = Keys()
    val byTitle: Comparator<Item> = if (inTitleOrder) compareBy<Item> { it.index } else compareBy<Item> { keys[title(it.item)] }
    val comparator: Comparator<Item> = when (view.order) {
        Order.TITLE -> byTitle
        Order.ARTIST -> compareBy<Item>({ keys[artist(it.item)] }, { year(it.item) }).then(byTitle)
        Order.NEWEST -> compareBy<Item> { year(it.item) == 0 }.thenByDescending { year(it.item) }.then(byTitle)
        Order.OLDEST -> compareBy<Item> { year(it.item) == 0 }.thenBy { year(it.item) }.then(byTitle)
        Order.ADDED -> compareByDescending<Item> { it.facts.added }.then(byTitle)
        Order.PLAYS -> compareByDescending<Item> { it.facts.plays }.then(byTitle)
        Order.LAST_PLAYED -> compareByDescending<Item> { it.facts.lastPlayed }.then(byTitle)
        Order.SIZE -> compareByDescending<Item> { it.facts.size }.then(byTitle)
        Order.ALBUMS -> compareByDescending<Item> { albums(it.item) }.then(byTitle)
        Order.DURATION -> compareByDescending<Item> { it.facts.duration }.then(byTitle)
        Order.CREATED -> compareByDescending<Item> { created(it.item) }.then(byTitle)
        Order.UPDATED -> compareByDescending<Item> { updated(it.item) }.then(byTitle)
        Order.ALBUM, Order.TRACK -> byTitle
        // the list's own order (not offered for groups yet): as they came
        Order.OWN -> compareBy<Item> { it.index }
    }
    // pinned ones on top, then the favourites when asked, each part in the chosen order
    val sorted = list.sortedWith(
        compareBy<Item> { !pinned(it.item) }
            .thenBy { if (view.favoritesFirst) !favorite(it.item) else false }
            .then(comparator),
    )
    return sorted.map { it.item }
}

/** The place of each song in the library's own order (by title). */
fun titleRanks(library: List<TrackInfo>): Map<String, Int> {
    val out = HashMap<String, Int>(library.size * 2)
    library.forEachIndexed { i, t -> out[t.path] = i }
    return out
}

/** Shown when the filters leave nothing: the row of filters stays above it, so they can be undone. */
@Composable
fun NothingMatches(modifier: Modifier = Modifier) {
    app.malachite.player.ui.components.Arriving {
        app.malachite.player.ui.components.NoteCard(
            tr("Ничего не подходит под выбранные фильтры"),
            modifier.padding(horizontal = app.malachite.player.ui.components.Edge.side, vertical = 8.dp),
        )
    }
}
