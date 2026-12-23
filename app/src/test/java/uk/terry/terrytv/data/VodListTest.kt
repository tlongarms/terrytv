package uk.terry.terrytv.data

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

/** Films must survive a provider that answers badly (v0.7.1). */
class VodListTest {
    private val server = MockWebServer()
    private val api = XtreamApi(OkHttpClient())
    private val cfg get() = ServerConfig(server.url("/").toString().trimEnd('/'), "someuser", "somepass")

    @Before fun start() = server.start()
    @After fun stop() = server.shutdown()

    private fun answer(body: String, code: Int = 200) = server.enqueue(MockResponse().setResponseCode(code).setBody(body))
    private fun films(): Result<List<VodItem>> = runCatching { runBlocking { api.vodStreams(cfg) } }

    @Test fun goodListIsRead() {
        answer("""[{"stream_id":7,"name":"Dune (2021)","category_id":"3"},{"stream_id":"8","name":"Heat"}]""")
        assertEquals(listOf(7, 8), films().getOrThrow().map { it.id })
    }

    @Test fun badAnswersAreErrorsNotEmptyLists() {
        val bad = listOf(
            "gateway" to 502,
            """{"user_info":{"auth":0}}""" to 200,
            "<html>busy</html>" to 200,
            "" to 200,
            """[{"stream_id":7,"name":"Dune"},{"stream_id":8,"na""" to 200,
        )
        for ((body, code) in bad) {
            answer(body, code)
            val e = films().exceptionOrNull()
            assertTrue("$code $body", e is IOException)
            assertFalse(e!!.message.orEmpty().contains("somepass"))
        }
    }

    @Test fun channelsAreNotEmptiedByAnErrorAnswer() {
        answer("""{"user_info":{"auth":0}}""")
        assertTrue(runCatching { runBlocking { api.channels(cfg) } }.exceptionOrNull() is IOException)
    }

    // ---- mergeVod ----

    private val cats = listOf(Category("3", "Drama"))
    private val dune = VodItem(7, "Dune", "3")
    private val slow = SeriesItem(1, "Slow Horses", "3")
    private val saved = VodCache(1_000, cats, listOf(dune), cats, listOf(slow))
    private val broken = Result.failure<Nothing>(IOException("Server answered HTTP 502"))
    private fun <T> ok(items: List<T>) = VodPart(Result.success(cats), Result.success(items))

    @Test fun failedFilmsKeepSavedOnesWhileSeriesUpdate() {
        val more = listOf(slow, SeriesItem(2, "Andor", "3"))
        val m = mergeVod(saved, VodPart(broken, broken), ok(more), 5_000)
        assertEquals(listOf(dune), m.cache.movies)
        assertEquals(cats, m.cache.movieCategories)
        assertEquals(more, m.cache.series)
        assertEquals(1_000, m.cache.savedAt) // so the next start tries again
        assertEquals(listOf(VodProblem("Films", "Server answered HTTP 502", 1)), m.problems)
    }

    @Test fun emptyAnswerIsBelievedOnlyAfterTheGracePeriod() {
        val none = VodPart(Result.success(emptyList<Category>()), Result.success(emptyList<VodItem>()))
        val first = mergeVod(saved, none, ok(listOf(slow)), 5_000)
        assertEquals(listOf(dune), first.cache.movies)
        assertEquals(1, first.problems.size)
        val later = mergeVod(first.cache, none, ok(listOf(slow)), 5_000 + VOD_EMPTY_GRACE_MS)
        assertTrue(later.cache.movies.isEmpty())
        assertTrue(later.problems.isEmpty())
    }

    @Test fun aGoodAnswerResetsTheGracePeriod() {
        val m = mergeVod(saved.copy(moviesEmptySince = 2_000), ok(listOf(dune)), ok(listOf(slow)), 9_000)
        assertEquals(0, m.cache.moviesEmptySince)
        assertEquals(9_000, m.cache.savedAt)
    }

    /** The state the old bug left behind: films wiped, series fine. */
    @Test fun wipedFilmsComeBack() {
        val m = mergeVod(saved.copy(movies = emptyList()), ok(listOf(dune)), ok(listOf(slow)), 9_000)
        assertEquals(listOf(dune), m.cache.movies)
        assertTrue(m.problems.isEmpty())
    }

    // ---- episodeToOffer ----

    private val eps = (1..3).map { Episode("$it", 1, it, "E$it", "mkv", null, 0, null) }

    @Test fun seriesStartsWhereTheViewerIs() {
        assertEquals("1", episodeToOffer(eps, null, 0, null, 0)?.id)
        assertEquals("2", episodeToOffer(eps, null, 0, "e:1", 100)?.id)
        assertEquals("2", episodeToOffer(eps, "e:2", 200, "e:1", 100)?.id)
        assertEquals("3", episodeToOffer(eps, "e:1", 50, "e:2", 100)?.id)
        assertEquals("3", episodeToOffer(eps, null, 0, "e:3", 100)?.id)
    }
}
