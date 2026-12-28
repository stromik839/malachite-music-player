package app.malachite.player.ui

import app.malachite.player.ui.components.SideSlot
import androidx.compose.ui.draw.clipToBounds
import kotlinx.coroutines.launch
import app.malachite.core.i18n.tr
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.HourglassBottom
import androidx.compose.material.icons.filled.QuestionMark
import app.malachite.player.ui.help.tourTarget
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import app.malachite.player.ui.components.rememberFrost
import app.malachite.player.ui.components.FrostLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.malachite.player.MalachiteApp
import app.malachite.player.data.NavPosition
import app.malachite.player.data.PartStyle
import app.malachite.player.data.Tab
import app.malachite.player.ui.components.CoverImage
import app.malachite.player.ui.components.PlayPauseIcon
import app.malachite.player.ui.components.Popping
import app.malachite.player.ui.components.Swap
import app.malachite.player.ui.components.Swapping
import app.malachite.player.ui.components.rememberSongSwap
import app.malachite.player.ui.dialogs.DialogHost
import app.malachite.player.ui.heal.HealScreen
import app.malachite.player.ui.nowplaying.NowPlayingScreen
import app.malachite.player.ui.screens.AlbumDetailScreen
import app.malachite.player.ui.screens.AlbumsScreen
import app.malachite.player.ui.screens.ArtistDetailScreen
import app.malachite.player.ui.screens.ArtistsScreen
import app.malachite.player.ui.screens.FolderScreen
import app.malachite.player.ui.screens.ImportScreen
import app.malachite.player.ui.screens.PlaylistDetailScreen
import app.malachite.player.ui.screens.PlaylistsScreen
import app.malachite.player.ui.screens.SearchScreen
import app.malachite.player.ui.screens.SmartPlaylistScreen
import app.malachite.player.ui.screens.SongsScreen
import app.malachite.player.ui.settings.EqualizerScreen
import app.malachite.player.ui.settings.SettingsAdvancedScreen
import app.malachite.player.ui.settings.SettingsAppearanceScreen
import app.malachite.player.ui.settings.SettingsBackupScreen
import app.malachite.player.ui.settings.SettingsLibraryScreen
import app.malachite.player.ui.settings.SettingsLyricsScreen
import app.malachite.player.ui.settings.SettingsMenuScreen
import app.malachite.player.ui.settings.SettingsPlaybackScreen
import app.malachite.player.ui.settings.SettingsScreen
import app.malachite.player.ui.settings.SettingsWidgetsScreen
import app.malachite.player.ui.sync.LyricsSyncScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

fun Tab.icon(): ImageVector = when (this) {
    Tab.SONGS -> Icons.Filled.MusicNote
    Tab.ALBUMS -> Icons.Filled.Album
    Tab.ARTISTS -> Icons.Filled.Person
    Tab.PLAYLISTS -> Icons.Filled.QueueMusic
    Tab.FAVORITES -> Icons.Filled.Favorite
    Tab.FOLDERS -> Icons.Filled.Folder
    Tab.HEAL -> Icons.Filled.AutoFixHigh
    Tab.SEARCH -> Icons.Filled.Search
    Tab.ONLINE -> Icons.Filled.Public
    Tab.PROCESSES -> Icons.Filled.HourglassBottom
    Tab.STATS -> Icons.Filled.BarChart
    Tab.ADD -> Icons.Filled.LibraryAdd
}

/**
 * Background of a menu part with the user's colour, transparency and optional frosted cover
 * ([frost]: the cover of the song playing, blurred beforehand – see Frost).
 */
