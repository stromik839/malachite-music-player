package app.malachite.player

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.toArgb
import app.malachite.player.data.Storage
import app.malachite.player.ui.LocalNavigator
import app.malachite.player.ui.MainScaffold
import app.malachite.player.ui.Navigator
import app.malachite.player.ui.screens.FolderProblemScreen
import app.malachite.player.ui.screens.OnboardingScreen
import app.malachite.player.ui.theme.MalachiteTheme
import app.malachite.player.ui.theme.shade

class MainActivity : ComponentActivity() {

    private var navigator: Navigator? = null

    /**
     * The fastest mode of the screen at its present resolution. Many phones keep an app at 60 Hz
     * unless it asks, even with 90 or 120 Hz chosen in the system settings: every animation then
     * looked slower than the rest of the phone.
     */
    private fun preferRefreshRate(fastest: Boolean) {
        runCatching {
            @Suppress("DEPRECATION")
            val screen: android.view.Display = (if (android.os.Build.VERSION.SDK_INT >= 30) display else windowManager.defaultDisplay) ?: return
            val now = screen.mode
            val best = screen.supportedModes
                .filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }
                .maxByOrNull { it.refreshRate }
            val id = if (fastest && best != null && best.refreshRate > 61f) best.modeId else 0
            val attrs = window.attributes
            if (attrs.preferredDisplayModeId != id) {
                attrs.preferredDisplayModeId = id
                window.attributes = attrs
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val graph = MalachiteApp.graph
        graph.player.connect()
        val openPlayer = intent?.getBooleanExtra(EXTRA_OPEN_PLAYER, false) == true
        // Where the user was (tab, screens, scroll of each list): back after Android closed the app
        // in the background (it comes with a saved state then), and after it was closed – unless
        // that is switched off. The lists that do not remember their order keep it the same way.
        app.malachite.player.ui.Places.load(this)
        val comeBack = savedInstanceState != null || graph.settings.value.rememberPlaces
        if (!comeBack) app.malachite.player.ui.Places.clear()
        if (savedInstanceState != null) restoreSessionViews(savedInstanceState)
        setContent(app.malachite.player.ui.SteadyClock.recomposer(window.decorView, lifecycle)) {
            val settings by graph.settings.state.collectAsState()
            val root by graph.library.openRoot.collectAsState()
            val lockedRoot by graph.lockedRootState.collectAsState()
            val nav = remember {
                Navigator(settings.tabs.firstOrNull() ?: app.malachite.player.data.Tab.SONGS).also {
                    navigator = it
                    if (comeBack) app.malachite.player.ui.Places.restore(it, settings.tabs)
                }
            }
            LaunchedEffect(Unit) { if (openPlayer) nav.playerOpen = true }
            // "colours from the cover everywhere": the whole app takes the colours of the song playing
            // (only the song is followed here: nothing else of the player recomposes the whole app)
            val playerState = graph.player.state.collectAsState()
            val playingPath by remember { androidx.compose.runtime.derivedStateOf { playerState.value.currentPath } }
            val playerReady by remember { androidx.compose.runtime.derivedStateOf { playerState.value.connected } }
            val playingTrack = playingPath?.let { graph.library.track(it) }
            // until the player says which song it has, the colours shown last (not the settings' green);
            // not while the data is locked: the screen asking for the password stays in the settings' colours
            // and they change only while no list is moving (see rememberSettledScheme)
            app.malachite.player.ui.theme.coverPick = settings.coverPick
            val coverColours = app.malachite.player.ui.theme.rememberSettledScheme(
                app.malachite.player.ui.theme.rememberCoverScheme(
                    playingTrack, settings.shade(androidx.compose.foundation.isSystemInDarkTheme()), settings.coverColorsEverywhere,
                    waiting = !playerReady && lockedRoot == null,
                ),
                covered = nav.covered,
            )
            // (the page under the song screen changes its colours out of sight)
            CompositionLocalProvider(app.malachite.player.ui.components.LocalSeen provides remember(nav) { { !nav.unseen } }) { MalachiteTheme(settings, coverColours) {
                // the window behind the app (seen during transitions, behind the keyboard) follows the theme too
                val windowBg = MaterialTheme.colorScheme.background.toArgb()
                // dark icons of the status / navigation bar on a light theme and the other way round
                // (they used to follow the system mode even when the app theme was different)
                val lightTheme = androidx.core.graphics.ColorUtils.calculateLuminance(windowBg) > 0.5
                LaunchedEffect(settings.highRefreshRate) { preferRefreshRate(settings.highRefreshRate) }
                // told to the window only when they change (each song can bring new colours)
                LaunchedEffect(windowBg) { window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(windowBg)) }
                LaunchedEffect(lightTheme) {
                    androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = lightTheme
                        isAppearanceLightNavigationBars = lightTheme
                    }
                }
                // the background glides to a new song's colour while drawing, nothing composed again
                val background = app.malachite.player.ui.theme.rememberGlidingColor(MaterialTheme.colorScheme.background, settings.animations)
                CompositionLocalProvider(LocalNavigator provides nav) {
                    // Surface sets the default text/icon colour from the theme (otherwise it is black).
                    Surface(
                        Modifier.fillMaxSize().drawBehind { drawRect(background.value) },
                        color = androidx.compose.ui.graphics.Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.onBackground,
                    ) {
                    // every scroll of every list passes here: the theme waits for the lists to stop
                    Box(Modifier.fillMaxSize().nestedScroll(app.malachite.player.ui.theme.ScrollActivity.connection)) {
                        when {
                            // before anything else: what this app is, who made it, and the agreement
                            settings.termsAccepted < app.malachite.player.ui.screens.Terms.VERSION -> app.malachite.player.ui.screens.FirstRunFlow()
                            !settings.onboardingDone -> OnboardingScreen()
                            // a main folder protected with a password waits for it
                            root == null && lockedRoot != null ->
                                app.malachite.player.ui.screens.UnlockScreen()
                            root == null -> FolderProblemScreen()
                            else -> {
                                BackHandler(enabled = nav.playerOpen || nav.stack.size > 1 || nav.dialog != null) { nav.back() }
                                MainScaffold()
                                // the previous run crashed and the user allowed keeping the report
                                app.malachite.player.ui.screens.CrashReportDialog()
                                // a short tour on the first start (and whenever it is asked for again)
                                if (!settings.tourShown) app.malachite.player.ui.help.TourOverlay { graph.settings.update { it.copy(tourShown = true) } }
                                // once after an update that brought something new
                                else if (settings.whatsNewSeen < app.malachite.player.ui.help.WhatsNew.ID) app.malachite.player.ui.help.WhatsNewDialog {
                                    graph.settings.update { it.copy(whatsNewSeen = app.malachite.player.ui.help.WhatsNew.ID) }
                                }
                            }
                        }
                    }
                    }
                }
            } }
        }
    }

    /**
     * A hardware keyboard (Chromebook, tablet with a keyboard, desktop mode): space plays / pauses,
     * Ctrl+→ / Ctrl+← switch songs, Ctrl+F opens the search. Keys typed into a text field never
     * get here – the field takes them first.
     */
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean {
        val g = MalachiteApp.graph
        val ready = g.settings.value.onboardingDone && g.settings.value.termsAccepted >= app.malachite.player.ui.screens.Terms.VERSION
        if (ready && event.repeatCount == 0) {
            when {
                keyCode == android.view.KeyEvent.KEYCODE_SPACE -> { g.player.toggle(); return true }
                event.isCtrlPressed && keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> { g.player.next(); return true }
                event.isCtrlPressed && keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT -> { g.player.previous(); return true }
                event.isCtrlPressed && keyCode == android.view.KeyEvent.KEYCODE_F -> { navigator?.push(app.malachite.player.ui.Screen.Search); return true }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onPause() {
        app.malachite.player.data.FrameWatch.detach(window)
        super.onPause()
    }

    override fun onStop() {
        // where the user is, for the next start (Android may close the app while it is away)
        navigator?.let { app.malachite.player.ui.Places.save(it) }
        super.onStop()
    }

    /** The order and filters of the lists that last only while the app is open: kept if Android closes it meanwhile. */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        runCatching {
            val views = app.malachite.player.data.SessionViews.views.toMap()
            if (views.isNotEmpty()) outState.putString(KEY_SESSION_VIEWS, kotlinx.serialization.json.Json.encodeToString(sessionViewsSerializer, views))
        }
    }

    private fun restoreSessionViews(state: Bundle) {
        val text = state.getString(KEY_SESSION_VIEWS) ?: return
        if (app.malachite.player.data.SessionViews.views.isNotEmpty()) return
        runCatching { kotlinx.serialization.json.Json.decodeFromString(sessionViewsSerializer, text) }
            .getOrNull()?.let { app.malachite.player.data.SessionViews.views.putAll(it) }
    }

    override fun onResume() {
        super.onResume()
        app.malachite.player.data.FrameWatch.attach(window)
        val graph = MalachiteApp.graph
        // Permission may have been granted in system settings meanwhile.
        if (!graph.library.isOpen && Storage.hasAllFilesAccess(this)) graph.openLibraryIfPossible()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_PLAYER, false)) navigator?.playerOpen = true
    }

    companion object {
        private const val KEY_SESSION_VIEWS = "malachite.sessionViews"
        private val sessionViewsSerializer = kotlinx.serialization.builtins.MapSerializer(
            kotlinx.serialization.serializer<String>(),
            app.malachite.player.data.ListView.serializer(),
        )
        const val EXTRA_OPEN_PLAYER = "open_player"
    }
}

@Composable
fun rememberGraph() = remember { MalachiteApp.graph }
