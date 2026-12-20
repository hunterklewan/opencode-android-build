package ai.opencode.infinite

import android.net.LocalServerSocket
import android.os.Process
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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

private fun validPage(value: String) = runCatching {
    val u = URI(value)
    val host = u.host?.lowercase().orEmpty()
    u.scheme == "https" && u.rawUserInfo == null && '.' in host &&
        host.last().isLetter() && !host.endsWith(".localhost") && !host.endsWith(".local")
}.getOrDefault(false)

private suspend fun WebView.js(source: String): String = suspendCancellableCoroutine { cont ->
    evaluateJavascript(source) { if (cont.isActive) cont.resume(it ?: "null") }
}

// Only the app UID may issue commands. No JavaScript interface on external pages.
private suspend fun servePane(dir: File, execute: suspend (JSONObject) -> String) = coroutineScope {
    val name = "oc." + UUID.randomUUID()
    val socket = LocalServerSocket(name)
    val marker = File(dir,"browser.socket")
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
                            JSONObject().put("text",result)
                        } catch (_: Exception) {
                            JSONObject().put("error","Open Browser, enable AI, wait for HTTPS load and refresh browser_read")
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

@Suppress("SetJavaScriptEnabled")
@Composable
internal fun BrowserPane(modifier: Modifier, close: () -> Unit) {
    val ctx = LocalContext.current
    var address by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(false) }
    var cursor by remember { mutableStateOf<Offset?>(null) }
    var warning by remember { mutableStateOf("") }
    var epoch by remember { mutableIntStateOf(0) }
    val script = remember { ctx.assets.open("browser-agent.js").bufferedReader().use { it.readText() } }
    val web = remember {
        WebView(ctx).apply {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE))
                WebViewCompat.setProfile(this,"Browser")
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) =
                    r.isForMainFrame && !validPage(r.url.toString())
                override fun onPageStarted(v: WebView, url: String, icon: android.graphics.Bitmap?) {
                    epoch++
                    cursor = null
                    address = url
                    loading = true
                    warning = ""
                }
                override fun onPageFinished(v: WebView, url: String) {
                    if (url == v.url) { address = url; loading = false }
                }
                override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean {
                    enabled = false
                    close()
                    return true
                }
            }
        }
    }
    DisposableEffect(web) { onDispose {
        enabled = false
        (web.parent as? android.view.ViewGroup)?.removeView(web)
        web.destroy()
    } }
    BackHandler { if (web.canGoBack()) web.goBack() else close() }
    LaunchedEffect(enabled) {
        if (!enabled) { cursor = null; return@LaunchedEffect }
        try {
            servePane(File(ctx.filesDir,"vision")) { request ->
                check(enabled && web.isShown && web.hasWindowFocus())
                val action = request.getString("action")
                if (action == "browser_open") {
                    val url = request.getString("url")
                    require(validPage(url))
                    loading = true
                    web.loadUrl(url)
                    return@servePane "Opening page"
                }
                require(!loading && validPage(web.url.orEmpty()))
                require(action in listOf("browser_read","browser_scroll","browser_click"))
                val arg = if (action == "browser_click") request.getInt("id")
                    else request.optInt("pixels").coerceIn(-3000,3000)
                val generation = epoch
                if (action == "browser_click") {
                    val pos = JSONArray(web.js("($script)('aim',$arg)"))
                    cursor = Offset(pos.getDouble(0).toFloat().coerceIn(0f,1f),pos.getDouble(1).toFloat().coerceIn(0f,1f))
                    delay(380)
                }
                if (action == "browser_scroll") cursor = null
                check(enabled && generation == epoch && web.hasWindowFocus())
                val raw = web.js("($script)('$action',$arg)")
                require(raw != "null")
                JSONArray("[$raw]").getString(0)
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { enabled = false; warning = "เปิดการควบคุมไม่ได้" }
    }
    Column(modifier.background(Color(0xff10141c)).padding(start=2.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            TextButton(onClick={ if(web.canGoBack()) web.goBack() },modifier=Modifier.width(42.dp)) { Text("←") }
            OutlinedTextField(address,{address=it},Modifier.weight(1f),singleLine=true,placeholder={Text("https://")})
            TextButton(onClick={
                val url = address.trim().let { if ("://" in it) it else "https://$it" }
                if (validPage(url)) web.loadUrl(url) else warning="ใช้ URL แบบ HTTPS"
            }) { Text("ไป") }
            TextButton(onClick=close,modifier=Modifier.width(42.dp)) { Text("×") }
        }
        Row(verticalAlignment=Alignment.CenterVertically) {
            TextButton(onClick={ enabled = !enabled; warning="" }) {
                Text(if(enabled) "หยุด AI" else "เปิด AI",color=Color(0xff78baff))
            }
            Text(warning.ifEmpty { if(enabled) "AI อ่านและกดเว็บได้" else "ควบคุมเอง" },color=Color.LightGray)
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(factory={web},modifier=Modifier.fillMaxSize())
            val pos = cursor
            val x by animateFloatAsState(pos?.x ?: .5f,tween(250),label="x")
            val y by animateFloatAsState(pos?.y ?: .5f,tween(250),label="y")
            if (pos != null) Canvas(Modifier.fillMaxSize()) {
                val a = x*size.width
                val b = y*size.height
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