@Composable
fun PartBackground(style: PartStyle, default: Color, frost: Bitmap?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val fx by MalachiteApp.graph.settings.state.collectAsState()
    // with "colours from the cover" the parts take the cover's colours too, not their own
    val base = style.color?.takeIf { !fx.coverColorsEverywhere }?.let { Color(it.toInt()) } ?: default
    val canBlur = frost != null
    // "Размытие" for everything (Look → Effects): one frosted picture lies behind the whole window
    // (see FrostLayer in [MainScaffold]) and the parts are clear layers over it, the same glass as the rest.
    val glass = fx.blur && canBlur
    // the part's own frosted look (Menu and tabs) when the one for everything is off
    val own = style.blur && !fx.blur && canBlur
    Box(modifier) {
        if (own) Image(frost!!.asImageBitmap(), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        val alpha = style.alpha.coerceIn(0f, 1f).let { a -> if (glass) kotlin.math.min(a, 0.5f) else if (own) kotlin.math.min(a, 0.72f) else a }
        // glides to a new song's colour while drawing, without composing the panel again
        val glide = app.malachite.player.ui.theme.rememberGlidingColor(base, fx.animations)
        Box(Modifier.matchParentSize().drawBehind { drawRect(glide.value.copy(alpha = alpha)) })
        // a faint sheen from above
        if (fx.gradients) Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.04f), Color.Transparent))))
        content()
    }
}

