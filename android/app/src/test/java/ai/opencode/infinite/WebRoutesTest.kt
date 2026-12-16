package ai.opencode.infinite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class WebRoutesTest {

    private val token = "b3BlbmNvZGU6c2VjcmV0"

    @Test
    fun `server key is url-safe base64 without padding`() {
        val base = "http://127.0.0.1:38617"
        val key = WebRoutes.serverKey(base)
        assertFalse(key.contains('='))
        assertFalse(key.contains('+'))
        assertFalse(key.contains('/'))
        assertEquals(base, String(Base64.getUrlDecoder().decode(key)))
    }

    @Test
    fun `restored page rebinds origin and server segment`() {
        val saved = "http://127.0.0.1:38617/server/aHR0cDovLzEyNy4wLjAuMTozODYxNw/session/ses_abc?x=1#frag"
        val base = "http://127.0.0.1:46513"

        val result = WebRoutes.restoredPage(saved, base, token)

        assertTrue(result.startsWith("$base/server/${WebRoutes.serverKey(base)}/session/ses_abc"))
        assertTrue(result.contains("x=1"))
        assertTrue(result.endsWith("#frag"))
        assertTrue(result.contains("auth_token=$token"))
        assertFalse(result.contains("38617"))
    }

    @Test
    fun `restored page without a server segment only changes the origin`() {
        val result = WebRoutes.restoredPage("http://127.0.0.1:1/session/ses_abc", "http://127.0.0.1:2", token)
        assertTrue(result.startsWith("http://127.0.0.1:2/session/ses_abc"))
        assertTrue(result.contains("auth_token="))
        assertFalse(result.contains("/server/"))
    }

    @Test
    fun `restored page leaves server text in the query alone`() {
        val saved = "http://127.0.0.1:1/server/b2xk/session/ses_1?next=/server/keep"
        val result = WebRoutes.restoredPage(saved, "http://127.0.0.1:9", token)
        assertTrue(result.startsWith("http://127.0.0.1:9/server/${WebRoutes.serverKey("http://127.0.0.1:9")}/session/ses_1"))
        assertTrue(result.contains("next=/server/keep"))
    }

    @Test
    fun `user info cannot disguise a remote host as local`() {
        assertFalse(WebRoutes.isLocal("http://127.0.0.1@evil.example/"))
        assertFalse(WebRoutes.isLocal("http://localhost.evil.example/"))
    }

    @Test
    fun `auth token is appended with the right separator`() {
        assertEquals("http://h/a?auth_token=t", WebRoutes.withAuthToken("http://h/a", "t"))
        assertEquals("http://h/a?b=1&auth_token=t", WebRoutes.withAuthToken("http://h/a?b=1", "t"))
    }

    @Test
    fun `auth token is replaced rather than duplicated`() {
        val result = WebRoutes.withAuthToken("http://h/a?auth_token=old&b=1", "new")
        assertEquals("http://h/a?auth_token=new&b=1", result)
        assertEquals(1, Regex("auth_token=").findAll(result).count())
    }

    @Test
    fun `auth token stays before the fragment`() {
        val result = WebRoutes.withAuthToken("http://h/a#section", "t")
        assertEquals("http://h/a?auth_token=t#section", result)
    }

    @Test
    fun `token is url encoded`() {
        val result = WebRoutes.withAuthToken("http://h/a", "a+b/c=")
        assertTrue(result.endsWith("auth_token=a%2Bb%2Fc%3D"))
    }

    @Test
    fun `session url carries the routing key and token`() {
        val base = "http://127.0.0.1:38617"
        val url = WebRoutes.sessionUrl(base, "ses_1", token)
        assertEquals("$base/server/${WebRoutes.serverKey(base)}/session/ses_1?auth_token=$token", url)
    }

    @Test
    fun `only loopback addresses count as local`() {
        assertTrue(WebRoutes.isLocal("http://127.0.0.1:38617/session/x"))
        assertTrue(WebRoutes.isLocal("http://localhost:1/"))
        assertFalse(WebRoutes.isLocal("https://127.0.0.1.evil.example/"))
        assertFalse(WebRoutes.isLocal("http://10.0.0.1:38617/"))
        assertFalse(WebRoutes.isLocal("about:blank"))
        assertFalse(WebRoutes.isLocal(null))
        assertFalse(WebRoutes.isLocal(""))
    }

    @Test
    fun `non http schemes are never local`() {
        assertFalse(WebRoutes.isLocal("file://127.0.0.1/etc/hosts"))
        assertFalse(WebRoutes.isLocal("content://127.0.0.1/x"))
        assertFalse(WebRoutes.isLocal("javascript://127.0.0.1/%0aalert(1)"))
        assertFalse(WebRoutes.isLocal("data://127.0.0.1/text/html,x"))
    }

    @Test
    fun `only the active port is the app server`() {
        val port = 38617
        assertTrue(WebRoutes.isServerPage("http://127.0.0.1:$port/session/x", port))
        assertTrue(WebRoutes.isServerPage("http://localhost:$port/", port))
        assertFalse(WebRoutes.isServerPage("http://127.0.0.1:${port + 1}/", port))
        assertFalse(WebRoutes.isServerPage("https://127.0.0.1:$port/", port))
        assertFalse(WebRoutes.isServerPage("file://127.0.0.1:$port/", port))
        assertFalse(WebRoutes.isServerPage(null, port))
        assertFalse(WebRoutes.isServerPage("http://127.0.0.1:$port/", 0))
    }

    @Test
    fun `server redirects cannot leave the active origin`() {
        val port = 38617
        val base = "http://127.0.0.1:$port/api/download"
        assertEquals("http://127.0.0.1:$port/other", WebRoutes.redirectTarget(base, "/other", port))
        assertEquals("http://127.0.0.1:$port/api/next", WebRoutes.redirectTarget(base, "next", port))
        assertEquals("http://localhost:$port/other", WebRoutes.redirectTarget(base, "http://localhost:$port/other", port))
        assertNull(WebRoutes.redirectTarget(base, "http://evil.example/x", port))
        assertNull(WebRoutes.redirectTarget(base, "//evil.example/x", port))
        assertNull(WebRoutes.redirectTarget(base, "https://127.0.0.1:$port/x", port))
        assertNull(WebRoutes.redirectTarget(base, "http://127.0.0.1:${port + 1}/x", port))
        assertNull(WebRoutes.redirectTarget(base, "http://127.0.0.1:$port@evil.example/x", port))
        assertNull(WebRoutes.redirectTarget(base, "not a url", port))
    }

    @Test
    fun `user info cannot smuggle a bridge call`() {
        assertFalse(WebRoutes.isServerPage("http://127.0.0.1:38617@evil.example/", 38617))
        assertFalse(WebRoutes.origin("http://user:pass@127.0.0.1:38617/") != null)
        assertFalse(WebRoutes.isLocal("http://127.0.0.1.:38617/"))
    }

    @Test
    fun `origin normalises case and implicit ports`() {
        assertEquals(WebRoutes.Origin("http", "127.0.0.1", 80), WebRoutes.origin("HTTP://127.0.0.1/"))
        assertEquals(WebRoutes.Origin("https", "localhost", 443), WebRoutes.origin("https://LOCALHOST/"))
        assertNull(WebRoutes.origin("http://127.0.0.1:0/"))
        assertNull(WebRoutes.origin("http://127.0.0.1:65536/"))
    }

    @Test
    fun `every reload of an authenticated url keeps one token`() {
        var url = "http://127.0.0.1:1/session/ses_1"
        repeat(5) { url = WebRoutes.withAuthToken(url, token) }
        assertEquals(1, Regex("auth_token=").findAll(url).count())
    }

    @Test
    fun `saved urls drop only the auth token`() {
        val base = "http://127.0.0.1:38617/server/key/session/ses_1"
        assertEquals(base, WebRoutes.withoutAuthToken("$base?auth_token=secret"))
        assertEquals("$base?x=1&y=2#frag", WebRoutes.withoutAuthToken("$base?x=1&auth_token=secret&y=2#frag"))
        assertEquals("$base?x=1", WebRoutes.withoutAuthToken("$base?auth_token=secret&x=1"))
        assertEquals("$base?x=1", WebRoutes.withoutAuthToken("$base?auth_token&x=1"))
        assertEquals("$base?x=1", WebRoutes.withoutAuthToken("$base?AUTH_TOKEN=secret&x=1"))
        assertEquals("$base?x=1", WebRoutes.withoutAuthToken("$base?auth_token=a&x=1&auth_token=b"))
        assertEquals("$base#auth_token=not-a-query", WebRoutes.withoutAuthToken("$base#auth_token=not-a-query"))
        assertEquals("$base?x=1#frag", WebRoutes.withoutAuthToken("$base?x=1#frag"))
        assertEquals("$base?", WebRoutes.withoutAuthToken("$base?"))
        assertEquals("$base?x=1&", WebRoutes.withoutAuthToken("$base?x=1&"))
    }
}
