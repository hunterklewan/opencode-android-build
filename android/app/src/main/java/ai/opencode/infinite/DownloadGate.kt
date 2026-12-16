package ai.opencode.infinite

/**
 * A fixed-size permit pool shared by every download path.
 *
 * A blob from the page and a `Content-Disposition` response both copy bytes on a worker, so they
 * draw from the same limit. [tryAcquire] never queues and never blocks: a caller that cannot get a
 * permit must fail immediately with a visible message. [release] is idempotent at the bottom so a
 * double abort cannot shrink the pool.
 */
class DownloadGate(private val limit: Int) {
    init {
        require(limit > 0) { "download limit must be positive" }
    }

    private var active = 0

    fun tryAcquire(): Boolean = synchronized(this) {
        if (active >= limit) {
            false
        } else {
            active++
            true
        }
    }

    fun release() {
        synchronized(this) {
            if (active > 0) active--
        }
    }

    fun activeCount(): Int = synchronized(this) { active }
}