@Composable
fun MainScaffold() {
    val graph = MalachiteApp.graph
    val nav = LocalNavigator.current
    val settings by graph.settings.state.collectAsState()
    // the summary offered by itself: the year's from 25 December, the month's in its last two days
    val recapOffer = remember {
        val today = java.time.LocalDate.now()
        val s = graph.settings.value
        when {
            !s.recapRemind -> null
            // nothing to sum up yet: a new player offered "your year" on top of its first tour
            !s.tourShown || graph.library.data.value.tracks.values.sumOf { it.playCount } < RECAP_LEAST_PLAYS -> null
            today.monthValue == 12 && today.dayOfMonth >= 25 && s.recapOffered != "${today.year}" -> true
            today.dayOfMonth >= today.lengthOfMonth() - 1 && s.recapOffered != "%d-%02d".format(today.year, today.monthValue) &&
                s.recapOffered != "${today.year}" -> false
            else -> null
        }
    }
    var offerOpen by remember { androidx.compose.runtime.mutableStateOf(recapOffer != null) }
    if (offerOpen && recapOffer != null) {
        val today = java.time.LocalDate.now()
        val key = if (recapOffer) "${today.year}" else "%d-%02d".format(today.year, today.monthValue)
        fun done() { offerOpen = false; graph.settings.update { it.copy(recapOffered = key) } }
        app.malachite.player.ui.components.AlertDialog(
            onDismissRequest = { done() },
            title = { Text(if (recapOffer) tr("Итоги года готовы") else tr("Итоги месяца готовы")) },
            text = { Text(tr("Твоя музыка за это время: песни, исполнители, альбомы и часы")) },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { done(); nav.push(Screen.Recap(recapOffer)) }) { Text(tr("Посмотреть")) } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { done() }) { Text(tr("Позже")) } },
        )
    }
    // only the song playing and whether the player is there: the shell of the app is not composed
    // again at each of the player's events (several at every switch of songs)
    val playerState = graph.player.state.collectAsState()
    // (under the open song screen this page stays with the song it had, until there is none at all)
    val shownState = rememberPlayerForPages()
    val currentPath by remember { androidx.compose.runtime.derivedStateOf { if (playerState.value.currentPath == null) null else shownState.value.currentPath } }
    val connected by remember { androidx.compose.runtime.derivedStateOf { playerState.value.connected } }
    // (the song shown here may be deleted meanwhile, while the next one plays)
    val current = currentPath?.let { graph.library.track(it) ?: playerState.value.currentPath?.let { now -> graph.library.track(now) } }
    // the cover of the song playing, blurred beforehand: the frosted glass of the window and the panels
    val frost = rememberFrost(current, waiting = !connected)
    val heal by graph.healing.state.collectAsState()

    LaunchedEffect(nav.snackbar) {
        if (nav.snackbar != null) { delay(3500); nav.snackbar = null }
    }
    LaunchedEffect(heal.message) {
        heal.message?.let { nav.toast(it); graph.healing.clearMessage() }
    }
    // healing was cut short by closing or updating the app: say where to go on with it
    LaunchedEffect(heal.interrupted.isNotEmpty()) {
        if (heal.interrupted.isNotEmpty()) nav.toast(tr("Исцеление не закончилось — продолжить можно во вкладке «Исцеление»"))
    }

    // Tablets, laptop windows and phones turned on their side: the tab panel goes to the side
    // (a bottom bar would eat the little height there is). The user's own "left / right" stays.
    val window = androidx.compose.ui.platform.LocalConfiguration.current
    // half of a split screen, a small floating window, a phone on its side: all the height there is is for the list
    val low = window.screenHeightDp < app.malachite.player.ui.components.LOW_WINDOW
    val roomy = window.screenWidthDp >= 600 || (window.screenWidthDp > window.screenHeightDp && window.screenHeightDp < 480) || low
    // a window twice as wide as tall (2×1): the panel where the user wants it there (below by default)
    val wideShort = window.screenWidthDp >= window.screenHeightDp * 1.6f
    val navPosition = if (wideShort && settings.navWide != app.malachite.player.data.WideNav.SAME) {
        if (settings.navWide == app.malachite.player.data.WideNav.TOP) NavPosition.TOP else NavPosition.BOTTOM
    } else if (settings.navAuto && roomy && (settings.navPosition == NavPosition.BOTTOM || settings.navPosition == NavPosition.TOP)) {
        NavPosition.LEFT
    } else settings.navPosition
    val aside = navPosition == NavPosition.LEFT || navPosition == NavPosition.RIGHT
    val navBar: @Composable () -> Unit = {
        // the "online" tab exists only while the online section is switched on
        val tabs = settings.tabs.filter { it != Tab.ONLINE || settings.onlineEnabled }
        app.malachite.player.ui.theme.FlowAccent(settings.shimmerTabs) { TabBar(
            tabs, nav.currentTab, navPosition, settings.navStyle, settings.showTabLabels && !low, frost,
            settings.navCompact, settings.tabLabelScale,
            settings.tabSlide, settings.tabSlideDelayMs, if (settings.animations) settings.tabSlideAnim else app.malachite.player.data.TabSlideAnim.NONE,
        ) { nav.openTab(it) } }
    }
    val mini: @Composable () -> Unit = {
        // it used to pop in the instant a song started; now it slides up (and away) like the song screen
        AnimatedVisibility(
            visible = current != null,
            enter = if (settings.animations) slideInVertically { it } + androidx.compose.animation.fadeIn() else androidx.compose.animation.EnterTransition.None,
            exit = if (settings.animations) slideOutVertically { it } + androidx.compose.animation.fadeOut() else androidx.compose.animation.ExitTransition.None,
        ) {
            Box(Modifier.tourTarget("mini")) { MiniPlayer(settings.miniPlayerStyle, frost, settings.animations, if (low) 52.dp else 62.dp, next = window.screenWidthDp - (if (aside) 64 else 0) >= 280) }
        }
    }
    // the AcoustID key failed during healing: one window, wherever the user is
    app.malachite.player.ui.heal.SoundKeyProblemDialog()
    // what each open screen keeps (the scroll position above all) while another tab is looked at
    val kept = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    androidx.compose.runtime.DisposableEffect(nav, kept) {
        nav.onForget = { kept.removeState(it); app.malachite.player.ui.components.Selections.forget(it); Places.forget(it) }
        onDispose { nav.onForget = null }
    }
    val content: @Composable () -> Unit = {
        Column(Modifier.fillMaxSize()) {
            if (window.screenHeightDp >= 150) TopBar(settings.topBarStyle, frost, if (low) 46.dp else 56.dp)
            Box(Modifier.weight(1f).fillMaxWidth().then(app.malachite.player.ui.components.A11yGroup)) {
                val key = nav.currentKey
                // which screen the detailed log reports frames for
                LaunchedEffect(nav) {
                    androidx.compose.runtime.snapshotFlow { titleOf(nav.current) + if (nav.playerOpen) " + плеер" else "" } // i18n:off
                        .collect { app.malachite.player.data.FrameWatch.screen = it }
                }
                // A screen comes in softly: deeper screens glide in from the right, going back the
                // screen glides away to the right, another tab fades in.
                androidx.compose.animation.AnimatedContent(
                    targetState = Place(key, nav.currentTab, nav.stack.size, nav.current),
                    modifier = Modifier.fillMaxSize(),
                    contentKey = { it.key },
                    transitionSpec = {
                        val sameTab = initialState.tab == targetState.tab
                        val glide = androidx.compose.animation.core.tween<androidx.compose.ui.unit.IntOffset>(
                            280, easing = androidx.compose.animation.core.FastOutSlowInEasing,
                        )
                        when {
                            // the animations switch is off: the new screen is simply there
                            !settings.animations -> androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                            sameTab && targetState.depth > initialState.depth ->
                                (androidx.compose.animation.slideInHorizontally(glide) { it / 8 } +
                                    androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220, delayMillis = 30))) togetherWith
                                    androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(150))
                            sameTab && targetState.depth < initialState.depth ->
                                (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220, delayMillis = 30)) togetherWith
                                    (androidx.compose.animation.slideOutHorizontally(glide) { it / 8 } +
                                        androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200)))).apply { targetContentZIndex = -1f }
                            else -> androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220, delayMillis = 50)) togetherWith
                                androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(150))
                        }
                    },
                    label = "screen",
                ) { place ->
                    kept.SaveableStateProvider(place.key) {
                        androidx.compose.runtime.CompositionLocalProvider(app.malachite.player.ui.components.LocalScreenKey provides place.key) { ScreenContent(place.screen) }
                    }
                }
                // soft shadows where the screen meets the bars and the tab panel
                if (settings.gradients) EdgeShadows(navPosition)
            }
        }
    }

    // The song screen slides over everything; once it covers the window, what lies under it is not
    // drawn at all (it stays as it was, scroll positions too): the frosted glass and the lists under
    // it were drawn with every frame of the visualizer for nothing.
    val playerShown = remember { androidx.compose.animation.core.MutableTransitionState(false) }
    val wanted = nav.playerOpen && current != null
    // Closed after other songs have come on: the page under it goes on to the one playing now while it is still out
    // of sight, and only then the song screen slides away – over a page that is ready, in the colours of this song.
    var open by remember { androidx.compose.runtime.mutableStateOf(wanted) }
    val behind = remember(wanted) {
        !wanted && androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { shownState.value.currentPath != playerState.value.currentPath }
    }
    LaunchedEffect(wanted) {
        if (behind) repeat(CATCH_UP_FRAMES) { androidx.compose.runtime.withFrameNanos { } }
        open = wanted
    }
    playerShown.targetState = wanted || (open && behind)
    val covered = playerShown.isIdle && playerShown.currentState
    // paused, nothing moves on the song screen: the page under it goes on to the song unnoticed
    var resting by remember { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(covered) {
        resting = false
        if (covered) androidx.compose.runtime.snapshotFlow { playerState.value.isPlaying }.collectLatest { playing ->
            resting = false
            if (!playing) { delay(REST_MS); resting = true }
        }
    }
    androidx.compose.runtime.SideEffect { nav.covered = covered && wanted && !resting; nav.unseen = covered }
    // nor is it there for the phone's accessibility services: while one is on, Compose builds a copy of
    // the whole screen's structure after every change, and the lists under the song screen were half of it
    val hideWhenCovered = Modifier.drawWithContent { if (!covered) drawContent() }
        .then(if (covered) Modifier.clearAndSetSemantics { } else Modifier)

    // a strip of a window has room for the small player and a row of the list, not for the tabs
    val tabsFit = window.screenHeightDp >= 200 && window.screenWidthDp >= 200
    // the frosted glass behind the whole window, the screens and the panels alike
    if (settings.blur) FrostLayer(frost, 0.32f, settings.animations, hideWhenCovered.fillMaxSize())
    Box(Modifier.fillMaxSize().then(hideWhenCovered).windowInsetsPadding(WindowInsets.safeDrawing)) {
        when (navPosition) {
            NavPosition.BOTTOM -> Column(Modifier.fillMaxSize()) {
                if (settings.miniPlayerOnTop) mini()
                Box(Modifier.weight(1f)) { content() }
                // low and wide: the small player and the tabs stand beside one another, not one over the other
                if (low && current != null && !settings.miniPlayerOnTop && window.screenWidthDp >= 560) Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { mini() }
                    Box(Modifier.weight(1f)) { navBar() }
                } else {
                    if (!settings.miniPlayerOnTop) mini()
                    if (tabsFit) navBar()
                }
            }
            NavPosition.TOP -> Column(Modifier.fillMaxSize()) {
                navBar()
                if (settings.miniPlayerOnTop) mini()
                Box(Modifier.weight(1f)) { content() }
                if (!settings.miniPlayerOnTop) mini()
            }
            NavPosition.LEFT -> Row(Modifier.fillMaxSize()) {
                if (tabsFit) navBar()
                Column(Modifier.weight(1f)) {
                    if (settings.miniPlayerOnTop) mini()
                    Box(Modifier.weight(1f)) { content() }
                    if (!settings.miniPlayerOnTop) mini()
                }
            }
            NavPosition.RIGHT -> Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f)) {
                    if (settings.miniPlayerOnTop) mini()
                    Box(Modifier.weight(1f)) { content() }
                    if (!settings.miniPlayerOnTop) mini()
                }
                if (tabsFit) navBar()
            }
        }
    }
    AnimatedVisibility(
        visibleState = playerShown,
        enter = if (settings.animations) slideInVertically { it } else androidx.compose.animation.EnterTransition.None,
        exit = if (settings.animations) slideOutVertically { it } else androidx.compose.animation.ExitTransition.None,
    ) {
        androidx.compose.runtime.CompositionLocalProvider(app.malachite.player.ui.components.LocalSeen provides ALWAYS) { NowPlayingScreen() }
    }
    // above the song screen too: what was said from it ("best moment marked"…) used to stay hidden under it
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        // the last words stay while it goes; new ones roll in over the old ones
        var words by remember { androidx.compose.runtime.mutableStateOf("") }
        nav.snackbar?.let { words = it }
        AnimatedVisibility(
            nav.snackbar != null, Modifier.align(Alignment.BottomCenter),
            enter = if (settings.animations) slideInVertically(androidx.compose.animation.core.spring(0.8f, 420f)) { it / 2 } + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(160)) else androidx.compose.animation.EnterTransition.None,
            exit = if (settings.animations) slideOutVertically(androidx.compose.animation.core.tween(220)) { it / 3 } + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(180)) else androidx.compose.animation.ExitTransition.None,
        ) {
            Snackbar(Modifier.padding(16.dp).padding(bottom = 120.dp)) { Swapping(words, swap = Swap.RISE) { Text(it) } }
        }
    }
    DialogHost()
}

