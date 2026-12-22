package ai.opencode.infinite

import android.net.LocalServerSocket
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.roundToInt
import android.content.Context
import ai.opencode.infinite.runtime.ServerManager
import ai.opencode.infinite.ui.LiveBrowser
import android.os.Process
import android.os.Handler
import android.os.Looper
import java.io.BufferedWriter
import java.io.OutputStreamWriter
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.util.UUID
import kotlin.coroutines.resume

private fun publicPage(value: String) = runCatching {
    val u = URI(value)
    val host = u.host?.lowercase().orEmpty()
    u.scheme == "https" && u.rawUserInfo == null && '.' in host &&
        host.last().isLetter() && !host.endsWith(".localhost") && !host.endsWith(".local")
}.getOrDefault(false)

private suspend fun WebView.js(source: String): String = suspendCancellableCoroutine { cont ->
    evaluateJavascript(source) { if (cont.isActive) cont.resume(it ?: "null") }
}

private class BrowserNotice(val detail: String): Exception()

private suspend fun WebView.readChunks(key: String, maximum: Int, guard: () -> Unit): String {
    val length = js("window['$key']?.length").toIntOrNull() ?: throw BrowserNotice("Result expired")
    if(length !in 1..maximum) throw BrowserNotice("Result too large or empty")
    return buildString {
        for (i in 0 until length step 12000) {
            guard()
            val raw = js("window['$key'].slice($i,${i+12000})")
            append(JSONArray("[$raw]").getString(0))
        }
        guard()
        check(this.length == length)
    }
}

private fun android.content.Context.browserWindow(): android.view.Window? {
    var base: android.content.Context = this
    repeat(12) {
        (base as? android.app.Activity)?.let { return it.window }
        base=(base as? android.content.ContextWrapper)?.baseContext ?: return null
    }
    return null
}

private fun android.graphics.Bitmap.hasBrowserPixels():Boolean {
    var content=0
    for(i in 1..48) for(j in 1..36) {
        val c=getPixel(width*i/49,height*j/37)
        if((c ushr 24)>0 && (c and 0xf8f8f8)!=0 && (c and 0xf8f8f8)!=0xf8f8f8) content++
    }
    return content>=4
}

private suspend fun decodeBrowserPng(png:String):android.graphics.Bitmap? = withContext(Dispatchers.Default) {
    if(!png.startsWith("iVBORw0KGgo"))return@withContext null
    val bytes=android.util.Base64.decode(png,android.util.Base64.DEFAULT)
    val opt=android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds=true }
    android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,opt)
    if(opt.outMimeType!="image/png" || opt.outWidth<=0 || opt.outHeight<=0 || opt.outWidth.toLong()*opt.outHeight>16777216L) return@withContext null
    opt.inJustDecodeBounds=false
    opt.inSampleSize=1
    while(maxOf(opt.outWidth,opt.outHeight)/opt.inSampleSize>2048) opt.inSampleSize*=2
    val frame=android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,opt) ?: return@withContext null
    if(frame.hasBrowserPixels()) frame else { frame.recycle(); null }
}

private fun encodeBrowserFrame(frame:android.graphics.Bitmap):String {
    val output=java.io.ByteArrayOutputStream()
    check(frame.compress(android.graphics.Bitmap.CompressFormat.JPEG,88,output))
    return android.util.Base64.encodeToString(output.toByteArray(),android.util.Base64.NO_WRAP)
}

// Restore only missing black pixels inside the DOM canvas bounds, retaining visible HTML controls.
private fun restoreCanvas(dst:android.graphics.Bitmap, src:android.graphics.Bitmap, bounds:android.graphics.RectF) {
    val w=dst.width
    val h=dst.height
    val area=android.graphics.RectF(bounds.left*w,bounds.top*h,bounds.right*w,bounds.bottom*h)
    if(area.width()<=0 || area.height()<=0)return
    val layer=android.graphics.Bitmap.createBitmap(w,h,android.graphics.Bitmap.Config.ARGB_8888)
    try {
        android.graphics.Canvas(layer).drawBitmap(src,null,area,android.graphics.Paint(2))
        val row=IntArray(w)
        val pixels=IntArray(w)
        for(y in 0 until h) {
            dst.getPixels(row,0,w,0,y,w,1)
            layer.getPixels(pixels,0,w,0,y,w,1)
            for(x in row.indices) if((row[x] and 0xf8f8f8)==0 && (pixels[x] ushr 24)>0) row[x]=pixels[x]
            dst.setPixels(row,0,w,0,y,w,1)
        }
    } finally { layer.recycle() }
}

