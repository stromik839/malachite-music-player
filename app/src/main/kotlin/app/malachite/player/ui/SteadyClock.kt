package app.malachite.player.ui

import android.view.View
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.lifecycle.Lifecycle

/**
 * The clock of everything that moves in the app. A movement is drawn by the time of its frame, so when
 * the phone was busy for a fifth of a second just as it began – a new song brings its cover, its colours
 * and its words all at once – the next frame was already past its end: the cover was simply another one,
 * with nothing in between. This clock never goes on by more than [MOST_NS] from one frame to the next:
 * after such a stop the movement goes on from where it was seen last, and is always seen whole.
 */
class SteadyClock(private val real: MonotonicFrameClock) : MonotonicFrameClock {
    private var seen = 0L
    private var told = 0L

    override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R = real.withFrameNanos { onFrame(tell(it)) }

    /** What the frame of [now] is told its time is: the same for all who ask in one frame. */
    internal fun tell(now: Long): Long {
        if (now != seen) {
            told = if (seen == 0L) now else told + (now - seen).coerceIn(0L, MOST_NS)
            seen = now
            lostMs = (now - told) / 1_000_000L
        }
        return told
    }

    companion object {
        /** Two or three frames of a 90 Hz screen: with thirty frames a second everything still keeps its pace. */
        const val MOST_NS = 34_000_000L

        /**
         * How far the clock of the screen has fallen behind the phone's own: what has to stand alike in
         * parts that appeared at different moments goes by the real time – the frame's plus this.
         */
        @Volatile var lostMs = 0L
            private set

        /** Composes and moves what is in the window of [root] by this clock. */
        @OptIn(ExperimentalComposeUiApi::class)
        fun recomposer(root: View, lifecycle: Lifecycle): Recomposer =
            root.createLifecycleAwareWindowRecomposer(SteadyClock(AndroidUiDispatcher.CurrentThread[MonotonicFrameClock]!!), lifecycle)
    }
}
