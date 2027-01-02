package com.edde746.plezy.presentation.browse

import com.edde746.plezy.backend.FakeMediaBackend
import com.edde746.plezy.downloads.testMediaItem
import com.edde746.plezy.image.ImageKind
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.EpisodePosterMode
import com.edde746.plezy.model.MediaHub
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.presentation.downloads.downloadCard
import com.edde746.plezy.presentation.layout.CardShape
import com.edde746.plezy.strings.T
import kotlin.test.Test
import kotlin.test.assertEquals

/** What a card's images are drawn as, which sizes them on the server, and the shape a hub's row lays its cards out in. */
class MediaCardsTest {
    private val backend = FakeMediaBackend("server-a")

    private fun card(kind: MediaKind, mode: EpisodePosterMode) =
        testMediaItem("1", kind, "server-a", thumbPath = "/thumb", clearLogoPath = "/logo", artPath = "/art")
            .toCardUi(backend, CardOptions(episodePosterMode = mode))

    private fun item(id: String, kind: MediaKind) =
        MediaItem(id = id, backend = BackendKind.JELLYFIN, kind = kind, title = id, thumbPath = "/$id", artPath = "/$id-art")

    private fun mixedRow(vararg items: MediaItem) = MediaHub(id = "recent", title = "Recently Added", type = "mixed", items = items.toList())

    @Test
    fun `card artwork follows square wide and poster media shapes`() {
        for (music in listOf(MediaKind.ARTIST, MediaKind.ALBUM, MediaKind.TRACK)) {
            assertEquals(ImageKind.SQUARE, card(music, EpisodePosterMode.EPISODE_THUMBNAIL).artwork?.kind, "$music")
        }
        assertEquals(ImageKind.THUMB, card(MediaKind.EPISODE, EpisodePosterMode.EPISODE_THUMBNAIL).artwork?.kind)
        assertEquals(ImageKind.POSTER, card(MediaKind.EPISODE, EpisodePosterMode.SERIES_POSTER).artwork?.kind)
        assertEquals(ImageKind.POSTER, card(MediaKind.MOVIE, EpisodePosterMode.EPISODE_THUMBNAIL).artwork?.kind)
    }

    @Test
    fun anEpisodeCardIsNamedByBothItsLinesAndOtherCardsByTheirTitle() {
        val episode = item("e", MediaKind.EPISODE).copy(title = "Pilot", grandparentTitle = "The Show", parentIndex = 1, index = 4)

        assertEquals("The Show, S1 E4 · Pilot", episode.toCardUi(null).label)
        assertEquals("The Show, S1 E4 · Pilot", downloadCard(episode, null, CardOptions()).label)
        assertEquals("Pilot, S1 E4", episode.copy(durationMs = null).toCardUi(null, CardOptions(showTitleImplied = true)).label)
        assertEquals("m", item("m", MediaKind.MOVIE).copy(year = 2024).toCardUi(null).label)
    }

    @Test
    fun musicCardsShowNoWatchedMarkOrUnwatchedCount() {
        for (kind in listOf(MediaKind.ARTIST, MediaKind.ALBUM, MediaKind.TRACK)) {
            assertEquals(false, item("a", kind).copy(viewCount = 1, leafCount = 4, viewedLeafCount = 4).toCardUi(null).watched, "$kind")
            assertEquals(0, item("a", kind).copy(leafCount = 4, viewedLeafCount = 1).toCardUi(null).unwatchedCount, "$kind")
        }
        assertEquals(true, item("m", MediaKind.MOVIE).copy(viewCount = 1).toCardUi(null).watched)
    }

    @Test
    fun `the hero draws a cards backgrounds as art and its logo as a hero logo`() {
        val movie = card(MediaKind.MOVIE, EpisodePosterMode.EPISODE_THUMBNAIL)
        assertEquals(listOf(ImageKind.ART), movie.backdrops.map { it.kind })
        assertEquals(ImageKind.HERO_LOGO, movie.logo?.kind)
    }

