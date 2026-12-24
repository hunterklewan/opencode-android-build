package ai.opencode.infinite.engine

import android.util.Base64
import ai.opencode.infinite.Diagnostics
import ai.opencode.infinite.WebRoutes
import ai.opencode.infinite.runtime.ServerManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

enum class Sheet { None, Status, Settings, Agents, Providers }

data class RouteRow(
    val id: String,
    val label: String,
    val detail: String,
    val ready: Boolean,
    val advanced: Boolean,
)

data class InfiniteUi(
    val booted: Boolean = false,
    val mode: String = "NONE",
    val selected: String = "NONE",
    val busy: Boolean = false,
    val statusOk: Boolean? = null,
    val statusMessage: String = "",
    val currentIp: String = "",
    val autoRotate: Boolean = true,
    val autoRoute: Boolean = false,
    val showAllModes: Boolean = false,
    val verboseStatus: Boolean = false,
    val rotationAttempt: Long = 0,
    val rotationBudget: Long = 0,
    val rotateForever: Boolean = false,
    val options: JSONObject = JSONObject(),
    val tokenStats: JSONObject? = null,
    val agentsMd: JSONObject? = null,
    val providers: JSONObject? = null,
    val routes: List<RouteRow> = emptyList(),
    val sheet: Sheet = Sheet.None,
    val error: String? = null,
    val history: List<String> = emptyList(),
    /** "settings" or "providers" while a save is in flight. */
    val saving: String? = null,
    /** "settings" or "providers" after the engine accepted the save; cleared by the sheet. */
    val saved: String? = null,
    val settingsSaveRevision: Int = 0,
    /** A save failure that belongs inside the sheet, not only in the banner behind it. */
    val saveError: String? = null,
    /** Absolute URL the WebView must open; cleared by the activity once it navigates there. */
    val openSession: String? = null,
    /** Counts successful manual IP changes; the activity reloads the page once per change. */
    val rotation: Int = 0,
)

/**
 * Drives the same `infinite-core` engine the Rune and Electron shells use. Every action maps to a
 * command the desktop shells call; Kotlin only sequences them and holds presentation state.
 */
class InfiniteController(private val display: android.content.SharedPreferences) {
    private val io = Executors.newSingleThreadExecutor { Thread(it, "infinite-engine") }
    private val _state = MutableStateFlow(InfiniteUi(
        verboseStatus = display.getBoolean("verboseStatus", false),
        showAllModes = display.getBoolean("showAllModes", false),
    ))
    val state: StateFlow<InfiniteUi> = _state.asStateFlow()

    @Volatile
    private var booted = false

    private val booting = AtomicBoolean(false)

    @Volatile
    private var watchStarted = false

    @Volatile
    private var watchStarting = false

    private val checkingStatus = AtomicBoolean(false)

    private val pollingTokens = AtomicBoolean(false)

    /** Long UI actions currently queued or running; the bar stays busy until all of them finish. */
    private val operations = AtomicInteger()

    @Volatile
    private var engineRotating = false

    @Volatile
    private var closed = false

    @Volatile
    private var serverUrl: String? = null

    @Volatile
    private var serverPassword: String? = null


    fun attachServer(url: String, password: String) {
        serverUrl = url
        serverPassword = password
        // The engine probes sessions and reads limits through the sidecar; it needs the credentials
        // before any rotation or recovery runs, not only once the background watch starts.
        submit {
            try {
                NativeEngine.request("setSidecar", JSONObject().put("url", url).put("password", password))
            } catch (_: Exception) {
            }
        }
        // Start once the credentials are known, even when boot() is still running on the worker.
        startWatch()
    }

