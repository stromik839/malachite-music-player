package app.malachite.player.ui

import android.content.Context
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import app.malachite.core.library.LibraryStore
import app.malachite.player.data.Tab
import app.malachite.player.ui.components.LocalScreenKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Where the user was: the tab shown, the screens opened in each tab and how far each list was
 * scrolled. Written into a small file of the app when it leaves the screen, read when it starts:
 * after Android closed it in the background the user is back where they were – and after it was
 * closed as well, unless the settings say otherwise (AppSettings.rememberPlaces). Before, the
 * scroll positions lived only as long as the window, and the screens opened not even that.
 */
object Places {
    /** At most this many lists are remembered; the ones not looked at longest are let go first. */
    private const val MAX_POSITIONS = 300

    @Serializable
    private data class Saved(
        val tab: String = "",
        val stacks: Map<String, List<String>> = emptyMap(),
        val positions: Map<String, List<Int>> = emptyMap(),
    )

    private val json = Json { ignoreUnknownKeys = true }

    /** [LocalScreenKey] + "#" + the list's name → its first item shown and how far into it; in the order they were used. */
    private val positions = LinkedHashMap<String, IntArray>(64, 0.75f, true)
    private var file: File? = null
    private var saved: Saved? = null

    /** Reads the file (once, as the app starts). */
    @Synchronized
    fun load(context: Context) {
        if (file != null) return
        val f = File(context.filesDir, "places.json")
        file = f
        if (!f.isFile) return
        val s = runCatching { json.decodeFromString(Saved.serializer(), f.readText()) }.getOrNull() ?: return
        saved = s
        s.positions.forEach { (k, v) -> if (v.size == 2) positions[k] = intArrayOf(v[0], v[1]) }
    }

    /** Starts afresh: the first tab, every list at its top. */
    @Synchronized
    fun clear() {
        saved = null
        positions.clear()
    }

    /** Puts [nav] back where the user was ([tabs]: the tabs there are now). */
    @Synchronized
    fun restore(nav: Navigator, tabs: List<Tab>) {
        val s = saved ?: return
        saved = null
        val stacks = HashMap<Tab, List<Screen>>()
        s.stacks.forEach { (name, codes) ->
            val t = Tab.entries.firstOrNull { it.name == name } ?: return@forEach
            // up to the first screen that is not come back to (or no longer exists)
            val screens = ArrayList<Screen>()
            for (c in codes) screens += screenOf(c) ?: break
            // a way in starts at its tab's start, or it is not taken
            if (screens.firstOrNull() == Screen.TabRoot(t)) stacks[t] = screens
        }
        val shown = Tab.entries.firstOrNull { it.name == s.tab }?.takeIf { it in tabs } ?: nav.currentTab
        nav.restore(shown, stacks)
    }

    /** Writes down where the user is now (the app leaves the screen), on a thread of its own. */
    fun save(nav: Navigator) {
        val (tab, stacks) = nav.snapshot()
        val s = synchronized(this) {
            Saved(
                tab = tab.name,
                stacks = stacks.entries.associate { (t, screens) ->
                    val codes = ArrayList<String>()
                    for (sc in screens) codes += sc.code() ?: break
                    t.name to codes
                },
                positions = positions.entries.associate { (k, v) -> k to listOf(v[0], v[1]) },
            )
        }
        val f = synchronized(this) { file } ?: return
        Thread({ runCatching { LibraryStore.writeAtomic(f, json.encodeToString(Saved.serializer(), s)) } }, "malachite-places").start()
    }

    @Synchronized
    fun position(key: String): IntArray? = positions[key]

    @Synchronized
    fun keep(key: String, index: Int, offset: Int) {
        val now = positions[key]
        if (now != null && now[0] == index && now[1] == offset) return
        positions[key] = intArrayOf(index, offset)
        while (positions.size > MAX_POSITIONS) positions.remove(positions.keys.first())
    }

    /** A screen was closed ([screenKey]: its [LocalScreenKey]): opened again, its lists start from the top. */
    @Synchronized
    fun forget(screenKey: String) {
        positions.keys.removeAll { it.startsWith("$screenKey#") }
    }
}

/**
 * The scroll position of a list on a screen, kept while the app runs and after it (see [Places]).
 * [part] tells the lists of one screen apart.
 */
@Composable
fun rememberPlaceListState(part: String): LazyListState {
    val key = LocalScreenKey.current + "#" + part
    val state = rememberSaveable(saver = LazyListState.Saver) {
        val p = Places.position(key)
        LazyListState(p?.get(0) ?: 0, p?.get(1) ?: 0)
    }
    LaunchedEffect(state, key) {
        snapshotFlow { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
            .collect { (i, o) -> Places.keep(key, i, o) }
    }
    return state
}

/** The same for a grid of tiles (the albums). */
@Composable
fun rememberPlaceGridState(part: String): LazyGridState {
    val key = LocalScreenKey.current + "#" + part
    val state = rememberSaveable(saver = LazyGridState.Saver) {
        val p = Places.position(key)
        LazyGridState(p?.get(0) ?: 0, p?.get(1) ?: 0)
    }
    LaunchedEffect(state, key) {
        snapshotFlow { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
            .collect { (i, o) -> Places.keep(key, i, o) }
    }
    return state
}