private fun viewportRect(web:WebView,pane:android.graphics.Rect):android.graphics.Rect? {
    if(!web.isShown || !web.hasWindowFocus() || web.windowVisibility!=android.view.View.VISIBLE || pane.isEmpty)return null
    return android.graphics.Rect(pane)
}

private suspend fun viewportJpeg(web: WebView, window: android.view.Window?, surface: Boolean, layer:android.graphics.Bitmap?=null, bounds:android.graphics.RectF?=null, pane:(()->android.graphics.Rect?)?=null): String? {
    val rect = if(surface) viewportRect(web,pane?.invoke() ?: return null) ?: return null else null
    val scale = minOf(1f, 1600f / maxOf(web.width,web.height))
    val bitmap = android.graphics.Bitmap.createBitmap((web.width*scale).roundToInt().coerceAtLeast(1),
        (web.height*scale).roundToInt().coerceAtLeast(1),android.graphics.Bitmap.Config.ARGB_8888)
    try {
        if (rect!=null && window!=null) {
            val result = kotlin.coroutines.suspendCoroutine<Int> { continuation ->
                try {
                    android.view.PixelCopy.request(window,rect,bitmap,{ code -> continuation.resume(code) },
                        android.os.Handler(android.os.Looper.getMainLooper()))
                } catch (_: IllegalArgumentException) { continuation.resume(-1) }
            }
            if(result!=android.view.PixelCopy.SUCCESS || viewportRect(web,pane?.invoke() ?: return null)!=rect)return null
        } else {
            if(surface)return null
            val canvas = android.graphics.Canvas(bitmap)
            canvas.scale(scale,scale)
            web.draw(canvas)
        }
        return withContext(Dispatchers.Default) {
            if(layer!=null && bounds!=null)restoreCanvas(bitmap,layer,bounds)
            if(!bitmap.hasBrowserPixels()) return@withContext null
            encodeBrowserFrame(bitmap)
        }
    } finally { bitmap.recycle() }
}

// Only the app UID may issue commands. No JavaScript interface on external pages.
private suspend fun servePane(dir: File, session: String, execute: suspend (JSONObject) -> String) = coroutineScope {
    val name = "oc." + UUID.randomUUID()
    val socket = LocalServerSocket(name)
    val marker = File(dir,"browser-$session.socket")
    try {
        dir.mkdirs()
        marker.writeText(name)
        val job = launch(Dispatchers.IO) {
            while (isActive) {
                val peer = try { socket.accept() } catch (_: Exception) { break }
                peer.use {
                    try {
                        if (it.peerCredentials.uid != Process.myUid()) return@use
                        it.soTimeout = 3000
                        val request = JSONObject(it.inputStream.bufferedReader().readLine() ?: return@use)
                        val reply = try {
                            val result = withTimeout(7000) { withContext(Dispatchers.Main) { execute(request) } }
                            JSONObject().put(if(request.optString("action") in listOf("browser_screenshot","browser_canvas_shot")) "image" else "text",result)
                                .put("captureSource",request.optString("_captureSource"))
                        } catch (e: BrowserNotice) {
                            JSONObject().put("error",e.detail)
                        } catch (_: Exception) {
                            JSONObject().put("error","Action unavailable. Check browser_status, wait for load or refresh browser_read IDs.")
                        }
                        it.outputStream.write((reply.toString()+"\n").toByteArray())
                    } catch (_: Exception) { /* Client disconnected */ }
                }
            }
        }
        try { job.join() } finally {
            runCatching { android.system.Os.shutdown(socket.fileDescriptor, android.system.OsConstants.SHUT_RDWR) }
            runCatching { socket.close() }
        }
    } finally {
        runCatching { socket.close() }
        runCatching { if (marker.readText() == name) marker.delete() }
    }
}

