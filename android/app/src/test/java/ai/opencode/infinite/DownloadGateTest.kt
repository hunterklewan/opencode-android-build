package ai.opencode.infinite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

class DownloadGateTest {

    @Test
    fun `permits stop at the limit and come back on release`() {
        val gate = DownloadGate(2)
        assertTrue(gate.tryAcquire())
        assertTrue(gate.tryAcquire())
        assertFalse(gate.tryAcquire())
        assertEquals(2, gate.activeCount())

        gate.release()
        assertEquals(1, gate.activeCount())
        assertTrue(gate.tryAcquire())
        assertEquals(2, gate.activeCount())
    }

    @Test
    fun `a rejected acquire does not consume a permit`() {
        val gate = DownloadGate(1)
        assertTrue(gate.tryAcquire())
        repeat(5) { assertFalse(gate.tryAcquire()) }
        gate.release()
        assertEquals(0, gate.activeCount())
        assertTrue(gate.tryAcquire())
    }

    @Test
    fun `extra releases cannot grow the pool`() {
        val gate = DownloadGate(1)
        gate.release()
        gate.release()
        assertEquals(0, gate.activeCount())
        assertTrue(gate.tryAcquire())
        assertFalse(gate.tryAcquire())
    }

    @Test
    fun `concurrent acquirers never exceed the limit`() {
        val gate = DownloadGate(3)
        val peak = AtomicInteger()
        val start = CountDownLatch(1)
        val done = CountDownLatch(6)
        repeat(6) {
            Thread {
                start.await()
                repeat(2_000) {
                    if (gate.tryAcquire()) {
                        peak.accumulateAndGet(gate.activeCount(), ::maxOf)
                        gate.release()
                    }
                }
                done.countDown()
            }.start()
        }
        start.countDown()
        done.await()
        assertTrue("peak ${peak.get()} exceeded the limit", peak.get() <= 3)
        assertEquals(0, gate.activeCount())
    }
}
