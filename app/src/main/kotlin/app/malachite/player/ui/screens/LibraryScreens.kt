package app.malachite.player.ui.screens

import app.malachite.player.ui.components.AlertDialog
import app.malachite.player.ui.components.songsCount
import app.malachite.core.i18n.tr
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.runtime.mutableIntStateOf
import app.malachite.player.ui.components.dragToReorder
import androidx.compose.foundation.gestures.scrollBy
import app.malachite.player.ui.components.dragToChoose
import app.malachite.player.ui.components.keyAt
import androidx.compose.foundation.background
import kotlin.math.roundToInt
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.SortByAlpha
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.malachite.core.library.LibraryLayout
import app.malachite.core.library.TrackInfo
import app.malachite.core.text.TextFold
import app.malachite.player.MalachiteApp
import app.malachite.player.data.currentView
import app.malachite.player.data.setView
import app.malachite.player.data.Album
import app.malachite.player.ui.DialogRequest
import app.malachite.player.ui.LocalNavigator
import app.malachite.player.ui.Navigator
import app.malachite.player.ui.Screen
import app.malachite.player.ui.SmartKind
import app.malachite.player.ui.components.ButtonText
import app.malachite.player.ui.components.CoverImage
import app.malachite.player.ui.components.Edge
import app.malachite.player.ui.components.EmptyState
import app.malachite.player.ui.components.FitText
import app.malachite.player.ui.components.IconSquare
import app.malachite.player.ui.components.InfoPill
import app.malachite.player.ui.components.ItemRow
import app.malachite.player.ui.components.MenuAction
import app.malachite.player.ui.components.NoteCard
import app.malachite.player.ui.components.RowMark
import app.malachite.player.ui.components.SectionTitle
import app.malachite.player.ui.components.SideButton
import app.malachite.player.ui.components.TrackRow
import app.malachite.player.ui.components.formatTime
import app.malachite.player.ui.components.Heart
import app.malachite.player.ui.components.RowEnd
import app.malachite.player.ui.components.SideSlot
import app.malachite.player.ui.components.WhileChoosing
import app.malachite.player.ui.components.chosenTint
import app.malachite.player.ui.components.gliding
import app.malachite.player.ui.components.placeOf
import app.malachite.player.ui.components.rememberChooseTurn
import java.io.File

/** "Share": the files of [tracks] to another app; [done] – what was chosen for it is let go. */
fun shareAction(nav: Navigator, tracks: List<TrackInfo>, done: () -> Unit = {}): MenuAction =
    MenuAction(tr("Поделиться"), app.malachite.player.ui.components.ActionIcons.share) {
        app.malachite.player.data.ShareSongs.share(tracks)?.let { nav.toast(it) }
        done()
    }

/** The context menu shown for every song everywhere in the app. */
fun trackActions(nav: Navigator, t: TrackInfo, queue: List<TrackInfo> = emptyList(), choose: (() -> Unit)? = null): List<MenuAction> {
    val g = MalachiteApp.graph
    val fav = g.library.data.value.user(t.path).favorite
    val albumKey = TextFold.strictKey(t.groupArtist) + "|" + TextFold.strictKey(t.album)
    return listOfNotNull(
        // several at once: the list's own choice starts with this song
        choose?.let { MenuAction(tr("Выбрать несколько"), app.malachite.player.ui.components.ActionIcons.choose) { it() } },
        MenuAction(tr("Играть следующей"), app.malachite.player.ui.components.ActionIcons.next) { g.player.playNext(t) },
        MenuAction(tr("Добавить в очередь"), app.malachite.player.ui.components.ActionIcons.queue) { g.player.addToQueue(listOf(t)) },
        MenuAction(tr("В плейлист…"), app.malachite.player.ui.components.ActionIcons.playlist) { nav.show(DialogRequest.AddToPlaylist(listOf(t.path))) },
        MenuAction(if (fav) tr("Убрать из избранного") else tr("В избранное"), if (fav) app.malachite.player.ui.components.ActionIcons.unfavorite else app.malachite.player.ui.components.ActionIcons.favorite) { g.library.toggleFavorite(t.path) },
        // the file itself, to a messenger, Bluetooth, a cloud…
        if (g.library.isOnline(t.path)) null else shareAction(nav, listOf(t)),
        // not played in shuffle and left out of the smart playlists; the file stays
        if (g.library.isOnline(t.path)) null else {
            val disliked = g.library.data.value.user(t.path).disliked
            MenuAction(if (disliked) tr("Снова нравится") else tr("Не нравится"), if (disliked) app.malachite.player.ui.components.ActionIcons.dislikeOff else app.malachite.player.ui.components.ActionIcons.dislike) {
                g.library.setDisliked(listOf(t.path), !disliked)
                nav.toast(if (disliked) tr("Песня снова играет вперемешку") else tr("Не нравится: песня не играет вперемешку и не попадает в умные плейлисты"))
            }
        },
        MenuAction(tr("Найти текст"), app.malachite.player.ui.components.ActionIcons.lyrics) { nav.show(DialogRequest.FindLyrics(t)) },
        MenuAction(tr("Синхронизация текста"), app.malachite.player.ui.components.ActionIcons.sync) { nav.push(Screen.LyricsSync(t.path)) },
        MenuAction(if (t.hasArtwork) tr("Заменить обложку") else tr("Найти обложку"), app.malachite.player.ui.components.ActionIcons.cover) { nav.show(DialogRequest.FindCover(listOf(t))) },
        MenuAction(tr("Изменить теги"), app.malachite.player.ui.components.ActionIcons.tags) { nav.show(DialogRequest.EditTags(t)) },
        // this one file: names, tags, cover, lyrics… – the steps are chosen in the window that opens
        if (g.library.isOnline(t.path)) null else MenuAction(tr("Исцелить"), app.malachite.player.ui.components.ActionIcons.heal) { nav.show(DialogRequest.HealSelected(listOf(t.path))) },
        MenuAction(tr("К исполнителю"), app.malachite.player.ui.components.ActionIcons.artist) { nav.push(Screen.ArtistDetail(TextFold.strictKey(t.groupArtist))) },
        MenuAction(tr("К альбому"), app.malachite.player.ui.components.ActionIcons.album) { nav.push(Screen.AlbumDetail(albumKey)) },
        MenuAction(tr("Сведения о файле"), app.malachite.player.ui.components.ActionIcons.info) { nav.show(DialogRequest.Info(t)) },
        MenuAction(tr("Удалить (в корзину)"), app.malachite.player.ui.components.ActionIcons.delete, danger = true) { nav.show(DialogRequest.Delete(t)) },
    )
}

/**
 * A list of songs. A long press (or "choose several" in a song's menu, or the button next to
 * "listen") starts choosing: taps then choose, the panel on top does things with all of them.
 */
@Composable
fun TrackList(
    tracks: List<TrackInfo>,
    header: (@Composable () -> Unit)? = null,
    numbered: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(bottom = 16.dp),
    /** More things to do with the chosen songs, for this list only ("remove from the playlist"). */
    extraActions: (List<TrackInfo>) -> List<MenuAction> = { emptyList() },
    /** The list's name within its screen: its scroll position is kept under it (see Places). */
    place: String = "songs",
    /** Other rows shown in place of the songs (an artist's albums): the top of the page stays as it is, the rows change softly. */
    instead: (androidx.compose.foundation.lazy.LazyListScope.() -> Unit)? = null,
) {
    val g = MalachiteApp.graph
    val nav = LocalNavigator.current
    // Each row follows only its own "playing" and "favourite". The list used to read the whole
    // player state and the whole data: each of the five to eight player events of one "next"
    // composed every row on the screen again (with its menu), and the list stuttered.
    val playerState = app.malachite.player.ui.rememberPlayerForPages()
    val playingPath = remember { androidx.compose.runtime.derivedStateOf { playerState.value.currentPath } }
    val dataState = g.library.data.collectAsState()
    val sel = app.malachite.player.ui.components.rememberSelection("songs")
    val keys = remember(tracks) { tracks.map { it.path } }
    androidx.compose.runtime.LaunchedEffect(keys) { sel.retain(keys) }
    androidx.compose.runtime.LaunchedEffect(instead != null) { if (instead != null) sel.close() }
    val chosen = { tracks.filter { it.path in sel } }
    val batch = { songsActions(nav, chosen(), done = { sel.close() }, extra = extraActions(chosen())) }
    Column(Modifier.fillMaxSize()) {
        val byPath = remember(tracks) { tracks.associateBy { it.path } }
        WhileChoosing(sel) {
            app.malachite.player.ui.components.SelectionBar(
                sel, keys, remember(tracks) { songPicks(tracks) }, remember(byPath) { songsByName { byPath[it] } }, batch,
                groups = remember(tracks) { songGroups(tracks) },
            )
        }
        val turn = rememberChooseTurn(sel.active)
        val sounding = remember { androidx.compose.runtime.derivedStateOf { playerState.value.isPlaying } }
        val listState = app.malachite.player.ui.rememberPlaceListState(place)
        var menuFor by remember { mutableStateOf<String?>(null) }
        app.malachite.player.ui.components.SelectionMenu(menuFor != null, { menuFor = null }, tr("Выбрано: ${sel.size}"), batch)
        androidx.compose.runtime.CompositionLocalProvider(app.malachite.player.ui.components.LocalListSelection provides sel.takeIf { instead == null }) {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().dragToChoose(sel, keys, { listState.keyAt(it) }, { listState.scrollBy(it) }) { menuFor = it },
                state = listState, contentPadding = contentPadding,
            ) {
                if (header != null) item(key = "\u0000header") { header() }
                if (instead != null) instead()
                else itemsIndexed(tracks, key = { _, t -> t.path }) { i, t ->
                    val choosing = sel.active
                    val playing by remember(t.path) { androidx.compose.runtime.derivedStateOf { playingPath.value == t.path } }
                    val favorite by remember(t.path) { androidx.compose.runtime.derivedStateOf { dataState.value.user(t.path).favorite } }
                    TrackRow(
                        modifier = gliding(),
                        turn = turn,
                        place = remember(choosing) { listState.placeOf(i + if (header != null) 1 else 0) },
                        sounding = playing && sounding.value,
                        track = t,
                        playing = playing,
                        favorite = favorite,
                        onClick = if (choosing) ({ sel.toggle(t.path) }) else ({ g.player.play(tracks, i) }),
                        actions = emptyList(),
                        number = if (numbered) t.track else null,
                        selected = if (choosing) t.path in sel else null,
                        onLongPressChoosing = { if (t.path !in sel) sel.toggle(t.path) },
                        // the menu is made when it opens, not with every row
                        menuActions = if (choosing) batch else ({ trackActions(nav, t, tracks) { sel.start(t.path) } }),
                    )
                }
            }
        }
    }
}

