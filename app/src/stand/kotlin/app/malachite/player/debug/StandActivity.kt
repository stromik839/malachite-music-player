package app.malachite.player.debug

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat

/**
 * A window of an activity for the stand's app, on a display of the stand's own: dialogs and sheets open only over
 * an activity. For emulators: on a phone in somebody's hands the new window would take the keyboard away from them.
 *
 * order display → "display N"; adb shell am start --display N -n …/.debug.StandActivity; order ui --ez activity true
 */
class StandActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(null)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        now = this
    }

    override fun onDestroy() {
        if (now === this) now = null
        super.onDestroy()
    }

    companion object {
        @Volatile var now: StandActivity? = null
    }
}
