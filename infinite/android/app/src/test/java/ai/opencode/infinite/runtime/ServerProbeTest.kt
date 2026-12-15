package ai.opencode.infinite.runtime

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class ServerProbeTest {

    @Test
    fun `ready requires the app root element`() {
        val server = serve("HTTP/1.1 200 OK\r\nContent-Length: 27\r\n\r\n<html><div id=\"root\"/></html>")
        try {
            assertTrue(ServerProbe.ready(server.localPort))
        } finally {
            server.close()
        }
    }

    @Test
    fun `ready rejects a page without the root`() {
        val server = serve("HTTP/1.1 200 OK\r\nContent-Length: 13\r\n\r\nhello, world!")
        try {
            assertFalse(ServerProbe.ready(server.localPort))
        } finally {
            server.close()
        }
    }

    @Test
    fun `responsive accepts an authenticated server`() {
        val server = serve("HTTP/1.1 401 Unauthorized\r\nContent-Length: 0\r\n\r\n")
        try {
            assertTrue(ServerProbe.responsive(server.localPort))
            assertFalse(ServerProbe.ready(server.localPort))
        } finally {
            server.close()
        }
    }

    @Test
    fun `a 5xx answer is not healthy`() {
        val server = serve("HTTP/1.1 500 Internal Server Error\r\nContent-Length: 0\r\n\r\n")
        try {
            assertFalse(ServerProbe.responsive(server.localPort))
        } finally {
            server.close()
        }
    }

    @Test
    fun `a hung server is not healthy`() {
        val server = serve("", delayMs = 2_000)
        try {
            assertFalse(ServerProbe.responsive(server.localPort, connectTimeoutMs = 200, readTimeoutMs = 200))
        } finally {
            server.close()
        }
    }

    @Test
    fun `a closed port is not healthy`() {
        val port = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        assertFalse(ServerProbe.responsive(port, connectTimeoutMs = 200, readTimeoutMs = 200))
    }

    private fun serve(response: String, delayMs: Long = 0): ServerSocket {
        val socket = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            try {
                socket.accept().use { client ->
                    client.soTimeout = 2_000
                    val input = client.getInputStream()
                    val request = ByteArray(512)
                    runCatching { input.read(request) }
                    if (delayMs > 0) Thread.sleep(delayMs)
                    if (response.isNotEmpty()) {
                        client.getOutputStream().write(response.toByteArray())
                        client.getOutputStream().flush()
                    }
                }
            } catch (_: Throwable) {
            }
        }
        return socket
    }
}