// Only creates a pane in the active OpenCode chat. Navigation stays on the session socket.
internal suspend fun WebView.serveBrowserLauncher() {
    try {
        servePane(File(context.filesDir,"vision"),"launcher") { request ->
            val id=request.getString("session")
            require(id.matches(Regex("ses_[a-zA-Z0-9_-]{1,80}")) && request.getString("action")=="launch")
            if(!WebRoutes.isServerPage(url.orEmpty(),ServerManager.currentPort()))
                throw BrowserNotice("Wait for OpenCode to load.")
            if(js("window.ocBrowserTab?.launch('$id')")!="true")
                throw BrowserNotice("Open the requesting chat in OpenCode first.")
            "Opening browser"
        }
    } catch(e: CancellationException) { throw e }
    catch(e: Exception) { Diagnostics.log("browser","launcher unavailable ${e.javaClass.simpleName}") }
}

@Suppress("SetJavaScriptEnabled")
@Composable
private fun BrowserCloseButton(close: () -> Unit) {
    TextButton(onClick=close,modifier=Modifier.width(62.dp).height(38.dp)
        .background(Color(0xff41242c),RoundedCornerShape(8.dp)),
        contentPadding=PaddingValues(0.dp)) {
        Text("× ปิด",color=Color(0xffffc1c1),fontSize=13.sp,maxLines=1)
    }
}


private class LiveBrowserBridge(private val web: WebView, private val client: LiveBrowserClient) {
    @JavascriptInterface
    fun postRpc(json: String) {
        client.fromPage(json) { reply ->
            Handler(Looper.getMainLooper()).post {
                runCatching {
                    web.evaluateJavascript(
                        "window.__ocLiveHost && window.__ocLiveHost(" + JSONObject.quote(reply) + ")",
                        null,
                    )
                }
            }
        }
    }
}

internal class LiveBrowserClient(private val ctx: Context) {
    private val lock = Any()
    private var proc: java.lang.Process? = null
    private var writer: java.io.BufferedWriter? = null
    private var mcpReady = false
    private var initId = -1
    private val nextId = java.util.concurrent.atomic.AtomicInteger(1)
    private val pending = java.util.concurrent.ConcurrentHashMap<Int, Pair<Any, (String) -> Unit>>()
    private val queue = ArrayDeque<String>()

    private fun writeRaw(line: String) {
        val w = writer ?: return
        runCatching {
            w.write(line)
            w.newLine()
            w.flush()
        }
    }

    fun start() {
        synchronized(lock) {
            if (proc != null) return
            val script = LiveBrowser.script(ctx)
            if (!script.isFile) {
                Diagnostics.log("browser", "MCP script missing")
                return
            }
            val pb = ProcessBuilder("/system/bin/sh", script.absolutePath)
            pb.environment().putAll(LiveBrowser.environment(ctx))
            val p = runCatching { pb.start() }.getOrNull() ?: return
            proc = p
            writer = java.io.BufferedWriter(java.io.OutputStreamWriter(p.outputStream, Charsets.UTF_8))
            Thread {
                runCatching {
                    p.errorStream.bufferedReader().forEachLine { line ->
                        if (line.isNotBlank()) Diagnostics.log("browser", "mcp: ${line.take(240)}")
                    }
                }
            }.apply { isDaemon = true; start() }
            Thread { readLoop(p) }.apply { isDaemon = true; start() }
            initId = nextId.getAndIncrement()
            val init = JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", initId)
                .put("method", "initialize")
                .put("params", JSONObject()
                    .put("protocolVersion", "2024-11-05")
                    .put("capabilities", JSONObject())
                    .put("clientInfo", JSONObject()
                        .put("name", "opencode-android-live-browser")
                        .put("version", "1.0")))
            writeRaw(init.toString())
        }
    }

