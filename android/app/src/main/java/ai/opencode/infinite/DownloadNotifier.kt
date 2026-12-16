package ai.opencode.infinite

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.Formatter
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.util.concurrent.ConcurrentHashMap

/**
 * Progress and completion notifications for large downloads.
 *
 * A session export can take long enough that the page gives no feedback while the bridge is
 * copying chunks. Small files keep the existing toast; anything at or above [MIN_BYTES] gets a
 * low-importance notification with a real percentage. If notifications are denied the class is a
 * no-op, so the download path never depends on the permission.
 */
class DownloadNotifier(context: Context) {
    private val app = context.applicationContext
    private val manager = app.getSystemService(android.app.NotificationManager::class.java)
    private val lastUpdate = ConcurrentHashMap<String, Long>()
    private val active = ConcurrentHashMap.newKeySet<String>()

    fun start(id: String, name: String, total: Long) {
        if (!enabled()) return
        active.add(id)
        lastUpdate[id] = 0L
        notify(
            id,
            builder(name)
                .setContentText("Downloading…")
                .setProgress(100, 0, total <= 0)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build(),
        )
    }

    fun progress(id: String, name: String, bytes: Long, total: Long) {
        if (!active.contains(id)) return
        val now = System.currentTimeMillis()
        if (now - (lastUpdate[id] ?: 0L) < UPDATE_MS) return
        if (!enabled()) {
            cancel(id)
            return
        }
        lastUpdate[id] = now
        val percent = DownloadRules.percent(bytes, total)
        val text = if (total > 0) {
            "$percent% · ${Formatter.formatFileSize(app, bytes)} of ${Formatter.formatFileSize(app, total)}"
        } else {
            "${Formatter.formatFileSize(app, bytes)} downloaded"
        }
        notify(
            id,
            builder(name)
                .setContentText(text)
                .setProgress(100, percent, total <= 0)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build(),
        )
    }

    fun finish(id: String, name: String, message: String) {
        val tracked = active.remove(id)
        lastUpdate.remove(id)
        // A burst of progress updates is rate-limited by the system, and the completion update can
        // be dropped just like any other. Remove the ongoing notification first so a dropped update
        // cannot leave "Downloading… 100%" in the shade after the file was saved.
        runCatching { manager.cancel(id, NOTIFICATION_ID) }
        if (!tracked || !enabled()) return
        notify(
            id,
            builder(name)
                .setContentText(message)
                .setProgress(0, 0, false)
                .setOngoing(false)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .build(),
        )
    }

    fun cancel(id: String) {
        active.remove(id)
        lastUpdate.remove(id)
        runCatching { manager.cancel(id, NOTIFICATION_ID) }
    }

    private fun builder(name: String): NotificationCompat.Builder =
        NotificationCompat.Builder(app, InfiniteApp.DOWNLOAD_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(name)
            .setContentIntent(open())
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)

    private fun notify(id: String, notification: Notification) {
        runCatching { manager.notify(id, NOTIFICATION_ID, notification) }
            .onFailure { active.remove(id) }
    }

    private fun open(): PendingIntent = PendingIntent.getActivity(
        app,
        0,
        Intent(app, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun enabled(): Boolean {
        if (!NotificationManagerCompat.from(app).areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return true
    }

    companion object {
        /** Files below this size are faster to save than a progress notification is to draw. */
        const val MIN_BYTES = 2L * 1024 * 1024
        private const val NOTIFICATION_ID = 42
        private const val UPDATE_MS = 250L
    }
}
