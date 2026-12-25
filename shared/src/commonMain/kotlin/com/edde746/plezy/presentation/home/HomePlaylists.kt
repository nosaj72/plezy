package com.edde746.plezy.presentation.home

import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.MediaPlaylist
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.servers.LibraryRefreshType
import com.edde746.plezy.servers.OnlineServers
import com.edde746.plezy.servers.RemovalEvent
import com.edde746.plezy.servers.RemovedFrom
import com.edde746.plezy.servers.childScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

/**
 * The video playlists Home shows ([state], per server in the profile's server order, a server without any left out):
 * every online server's, smart ones too, in the server's order. [DiscoverStore] loads them beside its own passes and
 * whenever Home shows; a playlist made, changed or deleted in the app ([refreshes], [removals]) shows at once. A server
 * that fails keeps the playlists it showed. Nothing is fetched while [isProfileBinding], as in [DiscoverStore]. One per
 * [DiscoverStore], which closes it; main thread only.
 */
class HomePlaylists(
    private val servers: OnlineServers,
    private val isProfileBinding: () -> Boolean,
    parentScope: CoroutineScope,
    refreshes: Flow<LibraryRefreshType> = emptyFlow(),
    removals: Flow<RemovalEvent> = emptyFlow(),
) {
    private val scope = parentScope.childScope()
    private val mutableState = MutableStateFlow<Map<ServerId, List<MediaPlaylist>>>(emptyMap())

    /** Loads asked for during a pass become one more pass after it. */
    private val requests = Channel<Unit>(Channel.CONFLATED)

    val state: StateFlow<Map<ServerId, List<MediaPlaylist>>> = mutableState.asStateFlow()

    init {
        scope.launch { for (request in requests) loadOnce() }
        scope.launch { refreshes.collect { if (it == LibraryRefreshType.PLAYLISTS) load() } }
        scope.launch { removals.collect(::onRemoval) }
    }

    /** Fetches the playlists again, in the background. */
    fun load() {
        requests.trySend(Unit)
    }

    fun close() = scope.cancel()

    private suspend fun loadOnce() {
        val clients = servers.visibleOnlineClients
        if (isProfileBinding() || clients.isEmpty()) return
        val fetched = coroutineScope { clients.map { (id, client) -> async { id to fetchAll(client) } }.awaitAll() }
        // The servers may have answered as another profile.
        if (isProfileBinding()) return
        val shown = mutableState.value
        mutableState.value = fetched
            .mapNotNull { (id, playlists) -> (playlists ?: shown[id])?.takeIf { it.isNotEmpty() }?.let { id to it } }
            .toMap()
    }

    /** All of [client]'s video playlists; null when it failed. */
    private suspend fun fetchAll(client: MediaBackend): List<MediaPlaylist>? = try {
        val playlists = mutableListOf<MediaPlaylist>()
        var start = 0
        do {
            val page = client.fetchPlaylistsPage(playlistType = "video", start = start, size = PAGE_SIZE)
            playlists += page.items
            start += page.rowCount
        } while (page.rowCount > 0 && start < page.totalCount)
        playlists.distinctBy { it.globalKey }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, e) { "Loading the playlists of ${client.serverId} failed; keeping those shown" }
        null
    }

    /** A playlist being deleted leaves at once; a refused delete brings it back. */
    private fun onRemoval(event: RemovalEvent) {
        if (event.from != RemovedFrom.Server) return
        if (event.refused) return load()
        val shown = mutableState.value
        val kept = shown[event.serverId]?.filter { it.id != event.itemId } ?: return
        mutableState.value = if (kept.isEmpty()) shown - event.serverId else shown + (event.serverId to kept)
    }

    private companion object {
        const val PAGE_SIZE = 200
        const val TAG = "HomePlaylists"
    }
}
