package ai.opencode.infinite.runtime

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.util.Base64
import ai.opencode.infinite.Diagnostics
import ai.opencode.infinite.LogRedaction
import ai.opencode.infinite.engine.NativeEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.net.ServerSocket
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

data class ServerState(
    val starting: Boolean = false,
    val running: Boolean = false,
    val port: Int = 0,
    val error: String? = null,
    val logTail: String = "",
    val generation: Int = 0,
)

/**
 * Owns the real OpenCode Infinite server: the Bun-compiled `opencode` executable from the
 * repository, shipped in the APK's native library directory so Android permits executing it.
 *
 * The server keeps every desktop feature (sessions, providers, tools, configuration, the web UI)
 * and runs entirely inside the app sandbox.
 */
object ServerManager {
    private const val BINARY = "libopencode.so"
    private const val READY_TIMEOUT_MS = 180_000L

    private val _state = MutableStateFlow(ServerState())
    val state: StateFlow<ServerState> = _state.asStateFlow()

    private val lock = Any()

    /** Guards one-time context/password setup; kept apart from [lock] so the UI never waits on a boot. */
    private val initLock = Any()

    @Volatile
    private var process: Process? = null
    private var port: Int = 0

    @Volatile
    private var password: String = ""

    @Volatile
    private var appContext: Context? = null
    private var generation = 0

    @Volatile
    private var activeWorkspace: String? = null

    @Volatile
    private var prepared = false

    private val recentLog = ArrayDeque<String>()

    fun initialize(context: Context) {
        if (appContext != null) return
        synchronized(initLock) {
            if (appContext != null) return
            val ctx = context.applicationContext
            // Cheap on purpose: onCreate runs on the main thread. Engine paths, provider setup and
            // the stale-process sweep touch the filesystem and /proc and happen in start(), which
            // the service runs on a worker thread. This lock is not the server lock, so a long
            // readiness wait on the service thread can never block the activity from appearing.
            val created = readOrCreatePassword(ctx)
            password = created
            appContext = ctx
        }
    }

    /** One-time engine setup, on the service's IO thread, before the first server launch. */
    private fun prepare(ctx: Context) {
        if (prepared) return
        synchronized(lock) {
            if (prepared) return
            initializeEnginePaths(ctx)
            killStaleServer(ctx)
            prepared = true
        }
    }

    /** Hands the Rust engine the same sandbox paths the server process gets, before any engine call. */
    private fun initializeEnginePaths(ctx: Context) {
        try {
            // The engine spawns these two directly; Android's extracted libraries are not always +x.
            for (name in listOf("libopencode.so", "libwireproxy.so", "libtor.so", "libwarpplus.so")) {
                File(ctx.applicationInfo.nativeLibraryDir, name).takeIf { it.isFile }?.setExecutable(true, false)
            }
            NativeEngine.request(
                "init",
                JSONObject()
                    .put("userDataDir", ctx.filesDir.absolutePath)
                    .put("resourcesDir", ctx.applicationInfo.nativeLibraryDir)
                    .put("appPath", ctx.filesDir.absolutePath)
                    .put("stateDir", File(ctx.filesDir, "state").absolutePath)
                    .put("dataDir", File(ctx.filesDir, "data").absolutePath)
                    .put("configDir", File(ctx.filesDir, "config").absolutePath)
                    .put("cacheDir", File(ctx.filesDir, "cache").absolutePath),
            )
            // Install the shipped DeepAI/OmniRoute provider definitions before the server starts,
            // so its first config read already contains them.
            NativeEngine.requestOrNull("providersEnsure")
        } catch (e: Exception) {
            android.util.Log.w("ServerManager", "engine init failed", e)
        }
    }

    fun serverUrl(): String = "http://127.0.0.1:$port"

    /** The port the WebView and bridges should treat as the app's own origin. */
    fun currentPort(): Int = _state.value.port