    private fun notReadyResult(): JSONObject = JSONObject()
        .put("content", JSONArray().put(JSONObject()
            .put("type", "text")
            .put("text", "Node.js and Chromium are not installed yet. Run: pkg update && pkg install nodejs chromium")))
        .put("structuredContent", JSONObject()
            .put("ready", false)
            .put("installCmd", "pkg update && pkg install nodejs chromium")
            .put("tabs", JSONArray()))

    fun fromPage(json: String, reply: (String) -> Unit) {
        val msg = runCatching { JSONObject(json) }.getOrNull() ?: return
        val method = msg.optString("method", "")
        if (method.isEmpty()) return
        val id = msg.opt("id")
        if (id == null || id == JSONObject.NULL) {
            if (!method.startsWith("ui/notifications/")) Diagnostics.log("browser", "Ignored notification $method")
            return
        }
        val respond = { result: JSONObject?, error: JSONObject? ->
            val out = JSONObject().put("jsonrpc", "2.0").put("id", id)
            if (error != null) out.put("error", error) else out.put("result", result ?: JSONObject())
            reply(out.toString())
        }
        when {
            method == "ui/initialize" -> respond(JSONObject().put("hostContext", JSONObject().put("theme", "dark")), null)
            method == "ping" -> respond(JSONObject(), null)
            method.startsWith("ui/notifications/") -> {}
            method == "tools/call" -> {
                synchronized(lock) {
                    if (proc == null) {
                        respond(notReadyResult(), null)
                        return
                    }
                    val mcpId = nextId.getAndIncrement()
                    val out = JSONObject()
                        .put("jsonrpc", "2.0")
                        .put("id", mcpId)
                        .put("method", "tools/call")
                        .put("params", msg.optJSONObject("params") ?: JSONObject())
                    pending[mcpId] = Pair(id, reply)
                    val line = out.toString()
                    if (mcpReady) writeRaw(line) else queue.addLast(line)
                }
            }
            else -> respond(null, JSONObject().put("code", -32601).put("message", "Method not found: $method"))
        }
    }

    private fun readLoop(p: java.lang.Process) {
        runCatching {
            p.inputStream.bufferedReader().forEachLine { line ->
                if (line.isBlank()) return@forEachLine
                val msg = runCatching { JSONObject(line) }.getOrNull() ?: return@forEachLine
                val method = msg.optString("method", "")
                if (method.isNotEmpty()) return@forEachLine
                val id = msg.optInt("id", -1)
                if (id < 0) return@forEachLine
                synchronized(lock) {
                    if (id == initId) {
                        initId = -1
                        if (msg.has("error")) {
                            Diagnostics.log("browser", "MCP initialize failed")
                        } else {
                            mcpReady = true
                            writeRaw(JSONObject()
                                .put("jsonrpc", "2.0")
                                .put("method", "notifications/initialized")
                                .put("params", JSONObject())
                                .toString())
                            while (queue.isNotEmpty()) writeRaw(queue.removeFirst())
                        }
                    } else {
                        val pair = pending.remove(id) ?: return@synchronized
                        val out = JSONObject().put("jsonrpc", "2.0").put("id", pair.first)
                        if (msg.has("error")) out.put("error", msg.opt("error"))
                        else out.put("result", msg.opt("result") ?: JSONObject())
                        pair.second(out.toString())
                    }
                }
            }
        }.onFailure {
            Diagnostics.log("browser", "MCP reader stopped: ${it.javaClass.simpleName}")
        }
    }

    fun close() {
        synchronized(lock) {
            mcpReady = false
            initId = -1
            queue.clear()
            pending.clear()
            runCatching { writer?.close() }
            writer = null
            runCatching { proc?.destroy() }
            proc = null
        }
    }
}

