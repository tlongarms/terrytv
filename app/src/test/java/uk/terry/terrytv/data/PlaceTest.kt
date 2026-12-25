package uk.terry.terrytv.data

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Home or away (v0.8). */
class PlaceTest {
    private val home = ServerConfig("http://home", "u", "p")
    private val away = ServerConfig("http://provider", "u2", "p2")
    private fun choose(h: ServerConfig?, a: ServerConfig?, vararg answers: Boolean): Pair<Boolean?, Int> {
        var asked = 0
        return runBlocking { chooseAway(h, a, pauseMs = 1) { answers[asked++] } } to asked
    }

    @Test fun homeWinsWhenItAnswers() {
        assertEquals(false to 1, choose(home, away, true))
        assertEquals(false to 2, choose(home, away, false, true)) // one missed answer is not "away"
        assertEquals(true to 2, choose(home, away, false, false))
    }

    @Test fun withoutAnAwayLoginNothingChanges() {
        assertEquals(false to 0, choose(home, null))
        assertEquals(true to 0, choose(null, away))
        assertNull(choose(null, null).first)
    }

    @Test fun onlyAnXtreamServerCountsAsHome() {
        val server = MockWebServer().apply { start() }
        val api = XtreamApi(OkHttpClient())
        fun answers(r: MockResponse): Boolean {
            server.enqueue(r)
            return runBlocking { api.answers(ServerConfig(server.url("/").toString(), "u", "p")) }
        }
        assertTrue(answers(MockResponse().setBody("""{"user_info":{"auth":1}}""")))
        assertTrue(answers(MockResponse().setResponseCode(401).setBody("""{"error":"Unauthorized"}""")))
        assertFalse(answers(MockResponse().setBody("<html>Hotel wifi: sign in</html>")))
        assertFalse(answers(MockResponse().setResponseCode(502).setBody("{}")))
        val start = System.currentTimeMillis()
        assertFalse(answers(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)))
        assertTrue(System.currentTimeMillis() - start < 6_000)
        server.shutdown()
    }

    private fun ch(id: Int, num: Int, raw: String, cat: String = "1") = Channel(id, num, raw, NameCleaner.clean(raw), cat, quality = NameCleaner.quality(raw))

    @Test fun favouritesAreFoundByNameNotNumber() {
        val provider = listOf(ch(9, 1, "US: Dave HD", "7"), ch(10, 501, "UK: Dave HD"), ch(11, 502, "UK: Dave FHD"), ch(12, 700, "UK: BBC One FHD"))
        val found = favouritesByName(listOf("4|BBC One HD", "2|UK: Dave HD", "8|Gone"), provider)
        assertEquals(listOf(provider[3].key, provider[2].key), found) // best version of each, home's order
    }
}
