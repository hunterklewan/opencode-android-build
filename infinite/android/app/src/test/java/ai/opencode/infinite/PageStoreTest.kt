package ai.opencode.infinite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageStoreTest {

    private class FakeStore(var value: String? = null) : PageStore.Store {
        var writes = 0
        override fun get(): String? = value
        override fun put(value: String) {
            this.value = value
            writes++
        }
    }

    @Test
    fun `saving a route keeps the path query and fragment but never the token`() {
        val store = FakeStore()
        val saved = PageStore(store).save(
            "http://127.0.0.1:38617/server/key/session/ses_1?tab=files&auth_token=secret#bottom",
        )
        assertEquals("http://127.0.0.1:38617/server/key/session/ses_1?tab=files#bottom", saved)
        assertEquals(saved, store.value)
        assertEquals(1, store.writes)
    }

    @Test
    fun `loading scrubs a token written by an older build`() {
        val store = FakeStore("http://127.0.0.1:1/server/key/session/ses_1?auth_token=old#frag")
        val loaded = PageStore(store).load()
        assertEquals("http://127.0.0.1:1/server/key/session/ses_1#frag", loaded)
        assertEquals(loaded, store.value)
        assertEquals(1, store.writes)
    }

    @Test
    fun `loading a clean route does not rewrite it`() {
        val store = FakeStore("http://127.0.0.1:1/server/key/session/ses_1?tab=files#frag")
        val loaded = PageStore(store).load()
        assertEquals(store.value, loaded)
        assertEquals(0, store.writes)
    }

    @Test
    fun `an empty store loads nothing`() {
        assertNull(PageStore(FakeStore()).load())
    }

    @Test
    fun `saving the already saved route is idempotent`() {
        val store = FakeStore()
        val pageStore = PageStore(store)
        val first = pageStore.save("http://127.0.0.1:1/x?auth_token=a&b=2#c")
        val second = pageStore.save(first)
        assertEquals(first, second)
        assertEquals("http://127.0.0.1:1/x?b=2#c", second)
    }
}