@Composable
fun PlayButtons(tracks: List<TrackInfo>, /** More small buttons, each in a [SideSlot] with 8 dp before it. */ extra: (@Composable () -> Unit)? = null) {
    val g = MalachiteApp.graph
    // On a narrow screen (a phone with the tab panel at the side) the icons step aside, so the
    // words stay on one line ("Вперемешку" used to break into "Вперем / ешку").
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = Edge.side, vertical = 8.dp)) {
        val narrow = maxWidth < 300.dp
        val pad = PaddingValues(horizontal = 12.dp)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // (their colours glide to the next song's, see Glides)
            Button(
                onClick = { g.player.play(tracks, 0) }, enabled = tracks.isNotEmpty(), modifier = Modifier.weight(1f), contentPadding = pad,
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = app.malachite.player.ui.theme.accentNow.value),
            ) {
                if (!narrow) { Icon(Icons.Filled.PlayArrow, null, Modifier.size(22.dp)); Spacer(Modifier.width(6.dp)) }
                ButtonText(tr("Слушать"))
            }
            Spacer(Modifier.width(8.dp))
            FilledTonalButton(
                onClick = { g.player.play(tracks, 0, shuffle = true) }, enabled = tracks.isNotEmpty(), modifier = Modifier.weight(1f), contentPadding = pad,
                colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(containerColor = app.malachite.player.ui.theme.tonalNow.value),
            ) {
                if (!narrow) { Icon(Icons.Filled.Shuffle, null, Modifier.size(22.dp)); Spacer(Modifier.width(6.dp)) }
                ButtonText(tr("Вперемешку"))
            }
            // choosing several songs of this list
            val sel = app.malachite.player.ui.components.LocalListSelection.current
            SideSlot(sel != null && !sel.active && tracks.size > 1, before = 8.dp) {
                SideButton(Icons.Filled.CheckBox, tr("Выбрать несколько")) { sel?.start() }
            }
            extra?.invoke()
        }
    }
}

private enum class SearchScope(val title: String) { ALL(tr("Всё")), SONGS(tr("Песни")), ALBUMS(tr("Альбомы")), ARTISTS(tr("Исполнители")), PLAYLISTS(tr("Плейлисты")) }

@Composable
fun SongsScreen() {
    val g = MalachiteApp.graph
    val tracks by g.library.tracks.collectAsState()
    val scan by g.library.scan.collectAsState()
    val dataState = g.library.data.collectAsState()
    val settings by g.settings.state.collectAsState()
    val view = settings.currentView(app.malachite.player.data.ListKind.SONGS)
    val nav = LocalNavigator.current
    if (tracks.isEmpty() && !scan.running) {
        EmptyState(Icons.Filled.LibraryMusic, tr("Главная папка пуста"), tr("Песни появятся после импорта с устройства.")) {
            Button(onClick = { nav.push(Screen.ImportScreen) }) { Text(tr("Найти песни на устройстве")) }
        }
        return
    }
    // Sorted again only when what the order and the filters read changed: after every song the
    // data changes (its play count, the time), and all the songs were filtered and sorted again on
    // the main thread – into a new list, so every row on the screen was composed anew.
    val dataKey by remember(view) { androidx.compose.runtime.derivedStateOf { viewDataKey(dataState.value, view) } }
    val sorted = remember(tracks, view, dataKey) {
        if (view == app.malachite.player.data.ListView()) tracks else viewSongs(tracks, view, dataState.value)
    }
    Column {
        if (scan.running) LinearProgressIndicator(Modifier.fillMaxWidth())
        TrackList(sorted, header = {
            Column {
                PlayButtons(sorted)
                ListViewBar(app.malachite.player.data.ListKind.SONGS, view) {
                    InfoPill(
                        songsCount(sorted.size) + " • " + formatTime(remember(sorted) { sorted.sumOf { it.durationMs } }) + if (view.filters.isNotEmpty()) tr(" (из ${tracks.size})") else "",
                        Icons.Filled.MusicNote,
                    )
                }
                if (sorted.isEmpty()) NothingMatches()
            }
        })
    }
}

@Composable
fun AlbumCard(a: Album, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick).padding(8.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            CoverImage(a.cover, Modifier.fillMaxSize(), size = 400.dp, corner = 14.dp, sizePx = 400)
        }
        Text(a.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
        Text("${a.artist} • ${a.tracks.size}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ArtistsScreen() {
    val g = MalachiteApp.graph
    val all by g.library.artists.collectAsState()
    val nav = LocalNavigator.current
    if (all.isEmpty()) {
        EmptyState(Icons.Filled.Person, tr("Нет исполнителей"), tr("Добавьте песни в главную папку."))
        return
    }
    val settings by g.settings.state.collectAsState()
    val view = settings.currentView(app.malachite.player.data.ListKind.ARTISTS)
    val shelf by app.malachite.player.data.Shelf.state.collectAsState()
    androidx.compose.runtime.LaunchedEffect(Unit) { app.malachite.player.data.Shelf.ensureLoaded() }
    // only what this order reads of the player's data: after every song the data changes
    val dataState = g.library.data.collectAsState()
    val dataKey by remember(view) { androidx.compose.runtime.derivedStateOf { viewDataKey(dataState.value, view) } }
    val artists = remember(all, view, dataKey, shelf.favoriteArtists) {
        viewGroups(
            all, view, dataState.value, title = { it.name }, tracks = { it.tracks }, favorite = { it.key in shelf.favoriteArtists },
            albums = { it.albums.size }, inTitleOrder = true,
        )
    }
    val sel = app.malachite.player.ui.components.rememberSelection("artists")
    val keys = remember(artists) { artists.map { it.key } }
    androidx.compose.runtime.LaunchedEffect(keys) { sel.retain(keys) }
    val batch = { songsActions(nav, artists.filter { it.key in sel }.flatMap { it.tracks }, done = { sel.close() }) }
    Column(Modifier.fillMaxSize()) {
        val byKey = remember(artists) { artists.associateBy { it.key } }
        WhileChoosing(sel) {
            app.malachite.player.ui.components.SelectionBar(
                sel, keys, remember(artists) { groupPicks(artists, { it.key }, { it.tracks }) },
                remember(byKey) { app.malachite.player.ui.components.ByName(listOf(tr("Исполнитель") to { k: String -> listOfNotNull(byKey[k]?.name) })) }, batch,
            )
        }
        val turn = rememberChooseTurn(sel.active)
        val listState = app.malachite.player.ui.rememberPlaceListState("artists")
        var menuFor by remember { mutableStateOf<String?>(null) }
        app.malachite.player.ui.components.SelectionMenu(menuFor != null, { menuFor = null }, tr("Выбрано: ${sel.size}"), batch)
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().dragToChoose(sel, keys, { listState.keyAt(it) }, { listState.scrollBy(it) }) { menuFor = it },
            state = listState,
        ) {
            // the same row of order and filters as every other list (kept while a filter leaves nobody)
            if (all.size > 1) item {
                ListViewBar(app.malachite.player.data.ListKind.ARTISTS, view) {
                    SideSlot(artists.size > 1 && !sel.active) {
                        androidx.compose.material3.AssistChip(onClick = { sel.start() }, label = { Text(tr("Выбрать")) },
                            leadingIcon = { Icon(androidx.compose.material.icons.Icons.Filled.CheckBox, null, Modifier.size(18.dp)) })
                    }
                }
            }
            if (artists.isEmpty()) item { NothingMatches(gliding()) }
            itemsIndexed(artists, key = { _, a -> a.key }) { i, a ->
                ChoosableItem(
                    modifier = gliding(), turn = turn, place = remember(sel.active) { listState.placeOf(i + 1) },
                    chosen = if (sel.active) a.key in sel else null,
                    onClick = { if (sel.active) sel.toggle(a.key) else nav.push(Screen.ArtistDetail(a.key)) },
                    onChoose = { sel.start(a.key) }, batch = batch,
                    ownMenu = {
                        listOf(
                            MenuAction(tr("Слушать"), app.malachite.player.ui.components.ActionIcons.play) { g.player.play(a.tracks) },
                            MenuAction(tr("Вперемешку"), app.malachite.player.ui.components.ActionIcons.shuffle) { g.player.play(a.tracks, shuffle = true) },
                            MenuAction(tr("Добавить в очередь"), app.malachite.player.ui.components.ActionIcons.queue) { g.player.addToQueue(a.tracks) },
                            MenuAction(tr("Исцелить песни…"), app.malachite.player.ui.components.ActionIcons.heal) { nav.show(DialogRequest.HealSelected(a.tracks.map { it.path })) },
                            run {
                                val fav = a.key in app.malachite.player.data.Shelf.state.value.favoriteArtists
                                MenuAction(if (fav) tr("Убрать из избранного") else tr("В избранное"), if (fav) app.malachite.player.ui.components.ActionIcons.unfavorite else app.malachite.player.ui.components.ActionIcons.favorite) {
                                    app.malachite.player.data.Shelf.toggleFavoriteArtist(a.key)
                                }
                            },
                        )
                    },
                    trailing = if (a.key in shelf.favoriteArtists) ({
                        RowMark(Icons.Filled.Favorite, tr("В избранном"))
                    }) else null,
                    title = a.name,
                ) {
                    ItemRow(a.name, tr("Альбомов: ${a.albums.size} • песен: ${a.tracks.size}")) { CoverImage(a.albums.firstOrNull()?.cover, size = Edge.cover, corner = 23.dp) }
                }
            }
        }
    }
}

