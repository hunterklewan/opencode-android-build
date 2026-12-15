package ai.opencode.infinite.engine

import org.json.JSONObject

/** Thrown when the real Infinite engine returns an error string. */
class EngineException(message: String) : Exception(message)

/**
 * JSON bridge to the Rust `infinite-core` engine used by both desktop shells.
 *
 * The native library is the actual crate from the OpenCode Infinite repository, compiled for
 * Android with a thin JNI shim; no behaviour is reimplemented in Kotlin.
 */
object NativeEngine {
    init {
        System.loadLibrary("oci_engine")
    }

    private external fun call(request: String): String

    /** Registers the object whose `onStatus(String)` receives engine status events. */
    external fun nativeStatusHook(receiver: Any)

    /** Registers the object whose `onRestartSidecar()` is called after a route change. */
    external fun nativeRestartHook(receiver: Any)

    /** Registers the object that receives browser-open and provider callbacks. */
    external fun nativeEventHook(receiver: Any)

    fun request(command: String, args: JSONObject = JSONObject()): JSONObject {
        val response = raw(command, args)
        if (!response.optBoolean("ok")) {
            throw EngineException(response.optString("error", "engine error"))
        }
        return response.optJSONObject("value") ?: JSONObject()
    }

    /** The full `{ok, value}` envelope, for commands whose value is a string, number or boolean. */
    fun raw(command: String, args: JSONObject = JSONObject()): JSONObject {
        val payload = JSONObject().put("cmd", command).put("args", args)
        return JSONObject(call(payload.toString()))
    }

    fun value(command: String, args: JSONObject = JSONObject()): Any? {
        val response = raw(command, args)
        if (!response.optBoolean("ok")) throw EngineException(response.optString("error", "engine error"))
        return response.opt("value")
    }

    fun string(command: String, args: JSONObject = JSONObject()): String? =
        when (val v = value(command, args)) {
            null, JSONObject.NULL -> null
            is String -> v
            else -> v.toString()
        }

    fun bool(command: String, args: JSONObject = JSONObject()): Boolean? =
        when (val v = value(command, args)) {
            is Boolean -> v
            null, JSONObject.NULL -> null
            else -> v.toString().toBooleanStrictOrNull()
        }

    fun requestOrNull(command: String, args: JSONObject = JSONObject()): JSONObject? =
        try {
            request(command, args)
        } catch (e: Exception) {
            null
        }
}