/** Gradient shadows along the edges of the screen area: under the top bar, above the bottom bars, beside a side panel. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.EdgeShadows(navPosition: NavPosition) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val shade = Color.Black.copy(alpha = if (dark) 0.3f else 0.12f)
    val depth = 10.dp
    Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(depth).background(Brush.verticalGradient(listOf(shade, Color.Transparent))))
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(depth).background(Brush.verticalGradient(listOf(Color.Transparent, shade))))
    when (navPosition) {
        NavPosition.RIGHT -> Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(depth).background(Brush.horizontalGradient(listOf(Color.Transparent, shade))))
        NavPosition.LEFT -> Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().width(depth).background(Brush.horizontalGradient(listOf(shade, Color.Transparent))))
        else -> {}
    }
}

/** The summary is offered by itself once at least this many songs were listened to. */
private const val RECAP_LEAST_PLAYS = 20

/** Where the navigation stands: the screen shown, its tab and how deep in the tab it is (for the direction of a transition). */
private data class Place(val key: String, val tab: Tab, val depth: Int, val screen: Screen)

@Composable
private fun ScreenContent(screen: Screen) {
    when (screen) {
        is Screen.TabRoot -> when (screen.tab) {
            Tab.SONGS -> PullToSearch { SongsScreen() }
            Tab.ALBUMS -> PullToSearch { AlbumsScreen() }
            Tab.ARTISTS -> PullToSearch { ArtistsScreen() }
            Tab.PLAYLISTS -> PullToSearch { PlaylistsScreen() }
            Tab.FAVORITES -> PullToSearch { SmartPlaylistScreen(SmartKind.FAVORITES) }
            Tab.FOLDERS -> PullToSearch { FolderScreen("") }
            Tab.HEAL -> HealScreen()
            Tab.SEARCH -> SearchScreen()
            Tab.ONLINE -> app.malachite.player.ui.screens.OnlineScreen()
            Tab.PROCESSES -> app.malachite.player.ui.screens.ProcessesScreen()
            Tab.STATS -> app.malachite.player.ui.screens.StatsScreen()
            Tab.ADD -> app.malachite.player.ui.screens.AddScreen()
        }
        is Screen.ArtistDetail -> ArtistDetailScreen(screen.key)
        is Screen.AlbumDetail -> AlbumDetailScreen(screen.key)
        Screen.NoAlbum -> app.malachite.player.ui.screens.NoAlbumScreen()
        is Screen.PlaylistDetail -> PlaylistDetailScreen(screen.name)
        is Screen.SmartPlaylist -> SmartPlaylistScreen(screen.kind)
        is Screen.Folder -> FolderScreen(screen.relative)
        is Screen.LyricsSync -> LyricsSyncScreen(screen.path, screen.resume)
        Screen.Processes -> app.malachite.player.ui.screens.ProcessesScreen()
        Screen.Help -> app.malachite.player.ui.help.HelpScreen()
        is Screen.LyricsEdit -> app.malachite.player.ui.sync.LyricsEditScreen(screen.path)
        Screen.Search -> SearchScreen()
        Screen.Settings -> SettingsScreen()
        Screen.SettingsAppearance -> SettingsAppearanceScreen()
        Screen.SettingsMenu -> SettingsMenuScreen()
        Screen.SettingsLibrary -> SettingsLibraryScreen()
        Screen.SettingsLyrics -> SettingsLyricsScreen()
        Screen.SettingsPlayback -> SettingsPlaybackScreen()
        Screen.SettingsVisualizer -> app.malachite.player.ui.settings.VisualizerScreen()
        Screen.SettingsWidgets -> SettingsWidgetsScreen()
        Screen.SettingsBackup -> SettingsBackupScreen()
        Screen.Equalizer -> EqualizerScreen()
        Screen.SettingsAdvanced -> SettingsAdvancedScreen()
        Screen.SettingsDiagnostics -> app.malachite.player.ui.screens.DiagnosticsScreen()
        Screen.SettingsSoundId -> app.malachite.player.ui.settings.SoundIdSettingsScreen()
        Screen.About -> app.malachite.player.ui.screens.AboutScreen()
        Screen.Terms -> app.malachite.player.ui.screens.TermsScreen()
        Screen.Support -> app.malachite.player.ui.screens.SupportScreen()
        is Screen.StatsMore -> app.malachite.player.ui.screens.StatsMoreScreen(screen.tab)
        is Screen.Recap -> app.malachite.player.ui.screens.RecapScreen(screen.year)
        is Screen.Online -> app.malachite.player.ui.screens.OnlineScreen(screen.query)
        Screen.ImportScreen -> ImportScreen()
    }
}

