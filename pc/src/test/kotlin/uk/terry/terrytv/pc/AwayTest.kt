package uk.terry.terrytv.pc

import android.app.Application
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.terry.terrytv.data.Channel
import uk.terry.terrytv.data.ServerConfig
import uk.terry.terrytv.data.key
import uk.terry.terrytv.data.movieKey
import uk.terry.terrytv.ui.AppViewModel
import uk.terry.terrytv.ui.Screen
import java.nio.file.Files

/** The whole app moving between two stand-in servers whose ids overlap but mean different things (v0.8). */
class AwayTest {
    private class Fake(val channels: String, val films: String) : Dispatcher() {
        @Volatile var up = true
        override fun dispatch(request: RecordedRequest): MockResponse {
            if (!up) return MockResponse().setResponseCode(503)
            val body = when (request.requestUrl!!.queryParameter("action")) {
                null -> if (request.path!!.startsWith("/xmltv")) "<tv></tv>" else """{"user_info":{"auth":1,"status":"Active"}}"""
                "get_live_categories", "get_vod_categories" -> """[{"category_id":"1","category_name":"UK"}]"""
                "get_live_streams" -> channels
                "get_vod_streams" -> films
                else -> "[]"
            }
            return MockResponse().setBody(body)
        }
    }

    private fun channel(id: Int, num: Int, name: String) = """{"stream_id":$id,"num":$num,"name":"$name","category_id":"1"}"""

    @Test fun movesAwayAndBackKeepingEachPlacesOwnThings() {
        System.setProperty("terrytv.quiet", "1")
        val homeFake = Fake("[${channel(1, 1, "UK: Dave")},${channel(2, 2, "UK: Gold")}]", """[{"stream_id":7,"name":"Dune","category_id":"1"}]""")
        val awayFake = Fake("[${channel(1, 900, "UK: Gold")},${channel(5, 901, "UK: Dave")}]", """[{"stream_id":7,"name":"Heat","category_id":"1"}]""")
        val homeServer = MockWebServer().apply { dispatcher = homeFake; start() }
        val awayServer = MockWebServer().apply { dispatcher = awayFake; start() }
        fun cfg(s: MockWebServer, user: String) = ServerConfig(s.url("/").toString().trimEnd('/'), user, "secret")
        val dir = Files.createTempDirectory("terrytv").toFile()

        runBlocking {
            withContext(Dispatchers.Main) {
                withTimeout(50_000) {
                    val vm = AppViewModel(Application(dir, "uk.terry.terrytv.pc", "test"))
                    suspend fun list(first: Channel.() -> Boolean) = vm.channelsInCategory.first { l -> l.size == 2 && l.any(first) }
                    vm.screen.first { it == Screen.Settings }
                    assertTrue(vm.testAndSave(cfg(homeServer, "me")).ok)
                    vm.vodData.first { it?.movies?.singleOrNull()?.name == "Dune" }
                    val dave = list { num == 1 }.first { it.id == 1 }
                    vm.toggleFavourite(dave)
                    vm.favourites.first { it == listOf(dave.key) }
                    vm.setWatched(listOf(movieKey(7)), true, "Dune")
                    vm.vodWatched.first { it.isNotEmpty() }
                    assertTrue(vm.testAndSaveAway(cfg(awayServer, "provider")).ok)
                    kotlinx.coroutines.delay(300)
                    assertEquals(false, vm.isAway.value)

                    // Not while something is playing.
                    homeFake.up = false
                    vm.play(dave)
                    vm.onAppResumed()
                    kotlinx.coroutines.delay(1_800)
                    assertEquals(false, vm.isAway.value)
                    vm.goHome()

                    vm.onAppResumed()
                    vm.isAway.first { it }
                    vm.vodData.first { it?.movies?.singleOrNull()?.name == "Heat" }
                    // Dave is channel 5 there, and film 7 is another film, so not watched.
                    vm.favourites.first { it == listOf("901|UK: Dave") }
                    assertEquals(emptySet<String>(), vm.vodWatched.value)
                    assertTrue(vm.streamUrl(list { id == 5 }.first())!!.startsWith(awayServer.url("/").toString()))
                    assertEquals(cfg(homeServer, "me"), vm.homeConfig.value)

                    // A new start while still away opens the provider's list, not home's.
                    val again = AppViewModel(Application(dir, "uk.terry.terrytv.pc", "test"))
                    again.screen.first { it == Screen.Home }
                    assertTrue(again.isAway.first { it })
                    again.channelsInCategory.first { l -> l.any { it.id == 5 } }

                    homeFake.up = true
                    vm.onAppResumed()
                    vm.isAway.first { !it }
                    vm.favourites.first { it == listOf(dave.key) }
                    vm.vodWatched.first { it == setOf(movieKey(7)) }
                    list { num == 1 }
                    vm.vodData.first { it?.movies?.singleOrNull()?.name == "Dune" }
                }
            }
        }
        homeServer.shutdown(); awayServer.shutdown()
    }
}
