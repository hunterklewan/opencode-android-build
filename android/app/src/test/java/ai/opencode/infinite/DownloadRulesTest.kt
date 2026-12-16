package ai.opencode.infinite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class DownloadRulesTest {

    @Test
    fun `valid mime types survive and parameters are removed`() {
        assertEquals("image/png", DownloadRules.mime("image/png"))
        assertEquals("text/plain", DownloadRules.mime("text/plain; charset=utf-8"))
        assertEquals("application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            DownloadRules.mime("application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
    }

    @Test
    fun `invalid and empty mime types fall back to octet stream`() {
        assertEquals("application/octet-stream", DownloadRules.mime(null))
        assertEquals("application/octet-stream", DownloadRules.mime(""))
        assertEquals("application/octet-stream", DownloadRules.mime("text"))
        assertEquals("application/octet-stream", DownloadRules.mime("text/html\r\nX-Evil: 1"))
        assertEquals("application/octet-stream", DownloadRules.mime("<script>"))
    }

    @Test
    fun `names cannot escape the download folder`() {
        assertEquals("passwd.txt", DownloadRules.name("../../etc/passwd.txt"))
        assertFalse(DownloadRules.name("a/b\\c").contains('/'))
        assertFalse(DownloadRules.name("a/b\\c").contains('\\'))
    }

    @Test
    fun `one base64 chunk cannot allocate more than the chunk cap`() {
        val maxChars = (DownloadRules.MAX_CHUNK_BYTES / 3 * 4).toInt()
        assertTrue(DownloadRules.fitsChunk(maxChars))
        assertFalse(DownloadRules.fitsChunk(maxChars + 8))
        assertFalse(DownloadRules.fitsChunk(-1))
    }

    @Test
    fun `long names keep their extension and stay inside the byte limit`() {
        val name = "x".repeat(400) + ".zip"
        val safe = DownloadRules.name(name)
        assertTrue(safe.endsWith(".zip"))
        assertTrue(safe.toByteArray(Charsets.UTF_8).size <= DownloadRules.MAX_NAME_BYTES)
        assertTrue(safe.length < 200)
    }

    @Test
    fun `multi byte names are cut on code point boundaries`() {
        val safe = DownloadRules.name("😀".repeat(200) + ".txt")
        assertTrue(safe.endsWith(".txt"))
        assertTrue(safe.toByteArray(Charsets.UTF_8).size <= DownloadRules.MAX_NAME_BYTES)
        assertEquals(safe, String(safe.toByteArray(Charsets.UTF_8), Charsets.UTF_8))
        assertFalse(safe.contains('\uFFFD'))
    }

    @Test
    fun `size limit is enforced before decoding`() {
        assertTrue(DownloadRules.fits(0, 4))
        assertFalse(DownloadRules.fits(DownloadRules.MAX_BYTES, 4))
        assertFalse(DownloadRules.fits(DownloadRules.MAX_BYTES - 1, 4))
        assertFalse(DownloadRules.fits(-1, 4))
        assertFalse(DownloadRules.fits(0, -4))
    }

    @Test
    fun `decoded size is conservative for padded input`() {
        assertEquals(3, DownloadRules.decodedSize(4))
        assertEquals(0, DownloadRules.decodedSize(0))
        assertTrue(DownloadRules.decodedSize(8) >= 4)
    }

    @Test
    fun `progress is clamped and safe with an unknown total`() {
        assertEquals(0, DownloadRules.percent(0, 0))
        assertEquals(0, DownloadRules.percent(10, -1))
        assertEquals(0, DownloadRules.percent(-5, 100))
        assertEquals(50, DownloadRules.percent(50, 100))
        assertEquals(100, DownloadRules.percent(150, 100))
        assertEquals(100, DownloadRules.percent(Long.MAX_VALUE, Long.MAX_VALUE))
    }

    @Test
    fun `bridge nonces are unpredictable and url safe`() {
        val first = BridgeNonce.create()
        val second = BridgeNonce.create()
        assertFalse(first == second)
        assertTrue(first.matches(Regex("[A-Za-z0-9_-]{24}")))
        assertTrue(Base64.getUrlDecoder().decode(first).size == 18)
    }
}