@Suppress("SetJavaScriptEnabled")
@Composable
internal fun BrowserPane(session: String, modifier: Modifier, visible: Boolean, floating: Boolean, minimize: () -> Unit, close: () -> Unit, rendererLost: () -> Unit) {
    val ctx = LocalContext.current
    val client = remember(session) { LiveBrowserClient(ctx) }
    DisposableEffect(session) {
        client.start()
        onDispose { client.close() }
    }
    val shim = "<script>(function(){" +
        "window.__ocLivePost=function(m){try{window.OCLiveBridge.postRpc(JSON.stringify(m));}catch(e){}};" +
        "window.__ocLiveHost=function(s){try{var d=typeof s==='string'?JSON.parse(s):s;window.dispatchEvent(new MessageEvent('message',{data:d}));}catch(e){}};" +
        "})();</script>"
    val html = remember(session) {
        runCatching { LiveBrowser.html(ctx).replaceFirst("<head>", "<head>$shim") }.getOrElse {
            "<html><body style='background:#111;color:#eee;font-family:sans-serif;padding:16px'>ไม่พบ Live Browser</body></html>"
        }
    }
    Column(modifier.background(Color(0xff101114))) {
        if (!floating) {
            Row(
                Modifier.fillMaxWidth().height(42.dp).background(Color(0xff17191f)).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Live Browser", color = Color(0xffe6e8ee), fontSize = 13.sp, modifier = Modifier.weight(1f))
                BrowserCloseButton(close)
            }
        }
        AndroidView(
            modifier = Modifier.fillMaxWidth().weight(1f),
            factory = { c ->
                WebView(c).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.mediaPlaybackRequiresUserGesture = false
                    setBackgroundColor(android.graphics.Color.rgb(16, 17, 20))
                    addJavascriptInterface(LiveBrowserBridge(this, client), "OCLiveBridge")
                    webViewClient = object : WebViewClient() {
                        override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                            rendererLost()
                            return true
                        }
                    }
                    loadDataWithBaseURL("https://live-browser.local/", html, "text/html", "utf-8", null)
                }
            },
        )
    }
}

internal fun WebView.bindBrowserSlot(update: (String, BrowserSlot?) -> Unit) {
    if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
    WebViewCompat.addWebMessageListener(this, "OCBrowserSlot", setOf("*")) { _, msg, origin, main, _ ->
        if (main && WebRoutes.isServerPage(origin.toString(), ServerManager.currentPort())) {
            runCatching {
                val event = JSONObject(msg.data.orEmpty())
                val session = event.optString("session")
                require(session.matches(Regex("ses_[a-zA-Z0-9_-]{1,80}")))
                when(event.getString("state")) {
                    "pause" -> update(session,BrowserSlot(0f,0f,0f,0f))
                    "close" -> update(session,null)
                    "show" -> {
                        val bounds = event.getJSONArray("rect")
                        fun edge(i: Int) = bounds.getDouble(i).toFloat().also { require(it in 0f..1f) }
                        val portrait = event.optBoolean("floating") || (height > width || resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT) && event.optBoolean("portrait")
                        update(session,BrowserSlot(edge(0),edge(1),edge(2),edge(3),portrait))
                    }
                    else -> Unit
                }
            }
        }
    }
}

