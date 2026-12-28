package app.malachite.player.ui.settings

import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.malachite.player.MalachiteApp
import app.malachite.player.data.WidgetSettings
import app.malachite.player.ui.components.CoverImage
import app.malachite.player.widget.WidgetUpdater

/** A page of settings under a live example, which stays in sight while they are scrolled. */
@Composable
internal fun WithExample(
    height: Dp, /** With less room than this (a low window) there is no example: it would be cut. */ least: Dp = 90.dp,
    shown: Boolean = true, example: @Composable BoxScope.() -> Unit, settings: @Composable () -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val room = minOf(height, maxHeight * 0.4f)
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (shown && room >= least) Box(
            Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp).height(room)
                .clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer),
            contentAlignment = Alignment.Center, content = example,
        )
        Box(Modifier.weight(1f)) { settings() }
    }
}

/** How much smaller than on the home screen the widget is shown, so that the biggest one fits. */
private const val WIDGET_SCALE = 0.66f

/** The widget itself, drawn as for the home screen: its buttons work too. */
@Composable
internal fun WidgetExample(w: WidgetSettings) = BoxWithConstraints(Modifier.fillMaxSize().padding(10.dp), contentAlignment = Alignment.Center) {
    val context = LocalContext.current
    val st by MalachiteApp.graph.player.state.collectAsState()
    var views by remember { mutableStateOf<RemoteViews?>(null) }
    val wide = (maxWidth.value / WIDGET_SCALE).toInt()
    val high = (maxHeight.value / WIDGET_SCALE).toInt()
    LaunchedEffect(w, wide, high, st.currentPath, st.isPlaying) {
        while (true) {
            WidgetUpdater.example(context, wide, high)?.let { views = it }
            kotlinx.coroutines.delay(500)
        }
    }
    AndroidView({ FrameLayout(it) }, Modifier.requiredSize(wide.dp, high.dp).graphicsLayer { scaleX = WIDGET_SCALE; scaleY = WIDGET_SCALE }) { box ->
        val now = views ?: return@AndroidView
        runCatching {
            val old = box.getChildAt(0)
            if (old != null && box.tag == now.layoutId) now.reapply(context, old) else {
                box.removeAllViews()
                box.addView(now.apply(context, box))
                box.tag = now.layoutId
            }
        }
    }
}

/** The covers as big as a grid of [columns] makes them, at half the size. */
@Composable
internal fun AlbumsExample(columns: Int) {
    val all by MalachiteApp.graph.library.tracks.collectAsState()
    val some = remember(all) { all.asSequence().distinctBy { it.album }.take(4).toList() }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        val side = (maxWidth - 8.dp * (columns - 1)) / columns / 2
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { some.take(columns).forEach { CoverImage(it, size = side, corner = 8.dp, sizePx = 400) } }
    }
}

/** The end of one song and the beginning of the next over half a minute: how long both are heard. */
@Composable
internal fun FadeExample(seconds: Float) {
    val one = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
    val two = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)
    Canvas(Modifier.fillMaxWidth().padding(bottom = 8.dp).height(48.dp).clip(RoundedCornerShape(10.dp))) {
        val half = size.width * seconds / 30f / 2f
        val mid = size.width / 2f
        drawPath(Path().apply { moveTo(0f, 0f); lineTo(mid - half, 0f); lineTo(mid + half, size.height); lineTo(0f, size.height); close() }, one)
        drawPath(Path().apply { moveTo(size.width, 0f); lineTo(mid + half, 0f); lineTo(mid - half, size.height); lineTo(size.width, size.height); close() }, two)
    }
}
