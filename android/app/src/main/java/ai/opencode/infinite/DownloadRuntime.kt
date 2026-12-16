package ai.opencode.infinite

import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Process-wide download resources.
 *
 * Native HTTP downloads used to start an unbounded thread per click. They now run on a fixed pool
 * and take a permit from the same [gate] as blob downloads, so the page cannot open more parallel
 * transfers than the device should copy at once.
 */
object DownloadRuntime {
    const val MAX_CONCURRENT = 4

    val gate = DownloadGate(MAX_CONCURRENT)

    val executor: ExecutorService = Executors.newFixedThreadPool(MAX_CONCURRENT) { runnable ->
        Thread(runnable, "oci-download").apply { isDaemon = true }
    }
}
