package ai.opencode.infinite.runtime

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import ai.opencode.infinite.Diagnostics
import ai.opencode.infinite.InfiniteApp
import ai.opencode.infinite.LogRedaction
import ai.opencode.infinite.MainActivity
import ai.opencode.infinite.R
import ai.opencode.infinite.engine.NativeEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Keeps the local Infinite engine alive while the app is in the background. Android may reclaim a
 * plain process; a foreground service plus a watchdog keeps chats, rotations and sessions running.
 *
 * All start/stop work is serialised through [engine], so a route change, a watchdog restart and a
 * user retry cannot start two servers or stop a server that another operation just brought up.
 */
class ServerService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val engine = Mutex()
    private val starting = AtomicBoolean(false)
    private val restarting = AtomicBoolean(false)
    private val restartRequested = AtomicBoolean(false)
    private val watching = AtomicBoolean(false)
    private val stopping = AtomicBoolean(false)

    @Volatile
    private var startFailures = 0
    private val routes by lazy {
        RouteWatch(applicationContext) {
            !stopping.get() && !starting.get() && !restarting.get() && ServerManager.isRunning()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIFICATION_ID, notification("Starting the local engine…"))
        scope.launch { routes.run() }
        scope.launch {
            AgentWatch.run(applicationContext) { count ->
                if (!stopping.get() && ServerManager.isRunning()) {
                    updateNotification(if(count>0) "Agent Watchdog · ตรวจสอบ $count งานใน Options" else "Engine running")
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopping.set(true)
                routes.close()
                Diagnostics.log("service", "stop requested")
                startForeground(NOTIFICATION_ID, notification("Stopping the local engine…"))
                // Never block the main thread on a process that may take seconds to exit.
                scope.launch {
                    engine.withLock { ServerManager.stop() }
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelfResult(startId)
                }
                return START_NOT_STICKY
            }
            ACTION_RESTART -> {
                startForeground(NOTIFICATION_ID, notification("Restarting the local engine…"))
                Diagnostics.log("service", "restart requested")
                requestRestart()
                startWatchdog()
                return START_STICKY
            }
        }
        startForeground(NOTIFICATION_ID, notification("Local engine running"))
        startWatchdog()
        scope.launch { startIfNeeded() }
        return START_STICKY
    }

    /** Starts the server only when it is not already running, under the same lock as restarts. */
    private suspend fun startIfNeeded() {
        if (stopping.get()) return
        engine.withLock {
            if (stopping.get()) return@withLock
            if (ServerManager.isRunning()) return@withLock
            if (!starting.compareAndSet(false, true)) return@withLock
            try {
                val state = try {
                    ServerManager.start(this@ServerService)
                } catch (t: Throwable) {
                    Diagnostics.log("service", "start threw: ${t.message ?: t.javaClass.simpleName}")
                    null
                }
                report(state)
            } finally {
                starting.set(false)
            }
        }
    }

    /**
     * Coalesces overlapping restart requests. A route change and a watchdog restart that arrive
     * together produce one stop/start pair, not two competing ones.
     */
    private fun requestRestart() {
        restartRequested.set(true)
        if (!restarting.compareAndSet(false, true)) return
        scope.launch {
            try {
                while (restartRequested.getAndSet(false)) {
                    if (stopping.get()) return@launch
                    engine.withLock {
                        if (stopping.get()) return@withLock
                        starting.set(true)
                        try {
                            ServerManager.stop()
                            val state = try {
                                ServerManager.start(this@ServerService)
                            } catch (t: Throwable) {
                                Diagnostics.log("service", "restart threw: ${t.message ?: t.javaClass.simpleName}")
                                null
                            }
                            report(state)
                        } finally {
                            starting.set(false)
                        }
                    }
                }
            } finally {
                restarting.set(false)
                // A request that arrived between the last getAndSet and this point would otherwise
                // be dropped.
                if (restartRequested.get() && !stopping.get()) requestRestart()
            }
        }
    }

    private fun startWatchdog() {
        if (!watching.compareAndSet(false, true)) return
        scope.launch {
            var backoff = 10_000L
            var unhealthy = 0
            while (isActive) {
                delay(backoff)
                if (stopping.get() || starting.get() || restarting.get()) continue
                val running = ServerManager.isRunning()
                if (running) {
                    if (ServerManager.isResponsive()) {
                        if (startFailures > 0) updateNotification("Engine running")
                        startFailures = 0
                        unhealthy = 0
                        backoff = 10_000L
                        continue
                    }
                    unhealthy++
                    Diagnostics.log("service", "engine alive but unresponsive ($unhealthy/$UNHEALTHY_LIMIT)")
                    if (unhealthy < UNHEALTHY_LIMIT) continue
                } else {
                    unhealthy = 0
                }
                startFailures++
                updateNotification("Restarting the local engine…")
                requestRestart()
                backoff = if (startFailures > 1) minOf(60_000L, backoff * 2) else 10_000L
            }
        }
    }

    private fun report(state: ServerState?) {
        if (state == null) {
            startFailures++
            updateNotification("Engine stopped: see diagnostics")
            return
        }
        if (state.running) {
            startFailures = 0
            updateNotification("Engine running on 127.0.0.1:${state.port}")
        } else {
            startFailures++
            updateNotification("Engine stopped: ${state.error ?: "unknown error"}")
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiping the app away must not kill a running conversation or a rotation.
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        stopping.set(true)
        routes.close()
        scope.cancel()
        // The service owns the child; release it even when the process is going away. Both calls
        // are non-blocking so Service.onDestroy never waits on a process.
        ServerManager.stopDetached()
        thread(name = "oci-engine-children", isDaemon = true) {
            runCatching { NativeEngine.requestOrNull("shutdownChildren") }
        }
        super.onDestroy()
    }

    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, ServerService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, InfiniteApp.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(LogRedaction.redact(text, listOf(ServerManager.password())))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "Stop", stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun updateNotification(text: String) {
        val manager = getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
        }
        manager.notify(NOTIFICATION_ID, notification(text))
    }

    companion object {
        const val ACTION_START = "ai.opencode.infinite.START"
        const val ACTION_STOP = "ai.opencode.infinite.STOP"
        const val ACTION_RESTART = "ai.opencode.infinite.RESTART"
        private const val NOTIFICATION_ID = 41
        private const val UNHEALTHY_LIMIT = 2

        fun start(context: Context) = deliver(context, ACTION_START)

        fun restart(context: Context) = deliver(context, ACTION_RESTART)

        /**
         * The Rust engine can call [restart] from its own worker thread while the app is in the
         * background. Android 12+ may refuse a foreground-service start in that state; log it and
         * fall back to a plain service start rather than throwing across the JNI boundary.
         */
        private fun deliver(context: Context, action: String) {
            val intent = Intent(context, ServerService::class.java).setAction(action)
            try {
                // minSdk is 26, so the foreground-service entry point is always available.
                context.startForegroundService(intent)
            } catch (t: Throwable) {
                Log.w("ServerService", "foreground start refused for $action: ${t.message}")
                runCatching { context.startService(intent) }
            }
        }
    }
}
