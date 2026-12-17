package app.malachite.player.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import app.malachite.player.R

/**
 * The app's logo inside the app: the headphones on their dark circle as drawn, the notes in the
 * accent colour of the moment (the cover's, the chosen one). The launcher icon cannot change colour
 * by itself, the logo here can.
 */
@Composable
fun AppLogo(size: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size)) {
        Image(painterResource(R.drawable.logo_headphones), null, Modifier.size(size))
        Image(painterResource(R.drawable.logo_notes), null, Modifier.size(size), colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.primary))
    }
}
