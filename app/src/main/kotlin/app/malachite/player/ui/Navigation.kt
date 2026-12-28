package app.malachite.player.ui

import app.malachite.core.i18n.tr
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import app.malachite.core.library.TrackInfo
import app.malachite.player.data.Tab

/** Screens of the app (a tiny hand-made navigator – no route strings to get wrong). */
sealed interface Screen {
    data class TabRoot(val tab: Tab) : Screen
    data class ArtistDetail(val key: String) : Screen
    data class AlbumDetail(val key: String) : Screen
    data object NoAlbum : Screen
    data class PlaylistDetail(val name: String) : Screen
    data class SmartPlaylist(val kind: SmartKind) : Screen
    data class Folder(val relative: String) : Screen
    data class LyricsSync(val path: String, val resume: Boolean = false) : Screen
    data object Processes : Screen
    data object Help : Screen
    data class LyricsEdit(val path: String) : Screen
    data object Search : Screen
    data object Settings : Screen
    data object SettingsAppearance : Screen
    data object SettingsMenu : Screen
    data object SettingsLibrary : Screen
    data object SettingsLyrics : Screen
    data object SettingsPlayback : Screen
    data object SettingsVisualizer : Screen
    data object SettingsWidgets : Screen
    data object SettingsBackup : Screen
    data object Equalizer : Screen
    data object SettingsAdvanced : Screen
    data object SettingsDiagnostics : Screen
    data object SettingsSoundId : Screen
    data object About : Screen
    data object Terms : Screen
    data object Support : Screen
    data class Online(val query: String = "") : Screen
    data object ImportScreen : Screen
    /** Detailed statistics; [tab] is the list shown first: songs, albums, artists. */
    data class StatsMore(val tab: Int = 0) : Screen
    /** The month's or the year's summary as stories. */
    data class Recap(val year: Boolean) : Screen
}

enum class SmartKind(val title: String) {
    FAVORITES(tr("Избранное")), MOST_PLAYED(tr("Часто слушаю")), RECENTLY_ADDED(tr("Недавно добавленные")), RECENTLY_PLAYED(tr("Недавно играли")),
}

/** Dialogs that can be opened from anywhere (track menus, player, etc.). */
sealed interface DialogRequest {
    data class AddToPlaylist(val paths: List<String>) : DialogRequest
    data class EditTags(val track: TrackInfo) : DialogRequest
    data class FindCover(val tracks: List<TrackInfo>) : DialogRequest
    data class FindLyrics(val track: TrackInfo) : DialogRequest
    data class Delete(val track: TrackInfo) : DialogRequest
    data class Info(val track: TrackInfo) : DialogRequest
    /** Several chosen songs at once. */
    data class DeleteMany(val tracks: List<TrackInfo>) : DialogRequest
    data class InfoMany(val tracks: List<TrackInfo>) : DialogRequest
    data class EditTagsMany(val tracks: List<TrackInfo>) : DialogRequest
    data class HealSelected(val paths: List<String>) : DialogRequest
}

/**
 * Each tab keeps its own way in: a playlist opened in "Playlists" is still open (and scrolled
 * where it was) after a look at "Songs". A tap on the tab that is already shown goes back to its
 * start, like in most apps.
 */
@Stable
class Navigator(firstTab: Tab) {
    // made for every tab at once: a list made while the screen is only being read (for the
    // detailed log, say) is not allowed to change and closed the app
    private val stacks: Map<Tab, androidx.compose.runtime.snapshots.SnapshotStateList<Screen>> =
        Tab.entries.associateWith { mutableStateListOf<Screen>(Screen.TabRoot(it)) }
    var tab by mutableStateOf(firstTab)
        private set
    var playerOpen by mutableStateOf(false)

    /** The song screen lies over the whole window and stands still: nobody sees the pages under it. */
    var covered by mutableStateOf(false)

    /** Nothing of the pages under the song screen is drawn now (they may be going on to its song, see [covered]). */
    var unseen by mutableStateOf(false)
    var dialog by mutableStateOf<DialogRequest?>(null)
    var snackbar by mutableStateOf<String?>(null)

    /** Told about screens that were closed, so their kept state (scroll position) is let go. */
    var onForget: ((String) -> Unit)? = null

    /** The screens of the tab being shown, its start first. */
    val stack: List<Screen> get() = stackOf(tab)