    fun boot() {
        if (booted) return
        if (!booting.compareAndSet(false, true)) return
        submit {
            try {
                val mode = NativeEngine.string("getMode") ?: "NONE"
                publish {
                    it.copy(mode = mode, selected = mode)
                }
                if (serverUrl != null) startWatch()
                NativeEngine.requestOrNull("prepareMode")
                val opts = NativeEngine.requestOrNull("getOptions") ?: JSONObject()
                val autoRoute = opts.optBoolean("autoRoute")
                var autoOn = opts.optBoolean("auto", true)
                // Older builds let a Direct choice save auto=true with no route behind it: the bar
                // then showed a green Auto-rotate that the watch could never honour. Turn the flag
                // off honestly; tapping Auto-rotate/AUTO brings the route back.
                if (mode == "NONE" && !autoRoute && autoOn) {
                    NativeEngine.requestOrNull("saveOptions", JSONObject().put("auto", false))
                    autoOn = false
                }
                val checked = NativeEngine.requestOrNull("checkIp")
                val stats = NativeEngine.requestOrNull("tokenStats")
                val agents = NativeEngine.requestOrNull("agentsMdState")
                // The desktop shells install the shipped DeepAI/OmniRoute provider definitions on
                // startup; without this the web UI has no entries to configure.
                NativeEngine.requestOrNull("providersEnsure")
                val providers = NativeEngine.requestOrNull("providersStatus")
                val routes = routeRows(NativeEngine.requestOrNull("routesDiagnostics"))
                val ok = checked?.optBoolean("ok")
                val ip = ipOf(checked).orEmpty()
                val message = checked?.optString("message").orEmpty()
                booted = true
                publish {
                    it.copy(
                        booted = true,
                        mode = mode,
                        selected = if (autoRoute && mode != "NONE") "AUTO" else mode,
                        autoRoute = autoRoute,
                        autoRotate = autoOn,
                        rotationBudget = opts.optLong("attempts", 20),
                        rotateForever = opts.optBoolean("rotateForever"),
                        options = opts,
                        statusOk = ok,
                        currentIp = ip,
                        statusMessage = message,
                        tokenStats = stats,
                        agentsMd = agents,
                        providers = providers,
                        routes = routes,
                    )
                }
                // attachServer may have run before booted was set; startWatch is idempotent.
                startWatch()
            } catch (e: Exception) {
                // Leave `booted` false so the periodic tick can try again instead of the UI staying
                // half-initialised for the rest of the session.
                publish { it.copy(booted = false, error = e.message ?: "The engine did not start") }
            } finally {
                booting.set(false)
            }
        }
    }

    fun refreshTokenStats() {
        if (!pollingTokens.compareAndSet(false, true)) return
        val queued = submit {
            try {
                val stats = NativeEngine.requestOrNull("tokenStats") ?: return@submit
                publish { it.copy(tokenStats = stats) }
            } finally {
                pollingTokens.set(false)
            }
        }
        // A rejected submit never runs the finally block; release the guard here or the poll
        // would stay disabled for the life of the controller.
        if (!queued) pollingTokens.set(false)
    }

    fun refreshStatus() {
        if (!checkingStatus.compareAndSet(false, true)) return
        val queued = submit {
            try {
                val checked = NativeEngine.requestOrNull("checkIp")
                val actualMode = NativeEngine.string("getMode")
                val auto = NativeEngine.requestOrNull("getOptions")?.optBoolean("autoRoute")
                publish {
                    if (checked == null) {
                        // A check that did not run is not a connection. Never leave the previous
                        // green dot in place when the engine could not answer.
                        it.copy(statusOk = false, statusMessage = "Status check failed")
                    } else {
                        it.copy(
                            mode = actualMode ?: it.mode,
                            autoRoute = auto ?: it.autoRoute,
                            selected = if (auto == true && (actualMode ?: it.mode) != "NONE") "AUTO" else actualMode ?: it.selected,
                            statusOk = checked.optBoolean("ok"),
                            // An empty IP means the connection is gone; keeping the last address
                            // made the bar claim an exit node that was no longer in use.
                            currentIp = ipOf(checked).orEmpty(),
                            statusMessage = checked.optString("message"),
                        )
                    }
                }
            } finally {
                checkingStatus.set(false)
            }
        }
        if (!queued) checkingStatus.set(false)
    }

