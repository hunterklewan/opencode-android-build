package ai.opencode.infinite

import java.io.InputStream
import java.io.OutputStream

/**
 * Publishes one file through a MediaStore-shaped gateway.
 *
 * A row inserted with `IS_PENDING=1` is invisible to other apps until the flag is cleared. The
 * update that clears it can fail without throwing (zero rows), and a query can still find the
 * pending row, so the return value is checked before the download is reported as saved. Every
 * failure deletes the pending row instead of leaving an invisible, half-written file behind.
 */
class MediaStorePublisher<T : Any>(private val store: Store<T>) {

    interface Store<T : Any> {
        fun insert(name: String, mime: String, relativePath: String): T?
        fun open(target: T): OutputStream?
        fun publish(target: T): Int
        fun delete(target: T)
        fun displayName(target: T): String?
    }

    /** Copies [source] into a new row and returns the display name MediaStore actually used. */
    fun publish(name: String, mime: String, relativePath: String, source: InputStream): String {
        val target = store.insert(name, mime, relativePath) ?: run {
            runCatching { source.close() }
            throw IllegalStateException("Downloads is unavailable")
        }
        try {
            source.use { input ->
                val output = store.open(target) ?: throw IllegalStateException("Could not open the download")
                output.use { out -> copy(input, out) }
            }
            if (store.publish(target) <= 0) {
                throw IllegalStateException("Could not publish the download")
            }
        } catch (t: Throwable) {
            // Keep the original failure even when the cleanup itself cannot delete the row.
            runCatching { store.delete(target) }
            throw t
        }
        // MediaStore may rename a duplicate ("file (1).txt"); the row is the authority.
        return runCatching { store.displayName(target) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: name
    }

    private fun copy(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            output.write(buffer, 0, read)
        }
    }
}
