package com.edde746.plezy.image

import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.data.settings.DeviceSettingsRepository
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.ExternalIds
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.net.readText
import com.edde746.plezy.settings.AppSettings
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.parameter
import io.ktor.client.request.prepareGet
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** This build's TMDB access ([BuildTmdbConfig]): an API Read Access Token; a blank one leaves [TitledBackdrops] out. */
data class TmdbConfig(val token: String = "") {
    override fun toString(): String = "TmdbConfig(token=${if (token.isBlank()) "none" else "set"})"
}

/**
 * What TMDB last said of one title: its horizontal image with the title in it, null when it has none, and its [title]
 * there (`movie/<id>` or `tv/<id>`, null when TMDB doesn't know it), which a [BackdropPick] is for. [picks] is the
 * [TitledBackdrops.PICKS_VERSION] it was looked up under.
 */
@Serializable
data class RememberedBackdrop(
    val key: String,
    val url: String? = null,
    val checkedAt: Long,
    val picks: Int = 0,
    val title: String? = null,
)

/**
 * TMDB's horizontal images with the title in them, for Continue Watching's cards and in place of the stills hidden as spoilers ([state]: a title's
 * [titledBackdropKey] to the image's URL). [want] looks up the titles it doesn't know: their ids from their server
 * ([MediaBackend.fetchExternalIds]), then TMDB's English backdrops, which are the ones with words on them. The answers
 * are kept across launches ([AppSettings.titledBackdrops]), so the cards show them from the first frame. A lookup that
 * fails is tried again after [RETRY_AFTER]. An image chosen by hand ([picks]) takes the place of TMDB's best. Without a token ([TmdbConfig]) there are none. Main thread only.
 */
