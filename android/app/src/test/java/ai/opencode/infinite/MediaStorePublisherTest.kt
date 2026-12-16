package ai.opencode.infinite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

class MediaStorePublisherTest {

    private class FakeStore : MediaStorePublisher.Store<String> {
        var insertFails = false
        var openFails = false
        var writeFails = false
        var publishRows = 1
        var display: String? = null
        var publishError: Throwable? = null
        var displayError: Throwable? = null
        var deleteError: Throwable? = null
        var deletes = 0
        var published = 0
        var output = ByteArrayOutputStream()

        override fun insert(name: String, mime: String, relativePath: String): String? =
            if (insertFails) null else "row"

        override fun open(target: String): OutputStream? {
            if (openFails) return null
            return object : ByteArrayOutputStream() {
                override fun write(b: ByteArray, off: Int, len: Int) {
                    if (writeFails) throw IOException("disk full")
                    super.write(b, off, len)
                }
            }
        }

        override fun publish(target: String): Int {
            published++
            publishError?.let { throw it }
            return publishRows
        }

        override fun delete(target: String) {
            deletes++
            deleteError?.let { throw it }
        }

        override fun displayName(target: String): String? {
            displayError?.let { throw it }
            return display
        }
    }

    private class TrackedInput(private val text: String) : InputStream() {
        private val delegate = ByteArrayInputStream(text.toByteArray())
        var closed = false
        override fun read(): Int = delegate.read()
        override fun close() {
            closed = true
            delegate.close()
        }
    }

    private fun publish(store: FakeStore, source: InputStream = ByteArrayInputStream("hello".toByteArray())): String =
        MediaStorePublisher(store).publish("file.txt", "text/plain", "Downloads/OpenCode", source)

    @Test
    fun `success reports the name MediaStore actually used`() {
        val store = FakeStore().apply { display = "file (1).txt" }
        assertEquals("file (1).txt", publish(store))
        assertEquals(0, store.deletes)
        assertEquals(1, store.published)
    }

    @Test
    fun `a failed insert is not a save and nothing is deleted`() {
        val store = FakeStore().apply { insertFails = true }
        val input = TrackedInput("hello")
        try {
            publish(store, input)
            fail("expected a failure")
        } catch (t: Throwable) {
            assertTrue(t.message!!.contains("unavailable"))
        }
        assertEquals(0, store.deletes)
        assertTrue("source must be closed", input.closed)
    }

    @Test
    fun `a row that cannot be opened is deleted`() {
        val store = FakeStore().apply { openFails = true }
        try {
            publish(store)
            fail("expected a failure")
        } catch (t: Throwable) {
            assertTrue(t.message!!.contains("open"))
        }
        assertEquals(1, store.deletes)
    }

    @Test
    fun `a failed write deletes the pending row`() {
        val store = FakeStore().apply { writeFails = true }
        try {
            publish(store)
            fail("expected a failure")
        } catch (t: Throwable) {
            assertTrue(t.message!!.contains("disk full"))
        }
        assertEquals(1, store.deletes)
    }

    @Test
    fun `a zero row publish is a failure even when the row still queries`() {
        val store = FakeStore().apply {
            publishRows = 0
            display = "file.txt"
        }
        try {
            publish(store)
            fail("expected a failure")
        } catch (t: Throwable) {
            assertTrue(t.message!!.contains("publish"))
        }
        assertEquals(1, store.deletes)
    }

    @Test
    fun `a throwing publish keeps its error and deletes the row`() {
        val store = FakeStore().apply { publishError = IOException("database closed") }
        try {
            publish(store)
            fail("expected a failure")
        } catch (t: Throwable) {
            assertEquals("database closed", t.message)
        }
        assertEquals(1, store.deletes)
    }

    @Test
    fun `an unreadable display name falls back to the requested one`() {
        val store = FakeStore().apply { displayError = IllegalStateException("query failed") }
        assertEquals("file.txt", publish(store))
    }

    @Test
    fun `a failing cleanup does not replace the original error`() {
        val store = FakeStore().apply {
            writeFails = true
            deleteError = SecurityException("delete denied")
        }
        try {
            publish(store)
            fail("expected a failure")
        } catch (t: Throwable) {
            assertTrue(t.message!!.contains("disk full"))
        }
        assertEquals(1, store.deletes)
    }
}
