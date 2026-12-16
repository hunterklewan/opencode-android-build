package ai.opencode.infinite

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager

class InfiniteApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Diagnostics.install(this)
        // minSdk is 26, so notification channels always exist.
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel),
            NotificationManager.IMPORTANCE_LOW,
        )
        channel.description = "Keeps the local OpenCode Infinite engine running."
        channel.setShowBadge(false)
        manager.createNotificationChannel(channel)

        val downloads = NotificationChannel(
            DOWNLOAD_CHANNEL_ID,
            getString(R.string.download_channel),
            NotificationManager.IMPORTANCE_LOW,
        )
        downloads.description = "Progress for files saved from the app."
        downloads.setShowBadge(false)
        manager.createNotificationChannel(downloads)
    }

    companion object {
        const val CHANNEL_ID = "opencode-infinite-engine"
        const val DOWNLOAD_CHANNEL_ID = "opencode-infinite-downloads"
    }
}
