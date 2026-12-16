package ai.opencode.infinite.runtime

import java.net.HttpURLConnection
import java.net.URL

/**
 * HTTP checks for the embedded server. Kept out of [ServerManager] so the rules can be tested on the
 * JVM: a live process is not the same thing as a server that answers.
 */
internal object ServerProbe {

    private val ROOT_MARKER = Regex("""id\s*=\s*["']root["']""")

    /**
     * The readiness check used after spawning the server: the index must answer 2xx and contain the
     * root element. The body is read in chunks because `id="root"` sits near the end of the page.
     */
    fun ready(port: Int, connectTimeoutMs: Int = 1_000, readTimeoutMs: Int = 2_000): Boolean =
        request(port, connectTimeoutMs, readTimeoutMs, requireRoot = true)

    /** The watchdog check: any non-5xx answer means the HTTP stack is still alive. */
    fun responsive(port: Int, connectTimeoutMs: Int = 1_500, readTimeoutMs: Int = 2_500): Boolean =
        request(port, connectTimeoutMs, readTimeoutMs, requireRoot = false)

    private fun request(
        port: Int,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        requireRoot: Boolean,
    ): Boolean {
        if (port !in 1..65535) return false
        val connection = try {
            URL("http://127.0.0.1:$port/").openConnection() as HttpURLConnection
        } catch (_: Exception) {
            return false
        }
        return try {
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.requestMethod = "GET"
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("Accept", "text/html")
            connection.setRequestProperty("Connection", "close")
            val code = connection.responseCode
            if (!requireRoot) return code in 100..499
            if (code !in 200..299) return false
            val head = StringBuilder()
            connection.inputStream.bufferedReader().use { reader ->
                val buffer = CharArray(4_096)
                while (head.length < MAX_READ) {
                    val read = reader.read(buffer)
                    if (read <= 0) break
                    head.append(buffer, 0, read)
                    if (ROOT_MARKER.containsMatchIn(head)) break
                }
            }
            ROOT_MARKER.containsMatchIn(head)
        } catch (_: Exception) {
            false
        } finally {
            runCatching { connection.disconnect() }
        }
    }

    private const val MAX_READ = 65_536
}