    fun selectMode(choice: String) {
        // None cuts in even while another action runs, exactly like the desktop bar. The queued
        // action keeps `busy` true until both finish, so a third command cannot slip between them.
        val before = _state.value
        if (before.busy && choice != "NONE") return
        beginOp()
        publish {
            it.copy(
                selected = choice,
                statusMessage = "Switching connection (${modeLabel(choice)})…",
            )
        }
        submit {
            try {
                val result = when (choice) {
                    "NONE" -> NativeEngine.requestOrNull("cutToNone")
                    "AUTO" -> NativeEngine.requestOrNull("autoConnect")
                    else -> NativeEngine.requestOrNull("switchMode", JSONObject().put("mode", choice))
                }
                val ok = result?.optBoolean("ok") ?: false
                if (ok && choice != "AUTO" && choice != "NONE") {
                    NativeEngine.requestOrNull("setAutoRoute", JSONObject().put("on", false))
                }
                if (ok && choice == "NONE") {
                    // Direct has no IP to rotate. Persist auto=false so the bar never keeps a
                    // green Auto-rotate dot that the watch cannot honour after a None tap.
                    NativeEngine.requestOrNull("saveOptions", JSONObject().put("auto", false))
                }
                val checked = NativeEngine.requestOrNull("checkIp")
                val actual = result?.optString("mode").takeUnless { m -> m.isNullOrEmpty() }
                publish {
                    it.copy(
                        mode = actual ?: (if (ok) choice else before.mode),
                        selected = when {
                            !ok -> before.selected
                            choice == "AUTO" -> "AUTO"
                            else -> actual ?: choice
                        },
                        autoRoute = when {
                            !ok -> before.autoRoute
                            choice == "AUTO" -> true
                            else -> false
                        },
                        autoRotate = if (ok && choice == "NONE") false else it.autoRotate,
                        statusOk = checked?.optBoolean("ok") ?: false,
                        currentIp = ipOf(checked) ?: it.currentIp,
                        statusMessage = result?.optString("message").takeUnless { m -> m.isNullOrEmpty() }
                            ?: checked?.optString("message").orEmpty(),
                        options = freshOptions(it.options),
                    )
                }
            } catch (e: Exception) {
                publish { it.copy(selected = before.selected, error = e.message) }
            } finally {
                endOp()
            }
        }
    }

    fun changeIp() {
        if (_state.value.busy) return
        beginOp()
        publish { it.copy(rotationAttempt = 1, statusMessage = "Changing IP…") }
        submit {
            try {
                val result = NativeEngine.requestOrNull("newIp")
                val checked = NativeEngine.requestOrNull("checkIp")
                val ok = checked?.optBoolean("ok") == true
                publish {
                    it.copy(
                        rotationAttempt = result?.optLong("tries") ?: it.rotationAttempt,
                        statusOk = checked?.optBoolean("ok") ?: false,
                        currentIp = ipOf(checked) ?: it.currentIp,
                        statusMessage = result?.optString("message").takeUnless { m -> m.isNullOrEmpty() }
                            ?: checked?.optString("message").orEmpty(),
                        // A manual rotation drops that in-memory state even when the key was already
                        // cleared, which is what left the chat untypable after Change IP. Reload when
                        // the engine reports it rotated even if the follow-up connectivity probe is
                        // inconclusive (just changed the exit IP -> the new one may still be warming up).
                        rotation = if (ok || result?.optBoolean("ok") == true) it.rotation + 1 else it.rotation,
                    )
                }
            } catch (e: Exception) {
                publish { it.copy(error = e.message) }
            } finally {
                endOp()
            }
        }
    }


