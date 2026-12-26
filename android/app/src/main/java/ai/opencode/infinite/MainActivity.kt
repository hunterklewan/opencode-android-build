package ai.opencode.infinite

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.provider.Settings
import android.util.Log
import android.view.WindowManager
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import ai.opencode.infinite.engine.EngineEvents
import ai.opencode.infinite.engine.InfiniteController
import ai.opencode.infinite.engine.NativeEngine
import ai.opencode.infinite.runtime.ServerManager
import ai.opencode.infinite.runtime.ServerService
import ai.opencode.infinite.ui.InfiniteBar
import ai.opencode.infinite.ui.InfiniteSheet
import ai.opencode.infinite.ui.Pal
import ai.opencode.infinite.ui.TalkPanel
import ai.opencode.infinite.ui.TalkState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val controller by lazy { InfiniteController(getSharedPreferences("bar_display", 0)) }

    override fun onResume() {
        super.onResume()
        // A status word must come from a check that just ran, not from the last app launch.
        if (!controller.state.value.booted) return
        // The user may have just granted device storage: the engine must reopen the workspace there.
        if (ServerManager.workspaceSwitchPending(this)) {
            ServerService.restart(this)
        } else {
            controller.refreshStatus()
        }
    }

    override fun onDestroy() {
        // The Rust engine holds its receiver through EngineEvents, a process singleton. Without an
        // explicit unbind the first activity (and its controller) stayed reachable for the life of
        // the process, so a recreated activity never received status events.
        EngineEvents.unbind(this)
        // Config changes are handled by the manifest, so this only runs when the activity is
        // really going away. The controller is per-activity; leaving its executor alive kept a
        // worker thread per recreated activity.
        controller.shutdown()
        super.onDestroy()
    }

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        requestNotifications()
        installEngineHooks()
        ServerManager.initialize(this)
        ServerService.start(this)
        // The devtools socket is an adb-only abstract socket, not a network port: it is useful for
        // diagnosing a sideloaded build, but it also lets anything that can reach the socket run
        // script in this WebView, which has native bridges attached. Debug builds always expose it;
        // a release exposes it only after `adb shell settings put global oci_webview_debug 1`.
        WebView.setWebContentsDebuggingEnabled(webContentsDebuggingEnabled(this))
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Pal.accent,
                    background = Pal.bgBase,
                    surface = Pal.bgDeep,
                    onBackground = Pal.text,
                    onSurface = Pal.text,
                ),
            ) {
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalLifecycleOwner provides this@MainActivity
                ) {
                    App(controller)
                }
            }
        }
    }

    private fun requestNotifications() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        // Ask once. Re-prompting on every launch is noisy and, after two denials, Android ignores
        // the request anyway; the user can still enable notifications from system settings.
        val prefs = getSharedPreferences("oci_web", 0)
        if (prefs.getBoolean("notificationAsked", false)) return
        prefs.edit().putBoolean("notificationAsked", true).apply()
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun installEngineHooks() {
        EngineEvents.bind(
            owner = this,
            onStatus = { status -> controller.onStatus(status) },
            onRestartSidecar = { ServerService.restart(this) },
            onOpenUrl = { url -> runOnUiThread { openBrowser(url) } },
            onDeepAiResult = { json -> controller.onDeepAiResult(json) },
        )
        try {
            NativeEngine.nativeStatusHook(EngineEvents)
            NativeEngine.nativeRestartHook(EngineEvents)
            NativeEngine.nativeEventHook(EngineEvents)
        } catch (t: Throwable) {
            Log.e("MainActivity", "engine hooks unavailable", t)
        }
    }

    private fun openBrowser(url: String) {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return
        openExternally(this, uri)
    }
}

/**
 * Opens a link in the system browser. Only web schemes are accepted: a page can put any string in
 * a link, and handing `intent:`, `file:` or `content:` to another app is a way out of the sandbox.
 */
private fun openExternally(context: Context, uri: Uri): Boolean {
    val scheme = uri.scheme?.lowercase()
    if (scheme != "http" && scheme != "https") return false
    return try {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
        true
    } catch (t: Throwable) {
        Log.w("MainActivity", "no activity for ${LogRedaction.redact(uri.toString())}", t)
        false
    }
}

/**
 * WebView remote debugging is on for debug builds, and for a release only when the device owner
 * opted in with `adb shell settings put global oci_webview_debug 1`.
 */
private fun webContentsDebuggingEnabled(context: Context): Boolean {
    if (BuildConfig.DEBUG) return true
    return try {
        Settings.Global.getInt(context.contentResolver, "oci_webview_debug", 0) == 1
    } catch (_: Throwable) {
        false
    }
}

