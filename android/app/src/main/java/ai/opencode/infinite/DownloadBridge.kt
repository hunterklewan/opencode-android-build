package ai.opencode.infinite

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import android.widget.Toast
import androidx.annotation.RequiresApi
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

/**
 * Saves a file the web UI offered as a download.
 *
 * A WebView silently ignores `<a download>` when the href is a blob: or data: URL, so Export
 * session, attachment downloads and plugin file saves all looked like dead buttons. The injected
 * page script streams those blobs here in chunks, which keeps the largest allocation at one chunk
 * instead of a base64 copy of the whole file.
 *
 * [isAllowed] and [nonce] are checked on every call: `addJavascriptInterface` exposes the object to
 * every frame in the WebView, including remote iframes, and the activity's origin check only sees
 * the top-level page. A child frame does not know the per-WebView nonce, so it cannot write files.
 */
class DownloadBridge(
    context: Context,
    private val nonce: String,
    private val isAllowed: () -> Boolean = { true },
    private val onReload: () -> Unit = {},
    private val notifier: DownloadNotifier = DownloadNotifier(context),
) {
    private val app = context.applicationContext

    private val sessions = DownloadSessions<Pending>(STALE_MS)
    // Serialises `begin` against WebView teardown. Without it, a `begin` that had just taken a
    // permit could add its session after `close()` had already drained the map, leaking both the
    // permit and the temp file.
    private val lifecycle = Any()
    private var closed = false
    // Pre-Q publishing has no database to resolve duplicate names, so pick the target and write it
    // under one lock. Two concurrent finishes used to choose the same free name and overwrite it.
    private val publishLock = Any()
    private val tempDir: File by lazy {
        File(app.cacheDir, "downloads").apply { mkdirs() }
    }

    private class Pending(
        val name: String,
        val mime: String,
        val temp: File,
        val total: Long,
    ) {
        val stream = FileOutputStream(temp)
        var bytes: Long = 0
        var notified = false
    }

    private sealed interface AppendResult {
        data class Written(val pending: Pending) : AppendResult
        object TooLarge : AppendResult
    }

    /**
     * Ask the app to reload the page with the auth token re-applied. The service-worker cleanup in
     * the injected script used to call `location.reload()`, which comes back unauthenticated and
     * shows "Connect to a server" because the web app keeps the token in memory only.
     */
    @JavascriptInterface
    fun reload(nonce: String) {
        if (!trusted(nonce)) return
        Handler(Looper.getMainLooper()).post { onReload() }
    }

    /** Starts a chunked download and returns its id, or `!reason` when it cannot start. */
    @JavascriptInterface
    fun begin(name: String, mime: String, nonce: String): String = beginInternal(name, mime, -1, nonce)

    /** Same, with the blob size so a large transfer can show real progress. */
    @JavascriptInterface
    fun beginSized(name: String, mime: String, total: Long, nonce: String): String =
        beginInternal(name, mime, total, nonce)

    private fun beginInternal(name: String, mime: String, total: Long, nonce: String): String {
        if (!trusted(nonce)) return "!not allowed"
        if (total > DownloadRules.MAX_BYTES) {
            return "!file is larger than ${DownloadRules.MAX_BYTES / (1024 * 1024)} MB"
        }
        return synchronized(lifecycle) {
            if (closed) {
                "!not allowed"
            } else {
                cleanupStale()
                startLocked(name, mime, total)
            }
        }
    }

    /** Runs with [lifecycle] held; the temp file cannot outlive a concurrent [close]. */
    private fun startLocked(name: String, mime: String, total: Long): String {
        if (!DownloadRuntime.gate.tryAcquire()) {
            // The bridge returns `!reason` for the page's console; the toast is the part the user
            // actually sees when a fifth download is rejected.
            toast("Too many downloads at once. Try again when one finishes.")
            return "!too many downloads"
        }
        var pending: Pending? = null
        return try {
            val temp = File.createTempFile("oci-download-", ".part", tempDir)
            val created = try {
                Pending(
                    name = DownloadRules.name(name),
                    mime = DownloadRules.mime(mime),
                    temp = temp,
                    total = total.takeIf { it > 0 } ?: -1,
                )
            } catch (t: Throwable) {
                // The stream is opened by Pending; a failure here must not leave the temp behind.
                temp.delete()
                throw t
            }
            pending = created
            val id = UUID.randomUUID().toString()
            sessions.add(id, created)
            if (created.total >= DownloadNotifier.MIN_BYTES) {
                created.notified = true
                runCatching { notifier.start(id, created.name, created.total) }
            }
            id
        } catch (t: Throwable) {
            pending?.let {
                runCatching { it.stream.close() }
                it.temp.delete()
            }
            DownloadRuntime.gate.release()
            "!${reason(t)}"
        }
    }

    /** Appends one base64 chunk. Returns `ok` or `!reason`; a failed session is discarded. */
    @JavascriptInterface
    fun append(id: String, data: String, nonce: String): String {
        if (!trusted(nonce)) return "!not allowed"
        // Reject an oversized chunk before allocating its decoded bytes; the running total is
        // checked again inside the session lock below.
        if (!DownloadRules.fitsChunk(data.length)) {
            abort(id, nonce)
            return "!chunk is larger than ${DownloadRules.MAX_CHUNK_BYTES / (1024 * 1024)} MB"
        }
        if (!DownloadRules.fits(0, data.length)) {
            abort(id, nonce)
            return "!file is larger than ${DownloadRules.MAX_BYTES / (1024 * 1024)} MB"
        }
        val bytes = try {
            Base64.decode(data, Base64.DEFAULT)
        } catch (t: Throwable) {
            abort(id, nonce)
            return "!invalid chunk"
        }
        val result = try {
            sessions.write(id) { pending ->
                if (pending.bytes + bytes.size > DownloadRules.MAX_BYTES) {
                    AppendResult.TooLarge
                } else {
                    pending.stream.write(bytes)
                    pending.bytes += bytes.size
                    AppendResult.Written(pending)
                }
            }
        } catch (t: Throwable) {
            abort(id, nonce)
            return "!${reason(t)}"
        }
        return when (result) {
            DownloadSessions.Write.Missing -> "!unknown download"
            DownloadSessions.Write.Closed -> "!download finished"
            is DownloadSessions.Write.Done -> when (val appended = result.value) {
                AppendResult.TooLarge -> {
                    abort(id, nonce)
                    "!file is larger than ${DownloadRules.MAX_BYTES / (1024 * 1024)} MB"
                }
                is AppendResult.Written -> {
                    val pending = appended.pending
                    if (pending.notified) {
                        notifier.progress(id, pending.name, pending.bytes, pending.total)
                    }
                    "ok"
                }
            }
        }
    }

    /** Publishes the file to Downloads/OpenCode and returns the user-facing result. */
    @JavascriptInterface
    fun finish(id: String, nonce: String): String {
        if (!trusted(nonce)) return "!not allowed"
        // `finish` removes the session atomically: cleanup and abort can no longer claim it while
        // the stream is being closed and the file is published.
        val pending = sessions.finish(id) ?: return "!unknown download"
        val message = try {
            pending.stream.flush()
            pending.stream.close()
            if (pending.bytes > DownloadRules.MAX_BYTES) {
                throw IllegalStateException("file is too large")
            }
            val location = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                saveToMediaStore(pending.name, pending.mime, pending.temp)
            } else {
                saveToPublicDownloads(pending.name, pending.temp)
            }
            "Saved to $location"
        } catch (t: Throwable) {
            "Could not save the file: ${reason(t)}"
        } finally {
            runCatching { pending.stream.close() }
            pending.temp.delete()
            DownloadRuntime.gate.release()
        }
        if (pending.notified) {
            notifier.finish(
                id,
                pending.name,
                if (message.startsWith("Saved")) message else "Download failed",
            )
        }
        toast(message)
        return message
    }

    /** Drops a partial download. The page calls this when a read or append fails. */
    @JavascriptInterface
    fun abort(id: String, nonce: String) {
        if (!trusted(nonce)) return
        sessions.abort(id)?.let { discard(id, it) }
    }

    /**
     * Small, single-call variant kept for API compatibility. The page uses the chunked path for
     * every real blob; this still caps the payload before decoding it.
     */
    @JavascriptInterface
    fun save(name: String, mime: String, data: String, nonce: String) {
        if (!trusted(nonce)) return
        if (!DownloadRules.fitsChunk(data.length) || !DownloadRules.fits(0, data.length)) {
            toast("Could not save the file: larger than ${DownloadRules.MAX_BYTES / (1024 * 1024)} MB")
            return
        }
        val id = begin(name, mime, nonce)
        if (id.startsWith("!")) {
            toast("Could not save the file: ${id.removePrefix("!")}")
            return
        }
        val result = append(id, data, nonce)
        if (result == "ok") {
            finish(id, nonce)
        } else {
            abort(id, nonce)
            toast("Could not save the file: ${result.removePrefix("!")}")
        }
    }

    /** Aborts everything still open. Called when the WebView is destroyed or the renderer dies. */
    fun close() {
        val removed = synchronized(lifecycle) {
            closed = true
            sessions.closeAll()
        }
        for (session in removed) discard(session.id, session.value)
    }

    /**
     * Saves a download the WebView routed through `DownloadListener`, where the bytes come from
     * the local server rather than a blob. The native caller has already checked the origin; the
     * payload is streamed and capped, and the result is returned for the caller to report.
     */
    fun saveStream(name: String, mime: String, input: InputStream, declaredLength: Long): String {
        if (declaredLength > DownloadRules.MAX_BYTES) {
            return "Could not save the file: larger than ${DownloadRules.MAX_BYTES / (1024 * 1024)} MB"
        }
        val safeName = DownloadRules.name(name)
        val safeMime = DownloadRules.mime(mime)
        val temp = try {
            File.createTempFile("oci-download-", ".part", tempDir)
        } catch (t: Throwable) {
            return "Could not save the file: ${reason(t)}"
        }
        val id = UUID.randomUUID().toString()
        var tracked = declaredLength >= DownloadNotifier.MIN_BYTES
        if (tracked) notifier.start(id, safeName, declaredLength)
        var outcome = ""
        try {
            var total = 0L
            temp.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > DownloadRules.MAX_BYTES) {
                        throw IllegalStateException("larger than ${DownloadRules.MAX_BYTES / (1024 * 1024)} MB")
                    }
                    output.write(buffer, 0, read)
                    // An unknown-length response can still grow past the threshold; start the
                    // notification late rather than showing an indeterminate one for every file.
                    if (!tracked && total >= DownloadNotifier.MIN_BYTES) {
                        tracked = true
                        notifier.start(id, safeName, declaredLength)
                    }
                    if (tracked) notifier.progress(id, safeName, total, declaredLength)
                }
            }
            val location = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                saveToMediaStore(safeName, safeMime, temp)
            } else {
                saveToPublicDownloads(safeName, temp)
            }
            outcome = "Saved to $location"
        } catch (t: Throwable) {
            outcome = "Could not save the file: ${reason(t)}"
        } finally {
            temp.delete()
            if (tracked) {
                notifier.finish(id, safeName, if (outcome.startsWith("Saved")) outcome else "Download failed")
            }
        }
        return outcome
    }

    private fun trusted(nonce: String): Boolean {
        if (!MessageDigest.isEqual(nonce.toByteArray(), this.nonce.toByteArray())) return false
        return try {
            isAllowed()
        } catch (_: Throwable) {
            false
        }
    }

    /** Releases a session removed by finish, abort, cleanup or WebView teardown. */
    private fun discard(id: String, pending: Pending) {
        runCatching { pending.stream.close() }
        pending.temp.delete()
        if (pending.notified) notifier.cancel(id)
        DownloadRuntime.gate.release()
    }

    /** A page that navigates away mid-download would otherwise leave its temp file behind. */
    private fun cleanupStale() {
        val cutoff = System.currentTimeMillis() - STALE_MS
        for (removed in sessions.cleanup()) discard(removed.id, removed.value)
        val live = sessions.values().map { it.temp.name }.toSet()
        tempDir.listFiles()?.forEach { file ->
            if (file.name !in live && file.lastModified() < cutoff) file.delete()
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveToMediaStore(name: String, mime: String, source: File): String {
        val saved = MediaStorePublisher(AndroidMediaStore(app.contentResolver)).publish(
            name = name,
            mime = mime,
            relativePath = "${Environment.DIRECTORY_DOWNLOADS}/OpenCode",
            source = source.inputStream(),
        )
        return "Downloads/OpenCode/$saved"
    }

    /**
     * MediaStore binding for [MediaStorePublisher]. The pending flag is cleared by [publish]; a
     * zero-row update is a failed publish, not a saved file.
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    private class AndroidMediaStore(
        private val resolver: android.content.ContentResolver,
    ) : MediaStorePublisher.Store<android.net.Uri> {
        override fun insert(name: String, mime: String, relativePath: String): android.net.Uri? =
            resolver.insert(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                },
            )

        override fun open(target: android.net.Uri): java.io.OutputStream? =
            resolver.openOutputStream(target)

        override fun publish(target: android.net.Uri): Int =
            resolver.update(
                target,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null,
            )

        override fun delete(target: android.net.Uri) {
            resolver.delete(target, null, null)
        }

        override fun displayName(target: android.net.Uri): String? =
            resolver.query(target, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
    }

    private fun saveToPublicDownloads(name: String, source: File): String = synchronized(publishLock) {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "OpenCode")
        if (!dir.exists() && !dir.mkdirs()) throw IllegalStateException("Could not create $dir")
        val target = FileNames.unique(dir, name)
        // Write beside the target and rename, so a failure never leaves a half-written file with
        // the final name in the user's Downloads folder.
        val part = File(dir, ".${target.name}.part")
        try {
            part.delete()
            source.inputStream().use { input -> part.outputStream().use { output -> copy(input, output) } }
            if (!part.renameTo(target)) {
                part.inputStream().use { input -> target.outputStream().use { output -> copy(input, output) } }
                part.delete()
            }
        } catch (t: Throwable) {
            part.delete()
            target.delete()
            throw t
        }
        MediaScannerConnection.scanFile(app, arrayOf(target.absolutePath), null, null)
        target.absolutePath
    }

    private fun copy(input: InputStream, output: java.io.OutputStream) {
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            output.write(buffer, 0, read)
        }
    }

    private fun toast(message: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(app, message, Toast.LENGTH_LONG).show()
        }
    }

    private fun reason(t: Throwable): String = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName

    private companion object {
        const val STALE_MS = 10 * 60 * 1000L
    }
}