// Measure only the tab. An invalid or transient full-screen rectangle must never cover chat.
@Composable
internal fun BrowserTab(session: String, slot: BrowserSlot, minimize: () -> Unit, close: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val density=LocalDensity.current
        val floating=slot.visible && slot.portrait
        var docked by remember { mutableStateOf(false) }
        var origin by remember { mutableStateOf(Offset(.10f,.12f)) }
        var extent by remember { mutableStateOf(Offset(.86f,.50f)) }
        val bar=with(density){36.dp.roundToPx()}
        val minW=with(density){300.dp.roundToPx()}.coerceAtMost(w)
        val minH=with(density){235.dp.roundToPx()}.coerceAtMost(h)
        val fw=(extent.x*w).roundToInt().coerceIn(minW,w)
        val fh=(extent.y*h).roundToInt().coerceIn(minH,h)
        val left=(origin.x*w).roundToInt().coerceIn(0,w-fw)
        val top=(origin.y*h).roundToInt().coerceIn(0,h-fh)
        val x=if(floating) left else (slot.left*w).roundToInt()
        val y=if(floating) top+bar else (slot.top*h).roundToInt()
        val width=if(floating) fw else (slot.right*w).roundToInt()-x
        val height=if(floating) fh-bar else (slot.bottom*h).roundToInt()-y
        val shown=slot.visible && width>0 && height>0 && !(floating && docked)
        var lastSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
        if (shown) SideEffect { lastSize = androidx.compose.ui.unit.IntSize(width,height) }
        val pageWidth = if (shown) width else lastSize.width.coerceAtLeast(1)
        val pageHeight = if (shown) height else lastSize.height.coerceAtLeast(1)
        val size = with(density) {
            Modifier.absoluteOffset { if (shown) IntOffset(x,y) else IntOffset(w+pageWidth+1,0) }
                .requiredSize(pageWidth.toDp(), pageHeight.toDp()).clipToBounds()
        }
        LaunchedEffect(shown) {
            Diagnostics.log("browser","shown=$shown tab=${width}x$height at $x,$y host=${w}x$h")
        }
        var generation by remember { mutableIntStateOf(0) }
        val browserContext=LocalContext.current
        val forget:()->Unit={
            browserContext.getSharedPreferences("browser-return",0).edit().remove(session).apply()
            close()
        }
        key(generation) {
            BrowserPane(session,size,shown,floating,if(floating) ({ docked=true }) else minimize,forget) { generation++ }
        }
        if(floating && docked) {
            Column(Modifier.align(Alignment.CenterEnd).background(Color(0xff142033),RoundedCornerShape(10.dp))) {
                Button(onClick={docked=false},modifier=Modifier.width(62.dp),contentPadding=PaddingValues(0.dp)){ Text("‹ เว็บ") }
                BrowserCloseButton(forget)
            }
        } else if(floating && shown) {
            Row(Modifier.absoluteOffset { IntOffset(left,top) }.size(with(density){fw.toDp()},36.dp)
                .background(Color(0xff21334a),RoundedCornerShape(topStart=10.dp,topEnd=10.dp)),
                verticalAlignment=Alignment.CenterVertically) {
                Text("⠿  Live Browser",color=Color.White,fontSize=13.sp,
                    modifier=Modifier.weight(1f).fillMaxHeight().pointerInput(w,h,fw,fh){
                        detectDragGestures { change,d ->
                            change.consume()
                            origin=Offset((origin.x*w+d.x).coerceIn(0f,(w-fw).toFloat())/w,
                                (origin.y*h+d.y).coerceIn(0f,(h-fh).toFloat())/h)
                        }
                    }.padding(8.dp))
                TextButton(onClick={docked=true},contentPadding=PaddingValues(0.dp)){Text("ซ่อน")}
                BrowserCloseButton(forget)
            }
            Box(Modifier.absoluteOffset { IntOffset(left+fw-bar,top+fh-bar) }.size(36.dp)
                .background(Color(0xcc21334a),RoundedCornerShape(topStart=12.dp))
                .pointerInput(w,h,left,top) {
                    detectDragGestures { change,d ->
                        change.consume()
                        extent=Offset((extent.x*w+d.x).coerceIn(minW.toFloat(),(w-left).toFloat())/w,
                            (extent.y*h+d.y).coerceIn(minH.toFloat(),(h-top).toFloat())/h)
                    }
                },contentAlignment=Alignment.Center){ Text("◢",color=Color.White) }
        }
    }
}

internal fun clearBrowserImages(files:File, all:Boolean=false):Int {
    val dir=File(files,"vision/capture-cache")
    if(!dir.isDirectory || java.nio.file.Files.isSymbolicLink(dir.toPath())) return 0
    val cutoff=System.currentTimeMillis()-3600000L
    val pattern=Regex("[a-f0-9]{32}[.]jpg")
    return dir.listFiles()?.count { file ->
        pattern.matches(file.name) && file.isFile && (all || file.lastModified()<cutoff) && file.delete()
    } ?: 0
}
