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
import ai.opencode.infinite.runtime.ServerManager
import android.os.Process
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

@Composable
internal fun BrowserPane(session: String, modifier: Modifier, visible: Boolean, floating: Boolean, minimize: () -> Unit, close: () -> Unit, rendererLost: () -> Unit) {
    val ctx = LocalContext.current
    val cleanupScope = rememberCoroutineScope()
    var cleanupMessage by remember { mutableStateOf("") }
    LaunchedEffect(cleanupMessage) {
        if(cleanupMessage.isNotEmpty()) { delay(3000); cleanupMessage="" }
    }
    val zoomSteps=remember { listOf(40,50,60,75,85,100) }
    var fit by remember { mutableStateOf(true) }
    var zoom by remember { mutableIntStateOf(100) }
    var compact by remember { mutableStateOf(false) }
    val paneRect=remember { android.graphics.Rect() }
    val paneBounds:()->android.graphics.Rect? = { if(!paneRect.isEmpty) paneRect else null }
    val bookmarks=remember { ctx.getSharedPreferences("browser-return",0) }
    val restore=remember(session){bookmarks.getString(session,"").orEmpty()}
    var address by remember { mutableStateOf(restore) }
    val moves=remember { mutableListOf<Pair<String,Long>>() }
    var recording by remember { mutableStateOf(false) }
    val failures=remember { ArrayDeque<String>() }
    var loading by remember { mutableStateOf(false) }
    var devTools by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf("Status") }
    var privateInput by remember { mutableStateOf(false) }
    val devScript=remember { ctx.assets.open("browser-devtools.js").bufferedReader().use { it.readText() } }
    val qa=remember { ctx.assets.open("browser-qa.js").bufferedReader().use { it.readText() } }
    var enabled by remember { mutableStateOf(false) }
    val control=remember { ctx.getSharedPreferences("browser-control",0) }
    fun setStopped(value:Boolean) {
        control.edit().apply { if(value)putBoolean(session,true) else remove(session) }.apply()
    }
    var background by remember { mutableStateOf(true) }
    var approved by remember { mutableStateOf("") }
    val rawEvents = remember { ArrayDeque<String>() }
    val canvasScript = remember { ctx.assets.open("browser-canvas.js").bufferedReader().use { it.readText() } }
    val cacheReader = remember { ctx.assets.open("browser-cache.js").bufferedReader().use { it.readText() } }
    val tapProbe = remember { ctx.assets.open("browser-tap.js").bufferedReader().use { it.readText() } }
    val network = remember { ctx.assets.open("browser-network.js").bufferedReader().use { it.readText() } }
    val game = remember { ctx.assets.open("browser-game.js").bufferedReader().use { it.readText() } }
    fun local(value: String) = testOrigin(value, ServerManager.currentPort())
    fun validPage(value: String): Boolean {
        val origin = local(value)
        return publicPage(value) || (origin != null && (origin == approved || origin == "http://127.0.0.1:8082"))
    }
    var allowGame by remember { mutableStateOf(false) }
    val events = remember { ArrayDeque<String>() }
    val probe = remember { ctx.assets.open("browser-probe.js").bufferedReader().use { it.readText() } }
    val shown by rememberUpdatedState(visible)
    var cursor by remember { mutableStateOf<Offset?>(null) }
    var warning by remember { mutableStateOf("") }
    var shotView by remember { mutableStateOf("") }
    val viewSignature="(()=>{const v=visualViewport;return [innerWidth,innerHeight,scrollX,scrollY,v?.scale,v?.offsetLeft,v?.offsetTop,v?.width,v?.height,performance.timeOrigin]})()"
    var shotSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    var lastCapture by remember { mutableStateOf("none") }
    var epoch by remember { mutableIntStateOf(0) }
    val script = remember { ctx.assets.open("browser-agent.js").bufferedReader().use { it.readText() } }
    val host = LocalView.current
    var started by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf("") }
    val instance = remember { lazy {
        WebView(ctx).apply {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE))
                WebViewCompat.setProfile(this,"Browser_$session")
            setBackgroundColor(android.graphics.Color.WHITE)
            isFocusable=true
            isFocusableInTouchMode=true
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                    val level = message.messageLevel()
                    if(privateInput)return true
                    if (allowGame && approved.isNotEmpty() && local(this@apply.url.orEmpty()) == approved) {
                        if(rawEvents.size>=30)rawEvents.removeFirst()
                        rawEvents.addLast("$level:${message.lineNumber()} "+LogRedaction.redact(message.message().take(280)))
                    }
                    if (level == ConsoleMessage.MessageLevel.ERROR || level == ConsoleMessage.MessageLevel.WARNING) {
                        val category = listOf("TypeError","ReferenceError","SyntaxError","RangeError","WebGPU","WebGL","CORS","Content Security Policy")
                            .firstOrNull { message.message().contains(it,true) } ?: "Other"
                        if (events.size >= 32) events.removeFirst()
                        events.addLast("$level $category line=${message.lineNumber()}")
                    }
                    return true
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) =
                    r.isForMainFrame && !validPage(r.url.toString())
                override fun onPageStarted(v: WebView, url: String, icon: android.graphics.Bitmap?) {
                    failure = ""
                    lastCapture = "none"
                    moves.clear()
                    recording=false
                    events.clear()
                    rawEvents.clear()
                    if(local(url)!=approved) { approved=""; allowGame=false }
                    epoch++
                    cursor = null
                    address = url
                    loading = true
                    warning = ""
                }
                override fun onPageFinished(v: WebView, url: String) {
                    if (url == v.url) {
                        address = url
                        loading = false
                        if(!privateInput && failure.isEmpty() && (publicPage(url)||local(url)!=null)) {
                            val uri=android.net.Uri.parse(url)
                            val site=uri.buildUpon().path("/").clearQuery().fragment(null).build().toString()
                            val edit=bookmarks.edit()
                            if(bookmarks.all.size>=40 && !bookmarks.contains(session))bookmarks.all.keys.firstOrNull()?.let { edit.remove(it) }
                            edit.putString(session,site).apply()
                        }
                    }
                }
                override fun onReceivedHttpError(v:WebView,r:WebResourceRequest,response:WebResourceResponse) {
                    if(!privateInput) {
                        if(failures.size>=40)failures.removeFirst()
                        failures.addLast("${r.method} ${response.statusCode} ${r.url.host?.take(100)} ${if(r.isForMainFrame) "page" else "resource"}")
                    }
                }
                override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                    if (r.isForMainFrame) {
                        failure = "เปิดเว็บไม่ได้ (รหัส ${e.errorCode})"
                        loading = false
                        Diagnostics.log("browser","load error=${e.errorCode}")
                    }
                }
                override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean {
                    enabled = false
                    Diagnostics.log("browser","renderer gone crash=${detail.didCrash()} priority=${detail.rendererPriorityAtExit()}")
                    rendererLost()
                    return true
                }
            }
        }
    } }
    fun requestPrivateInput() {
        val page=instance.value
        setStopped(true)
        enabled=false
        page.evaluateJavascript("($devScript)('stop')",null)
        privateInput=true
        devTools=false
        moves.clear()
        recording=false
        allowGame=false
        rawEvents.clear()
        cursor=null
        page.requestFocus()
        page.evaluateJavascript("($qa)('browser_private_input')") {
            if(privateInput && page.isAttachedToWindow && shown) {
                val keyboard=ctx.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
                keyboard.showSoftInput(page,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }
    fun navigate(url: String) {
        require(validPage(url))
        address = url
        warning = ""
        failure = ""
        try {
            val view = instance.value
            started = true
            loading = true
            view.loadUrl(url)
        } catch (e: RuntimeException) {
            loading = false
            failure = "เปิด WebView ไม่ได้"
            Diagnostics.log("browser","open error=${e.javaClass.simpleName}")
        }
    }
    fun back() {
        if (started && instance.value.canGoBack()) instance.value.goBack() else minimize()
    }
    DisposableEffect(instance) { onDispose {
        if (instance.isInitialized()) {
            val web = instance.value
            (web.parent as? android.view.ViewGroup)?.removeView(web)
            web.destroy()
        }
    } }
    LaunchedEffect(visible, started, enabled, background) {
        if (!visible) cursor = null
        if (started) {
            val web = instance.value
            // Keep tiles only for an attached, minimized AI pane.
            web.settings.offscreenPreRaster = !visible && enabled && background
            if (visible || (enabled && background)) web.onResume() else {
                web.clearFocus()
                web.onPause()
            }
        }
    }
    fun paneVisible()=shown && host.isShown && host.windowVisibility==android.view.View.VISIBLE &&
        (!started || (instance.value.isAttachedToWindow && instance.value.isShown && !paneRect.isEmpty))
    fun pageAvailable()=started && !loading && failure.isEmpty() && instance.value.width>0 && instance.value.height>0
    BackHandler(enabled = visible) { if(devTools)devTools=false else back() }
    LaunchedEffect(enabled, privateInput, started, loading, epoch, failure) {
        if (!enabled) cursor = null
        if (started && !loading) {
            val page=instance.value
            val observe=enabled && !privateInput && failure.isEmpty() && validPage(page.url.orEmpty())
            if(observe) page.evaluateJavascript("($devScript)('start')",null)
            else page.evaluateJavascript("($devScript)('stop')",null)
        }
    }
    LaunchedEffect(Unit) {
        try {
            servePane(File(ctx.filesDir,"vision"),session) { request ->
                val action = request.getString("action")
                fun foreground() = paneVisible()
                fun ready() = !privateInput && browserAllowed(enabled, background, foreground())
                if(action=="browser_status") {
                    val available=ready() && pageAvailable()
                    val mode=when {
                        privateInput -> "manual_login"
                        !enabled -> "ai_disabled"
                        !started -> "open_url"
                        loading -> "loading"
                        failure.isNotEmpty() -> "page_error"
                        !ready() -> "paused"
                        !available -> "layout_pending"
                        foreground() -> "visible"
                        else -> "background_ready"
                    }
                    return@servePane JSONObject()
                    .put("mode",mode).put("windowFocused",host.hasWindowFocus())
                    .put("pageReady",available).put("canDrag",available && foreground() && allowGame)
                    .put("networkEnabled",available && validPage(instance.value.url.orEmpty()))
                    .put("gameEnabled",allowGame && started && approved.isNotEmpty() && local(instance.value.url.orEmpty())==approved)
                    .put("sessionSuffix",session.takeLast(6))
                    .put("privateInput",privateInput).put("enabled",enabled).put("visible",shown).put("foreground",foreground()).put("background",background).put("ready",ready())
                    .put("loading",loading).put("started",started)
                    .put("lastCapture",lastCapture).put("fitScreen",fit).put("zoomPercent",if(fit) 0 else zoom)
                    .put("viewportWidth",if(started) instance.value.width else 0)
                    .put("viewportHeight",if(started) instance.value.height else 0)
                    .put("capture",available).toString()
                }
                if(privateInput)throw BrowserNotice("Manual login active. Wait for the user to resume AI.")
                if(action=="browser_open" && !enabled && !control.getBoolean(session,false)){
                    if(!validPage(request.getString("url"))) throw BrowserNotice("Use HTTPS or an approved local test address.")
                    enabled=true
                }
                if(!enabled) throw BrowserNotice("AI paused or browser idle. Use browser_open, or resume AI manually if stopped.")
                if(!ready()) throw BrowserNotice("Browser paused. Restore its tab and foreground OpenCode. AI permission is retained.")
                if (action == "browser_open") {
                    val url = request.getString("url")
                    if(!validPage(url)) throw BrowserNotice("Use HTTPS or approve the test address via Game first.")
                    navigate(url)
                    check(failure.isEmpty())
                    return@servePane "Opening page"
                }
                if(!started) throw BrowserNotice("Navigate using browser_open first.")
                val web = instance.value
                if(action=="browser_back" && web.canGoBack()){ web.goBack(); return@servePane "Going back" }
                if(action=="browser_forward" && web.canGoForward()){ web.goForward(); return@servePane "Going forward" }
                if(action=="browser_reload"){ web.reload(); return@servePane "Reloading" }
                if(loading) throw BrowserNotice("Page loading. Retry when browser_status reports ready.")
                check(failure.isEmpty() && (background || web.isShown) && validPage(web.url.orEmpty()))
                val generation = epoch
                fun guard() {
                    if(!ready() || generation != epoch || loading)
                        throw BrowserNotice("Page or visibility changed. Check browser_status and refresh IDs.")
                }
                suspend fun tap(pos:Offset):String {
                    guard()
                    if(!foreground() || pos.x<0f || pos.x>=1f || pos.y<0f || pos.y>=1f || !pos.x.isFinite() || !pos.y.isFinite())
                        throw BrowserNotice("Target outside visible viewport. Read page again.")
                    val w=web.width
                    val h=web.height
                    if(w<1 || h<1)throw BrowserNotice("Browser is resizing")
                    val probeKey="oc"+UUID.randomUUID().toString().replace("-","")
                    web.requestFocus()
                    web.js("($tapProbe)('$probeKey',${pos.x},${pos.y})")
                    guard()
                    if(!foreground() || web.width!=w || web.height!=h)throw BrowserNotice("Viewport changed before tap")
                    cursor=pos
                    shotView=""
                    val down=android.os.SystemClock.uptimeMillis()
                    fun emit(type:Int):Boolean {
                        val ev=android.view.MotionEvent.obtain(down,android.os.SystemClock.uptimeMillis(),type,pos.x*w,pos.y*h,0)
                        ev.source=android.view.InputDevice.SOURCE_TOUCHSCREEN
                        return try { web.dispatchTouchEvent(ev) } finally { ev.recycle() }
                    }
                    var done=false
                    try {
                        if(!emit(android.view.MotionEvent.ACTION_DOWN))throw BrowserNotice("WebView rejected touch down")
                        delay(64)
                        guard()
                        if(!foreground() || w!=web.width || h!=web.height)throw BrowserNotice("Tap cancelled during resize")
                        val accepted=emit(android.view.MotionEvent.ACTION_UP)
                        done=true
                        Diagnostics.log("browser","$action touch accepted=$accepted viewport=${w}x$h")
                        delay(110)
                        val receipt=if(generation==epoch && ready() && !loading)
                            withTimeoutOrNull(400L) { web.js("window['$probeKey']?.()") } else null
                        return "Touch sent once. accepted=$accepted receipt=${receipt ?: "unavailable"}. Verify state before retrying."
                    } finally {
                        if(!done && web.isAttachedToWindow)emit(android.view.MotionEvent.ACTION_CANCEL)
                    }
                }
                suspend fun tapTarget(command:String):String {
                    val raw=web.js(command)
                    if(!raw.startsWith("["))throw BrowserNotice(if(raw.contains("Ambiguous"))"Ambiguous label. Use browser_read IDs." else "Target missing, covered or moved. Refresh browser_read.")
                    val point=JSONArray(raw)
                    return tap(Offset(point.getDouble(0).toFloat(),point.getDouble(1).toFloat()))
                }
                if(action=="browser_screenshot" || action=="browser_canvas_shot"){
                    if(web.width<=0 || web.height<=0) throw BrowserNotice("Viewport is not laid out yet.")
                    val full = action=="browser_screenshot"
                    shotView=""
                    val signature=web.js(viewSignature)
                    guard()
                    val captureWidth=web.width
                    val captureHeight=web.height
                    suspend fun captured(image:String, source:String):String {
                        guard()
                        if(web.width!=captureWidth || web.height!=captureHeight)
                            throw BrowserNotice("Viewport resized. Retry capture.")
                        if(web.js(viewSignature)!=signature)throw BrowserNotice("Viewport moved. Retry capture.")
                        guard()
                        shotView=signature
                        shotSize=androidx.compose.ui.unit.IntSize(captureWidth,captureHeight)
                        lastCapture=source
                        request.put("_captureSource",source)
                        Diagnostics.log("browser","capture $source ${captureWidth}x$captureHeight")
                        return image
                    }
                    val key="oc"+UUID.randomUUID().toString().replace("-","")
                    var blank=false
                    try {
                        for(index in 0..2) {
                            val state=web.js("($canvasScript)('$key',$index)")
                            guard()
                            if(state=="\"missing\"")break
                            if(!state.startsWith("["))continue
                            val r=JSONArray(state)
                            val bounds=android.graphics.RectF(r.getDouble(0).toFloat(),r.getDouble(1).toFloat(),r.getDouble(2).toFloat(),r.getDouble(3).toFloat())
                            val frame=decodeBrowserPng(web.readChunks(key,6000000,::guard))
                            if(frame==null) { blank=true; continue }
                            try {
                                guard()
                                if(full) {
                                    val live=foreground()
                                    val merged=viewportJpeg(web,ctx.browserWindow() ?: host.context.browserWindow(),live,frame,bounds,paneBounds)
                                    if(merged!=null && (!live || foreground()))return@servePane captured(merged,"composite")
                                }
                                return@servePane captured(withContext(Dispatchers.Default){encodeBrowserFrame(frame)},"canvas")
                            } finally { frame.recycle() }
                        }
                    } finally { if(epoch==generation)web.evaluateJavascript("delete window['$key']",null) }
                    guard()
                    if(!full)throw BrowserNotice("No readable canvas PNG. Try browser_screenshot.")
                    if(foreground()) {
                        val image=viewportJpeg(web,ctx.browserWindow() ?: host.context.browserWindow(),true,pane=paneBounds)
                        if(image!=null && foreground())return@servePane captured(image,"surface")
                    }
                    if(blank)throw BrowserNotice("Empty canvas PNG. Restore the browser and retry after rendering.")
                    // Hidden WebViews may not receive a compositor callback until shown again.
                    kotlinx.coroutines.withTimeoutOrNull(350L) {
                        suspendCancellableCoroutine<Unit> { pending ->
                            web.postVisualStateCallback(0L,object : WebView.VisualStateCallback() {
                                override fun onComplete(requestId:Long) {
                                    if(pending.isActive) pending.resume(Unit)
                                }
                            })
                        }
                    }
                    guard()
                    val image=viewportJpeg(web,null,false) ?: throw BrowserNotice("Blank browser frame. Restore the browser or retry after rendering.")
                    return@servePane captured(image,"software")
                }
                if(action=="browser_extract"){
                    val offset=request.getInt("offset")
                    require(offset>=0)
                    val raw=web.js("($script)('browser_extract',$offset)")
                    guard()
                    if(raw=="null") throw BrowserNotice("Page changed or offset invalid. Restart at offset 0.")
                    return@servePane JSONArray("[$raw]").getString(0)
                }
                if(action=="browser_cache" || action=="browser_cache_read"){
                    val index=request.getInt("index")
                    val offset=request.getInt("offset")
                    val path=if(action=="browser_cache_read") request.getString("path") else ""
                    require(index>=-1 && offset in 0..2097152 && path.length<=512)
                    if(action=="browser_cache_read") require(index>=0 && path.startsWith("/"))
                    val key="oc"+UUID.randomUUID().toString().replace("-","")
                    try {
                        web.js("window['$key']=null;($cacheReader)($index,$offset,${JSONObject.quote(path)}).then(v=>{if(Object.hasOwn(window,'$key'))window['$key']=JSON.stringify(v)});true")
                        repeat(50){
                            delay(80)
                            guard()
                            val raw=web.js("window['$key']")
                            guard()
                            if(raw!="null" && raw!="undefined")return@servePane JSONArray("[$raw]").getString(0)
                        }
                        throw BrowserNotice("Cache Storage timed out")
                    } finally { if(epoch==generation)web.evaluateJavascript("delete window['$key']",null) }
                }
                if(action=="browser_network"){
                    val raw=web.js("($network)()")
                    guard()
                    return@servePane JSONArray("[$raw]").getString(0)
                }
                if(action in listOf("browser_record_moves","browser_replay_moves","browser_multitouch","browser_frame_diff","browser_drag_image","browser_click_image","browser_hold","browser_eval","browser_key","browser_key_down","browser_key_up","browser_click_xy","browser_console_raw")){
                    val origin=local(web.url.orEmpty())
                    val visibleTap=foreground() && (action=="browser_click_image" || action=="browser_click_xy")
                    if(!visibleTap && (!allowGame || origin==null || approved!=origin))
                        throw BrowserNotice("Restore the visible page for a tap, or enable Game + JS for local game tools.")
                    if(action=="browser_console_raw") return@servePane JSONArray(rawEvents.toList()).toString()
                    val key="oc"+UUID.randomUUID().toString().replace("-","")
                    require(request.toString().length<12000)
                    if(action=="browser_record_moves"){
                        when(request.getString("mode")){
                            "start" -> { moves.clear();recording=true }
                            "stop" -> recording=false
                            "clear" -> { recording=false;moves.clear() }
                            "status" -> Unit
                            else -> throw BrowserNotice("Use start, stop, clear or status")
                        }
                        return@servePane "recording=$recording steps=${moves.size} ms=${moves.sumOf{it.second}}"
                    }
                    if(action=="browser_replay_moves"){
                        recording=false
                        if(moves.isEmpty())throw BrowserNotice("No recorded moves in this page")
                        val steps=moves.toList()
                        for((keys,ms) in steps){
                            guard()
                            if(!allowGame||origin!=approved)throw BrowserNotice("Replay stopped")
                            val args=JSONObject().put("keys",keys).put("ms",ms).put("origin",origin)
                            try {
                                val result=web.js("($game)('browser_hold',$args,'$key')")
                                if(result=="null")throw BrowserNotice("No canvas")
                                delay(ms)
                            } finally { if(epoch==generation)web.evaluateJavascript("window['$key']?.()",null) }
                        }
                        guard()
                        return@servePane "Replayed ${steps.size} moves. Check resulting game state."
                    }
                    if(action=="browser_click_xy" && foreground()){
                        val point=JSONObject().put("x",request.getInt("x")).put("y",request.getInt("y"))
                        return@servePane tapTarget("($script)('point',$point)")
                    }
                    if(action=="browser_click_image" || action=="browser_drag_image" || action=="browser_multitouch"){
                        if(shotView.isEmpty() || web.js(viewSignature)!=shotView)throw BrowserNotice("Page moved. Take a fresh browser_screenshot.")
                        guard()
                        if(lastCapture !in listOf("surface","software","composite") || web.width!=shotSize.width || web.height!=shotSize.height)
                            throw BrowserNotice("Take a fresh browser_screenshot first.")
                        val scale=minOf(1f,1600f/maxOf(web.width,web.height))
                        val w=request.getInt("width")
                        val h=request.getInt("height")
                        val iw=(web.width*scale).roundToInt().coerceAtLeast(1)
                        val ih=(web.height*scale).roundToInt().coerceAtLeast(1)
                        // Accept a uniformly resampled full frame, allowing one pixel of rounding.
                        if(w !in 1..16384 || h !in 1..16384 ||
                            ((w!=iw || h!=ih) && (minOf(w,h)<64 ||
                            kotlin.math.abs(w.toLong()*ih-h.toLong()*iw)>maxOf(iw,ih).toLong())))
                            throw BrowserNotice("Expected full screenshot ${iw}x${ih}, got ${w}x${h}. Retake browser_screenshot and use its pixels.")
                        fun point(x:String,y:String):Offset {
                            val px=request.getInt(x)
                            val py=request.getInt(y)
                            require(px in 0 until w && py in 0 until h)
                            return Offset((px+.5f)/w,(py+.5f)/h)
                        }
                        val start=point("x","y")
                        if(action=="browser_click_image" && foreground())return@servePane tap(start)
                        cursor=start
                        shotView=""
                        if(action=="browser_drag_image" || action=="browser_multitouch"){
                            val second=if(action=="browser_multitouch")point("tapX","tapY") else null
                            if(!foreground())throw BrowserNotice("Restore browser for a touch drag")
                            val end=point("endX","endY")
                            val ms=request.getLong("ms")
                            require(ms in 50L..3000L)
                            val down=android.os.SystemClock.uptimeMillis()
                            var held=false
                            fun touch(type:Int,pos:Offset):Boolean {
                                if(second!=null && (held || type==android.view.MotionEvent.ACTION_POINTER_DOWN)){
                                    val points=arrayOf(pos,second)
                                    val ids=Array(2){i-> android.view.MotionEvent.PointerProperties().apply { id=i;toolType=android.view.MotionEvent.TOOL_TYPE_FINGER } }
                                    val coords=Array(2){i->android.view.MotionEvent.PointerCoords().apply{
                                        x=points[i].x*web.width;y=points[i].y*web.height;pressure=1f;this.size=1f
                                    }}
                                    val code=if(type==android.view.MotionEvent.ACTION_POINTER_DOWN || type==android.view.MotionEvent.ACTION_POINTER_UP)type or (1 shl android.view.MotionEvent.ACTION_POINTER_INDEX_SHIFT) else type
                                    val multi=android.view.MotionEvent.obtain(down,android.os.SystemClock.uptimeMillis(),code,2,ids,coords,0,0,1f,1f,0,0,android.view.InputDevice.SOURCE_TOUCHSCREEN,0)
                                    return try {web.dispatchTouchEvent(multi)} finally {multi.recycle()}
                                }
                                val event=android.view.MotionEvent.obtain(down,android.os.SystemClock.uptimeMillis(),type,pos.x*web.width,pos.y*web.height,0)
                                event.source=android.view.InputDevice.SOURCE_TOUCHSCREEN
                                return try { web.dispatchTouchEvent(event) } finally { event.recycle() }
                            }
                            var pos=start
                            var finished=false
                            try {
                                if(!touch(android.view.MotionEvent.ACTION_DOWN,start))throw BrowserNotice("Touch rejected")
                                do {
                                    delay(16)
                                    guard()
                                    if(!foreground() || !allowGame || approved!=origin || web.width!=shotSize.width || web.height!=shotSize.height)throw BrowserNotice("Drag interrupted")
                                    val t=((android.os.SystemClock.uptimeMillis()-down).toFloat()/ms).coerceIn(0f,1f)
                                    pos=start+(end-start)*(if(second==null)t else (t*4).coerceAtMost(1f))
                                    if(second!=null && !held && t>=0.25f) {
                                        touch(android.view.MotionEvent.ACTION_POINTER_DOWN,pos)
                                        held=true
                                    }
                                    cursor=pos
                                    touch(android.view.MotionEvent.ACTION_MOVE,pos)
                                } while(t<1f)
                                if(held) {
                                    touch(android.view.MotionEvent.ACTION_POINTER_UP,end)
                                    held=false
                                }
                                touch(android.view.MotionEvent.ACTION_UP,end)
                                finished=true
                                return@servePane "Drag dispatched"
                            } finally { if(!finished)touch(android.view.MotionEvent.ACTION_CANCEL,pos) }
                        }
                    }
                    if(visibleTap)throw BrowserNotice("Visible page changed. Restore before tapping.")
                    request.put("origin",origin)
                    val command="($game)('$action',JSON.parse(${JSONObject.quote(request.toString())}),'$key')"
                    val result=web.js(command)
                    if(result=="null") throw BrowserNotice("No canvas or target, or page changed")
                    if(action=="browser_hold") {
                        try { delay(request.getLong("ms").coerceIn(50L,3000L)) }
                        finally { if(epoch==generation)web.evaluateJavascript("window['$key']?.()",null) }
                        guard()
                        if(recording && allowGame && approved==origin){
                            val ms=request.getLong("ms")
                            if(moves.size>=12 || moves.sumOf{it.second}+ms>4500L) {
                                recording=false
                                return@servePane "Movement dispatched. Recorder full, last move excluded."
                            }
                            moves.add(request.getString("keys") to ms)
                        }
                        return@servePane "Movement interval elapsed; release requested"
                    }
                    if(action!="browser_eval") return@servePane JSONArray("[$result]").getString(0)
                    try {
                        repeat(45) {
                            delay(100)
                            guard()
                            check(approved==origin)
                            if(web.js("typeof window['$key']==='string'")=="true")
                                return@servePane web.readChunks(key,1048576,::guard)
                        }
                        throw BrowserNotice("Test expression timed out")
                    } finally { if(epoch==generation)web.evaluateJavascript("delete window['$key']",null) }
                }
                if(action=="browser_console") return@servePane JSONArray(events.toList()).toString()
                if(action in listOf("browser_gpu_test","browser_gpu_info","browser_performance")){
                    val key = "__oc_" + UUID.randomUUID().toString().replace("-","")
                    try {
                        web.js("($probe)('$action','$key')")
                        repeat(50) {
                            delay(100)
                            guard()
                            val value = web.js("window['$key']")
                            if(value!="null") return@servePane JSONArray("[$value]").getString(0)
                        }
                        throw BrowserNotice("Probe timed out. Retry with the browser in foreground.")
                    } finally {
                        if (epoch == generation) web.evaluateJavascript("delete window['$key']",null)
                    }
                }
                if(action=="browser_cookies"){
                    val jar = if(WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE))
                        WebViewCompat.getProfile(web).cookieManager else CookieManager.getInstance()
                    val names=jar.getCookie(web.url!!).orEmpty().split(';').filter { '=' in it }
                        .map { it.substringBefore('=').trim() }
                    val safe = Regex("[a-zA-Z_][a-zA-Z_.-]{0,31}")
                    return@servePane JSONObject().put("count",names.size)
                        .put("names",JSONArray(names.take(40).map { if(safe.matches(it)) it else "[masked]" }))
                        .put("cookiesEnabled",jar.acceptCookie()).toString()
                }
                if(action=="browser_monitor" || action=="browser_picked"){
                    val mode=if(action=="browser_picked")"picked" else request.getString("mode")
                    if(action=="browser_monitor"){
                        require(mode in listOf("start","stop","report","perf"))
                    }
                    val raw=web.js("($devScript)('$mode')")
                    guard()
                    return@servePane JSONArray("[$raw]").getString(0)
                }
                if(action=="browser_http_errors")return@servePane JSONArray(failures.toList()).toString()
                if(action=="browser_private_input"){
                    if(!foreground() || !host.hasWindowFocus())throw BrowserNotice("Focus the browser for manual login")
                    requestPrivateInput()
                    return@servePane "AI paused for manual sign-in. Wait for user to resume."
                }
                if(action in listOf("browser_drag_drop","browser_snapshot","browser_inspect","browser_assert","browser_auto_wait","browser_fill_form","browser_hover","browser_double_click","browser_right_click")){
                    require(request.toString().length<16000)
                    val op=if(action=="browser_auto_wait")"browser_inspect" else action
                    val command="($qa)('$op',JSON.parse(${JSONObject.quote(request.toString())}))"
                    var previous=""
                    repeat(if(action=="browser_auto_wait") 25 else 1) {
                        guard()
                        val raw=web.js(command)
                        guard()
                        val result=JSONArray("[$raw]").getString(0)
                        if(action!="browser_auto_wait" || result=="Ambiguous")return@servePane result
                        if(result==previous && result.startsWith("{") && JSONObject(result).optBoolean("enabled"))return@servePane result
                        previous=result
                        delay(120)
                    }
                    throw BrowserNotice("Target not stable or unavailable")
                }
                if(action=="browser_target"){
                    require(request.toString().length<=3000)
                    val label=request.getString("label")
                    val operation=request.getString("op")
                    val value=request.getString("text")
                    val args=JSONObject().put("label",label).put("op",operation)
                    if(operation=="click" && foreground())return@servePane tapTarget("($script)('aim_label',$args)")
                    val raw=web.js("($script)('browser_target',$args,${JSONObject.quote(value)})")
                    guard()
                    if(raw=="null")throw BrowserNotice("Unsupported or protected field")
                    return@servePane JSONArray("[$raw]").getString(0)
                }
                val target = action in listOf("browser_click","browser_fill","browser_select")
                require(target || action in listOf("browser_read","browser_scroll","browser_site",
                    "browser_links","browser_find","browser_wait"))
                val arg = if (target) request.getInt("id") else request.optInt("pixels").coerceIn(-3000,3000)
                val text = request.optString("text","")
                require(text.length<=2000)
                if(action=="browser_click" && foreground())return@servePane tapTarget("($script)('aim',$arg)")
                if(target) {
                    val pos = JSONArray(web.js("($script)('aim',$arg)"))
                    cursor = Offset(pos.getDouble(0).toFloat().coerceIn(0f,1f),pos.getDouble(1).toFloat().coerceIn(0f,1f))
                    delay(380)
                } else cursor = null
                val command = "($script)('$action',$arg,${JSONObject.quote(text)})"
                repeat(if(action=="browser_wait") 15 else 1) {
                    guard()
                    val raw = web.js(command)
                    if(raw!="null") return@servePane JSONArray("[$raw]").getString(0)
                    if(action=="browser_wait") delay(300)
                }
                throw BrowserNotice("No match or unsupported field. Refresh browser_read.")
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { enabled = false; warning = "เปิดการควบคุมไม่ได้" }
    }
    if (!visible && !(enabled && background)) return
    Column(modifier.background(Color(0xff10141c)).padding(start=2.dp)) {
        if(!compact || !started) Row(Modifier.height(38.dp),verticalAlignment=Alignment.CenterVertically) {
            TextButton(onClick={ back() },modifier=Modifier.width(42.dp)) { Text("←") }
            BasicTextField(address,{address=it},Modifier.weight(1f).background(Color(0xff202734),RoundedCornerShape(8.dp)).padding(horizontal=8.dp,vertical=6.dp),
                singleLine=true,textStyle=MaterialTheme.typography.bodySmall.copy(color=Color.White,fontSize=12.sp),
                cursorBrush=SolidColor(Color.White),decorationBox={ field ->
                    if(address.isEmpty())Text("https://",fontSize=12.sp,color=Color.Gray)
                    field()
                })
            TextButton(onClick={
                val url = address.trim().let { if ("://" in it) it else if(it.startsWith("127.0.0.1:") || it.startsWith("localhost:")) "http://$it" else "https://$it" }
                if (validPage(url) || local(url)!=null) {
                    if(local(url)!=null && !validPage(url)) approved=local(url).orEmpty()
                    navigate(url)
                } else warning="ใช้ HTTPS หรือ HTTP บน localhost"
            }) { Text("ไป") }
            TextButton(onClick=minimize,contentPadding=PaddingValues(0.dp),modifier=Modifier.width(48.dp)) { Text("ย่อ") }
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                if(!privateInput && local(address.trim())!=null) TextButton(onClick={
                    allowGame=!allowGame
                    approved=local(address.trim()).orEmpty()
                    rawEvents.clear()
                    warning=if(allowGame)"JS + Canvas" else ""
                }) { Text(if(allowGame)"หยุด Game" else "Game + JS") }
            Row(Modifier.weight(1f).height(38.dp).horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
                if(started && !privateInput) TextButton(onClick={devTools=!devTools}) { Text(if(devTools)"ปิด DevTools" else "DevTools") }
                if(started && !privateInput) TextButton(onClick={requestPrivateInput()}) { Text("กรอกรหัส") }
                if(started && !privateInput) {
                    TextButton(onClick={ fit=!fit }) { Text(if(fit)"✓ พอดีจอ" else "พอดีจอ") }
                    TextButton(onClick={ zoom=if(fit)40 else zoomSteps.lastOrNull { it<zoom } ?: zoom; fit=false },enabled=fit || zoom>40,modifier=Modifier.width(44.dp),contentPadding=PaddingValues(0.dp)) { Text("−") }
                    TextButton(onClick={ fit=false; zoom=100 },contentPadding=PaddingValues(0.dp)) { Text(if(fit)"100%" else "$zoom%") }
                    TextButton(onClick={ zoom=if(fit)50 else zoomSteps.firstOrNull { it>zoom } ?: zoom; fit=false },enabled=fit || zoom<100,modifier=Modifier.width(44.dp),contentPadding=PaddingValues(0.dp)) { Text("+") }
                    TextButton(onClick={ compact=!compact }) { Text(if(compact)"แสดง URL" else "พับ URL") }
                    if(compact) TextButton(onClick=minimize) { Text("ย่อ") }
                }
                if(privateInput) {
                    TextButton(onClick={privateInput=false; setStopped(false); enabled=true; warning=""}) { Text("กรอกเสร็จ · เปิด AI") }
                    TextButton(onClick={privateInput=false}) { Text("ปิดโหมดกรอก") }
                } else TextButton(onClick={ setStopped(enabled); enabled = !enabled; warning="" }) {
                    Text(if(enabled) "หยุด AI" else "เปิด AI",color=Color(0xff78baff))
                }
                if(enabled) {
                    Checkbox(checked=background,onCheckedChange={background=it})
                    Text("ทำงานเบื้องหลัง",color=Color.LightGray)
                    Spacer(Modifier.width(8.dp))
                }
                TextButton(onClick={
                    cleanupScope.launch {
                        val n=withContext(Dispatchers.IO) { clearBrowserImages(ctx.filesDir,true) }
                        cleanupMessage="ลบภาพชั่วคราว $n รูป"
                    }
                }) { Text("ล้างรูปชั่วคราว") }
                Text(warning.ifEmpty { if(enabled) "AI ดูและกดเว็บได้" else "เปิด AI เพื่ออ่าน กด และจับภาพเว็บ" },color=Color.LightGray)
            }
            if(!floating) BrowserCloseButton(close)
        }
        if(devTools && visible && started && !privateInput) {
            var report by remember { mutableStateOf("") }
            LaunchedEffect(panel,epoch,enabled) {
                report=""
                while(isActive){
                    val web=instance.value
                    report=when(panel) {
                        "Elements","WS","Performance","Storage" -> {
                            val mode=when(panel){"Elements"->"picked";"Performance"->"perf";else->"report"}
                            if(panel=="Storage") {
                                val files=File(ctx.filesDir,"vision/capture-cache").listFiles().orEmpty()
                                "รูปชั่วคราว ${files.size} · ${files.sumOf{it.length()}/1024} KB"
                            } else if(panel=="WS" && !enabled) "เปิด AI เพื่อดู WS"
                            else {
                                val raw=web.js("($devScript)('$mode')")
                                runCatching{JSONArray("[$raw]").getString(0).takeLast(600)}.getOrDefault("รอข้อมูล")
                            }
                        }
                        "Console" -> events.toList().takeLast(5).joinToString("  •  ").ifEmpty { "ไม่มีคำเตือน" }
                        "Network" -> if(!enabled || !validPage(web.url.orEmpty())) "เปิด AI เพื่อดู Network" else {
                            val raw=web.js("($network)()")
                            runCatching {
                                val rows=JSONArray(JSONArray("[$raw]").getString(0))
                                (maxOf(0,rows.length()-5) until rows.length()).joinToString("  •  ") { i ->
                                    val row=rows.getJSONObject(i)
                                    "${row.optInt("status",0).takeIf { it>0 } ?: "?"} ${row.optString("url").takeLast(65)}"
                                }.ifEmpty { "รอรายการโหลด" }
                            }.getOrDefault("รอข้อมูล")
                        }
                        "Page" -> {
                            val data=web.js("JSON.stringify([document.visibilityState,innerWidth,innerHeight,document.querySelectorAll('canvas').length,performance.getEntriesByType('resource').length,!!navigator.gpu])")
                            runCatching {
                                val a=JSONArray(JSONArray("[$data]").getString(0))
                                "${a[0]} · ${a[1]}×${a[2]} CSS · Canvas ${a[3]} · Resources ${a[4]} · WebGPU API ${a[5]}"
                            }.getOrDefault("รอหน้าเว็บ")
                        }
                        "QA" -> "ภาพ $lastCapture · บันทึกเดิน $recording · ${moves.size} ขั้น · ${moves.sumOf{it.second}} ms"
                        else -> "แชท ${session.takeLast(6)} · เห็นเว็บ ${paneVisible()} · โฟกัส ${host.hasWindowFocus()} · AI พร้อม ${enabled && pageAvailable() && (background||paneVisible())} · Game $allowGame"
                    }
                    delay(1200)
                }
            }
            Row(Modifier.height(34.dp).horizontalScroll(rememberScrollState())) {
                if(panel=="Elements")TextButton(onClick={instance.value.evaluateJavascript("($devScript)('pick')",null)}) {Text("เลือกจุด")}
                if(panel=="WS" && enabled && validPage(instance.value.url.orEmpty())){
                    for(op in listOf("start","stop"))TextButton(onClick={instance.value.evaluateJavascript("($devScript)('$op')",null)}) {Text(op)}
                }
                for(name in listOf("Status","Elements","Page","Console","Network","WS","Performance","QA","Storage")) TextButton(onClick={panel=name},contentPadding=PaddingValues(horizontal=8.dp)){
                    Text(name,fontSize=12.sp,color=if(panel==name) Color(0xff87ceff) else Color.LightGray)
                }
            }
            Text(report,Modifier.horizontalScroll(rememberScrollState()).padding(horizontal=8.dp),fontSize=12.sp,color=Color.White,maxLines=1)
        }
        if(cleanupMessage.isNotEmpty()) Text(cleanupMessage,color=Color.White)
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        val metrics=ctx.resources.displayMetrics
        val wide=maxOf(metrics.widthPixels,metrics.heightPixels)
        val shortEdge=minOf(metrics.widthPixels,metrics.heightPixels)
        val fitWidth=wide.coerceIn(1,4096)
        val fitHeight=(shortEdge.toFloat()*fitWidth/wide.coerceAtLeast(1)).roundToInt().coerceAtLeast(1)
        val useFit=fit && started
        Box(Modifier.weight(1f).fillMaxWidth().wrapContentSize(Alignment.Center)
            .then(if(useFit)Modifier.aspectRatio(fitWidth.toFloat()/fitHeight) else Modifier.fillMaxSize())
            .clipToBounds().onGloballyPositioned { coords ->
            val r=coords.boundsInWindow()
            paneRect.set(kotlin.math.ceil(r.left).toInt(),kotlin.math.ceil(r.top).toInt(),
                kotlin.math.floor(r.right).toInt(),kotlin.math.floor(r.bottom).toInt())
        }) {
            if (started) AndroidView(factory={
                val page = instance.value
                (page.parent as? android.view.ViewGroup)?.removeView(page)
                page
            },modifier=Modifier.fillMaxSize().layout { measurable,c ->
                val w=c.maxWidth
                val h=c.maxHeight
                val factor=maxOf(zoom/100f,maxOf(w,h)/6144f).coerceAtMost(1f)
                val pw=if(useFit) fitWidth else (w/factor).roundToInt()
                val ph=if(useFit) fitHeight else (h/factor).roundToInt()
                val page=measurable.measure(Constraints.fixed(pw,ph))
                layout(w,h) {
                    page.placeWithLayer(0,0) {
                        transformOrigin=TransformOrigin(0f,0f)
                        scaleX=w.toFloat()/pw.coerceAtLeast(1)
                        scaleY=h.toFloat()/ph.coerceAtLeast(1)
                    }
                }
            })
            if (!started || failure.isNotEmpty() || (loading && epoch == 0)) {
                Column(Modifier.fillMaxSize().background(Color(0xff10141c)).padding(12.dp),
                    verticalArrangement=Arrangement.Center, horizontalAlignment=Alignment.CenterHorizontally) {
                    Text(failure.ifEmpty { if (loading) "กำลังโหลดเว็บ…" else "เบราว์เซอร์ AI" },
                        style=MaterialTheme.typography.titleMedium,color=Color.White)
                    if (failure.isNotEmpty()) {
                        TextButton(onClick={ if (validPage(address)) navigate(address) }) { Text("ลองอีกครั้ง") }
                    } else if (!started) {
                        Text("พิมพ์ที่อยู่เว็บด้านบน หรือเปิด AI แล้วสั่งในแชท",color=Color.LightGray)
                        if(restore.isNotBlank())TextButton(onClick={
                            approved=local(restore).orEmpty()
                            if(validPage(restore))navigate(restore)
                        }) { Text("เปิดเว็บเดิม "+restore.take(64)) }
                        TextButton(onClick={ navigate("https://example.org") }) { Text("ทดสอบเปิด example.org") }
                    }
                }
            }
            val pos = cursor
            if (pos != null) Canvas(Modifier.fillMaxSize()) {
                val a = pos.x*size.width
                val b = pos.y*size.height
                val unit = 1.dp.toPx()
                drawCircle(Color(0x5542a5ff),17*unit,Offset(a,b))
                val arrow = Path().apply {
                    moveTo(a,b); lineTo(a+6*unit,b+22*unit); lineTo(a+10*unit,b+13*unit)
                    lineTo(a+20*unit,b+12*unit); close()
                }
                drawPath(arrow,Color.White,style=androidx.compose.ui.graphics.drawscope.Stroke(3*unit))
                drawPath(arrow,Color(0xff1684ff))
            }
        }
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
                Text("⠿  Browser AI",color=Color.White,fontSize=13.sp,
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
