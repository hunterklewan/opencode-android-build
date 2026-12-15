package ai.opencode.infinite

import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import java.security.MessageDigest

/**
 * Keeps the native side pointing at the web app's current route.
 *
 * The app is a single-page app: opening a session changes `history.pushState`, not the document,
 * so `WebViewClient.onPageStarted` keeps reporting the home URL. On a process death that meant the
 * user came back to Home. The injected page script reports every route change here; the activity
 * persists it and reopens it on the next launch or after a renderer crash.
 *
 * The bridge is visible to every frame, so the caller must present the per-WebView nonce and the
 * URL must be on the active server origin. A bare prefix check (`startsWith("http://127.0.0.1")`)
 * would also accept `http://127.0.0.1.evil.example/`.
 */
class RouteBridge(
    private val nonce: String,
    private val isAllowed: (String) -> Boolean,
    private val onRoute: (String) -> Unit,
) {
    @JavascriptInterface
    fun route(url: String, nonce: String) {
        if (!MessageDigest.isEqual(nonce.toByteArray(), this.nonce.toByteArray())) return
        if (url.length > MAX_URL) return
        if (!isAllowed(url)) return
        Handler(Looper.getMainLooper()).post { onRoute(url) }
    }

    private companion object {
        const val MAX_URL = 8_192
    }
}