private fun titleOf(s: Screen): String = when (s) {
    is Screen.TabRoot -> s.tab.title
    is Screen.ArtistDetail -> tr("Исполнитель")
    is Screen.AlbumDetail -> tr("Альбом")
    Screen.NoAlbum -> tr("Без альбома")
    is Screen.PlaylistDetail -> s.name
    is Screen.SmartPlaylist -> s.kind.title
    is Screen.Folder -> if (s.relative.isEmpty()) tr("Папки") else s.relative.substringAfterLast('/')
    is Screen.LyricsSync -> tr("Синхронизация текста")
    Screen.Processes -> tr("Процессы")
    Screen.Help -> tr("Вопросы и ответы")
    is Screen.LyricsEdit -> tr("Правка текста")
    Screen.Search -> tr("Поиск")
    Screen.Settings -> tr("Настройки")
    Screen.SettingsAppearance -> tr("Оформление")
    Screen.SettingsMenu -> tr("Меню и панели")
    Screen.SettingsLibrary -> tr("Библиотека и главная папка")
    Screen.SettingsLyrics -> tr("Тексты песен")
    Screen.SettingsPlayback -> tr("Воспроизведение")
    Screen.SettingsVisualizer -> tr("Визуализатор")
    Screen.SettingsWidgets -> tr("Виджеты")
    Screen.SettingsBackup -> tr("Экспорт, резервные копии")
    Screen.Equalizer -> tr("Эквалайзер и микшер")
    Screen.SettingsAdvanced -> tr("Root и Shizuku")
    Screen.SettingsDiagnostics -> tr("Ошибки и журнал")
    Screen.SettingsSoundId -> tr("Узнавание по звуку")
    Screen.About -> tr("О приложении")
    Screen.Terms -> tr("Соглашение")
    Screen.Support -> tr("Поддержать автора")
    is Screen.StatsMore -> tr("Подробная статистика")
    is Screen.Recap -> if (s.year) tr("Итоги года") else tr("Итоги месяца")
    is Screen.Online -> tr("Онлайн")
    Screen.ImportScreen -> tr("Новые песни на устройстве")
}

