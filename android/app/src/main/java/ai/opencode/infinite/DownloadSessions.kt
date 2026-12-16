package ai.opencode.infinite

/**
 * Thread-safe ownership of in-flight downloads.
 *
 * The map lock and the per-session lock are always taken in that order. A stale timestamp is
 * rechecked inside the session lock that [write] uses to update it, so cleanup can never abort a
 * session that has just received data. [finish], [abort] and [cleanup] all transition a session out
 * of [State.OPEN] exactly once; the loser of a race gets `null` instead of touching a file another
 * path is publishing.
 */
class DownloadSessions<T : Any>(
    private val staleMs: Long,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    sealed interface Write<out R> {
        object Missing : Write<Nothing>
        object Closed : Write<Nothing>
        data class Done<R>(val value: R) : Write<R>
    }

    data class Removed<T>(val id: String, val value: T)

    private enum class State { OPEN, FINISHING, ABORTED }

    private class Entry<T>(val value: T) {
        val lock = Any()
        var state = State.OPEN
        var touchedAt = 0L
    }

    private val entries = HashMap<String, Entry<T>>()

    fun add(id: String, value: T) {
        synchronized(entries) {
            check(!entries.containsKey(id)) { "duplicate download id" }
            entries[id] = Entry(value).also { it.touchedAt = clock() }
        }
    }

    /**
     * Runs [block] while the session is open and marks it touched afterwards. A write that throws
     * leaves the timestamp alone; the caller aborts the session instead.
     */
    fun <R> write(id: String, block: (T) -> R): Write<R> {
        val entry = synchronized(entries) { entries[id] } ?: return Write.Missing
        synchronized(entry.lock) {
            if (entry.state != State.OPEN) return Write.Closed
            val result = block(entry.value)
            entry.touchedAt = clock()
            return Write.Done(result)
        }
    }

    /** Claims a session for publishing. The caller owns the value until it deletes the temp file. */
    fun finish(id: String): T? {
        synchronized(entries) {
            val entry = entries[id] ?: return null
            synchronized(entry.lock) {
                if (entry.state != State.OPEN) return null
                entry.state = State.FINISHING
                entries.remove(id)
                return entry.value
            }
        }
    }

    /** Claims a session for deletion. A session already being published is left to its owner. */
    fun abort(id: String): T? {
        synchronized(entries) {
            val entry = entries[id] ?: return null
            synchronized(entry.lock) {
                if (entry.state != State.OPEN) return null
                entry.state = State.ABORTED
                entries.remove(id)
                return entry.value
            }
        }
    }

    /** Removes sessions that have not been written to within [staleMs]. */
    fun cleanup(): List<Removed<T>> {
        val cutoff = clock() - staleMs
        val removed = ArrayList<Removed<T>>()
        synchronized(entries) {
            val iterator = entries.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                synchronized(entry.value.lock) {
                    if (entry.value.state == State.OPEN && entry.value.touchedAt < cutoff) {
                        entry.value.state = State.ABORTED
                        iterator.remove()
                        removed.add(Removed(entry.key, entry.value.value))
                    }
                }
            }
        }
        return removed
    }

    /** A snapshot for the temp-file sweep; sessions may leave the map immediately afterwards. */
    fun values(): List<T> = synchronized(entries) { entries.values.map { it.value } }

    /** Removes everything still open, for WebView teardown. */
    fun closeAll(): List<Removed<T>> {
        val removed = ArrayList<Removed<T>>()
        synchronized(entries) {
            for ((id, entry) in entries) {
                synchronized(entry.lock) {
                    if (entry.state == State.OPEN) {
                        entry.state = State.ABORTED
                        removed.add(Removed(id, entry.value))
                    }
                }
            }
            entries.clear()
        }
        return removed
    }
}