    @Test
    fun continueWatchingShowsEachTitlesBackgroundUnderItsLogoWhateverTheCardSettings() {
        val episode = testMediaItem("e", MediaKind.EPISODE, "server-a", thumbPath = "/still", clearLogoPath = "/logo", artPath = "/art")
            .copy(grandparentArtPath = "/show-art", grandparentThumbPath = "/show-poster")
        val movie = testMediaItem("m", MediaKind.MOVIE, "server-a", thumbPath = "/poster", artPath = "/movie-art")
        for (mode in EpisodePosterMode.entries) {
            val row = mixedRow(episode, movie).toHubUi(backend, CardOptions(episodePosterMode = mode, hideSpoilers = true), continueWatching = true)
            assertEquals(CardShape.WIDE, row.shape, "$mode")
            assertEquals(listOf("/show-art", "/movie-art"), row.items.map { it.artwork?.path }, "$mode")
            assertEquals(listOf(true, true), row.items.map { it.titleOnArtwork }, "$mode")
            assertEquals(listOf(false, false), row.items.map { it.blurred }, "the show's background gives nothing away")
            assertEquals(listOf("/logo", null), row.items.map { it.logo?.path })
            assertEquals(null, row.items[0].fallbackArtwork, "an unwatched episode's still stays hidden")
        }
        assertEquals("/still", episode.toCardUi(backend, CardOptions().continueWatching()).fallbackArtwork?.path)
        assertEquals(false, episode.toCardUi(backend).titleOnArtwork)

        val bare = episode.copy(artPath = null, grandparentArtPath = null).toCardUi(backend, CardOptions(hideSpoilers = true).continueWatching())
        assertEquals("/still", bare.artwork?.path)
        assertEquals(true, bare.blurred)
        assertEquals(false, bare.titleOnArtwork)
    }

    @Test
    fun aTitledImageTakesTheBackgroundsPlaceWhichStaysItsFallback() {
        val episode = testMediaItem("e", MediaKind.EPISODE, "server-a", thumbPath = "/still", clearLogoPath = "/logo", grandparentId = "show")
            .copy(grandparentArtPath = "/show-art")
        val movie = testMediaItem("m", MediaKind.MOVIE, "server-a", artPath = "/movie-art")
        val options = CardOptions(hideSpoilers = true, titledBackdrops = mapOf("server-a:show" to "https://image/titled.jpg"))

        val (titled, plain) = listOf(episode, movie).map { it.toCardUi(backend, options.continueWatching()) }
        assertEquals("https://image/titled.jpg", titled.artwork?.path)
        assertEquals("/show-art", titled.fallbackArtwork?.path)
        assertEquals(listOf(true, true), listOf(titled.titleInArtwork, titled.titleOnArtwork), "the fallback gets the logo")
        assertEquals("/movie-art", plain.artwork?.path)
        assertEquals(false, plain.titleInArtwork)

        assertEquals(false, episode.toCardUi(backend, options.copy(hideSpoilers = false)).titleInArtwork, "only Continue Watching's cards")
        val bare = episode.copy(grandparentArtPath = null).toCardUi(backend, options.continueWatching())
        assertEquals(listOf(null, false), listOf(bare.fallbackArtwork, bare.blurred), "an unwatched episode's still stays hidden")
    }

    @Test
    fun aHiddenSpoilersCardShowsItsShowsTitledImageAndAsksForIt() {
        val episode = testMediaItem("e", MediaKind.EPISODE, "server-a", thumbPath = "/still", clearLogoPath = "/logo", grandparentId = "show")
            .copy(grandparentArtPath = "/show-art", grandparentTitle = "Show", title = "The secret")
        val asked = mutableListOf<String>()
        val hiding = CardOptions(hideSpoilers = true, wantTitled = { asked += it.id })

        val plain = episode.toCardUi(backend, hiding)
        assertEquals(listOf("/show-art", null), listOf(plain.artwork?.path, plain.fallbackArtwork?.path))
        assertEquals(listOf(true, false, false), listOf(plain.titleOnArtwork, plain.titleInArtwork, plain.blurred))
        assertEquals(listOf("e"), asked)
        val titled = episode.toCardUi(backend, hiding.copy(titledBackdrops = mapOf("server-a:show" to "https://image/titled.jpg")))
        assertEquals(listOf("https://image/titled.jpg", "/show-art"), listOf(titled.artwork?.path, titled.fallbackArtwork?.path))
        assertEquals("Show", episode.toCardUi(backend, hiding.copy(showTitleImplied = true)).artworkTitle, "not the episode's own title")

        asked.clear()
        for (shown in listOf(episode.copy(viewCount = 1), episode.copy(libraryTitle = "Youtube", summary = "About"))) {
            val card = shown.toCardUi(backend, hiding)
            assertEquals("/still", card.artwork?.path)
            assertEquals(false, card.titleOnArtwork)
            assertEquals(null, shown.spoilerCardUi(backend, hiding))
        }
        assertEquals("About", episode.copy(libraryTitle = "Youtube", summary = "About").toCardUi(backend, hiding).summary)
        assertEquals(emptyList(), asked)
    }

