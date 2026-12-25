package com.edde746.plezy.presentation.home

import com.edde746.plezy.model.MediaPlaylist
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The playlists the active profile pinned ([state], global keys in the order they were pinned), which lead Home's
 * playlists rows ([pinnedFirst]). Kept on this device per profile ([stored], [save]). A video playlist's screen pins and
 * unpins it ([set]).
 */
class PinnedPlaylists(
    private val activeProfileId: StateFlow<String?>,
    private val stored: (profileId: String) -> Flow<List<String>?>,
    private val save: suspend (profileId: String, keys: List<String>?) -> Unit,
    private val scope: CoroutineScope,
) {
    private val writes = Mutex()

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<List<String>> = activeProfileId
        .flatMapLatest { id -> id?.let(stored) ?: flowOf(null) }
        .map { it.orEmpty() }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Pins the playlist [key] (its global key) for the active profile, after its other pins, or unpins it. */
    fun set(key: String, pinned: Boolean) {
        val profileId = activeProfileId.value ?: return
        scope.launch {
            writes.withLock {
                val others = stored(profileId).first().orEmpty() - key
                save(profileId, (if (pinned) others + key else others).ifEmpty { null })
            }
        }
    }
}

/** These playlists with the [pinned] ones (global keys) first, in the order they were pinned; the others keep theirs. */
internal fun List<MediaPlaylist>.pinnedFirst(pinned: List<String>): List<MediaPlaylist> {
    if (pinned.isEmpty()) return this
    val place = pinned.withIndex().associate { (index, key) -> key to index }
    return sortedBy { place[it.globalKey] ?: pinned.size }
}
