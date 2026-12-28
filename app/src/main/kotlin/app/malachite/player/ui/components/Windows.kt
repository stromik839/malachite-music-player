package app.malachite.player.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

/*
 * The app in windows of every size: half of a split screen, a small floating window, a phone on its side, a tablet.
 */

/** A window lower than this (dp) keeps its height for what the page is about: the tabs go to the side, the bars are lower. */
const val LOW_WINDOW = 460

/** The smallest window everything still fits as it is (dp): the width of a small phone, the height of one on its side. */
private const val LEAST_WIDTH = 320f
private const val LEAST_HEIGHT = 280f

/**
 * In a window smaller than the smallest phone (Android lets a floating one be 220 × 220 dp) everything is drawn
 * smaller – letters, buttons, margins – instead of falling out of it: [content] is laid out as in a bigger window,
 * and that is the size [LocalConfiguration] tells it. A dialog or a sheet is a window of its own and asks for it itself.
 */
@Composable
fun InWindow(content: @Composable () -> Unit) {
    val window = LocalConfiguration.current
    val density = LocalDensity.current
    // (0: the system does not tell)
    val k = if (window.screenWidthDp <= 0 || window.screenHeightDp <= 0) 1f
        else minOf(window.screenWidthDp / LEAST_WIDTH, window.screenHeightDp / LEAST_HEIGHT).coerceIn(0.7f, 1f)
    val bigger = remember(window, k) {
        if (k == 1f) window else Configuration(window).apply {
            screenWidthDp = (window.screenWidthDp / k).toInt()
            screenHeightDp = (window.screenHeightDp / k).toInt()
        }
    }
    CompositionLocalProvider(
        LocalConfiguration provides bigger,
        LocalDensity provides if (k == 1f) density else Density(density.density * k, density.fontScale),
        content = content,
    )
}

/**
 * A question over the page. Its words scroll where they do not fit, the title and the buttons always stay in sight;
 * in a low or a narrow window it has smaller margins and takes nearly all of it. [most]: the words take no more height than that.
 */
@Composable
fun AlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    most: Dp = Dp.Unspecified,
) {
    val words: (@Composable () -> Unit)? = if (text == null) null else {
        { Box((if (most == Dp.Unspecified) Modifier else Modifier.heightIn(max = most)).verticalScroll(rememberScrollState())) { text() } }
    }
    val window = LocalConfiguration.current
    if (window.screenHeightDp >= LOW_WINDOW && window.screenWidthDp > LEAST_WIDTH) {
        androidx.compose.material3.AlertDialog(onDismissRequest, confirmButton, modifier, dismissButton, icon, title, words)
        return
    }
    BasicAlertDialog(onDismissRequest, modifier.padding(8.dp), DialogProperties(usePlatformDefaultWidth = false)) {
        InWindow {
            Surface(shape = RoundedCornerShape(22.dp), color = AlertDialogDefaults.containerColor, tonalElevation = AlertDialogDefaults.TonalElevation) {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp)) {
                    if (title != null) Tinted(AlertDialogDefaults.titleContentColor) { ProvideTextStyle(MaterialTheme.typography.titleMedium, title) }
                    if (words != null) Box(Modifier.weight(1f, fill = false).padding(top = 6.dp)) {
                        Tinted(AlertDialogDefaults.textContentColor) { ProvideTextStyle(MaterialTheme.typography.bodyMedium, words) }
                    }
                    FlowRow(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                        dismissButton?.invoke()
                        confirmButton()
                    }
                }
            }
        }
    }
}

@Composable
private fun Tinted(color: Color, content: @Composable () -> Unit) = CompositionLocalProvider(LocalContentColor provides color, content = content)

/** A sheet from below, opened as high as what is in it asks for (in a low window half of it was a line and a half). */
@Composable
fun Sheet(onDismiss: () -> Unit, color: Color = Color.Unspecified, content: @Composable ColumnScope.() -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    if (color == Color.Unspecified) ModalBottomSheet(onDismiss, sheetState = state) { val here = this; InWindow { here.content() } }
    else ModalBottomSheet(onDismiss, sheetState = state, containerColor = color) { val here = this; InWindow { here.content() } }
}