class TitledBackdrops(
    private val http: HttpClient,
    private val config: TmdbConfig,
    private val clients: (ServerId) -> MediaBackend?,
    private val settings: DeviceSettingsRepository,
    private val picks: BackdropPicks,
    private val clock: Clock,
    scope: CoroutineScope,
) {
    private val mutableState = MutableStateFlow<Map<String, String>>(emptyMap())
    val state: StateFlow<Map<String, String>> = mutableState.asStateFlow()

    private val known = LinkedHashMap<String, RememberedBackdrop>()
    private val failedAt = HashMap<String, Instant>()
    private val wanted = Channel<List<MediaItem>>(Channel.UNLIMITED)

    init {
        if (config.token.isNotBlank()) {
            scope.launch {
                settings.value(AppSettings.titledBackdrops).forEach { known[it.key] = it }
                // Each pick made here or arriving from another device shows at once.
                launch { picks.state.collect { publish() } }
                for (items in wanted) {
                    // A page of cards asks one by one: what waits is looked up together.
                    lookUp(items + generateSequence { wanted.tryReceive().getOrNull() }.flatten())
                }
            }
        }
    }

    /** Looks up the titles of [items] not known yet, or known too long; [state] takes what is found. */
    fun want(items: List<MediaItem>) {
        if (config.token.isNotBlank() && items.isNotEmpty()) wanted.trySend(items)
    }

    private class Title(val key: String, val itemId: String, val movie: Boolean)

    private suspend fun lookUp(items: List<MediaItem>) {
        val now = clock.now()
        val due = items.filter { isDue(it.titledBackdropKey ?: return@filter false, now) }.distinctBy { it.titledBackdropKey }
        var changed = false
        for ((server, ofServer) in due.groupBy { it.serverId }) {
            // A server not connected yet is asked when its rows come again.
            val client = ServerId.tryParse(server)?.let(clients) ?: continue
            val titles = ofServer.mapNotNull { item ->
                item.titleId?.let { Title(checkNotNull(item.titledBackdropKey), it, movie = item.kind == MediaKind.MOVIE) }
            }
            val ids = try {
                client.fetchExternalIds(titles.map { it.itemId })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d(TAG, e) { "No external ids for titled backdrops" }
                emptyMap()
            }
            for (batch in titles.chunked(CONCURRENT)) {
                coroutineScope {
                    batch.map { title -> async { title to answer(ids[title.itemId], title.movie) } }.awaitAll()
                }.forEach { (title, answer) ->
                    answer.onSuccess { found ->
                        failedAt.remove(title.key)
                        known.remove(title.key)
                        known[title.key] = RememberedBackdrop(title.key, found.url, now.toEpochMilliseconds(), PICKS_VERSION, found.title)
                        changed = true
                    }.onFailure { failedAt[title.key] = now }
                }
                if (changed) publish()
            }
        }
        if (!changed) return
        while (known.size > LIMIT) known.remove(known.keys.first())
        settings.set(AppSettings.titledBackdrops, known.values.toList())
    }

    private fun isDue(key: String, now: Instant): Boolean {
        failedAt[key]?.let { if (now - it < RETRY_AFTER) return false }
        val entry = known[key] ?: return true
        if (entry.picks != PICKS_VERSION) return true
        return now - Instant.fromEpochMilliseconds(entry.checkedAt) >= if (entry.url == null) RECHECK_MISSING else RECHECK_FOUND
    }

    private fun publish() {
        val picked = picks.state.value
        mutableState.value = known.values.mapNotNull { entry ->
            val url = entry.title?.let { picked[it]?.path }?.let { IMAGE_BASE + it } ?: entry.url
            url?.let { entry.key to it }
        }.toMap()
    }

    /** What a title's picker offers: the [paths] of its images, the [automatic] one first; [title] as [BackdropPick]'s. */
    internal class Choices(val title: String, val automatic: String?, val paths: List<String>)

    /** The images to choose from for [item]'s movie or show; null when TMDB doesn't know it. Throws when it can't be told. */
    internal suspend fun choices(item: MediaItem): Choices? {
        val id = item.titleId ?: return null
        val movie = item.kind == MediaKind.MOVIE
        val title = known[item.titledBackdropKey]?.title ?: run {
            val client = checkNotNull(ServerId.tryParse(item.serverId)?.let(clients)) { "The item's server isn't connected" }
            title(checkNotNull(client.fetchExternalIds(listOf(id))[id]) { "No external ids" }, movie)
        } ?: return null
        val images = titled(backdrops(title)).map { it.path }
        val automatic = PICKED[title] ?: images.firstOrNull()
        return Choices(title, automatic, (listOfNotNull(automatic) + images).distinct())
    }

    private class FoundImage(val title: String?, val url: String?)

    /** The titled image of the title with [ids], without one when TMDB has none; a failure when that couldn't be told. */
    private suspend fun answer(ids: ExternalIds?, movie: Boolean): Result<FoundImage> = try {
        if (ids == null) Result.failure(IllegalStateException("no ids")) else Result.success(find(ids, movie))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.d(TAG, e) { "TMDB lookup failed" }
        Result.failure(e)
    }

    private suspend fun find(ids: ExternalIds, movie: Boolean): FoundImage {
        val title = title(ids, movie) ?: return FoundImage(null, null)
        val path = PICKED[title] ?: titled(backdrops(title)).firstOrNull()?.path
        return FoundImage(title, path?.let { IMAGE_BASE + it })
    }

    /** TMDB's `movie/<id>` or `tv/<id>` of the title with [ids]; null when it doesn't know it. */
    private suspend fun title(ids: ExternalIds, movie: Boolean): String? =
        (ids.tmdb ?: tmdbId(ids, movie))?.let { "${if (movie) "movie" else "tv"}/$it" }

    private suspend fun backdrops(title: String): List<Backdrop> =
        get<Images>("$title/images", "include_image_language" to LANGUAGE)?.backdrops.orEmpty()

    private suspend fun tmdbId(ids: ExternalIds, movie: Boolean): Int? {
        val (id, source) = ids.imdb?.let { it to "imdb_id" } ?: ids.tvdb?.let { it.toString() to "tvdb_id" } ?: return null
        val found = get<Found>("find/$id", "external_source" to source) ?: return null
        return (if (movie) found.movies else found.shows).firstOrNull()?.id
    }

    /** TMDB's answer to [path]; null when it doesn't know the title (404). */
    private suspend inline fun <reified T> get(path: String, query: Pair<String, String>): T? =
        http.prepareGet("$API_BASE$path") {
            bearerAuth(config.token)
            parameter(query.first, query.second)
            timeout { requestTimeoutMillis = TIMEOUT.inWholeMilliseconds }
        }.execute { response ->
            if (response.status.value == 404) return@execute null
            check(response.status.isSuccess()) { "TMDB answered ${response.status.value}" }
            json.decodeFromString<T>(checkNotNull(response.readText(MAX_BYTES)) { "TMDB's answer is too long" })
        }

    @Serializable
    internal data class Images(val backdrops: List<Backdrop> = emptyList())

    @Serializable
    internal data class Backdrop(
        @SerialName("file_path") val path: String,
        @SerialName("iso_639_1") val language: String? = null,
        val width: Int = 0,
        val height: Int = 0,
        @SerialName("vote_average") val rating: Double = 0.0,
        @SerialName("vote_count") val votes: Int = 0,
    )

    @Serializable
    private data class Found(
        @SerialName("movie_results") val movies: List<FoundTitle> = emptyList(),
        @SerialName("tv_results") val shows: List<FoundTitle> = emptyList(),
    )

    @Serializable
    private data class FoundTitle(val id: Int)

    companion object {
        private const val TAG = "TitledBackdrops"
        private const val API_BASE = "https://api.themoviedb.org/3/"

        /** 1280 pixels wide: more than a card takes on a 4K TV. */
        internal const val IMAGE_BASE = "https://image.tmdb.org/t/p/w1280"

        /** 780 pixels wide, for the picker's grid. */
        internal const val TILE_BASE = "https://image.tmdb.org/t/p/w780"
        private const val LANGUAGE = "en"
        private const val CONCURRENT = 4
        private const val LIMIT = 500
        private const val MAX_BYTES = 2L * 1024 * 1024
        private val TIMEOUT: Duration = 15.seconds
        internal val RETRY_AFTER: Duration = 10.minutes
        internal val RECHECK_FOUND: Duration = 30.days
        internal val RECHECK_MISSING: Duration = 3.days

        /** The images chosen by hand over the best rated ([titled]): TMDB's `movie/<id>` or `tv/<id>` to the image's path. */
        internal val PICKED: Map<String, String> = mapOf(
            // RuPaul's Drag Race: a bigger logo.
            "tv/8514" to "/jBtpq9SKqIxle2XGhby1IDizam7.jpg",
        )

        /** Raised with every change to [PICKED] or to what [RememberedBackdrop] keeps: what was remembered under another version is looked up again. */
        internal const val PICKS_VERSION = 2
        private val json = Json { ignoreUnknownKeys = true }

        /** Those of [backdrops] in [LANGUAGE] that fill a 16:9 card, the best rated first, the most voted among equals. */
        internal fun titled(backdrops: List<Backdrop>): List<Backdrop> = backdrops
            .filter { it.language == LANGUAGE && it.width >= 1280 && it.height > 0 && it.width.toDouble() / it.height in 1.7..1.85 }
            .sortedWith(compareByDescending<Backdrop> { it.rating }.thenByDescending { it.votes })
    }
}

/** The id on its server of the movie or show [this] is of (an episode's and a season's show); null for anything else. */
private val MediaItem.titleId: String?
    get() = when (kind) {
        MediaKind.MOVIE, MediaKind.SHOW -> id
        MediaKind.EPISODE -> grandparentId
        MediaKind.SEASON -> seasonShowId
        else -> null
    }?.takeIf { it.isNotEmpty() }

/** What [TitledBackdrops.state] files the image of [this] item's title under; null for an item of no movie or show. */
val MediaItem.titledBackdropKey: String? get() = titleId?.let { "$serverId:$it" }
