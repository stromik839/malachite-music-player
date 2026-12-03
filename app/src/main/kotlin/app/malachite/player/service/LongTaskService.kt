package app.malachite.player.service

import app.malachite.core.i18n.tr
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.malachite.player.MainActivity
import app.malachite.player.MalachiteApp
import app.malachite.player.R

/**
 * Keeps the app alive (with a progress notification) while healing, importing or exporting,
 * so the work is not killed when the screen turns off or the user switches apps.
 */
class LongTaskService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val title = intent?.getStringExtra(EXTRA_TITLE) ?: tr("Работаю…")
        currentTitle = title
        val n = build(this, title, "", 0, 0)
        val inFront = try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, n,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
            )
            running = true
            true
        } catch (e: Exception) {
            false
        }
        synchronized(lock) {
            if (starts > 0) starts--
            // The work may be over before the service got here (a small ZIP is packed in a blink).
            // A service started for the foreground may only stop once it is there, so it stops
            // itself now; stop() leaves it alone while a start is on its way.
            if (!inFront || (holders.isEmpty() && starts == 0)) stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_ID = 4201
        private const val EXTRA_TITLE = "title"
        @Volatile private var running = false
        @Volatile private var currentTitle = ""
        @Volatile private var lastUpdate = 0L

        private val lock = Any()

        /**
         * Who needs the service now (healing, a transfer, an export…): it is stopped only when the
         * last of them is done – one task ending must not leave another one unprotected.
         */
        private val holders = HashSet<String>()

        /** Starts asked of the system whose onStartCommand has not run yet. */
        private var starts = 0

        fun start(context: Context, title: String, key: String = "task") {
            synchronized(lock) {
                holders += key
                starts++
                try {
                    ContextCompat.startForegroundService(context, Intent(context, LongTaskService::class.java).putExtra(EXTRA_TITLE, title))
                } catch (e: Exception) {
                    // Not allowed from background on new Android versions – the work still runs while the app lives.
                    starts--
                }
            }
        }

        fun progress(context: Context, text: String, done: Int, total: Int) {
            if (!running) return
            val now = System.currentTimeMillis()
            if (now - lastUpdate < 400 && done < total) return
            lastUpdate = now
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            runCatching { nm.notify(NOTIFICATION_ID, build(context, currentTitle, text, done, total)) }
        }

        fun stop(context: Context, key: String = "task") {
            synchronized(lock) {
                holders -= key
                // Not while a start is on its way: a service stopped before it reached the foreground
                // takes the whole app down ("did not then call startForeground()"). It stops itself
                // as soon as it gets there and finds that nobody needs it.
                if (holders.isEmpty() && starts == 0) {
                    runCatching { context.stopService(Intent(context, LongTaskService::class.java)) }
                }
            }
        }

        private fun build(context: Context, title: String, text: String, done: Int, total: Int): Notification {
            val pi = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            return NotificationCompat.Builder(context, MalachiteApp.CHANNEL_TASKS)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setContentIntent(pi)
                .setProgress(total, done, total == 0)
                .build()
        }
    }
}
