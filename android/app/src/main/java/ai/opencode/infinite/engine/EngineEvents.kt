package ai.opencode.infinite.engine

import androidx.annotation.Keep
import org.json.JSONObject

data class EngineStatus(
    val rotating: Boolean = false,
    val recovering: Boolean? = null,
    val attempt: Long? = null,
    val budget: Long? = null,
    val forever: Boolean = false,
    val message: String = "",
    val ip: String? = null,
)

/**
 * Receiver for callbacks from the Rust engine. The engine calls these methods from its own
 * worker threads, so both listeners must dispatch to the main thread themselves.
 *
 * The methods are deliberately instance methods: the JNI bridge holds the singleton instance and
 * calls them with `CallObjectMethod`. `@JvmStatic` would leave only a static bridge, which the
 * bridge cannot call on the instance.
 *
 * [bind] replaces the listeners for the current activity; [unbind] clears them only when the
 * caller is still the owner. This keeps a destroyed activity from staying reachable through the
 * process-wide JNI receiver and lets a recreated activity receive status events again.
 */
@Keep
object EngineEvents {
    private val lock = Any()

    @Volatile
    private var owner: Any? = null

    @Volatile
    private var status: ((EngineStatus) -> Unit)? = null

    @Volatile
    private var restart: (() -> Unit)? = null

    @Volatile
    private var openUrl: ((String) -> Unit)? = null

    @Volatile
    private var deepAi: ((String) -> Unit)? = null

    fun bind(
        owner: Any,
        onStatus: ((EngineStatus) -> Unit)?,
        onRestartSidecar: (() -> Unit)?,
        onOpenUrl: ((String) -> Unit)?,
        onDeepAiResult: ((String) -> Unit)?,
    ) {
        synchronized(lock) {
            this.owner = owner
            status = onStatus
            restart = onRestartSidecar
            openUrl = onOpenUrl
            deepAi = onDeepAiResult
        }
    }

    fun unbind(owner: Any) {
        synchronized(lock) {
            if (this.owner !== owner) return
            this.owner = null
            status = null
            restart = null
            openUrl = null
            deepAi = null
        }
    }

    @Keep
    fun onOpenUrl(url: String) {
        openUrl?.invoke(url)
    }

    @Keep
    fun onDeepAiResult(json: String) {
        deepAi?.invoke(json)
    }

    @Keep
    fun onStatus(json: String) {
        val obj = try {
            JSONObject(json)
        } catch (_: Exception) {
            return
        }
        val status = EngineStatus(
            rotating = obj.optBoolean("rotating"),
            recovering = if (obj.isNull("recovering")) null else obj.optBoolean("recovering"),
            attempt = if (obj.isNull("attempt")) null else obj.optLong("attempt"),
            budget = if (obj.isNull("budget")) null else obj.optLong("budget"),
            forever = obj.optBoolean("forever"),
            message = obj.optString("message"),
            ip = if (obj.isNull("ip")) null else obj.optString("ip"),
        )
        this.status?.invoke(status)
    }

    @Keep
    fun onRestartSidecar() {
        restart?.invoke()
    }
}