    private fun stackOf(t: Tab) = stacks.getValue(t)

    val current: Screen get() = stack.last()
    val currentTab: Tab get() = tab

    /** A name for the screen at the top of the stack, unique within all tabs (for its kept state). */
    val currentKey: String get() = keyOf(tab, stack.size - 1, current)

    private fun keyOf(t: Tab, depth: Int, s: Screen) = "${t.name}/$depth/$s"

    fun push(s: Screen) {
        playerOpen = false
        val st = stackOf(tab)
        if (st.lastOrNull() != s) st.add(s)
    }

    fun openTab(t: Tab) {
        playerOpen = false
        if (t == tab) {
            // the tab that is open: back to its start
            val st = stackOf(t)
            while (st.size > 1) pop(t, st)
        } else {
            tab = t
        }
    }

    private fun pop(t: Tab, st: androidx.compose.runtime.snapshots.SnapshotStateList<Screen>) {
        val gone = st.removeAt(st.size - 1)
        onForget?.invoke(keyOf(t, st.size, gone))
    }

    /** Returns false if there is nothing to go back to (the activity should finish). */
    fun back(): Boolean {
        if (dialog != null) { dialog = null; return true }
        if (playerOpen) { playerOpen = false; return true }
        val st = stackOf(tab)
        if (st.size > 1) { pop(tab, st); return true }
        return false
    }

    fun show(d: DialogRequest) { dialog = d }
    fun toast(text: String) { snackbar = text }

    /** Where the user is: the tab shown and the screens opened in each tab (see Places). */
    fun snapshot(): Pair<Tab, Map<Tab, List<Screen>>> = tab to stacks.mapValues { it.value.toList() }

    /** Back where the user was: [stacks] of the tabs (each from its start), [shown] in front. */
    fun restore(shown: Tab, stacks: Map<Tab, List<Screen>>) {
        stacks.forEach { (t, screens) ->
            val st = stackOf(t)
            screens.drop(1).forEach { if (st.lastOrNull() != it) st.add(it) }
        }
        tab = shown
    }
}

/**
 * A screen written as a short line, to be found again after the app starts anew; null for the
 * screens that are not come back to (an editor, the settings, a sync in progress…).
 */
fun Screen.code(): String? = when (this) {
    is Screen.TabRoot -> "tab:" + tab.name
    is Screen.ArtistDetail -> "artist:$key"
    is Screen.AlbumDetail -> "album:$key"
    Screen.NoAlbum -> "noalbum"
    is Screen.PlaylistDetail -> "playlist:$name"
    is Screen.SmartPlaylist -> "smart:" + kind.name
    is Screen.Folder -> "folder:$relative"
    Screen.Search -> "search"
    else -> null
}

/** The screen a line made by [code] stands for; null when it does not stand for one (any more). */
fun screenOf(code: String): Screen? {
    val what = code.substringBefore(':')
    val rest = code.substringAfter(':', "")
    return when (what) {
        "tab" -> Tab.entries.firstOrNull { it.name == rest }?.let { Screen.TabRoot(it) }
        "artist" -> Screen.ArtistDetail(rest)
        "album" -> Screen.AlbumDetail(rest)
        "noalbum" -> Screen.NoAlbum
        "playlist" -> Screen.PlaylistDetail(rest)
        "smart" -> SmartKind.entries.firstOrNull { it.name == rest }?.let { Screen.SmartPlaylist(it) }
        "folder" -> Screen.Folder(rest)
        "search" -> Screen.Search
        else -> null
    }
}

/**
 * The player's state for the pages under the song screen. While that covers them they stay with what they showed
 * last and go on when it is closed: composed for the next song, seen by nobody, they took its frames from the change
 * of songs everybody looks at.
 */
@androidx.compose.runtime.Composable
fun rememberPlayerForPages(): androidx.compose.runtime.State<app.malachite.player.playback.PlayerUiState> {
    val nav = LocalNavigator.current
    val live = app.malachite.player.MalachiteApp.graph.player.state.collectAsState()
    return androidx.compose.runtime.remember(nav) {
        var last: app.malachite.player.playback.PlayerUiState? = null
        androidx.compose.runtime.derivedStateOf {
            val kept = last
            if (kept != null && nav.covered) kept else live.value.also { last = it }
        }
    }
}

val LocalNavigator = staticCompositionLocalOf<Navigator> { error("Navigator not provided") }
