package ai.opencode.infinite

import java.security.SecureRandom
import java.util.Base64

/**
 * Per-WebView secret that the injected top-frame script includes in every bridge call.
 *
 * `addJavascriptInterface` exposes a bridge object to every frame in the WebView, including remote
 * iframes inside the local page, and there is no frame-scoped variant. The Android-side origin
 * check sees the top-level URL, so a remote iframe would otherwise pass it. The nonce is written
 * only into the script the app injects into the main frame; a cross-origin child cannot read it.
 */
object BridgeNonce {
    private val random = SecureRandom()

    fun create(): String {
        val bytes = ByteArray(18)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}
