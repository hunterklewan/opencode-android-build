package ai.opencode.infinite

/**
 * Limits and normalisation for a download that arrives from the web page.
 *
 * The page supplies the filename and MIME type, and both end up in Android's Downloads database
 * and on disk, so neither is trusted. Names are capped in UTF-8 bytes (Android's filesystem limit
 * is 255 bytes and `FileNames.unique` may add " (n)"), MIME types are reduced to a plain
 * `type/subtype`, and the payload is capped before anything is decoded or written.
 */
object DownloadRules {

    /** 200 MiB. Exports and attachments beyond this are not useful on a phone and exhaust the heap. */
    const val MAX_BYTES: Long = 200L * 1024 * 1024

    /**
     * Largest decoded payload accepted in one `append` call. The page sends 256 KiB chunks; this
     * cap stops a compromised or buggy page from making the bridge allocate hundreds of megabytes
     * in a single Base64 decode before the total-size check can run.
     */
    const val MAX_CHUNK_BYTES: Long = 4L * 1024 * 1024

    /** Leaves room for the " (123)" suffix that [FileNames.unique] can append. */
    const val MAX_NAME_BYTES: Int = 180

    private const val MAX_EXTENSION_CHARS = 20

    // RFC 6838 token characters. Parameters such as "; charset=utf-8" are removed before matching.
    private val MIME = Regex("^[a-z0-9][a-z0-9!#$&^_.+-]{0,126}/[a-z0-9][a-z0-9!#$&^_.+-]{0,126}$")

    /** A MIME type safe to hand to MediaStore, or `application/octet-stream`. */
    fun mime(raw: String?): String {
        val value = raw?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        return if (MIME.matches(value)) value else "application/octet-stream"
    }

    /** A display name that cannot escape the download folder or exceed the filesystem limit. */
    fun name(raw: String?): String {
        // A page-supplied `download` attribute is a file name, not a path. Drop directories first
        // so `../../etc/passwd` becomes `passwd`, then make the remainder safe for the filesystem.
        val base = raw.orEmpty().substringAfterLast('/').substringAfterLast('\\')
        val safe = FileNames.sanitize(base)
        val dot = safe.lastIndexOf('.')
        val extension = if (dot in 0 until safe.length - 1) safe.substring(dot + 1) else ""
        val usableExtension = extension.length in 1..MAX_EXTENSION_CHARS
        val suffix = if (usableExtension) ".$extension" else ""
        val stem = if (usableExtension) safe.substring(0, dot) else safe
        val budget = (MAX_NAME_BYTES - suffix.toByteArray(Charsets.UTF_8).size).coerceAtLeast(1)
        val capped = capUtf8(stem, budget).trim().trim('.')
        return (capped + suffix).ifBlank { "download" }
    }

    /** Conservative decoded size for a base64 payload, used before allocating the bytes. */
    fun decodedSize(base64Chars: Int): Long = (base64Chars.coerceAtLeast(0) / 4L) * 3L

    /** True when a chunk of [base64Chars] still fits in [MAX_BYTES] after [currentBytes]. */
    fun fits(currentBytes: Long, base64Chars: Int): Boolean {
        if (currentBytes < 0 || base64Chars < 0) return false
        return currentBytes + decodedSize(base64Chars) <= MAX_BYTES
    }

    /** True when one `append` payload is small enough to decode without risking the heap. */
    fun fitsChunk(base64Chars: Int): Boolean =
        base64Chars >= 0 && decodedSize(base64Chars) <= MAX_CHUNK_BYTES

    /** Whole-percent progress for a download, clamped to 0..100 and 0 when [total] is unknown. */
    fun percent(bytes: Long, total: Long): Int {
        if (total <= 0) return 0
        val done = bytes.coerceIn(0, total)
        if (done == total) return 100
        // Divide in double space: `bytes * 100` overflows Long for a near-Long.MAX_VALUE total.
        return (done.toDouble() * 100.0 / total).toInt().coerceIn(0, 100)
    }

    /** Cuts [value] to at most [maxBytes] UTF-8 bytes without splitting a code point. */
    private fun capUtf8(value: String, maxBytes: Int): String {
        if (value.toByteArray(Charsets.UTF_8).size <= maxBytes) return value
        val out = StringBuilder()
        var bytes = 0
        var index = 0
        while (index < value.length) {
            val codePoint = value.codePointAt(index)
            val text = String(Character.toChars(codePoint))
            val size = text.toByteArray(Charsets.UTF_8).size
            if (bytes + size > maxBytes) break
            out.append(text)
            bytes += size
            index += Character.charCount(codePoint)
        }
        return out.toString()
    }
}
