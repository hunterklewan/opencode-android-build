package ai.opencode.infinite.runtime

import ai.opencode.infinite.Diagnostics
import ai.opencode.infinite.engine.NativeEngine
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.PowerManager
import android.os.SystemClock
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.util.concurrent.atomic.AtomicBoolean

/** The foreground server owns this watcher. No Activity or chat text is retained. */
internal class RouteWatch(context: Context, private val running: () -> Boolean) {
    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val cpu = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OpenCode:Server").apply {
        setReferenceCounted(false)
    }
    private val changed = Channel<Unit>(Channel.CONFLATED)
    private val closed = AtomicBoolean()
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { changed.trySend(Unit) }
    }
    private fun online(): Boolean {
        val network = cm.activeNetwork ?: return false
        return cm.getNetworkCapabilities(network)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }
    private fun eligible() = !closed.get() && running() && online() &&
        NativeEngine.requestOrNull("getOptions")?.optBoolean("autoRoute") == true &&
        NativeEngine.bool("isRotating") == false && NativeEngine.bool("isRecovering") == false

    suspend fun run() {
        runCatching { cm.registerDefaultNetworkCallback(callback) }
        var failures = 0
        var next = SystemClock.elapsedRealtime() + 60000L
        var renew = 0L
        while (currentCoroutineContext().isActive && !closed.get()) {
            try {
                val now = SystemClock.elapsedRealtime()
                if (now >= renew) {
                    synchronized(cpu) {
                        if (!closed.get()) cpu.acquire(600000L)
                    }
                    renew = now + 300000L
                }
                val networkChanged = withTimeoutOrNull(15000L) { changed.receive() } != null
                if (networkChanged) {
                    delay(4000)
                    next = 0L
                }
                if (SystemClock.elapsedRealtime() < next || !eligible()) continue
                val mode = NativeEngine.string("getMode") ?: continue
                val checked = NativeEngine.requestOrNull("checkIp")
                Diagnostics.log("route", "validated=${checked?.optBoolean("ok")} screenOn=${power.isInteractive} cpuHeld=${cpu.isHeld}")
                if (checked?.optBoolean("ok") == true) {
                    failures = 0
                    next = SystemClock.elapsedRealtime() + 60000L
                    continue
                }
                failures++
                next = SystemClock.elapsedRealtime() + 15000L
                if (failures < 2 || !eligible() || NativeEngine.string("getMode") != mode) continue
                val result = NativeEngine.requestOrNull("autoConnect")
                val ok = result?.optBoolean("ok") == true
                Diagnostics.log("route", "network recovery ok=$ok")
                failures = 0
                next = SystemClock.elapsedRealtime() + if (ok) 60000L else 120000L
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Diagnostics.log("route", "check failed " + e.javaClass.simpleName)
                delay(15000)
            }
        }
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { cm.unregisterNetworkCallback(callback) }
        synchronized(cpu) { if (cpu.isHeld) cpu.release() }
    }
}