    @Test
    fun aRowTheServerCallsMixedKeepsThePostersOfItsMoviesAlone() {
        val row = mixedRow(item("a", MediaKind.MOVIE), item("b", MediaKind.MOVIE)).toHubUi(null)

        assertEquals(CardShape.POSTER, row.shape)
        assertEquals(listOf(CardShape.POSTER, CardShape.POSTER), row.items.map { it.shape })
    }

    @Test
    fun moviesAndShowsTogetherKeepTheirPostersAsNeitherIsWide() {
        val row = mixedRow(item("m", MediaKind.MOVIE), item("s", MediaKind.SHOW)).toHubUi(null)

        assertEquals(CardShape.POSTER, row.shape)
        assertEquals(listOf(CardShape.POSTER, CardShape.POSTER), row.items.map { it.shape })
    }

    @Test
    fun anEpisodeAmongMoviesWidensTheRowUnderEpisodeThumbnailsOnly() {
        val items = arrayOf(item("e", MediaKind.EPISODE), item("m", MediaKind.MOVIE))

        val thumbnails = mixedRow(*items).toHubUi(null, CardOptions(episodePosterMode = EpisodePosterMode.EPISODE_THUMBNAIL))
        assertEquals(CardShape.WIDE, thumbnails.shape)
        assertEquals(listOf(CardShape.WIDE, CardShape.WIDE), thumbnails.items.map { it.shape })

        val posters = mixedRow(*items).toHubUi(null, CardOptions(episodePosterMode = EpisodePosterMode.SERIES_POSTER))
        assertEquals(CardShape.POSTER, posters.shape)
        assertEquals(listOf(CardShape.POSTER, CardShape.POSTER), posters.items.map { it.shape })
    }

    @Test
    fun `the metadata line names music by its own kind and not as a TV show`() {
        fun kindOf(kind: MediaKind) = testMediaItem("1", kind, "server-a", year = 2026).heroMetadata()?.substringBefore(" • ")
        assertEquals(T.discover.movie, kindOf(MediaKind.MOVIE))
        for (show in listOf(MediaKind.SHOW, MediaKind.SEASON, MediaKind.EPISODE)) assertEquals(T.discover.tvShow, kindOf(show), "$show")
        assertEquals(T.common.mediaKind.album, kindOf(MediaKind.ALBUM))
        assertEquals(T.common.mediaKind.artist, kindOf(MediaKind.ARTIST))
        assertEquals(T.common.mediaKind.track, kindOf(MediaKind.TRACK))
    }

    @Test
    fun `the hero metadata line shows the kind then the star rating content rating and year`() {
        val movie = testMediaItem("1", MediaKind.MOVIE, "server-a", year = 2006).copy(rating = 7.5, contentRating = "PG-13")
        assertEquals("${T.discover.movie} • ★ 7.5 • PG-13 • 2006", movie.heroMetadata())
        assertEquals(null, testMediaItem("2", MediaKind.MOVIE, "server-a").heroMetadata())
    }

    @Test
    fun `a card without artwork shows its kinds placeholder and a movies for any other kind`() {
        val expected = mapOf(
            MediaKind.SHOW to PlaceholderKind.SHOW,
            MediaKind.SEASON to PlaceholderKind.SHOW,
            MediaKind.EPISODE to PlaceholderKind.EPISODE,
            MediaKind.ALBUM to PlaceholderKind.ALBUM,
            MediaKind.TRACK to PlaceholderKind.TRACK,
            MediaKind.ARTIST to PlaceholderKind.ARTIST,
            MediaKind.PLAYLIST to PlaceholderKind.PLAYLIST,
            MediaKind.COLLECTION to PlaceholderKind.COLLECTION,
        )
        for (kind in MediaKind.entries) {
            assertEquals(expected[kind] ?: PlaceholderKind.MOVIE, placeholderKind(kind), "$kind")
        }
        assertEquals(PlaceholderKind.EPISODE, testMediaItem("1", MediaKind.EPISODE, "server-a").toCardUi(backend).placeholder)
    }

    @Test
    fun `only people and artists have round placeholders`() {
        val round = PlaceholderKind.entries.filter { it.circular }
        assertEquals(listOf(PlaceholderKind.ARTIST, PlaceholderKind.PERSON), round)
    }
}