@Composable
private fun TopBar(style: PartStyle, frost: Bitmap?, height: androidx.compose.ui.unit.Dp) {
    val nav = LocalNavigator.current
    val scale = style.scale.coerceIn(0.7f, 1.6f)
    PartBackground(style, MaterialTheme.colorScheme.background, frost, Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().then(app.malachite.player.ui.components.A11yGroup).height(height * scale).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val deep = nav.stack.size > 1
            // the arrow comes out and the title glides aside; without it the title stands at its own margin
            SideSlot(deep) { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Назад")) } }
            SideSlot(!deep) { Spacer(Modifier.width(8.dp)) }
            // a long name is written smaller or on two lines, not cut off ("Библиотека и г…")
            val style = if (scale > 1.15f) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge
            Swapping(
                nav.currentKey to titleOf(nav.current), Modifier.weight(1f), swap = Swap.RISE, align = Alignment.CenterStart, resize = false,
            ) { (_, title) ->
                app.malachite.player.ui.components.FitText(
                    title, remember(style) { style.copy(lineHeight = style.fontSize * 1.25f) }, Modifier.fillMaxWidth(), maxLines = 2, minSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            // help is always one tap away; a screen does not offer to open itself, the settings are not offered from inside them
            val screen = nav.current
            Popping(screen != Screen.Help) { IconButton(onClick = { nav.push(Screen.Help) }, modifier = Modifier.tourTarget("help")) { Icon(Icons.Filled.QuestionMark, tr("Вопросы и ответы")) } }
            Popping(screen != Screen.Search) { IconButton(onClick = { nav.push(Screen.Search) }, modifier = Modifier.tourTarget("search")) { Icon(Icons.Filled.Search, tr("Поиск")) } }
            Popping(Screen.Settings !in nav.stack) { IconButton(onClick = { nav.push(Screen.Settings) }, modifier = Modifier.tourTarget("settings")) { Icon(Icons.Filled.Settings, tr("Настройки")) } }
        }
    }
}


@Composable
private fun MiniPlayer(style: PartStyle, frost: Bitmap?, animate: Boolean, height: androidx.compose.ui.unit.Dp, /** Whether there is room for «next». */ next: Boolean) {
    val graph = MalachiteApp.graph
    val nav = LocalNavigator.current
    val st by rememberPlayerForPages()
    val t = st.currentPath?.let { graph.library.track(it) } ?: return
    val scale = style.scale.coerceIn(0.7f, 1.6f)
    /** Null for the moment in which the player is in another song than the one shown here. */
    fun fractionNow(duration: Long) = if (duration > 0) graph.player.positionIn(st.currentPath)?.let { (it.toFloat() / duration).coerceIn(0f, 1f) } else 0f
    // The thin progress line, renewed twice a second (read only while drawing). A jump – the next
    // song, a seek – glides instead of jumping: the line used to flick back to the start at once.
    val progress = remember { androidx.compose.animation.core.Animatable(fractionNow(st.durationMs) ?: 0f) }
    LaunchedEffect(st.currentPath, st.durationMs, animate) {
        val duration = st.durationMs
        // a new song stands at its start until the player is there; at the end of one it stays where it was
        var kept = 0f
        while (true) {
            // waits for a frame first: with the app in the background (no frames) the line rests
            androidx.compose.runtime.withFrameMillis { }
            val f = fractionNow(duration)?.also { kept = it } ?: kept
            val gap = kotlin.math.abs(f - progress.value)
            val jump = if (duration > 0) gap * duration > MINI_JUMP_MS else gap > 0.01f
            if (animate && jump) {
                progress.animateTo(f, androidx.compose.animation.core.tween(MINI_GLIDE_MS, easing = androidx.compose.animation.core.FastOutSlowInEasing))
            } else {
                progress.snapTo(f)
            }
            delay(500)
        }
    }
    PartBackground(style, MaterialTheme.colorScheme.surfaceContainerHigh, frost, Modifier.fillMaxWidth().then(app.malachite.player.ui.components.A11yGroup).clickable { nav.playerOpen = true }) {
        Column {
            // Drawn here, not with the standard indicator: that one tells the phone's accessibility
            // services its value at each step, and while any such service is on, every step made
            // the whole screen's structure be built anew (twice a second, background included).
            val active = app.malachite.player.ui.theme.accentNow
            val track = app.malachite.player.ui.theme.tonalNow
            Box(
                Modifier.fillMaxWidth().height(2.dp).drawBehind {
                    drawRect(track.value)
                    drawRect(active.value, size = androidx.compose.ui.geometry.Size(size.width * progress.value.coerceIn(0f, 1f), size.height))
                },
            )
            // the cover, the words and the buttons stand under those of the list above
            Row(
                Modifier.fillMaxWidth().height(height * scale).padding(start = app.malachite.player.ui.components.Edge.side, end = app.malachite.player.ui.components.Edge.icon),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Swapping(t, key = { it.path }, resize = false) { CoverImage(it, size = minOf(app.malachite.player.ui.components.Edge.cover, height - 8.dp) * scale) }
                Spacer(Modifier.width(app.malachite.player.ui.components.Edge.gap))
                Swapping(t, Modifier.weight(1f).clipToBounds(), rememberSongSwap(st.index), key = { it.path }, resize = false) { song ->
                    Column(Modifier.fillMaxWidth()) {
                        Text(song.displayTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                        Text(song.displayArtist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                IconButton(onClick = { graph.player.toggle() }) { PlayPauseIcon(st.isPlaying, if (st.isPlaying) tr("Пауза") else tr("Играть"), 30.dp * scale) }
                if (next) IconButton(onClick = { graph.player.next() }) { Icon(Icons.Filled.SkipNext, tr("Дальше")) }
            }
        }
    }
}

private val ALWAYS = { true }

/** How many frames the page under the song screen has to go on to the song playing now before that one slides away. */
private const val CATCH_UP_FRAMES = 2

/** How long the music is paused before the page under the song screen goes on to its song. */
private const val REST_MS = 1800L

/** The mini player's line: a move larger than this between two looks is a jump (glided), not the music playing on. */
private const val MINI_JUMP_MS = 2000L
private const val MINI_GLIDE_MS = 450
