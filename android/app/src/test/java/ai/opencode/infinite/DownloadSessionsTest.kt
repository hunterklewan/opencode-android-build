package ai.opencode.infinite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

class DownloadSessionsTest {

    private var now = 1_000L
    private val sessions = DownloadSessions<String>(staleMs = 100, clock = { now })

    @Test
    fun `writing keeps a session alive and updates its timestamp`() {
        sessions.add("a", "file")
        now = 1_050L
        val result = sessions.write("a") { it + "!" }
        assertEquals(DownloadSessions.Write.Done("file!"), result)

        now = 1_100L
        // Cutoff is 1000; the write moved the timestamp to 1050, so cleanup must keep it.
        assertTrue(sessions.cleanup().isEmpty())
        assertEquals(listOf("file"), sessions.values())
    }

    @Test
    fun `a stale session is removed exactly once`() {
        sessions.add("a", "file")
        now = 1_101L
        val removed = sessions.cleanup()
        assertEquals(1, removed.size)
        assertEquals("a", removed.single().id)
        assertEquals("file", removed.single().value)
        assertTrue(sessions.cleanup().isEmpty())

        assertEquals(DownloadSessions.Write.Missing, sessions.write("a") { "late" })
        assertNull(sessions.finish("a"))
        assertNull(sessions.abort("a"))
    }

    @Test
    fun `finish owns the session and blocks cleanup and abort`() {
        sessions.add("a", "file")
        assertEquals("file", sessions.finish("a"))
        assertNull(sessions.finish("a"))
        assertNull(sessions.abort("a"))
        assertTrue(sessions.cleanup().isEmpty())
        // The finished session is out of the map; only a writer that captured the entry before
        // `finish` sees Closed.
        assertEquals(DownloadSessions.Write.Missing, sessions.write("a") { "late" })
        assertEquals(0, sessions.values().size)
    }

    @Test
    fun `abort owns the session and blocks finish`() {
        sessions.add("a", "file")
        assertEquals("file", sessions.abort("a"))
        assertNull(sessions.abort("a"))
        assertNull(sessions.finish("a"))
        assertTrue(sessions.cleanup().isEmpty())
    }

    @Test
    fun `concurrent finish and abort have one winner`() {
        repeat(200) {
            val id = "session"
            val store = DownloadSessions<String>(staleMs = 10_000)
            store.add(id, "file")
            val start = CountDownLatch(1)
            val done = CountDownLatch(2)
            val winners = AtomicInteger()
            for (action in listOf(0, 1)) {
                Thread {
                    start.await()
                    val won = if (action == 0) store.finish(id) else store.abort(id)
                    if (won != null) winners.incrementAndGet()
                    done.countDown()
                }.start()
            }
            start.countDown()
            done.await()
            assertEquals(1, winners.get())
        }
    }

    @Test
    fun `closeAll takes every remaining session once`() {
        sessions.add("a", "one")
        sessions.add("b", "two")
        assertEquals("one", sessions.finish("a"))
        val removed = sessions.closeAll()
        assertEquals(listOf("b"), removed.map { it.id })
        assertTrue(sessions.closeAll().isEmpty())
        assertEquals(DownloadSessions.Write.Missing, sessions.write("b") { "late" })
    }
}
