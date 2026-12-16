package ai.opencode.infinite

/**
 * Persistence for the last route the WebView showed.
 *
 * The route is needed after a process death, but the page URL can carry `?auth_token=`. That token
 * is a live credential for the local server, so every write goes through [WebRoutes.withoutAuthToken]
 * and [load] also scrubs a value written by an older build. The path, other query parameters and the
 * fragment survive; a token is re-applied only when the URL is loaded again.
 */
class PageStore(private val store: Store) {

    interface Store {
        fun get(): String?
        fun put(value: String)
    }

    /** Reads the saved route, scrubbing a token left behind by an earlier version. */
    fun load(): String? {
        val raw = store.get() ?: return null
        val clean = WebRoutes.withoutAuthToken(raw)
        if (clean != raw) store.put(clean)
        return clean
    }

    /** Persists [url] without its credential and returns the value that was stored. */
    fun save(url: String): String {
        val clean = WebRoutes.withoutAuthToken(url)
        store.put(clean)
        return clean
    }
}