// Both bridge classes annotate every method exposed to JavaScript. Lint loses the concrete type
// through `remember`, so it reports the two addJavascriptInterface calls as unannotated.
@SuppressLint("JavascriptInterface")
@Composable
private fun App(controller: InfiniteController) {
    val context = LocalContext.current
    val ui by controller.state.collectAsStateWithLifecycle()
    val server by ServerManager.state.collectAsStateWithLifecycle()

    var pendingFile by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var pendingMultiple by remember { mutableStateOf(false) }
    // A renderer crash leaves the WebView permanently blank. Incrementing this counter drops the
    // dead view and builds a fresh one, which then reloads the persisted page.
    var webGeneration by remember { mutableStateOf(0) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val callback = pendingFile
        pendingFile = null
        if (uris.isEmpty()) {
            callback?.onReceiveValue(null)
        } else {
            callback?.onReceiveValue(uris.take(if (pendingMultiple) uris.size else 1).toTypedArray())
        }
    }

    var pickerTypes by remember { mutableStateOf<Array<String>?>(null) }
    fun finishPick(uris: List<Uri>) {
        val callback = pendingFile
        pendingFile = null
        pickerTypes = null
        callback?.onReceiveValue(if (uris.isEmpty()) null else uris.take(if(pendingMultiple) uris.size else 1).toTypedArray())
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { finishPick(it) }
    val singlePhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { finishPick(listOfNotNull(it)) }
    val lastTapY = remember { intArrayOf(0) }

    // Below Android 11 shared storage is a runtime permission; Android 11+ uses All files access.
    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) ServerService.restart(context)
    }

    val requestStorage: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val app = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            )
            try {
                context.startActivity(app)
            } catch (_: Throwable) {
                try {
                    context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                } catch (_: Throwable) {
                }
            }
        } else {
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    // The last main-frame URL, kept because the WebView error page can report about:blank while
    // the server is down. Persisted so a restart, a renderer crash or Android killing the process
    // returns to the same session instead of the home screen.
    val prefs = remember { context.getSharedPreferences("oci_web", 0) }
    // Routes are persisted for process death, but the page URL can carry `?auth_token=`. PageStore
    // strips it on every write and scrubs a value an older build may already have stored.
    val pageStore = remember {
        PageStore(object : PageStore.Store {
            override fun get(): String? = prefs.getString("lastPage", null)
            override fun put(value: String) {
                prefs.edit().putString("lastPage", value).apply()
            }
        })
    }
    val lastPage = remember { mutableStateOf(pageStore.load()) }
    // The JS bridges run on a WebView worker thread, and calling WebView.getUrl() there is a
    // violation ("all WebView methods must be called on the same thread") that made every download
    // fail closed. Keep the current URL in a plain atomic instead and update it from the main thread.
    val currentPage = remember { java.util.concurrent.atomic.AtomicReference<String?>(null) }
    val viewRef = remember { java.util.concurrent.atomic.AtomicReference<WebView?>(null) }
    val designerBusy=remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    val importer=remember { ai.opencode.infinite.ui.ExtensionImport(context) }
    val importScope=androidx.compose.runtime.rememberCoroutineScope()
    fun importAction(action:()->String) {
        if(importer.busy) return
        importer.busy=true
        importScope.launch {
            val data=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val message=runCatching(action).getOrElse { "ทำรายการไม่ได้ ลองตรวจไฟล์และเซิร์ฟเวอร์อีกครั้ง" }
                importer.result(message)
            }
            importer.busy=false
            val target=viewRef.get() ?: return@launch
            if(WebRoutes.isServerPage(target.url.orEmpty(),ServerManager.currentPort()))
                target.evaluateJavascript("window.ocImportResult?.($data)",null)
        }
    }
    val importPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files ->
        importAction { if(files.isEmpty()) "" else importer.attach(files) }
    }
    val voiceRequest = remember { java.util.concurrent.atomic.AtomicReference<Pair<WebView, String>?>(null) }
    var localRecording by remember { mutableStateOf(false) }
    fun insertVoice(words: String) {
        localRecording = false
        val request = voiceRequest.getAndSet(null) ?: return
        val (target, id) = request
        if (target !== viewRef.get() || !WebRoutes.isServerPage(target.url.orEmpty(), ServerManager.currentPort())) {
            return
        }
        val quoted = org.json.JSONObject.quote(words)
        target.evaluateJavascript("window.ocVoiceResult?.('$id', $quoted)") { inserted ->
            if (words.isNotBlank() && inserted != "true") {
                Toast.makeText(context, "ช่องแชตเปลี่ยนไป กรุณาพูดอีกครั้ง", Toast.LENGTH_SHORT).show()
            }
        }
    }
    var stopVoice by remember { mutableStateOf(false) }
    LaunchedEffect(localRecording,stopVoice) {
        val active=voiceRequest.get() ?: return@LaunchedEffect
        while(localRecording && !stopVoice && voiceRequest.get()===active) {
            delay(600)
            if(voiceRequest.get()!==active || viewRef.get()!==active.first) break
            if(!WebRoutes.isServerPage(active.first.url.orEmpty(),ServerManager.currentPort())) {
                stopVoice=true
                break
            }
            active.first.evaluateJavascript("window.ocVoiceActive?.('${active.second}')") { ready ->
                if(ready!="true" && voiceRequest.get()===active) stopVoice=true
            }
        }
    }
    fun startVoice(view: WebView, id: String) {
        if (view !== viewRef.get() || !WebRoutes.isServerPage(view.url.orEmpty(), ServerManager.currentPort())) return
        if (!id.matches(Regex("[0-9a-f-]{36}"))) return
        if (voiceRequest.get()==(view to id)) {
            stopVoice=true
            return
        }
        if (!voiceRequest.compareAndSet(null, view to id)) {
            view.evaluateJavascript("window.ocVoiceResult?.('$id','')",null)
            return
        }
        stopVoice=false
        localRecording=true
    }
    // Delayed page-fix passes and evaluateJavascript callbacks can outlive the WebView after a
    // renderer crash or a fast teardown. Touching a destroyed WebView is undefined and could throw.
    val viewAlive = remember(webGeneration) { java.util.concurrent.atomic.AtomicBoolean(true) }
    // The JS bridge is visible to every frame. A per-WebView nonce, injected only into the main
    // frame's script, keeps a remote iframe from calling native code (the origin check would pass,
    // because it sees the top-level URL).
    val videoStream = remember(webGeneration) { VideoStream() }
    val bridgeNonce = remember(webGeneration) { BridgeNonce.create() }
    val routeBridge: RouteBridge = remember(webGeneration) {
        RouteBridge(
            nonce = bridgeNonce,
            isAllowed = { url -> WebRoutes.isServerPage(url, ServerManager.currentPort()) },
            onRoute = { url ->
                currentPage.set(url)
                lastPage.value = pageStore.save(url)
            },
        )
    }
    val downloadBridge: DownloadBridge = remember(webGeneration) {
        DownloadBridge(
            context = context,
            nonce = bridgeNonce,
            isAllowed = { WebRoutes.isServerPage(currentPage.get(), ServerManager.currentPort()) },
            onReload = { viewRef.get()?.let(::reloadPage) },
        )
    }

    LaunchedEffect(context) {
        while (true) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { clearBrowserImages(context.filesDir) }
            kotlinx.coroutines.delay(300000)
        }
    }
    val browserSlots = remember { androidx.compose.runtime.mutableStateMapOf<String,BrowserSlot>() }
    val pausedSlot = BrowserSlot(0f,0f,0f,0f)
    fun pauseTabs() {
        browserSlots.keys.toList().forEach { browserSlots[it] = pausedSlot }
    }
    val view = remember(webGeneration) {
        WebView(context).apply {
            bindBrowserSlot { session, slot ->
                if (viewAlive.get()) {
                    if (slot == null) browserSlots.remove(session)
                    else if (slot.visible) {
                        pauseTabs()
                        browserSlots[session] = slot
                    } else if (session in browserSlots) browserSlots[session] = pausedSlot
                }
            }
            val gate = BrowserTouchGate()
            setOnTouchListener { host, event ->
                val action = event.actionMasked
                if (gate.filter(action == android.view.MotionEvent.ACTION_DOWN,
                        action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL,
                        browserSlots.values.firstOrNull { it.visible && !it.portrait }, event.x, event.y, host.width, host.height)) return@setOnTouchListener true
                if (event.actionMasked == android.view.MotionEvent.ACTION_UP) lastTapY[0] = event.y.toInt()
                false
            }
            setBackgroundColor(0xFF0A0A0A.toInt())
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.allowFileAccessFromFileURLs = false
            settings.allowUniversalAccessFromFileURLs = false
            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.textZoom = 100
            // Buttons and links that request a new window (target=_blank, window.open) are common
            // in the web app. Without these two flags the WebView silently drops them, which looks
            // like a dead button. The app is single-tab, so the popup's first URL is routed into
            // this WebView (local pages) or the system browser (everything else).
            settings.setSupportMultipleWindows(true)
            settings.javaScriptCanOpenWindowsAutomatically = true
            // `<a download>` on a blob: or data: URL does nothing in a WebView. The page script
            // forwards those bytes here instead of losing them. The bridge refuses calls unless the
            // main frame is still the app's own server and the caller has the frame nonce.
            addJavascriptInterface(downloadBridge, "AndroidDownload")
            addJavascriptInterface(routeBridge, "AndroidRoute")
            setDownloadListener { url, userAgent, contentDisposition, mimeType, contentLength ->
                // Only HTTP(S) downloads reach this listener; blobs go through the bridge. A file
                // served by the local server needs the Basic credential, and the system browser
                // cannot supply it, so fetch it natively. Everything else belongs to the browser.
                if (WebRoutes.isServerPage(url, ServerManager.currentPort())) {
                    downloadFromServer(context, url, userAgent, contentDisposition, mimeType, contentLength, downloadBridge)
                } else {
                    runCatching { Uri.parse(url) }.getOrNull()?.let { openExternally(context, it) }
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view:WebView, request:android.webkit.WebResourceRequest):android.webkit.WebResourceResponse? {
                    if(WebRoutes.isServerPage(request.url.toString(), ServerManager.currentPort()) &&
                        WebRoutes.isServerPage(currentPage.get(),ServerManager.currentPort())) {
                        if(request.url.path=="/__oc_winter.webp")
                            return android.webkit.WebResourceResponse("image/webp",null,context.assets.open("winter.webp"))
                        return videoStream.serve(request)
                    }
                    return null
                }
                override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                    videoStream.clear()
                    super.onPageStarted(view, url, favicon)
                    pauseTabs()
                    // `currentPage` is what the download bridge checks; it must be updated even for
                    // a remote URL so a page that is not the local app cannot write files.
                    currentPage.set(url)
                    if (WebRoutes.isServerPage(url, ServerManager.currentPort())) {
                        // The SPA registers a PWA worker that the local server does not serve
                        // (`/sw.js` is a 404). A failed install leaves a registration stuck in
                        // "installing" forever, so replace register() as early as possible.
                        view.evaluateJavascript(SERVICE_WORKER_GUARD, null)
                        lastPage.value = pageStore.save(url)
                    }
                }

                override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail?): Boolean {
                    // The OS reclaimed or killed the renderer. Returning false makes the whole app
                    // crash, so take the hit here: build a new WebView and reload the last page.
                    Log.e(
                        "MainActivity",
                        "WebView renderer gone: crashed=${detail?.didCrash()}, priority=${detail?.rendererPriorityAtExit()}",
                    )
                    // The pending file chooser lives in the dead view; release it so a later
                    // picker result cannot feed a callback that will never be delivered.
                    pendingFile?.onReceiveValue(null)
                    pendingFile = null
                    webGeneration++
                    return true
                }

                override fun onPageCommitVisible(view: WebView, url: String) {
                    super.onPageCommitVisible(view, url)
                    if (WebRoutes.isServerPage(url, ServerManager.currentPort())) {
                        view.evaluateJavascript(SERVICE_WORKER_GUARD, null)
                    }
                    applyPageFixes(view, bridgeNonce) { viewAlive.get() }
                }

                override fun onPageFinished(view: WebView, url: String) {
                    super.onPageFinished(view, url)
                    if (WebRoutes.isServerPage(url, ServerManager.currentPort())) {
                        view.evaluateJavascript(context.assets.open("browser-tab.js").bufferedReader().use { it.readText() }, null)
                        val liveTabs = org.json.JSONArray(browserSlots.keys.toList())
                        view.evaluateJavascript("window.ocBrowserTab?.recover($liveTabs)", null)
                        view.evaluateJavascript(context.assets.open("chat-voice.js").bufferedReader().use { it.readText() }, null)
                        view.evaluateJavascript(context.assets.open("chat-talk.js").bufferedReader().use { it.readText() }, null)
                        view.evaluateJavascript(context.assets.open("winter.js").bufferedReader().use { it.readText() },null)
                        view.evaluateJavascript(context.assets.open("theme-studio.js").bufferedReader().use { it.readText() },null)
                        val theme=ai.opencode.infinite.runtime.Designer.saved(context)
                        view.evaluateJavascript(context.assets.open("designer.js").bufferedReader().use { it.readText() }+"\nwindow.ocTheme?.($theme)",null)
                        view.evaluateJavascript(context.assets.open("activity-hide.js").bufferedReader().use { it.readText() }, null)
                        view.evaluateJavascript(context.assets.open("chat-file-links.js").bufferedReader().use { it.readText() }, null)
                    }
                    // This WebView resolves viewport units (100vh/100dvh) against a zero-height
                    // initial containing block, so the app's h-dvh root collapses to 2px and every
                    // popup sized with dvh collapses too. Pixel heights cover the root; the unit
                    // rewrite below covers the dialogs and drawers. Reapply after the first layout
                    // pass and again after lazily loaded stylesheets have landed.
                    val fix = { applyPageFixes(view, bridgeNonce) { viewAlive.get() } }
                    fix()
                    view.postDelayed({ fix() }, 350)
                    view.postDelayed({ fix() }, 1500)
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean {
                    // A subframe that leaves the app is content, not navigation: sending it to the
                    // browser breaks embedded sign-in and preview panes.
                    if (!request.isForMainFrame) return false
                    val url = request.url
                    if (url.scheme == "oc-design") {
                        val action=url.host.orEmpty()
                        if(request.hasGesture() && action in setOf("models","ask","save","library","store","remove") &&
                            WebRoutes.isServerPage(view.url.orEmpty(),ServerManager.currentPort())) {
                            view.evaluateJavascript("window.ocDesignInput?.()") { raw ->
                                if(!viewAlive.get() || !WebRoutes.isServerPage(view.url.orEmpty(),ServerManager.currentPort())) return@evaluateJavascript
                                val input=runCatching { org.json.JSONObject(raw) }.getOrNull() ?: return@evaluateJavascript
                                val ticket=input.optLong("ticket")
                                importScope.launch {
                                    val result=if(designerBusy.compareAndSet(false,true)) try {
                                        suspend fun call()=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                            runCatching { ai.opencode.infinite.runtime.Designer.handle(context,action,input) }
                                                .getOrElse { org.json.JSONObject().put("error","ทำรายการไม่ได้ ตรวจการเชื่อมต่อหรือโมเดล") }
                                        }
                                        if(action=="ask" && input.optBoolean("studio") && input.optBoolean("staged")){
                                            val targets=input.optJSONArray("targets") ?: org.json.JSONArray()
                                            val requested=(0 until targets.length()).map { targets.optString(it) }
                                            val groups=listOf(listOf("scene","wall"),listOf("particle","badge","corner"),listOf("divider","composer","footer"))
                                                .map { group -> group.filter { it in requested } }.filter { it.isNotEmpty() }
                                            var finalResult=org.json.JSONObject().put("finished",true)
                                            for((index,group) in groups.withIndex()){
                                                if(!viewAlive.get() || !WebRoutes.isServerPage(view.url.orEmpty(),ServerManager.currentPort()))break
                                                val batch=org.json.JSONArray(group)
                                                input.put("targets",batch)
                                                val part=call()
                                                if(!viewAlive.get() || !WebRoutes.isServerPage(view.url.orEmpty(),ServerManager.currentPort()))break
                                                val ack=kotlinx.coroutines.CompletableDeferred<Boolean>()
                                                view.evaluateJavascript("window.ocDesignStep?.($ticket,$index,$batch,$part)") { ack.complete(it=="true") }
                                                val proceed=kotlinx.coroutines.withTimeoutOrNull(5000L){ack.await()}==true
                                                if(part.has("error") || !proceed){
                                                    finalResult.put("stopped",true)
                                                    break
                                                }
                                                val patch=part.optJSONObject("patch") ?: break
                                                val theme=input.getJSONObject("theme")
                                                val layers=theme.optJSONObject("assets") ?: org.json.JSONObject()
                                                for(key in patch.keys())if(key!="assets")theme.put(key,patch.get(key))
                                                patch.optJSONObject("assets")?.let { a -> for(key in a.keys())layers.put(key,a.get(key)) }
                                                theme.put("assets",layers).put("preset","studio")
                                                input.put("mode","template")
                                            }
                                            finalResult
                                        } else call()
                                    } finally { designerBusy.set(false) }
                                    else org.json.JSONObject().put("error","รอคำขอก่อนหน้าเสร็จแล้วลองอีกครั้ง")
                                    if(viewAlive.get() && WebRoutes.isServerPage(view.url.orEmpty(),ServerManager.currentPort()))
                                        view.evaluateJavascript("window.ocDesignResult?.($ticket,$result)",null)
                                }
                            }
                        }
                        return true
                    }
                    if (url.scheme == "opencode-settings") {
                        if(request.hasGesture() && !importer.busy && WebRoutes.isServerPage(view.url.orEmpty(),ServerManager.currentPort())) {
                            when(url.host) {
                                "attach" -> runCatching { importPicker.launch(arrayOf("*/*")) }.onFailure { importAction { "เปิดตัวเลือกไฟล์ไม่ได้" } }
                                "remove" -> importAction { importer.remove(url.lastPathSegment.orEmpty().toInt()) }
                                "analyze" -> importAction { importer.analyze() }
                                "install" -> {
                                    val ids=url.lastPathSegment.orEmpty().split(",").mapNotNull { it.toIntOrNull() }.toSet()
                                    val summary=importer.summary(ids)
                                    if(summary.isNotBlank()) {
                                        android.app.AlertDialog.Builder(context).setTitle("ติดตั้งส่วนขยายที่เลือก?")
                                            .setMessage(summary)
                                            .setPositiveButton("ติดตั้ง") { _,_ -> importAction { importer.install(ids) } }
                                            .setNegativeButton("ยกเลิก") { _,_ -> importAction { "" } }
                                            .setOnCancelListener { importAction { "" } }.show()
                                    } else importAction { "กรุณาเลือกรายการใหม่" }
                                }
                            }
                        }
                        if (url.host == "extensions" && request.hasGesture() &&
                            WebRoutes.isServerPage(view.url.orEmpty(), ServerManager.currentPort())) {
                            ai.opencode.infinite.ui.initialExtensionTab = when(url.lastPathSegment) {
                                "plugins" -> 1
                                "skills" -> 2
                                else -> 0
                            }
                            ai.opencode.infinite.ui.settingsPage = ai.opencode.infinite.ui.SettingsPage.Extensions
                            controller.openSheet(ai.opencode.infinite.engine.Sheet.Settings)
                        }
                        return true
                    }
                    if (url.scheme == "opencode-voice") {
                        if (!request.hasGesture() || url.host != "dictate" ||
                            !WebRoutes.isServerPage(view.url.orEmpty(), ServerManager.currentPort())) return true
                        val id = url.lastPathSegment ?: return true
                        startVoice(view, id)
                        return true
                    }
                    if(url.scheme=="opencode-video") {
                        val id=url.lastPathSegment.orEmpty()
                        if(request.hasGesture() && id.matches(Regex("[a-zA-Z0-9-]{8,64}")) &&
                            WebRoutes.isServerPage(view.url.orEmpty(), ServerManager.currentPort())) {
                            openInlineMedia(context,url.getQueryParameter("path").orEmpty(),url.getQueryParameter("dir").orEmpty(),view.url.orEmpty()) { file ->
                                if(viewAlive.get() && WebRoutes.isServerPage(view.url.orEmpty(),ServerManager.currentPort())) {
                                    val src=videoStream.grant(file)
                                    view.evaluateJavascript("window.ocPlayVideo?.('$id','$src')",null)
                                }
                            }
                        }
                        return true
                    }
                    if (WebRoutes.isServerPage(url.toString(), ServerManager.currentPort())) return false
                    openExternally(context, url)
                    return true
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(message: android.webkit.ConsoleMessage): Boolean {
                    // Keep the JS console in logcat. Without this a dead button leaves no trace at
                    // all on a release build. The page can log request URLs, so redact anything
                    // that looks like a credential before it reaches the system log.
                    val text = LogRedaction.redact(message.message().take(2_000))
                    Log.d("WebView", "${message.messageLevel()} ${message.sourceId()}:${message.lineNumber()} $text")
                    return true
                }

                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: Message?,
                ): Boolean {
                    val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                    val main = view
                    val popup = WebView(context)
                    popup.webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(v: WebView, request: android.webkit.WebResourceRequest): Boolean {
                            if (!request.isForMainFrame) return false
                            val url = request.url.toString()
                            if (WebRoutes.isServerPage(url, ServerManager.currentPort())) {
                                main?.loadUrl(url)
                            } else {
                                openExternally(context, request.url)
                            }
                            popup.post { popup.destroy() }
                            return true
                        }
                    }
                    transport.webView = popup
                    resultMsg.sendToTarget()
                    return true
                }

                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?,
                ): Boolean {
                    pendingFile?.onReceiveValue(null)
                    pendingFile = filePathCallback
                    pendingMultiple = fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE
                    // The contract takes MIME types. Entries like ".pdf" are not MIME types and
                    // would make the picker empty, so only pass real types and fall back to any.
                    val accept = fileChooserParams?.acceptTypes
                        ?.filter { it.contains("/") && it.isNotBlank() }
                        ?.toTypedArray()
                    return try {
                        val types = if (accept.isNullOrEmpty()) arrayOf("*/*") else accept
                        if (types.any { it == "*/*" || it.startsWith("image/") }) pickerTypes = types
                        else filePicker.launch(types)
                        true
                    } catch (_: Throwable) {
                        pendingFile = null
                        false
                    }
                }
            }
        }
    }

    LaunchedEffect(view) { view.serveBrowserLauncher() }
    // The AI's live-browser tools touch show.trigger. Bring up the native remote-control
    // panel automatically unless the user closed or minimized it for this session.
    LaunchedEffect(view, server.running) {
        if (!server.running) return@LaunchedEffect
        val trigger = ai.opencode.infinite.ui.LiveBrowser.triggerFile(context)
        var seen = trigger.lastModified()
        var seenLen = trigger.length()
        while (true) {
            delay(450)
            val modified = trigger.lastModified()
            val length = trigger.length()
            if (modified == 0L || (modified == seen && length == seenLen)) continue
            seen = modified
            seenLen = length
            if (!viewAlive.get() || !WebRoutes.isServerPage(view.url.orEmpty(), ServerManager.currentPort())) continue
            view.evaluateJavascript("window.ocBrowserTab?.autoOpen()", null)
        }
    }
    DisposableEffect(view) {
        viewRef.set(view)
        onDispose {
            videoStream.clear()
            viewAlive.set(false)
            localRecording = false
            voiceRequest.set(null)
            TalkState.open = false
            if (viewRef.compareAndSet(view, null)) {
                downloadBridge.close()
            }
            pickerTypes = null
            pendingFile?.onReceiveValue(null)
            pendingFile = null
            try {
                (view.parent as? android.view.ViewGroup)?.removeView(view)
                view.destroy()
            } catch (_: Throwable) {
            }
        }
    }

    LaunchedEffect(server.running, server.port, server.generation, view) {
        if (!server.running) return@LaunchedEffect
        val token = ServerManager.authToken()
        val base = "http://127.0.0.1:${server.port}"
        val current = lastPage.value ?: view.url
        if (!WebRoutes.isLocal(current)) {
            view.loadUrl(WebRoutes.withAuthToken("$base/", token))
            return@LaunchedEffect
        }
        // The server restarted (workspace switch, watchdog, engine update): reload the page the
        // user was on. Loading `home` here used to throw the open session away every restart.
        val target = WebRoutes.restoredPage(current!!, base, token)
        if (view.url == target) view.reload() else view.loadUrl(target)
    }

    LaunchedEffect(server.running, server.port) {
        if (!server.running) return@LaunchedEffect
        controller.attachServer("http://127.0.0.1:${server.port}", ServerManager.password())
        controller.boot()
    }

    LaunchedEffect(ui.openSession) {
        val target = ui.openSession ?: return@LaunchedEffect
        view.loadUrl(target)
        controller.consumeOpenSession()
    }

    // A manual IP change moves the page to the network the limit was recorded on, so the stored reset
    // time is stale. The web app also holds the limit in memory, so clearing the key alone left the
    // composer replaced by the "Free limit reached" card. Reload once after every successful change.
    var handledRotation by remember { mutableStateOf(ui.rotation) }
    LaunchedEffect(ui.rotation) {
        if (ui.rotation == handledRotation) return@LaunchedEffect
        handledRotation = ui.rotation
        view.evaluateJavascript(FREE_LIMIT_JS) {
            // The page can be gone by the time the script returns (activity finishing or a renderer
            // crash); reloading then would touch a destroyed WebView.
            if (viewAlive.get()) reloadPage(view)
        }
    }

    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    // Token accounting and the connection check only matter while the UI is visible. Running them
    // from a backgrounded activity kept the engine busy for screens nobody was looking at.
    LaunchedEffect(lifecycleState, server.running) {
        if (!lifecycleState.isAtLeast(Lifecycle.State.RESUMED) || !server.running) return@LaunchedEffect
        var ticks = 0
        while (true) {
            delay(5_000)
            controller.refreshTokenStats()
            ticks++
            // A real check through the active route every minute, so the bar cannot keep claiming a
            // connection that died. checkIp has its own lock against pile-ups.
            if (ticks % 12 == 0) {
                if (controller.state.value.booted) controller.refreshStatus() else controller.boot()
            }
        }
    }

    BackHandler(enabled = ui.sheet != ai.opencode.infinite.engine.Sheet.None) {
        controller.closeSheet()
    }
    // A web drawer or menu handles back before the page history does: pressing back with the model
    // selector open must close the selector, not navigate away from the session.
    BackHandler(enabled = ui.sheet == ai.opencode.infinite.engine.Sheet.None) {
        view.evaluateJavascript(BACK_HANDLER_JS) { result ->
            if (!viewAlive.get()) return@evaluateJavascript
            if (result == "true") return@evaluateJavascript
            if (view.canGoBack()) view.goBack() else (context as? android.app.Activity)?.finish()
        }
    }

    val reloadUi: () -> Unit = {
        if (server.running) {
            // Keep the user where they are. The old version loaded the home URL, so tapping
            // Reload UI while reading a session silently threw the session away. A bare reload
            // drops the auth token, so hand the page back to the server the same way boot does.
            if (WebRoutes.isServerPage(view.url, server.port)) {
                reloadPage(view)
            } else {
                view.loadUrl(
                    WebRoutes.withAuthToken(
                        "http://127.0.0.1:${server.port}/",
                        ServerManager.authToken(),
                    ),
                )
            }
        }
    }

    // Explicit "Reset limit" action: clear every stored free-limit timestamp + reload guard, then
    // reload with the auth token. Works even if the stored value is malformed, expired, or missing.
    val resetLimit: () -> Unit = {
        if (server.running && viewAlive.get()) {
            view.evaluateJavascript(FREE_LIMIT_RESET_JS) {
                if (viewAlive.get()) reloadPage(view)
            }
        }
    }

    val barPrefs = remember(context) { context.getSharedPreferences("infinite-layout", 0) }
    var barHidden by remember(barPrefs) { mutableStateOf(barPrefs.getBoolean("hideConnectionBar", false)) }
    fun showBar(show: Boolean) {
        barHidden = !show
        barPrefs.edit().putBoolean("hideConnectionBar", !show).apply()
    }
    Column(Modifier.fillMaxSize().background(Pal.bgBase)) {
        Box(Modifier.fillMaxWidth().weight(1f)) {
            // Keying by generation is what makes renderer-crash recovery visible: AndroidView does
            // not call its factory again when only the captured view changes.
            key(webGeneration) {
                AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
            }
            for ((session, slot) in browserSlots.toMap()) key(session) {
                BrowserTab(session,slot, minimize = {
                    browserSlots[session] = pausedSlot
                    if (viewAlive.get()) view.evaluateJavascript("window.ocBrowserTab?.minimize('$session')", null)
                }) {
                    browserSlots.remove(session)
                    if (viewAlive.get()) view.evaluateJavascript("window.ocBrowserTab?.clear('$session')", null)
                }
            }
            pickerTypes?.let { types ->
                ai.opencode.infinite.ui.AttachmentPopup(lastTapY[0], dismiss = { finishPick(emptyList()) },
                    photos = {
                        pickerTypes = null
                        val images = androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        try {
                            if (pendingMultiple) photoPicker.launch(images) else singlePhoto.launch(images)
                        } catch (_: RuntimeException) {
                            try { filePicker.launch(arrayOf("image/*")) } catch (_: RuntimeException) { finishPick(emptyList()) }
                        }
                    },
                    files = {
                        pickerTypes = null
                        try { filePicker.launch(types) } catch (_: RuntimeException) { finishPick(emptyList()) }
                    })
            }
            if (barHidden && server.running) {
                Surface(
                    onClick = { showBar(true) },
                    modifier = Modifier.align(Alignment.CenterStart).width(34.dp).height(64.dp),
                    shape = RoundedCornerShape(topEnd = 14.dp, bottomEnd = 14.dp),
                    color = Pal.layer2,
                    contentColor = Pal.accent,
                    border = BorderStroke(1.dp, Pal.accent.copy(alpha = 0.8f)),
                    shadowElevation = 6.dp,
                ) {
                    Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text("»", color = Pal.accent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text("แถบ", color = Pal.accent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            if (!server.running) EngineStarting(server)
            ErrorBanner(ui.error) { controller.clearError() }
        }
        if (localRecording) ai.opencode.infinite.ui.VoiceCapture(stopVoice, { level ->
            val active=voiceRequest.get()
            if(active!=null && active.first===view && WebRoutes.isServerPage(view.url.orEmpty(),ServerManager.currentPort()))
                view.evaluateJavascript("window.ocVoiceLevel?.('${active.second}',$level)",null)
        }, { text, finalPart ->
            val active=voiceRequest.get()
            if(active!=null && active.first===view && WebRoutes.isServerPage(view.url.orEmpty(),ServerManager.currentPort())) {
                val words=org.json.JSONObject.quote(text)
                view.evaluateJavascript("window.ocVoiceDraft?.('${active.second}',$words,$finalPart)") { ok ->
                    if(ok!="true" && voiceRequest.get()===active) stopVoice=true
                }
            }
        }) { insertVoice(it) }
        if (TalkState.open) TalkPanel(view, viewAlive) { TalkState.open = false }
        if (!barHidden || !server.running) InfiniteBar(ui, controller, reloadUi, resetLimit) { showBar(false) }
    }
    InfiniteSheet(ui, controller, requestStorage)
}

@Composable
private fun EngineStarting(server: ai.opencode.infinite.runtime.ServerState) {
    val context = LocalContext.current
    Surface(color = Pal.bgBase, modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (server.starting) {
                Text("Starting the local OpenCode Infinite engine…", color = Pal.text, fontSize = 15.sp)
                Spacer(Modifier.height(8.dp))
                Text(
                    "The real server, web UI and Infinite engine run inside this app. First start takes a few seconds.",
                    color = Pal.faint,
                    fontSize = 12.sp,
                )
            } else {
                Text("The local engine is not running", color = Pal.text, fontSize = 15.sp)
                Spacer(Modifier.height(8.dp))
                Text(server.error ?: "It stopped unexpectedly.", color = Pal.danger, fontSize = 12.sp)
                if (server.logTail.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Surface(color = Pal.layer1, shape = RoundedCornerShape(8.dp)) {
                        Text(
                            server.logTail.takeLast(2500),
                            color = Pal.muted,
                            fontSize = 10.sp,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Surface(
                    color = Pal.layer2,
                    shape = RoundedCornerShape(8.dp),
                    onClick = { ServerService.restart(context) },
                ) {
                    Text(
                        "Retry",
                        color = Pal.text,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ErrorBanner(message: String?, onDismiss: () -> Unit) {
    if (message.isNullOrBlank()) return
    Surface(color = Color(0xFF3A1D1D), modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(message, color = Pal.danger, fontSize = 11.sp, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text(
                "Dismiss",
                color = Pal.text,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .padding(4.dp)
                    .clickable { onDismiss() },
            )
        }
    }
}

// One evaluation per pass instead of six: each round trip through the WebView bridge has a cost,
// and `onPageFinished` runs this several times to catch late stylesheets and layouts.
private fun applyPageFixes(view: WebView, nonce: String, alive: () -> Boolean = { true }) {
    if (!alive()) return
    view.evaluateJavascript(pageFixesJs(nonce)) { result ->
        if (alive() && result == "\"reload\"") reloadPage(view)
    }
}

/**
 * Fetches a download that the local server produced. The page's own `<a download>` path handles
 * blobs; this handles `Content-Disposition` responses, which WebView hands to DownloadListener
 * without the Authorization header the server requires. Runs off the main thread; the result is
 * reported with a toast, and the stream is capped by [DownloadBridge.saveStream].
 */
private fun downloadFromServer(
    context: Context,
    url: String,
    userAgent: String?,
    contentDisposition: String?,
    mimeType: String?,
    contentLength: Long,
    bridge: DownloadBridge,
) {
    val name = URLUtil.guessFileName(url, contentDisposition, mimeType)
    if (!DownloadRuntime.gate.tryAcquire()) {
        Toast.makeText(
            context,
            "Too many downloads at once. Try again when one finishes.",
            Toast.LENGTH_LONG,
        ).show()
        return
    }
    try {
        DownloadRuntime.executor.execute {
            val message = try {
                fetchServerDownload(name, url, userAgent, mimeType, contentLength, bridge)
            } catch (t: Throwable) {
                "Could not download the file: ${t.message ?: t.javaClass.simpleName}"
            } finally {
                DownloadRuntime.gate.release()
            }
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
        }
    } catch (t: Throwable) {
        // The pool should never reject a task that holds a permit, but a failure here must not
        // leak the permit or leave the click silent.
        DownloadRuntime.gate.release()
        Toast.makeText(
            context,
            "Could not start the download: ${t.message ?: t.javaClass.simpleName}",
            Toast.LENGTH_LONG,
        ).show()
    }
}

/**
 * Streams one local-server download, following redirects only while they stay on the app's own
 * origin. `HttpURLConnection` would otherwise carry the Basic credential to whatever host the
 * response names.
 */
private fun fetchServerDownload(
    name: String,
    url: String,
    userAgent: String?,
    mimeType: String?,
    contentLength: Long,
    bridge: DownloadBridge,
): String {
    var current = url
    var redirects = 0
    while (true) {
        val connection = (java.net.URL(current).openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 60_000
            instanceFollowRedirects = false
            setRequestProperty("Authorization", "Basic ${ServerManager.authToken()}")
            userAgent?.takeIf { it.isNotBlank() }?.let { setRequestProperty("User-Agent", it) }
        }
        try {
            val code = connection.responseCode
            if (code in 300..399) {
                val location = connection.getHeaderField("Location")
                if (location.isNullOrBlank()) return "Could not download the file: HTTP $code without a location"
                if (++redirects > MAX_DOWNLOAD_REDIRECTS) {
                    return "Could not download the file: too many redirects"
                }
                val next = WebRoutes.redirectTarget(current, location, ServerManager.currentPort())
                    ?: return "Could not download the file: redirect left the local server"
                current = next
                continue
            }
            if (code !in 200..299) {
                return "Could not download the file: HTTP $code"
            }
            val stream = connection.inputStream
            // DownloadListener often reports -1 even when the response carries a length; use
            // the connection's own value so large downloads get a determinate notification.
            val length = connection.contentLengthLong.takeIf { it >= 0 } ?: contentLength
            return bridge.saveStream(name, mimeType ?: connection.contentType.orEmpty(), stream, length)
        } finally {
            runCatching { connection.disconnect() }
        }
    }
}

// The SPA calls navigator.serviceWorker.register('/sw.js') during hydration. The local server has
// no /sw.js, so that call fails and leaves a registration stuck in "installing" forever. Replace
// register() before hydration and drop any registration a previous build installed. WebView does
// not route the worker script fetch through shouldInterceptRequest, so the script itself cannot be
// replaced from here; blocking register() is what actually keeps the registration table clean.
private const val SERVICE_WORKER_GUARD = """
(function () {
  try {
    if (!navigator.serviceWorker || navigator.serviceWorker.__ociGuard) return;
    navigator.serviceWorker.__ociGuard = true;
    navigator.serviceWorker.register = function () {
      return Promise.reject(new Error('service worker disabled by the app'));
    };
    navigator.serviceWorker.getRegistrations().then(function (items) {
      for (var i = 0; i < items.length; i++) items[i].unregister();
    }).catch(function () {});
  } catch (error) {}
})();
"""

private const val MAX_DOWNLOAD_REDIRECTS = 5

// The WebView's first load carries `?auth_token=`, and the web app removes it from the address bar
// after storing it in memory only. A bare reload therefore comes back unauthenticated and shows the
// Connect-to-a-server screen, so every reload this app triggers has to put the token back.
private fun reloadPage(view: WebView) {
    val current = view.url ?: return
    if (!WebRoutes.isServerPage(current, ServerManager.currentPort())) return
    view.loadUrl(WebRoutes.withAuthToken(current, ServerManager.authToken()))
}

// The web app remembers a free-usage reset time in localStorage. It stores it as a future timestamp
// for the network the limit was hit on, and replaces the composer with a "Free limit reached" card
// until then. Once the connection is on another IP the limit is gone, so the stored timestamp is
// stale: drop every free-limit key (expired, malformed or alternate-prefix too), return "reload" and
// the native side reloads with the auth token so the composer mounts again. The guard stops a loop
// if a page ever writes the timestamp back while reloading.
private const val FREE_LIMIT_JS = """
(function () {
  var guard = 'opencode.android.free-limit-reload';
  var removed = false;
  try {
    var keys = [];
    for (var i = 0; i < localStorage.length; i++) {
      var k = localStorage.key(i);
      if (k && /(^|[:.])free-limit$/.test(k)) keys.push(k);
    }
    for (var j = 0; j < keys.length; j++) {
      try {
        localStorage.removeItem(keys[j]);
        if (localStorage.getItem(keys[j]) === null) removed = true;
      } catch (e) {}
    }
  } catch (e) {
    return 'read-failed';
  }
  if (!removed) return 'clear';
  try {
    var last = Number(sessionStorage.getItem(guard) || 0);
    if (Date.now() - last < 10000) return 'cleared-guarded';
    sessionStorage.setItem(guard, String(Date.now()));
  } catch (e) {}
  return 'reload';
})();
"""

// Explicit menu action: drop every stored free-limit timestamp (including malformed/expired values
// and alternate storage prefixes) and the reload guard, then the caller reloads the page. Unlike
// FREE_LIMIT_JS this does not depend on the stored reset time still being in the future, so a stale
// card can always be recovered without reinstalling the app.
private const val FREE_LIMIT_RESET_JS = """
(function () {
  var removed = 0;
  try {
    var keys = [];
    for (var i = 0; i < localStorage.length; i++) {
      var k = localStorage.key(i);
      if (k && /(^|[:.])free-limit$/.test(k)) keys.push(k);
    }
    for (var j = 0; j < keys.length; j++) {
      try {
        localStorage.removeItem(keys[j]);
        if (localStorage.getItem(keys[j]) === null) removed++;
      } catch (e) {}
    }
  } catch (e) {}
  try { sessionStorage.removeItem('opencode.android.free-limit-reload'); } catch (e) {}
  return String(removed);
})();
"""

// The web app renders its add (+) menu only for non-touch pointers, so a phone gets no attach
// control inside the composer card. This injects one: a + at the start of the model/agent chip row,
// inside the rounded input box, which clicks the composer's own hidden file input. The page's
// change handler then adds the chosen photos/files through the normal attachment pipeline.
private const val COMPOSER_PLUS_JS = """
(function () {
  if (window.__ociComposerPlus) return;
  window.__ociComposerPlus = true;

  function pick(button) {
    var node = button;
    while (node && node !== document.body) {
      var input = node.querySelector ? node.querySelector('input[type="file"]') : null;
      if (input) {
        input.click();
        return;
      }
      node = node.parentElement;
    }
  }

  function addButton(row) {
    if (row.querySelector(':scope > button[data-oci-attach]')) return;
    var button = document.createElement('button');
    button.type = 'button';
    button.setAttribute('data-oci-attach', '');
    button.setAttribute('aria-label', 'Add files or photos');
    button.style.cssText = [
      'flex:0 0 auto',
      'width:34px',
      'height:34px',
      'margin:0 4px 0 2px',
      'padding:0',
      'border-radius:9px',
      'border:1px solid var(--v2-border-border-base, rgba(255,255,255,0.16))',
      'background:var(--v2-background-bg-layer-01, rgba(255,255,255,0.06))',
      'color:var(--v2-text-text-base, #ededed)',
      'display:flex',
      'align-items:center',
      'justify-content:center',
      'cursor:pointer',
      '-webkit-tap-highlight-color:transparent'
    ].join(';');
    button.innerHTML =
      '<svg width="19" height="19" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round"><path d="M12 5v14"/><path d="M5 12h14"/></svg>';
    button.addEventListener('click', function (event) {
      event.preventDefault();
      event.stopPropagation();
      pick(button);
    });
    row.insertBefore(button, row.firstChild);
  }

  // The touch bar below the composer has its own bare +. With the boxed one inside the composer the
  // bar copy is a duplicate, so it is hidden; the composer button uses the same input either way.
  function hideBarCopy() {
    var bars = document.querySelectorAll('[data-slot="composer-touch-bar"] [data-action="composer-attach-file"]');
    for (var i = 0; i < bars.length; i++) bars[i].style.setProperty('display', 'none', 'important');
  }

  function ensure() {
    var viewports = document.querySelectorAll('[data-slot="composer-controls"]');
    var placed = 0;
    for (var i = 0; i < viewports.length; i++) {
      var row = viewports[i].parentElement;
      if (!row) continue;
      var rect = row.getBoundingClientRect();
      if (rect.width < 80 || rect.height < 20) continue;
      // A desktop layout already has the page's own add menu in this row.
      if (row.querySelector('[data-action="composer-attach"]')) continue;
      addButton(row);
      placed++;
    }
    if (placed) hideBarCopy();
  }

  var timer = 0;
  function schedule() {
    if (timer) return;
    timer = setTimeout(function () {
      timer = 0;
      ensure();
    }, 800);
  }

  new MutationObserver(schedule).observe(document.documentElement, { childList: true, subtree: true });
  window.addEventListener('resize', schedule);
  setInterval(ensure, 3000);
  ensure();
})();
"""

// The app routes with history.pushState, so a document-level listener never fires on a session
// change. Patch the history methods and report the current URL to the native side; the activity
// persists it and reopens it after a process death or renderer crash.
private fun routeJs(nonce: String) = """
(function () {
  if (window.__ociRoute || !window.AndroidRoute) return;
  window.__ociRoute = true;

  function send() {
    try {
      window.AndroidRoute.route(String(location.href), ${jsString(nonce)});
    } catch (error) {}
  }

  var push = history.pushState;
  history.pushState = function () {
    var result = push.apply(this, arguments);
    send();
    return result;
  };

  var replace = history.replaceState;
  history.replaceState = function () {
    var result = replace.apply(this, arguments);
    send();
    return result;
  };

  window.addEventListener('popstate', send);
  window.addEventListener('hashchange', send);
  send();
})();
"""

// WebView ignores `<a download>` when the href is a blob: or data: URL, and the page revokes the
// object URL right after the click. Patch the link click before anything else can run, convert the
// blob to base64, and delay revocation so the read finishes. The bridge writes the file to
// Downloads/OpenCode and toasts the location.
private fun downloadJs(nonce: String) = """
(function () {
  if (window.__ociDownloads || !window.AndroidDownload) return;
  window.__ociDownloads = true;

  var NONCE = ${jsString(nonce)};
  // 256 KiB of source becomes ~350 KiB of base64. Reading the whole blob at once used to build a
  // second and third copy of an arbitrarily large export in the page and in the app heap.
  var CHUNK = 256 * 1024;

  function read(blob) {
    return new Promise(function (resolve, reject) {
      var reader = new FileReader();
      reader.onload = function () {
        var result = String(reader.result || '');
        var comma = result.indexOf(',');
        resolve(comma >= 0 ? result.slice(comma + 1) : '');
      };
      reader.onerror = reject;
      reader.readAsDataURL(blob);
    });
  }

  function upload(blob, name) {
    var id = '';
    try {
      // Passing the size lets the native side show a real progress notification for a large
      // export. Older app builds only have begin(); keep that path working.
      if (window.AndroidDownload.beginSized) {
        id = String(window.AndroidDownload.beginSized(name, blob.type || '', blob.size, NONCE) || '');
      } else {
        id = String(window.AndroidDownload.begin(name, blob.type || '', NONCE) || '');
      }
    } catch (error) {
      return;
    }
    if (!id || id.charAt(0) === '!') {
      if (id) console.warn('download rejected: ' + id.slice(1));
      return;
    }
    var offset = 0;
    function step() {
      if (offset >= blob.size) {
        window.AndroidDownload.finish(id, NONCE);
        return;
      }
      var slice = blob.slice(offset, Math.min(offset + CHUNK, blob.size));
      offset += slice.size;
      read(slice).then(function (data) {
        var result = String(window.AndroidDownload.append(id, data, NONCE) || '');
        if (result !== 'ok') {
          window.AndroidDownload.abort(id, NONCE);
          console.warn('download failed: ' + result.replace(/^!/, ''));
          return;
        }
        step();
      }).catch(function () {
        window.AndroidDownload.abort(id, NONCE);
      });
    }
    step();
  }

  // The page revokes a blob URL immediately after the click. Keep the URL alive only until the
  // download read finishes, then revoke it, so media caches are not held longer than needed.
  var pending = [];
  var revoke = URL.revokeObjectURL;
  URL.revokeObjectURL = function (url) {
    if (typeof url === 'string' && pending.indexOf(url) !== -1) return;
    return revoke.call(URL, url);
  };

  function finish(href) {
    var index = pending.indexOf(href);
    if (index !== -1) pending.splice(index, 1);
    revoke.call(URL, href);
  }

  function send(anchor) {
    var href = anchor.href || '';
    if (href.indexOf('blob:') !== 0 && href.indexOf('data:') !== 0) return false;
    var name = anchor.getAttribute('download') || 'download';
    var blobUrl = href.indexOf('blob:') === 0;
    if (blobUrl) pending.push(href);
    fetch(href)
      .then(function (response) { return response.blob(); })
      .then(function (blob) { upload(blob, name); })
      .catch(function () {})
      .then(function () { if (blobUrl) finish(href); });
    return true;
  }

  var click = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function () {
    if (this.hasAttribute('download') && send(this)) return;
    return click.apply(this, arguments);
  };

  document.addEventListener('click', function (event) {
    var anchor = event.target && event.target.closest ? event.target.closest('a[download]') : null;
    if (!anchor) return;
    if (send(anchor)) {
      event.preventDefault();
      event.stopPropagation();
    }
  }, true);
})();
"""

// The page's own root is `h-dvh`. On this WebView the initial containing block has zero height, so
// 100vh/100dvh/100% all compute to 0 and the root collapses to its 2px padding: the titlebar paints
// but every route body is invisible. Pixel heights bypass the broken unit. The local server never
// benefits from an offline cache, so any service worker left by an older build is removed as well;
// one that survives an app update can serve asset hashes the new server no longer has.
private fun viewportFixJs(nonce: String) = """
(function () {
  function apply() {
    var h = Math.round(window.innerHeight);
    if (!h) return;
    var html = document.documentElement;
    var body = document.body;
    var root = document.getElementById('root');
    if (html) html.style.setProperty('height', h + 'px', 'important');
    if (body) {
      body.style.setProperty('height', h + 'px', 'important');
      body.style.setProperty('overflow', 'hidden', 'important');
    }
    if (root) root.style.setProperty('height', h + 'px', 'important');
  }
  apply();
  if (!window.__ociViewport) {
    window.__ociViewport = true;
    window.addEventListener('resize', apply);
    if (window.visualViewport) window.visualViewport.addEventListener('resize', apply);
  }
  try {
    if (navigator.serviceWorker && !window.__ociServiceWorker) {
      window.__ociServiceWorker = true;
      var hadController = !!navigator.serviceWorker.controller;
      var cleared = Promise.all([
        navigator.serviceWorker.getRegistrations().then(function (items) {
          return Promise.all(items.map(function (item) { return item.unregister(); }));
        }),
        window.caches ? caches.keys().then(function (keys) {
          return Promise.all(keys.map(function (key) { return caches.delete(key); }));
        }) : Promise.resolve()
      ]);
      cleared.then(function () {
        if (hadController && !sessionStorage.getItem('ociServiceWorkerReload')) {
          sessionStorage.setItem('ociServiceWorkerReload', '1');
          // A bare location.reload() loses ?auth_token= and shows the pairing screen. Ask the
          // native side, which knows the token and reloads the current page with it.
          if (window.AndroidDownload && AndroidDownload.reload) AndroidDownload.reload(${jsString(nonce)});
        }
      }).catch(function () {});
    }
  } catch (error) {}
})();
"""

// Runs on the Android back gesture. A visible drawer, menu or dialog gets Escape and consumes the
// press; otherwise the activity falls through to WebView history and then to normal back behavior.
private const val BACK_HANDLER_JS = """
(function () {
  function visible(el) {
    var style = getComputedStyle(el);
    if (style.visibility === 'hidden' || style.display === 'none') return false;
    var rect = el.getBoundingClientRect();
    return rect.width > 0 && rect.height > 0;
  }
  var candidates = document.querySelectorAll(
    '[role="dialog"],[role="menu"],[role="listbox"],[data-slot="mobile-drawer-overlay"],[data-slot="mobile-drawer-content"]'
  );
  for (var i = 0; i < candidates.length; i++) {
    if (!visible(candidates[i])) continue;
    var event = { key: 'Escape', code: 'Escape', keyCode: 27, which: 27, bubbles: true, cancelable: true };
    document.dispatchEvent(new KeyboardEvent('keydown', event));
    document.dispatchEvent(new KeyboardEvent('keyup', event));
    return true;
  }
  return false;
})();
"""

// Same bug, second half: every rule written with a viewport unit (`max-height: min(75dvh, ...)`,
// `--dialog-height: min(calc(100vh - 32px), 368px)`, drawer heights) computes to 0, so drawers and
// dialogs open in the DOM but stay collapsed and invisible. Rewrite the units in the CSSOM to pixels
// from the real viewport. The original declaration text is kept per style block so a resize or
// orientation change recomputes from the authored value instead of the previous pixel value. New
// stylesheets (the app loads CSS chunks lazily) are picked up by the observer.
private const val VIEWPORT_UNITS_JS = """
(function () {
  if (window.__ociUnits) return;
  window.__ociUnits = true;

  var UNIT = /(-?(?:\d+|\d*\.\d+))(dvh|svh|lvh|vh|dvw|svw|lvw|vw|vmax|vmin)\b/g;
  var originals = new WeakMap();

  function pixel(match, number, unit) {
    var two = unit.slice(-2);
    var base = two === 'vw' ? window.innerWidth
      : two === 'vh' ? window.innerHeight
      : unit === 'vmax' ? Math.max(window.innerWidth, window.innerHeight)
      : Math.min(window.innerWidth, window.innerHeight);
    return (parseFloat(number) * base) / 100 + 'px';
  }

  function transform(text) {
    if (!text || text.indexOf('url(') !== -1) return text;
    UNIT.lastIndex = 0;
    return text.replace(UNIT, pixel);
  }

  function rewriteStyle(style) {
    var map = originals.get(style);
    if (!map) {
      map = {};
      originals.set(style, map);
      for (var i = 0; i < style.length; i++) {
        var name = style[i];
        map[name] = style.getPropertyValue(name);
      }
    }
    for (var property in map) {
      var value = transform(map[property]);
      if (value !== map[property]) {
        style.setProperty(property, value, style.getPropertyPriority(property));
      }
    }
  }

  function walk(rules) {
    if (!rules) return;
    for (var i = 0; i < rules.length; i++) {
      var rule = rules[i];
      if (rule.style) rewriteStyle(rule.style);
      if (rule.cssRules) walk(rule.cssRules);
      if (rule.styleSheet) walkSheet(rule.styleSheet);
    }
  }

  function walkSheet(sheet) {
    if (!sheet || sheet.__ociUnits) return;
    var rules;
    try {
      rules = sheet.cssRules;
    } catch (error) {
      return;
    }
    if (!rules || !rules.length) return;
    sheet.__ociUnits = true;
    walk(rules);
  }

  function apply() {
    var sheets = document.styleSheets;
    for (var i = 0; i < sheets.length; i++) walkSheet(sheets[i]);
  }

  function watch() {
    if (window.__ociUnitsObserver) return;
    window.__ociUnitsObserver = true;
    var observer = new MutationObserver(function (entries) {
      for (var i = 0; i < entries.length; i++) {
        var nodes = entries[i].addedNodes;
        for (var j = 0; j < nodes.length; j++) {
          var node = nodes[j];
          if (node.nodeType !== 1) continue;
          if (node.tagName === 'LINK' || node.tagName === 'STYLE') {
            apply();
            node.addEventListener('load', apply);
          }
        }
      }
    });
    observer.observe(document.head || document.documentElement, { childList: true, subtree: true });
    var links = document.querySelectorAll('link[rel="stylesheet"]');
    for (var i = 0; i < links.length; i++) links[i].addEventListener('load', apply);
    window.addEventListener('resize', apply);
    if (window.visualViewport) window.visualViewport.addEventListener('resize', apply);
    window.addEventListener('load', apply);
  }

  apply();
  watch();
})();
"""

// Evaluated together so the page is touched once per pass instead of six times. FREE_LIMIT_JS is
// last because its IIFE value is what the callback reads ("reload" means the stored limit was stale).
private fun pageFixesJs(nonce: String): String = listOf(
    viewportFixJs(nonce),
    VIEWPORT_UNITS_JS,
    downloadJs(nonce),
    routeJs(nonce),
    COMPOSER_PLUS_JS,
    FREE_LIMIT_JS,
).joinToString(";\n")

/** A JavaScript single-quoted string. The nonce is base64url, but keep the helper honest. */
private fun jsString(value: String): String =
    "'" + value.replace("\\", "\\\\").replace("'", "\\'") + "'"

