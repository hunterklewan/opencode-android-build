package ai.opencode.infinite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogRedactionTest {

    @Test
    fun `auth tokens are removed from query strings`() {
        val line = "GET /session/x?auth_token=abc123&x=1 HTTP/1.1"
        val out = LogRedaction.redact(line)
        assertFalse(out.contains("abc123"))
        assertTrue(out.contains("auth_token=<redacted>"))
        assertTrue(out.contains("x=1"))
    }

    @Test
    fun `authorization headers are removed`() {
        val out = LogRedaction.redact("Authorization: Basic b3BlbmNvZGU6c2VjcmV0\nProxy-Authorization: Bearer abc.def")
        assertFalse(out.contains("b3BlbmNvZGU6c2VjcmV0"))
        assertFalse(out.contains("abc.def"))
        assertTrue(out.contains("<redacted>"))
    }

    @Test
    fun `json credentials are removed`() {
        val out = LogRedaction.redact("""{"api_key":"sk-1234567890abcdefghij","password": "hunter2"}""")
        assertFalse(out.contains("sk-1234567890abcdefghij"))
        assertFalse(out.contains("hunter2"))
    }

    @Test
    fun `session cookies are removed`() {
        val out = LogRedaction.redact("Cookie: session=secret123; theme=dark\nSet-Cookie: sid=abc")
        assertFalse(out.contains("secret123"))
        assertFalse(out.contains("sid=abc"))
        assertTrue(out.contains("Cookie: <redacted>"))
        assertTrue(out.contains("Set-Cookie: <redacted>"))
    }

    @Test
    fun `provider key shapes are removed without a label`() {
        val out = LogRedaction.redact("token sk-abcdefghijklmnop1234 and ghp_abcdefghijklmnopqrstuvwxyz0123")
        assertFalse(out.contains("sk-abcdefghijklmnop1234"))
        assertFalse(out.contains("ghp_abcdefghijklmnopqrstuvwxyz0123"))
    }

    @Test
    fun `known secrets are removed even without a pattern`() {
        val out = LogRedaction.redact("password is hunter2hunter2", listOf("hunter2hunter2"))
        assertEquals("password is <redacted>", out)
    }

    @Test
    fun `short secrets are left alone to avoid nuking ordinary words`() {
        assertEquals("the token is abc", LogRedaction.redact("the token is abc", listOf("abc")))
    }

    @Test
    fun `ansi colours are stripped`() {
        assertEquals("hello", LogRedaction.stripAnsi("\u001B[31mhello\u001B[0m"))
    }
}
