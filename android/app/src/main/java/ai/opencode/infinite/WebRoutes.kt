package ai.opencode.infinite

import java.net.URI
import java.net.URLEncoder
import java.util.Base64

/**
 * URL rules for the local web app.
 *
 * The SPA keeps the server it talks to in its own route: `/server/<base64url of the base URL>/...`.
 * The server lives in the app and gets a new port every time it restarts, so a saved route has to
 * be rebound in two places - the origin and that segment - or the page comes back pointing at a
 * port that no longer exists.
 *
 * Authentication is carried once, in `?auth_token=`. The web app strips it from the address bar and
 * keeps it in memory only, so anything that reloads the page has to put it back or the user lands on
 * "Connect to a server".
 *
 * The app also hands native file and navigation bridges to the page, so "local" has to mean the
 * app's own server, not any process that happens to listen on a loopback address. [isServerPage]
 * checks the scheme, the loopback host and the exact active port; [isLocal] is the weaker
 * "belongs to this app's route" check used when rebinding a saved page.
 *
 * Kept free of Android types so the rules can be unit tested on the JVM.
 */
object WebRoutes {

    private val ORIGIN = Regex("^https?://[^/?#]+", RegexOption.IGNORE_CASE)
    private val SERVER_SEGMENT = Regex("(/server/)[^/?#]+")
    private val AUTH_TOKEN = Regex("([?&])auth_token=[^&#]*")

    /** The parts of a loopback URL that matter for an origin decision. */
    data class Origin(val scheme: String, val host: String, val port: Int)

    /** True for a well-formed http(s) URL on a loopback host, whatever its port. */
    fun isLocal(url: String?): Boolean = origin(url) != null

    /**
     * True only for the app's own server. A page served by another process on a different loopback
     * port is not the app: it must not reach the download or route bridges, and it must not be
     * loaded in the app's WebView.
     */
    fun isServerPage(url: String?, port: Int): Boolean {
        val parsed = origin(url) ?: return false
        return parsed.scheme == "http" && parsed.port == port && port in 1..65535
    }

    /**
     * Parses a URL and returns its origin only when it is a plain http(s) URL without user info on
     * a loopback host. Rejecting user info matters: `http://127.0.0.1@evil.example/` has a loopback
     * looking prefix but a remote host, and the credentials can disguise the real destination.
     */
    fun origin(url: String?): Origin? {
        if (url.isNullOrBlank()) return null
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (uri.userInfo != null) return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host?.lowercase() ?: return null
        if (host != "127.0.0.1" && host != "localhost") return null
        val port = when {
            uri.port != -1 -> uri.port
            scheme == "https" -> 443
            else -> 80
        }
        if (port !in 1..65535) return null
        return Origin(scheme, host, port)
    }

    /**
     * Resolves a redirect `Location` against [base] and returns it only when it stays on the active
     * server. The download path sends a Basic credential, so a redirect to another host must never
     * be followed.
     */
    fun redirectTarget(base: String, location: String, port: Int): String? {
        val next = runCatching { URI(base).resolve(location).toString() }.getOrNull() ?: return null
        return next.takeIf { isServerPage(it, port) }
    }

    /** The SPA's key for a server: url-safe base64 without padding. */
    fun serverKey(base: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(base.toByteArray(Charsets.UTF_8))

    /**
     * Adds the auth token to a URL, before any fragment. An existing token is replaced rather than
     * duplicated, so a stale value from a previous server cannot survive a reload.
     */
    fun withAuthToken(url: String, token: String): String {
        if (url.isEmpty()) return url
        val hash = url.indexOf('#')
        val body = if (hash >= 0) url.substring(0, hash) else url
        val fragment = if (hash >= 0) url.substring(hash) else ""
        val value = encode(token)

        val replaced = AUTH_TOKEN.replace(body) { match -> match.groupValues[1] + "auth_token=" + value }
        if (AUTH_TOKEN.containsMatchIn(body)) return replaced + fragment

        val joiner = if (body.contains('?')) "&" else "?"
        return body + joiner + "auth_token=" + value + fragment
    }

    /**
     * Returns [url] without its `auth_token` query parameter. The token is a live credential and
     * must never reach disk: saved routes keep the path, the other query parameters and the
     * fragment, and get a fresh token only when the page is loaded again.
     */
    fun withoutAuthToken(url: String): String {
        val hash = url.indexOf('#')
        val body = if (hash >= 0) url.substring(0, hash) else url
        val fragment = if (hash >= 0) url.substring(hash) else ""
        val question = body.indexOf('?')
        if (question < 0) return url
        val path = body.substring(0, question)
        val query = body.substring(question + 1)
        if (query.isEmpty()) return url

        val parts = query.split('&')
        val kept = parts.filterNot { part ->
            part.substringBefore('=', part).equals("auth_token", ignoreCase = true)
        }
        if (kept.size == parts.size) return url
        // Empty parameters are preserved, but a query made only of separators collapses.
        if (kept.all { it.isEmpty() }) return path + fragment
        return path + "?" + kept.joinToString("&") + fragment
    }

    /**
     * Rebinds a saved page to the running server: the origin becomes [base], the `/server/<key>`
     * segment is recomputed for it, and the current auth token is applied.
     */
    fun restoredPage(savedUrl: String, base: String, token: String): String {
        // Only the path carries the route. A query or fragment that happens to contain
        // "/server/..." (a redirect target, for example) must be left exactly as it is.
        val fragment = savedUrl.substringAfter('#', "").let { if (it.isEmpty()) "" else "#$it" }
        val withoutFragment = savedUrl.substringBefore('#')
        val query = withoutFragment.substringAfter('?', "").let { if (it.isEmpty()) "" else "?$it" }
        var path = withoutFragment.substringBefore('?')
        path = ORIGIN.replace(path, base)
        path = SERVER_SEGMENT.replace(path) { match -> match.groupValues[1] + serverKey(base) }
        return withAuthToken(path + query + fragment, token)
    }

    /** The route for a freshly created session. */
    fun sessionUrl(base: String, sessionId: String, token: String): String =
        "$base/server/${serverKey(base)}/session/$sessionId?auth_token=${encode(token)}"

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