/**
 * A row that can be chosen: a tap opens it (or chooses it while choosing); a long press shows
 * its own menu with "choose several" first, or – while choosing – what to do with all chosen.
 */
@Composable
fun ChoosableItem(
    chosen: Boolean?,
    onClick: () -> Unit,
    onChoose: () -> Unit,
    batch: () -> List<MenuAction>,
    ownMenu: () -> List<MenuAction> = { emptyList() },
    trailing: (@Composable () -> Unit)? = null,
    /** What the item is, on top of its menu. */
    title: String = "",
    modifier: Modifier = Modifier,
    /** How far the list has turned to choosing, and how many rows above this one are shown. */
    turn: app.malachite.player.ui.components.ChooseTurn,
    place: Int,
    content: @Composable () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier.fillMaxWidth()
                .then(app.malachite.player.ui.components.A11yGroup)
                .then(if (chosen != null || turn.boxes) Modifier.chosenTint(chosen == true) else Modifier)
                .combinedClickable(onClick = onClick, onLongClick = if (chosen != null) null else ({ menu = true })),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) { content() }
            if (trailing != null) Row(Modifier.padding(end = Edge.icon), verticalAlignment = Alignment.CenterVertically) {
                RowEnd(turn, place, chosen == true, onTick = onClick) { Row(verticalAlignment = Alignment.CenterVertically) { trailing() } }
            } else if (turn.boxes) Box(Modifier.padding(end = Edge.icon)) { RowEnd(turn, place, chosen == true, onTick = onClick) {} }
        }
        // while choosing, holding and sliding is handled by the list (and its menu is for all chosen)
        if (chosen == null) app.malachite.player.ui.components.SelectionMenu(menu, { menu = false }, title) { listOf(MenuAction(tr("Выбрать несколько"), app.malachite.player.ui.components.ActionIcons.choose, action = onChoose)) + ownMenu() }
    }
}