    /** Token the web UI reads from `?auth_token=` and turns into a Basic Authorization header. */
    fun authToken(): String =
        Base64.encodeToString("opencode:$password".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    fun password(): String = password

    /** True when the app may use the whole shared device storage, not just its sandbox. */
    fun sharedStorageGranted(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }

    /**
     * The folder the server opens, and therefore the project the user sees. Shared storage is used
     * only after the system grant, so the app never pretends to have access it does not have.
     */
    fun workspace(context: Context): File {
        val dir = if (sharedStorageGranted(context)) {
            File(Environment.getExternalStorageDirectory(), "OpenCode/workspace")
        } else {
            File(context.getExternalFilesDir(null) ?: context.filesDir, "workspace")
        }
        dir.mkdirs()
        return dir
    }

    /** The grant changed while the engine runs: restart it so chats open in the new workspace. */
    fun workspaceSwitchPending(context: Context): Boolean {
        // Deliberately lock-free: start() holds the lock for the whole readiness wait, and this is
        // called from onResume. Blocking the main thread there was an ANR waiting to happen.
        if (!_state.value.running) return false
        val active = activeWorkspace ?: return false
        return active != workspace(context).absolutePath
    }

    fun start(context: Context): ServerState {
        initialize(context)
        val ctx = appContext ?: return fail("The app context is not ready.")
        prepare(ctx)
        synchronized(lock) {
            val current = process
            if (current != null && current.isAlive && _state.value.running) return _state.value
            // A child can survive a failed readiness wait or a missed stop. Kill it before opening
            // another port, otherwise two servers race for the workspace and the log.
            if (current != null) stopLocked()
            _state.value = _state.value.copy(starting = true, running = false, error = null)
            val binary = File(ctx.applicationInfo.nativeLibraryDir, BINARY)
            if (!binary.isFile) {
                return fail("The OpenCode Infinite server is missing from this install ($BINARY). Reinstall the APK.")
            }
            binary.setExecutable(true, false)

            // A filesystem or environment failure used to escape `start` while `starting` was
            // still true, leaving the UI on the boot screen and the watchdog probing a server
            // that was never launched. Report it as a normal start failure instead.
            val setup = try {
                val preparedDirs = directories(ctx)
                preparedDirs to buildEnvironment(ctx, preparedDirs)
            } catch (t: Throwable) {
                return fail("Could not prepare the local engine: ${t.message ?: t.javaClass.simpleName}")
            }
            val dirs = setup.first
            val env = setup.second
            if (port == 0) {
                port = try {
                    freePort()
                } catch (t: Throwable) {
                    return fail("Could not reserve a port for the local engine: ${t.message ?: t.javaClass.simpleName}")
                }
            }

            val log = File(dirs.logs, "server.log")
            rotateLog(log)

            val command = listOf(
                binary.absolutePath,
                "serve",
                "--hostname", "127.0.0.1",
                "--port", port.toString(),
            )
            appendLog("starting ${command.joinToString(" ")} (cwd=${dirs.workspace.absolutePath})")
            val builder = ProcessBuilder(command)
                .directory(dirs.workspace)
                .redirectErrorStream(true)
            builder.environment().apply {
                clear()
                putAll(env)
            }
            val child = try {
                builder.start()
            } catch (e: Exception) {
                return fail("Could not start the local engine: ${e.message}")
            }
            process = child
            generation += 1
            streamLogs(child, log)

            val ready = waitUntilReady(child, port)
            if (!ready) {
                val tail = dumpLog()
                stopLocked()
                // A port that another process grabbed will never work on retry. Pick a new one so
                // the watchdog's next attempt can succeed instead of failing forever.
                if (tail.contains("EADDRINUSE", ignoreCase = true) ||
                    tail.contains("address already in use", ignoreCase = true)
                ) {
                    port = 0
                }
                return fail(
                    if (child.isAlive) "The local engine did not answer in time." else "The local engine stopped during startup.",
                    tail,
                )
            }
            _state.value = ServerState(
                starting = false,
                running = true,
                port = port,
                error = null,
                logTail = "",
                generation = generation,
            )
            if (java.io.File(ctx.filesDir, "vision/studio.json").isFile) monitorStudio(child, port)
            activeWorkspace = dirs.workspace.absolutePath
            return _state.value
        }
    }

    fun restart(context: Context): ServerState {
        synchronized(lock) {
            stopLocked()
            return start(context)
        }
    }

    /** Called by the Rust engine after a route change that needs a fresh server environment. */
    fun restartForRoute(context: Context) {
        restart(context)
    }

    fun stop() {
        synchronized(lock) { stopLocked() }
    }

    /** True only when the server process is alive, not merely when a port was allocated. */
    fun isRunning(): Boolean = _state.value.running && process?.isAlive == true

    /** True when the process is alive and its HTTP stack still answers. */
    fun isResponsive(): Boolean {
        val child = process ?: return false
        if (!child.isAlive) return false
        return ServerProbe.responsive(_state.value.port)
    }

    /** Restarts the engine if it died while the foreground service is still alive. */
    fun recoverIfNeeded(context: Context): ServerState {
        synchronized(lock) {
            if (process?.isAlive == true) return _state.value
            if (_state.value.starting) return _state.value
        }
        return start(context)
    }

    /**
     * Watchdog entry point: distinguishes a dead process from a live but unresponsive one, and
     * replaces either. Runs on the service's worker thread; the lock is held for the probe only.
     */
    fun recoverIfUnhealthy(context: Context): ServerState {
        synchronized(lock) {
            val child = process
            if (child == null || !child.isAlive || !_state.value.running) {
                return start(context)
            }
            if (ServerProbe.responsive(_state.value.port)) return _state.value
            Diagnostics.log("server", "process is alive but the HTTP port is not answering; restarting")
            stopLocked()
            return start(context)
        }
    }

    /** Redacted recent server output, for the diagnostics snapshot. */
    fun logTail(): String = dumpLog()

    private fun fail(message: String, tail: String? = null): ServerState {
        val state = ServerState(starting = false, running = false, port = port, error = message, logTail = tail ?: dumpLog(), generation = generation)
        _state.value = state
        appendLog("ERROR: $message")
        Diagnostics.log("server", "start failed: $message")
        return state
    }

    private fun stopLocked() {
        val child = process
        process = null
        activeWorkspace = null
        if (child != null) {
            appendLog("stopping server")
            try {
                child.destroy()
                if (!child.waitFor(4, TimeUnit.SECONDS)) {
                    child.destroyForcibly()
                    child.waitFor(2, TimeUnit.SECONDS)
                }
            } catch (e: InterruptedException) {
                runCatching { child.destroyForcibly() }
                Thread.currentThread().interrupt()
            } catch (_: Exception) {
                runCatching { child.destroyForcibly() }
            }
        }
        _state.value = _state.value.copy(starting = false, running = false)
    }

    /**
     * Signals the server to stop and reaps it on a daemon thread. Safe to call from
     * `Service.onDestroy`: it never blocks the caller, and `destroy()` delivers SIGTERM as soon as
     * the start/stop lock is free.
     */
    fun stopDetached() {
        thread(name = "opencode-server-stop", isDaemon = true) {
            val child = synchronized(lock) {
                val current = process
                process = null
                activeWorkspace = null
                _state.value = _state.value.copy(starting = false, running = false)
                current
            } ?: return@thread
            runCatching { child.destroy() }
            try {
                if (!child.waitFor(2, TimeUnit.SECONDS)) {
                    child.destroyForcibly()
                    child.waitFor(2, TimeUnit.SECONDS)
                }
            } catch (_: Exception) {
                runCatching { child.destroyForcibly() }
            }
        }
    }

    private data class Dirs(
        val home: File,
        val data: File,
        val state: File,
        val config: File,
        val cache: File,
        val tmp: File,
        val logs: File,
        val workspace: File,
    )

    private fun directories(ctx: Context): Dirs {
        val base = ctx.filesDir
        val dirs = Dirs(
            home = File(base, "home"),
            data = File(base, "data"),
            state = File(base, "state"),
            config = File(base, "config"),
            cache = File(base, "cache"),
            tmp = File(ctx.cacheDir, "tmp"),
            logs = File(base, "logs"),
            workspace = workspace(ctx),
        )
        listOf(dirs.home, dirs.data, dirs.state, dirs.config, dirs.cache, dirs.tmp, dirs.logs, dirs.workspace)
            .forEach { it.mkdirs() }
        return dirs
    }

    private fun buildEnvironment(ctx: Context, dirs: Dirs): MutableMap<String, String> {
        // Start from the app's own environment (Android sets ANDROID_ROOT, ANDROID_DATA, etc.)
        // and override only the variables the server owns.
        val env = System.getenv().toMutableMap()
        env["HOME"] = dirs.home.absolutePath
        env["TMPDIR"] = dirs.tmp.absolutePath
        env["TMP"] = dirs.tmp.absolutePath
        env["TEMP"] = dirs.tmp.absolutePath
        env["XDG_DATA_HOME"] = dirs.data.absolutePath
        env["XDG_STATE_HOME"] = dirs.state.absolutePath
        env["XDG_CONFIG_HOME"] = dirs.config.absolutePath
        env["XDG_CACHE_HOME"] = dirs.cache.absolutePath
        env["OPENCODE_PASSWORD"] = password
        env["OPENCODE_USER_DATA"] = ctx.filesDir.absolutePath
        env["OPENCODE_APP_PATH"] = ctx.filesDir.absolutePath
        env["OPENCODE_RESOURCES_PATH"] = ctx.applicationInfo.nativeLibraryDir
        env["OPENCODE_NATIVE_DIR"] = ctx.applicationInfo.nativeLibraryDir
        env["PATH"] = "/system/bin:/system/xbin:/product/bin:/vendor/bin"
        env["SHELL"] = "/system/bin/sh"
        env["TERM"] = "xterm-256color"
        env["LANG"] = "en_US.UTF-8"
        env["TZ"] = java.util.TimeZone.getDefault().id
        env["OPENCODE_CLIENT"] = "desktop"
        env["OPENCODE_DISABLE_AUTOUPDATE"] = "1"
        File(ctx.applicationInfo.nativeLibraryDir, "librg.so").takeIf { it.isFile }?.let {
            it.setExecutable(true, false)
            env["OPENCODE_RG"] = it.absolutePath
        }

        // The engine's service environment carries the local proxy gate, Auto JB instructions and
        // the switches the desktop sides add. It is the same call the desktop shells make.
        val engineEnv = NativeEngine.requestOrNull("serviceEnv")
        engineEnv?.keys()?.forEach { key ->
            if (key != "OPENCODE_NATIVE_DIR") {
                val value = engineEnv.opt(key)
                if (value != null && value != JSONObject.NULL) env[key] = value.toString()
            }
        }
        PythonRuntime.configure(ctx, env)
        ToolRuntime.configure(ctx, env)
        runCatching {
            val dir = DeviceAccess.prepare(ctx)
            env["PATH"] = "$dir:${env["PATH"]}"
            env["RISH_APPLICATION_ID"] = ctx.packageName
        }.onFailure { ai.opencode.infinite.Diagnostics.log("access", "rish setup failed: ${it.message}") }
        TerminalTools.configure(ctx, env)
        ai.opencode.infinite.ui.Vision.configure(ctx, env)
        ai.opencode.infinite.ui.LiveBrowser.configure(ctx, env)
        return env
    }

    private fun freePort(): Int {
        ServerSocket(0, 8, java.net.InetAddress.getByName("127.0.0.1")).use { return it.localPort }
    }

    private fun waitUntilReady(child: Process, port: Int): Boolean {
        val deadline = System.currentTimeMillis() + READY_TIMEOUT_MS
        var attempts = 0
        while (System.currentTimeMillis() < deadline) {
            if (!child.isAlive) return false
            if (ServerProbe.ready(port)) return true
            attempts++
            // Poll quickly while the server is booting, then back off so a slow start does not
            // spend the whole timeout hammering a socket that is not listening yet.
            val wait = when {
                attempts < 20 -> 150L
                attempts < 60 -> 500L
                else -> 1_000L
            }
            try {
                Thread.sleep(wait)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
        }
        return false
    }

    private fun streamLogs(child: Process, log: File) {
        thread(name = "opencode-server-log", isDaemon = true) {
            var sink: RandomAccessFile? = null
            try {
                // One open handle for the life of the process. The previous version opened, seeked
                // and closed the file for every line the server printed.
                val file = RandomAccessFile(log, "rw").apply { seek(length()) }
                sink = file
                child.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { raw ->
                        val line = LogRedaction.redact(raw, listOf(password))
                        appendLog(line)
                        try {
                            file.seek(file.length())
                            file.write((line + "\n").toByteArray())
                            if (file.length() > MAX_LOG_BYTES) trimLog(file, KEEP_LOG_BYTES)
                        } catch (_: Exception) {
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                try {
                    sink?.close()
                } catch (_: Exception) {
                }
            }
        }
    }

    /** Keeps the newest [keep] bytes of an open log. */
    private fun trimLog(file: RandomAccessFile, keep: Long) {
        val length = file.length()
        if (length <= keep) return
        val tail = ByteArray(keep.toInt())
        file.seek(length - keep)
        file.readFully(tail)
        file.setLength(0)
        file.seek(0)
        file.write(tail)
    }

    private fun appendLog(line: String) {
        val redacted = LogRedaction.redact(LogRedaction.stripAnsi(line), listOf(password))
        synchronized(recentLog) {
            recentLog.addLast(redacted)
            while (recentLog.size > 400) recentLog.removeFirst()
        }
        Diagnostics.log("server", redacted)
    }

    private fun dumpLog(): String = synchronized(recentLog) { recentLog.joinToString("\n").takeLast(6_000) }

    private fun rotateLog(log: File) {
        if (!log.isFile || log.length() <= MAX_LOG_BYTES) return
        try {
            RandomAccessFile(log, "rw").use { trimLog(it, KEEP_LOG_BYTES) }
        } catch (_: Exception) {
        }
    }

    private fun readOrCreatePassword(ctx: Context): String {
        val file = File(ctx.filesDir, "server-password")
        if (file.isFile) {
            val value = file.readText().trim()
            if (value.isNotEmpty()) return value
        }
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        val value = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        file.writeText(value)
        return value
    }

    /**
     * A previous app process may have left the Bun sidecar running. Find it by the command line of
     * our own compiled server (`libopencode.so`) in `/proc` and stop only that process. Runs on the
     * service's worker thread: scanning every process costs milliseconds, not microseconds.
     */
    private fun killStaleServer(ctx: Context) {
        val nativeDir = ctx.applicationInfo.nativeLibraryDir.trimEnd('/')
        val entries = File("/proc").listFiles() ?: return
        for (entry in entries) {
            val pid = entry.name.toIntOrNull() ?: continue
            if (pid == android.os.Process.myPid()) continue
            val cmdline = try {
                File(entry, "cmdline").readText()
            } catch (_: Exception) {
                continue
            }
            // Match the absolute path of this install, not merely the library name: an unrelated
            // process that happens to have "libopencode.so" in its arguments is not ours to kill.
            if (!cmdline.contains("$nativeDir/libopencode.so")) continue
            try {
                android.os.Process.killProcess(pid)
                Diagnostics.log("server", "killed stale server pid=$pid")
            } catch (_: Exception) {
            }
        }
    }

    private const val MAX_LOG_BYTES = 2_000_000L
    private const val KEEP_LOG_BYTES = 500_000L
}
