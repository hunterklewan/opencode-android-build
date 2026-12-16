package ai.opencode.infinite.runtime

import ai.opencode.infinite.Diagnostics
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

internal fun monitorStudio(child: Process, port: Int) {
    val auth = ServerManager.authToken()
    kotlin.concurrent.thread(isDaemon=true, name="studio-reconnect") {
        fun request(connect: Boolean): String {
            check(child.isAlive && ServerManager.currentPort() == port)
            val path = if (connect) "experimental/mcp/rustudio/connect" else "mcp"
            val c = URL("http://127.0.0.1:$port/api/$path").openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = 3000
                c.readTimeout = 30000
                c.setRequestProperty("Authorization","Basic $auth")
                if (connect) c.requestMethod = "POST"
                check(c.responseCode in 200..299)
                if (connect) return "requested"
                return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                    .optJSONObject("rustudio")?.optString("status").orEmpty()
            } finally { c.disconnect() }
        }
        var delay = 5000L
        while (child.isAlive) {
            Thread.sleep(delay)
            if (!child.isAlive || ServerManager.currentPort() != port) break
            delay = runCatching {
                if (request(false) == "failed") {
                    request(true)
                    Diagnostics.log("studio","Reconnect requested")
                    (delay * 2).coerceAtMost(120000L)
                } else 20000L
            }.getOrElse { (delay * 2).coerceAtMost(120000L) }
        }
    }
}
