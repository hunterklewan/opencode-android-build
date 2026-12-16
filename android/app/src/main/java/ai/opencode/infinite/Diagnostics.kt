package ai.opencode.infinite

import android.content.Context
import android.os.Build
import android.os.Process
import android.util.Log
import ai.opencode.infinite.runtime.ServerManager
import java.io.File
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Small, bounded trail of app events plus the last uncaught crash.
 *
 * A sideloaded release has no Play Console and no easy way to reproduce a failed startup, so the
 * Status sheet can copy this text (with the server's recent stdout) into a report. Everything is
 * redacted before it is stored or copied: credentials must never leave the device through a log.
 */
object Diagnostics {
    private const val MAX_EVENTS = 240
    private const val MAX_EVENT_CHARS = 600
    private const val MAX_CRASH_CHARS = 32_000

    private val events = ArrayDeque<String>()
    private val writing = AtomicBoolean(false)

    @Volatile
    private var crashFile: File? = null

    @Volatile
    private var installed = false

    fun install(context: Context) {
        if (installed) return
        synchronized(this) {
            if (installed) return
            crashFile = File(context.filesDir, "diagnostics/last-crash.txt")
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                writeCrash(thread, throwable)
                val fallback = previous
                if (fallback != null) {
                    fallback.uncaughtException(thread, throwable)
                } else {
                    Process.killProcess(Process.myPid())
                }
            }
            installed = true
        }
    }

    fun log(tag: String, message: String) {
        val line = "${Instant.ofEpochMilli(System.currentTimeMillis())} $tag: " +
            LogRedaction.redact(message).replace('\n', ' ').take(MAX_EVENT_CHARS)
        synchronized(events) {
            events.addLast(line)
            while (events.size > MAX_EVENTS) events.removeFirst()
        }
    }

    /** Redacted text suitable for the clipboard. */
    fun snapshot(): String {
        val server = ServerManager.state.value
        val text = buildString {
            appendLine("OpenCode Infinite ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("ABI ${Build.SUPPORTED_ABIS.joinToString(",")}")
            appendLine("Server running=${server.running} starting=${server.starting} port=${server.port} generation=${server.generation}")
            if (!server.error.isNullOrBlank()) appendLine("Server error: ${server.error}")
            appendLine()
            appendLine("--- app events ---")
            synchronized(events) {
                if (events.isEmpty()) appendLine("(none)") else for (line in events) appendLine(line)
            }
            val serverLog = ServerManager.logTail()
            if (serverLog.isNotBlank()) {
                appendLine()
                appendLine("--- server log ---")
                appendLine(serverLog.takeLast(12_000))
            }
            val crash = runCatching { crashFile?.takeIf { it.isFile }?.readText() }.getOrNull()
            if (!crash.isNullOrBlank()) {
                appendLine()
                appendLine("--- last crash ---")
                appendLine(crash.takeLast(8_000))
            }
        }
        return LogRedaction.redact(text, listOf(ServerManager.password()))
    }

    private fun writeCrash(thread: Thread, throwable: Throwable) {
        if (!writing.compareAndSet(false, true)) return
        try {
            val report = buildString {
                appendLine("OpenCode Infinite ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) ${Build.MANUFACTURER} ${Build.MODEL}")
                appendLine("Time ${Instant.now()}")
                appendLine("Thread ${thread.name} (${thread.id})")
                appendLine()
                val stack = java.io.StringWriter()
                throwable.printStackTrace(java.io.PrintWriter(stack))
                append(stack.toString())
                appendLine()
                appendLine("--- app events ---")
                synchronized(events) { for (line in events) appendLine(line) }
            }.take(MAX_CRASH_CHARS)
            val redacted = LogRedaction.redact(report, listOf(ServerManager.password()))
            Log.e("OpenCodeInfinite", redacted)
            crashFile?.let { file ->
                file.parentFile?.mkdirs()
                file.writeText(redacted)
            }
        } catch (_: Throwable) {
            // A crash handler must never crash.
        } finally {
            writing.set(false)
        }
    }
}