@Composable
fun ArtistDetailScreen(key: String) {
    val g = MalachiteApp.graph
    val artists by g.library.artists.collectAsState()
    val library by g.library.tracks.collectAsState()
    val nav = LocalNavigator.current
    val a = artists.firstOrNull { it.key == key } ?: run { EmptyState(Icons.Filled.Person, tr("Исполнитель не найден"), tr("Возможно, его переименовали при исцелении.")); return }
    val settings by g.settings.state.collectAsState()
    val shelf by app.malachite.player.data.Shelf.state.collectAsState()
    androidx.compose.runtime.LaunchedEffect(Unit) { app.malachite.player.data.Shelf.ensureLoaded() }
    // the albums, or all the songs at once – each with the same row of order and filters as every list
    var songs by rememberSaveable { mutableStateOf(false) }
    val songView = settings.currentView(app.malachite.player.data.ListKind.ARTIST_SONGS)
    val albumView = settings.currentView(app.malachite.player.data.ListKind.ARTIST_ALBUMS)
    val dataState = g.library.data.collectAsState()
    val albumKey by remember(albumView) { androidx.compose.runtime.derivedStateOf { viewDataKey(dataState.value, albumView) } }
    val albums = remember(a.albums, albumView, albumKey, shelf) {
        viewGroups(
            a.albums, albumView, dataState.value, title = { it.title }, tracks = { it.tracks },
            favorite = { it.key in shelf.favoriteAlbums }, pinned = { it.key in shelf.pinnedAlbums }, year = { yearOf(it.year) },
        )
    }
    val header: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxWidth().padding(start = Edge.side, end = Edge.side, top = 8.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FitText(
                a.name, MaterialTheme.typography.headlineSmall, Modifier.weight(1f).padding(vertical = 14.dp), maxLines = 2, minSize = 15.sp, fontWeight = FontWeight.Bold,
            )
            val fav = a.key in shelf.favoriteArtists
            IconButton(onClick = { app.malachite.player.data.Shelf.toggleFavoriteArtist(a.key) }) {
                Heart(fav, if (fav) tr("Убрать из избранного") else tr("В избранное"), offTint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val data by g.library.data.collectAsState()
        val disliked = data.artistDisliked(a.name)
        PlayButtons(a.tracks) {
            Spacer(Modifier.width(8.dp))
            SideButton(
                if (disliked) app.malachite.player.ui.components.ActionIcons.dislike else app.malachite.player.ui.components.ActionIcons.dislikeOff,
                if (disliked) tr("Снова нравится") else tr("Не нравится"),
                tint = if (disliked) MaterialTheme.colorScheme.error else null,
            ) {
                g.library.setArtistDisliked(a.name, !disliked)
                nav.toast(if (disliked) tr("«${a.name}» снова играет вперемешку") else tr("«${a.name}»: не нравится — не играет вперемешку и не попадает в умные плейлисты"))
            }
        }
        if (disliked) NoteCard(
            tr("Не нравится: песни этого исполнителя не играют вперемешку и не попадают в умные плейлисты. Файлы на месте; нажатие на песню играет её как обычно."),
            Modifier.padding(horizontal = Edge.side),
        )
        ListViewBar(
            if (songs) app.malachite.player.data.ListKind.ARTIST_SONGS else app.malachite.player.data.ListKind.ARTIST_ALBUMS,
            if (songs) songView else albumView,
        ) {
            app.malachite.player.ui.components.FilterChip(!songs, { songs = false }, label = { Text(tr("Альбомы: ${a.albums.size}")) })
            app.malachite.player.ui.components.FilterChip(songs, { songs = true }, label = { Text(tr("Все песни: ${a.tracks.size}")) })
        }
    }
    // the albums and the songs change places in one list: the top of the page stays as it is
    val songKey by remember(songView) { androidx.compose.runtime.derivedStateOf { viewDataKey(dataState.value, songView) } }
    val ranks = remember(library) { titleRanks(library) }
    val sorted = remember(a.tracks, songView, songKey, ranks) { viewSongs(a.tracks, songView, dataState.value, ranks) }
    TrackList(
        sorted, header = { Column { header(); if (if (songs) sorted.isEmpty() else albums.isEmpty()) NothingMatches() } },
        instead = if (songs) null else ({
            items(albums, key = { "album|" + it.key }) { al ->
                ItemRow(
                    al.title, listOf(al.year, songsCount(al.tracks.size)).filter { it.isNotBlank() }.joinToString(" • "),
                    gliding().then(app.malachite.player.ui.components.A11yGroup).clickable { nav.push(Screen.AlbumDetail(al.key)) },
                    trailing = if (al.key in shelf.favoriteAlbums) ({ RowMark(Icons.Filled.Favorite, tr("В избранном")) }) else null,
                ) { CoverImage(al.cover, size = Edge.cover) }
            }
        }),
    )
}

@Composable
fun AlbumDetailScreen(key: String) {
    val g = MalachiteApp.graph
    val albums by g.library.albums.collectAsState()
    val nav = LocalNavigator.current
    val a = albums.firstOrNull { it.key == key } ?: run { EmptyState(Icons.Filled.Album, tr("Альбом не найден"), tr("Возможно, его переименовали при исцелении.")); return }
    // in the album's own order unless asked otherwise (the same row of order and filters as every list)
    val library by g.library.tracks.collectAsState()
    val settings by g.settings.state.collectAsState()
    val view = settings.currentView(app.malachite.player.data.ListKind.ALBUM_SONGS)
    val dataState = g.library.data.collectAsState()
    val dataKey by remember(view) { androidx.compose.runtime.derivedStateOf { viewDataKey(dataState.value, view) } }
    val shown = remember(a.tracks, view, dataKey, library) {
        if (view == app.malachite.player.data.ListKind.ALBUM_SONGS.default) a.tracks
        else viewSongs(a.tracks, view, dataState.value, titleRanks(library))
    }
    TrackList(shown, numbered = true, header = {
        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // (in a low window the songs have to be seen too)
            CoverImage(a.cover, size = minOf(220f, maxOf(96f, androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.3f)).dp, corner = 18.dp, sizePx = 600)
            Spacer(Modifier.size(12.dp))
            FitText(
                a.title, MaterialTheme.typography.headlineSmall, maxLines = 3, minSize = 15.sp, fontWeight = FontWeight.Bold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Text(
                a.artist, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable { nav.push(Screen.ArtistDetail(a.key.substringBefore('|'))) },
            )
            Text(listOf(a.year, songsCount(a.tracks.size), formatTime(a.durationMs)).filter { it.isNotBlank() }.joinToString(" • "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (a.tracks.any { !it.hasArtwork }) {
                TextButton(onClick = { nav.show(DialogRequest.FindCover(a.tracks)) }) { Text(tr("Найти и вшить обложку в файлы альбома")) }
            }
            if (!a.hasNoAlbum()) {
                val shelf by app.malachite.player.data.Shelf.state.collectAsState()
                var menu by remember { mutableStateOf(false) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { app.malachite.player.data.Shelf.togglePinnedAlbum(a.key) }) {
                        Icon(androidx.compose.material.icons.Icons.Filled.PushPin, tr("Закрепить вверху"),
                            tint = if (a.key in shelf.pinnedAlbums) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { app.malachite.player.data.Shelf.toggleFavoriteAlbum(a.key) }) {
                        Heart(a.key in shelf.favoriteAlbums, tr("В избранное"), offTint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.Edit, tr("Изменить")) }
                        // after a rename the album has another key: this screen is replaced by the renamed album
                        AlbumMenu(a, menu, onRenamed = { newKey -> nav.back(); nav.push(Screen.AlbumDetail(newKey)) }) { menu = false }
                    }
                }
            }
        }
        PlayButtons(shown)
        ListViewBar(app.malachite.player.data.ListKind.ALBUM_SONGS, view)
        if (shown.isEmpty()) NothingMatches()
    })
}

/** The playlists the player makes itself, as tiles: each with its own picture and how many songs it has now. */
@Composable
private fun SmartTiles(open: (SmartKind) -> Unit) {
    val g = MalachiteApp.graph
    val tracks by g.library.tracks.collectAsState()
    fun count(data: app.malachite.core.library.LibraryData) = SmartKind.entries.associateWith { k ->
        when (k) {
            SmartKind.FAVORITES -> tracks.count { data.user(it.path).favorite }
            SmartKind.MOST_PLAYED -> tracks.count { data.user(it.path).playCount > 0 && !data.disliked(it) }.coerceAtMost(100)
            SmartKind.RECENTLY_ADDED -> tracks.count { !data.disliked(it) }.coerceAtMost(100)
            SmartKind.RECENTLY_PLAYED -> tracks.count { data.user(it.path).lastPlayed > 0 && !data.disliked(it) }.coerceAtMost(100)
        }
    }
    // counted again after every song: away from the main thread
    val counts by androidx.compose.runtime.produceState(remember { count(g.library.data.value) }, tracks) {
        g.library.data.collect { d -> value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { count(d) } }
    }
    androidx.compose.foundation.layout.BoxWithConstraints { val columns = if (maxWidth < 300.dp) 1 else 2
    Column(Modifier.padding(horizontal = Edge.side, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SmartKind.entries.chunked(columns).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { k ->
                    Row(
                        Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainer).clickable { open(k) }.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconSquare(
                            when (k) {
                                SmartKind.FAVORITES -> Icons.Filled.Favorite
                                SmartKind.MOST_PLAYED -> Icons.Filled.Star
                                SmartKind.RECENTLY_ADDED -> Icons.Filled.NewReleases
                                SmartKind.RECENTLY_PLAYED -> Icons.Filled.Restore
                            },
                            40.dp,
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            FitText(k.title, MaterialTheme.typography.labelLarge.copy(textAlign = androidx.compose.ui.text.style.TextAlign.Start), maxLines = 2, minSize = 11.sp)
                            Text("${counts[k] ?: 0}", style = app.malachite.player.ui.theme.LocalNumbers.current.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    } }
}

@Composable
fun PlaylistsScreen() {
    val g = MalachiteApp.graph
    val playlists by g.library.playlists.collectAsState()
    val nav = LocalNavigator.current
    var create by remember { mutableStateOf(false) }
    val settings by g.settings.state.collectAsState()
    val view = settings.currentView(app.malachite.player.data.ListKind.PLAYLISTS)
    val shelf by app.malachite.player.data.Shelf.state.collectAsState()
    androidx.compose.runtime.LaunchedEffect(Unit) { app.malachite.player.data.Shelf.ensureLoaded() }
    val dataState = g.library.data.collectAsState()
    val dataKey by remember(view) { androidx.compose.runtime.derivedStateOf { viewDataKey(dataState.value, view) } }
    val libraryTracks by g.library.tracks.collectAsState()
    val ordered = remember(playlists, view, dataKey, shelf, libraryTracks) {
        // the same order and filters as every other list; the pinned ones stay on top
        viewGroups(
            playlists, view, dataState.value, title = { it.name },
            tracks = { pl -> pl.entries.mapNotNull { e -> g.library.track(e.relativePath) } },
            favorite = { it.name in shelf.favoritePlaylists }, pinned = { it.name in shelf.pinnedPlaylists },
            created = { it.createdAt }, updated = { it.updatedAt },
        )
    }
    // only "my playlists" can be chosen (the smart ones are made by the player)
    val sel = app.malachite.player.ui.components.rememberSelection("playlists")
    val keys = remember(ordered) { ordered.map { it.name } }
    androidx.compose.runtime.LaunchedEffect(keys) { sel.retain(keys) }
    var deleting by remember { mutableStateOf<List<String>?>(null) }
    val batch = { playlistsActions(nav, ordered.filter { it.name in sel }, done = { sel.close() }, delete = { deleting = it }) }
    val songsOf = { pl: app.malachite.core.library.Playlist -> pl.entries.mapNotNull { e -> g.library.track(e.relativePath) } }
    Column(Modifier.fillMaxSize()) {
    WhileChoosing(sel) {
        app.malachite.player.ui.components.SelectionBar(
            sel, keys, remember(ordered) { groupPicks(ordered, { it.name }, songsOf) },
            app.malachite.player.ui.components.ByName(listOf(tr("Название") to { k: String -> listOf(k) })), batch, shares = false,
        )
    }
    val turn = rememberChooseTurn(sel.active)
    val listState = app.malachite.player.ui.rememberPlaceListState("playlists")
    var menuFor by remember { mutableStateOf<String?>(null) }
    app.malachite.player.ui.components.SelectionMenu(menuFor != null, { menuFor = null }, tr("Выбрано: ${sel.size}"), batch)
    LazyColumn(
        Modifier.weight(1f).fillMaxWidth().dragToChoose(sel, keys, { listState.keyAt(it) }, { listState.scrollBy(it) }) { menuFor = it },
        state = listState,
    ) {
        item { SectionTitle(tr("Умные плейлисты")) }
        item { SmartTiles { k -> nav.push(Screen.SmartPlaylist(k)) } }
        item {
            Row(Modifier.fillMaxWidth().padding(end = Edge.side), verticalAlignment = Alignment.CenterVertically) {
                SectionTitle(tr("Мои плейлисты"), Modifier.weight(1f))
                FilledTonalButton(onClick = { create = true }, contentPadding = PaddingValues(start = 12.dp, end = 16.dp), modifier = Modifier.padding(top = 6.dp)) {
                    Icon(Icons.Filled.Add, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); Text(tr("Создать"))
                }
            }
        }
        if (playlists.isEmpty()) item {
            NoteCard(tr("Плейлистов пока нет. Каждый плейлист — это файл в папке _Playlists главной папки (песни не копируются)."), Modifier.padding(horizontal = Edge.side, vertical = 6.dp))
        }
        if (playlists.size > 1) item {
            ListViewBar(app.malachite.player.data.ListKind.PLAYLISTS, view) {
                SideSlot(!sel.active && ordered.size > 1) {
                    androidx.compose.material3.AssistChip(onClick = { sel.start() }, label = { Text(tr("Выбрать")) },
                        leadingIcon = { Icon(androidx.compose.material.icons.Icons.Filled.CheckBox, null, Modifier.size(18.dp)) })
                }
            }
        }
        if (playlists.isNotEmpty() && ordered.isEmpty()) item { NothingMatches(gliding()) }
        itemsIndexed(ordered, key = { _, p -> p.name }) { i, p ->
            val pinned = p.name in shelf.pinnedPlaylists
            ChoosableItem(
                modifier = gliding(), turn = turn, place = remember(sel.active) { listState.placeOf(i + 4) },
                chosen = if (sel.active) p.name in sel else null,
                onClick = { if (sel.active) sel.toggle(p.name) else nav.push(Screen.PlaylistDetail(p.name)) },
                onChoose = { sel.start(p.name) }, batch = batch,
                ownMenu = { playlistsActions(nav, listOf(p), done = {}, delete = { deleting = it }) },
                title = p.name,
                trailing = {
                    if (p.name in shelf.favoritePlaylists) Icon(Icons.Filled.Favorite, tr("В избранном"), Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                    IconButton(onClick = { app.malachite.player.data.Shelf.togglePinnedPlaylist(p.name) }) {
                        Icon(androidx.compose.material.icons.Icons.Filled.PushPin, if (pinned) tr("Открепить") else tr("Закрепить вверху"),
                            tint = if (pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f))
                    }
                },
            ) {
                ItemRow(p.name, songsCount(p.entries.size) + " • " + tr("создан ${p.createdAtIso.take(10)}")) {
                    app.malachite.player.ui.components.PlaylistCover(p.name, p.entries.firstOrNull()?.let { e -> g.library.track(e.relativePath) }, Edge.cover, corner = 8.dp)
                }
            }
        }
    }
    }
    deleting?.let { names ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(if (names.size == 1) tr("Удалить плейлист «${names.first()}»?") else tr("Удалить плейлисты (${names.size})?")) },
            text = { Text(tr("Удаляются только файлы плейлистов. Сами песни остаются в главной папке.")) },
            confirmButton = {
                TextButton(onClick = {
                    names.forEach { g.library.deletePlaylist(it) }
                    deleting = null
                    sel.close()
                    nav.toast(tr("Удалено плейлистов: ${names.size}"))
                }) { Text(tr("Удалить")) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(tr("Отмена")) } },
        )
    }
    if (create) TextInputDialog(tr("Новый плейлист"), "", tr("Название"), onDismiss = { create = false }) { name ->
        g.library.createPlaylist(name); create = false
    }
}

/** What can be done with chosen playlists; [delete] asks before the playlist files go. */
fun playlistsActions(
    nav: Navigator,
    playlists: List<app.malachite.core.library.Playlist>,
    done: () -> Unit,
    delete: (List<String>) -> Unit,
): List<MenuAction> {
    if (playlists.isEmpty()) return emptyList()
    val g = MalachiteApp.graph
    val tracks = playlists.flatMap { p -> p.entries.mapNotNull { e -> g.library.track(e.relativePath) } }
    val shelf = app.malachite.player.data.Shelf.state.value
    val allPinned = playlists.all { it.name in shelf.pinnedPlaylists }
    return listOf(
        MenuAction(tr("Слушать (${tracks.size})"), app.malachite.player.ui.components.ActionIcons.play) { g.player.play(tracks); done() },
        MenuAction(tr("Вперемешку"), app.malachite.player.ui.components.ActionIcons.shuffle) { g.player.play(tracks, shuffle = true); done() },
        MenuAction(tr("Добавить в очередь"), app.malachite.player.ui.components.ActionIcons.queue) { g.player.addToQueue(tracks); done() },
        MenuAction(tr("Собрать в другой плейлист…"), app.malachite.player.ui.components.ActionIcons.playlist) { nav.show(DialogRequest.AddToPlaylist(tracks.map { it.path }.distinct())) },
        MenuAction(tr("Исцелить песни…"), app.malachite.player.ui.components.ActionIcons.heal) { nav.show(DialogRequest.HealSelected(tracks.map { it.path }.distinct())) },
        MenuAction(if (allPinned) tr("Открепить") else tr("Закрепить вверху"), app.malachite.player.ui.components.ActionIcons.pin) {
            playlists.filter { (it.name in shelf.pinnedPlaylists) == allPinned }.forEach { app.malachite.player.data.Shelf.togglePinnedPlaylist(it.name) }
        },
        run {
            val allFavorite = playlists.all { it.name in shelf.favoritePlaylists }
            MenuAction(if (allFavorite) tr("Убрать из избранного") else tr("В избранное"), if (allFavorite) app.malachite.player.ui.components.ActionIcons.unfavorite else app.malachite.player.ui.components.ActionIcons.favorite) {
                playlists.filter { (it.name in shelf.favoritePlaylists) == allFavorite }.forEach { app.malachite.player.data.Shelf.toggleFavoritePlaylist(it.name) }
            }
        },
        MenuAction(if (playlists.size == 1) tr("Удалить плейлист…") else tr("Удалить плейлисты (${playlists.size})…"), app.malachite.player.ui.components.ActionIcons.delete, danger = true) { delete(playlists.map { it.name }) },
    )
}

@Composable
fun TextInputDialog(title: String, initial: String, label: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true) },
        confirmButton = { TextButton(onClick = { if (text.isNotBlank()) onDone(text.trim()) }) { Text(tr("Готово")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Отмена")) } },
    )
}

@Composable
fun PlaylistDetailScreen(name: String) {
    val g = MalachiteApp.graph
    val playlists by g.library.playlists.collectAsState()
    val tracks by g.library.tracks.collectAsState()
    // only the song playing (each row follows its own), not every change of the player
    val playerState = app.malachite.player.ui.rememberPlayerForPages()
    val playingPath = remember { androidx.compose.runtime.derivedStateOf { playerState.value.currentPath } }
    val nav = LocalNavigator.current
    val p = playlists.firstOrNull { it.name == name } ?: run { EmptyState(Icons.Filled.QueueMusic, tr("Плейлист не найден"), ""); return }
    val byPath = remember(tracks) { tracks.associateBy { it.path } }
    // the same list as long as the playlist is the same: a new one made every rows composed anew
    val stored = remember(p.entries, byPath) { p.entries.mapNotNull { byPath[it.relativePath] } }
    // a song carried to another place: shown there at once, while the playlist file is written in the background
    var moved by remember(p.entries) { mutableStateOf<List<TrackInfo>?>(null) }
    val list = moved ?: stored
    // How the page shows the playlist: in its own order, or as asked (favourites first, only the
    // favourites, by title…). Only what is shown changes; «Сортировать плейлист» changes the playlist.
    val settings by g.settings.state.collectAsState()
    val view = settings.currentView(app.malachite.player.data.ListKind.PLAYLIST_SONGS)
    val dataState = g.library.data.collectAsState()
    val dataKey by remember(view) { androidx.compose.runtime.derivedStateOf { viewDataKey(dataState.value, view) } }
    // the playlist as it is: its songs can be carried to another place, and moved up or down
    val plain = view.order == app.malachite.player.data.Order.OWN && !view.favoritesFirst && view.filters.isEmpty()
    // the places in the playlist of the songs shown, in the order they are shown
    val shown = remember(list, view, dataKey, tracks) {
        if (plain) list.indices.toList() else viewIndices(list, view, dataState.value, titleRanks(tracks))
    }
    val shownTracks = remember(shown, list) { shown.map { list[it] } }
    var rename by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    var coverMenu by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var cropping by remember { mutableStateOf<ByteArray?>(null) }
    fun saveCover(bytes: ByteArray) {
        scope.launch {
            val art = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                app.malachite.player.data.AndroidImagePrep.prepare(bytes, square = true)?.also { g.library.setPlaylistCover(p.name, it.bytes) }
            }
            nav.toast(if (art != null) tr("Обложка плейлиста сохранена") else tr("Этот файл не читается как картинка"))
        }
    }
    val pickCover = app.malachite.player.ui.components.rememberImagePicker { bytes ->
        if (bytes == null) nav.toast(tr("Не удалось прочитать картинку")) else cropping = bytes
    }
    cropping?.let { picked ->
        app.malachite.player.ui.components.CropDialog(picked, onDismiss = { cropping = null }) { cut -> cropping = null; saveCover(cut) }
    }
    // the songs of this playlist can be chosen (one song may be in it twice: the place counts)
    val sel = app.malachite.player.ui.components.rememberSelection("playlist")
    // a row is its place in the playlist and its song; in the order the rows are shown
    val keys = remember(shown, list) { shown.map { i -> "$i|${list[i].path}" } }
    androidx.compose.runtime.LaunchedEffect(keys) { sel.retain(keys) }
    // the places in the playlist of the chosen songs, in the order they are shown
    val chosenIdx = { keys.filter { it in sel }.map { it.substringBefore('|').toInt() } }
    val batch = {
        val idx = chosenIdx()
        songsActions(nav, idx.map { list[it] }, done = { sel.close() }, extra = listOf(
            MenuAction(tr("Убрать из плейлиста (${idx.size})"), app.malachite.player.ui.components.ActionIcons.remove) {
                val gone = idx.toSet()
                g.library.savePlaylistOrder(p, list.map { it.path }.filterIndexed { j, _ -> j !in gone })
                sel.close()
                nav.toast(tr("Убрано из плейлиста: ${gone.size}"))
            },
        ))
    }
    Column(Modifier.fillMaxSize()) {
    WhileChoosing(sel) {
        app.malachite.player.ui.components.SelectionBar(
            sel, keys, remember(shown, shownTracks) { songPicks(shownTracks) { pos, t -> "${shown[pos]}|${t.path}" } },
            remember(list) { songsByName { k -> list.getOrNull(k.substringBefore('|').toIntOrNull() ?: -1) } }, batch,
            groups = remember(shown, shownTracks) { songGroups(shownTracks) { pos, t -> "${shown[pos]}|${t.path}" } },
        )
    }
    val turn = rememberChooseTurn(sel.active)
    val sounding = remember { androidx.compose.runtime.derivedStateOf { playerState.value.isPlaying } }
    val listState = app.malachite.player.ui.rememberPlaceListState("playlist")
    var menuFor by remember { mutableStateOf<String?>(null) }
    app.malachite.player.ui.components.SelectionMenu(menuFor != null, { menuFor = null }, tr("Выбрано: ${sel.size}"), batch)
    /** What can be done with the song at place [i] of the playlist. */
    fun rowActions(i: Int, t: TrackInfo): List<MenuAction> = trackActions(nav, t) { sel.start("$i|${t.path}") } + listOfNotNull(
        MenuAction(tr("Убрать из плейлиста"), app.malachite.player.ui.components.ActionIcons.remove) { g.library.savePlaylistOrder(p, list.map { it.path }.filterIndexed { j, _ -> j != i }) },
        // up and down in the playlist's own order: offered while the page shows that order
        if (plain && i > 0) MenuAction(tr("Поднять выше"), app.malachite.player.ui.components.ActionIcons.up) { g.library.savePlaylistOrder(p, list.map { it.path }.toMutableList().also { java.util.Collections.swap(it, i, i - 1) }) } else null,
        if (plain && i < list.size - 1) MenuAction(tr("Опустить ниже"), app.malachite.player.ui.components.ActionIcons.down) { g.library.savePlaylistOrder(p, list.map { it.path }.toMutableList().also { java.util.Collections.swap(it, i, i + 1) }) } else null,
    )
    // held without carrying: the song's menu
    var holdMenu by remember { mutableIntStateOf(-1) }
    list.getOrNull(holdMenu)?.let { t ->
        app.malachite.player.ui.components.ActionSheet(
            true, { holdMenu = -1 }, t.displayTitle, listOf(t.displayArtist, t.album).filter { it.isNotBlank() }.joinToString(" • "),
            leading = { CoverImage(t, size = 44.dp) },
        ) { rowActions(holdMenu, t) }
    }
    val reorder = app.malachite.player.ui.components.rememberReorderState()
    // The rows glide when the page is sorted or filtered. A song carried by the finger has its own
    // movement, and once it is put down the rows are already where they belong.
    var dropped by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(dropped) { if (dropped) { kotlinx.coroutines.delay(250); dropped = false } }
    val resting = reorder.from < 0 && !dropped
    // sorting the playlist: the new order is written into it; the order before can be brought back
    var sortSheet by remember { mutableStateOf(false) }
    var beforeSort by remember(p.name) { mutableStateOf<List<String>?>(null) }
    /** The page shows the playlist in its own order again (the new one is to be seen); the filters stay. */
    fun showOwnOrder() {
        if (view.order != app.malachite.player.data.Order.OWN || view.favoritesFirst) {
            g.settings.setView(app.malachite.player.data.ListKind.PLAYLIST_SONGS, view.copy(order = app.malachite.player.data.Order.OWN, favoritesFirst = false))
        }
    }
    fun sortBy(order: app.malachite.core.library.PlaylistOrder) {
        val data = g.library.data.value
        val now = app.malachite.core.library.PlaylistSorting.sort(
            list, order,
            favorite = { t -> data.user(t.path).favorite },
            addedAt = { t -> data.user(t.path).addedAt.takeIf { it > 0 } ?: t.lastModified },
        )
        showOwnOrder()
        if (now.map { it.path } == list.map { it.path }) { nav.toast(tr("Плейлист уже в таком порядке")); return }
        beforeSort = list.map { it.path }
        moved = now
        scope.launch(kotlinx.coroutines.Dispatchers.IO) { g.library.savePlaylistOrder(p, now.map { it.path }) }
        nav.toast(tr("Порядок сохранён в плейлисте. Вернуть прежний — там же, в сортировке"))
    }
    app.malachite.player.ui.components.ActionSheet(sortSheet, { sortSheet = false }, tr("Сортировать плейлист"), tr("Новый порядок записывается в плейлист")) {
        val onlyFavorites = app.malachite.player.data.Narrow.FAVORITE in view.filters
        listOfNotNull(
            MenuAction(tr("Сначала избранные"), Icons.Filled.Favorite) { sortBy(app.malachite.core.library.PlaylistOrder.FAVORITES_FIRST) },
            // only what is shown: the playlist keeps all its songs
            MenuAction(if (onlyFavorites) tr("Показать все песни") else tr("Только избранные"), if (onlyFavorites) Icons.Filled.FavoriteBorder else Icons.Filled.Favorite) {
                val f = app.malachite.player.data.Narrow.FAVORITE
                g.settings.setView(app.malachite.player.data.ListKind.PLAYLIST_SONGS, view.copy(filters = if (onlyFavorites) view.filters - f else view.filters + f))
                nav.toast(if (onlyFavorites) tr("Показаны все песни плейлиста") else tr("Показаны только избранные. Сам плейлист не меняется"))
            },
            MenuAction(tr("По альбомам"), Icons.Filled.Album) { sortBy(app.malachite.core.library.PlaylistOrder.ALBUMS) },
            MenuAction(tr("По исполнителям"), Icons.Filled.Person) { sortBy(app.malachite.core.library.PlaylistOrder.ARTISTS) },
            MenuAction(tr("По названию"), Icons.Filled.SortByAlpha) { sortBy(app.malachite.core.library.PlaylistOrder.TITLES) },
            MenuAction(tr("По году, старые первыми"), Icons.Filled.CalendarMonth) { sortBy(app.malachite.core.library.PlaylistOrder.YEARS) },
            MenuAction(tr("Недавно добавленные первыми"), Icons.Filled.NewReleases) { sortBy(app.malachite.core.library.PlaylistOrder.ADDED) },
            MenuAction(tr("Длинные первыми"), Icons.Filled.Timer) { sortBy(app.malachite.core.library.PlaylistOrder.LONGEST) },
            MenuAction(tr("Перевернуть"), Icons.Filled.SwapVert) { sortBy(app.malachite.core.library.PlaylistOrder.REVERSE) },
            beforeSort?.let { old ->
                MenuAction(tr("Вернуть порядок до сортировки"), Icons.Filled.Restore) {
                    val byPathNow = list.associateBy { it.path }
                    val back = old.mapNotNull { byPathNow[it] }
                    showOwnOrder()
                    beforeSort = null
                    moved = back
                    scope.launch(kotlinx.coroutines.Dispatchers.IO) { g.library.savePlaylistOrder(p, back.map { it.path }) }
                    nav.toast(tr("Прежний порядок вернулся"))
                }
            },
        )
    }
    androidx.compose.runtime.CompositionLocalProvider(app.malachite.player.ui.components.LocalListSelection provides sel) {
    Box(Modifier.weight(1f).fillMaxWidth()) {
    LazyColumn(
        Modifier.fillMaxSize()
            .dragToChoose(sel, keys, { listState.keyAt(it) }, { listState.scrollBy(it) }) { menuFor = it }
            .dragToReorder(
                // carried in the playlist's own order only (shown otherwise, places would mean nothing)
                reorder, listState, enabled = !sel.active && plain,
                indexOf = { k -> (k as? String)?.substringBefore('|')?.toIntOrNull()?.takeIf { it in list.indices } ?: -1 },
                onMove = { from, to ->
                    val now = list.toMutableList().apply { add(to, removeAt(from)) }
                    dropped = true
                    moved = now
                    scope.launch(kotlinx.coroutines.Dispatchers.IO) { g.library.savePlaylistOrder(p, now.map { it.path }) }
                },
                onHold = { holdMenu = it },
            ),
        state = listState,
    ) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(start = Edge.side, end = Edge.side, top = 8.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(start = 12.dp, end = 12.dp, top = 12.dp),
            ) {
                Box {
                    app.malachite.player.ui.components.PlaylistCover(
                        p.name, list.firstOrNull(), 92.dp, 12.dp,
                        Modifier.clickable { if (g.library.playlistCover(p.name) != null) coverMenu = true else pickCover() },
                    )
                    androidx.compose.material3.DropdownMenu(coverMenu, { coverMenu = false }) {
                        androidx.compose.material3.DropdownMenuItem(text = { Text(tr("Выбрать другую картинку")) }, onClick = { coverMenu = false; pickCover() })
                        androidx.compose.material3.DropdownMenuItem(text = { Text(tr("Обрезать эту картинку")) }, onClick = {
                            coverMenu = false
                            runCatching { g.library.playlistCover(p.name)?.readBytes() }.getOrNull()?.let { cropping = it }
                        })
                        androidx.compose.material3.DropdownMenuItem(text = { Text(tr("Убрать свою обложку")) }, onClick = { coverMenu = false; g.library.setPlaylistCover(p.name, null) })
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    // never broken inside a word: the size goes down until the longest word fits
                    FitText(
                        p.name, MaterialTheme.typography.headlineSmall, maxLines = 3, minSize = 15.sp, fontWeight = FontWeight.Bold,
                    )
                    Text(
                        songsCount(shownTracks.size) + " • " + formatTime(shownTracks.sumOf { it.durationMs }) + if (shown.size < list.size) tr(" (из ${list.size})") else "",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (list.size < p.entries.size) Text(tr("Не найдено в главной папке: ${p.entries.size - list.size}"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    Text(tr("Нажмите на картинку, чтобы поставить свою обложку"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // under the name, not beside it: the name keeps the whole width
                    val shelfNow by app.malachite.player.data.Shelf.state.collectAsState()
                    val fav = p.name in shelfNow.favoritePlaylists
                    val pinned = p.name in shelfNow.pinnedPlaylists
                    Row(Modifier.offset(x = (-12).dp)) {
                        IconButton(onClick = { app.malachite.player.data.Shelf.toggleFavoritePlaylist(p.name) }) {
                            Heart(fav, if (fav) tr("Убрать из избранного") else tr("В избранное"), offTint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { app.malachite.player.data.Shelf.togglePinnedPlaylist(p.name) }) {
                            Icon(androidx.compose.material.icons.Icons.Filled.PushPin, if (pinned) tr("Открепить") else tr("Закрепить вверху"),
                                tint = if (pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { rename = true }) { Icon(Icons.Filled.Edit, tr("Переименовать")) }
                        IconButton(onClick = { delete = true }) { Icon(Icons.Filled.Delete, tr("Удалить")) }
                    }
                }
            }
            // "listen" plays what is shown, in the order it is shown
            PlayButtons(shownTracks) {
                SideSlot(list.size > 1 && !sel.active, before = 8.dp) { SideButton(Icons.Filled.Sort, tr("Сортировать плейлист")) { sortSheet = true } }
            }
            if (list.size > 1 && !sel.active) InfoPill(
                if (plain) tr("Зажмите песню и перенесите её выше или ниже, чтобы поменять порядок")
                else tr("Переносить песни можно в порядке «Как в плейлисте» без фильтров"),
                Icons.Filled.SwapVert, Modifier.padding(horizontal = Edge.side), maxLines = 3,
            )
            if (list.isNotEmpty()) ListViewBar(app.malachite.player.data.ListKind.PLAYLIST_SONGS, view)
            if (shown.isEmpty() && list.isNotEmpty()) NothingMatches()
        }
        // [i]: the song's place in the playlist, [pos]: where it is shown (the same in the playlist's own order)
        itemsIndexed(shown, key = { _, i -> "$i|${list[i].path}" }) { pos, i ->
            val t = list[i]
            val key = "$i|${t.path}"
            val choosing = sel.active
            // the carried song is drawn above the list (below); its place stays empty, the others step aside
            val carried = reorder.from == i
            val shift by androidx.compose.animation.core.animateFloatAsState(reorder.shiftOf(i), label = "rowShift")
            Box(
                gliding(resting).graphicsLayer {
                    translationY = if (carried) 0f else shift
                    alpha = if (carried) 0f else 1f
                },
            ) {
            val playing by remember(t.path) { androidx.compose.runtime.derivedStateOf { playingPath.value == t.path } }
            val favorite by remember(t.path) { androidx.compose.runtime.derivedStateOf { dataState.value.user(t.path).favorite } }
            TrackRow(
                turn = turn, place = remember(choosing) { listState.placeOf(pos + 1) }, sounding = playing && sounding.value,
                track = t, playing = playing, favorite = favorite,
                onClick = if (choosing) ({ sel.toggle(key) }) else ({ g.player.play(shownTracks, pos) }),
                selected = if (choosing) key in sel else null,
                onLongPressChoosing = { if (key !in sel) sel.toggle(key) },
                // the menu is made when it opens, not with every row
                menuActions = if (choosing) batch else ({ rowActions(i, t) }),
                actions = emptyList(),
                // holding is handled by the list: carry the song, or its menu when it is not carried;
                // in another order nothing is carried, and holding opens the menu
                onLongClick = if (plain) ({}) else null,
            )
            }
        }
    }
    // the song in the finger: it stays on the screen however far the list scrolls under it
    list.getOrNull(reorder.from)?.let { t ->
        Box(
            Modifier.fillMaxWidth()
                .offset { androidx.compose.ui.unit.IntOffset(0, reorder.top.roundToInt()) }
                .zIndex(1f)
                .graphicsLayer {
                    scaleX = 1.02f
                    scaleY = 1.02f
                    shadowElevation = 16.dp.toPx()
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
                    clip = true
                }
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            TrackRow(track = t, playing = t.path == playingPath.value, favorite = dataState.value.user(t.path).favorite, onClick = {}, actions = emptyList(), onLongClick = {})
        }
    }
    }
    }
    }
    if (rename) TextInputDialog(tr("Переименовать"), p.name, tr("Название"), { rename = false }) {
        g.library.renamePlaylist(p, it); app.malachite.player.data.Shelf.playlistRenamed(p.name, it); rename = false; nav.back()
    }
    if (delete) AlertDialog(
        onDismissRequest = { delete = false },
        title = { Text(tr("Удалить плейлист «${p.name}»?")) },
        text = { Text(tr("Удаляется только файл плейлиста. Сами песни остаются в главной папке.")) },
        confirmButton = { TextButton(onClick = { g.library.deletePlaylist(p.name); delete = false; nav.back() }) { Text(tr("Удалить")) } },
        dismissButton = { TextButton(onClick = { delete = false }) { Text(tr("Отмена")) } },
    )
}

@Composable
fun SmartPlaylistScreen(kind: SmartKind) {
    val g = MalachiteApp.graph
    val tracks by g.library.tracks.collectAsState()
    val data by g.library.data.collectAsState()
    if (kind == SmartKind.FAVORITES) { FavoritesScreen(); return }
    val list = remember(tracks, data, kind) {
        when (kind) {
            SmartKind.FAVORITES -> tracks.filter { data.user(it.path).favorite }
            // what the user does not like is left out of the made-up lists
            SmartKind.MOST_PLAYED -> tracks.filter { data.user(it.path).playCount > 0 && !data.disliked(it) }.sortedByDescending { data.user(it.path).playCount }.take(100)
            SmartKind.RECENTLY_ADDED -> tracks.filter { !data.disliked(it) }.sortedByDescending { data.user(it.path).addedAt.takeIf { a -> a > 0 } ?: it.lastModified }.take(100)
            SmartKind.RECENTLY_PLAYED -> tracks.filter { data.user(it.path).lastPlayed > 0 && !data.disliked(it) }.sortedByDescending { data.user(it.path).lastPlayed }.take(100)
        }
    }
    if (list.isEmpty()) {
        EmptyState(Icons.Filled.Star, kind.title, if (kind == SmartKind.FAVORITES) tr("Отмечайте песни сердечком — они появятся здесь.") else tr("Пока пусто."))
        return
    }
    // in the selection's own order unless asked otherwise
    val settings by g.settings.state.collectAsState()
    val view = settings.currentView(app.malachite.player.data.ListKind.SMART_SONGS)
    val dataKey = remember(data, view) { viewDataKey(data, view) }
    val shown = remember(list, view, dataKey, tracks) {
        if (view == app.malachite.player.data.ListKind.SMART_SONGS.default) list else viewSongs(list, view, data, titleRanks(tracks))
    }
    TrackList(shown, header = {
        Column {
            PlayButtons(shown)
            ListViewBar(app.malachite.player.data.ListKind.SMART_SONGS, view)
            if (shown.isEmpty()) NothingMatches()
        }
    })
}

/** The favourite songs, with the same row of order and filters as the other lists. */
@Composable
private fun FavoritesScreen() {
    val g = MalachiteApp.graph
    val tracks by g.library.tracks.collectAsState()
    val data by g.library.data.collectAsState()
    val settings by g.settings.state.collectAsState()
    val view = settings.currentView(app.malachite.player.data.ListKind.FAVORITES)
    val favorites = remember(tracks, data) { tracks.filter { data.user(it.path).favorite } }
    if (favorites.isEmpty()) {
        EmptyState(Icons.Filled.Star, SmartKind.FAVORITES.title, tr("Отмечайте песни сердечком — они появятся здесь."))
        return
    }
    val dataKey = remember(data, view) { viewDataKey(data, view) }
    // the favourites come in the library's order (by title) already
    val list = remember(favorites, view, dataKey) { viewSongs(favorites, view, data) }
    TrackList(list, header = {
        Column {
            // the same songs as copies in a folder of the phone, kept in step with the hearts
            app.malachite.player.ui.components.FavoritesFolderCard(Modifier.padding(start = Edge.side, end = Edge.side, top = 8.dp))
            PlayButtons(list)
            ListViewBar(app.malachite.player.data.ListKind.FAVORITES, view)
            if (list.isEmpty()) NothingMatches()
        }
    })
}

/** Browses the real folder structure of the main folder: Artist → Album → songs. */
@Composable
fun FolderScreen(relative: String) {
    val g = MalachiteApp.graph
    val tracks by g.library.tracks.collectAsState()
    val nav = LocalNavigator.current
    val root = g.library.root ?: return
    val prefix = if (relative.isEmpty()) "" else "$relative/"
    // worked out once per library, not at every recomposition
    val inHere = remember(tracks, prefix) { tracks.filter { it.path.startsWith(prefix) } }
    val subdirs = remember(inHere) {
        inHere.map { it.path.removePrefix(prefix) }.filter { it.contains('/') }.groupingBy { it.substringBefore('/') }.eachCount()
            .entries.sortedBy { it.key.lowercase() }
    }
    val files = remember(inHere) { inHere.filter { !it.path.removePrefix(prefix).contains('/') } }
    // the songs of the folder: by title unless asked otherwise
    val settings by g.settings.state.collectAsState()
    val view = settings.currentView(app.malachite.player.data.ListKind.FOLDER_SONGS)
    val dataState = g.library.data.collectAsState()
    val dataKey by remember(view) { androidx.compose.runtime.derivedStateOf { viewDataKey(dataState.value, view) } }
    val shown = remember(files, view, dataKey) {
        if (view == app.malachite.player.data.ListKind.FOLDER_SONGS.default) files else viewSongs(files, view, dataState.value)
    }
    Column {
        InfoPill(File(root, relative).absolutePath, Icons.Filled.Folder, Modifier.padding(horizontal = Edge.side, vertical = 6.dp), maxLines = 2)
        TrackList(shown, header = {
            Column {
                subdirs.forEach { (d, count) ->
                    ItemRow(d, songsCount(count), Modifier.clickable { nav.push(Screen.Folder(prefix + d)) }) { IconSquare(Icons.Filled.Folder) }
                }
                if (files.isNotEmpty()) ListViewBar(app.malachite.player.data.ListKind.FOLDER_SONGS, view)
                if (shown.isEmpty() && files.isNotEmpty()) NothingMatches()
            }
        })
    }
}

/** Search that ignores case, spaces, decoration and alphabet ("kino" finds "Кино"). */
/**
 * The search keys of names (see TextFold), each worked out once and kept: a library's titles,
 * artists, albums and file names are looked through at every letter typed.
 */
private object SearchKeys {
    private val strict = HashMap<String, String>()
    private val loose = HashMap<String, String>()
    private val files = HashMap<String, String>()

    @Synchronized
    private fun keys(s: String): Pair<String, String> {
        val k = strict.getOrPut(s) { TextFold.strictKey(s) }
        return k to loose.getOrPut(s) { TextFold.loosen(k) }
    }

    /** The file name of a song without its extension. */
    @Synchronized
    fun fileTitle(t: TrackInfo): String = files.getOrPut(t.fileName) { t.fileName.substringBeforeLast('.') }

    /** What tells whether a name contains [query] (in any letters, a little loosely); null when nothing is typed. */
    fun matcher(query: String): ((String) -> Boolean)? {
        val key = TextFold.strictKey(query)
        if (key.isEmpty()) return null
        val wide = TextFold.loosen(key)
        return { name -> keys(name).let { (k, l) -> k.contains(key) || l.contains(wide) } }
    }
}

@Composable
fun SearchScreen() {
    val g = MalachiteApp.graph
    val tracks by g.library.tracks.collectAsState()
    val albums by g.library.albums.collectAsState()
    val artists by g.library.artists.collectAsState()
    val nav = LocalNavigator.current
    var q by rememberSaveable { mutableStateOf("") }
    val data by g.library.data.collectAsState()
    val playlists by g.library.playlists.collectAsState()
    val onlineEnabled = g.settings.state.collectAsState().value.onlineEnabled
    var scope by rememberSaveable { mutableStateOf(SearchScope.ALL) }
    // the same order and filters as every list of songs
    val view = g.settings.state.collectAsState().value.currentView(app.malachite.player.data.ListKind.SEARCH)
    val filters = view.filters
    val showSongs = scope == SearchScope.ALL || scope == SearchScope.SONGS
    // Looked for away from the main thread, with every name turned into its search key only once
    // (SearchKeys): each letter typed turned all the names of the library into keys again on the
    // main thread – a quarter of a second of a stuck screen on a modest phone. What was found
    // stays on the screen until the new result is ready.
    val songs by androidx.compose.runtime.produceState(emptyList<TrackInfo>(), q, tracks, view, data, showSongs) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val m = SearchKeys.matcher(q)
            // with a filter on and nothing typed, the filter alone picks the songs ("all favourites")
            if (!showSongs || (m == null && filters.isEmpty())) emptyList()
            else viewSongs(
                if (m == null) tracks else tracks.filter { m(it.displayTitle) || m(it.displayArtist) || m(it.album) || m(SearchKeys.fileTitle(it)) },
                view, data,
            ).take(500)
        }
    }
    val foundArtists by androidx.compose.runtime.produceState(emptyList<app.malachite.player.data.Artist>(), q, artists, scope) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val m = SearchKeys.matcher(q)
            if (m != null && (scope == SearchScope.ALL || scope == SearchScope.ARTISTS)) artists.filter { m(it.name) }.take(if (scope == SearchScope.ALL) 20 else 200) else emptyList()
        }
    }
    val foundAlbums by androidx.compose.runtime.produceState(emptyList<Album>(), q, albums, scope) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val m = SearchKeys.matcher(q)
            if (m != null && (scope == SearchScope.ALL || scope == SearchScope.ALBUMS)) albums.filter { m(it.title) || m(it.artist) }.take(if (scope == SearchScope.ALL) 20 else 200) else emptyList()
        }
    }
    val foundPlaylists by androidx.compose.runtime.produceState(emptyList<app.malachite.core.library.Playlist>(), q, playlists, scope) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val m = SearchKeys.matcher(q)
            if (m != null && (scope == SearchScope.ALL || scope == SearchScope.PLAYLISTS)) playlists.filter { m(it.name) }.take(50) else emptyList()
        }
    }
    // What was searched for is remembered: on "search" on the keyboard, after the words stayed the
    // same for a few seconds with something found, and when the screen is left.
    val found = songs.isNotEmpty() || foundArtists.isNotEmpty() || foundAlbums.isNotEmpty() || foundPlaylists.isNotEmpty()
    val keep by androidx.compose.runtime.rememberUpdatedState(if (found) q.trim() else "")
    androidx.compose.runtime.LaunchedEffect(q, found) {
        if (!found || q.isBlank()) return@LaunchedEffect
        kotlinx.coroutines.delay(3000)
        app.malachite.player.data.SearchHistory.add(app.malachite.player.data.SearchHistory.Kind.LIBRARY, q)
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { if (keep.isNotEmpty()) app.malachite.player.data.SearchHistory.add(app.malachite.player.data.SearchHistory.Kind.LIBRARY, keep) }
    }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            q, { q = it },
            Modifier.fillMaxWidth().padding(start = Edge.side, end = Edge.side, top = 8.dp, bottom = 4.dp),
            placeholder = { app.malachite.player.ui.components.Placeholder(tr("Песня, исполнитель, альбом… (можно латиницей)")) },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = if (q.isNotEmpty()) ({ IconButton(onClick = { q = "" }) { Icon(Icons.Filled.Close, tr("Очистить")) } }) else null,
            singleLine = true, shape = app.malachite.player.ui.components.SearchFieldShape, colors = app.malachite.player.ui.components.searchFieldColors(),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = {
                app.malachite.player.data.SearchHistory.add(app.malachite.player.data.SearchHistory.Kind.LIBRARY, q)
            }),
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SearchScope.entries.forEach { sc ->
                app.malachite.player.ui.components.FilterChip(selected = scope == sc, onClick = { scope = sc }, label = { Text(sc.title) })
            }
        }
        if (showSongs) ListViewBar(app.malachite.player.data.ListKind.SEARCH, view)
        TrackList(songs, header = {
            Column {
                // nothing typed: the recent searches, a tap searches again
                if (q.isBlank() && filters.isEmpty()) app.malachite.player.data.RecentSearches(app.malachite.player.data.SearchHistory.Kind.LIBRARY) { q = it }
                if (foundArtists.isNotEmpty()) SectionTitle(tr("Исполнители"))
                foundArtists.forEach { a ->
                    ItemRow(a.name, tr("Альбомов: ${a.albums.size} • песен: ${a.tracks.size}"), Modifier.clickable { nav.push(Screen.ArtistDetail(a.key)) }) { CoverImage(a.albums.firstOrNull()?.cover, size = Edge.cover, corner = 23.dp) }
                }
                if (foundAlbums.isNotEmpty()) SectionTitle(tr("Альбомы"))
                foundAlbums.forEach { a ->
                    ItemRow(a.title, a.artist, Modifier.clickable { nav.push(Screen.AlbumDetail(a.key)) }) { CoverImage(a.cover, size = Edge.cover) }
                }
                if (foundPlaylists.isNotEmpty()) SectionTitle(tr("Плейлисты"))
                foundPlaylists.forEach { p ->
                    ItemRow(p.name, songsCount(p.entries.size), Modifier.clickable { nav.push(Screen.PlaylistDetail(p.name)) }) {
                        app.malachite.player.ui.components.PlaylistCover(p.name, p.entries.firstOrNull()?.let { e -> g.library.track(e.relativePath) }, Edge.cover, corner = 8.dp)
                    }
                }
                if (songs.isNotEmpty()) {
                    SectionTitle(tr("Песни: ${songs.size}"))
                    // what was found can be chosen at once (then: to a playlist, healed, tagged…)
                    val sel = app.malachite.player.ui.components.LocalListSelection.current
                    if (sel != null && !sel.active && songs.size > 1) Row(Modifier.padding(horizontal = 12.dp)) {
                        androidx.compose.material3.AssistChip(
                            onClick = { sel.start(); sel.select(songs.map { it.path }) },
                            label = { Text(tr("Выбрать все найденные")) },
                            leadingIcon = { Icon(androidx.compose.material.icons.Icons.Filled.CheckBox, null, Modifier.size(18.dp)) },
                        )
                    }
                }
                if ((q.isNotEmpty() || filters.isNotEmpty()) && songs.isEmpty() && foundAlbums.isEmpty() && foundArtists.isEmpty() && foundPlaylists.isEmpty()) {
                    NoteCard(tr("Ничего не найдено"), Modifier.padding(horizontal = Edge.side, vertical = 8.dp))
                }
                if (onlineEnabled && q.isNotBlank()) {
                    TextButton(onClick = { nav.push(Screen.Online(q.trim())) }, modifier = Modifier.padding(horizontal = Edge.side)) {
                        Text(tr("Искать «${q.trim()}» в интернете"))
                    }
                }
            }
        })
    }
}
