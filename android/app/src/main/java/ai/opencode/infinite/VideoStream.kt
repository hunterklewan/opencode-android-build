package ai.opencode.infinite

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.concurrent.atomic.AtomicReference

internal fun videoRange(header:String?, length:Long):LongRange? {
    if(length<=0) return null
    if(header==null) return 0L until length
    val parts=Regex("bytes=([0-9]*)-([0-9]*)",RegexOption.IGNORE_CASE).matchEntire(header.trim()) ?: return null
    val (a,b)=parts.destructured
    if(a.isEmpty()) {
        val count=b.toLongOrNull() ?: return null
        return if(count>0) (length-count).coerceAtLeast(0L) until length else null
    }
    val start=a.toLongOrNull() ?: return null
    val end=if(b.isEmpty()) length-1 else (b.toLongOrNull() ?: return null).coerceAtMost(length-1)
    return if(start<=end) start..end else null
}

internal fun playbackMime(extension:String):String? = when(extension.lowercase()) {
    "mp4","m4v" -> "video/mp4"
    "webm" -> "video/webm"
    "mp3" -> "audio/mpeg"
    "wav" -> "audio/wav"
    "ogg","oga","opus" -> "audio/ogg"
    "m4a" -> "audio/mp4"
    "flac" -> "audio/flac"
    "aac" -> "audio/aac"
    else -> null
}

// A user gesture issues a random capability for just one local media file. No HTTP listener or disk cache.
internal class VideoStream {
    private data class Clip(val path:String,val file:File,val mime:String)
    private val current=AtomicReference<Clip?>(null)
    fun clear() { current.set(null) }
    fun grant(file:File):String {
        val path="/__oc_video/"+BridgeNonce.create()
        val mime=requireNotNull(playbackMime(file.extension))
        current.set(Clip(path,file,mime))
        return path
    }
    fun serve(request:WebResourceRequest):WebResourceResponse? {
        val path=request.url.path ?: return null
        if(!path.startsWith("/__oc_video/")) return null
        fun fail(code:Int)=WebResourceResponse("text/plain", "utf-8",code,"Unavailable",mapOf("Cache-Control" to "no-store"),null)
        val clip=current.get() ?: return fail(404)
        if(clip.path!=path || request.isForMainFrame || request.method !in listOf("GET","HEAD")) return fail(403)
        return try {
            val f=clip.file
            if(f.canonicalFile!=f || !f.isFile) return fail(404)
            val length=f.length()
            val header=request.requestHeaders.entries.firstOrNull { it.key.equals("range",true) }?.value
            val range=videoRange(header,length) ?: return fail(416)
            val count=range.last-range.first+1
            val headers=mutableMapOf("Cache-Control" to "no-store","Accept-Ranges" to "bytes",
                "Content-Length" to count.toString(),"X-Content-Type-Options" to "nosniff")
            if(header!=null) headers["Content-Range"]="bytes ${range.first}-${range.last}/$length"
            val data=if(request.method=="HEAD") null else object:InputStream() {
                private val source=FileInputStream(f).apply { channel.position(range.first) }
                private var left=count
                override fun read():Int {
                    if(left<=0) return -1
                    left--
                    return source.read()
                }
                override fun read(bytes:ByteArray,offset:Int,len:Int):Int {
                    if(len==0) return 0
                    if(left<=0) return -1
                    val n=source.read(bytes,offset,minOf(len.toLong(),left).toInt())
                    if(n>0) left-=n
                    return n
                }
                override fun available()=minOf(left,Int.MAX_VALUE.toLong()).toInt()
                override fun close()=source.close()
            }
            WebResourceResponse(clip.mime,null,if(header==null) 200 else 206,
                if(header==null) "OK" else "Partial Content",headers,data)
        } catch(_:Exception) { fail(404) }
    }
}
