package com.edde746.plezy.presentation.home

import com.edde746.plezy.model.MediaPlaylist
import com.edde746.plezy.presentation.browse.MenuEntry
import com.edde746.plezy.presentation.browse.MenuEntryProvider
import com.edde746.plezy.presentation.browse.MenuIcon
import com.edde746.plezy.presentation.browse.MenuMessage
import com.edde746.plezy.presentation.browse.MenuPlace
import com.edde746.plezy.presentation.browse.MenuSlot
import com.edde746.plezy.presentation.browse.MenuTarget
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The playlists the active profile pinned ([state], global keys in the order they were pinned), which lead Home's
 * playlists rows ([pinnedFirst]). Kept on this device per profile ([stored], [save]). Its menu entry, Pin to Home or
 * Unpin from Home, is in the menu of every playlist Home shows (the video ones), wherever that menu opens.
 */
class PinnedPlaylists(
    private val activeProfileId: StateFlow<String?>,
    private val stored: (profileId: String) -> Flow<List<String>?>,
    private val save: suspend (profileId: String, keys: List<String>?) -> Unit,
    scope: CoroutineScope,
) : MenuEntryProvider {
    private val writes = Mutex()

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<List<String>> = activeProfileId
        .flatMapLatest { id -> id?.let(stored) ?: flowOf(null) }
        .map { it.orEmpty() }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    override val slot: MenuSlot get() = MenuSlot.LIST_PIN

    override fun entries(target: MenuTarget, place: MenuPlace): List<MenuEntry> {
        val playlist = (target as? MenuTarget.Playlist)?.playlist?.takeIf { it.playlistType == "video" } ?: return emptyList()
        return listOf(
            if (playlist.globalKey in state.value) {
                MenuEntry(UNPIN, T.playlists.unpin, MenuIcon.UNPIN)
            } else {
                MenuEntry(PIN, T.playlists.pin, MenuIcon.PIN)
            },
        )
    }

    override suspend fun perform(target: MenuTarget, place: MenuPlace, entryId: String): MenuMessage? {
        val key = (target as? MenuTarget.Playlist)?.playlist?.globalKey ?: return null
        val profileId = activeProfileId.value ?: return null
        writes.withLock {
            val others = stored(profileId).first().orEmpty() - key
            save(profileId, (if (entryId == PIN) others + key else others).ifEmpty { null })
        }
        return null
    }

    companion object {
        internal const val PIN = "pin"
        internal const val UNPIN = "unpin"
    }
}

/** These playlists with the [pinned] ones (global keys) first, in the order they were pinned; the others keep theirs. */
internal fun List<MediaPlaylist>.pinnedFirst(pinned: List<String>): List<MediaPlaylist> {
    if (pinned.isEmpty()) return this
    val place = pinned.withIndex().associate { (index, key) -> key to index }
    return sortedBy { place[it.globalKey] ?: pinned.size }
}
