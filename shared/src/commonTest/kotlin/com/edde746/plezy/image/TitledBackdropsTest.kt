package com.edde746.plezy.image

import com.edde746.plezy.app.testData
import com.edde746.plezy.backend.FakeMediaBackend
import com.edde746.plezy.data.LocalData
import com.edde746.plezy.downloads.testMediaItem
import com.edde746.plezy.model.ExternalIds
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.net.PlezyHttpClient
import com.edde746.plezy.settings.AppSettings
import io.ktor.client.engine.config
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.encodedPath
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Clock

/** The horizontal images with the title in them that TMDB has for Continue Watching's titles. */
class TitledBackdropsTest {
    private val asked = mutableListOf<String>()
    private val tokens = mutableSetOf<String?>()
    private val answers = mutableMapOf<String, String>()
    private val backend = FakeMediaBackend("s")

    private fun TestScope.lookup(data: LocalData, token: String = "TOKEN"): TitledBackdrops {
        val http = PlezyHttpClient.create(
            "test",
            MockEngine.config {
                addHandler { request ->
                    asked += request.url.encodedPath
                    tokens += request.headers[HttpHeaders.Authorization]
                    answers[request.url.encodedPath]?.let { respond(it) } ?: respond("{}", HttpStatusCode.NotFound)
                }
            },
        )
        return TitledBackdrops(http, TmdbConfig(token), { backend }, data.deviceSettings, Clock.System, backgroundScope)
    }

    private fun episode(show: String): MediaItem = testMediaItem("e-$show", MediaKind.EPISODE, "s", grandparentId = show)

    private fun images(vararg paths: String) =
        paths.joinToString(",", """{"id":1,"backdrops":[""", "]}") { """{"file_path":"$it","iso_639_1":"en","width":3840,"height":2160,"vote_average":1.0}""" }

    @Test
    fun anEpisodeTakesItsShowsImageAndATitleWithoutOneIsRemembered() = runTest {
        val data = testData()
        backend.externalIds = { id -> if (id == "show") ExternalIds(tmdb = 7) else ExternalIds(imdb = "tt9") }
        answers["/3/tv/7/images"] = images("/show.jpg")
        answers["/3/find/tt9"] = """{"movie_results":[{"id":9}],"tv_results":[]}"""
        answers["/3/movie/9/images"] = """{"backdrops":[]}"""
        val lookup = lookup(data)

        lookup.want(listOf(episode("show"), testMediaItem("m", MediaKind.MOVIE, "s")))

        assertEquals(mapOf("s:show" to TitledBackdrops.IMAGE_BASE + "/show.jpg"), lookup.state.first { it.isNotEmpty() })
        assertEquals(setOf<String?>("Bearer TOKEN"), tokens)
        val kept = data.deviceSettings.observe(AppSettings.titledBackdrops).first { it.size == 2 }
        assertNull(kept.single { it.key == "s:m" }.url)

        // The next launch shows it without asking again.
        asked.clear()
        val next = lookup(data)
        next.want(listOf(episode("show"), testMediaItem("m", MediaKind.MOVIE, "s")))
        assertEquals(setOf("s:show"), next.state.first { it.isNotEmpty() }.keys)
        testScheduler.advanceUntilIdle()
        assertEquals(emptyList(), asked)
    }

    @Test
    fun anImagePickedByHandReplacesTheOneRememberedBefore() = runTest {
        val data = testData()
        val (title, path) = TitledBackdrops.PICKED.entries.first { it.key.startsWith("tv/") }
        backend.externalIds = { ExternalIds(tmdb = title.removePrefix("tv/").toInt()) }
        val now = Clock.System.now().toEpochMilliseconds()
        data.deviceSettings.set(AppSettings.titledBackdrops, listOf(RememberedBackdrop("s:show", "https://old", now)))
        val lookup = lookup(data)

        lookup.want(listOf(episode("show")))

        assertEquals(TitledBackdrops.IMAGE_BASE + path, lookup.state.first { it["s:show"] != null && it["s:show"] != "https://old" }["s:show"])
        assertEquals(emptyList(), asked, "TMDB isn't asked for it")
    }

    @Test
    fun withoutATokenNothingIsAsked() = runTest {
        val lookup = lookup(testData(), token = "")
        lookup.want(listOf(episode("show")))
        testScheduler.advanceUntilIdle()
        assertEquals(emptyList(), asked)
        assertEquals(emptyMap(), lookup.state.value)
    }

    @Test
    fun theBestRatedEnglishImageThatFillsTheCardIsTaken() {
        fun image(path: String, language: String?, rating: Double, width: Int = 3840, height: Int = 2160) =
            TitledBackdrops.Backdrop(path, language, width, height, rating)
        val best = TitledBackdrops.bestTitled(
            listOf(
                image("/plain", null, 9.0), image("/german", "de", 8.0), image("/small", "en", 7.0, 640, 360),
                image("/square", "en", 6.0, 2000, 2000), image("/good", "en", 5.0), image("/worse", "en", 1.0),
            ),
        )
        assertEquals("/good", best?.path)
        assertNull(TitledBackdrops.bestTitled(emptyList()))
    }
}