    fun newSession() {
        if (_state.value.busy) return
        val base = serverUrl
        if (base == null) {
            publish { it.copy(error = "The local server is still starting. Try again in a moment.") }
            return
        }
        val password = serverPassword ?: ""
        beginOp()
        publish { it.copy(statusMessage = "Creating a session…") }
        submit {
            var connection: HttpURLConnection? = null
            try {
                connection = URL("$base/api/session").openConnection() as HttpURLConnection
                connection.requestMethod = "POST"
                connection.connectTimeout = 10_000
                connection.readTimeout = 30_000
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setRequestProperty("Accept", "application/json")
                connection.setRequestProperty(
                    "Authorization",
                    "Basic " + Base64.encodeToString("opencode:$password".toByteArray(), Base64.NO_WRAP),
                )
                connection.outputStream.use { it.write("{}".toByteArray()) }
                val code = connection.responseCode
                val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) error("HTTP $code: ${body.take(300)}")
                val id = JSONObject(body).getJSONObject("data").getString("id")
                // A full page navigation drops the in-memory credential, so carry the same token
                // the initial load used; the entry point turns it back into an Authorization header.
                val url = WebRoutes.sessionUrl(base, id, ServerManager.authToken())
                publish {
                    it.copy(
                        statusMessage = "",
                        openSession = url,
                    )
                }
            } catch (e: Exception) {
                publish { it.copy(error = "Could not create a session: ${e.message}") }
            } finally {
                connection?.disconnect()
                endOp()
            }
        }
    }

    fun consumeOpenSession() {
        publish { it.copy(openSession = null) }
    }

    fun fixConnection() {
        if (_state.value.busy) return
        beginOp()
        publish { it.copy(statusMessage = "Finding a working route…") }
        submit {
            try {
                NativeEngine.requestOrNull("prepareMode")
                val result = NativeEngine.requestOrNull("autoConnect")
                val checked = NativeEngine.requestOrNull("checkIp")
                val opts = NativeEngine.requestOrNull("getOptions") ?: JSONObject()
                val autoRoute = opts.optBoolean("autoRoute")
                publish {
                    val mode = result?.optString("mode")?.takeUnless { m -> m.isNullOrEmpty() } ?: it.mode
                    it.copy(
                        mode = mode,
                        autoRoute = autoRoute,
                        selected = if (autoRoute && mode != "NONE") "AUTO" else mode,
                        autoRotate = opts.optBoolean("auto", it.autoRotate),
                        options = opts,
                        statusOk = checked?.optBoolean("ok") ?: false,
                        currentIp = ipOf(checked) ?: it.currentIp,
                        statusMessage = checked?.optString("message").orEmpty(),
                    )
                }
            } catch (e: Exception) {
                publish { it.copy(error = e.message) }
            } finally {
                endOp()
            }
        }
    }

    fun toggleAutoRotate() {
        val before = _state.value.autoRotate
        val modeNone = _state.value.mode == "NONE"
        if (before && modeNone) {
            // Auto-rotate is already on but there is no route to rotate: a tap means "connect
            // one", not "turn me off" — the status line promises a reconnect on this tap.
            if (_state.value.busy) return
            publish { it.copy(statusMessage = "Connecting a rotating route…") }
            selectMode("AUTO")
            return
        }
        val next = !before
        val needsRoute = next && modeNone
        publish { it.copy(autoRotate = next) }
        submit {
            val options = JSONObject().put("auto", next)
            if (saveOptions(options) == null) {
                publish { it.copy(autoRotate = before, error = "The engine did not save the auto-rotate setting.") }
            } else if (needsRoute) {
                // Turning auto-rotate on while Direct must reconnect: a green dot with no route
                // is exactly the state that made users think rotation was running when it was not.
                selectMode("AUTO")
            }
        }
    }

    fun toggleShowAllModes() {
        publish { it.copy(showAllModes = !it.showAllModes) }
        display.edit().putBoolean("showAllModes", _state.value.showAllModes).apply()
    }

    fun toggleVerboseStatus() {
        publish { it.copy(verboseStatus = !it.verboseStatus) }
        display.edit().putBoolean("verboseStatus", _state.value.verboseStatus).apply()
    }

    /**
     * Saves the retry policy immediately when a mode chip is tapped. Keeping these two flags out
     * of the sheet's local state makes the choice stick even if another field is edited later or
     * the Save button is tapped after a recomposition.
     */
    fun setRotationMode(rotateForever: Boolean, retryRounds: Boolean) {
        val before = _state.value
        val update = JSONObject()
            .put("rotateForever", rotateForever)
            .put("retryRounds", retryRounds)
        submit {
            val saved = saveOptions(update)
            if (saved == null) {
                publish {
                    it.copy(
                        rotateForever = before.rotateForever,
                        options = before.options,
                        saveError = "The engine did not save the rotation mode.",
                    )
                }
            } else if (!saved.optBoolean("rotateForever") && rotateForever) {
                // The engine also enforces mutual exclusivity; if it still reports off, surface
                // the real state instead of leaving a chip highlighted that is not active.
                publish { it.copy(saveError = "Rotate forever was not accepted by the engine.") }
            }
        }
    }

    fun saveSettings(update: JSONObject) {
        if (_state.value.saving != null) return
        val before = _state.value
        publish { it.copy(saving = "settings", saved = null, saveError = null) }
        submit {
            val saved = saveOptions(update)
            if (saved != null) {
                publish { it.copy(saving = null, saved = "settings", saveError = null, settingsSaveRevision = it.settingsSaveRevision + 1) }
            } else {
                // The sheet edits are local, but the bar reflects controller state. Put it back so
                // the app does not claim a rotation setting that the engine never accepted.
                publish {
                    it.copy(
                        saving = null,
                        saved = null,
                        saveError = "The engine did not save the settings.",
                        options = before.options,
                        autoRotate = before.autoRotate,
                        rotateForever = before.rotateForever,
                        rotationBudget = before.rotationBudget,
                    )
                }
            }
        }
    }

    /** Dismisses the transient "Saved" label once the sheet has shown it. */
    fun clearSaved(marker: String) {
        publish { if (it.saved == marker) it.copy(saved = null) else it }
    }

    fun saveWarpEngine(value: String) {
        saveSettings(JSONObject().put("warpEngine", value))
    }

    fun saveProviders(deepaiKey: String, omnirouteUrl: String, omnirouteKey: String) {
        if (_state.value.saving != null) return
        val before = _state.value.providers
        publish { it.copy(saving = "providers", saved = null, saveError = null) }
        submit {
            try {
                val result = NativeEngine.requestOrNull(
                    "providersSave",
                    JSONObject()
                        .put("deepaiKey", deepaiKey)
                        .put("omnirouteUrl", omnirouteUrl)
                        .put("omnirouteKey", omnirouteKey)
                        .put("refreshOmni", true),
                )
                val providers = NativeEngine.requestOrNull("providersStatus")
                val ok = result?.optBoolean("ok") == true
                val message = result?.optString("message").orEmpty()
                publish {
                    it.copy(
                        saving = null,
                        saved = if (ok) "providers" else null,
                        saveError = if (ok) null else message.ifBlank { "The engine did not save the providers." },
                        providers = providers ?: if (ok) it.providers else before,
                        statusMessage = message.takeUnless { m -> m.isEmpty() } ?: it.statusMessage,
                    )
                }
            } catch (e: Exception) {
                publish {
                    it.copy(
                        saving = null,
                        saved = null,
                        saveError = e.message ?: "The engine did not save the providers.",
                        providers = before,
                    )
                }
            }
        }
    }

    fun openDeepAiLogin() {
        submit {
            try {
                NativeEngine.request("deepaiLogin")
            } catch (e: Exception) {
                publish { it.copy(error = e.message) }
            }
        }
    }

    fun onDeepAiResult(json: String) {
        val result = try {
            JSONObject(json)
        } catch (_: Exception) {
            return
        }
        submit {
            val providers = NativeEngine.requestOrNull("providersStatus")
            publish {
                it.copy(
                    providers = providers,
                    error = if (result.optBoolean("ok")) null else result.optString("message"),
                    statusMessage = result.optString("message").takeUnless { m -> m.isEmpty() } ?: it.statusMessage,
                )
            }
        }
    }

    fun openSheet(sheet: Sheet) {
        publish { it.copy(sheet = sheet, saved = null, saveError = null) }
        if (sheet == Sheet.Status) refreshRoutes()
        if (sheet == Sheet.Providers) refreshProviders()
    }

    fun closeSheet() {
        publish { it.copy(sheet = Sheet.None) }
    }

    fun refreshRoutes() {
        submit {
            val rows = routeRows(NativeEngine.requestOrNull("routesDiagnostics"))
            publish { it.copy(routes = rows) }
        }
    }

    fun refreshProviders() {
        submit {
            val providers = NativeEngine.requestOrNull("providersStatus") ?: return@submit
            publish { it.copy(providers = providers) }
        }
    }

    fun ensureProviders() {
        submit {
            val providers = NativeEngine.requestOrNull("providersEnsure") ?: return@submit
            publish { it.copy(providers = providers) }
        }
    }

    fun setAgentsEnabled(enabled: Boolean) {
        submit {
            val state = NativeEngine.requestOrNull("agentsMdSetEnabled", JSONObject().put("enabled", enabled))
                ?: return@submit
            publish { it.copy(agentsMd = state) }
        }
    }

    fun setAgentsContent(content: String) {
        submit {
            val state = NativeEngine.requestOrNull("agentsMdSetContent", JSONObject().put("content", content))
                ?: return@submit
            publish { it.copy(agentsMd = state) }
        }
    }

    fun resetAgentsContent() {
        submit {
            val state = NativeEngine.requestOrNull("agentsMdReset") ?: return@submit
            publish { it.copy(agentsMd = state) }
        }
    }

    fun selectAgentsPreset(id: String) {
        submit {
            val state = NativeEngine.requestOrNull("agentsMdSelectPreset", JSONObject().put("id", id))
                ?: return@submit
            publish { it.copy(agentsMd = state) }
        }
    }

    fun saveAgentsPreset(name: String, content: String) {
        submit {
            val state = NativeEngine.requestOrNull(
                "agentsMdSavePreset",
                JSONObject().put("name", name).put("content", content),
            ) ?: return@submit
            publish { it.copy(agentsMd = state) }
        }
    }

    fun deleteAgentsPreset(id: String) {
        submit {
            val state = NativeEngine.requestOrNull("agentsMdDeletePreset", JSONObject().put("id", id))
                ?: return@submit
            publish { it.copy(agentsMd = state) }
        }
    }

    fun clearError() {
        publish { it.copy(error = null) }
    }

    /** Releases the worker thread when the activity is finishing for good. */
    fun shutdown() {
        closed = true
        io.shutdownNow()
    }

    fun onStatus(status: EngineStatus) {
        val stage = when {
            status.message.contains("trying again in 3 minutes") ||
                status.message.contains("กำลังลองใหม่ใน") -> "retry scheduled"
            status.message.startsWith("ลองใหม่ครบ") -> "retry exhausted"
            status.message.contains("changing the IP") -> "rotation started"
            status.message.startsWith("รอบ ") -> status.message
            status.rotating -> null
            else -> "idle"
        }
        if (stage != null) Diagnostics.log("watch", "$stage recovering=${status.recovering} attempt=${status.attempt}")
        engineRotating = status.rotating || status.recovering == true
        publish {
            it.copy(
                busy = engineRotating || operations.get() > 0,
                statusMessage = status.message.takeUnless { m -> m.isEmpty() } ?: it.statusMessage,
                currentIp = if (status.message.contains("เชื่อมต่อเครือข่ายไม่ได้")) "" else status.ip?.takeUnless { ip -> ip.isEmpty() } ?: it.currentIp,
                rotationAttempt = status.attempt ?: it.rotationAttempt,
                rotationBudget = status.budget ?: it.rotationBudget,
                // Only a progress event describes the mode of the rotation it is reporting. An idle
                // status carries `forever: false`, and OR-ing it in made the flag sticky for the
                // rest of the process after one forever rotation.
                rotateForever = if (status.rotating) status.forever else it.rotateForever,
            )
        }
    }

    private fun startWatch() {
        if (watchStarted || watchStarting) return
        val url = serverUrl ?: return
        val password = serverPassword ?: ""
        watchStarting = true
        val queued = submit {
            try {
                NativeEngine.request(
                    "startWatch",
                    JSONObject().put("url", url).put("password", password),
                )
                // Only latch after the engine accepted it, so a failed start is retried on the
                // next attach instead of leaving auto-rotate silently dead for the session.
                watchStarted = true
            } catch (e: Exception) {
                publish { it.copy(error = e.message) }
            } finally {
                watchStarting = false
            }
        }
        if (!queued) watchStarting = false
    }

    /** Saves engine options and publishes them. Returns the engine's copy, or null on failure. */
    private fun saveOptions(update: JSONObject): JSONObject? {
        val saved = try {
            persistOptions(
                read = { NativeEngine.request("getOptions").takeIf { it.has("attempts") && it.has("fast") && it.has("auto") } },
                write = { current ->
                    update.keys().forEach { key -> current.put(key, update.get(key)) }
                    NativeEngine.request("setOptions", current)
                },
            )
        } catch (e: Exception) {
            publish { it.copy(error = e.message) }
            null
        } ?: return null
        publish {
            it.copy(
                options = saved,
                autoRotate = saved.optBoolean("auto", it.autoRotate),
                // Only an explicit engine value may win: `optBoolean(name, it.x)` on a missing key
                // keeps the UI consistent even when an older engine omits a field.
                rotateForever = if (saved.has("rotateForever")) saved.optBoolean("rotateForever") else it.rotateForever,
                rotationBudget = saved.optLong("attempts", it.rotationBudget),
            )
        }
        return saved
    }

    private fun freshOptions(fallback: JSONObject): JSONObject =
        NativeEngine.requestOrNull("getOptions") ?: fallback

    /** The engine sends JSON null for "no address"; `optString` would turn that into "null". */
    private fun ipOf(value: JSONObject?): String? {
        val ip = value?.opt("ip") ?: return null
        if (ip == JSONObject.NULL) return null
        return ip.toString().trim().takeUnless { it.isEmpty() || it == "null" }
    }

    private fun publish(update: (InfiniteUi) -> InfiniteUi) {
        // StateFlow.update is the atomic read-modify-write; plain assignment lost updates when a
        // JNI status callback and the IO thread both published at once.
        _state.update(update)
    }

    /**
     * Queues engine work on the single worker. A shutdown only rejects new work: a queued lambda
     * that starts after the activity is gone would publish into a dead UI and hold the activity.
     */
    /** Returns false when the work was not queued, so callers can release their own guards. */
    private fun submit(block: () -> Unit): Boolean {
        if (closed) return false
        return try {
            io.execute {
                if (closed) return@execute
                try {
                    block()
                } catch (t: Throwable) {
                    publish { it.copy(error = t.message ?: t.javaClass.simpleName) }
                }
            }
            true
        } catch (_: RejectedExecutionException) {
            false
        }
    }

    private fun beginOp() {
        operations.incrementAndGet()
        publish { it.copy(busy = true) }
    }

    private fun endOp() {
        val remaining = operations.decrementAndGet().coerceAtLeast(0)
        if (remaining == 0) publish { it.copy(busy = engineRotating) }
    }

    private fun routeRows(value: JSONObject?): List<RouteRow> {
        val list = value?.optJSONArray("rows") ?: JSONArray()
        val out = ArrayList<RouteRow>(list.length())
        for (i in 0 until list.length()) {
            val row = list.optJSONObject(i) ?: continue
            out.add(
                RouteRow(
                    id = row.optString("id"),
                    label = row.optString("label"),
                    detail = row.optString("detail"),
                    ready = row.optBoolean("ready"),
                    advanced = row.optBoolean("advanced"),
                ),
            )
        }
        return out
    }

    companion object {
        fun modeLabel(mode: String): String = when (mode) {
            "AUTO" -> "Auto"
            "WARP" -> "WARP"
            "WARP_PLUS" -> "WARP Plus"
            "TOR" -> "Tor"
            "PROXY" -> "Proxy"
            "SOCKS" -> "SOCKS5"
            "MULLVAD" -> "Mullvad"
            "WINDSCRIBE" -> "Windscribe"
            "PSIPHON" -> "Psiphon"
            "LANTERN" -> "Lantern"
            "URNETWORK" -> "URnetwork"
            "NONE" -> "None"
            else -> mode
        }
    }
}
