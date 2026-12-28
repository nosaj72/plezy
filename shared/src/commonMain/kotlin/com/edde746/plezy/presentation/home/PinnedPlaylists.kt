package com.edde746.plezy.presentation.home

import com.edde746.plezy.log.Log
import com.edde746.plezy.model.MediaPlaylist
import com.edde746.plezy.settings.SharedValues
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
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * The playlists the active profile pinned ([state], global keys in the order Home shows them), which lead Home's
 * playlists rows ([pinnedFirst]). Kept on this device per profile ([stored], [save]), and the same on the person's other
 * devices through [sync] where the system has it. A video playlist's screen pins and unpins it ([set]) and puts the
 * pinned ones in another order ([arrange]).
 */
class PinnedPlaylists(
    private val activeProfileId: StateFlow<String?>,
    private val stored: (profileId: String) -> Flow<List<String>?>,
    private val save: suspend (profileId: String, keys: List<String>?) -> Unit,
    private val scope: CoroutineScope,
    private val sync: PinSync? = null,
) {
    private val writes = Mutex()

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<List<String>> = activeProfileId
        .flatMapLatest { id -> id?.let(stored) ?: flowOf(null) }
        .map { it.orEmpty() }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    init {
        if (sync != null) {
            sync.values.onArrival { scope.launch { activeProfileId.value?.let { take(it, sync) } } }
            scope.launch { activeProfileId.collect { id -> id?.let { take(it, sync) } } }
        }
    }

    /** Pins the playlist [key] (its global key) for the active profile, after its other pins, or unpins it. */
    fun set(key: String, pinned: Boolean) = change { keys -> if (pinned) keys - key + key else keys - key }

    /**
     * Puts the pinned playlists [keys] (one server's) in this order, in the places they have among all the pins. One
     * unpinned meanwhile stays unpinned.
     */
    fun arrange(keys: List<String>) = change { all ->
        val order = keys.distinct().filter(all::contains)
        val moved = order.toSet()
        val next = order.iterator()
        all.map { if (it in moved) next.next() else it }
    }

    private fun change(edit: (List<String>) -> List<String>) {
        val profileId = activeProfileId.value ?: return
        scope.launch {
            writes.withLock {
                val before = stored(profileId).first().orEmpty()
                val after = edit(before)
                if (after == before) return@withLock
                save(profileId, after.ifEmpty { null })
                // An empty list too: the last pin's removal reaches the other devices.
                sync?.offer(profileId, after)
            }
        }
    }

    /**
     * Takes the pins the person's devices share for [profileId] where they are newer than this device's; older ones (the
     * system may still hold those from before this device's last change) are replaced by its own. The first time this
     * device meets pins shared by another, its own join them.
     */
    private suspend fun take(profileId: String, sync: PinSync) = writes.withLock {
        val mine = stored(profileId).first().orEmpty()
        val shared = sync.read(profileId)
        val agreed = sync.agreed(profileId)
        when {
            shared == null -> if (mine.isNotEmpty() || agreed != null) sync.offer(profileId, mine)
            shared.at == agreed?.at -> if (shared.keys != mine) sync.offer(profileId, mine)
            agreed?.met != true -> {
                val joined = shared.keys + (mine - shared.keys.toSet())
                if (joined != mine) save(profileId, joined.ifEmpty { null })
                sync.agree(profileId, PinAgreement(shared.at, met = true))
                if (joined != shared.keys) sync.offer(profileId, joined)
            }
            shared.at > agreed.at -> {
                if (shared.keys != mine) save(profileId, shared.keys.ifEmpty { null })
                sync.agree(profileId, PinAgreement(shared.at, met = true))
            }
            else -> sync.offer(profileId, mine)
        }
    }
}

/** The pins the person's devices share: global keys in Home's order, as changed [at] a time in Unix milliseconds. */
@Serializable
internal data class SharedPins(val at: Long, val keys: List<String>)

/**
 * The [SharedPins.at] of the shared pins a device last took or wrote, which tells newer ones from older ones, and
 * whether it has [met] any but its own.
 */
@Serializable
data class PinAgreement(val at: Long, val met: Boolean)

/**
 * Where [PinnedPlaylists] meet the person's other devices: [values], each profile's [SharedPins] under [key], and what
 * this device last [agreed] to (kept by [agree]; null before the first). [now] is the time in Unix milliseconds. The
 * libraries' order is shared the same way ([com.edde746.plezy.presentation.libraries.LibraryOrderSync]).
 */
class PinSync(
    internal val values: SharedValues,
    private val key: (profileId: String) -> String,
    internal val agreed: suspend (profileId: String) -> PinAgreement?,
    internal val agree: suspend (profileId: String, agreement: PinAgreement) -> Unit,
    private val now: () -> Long,
) {
    /** The shared pins of [profileId]; null while there are none to read. */
    internal fun read(profileId: String): SharedPins? = values.read(key(profileId))?.let {
        try {
            Json.decodeFromString(SharedPins.serializer(), it).let { pins -> pins.copy(keys = pins.keys.distinct()) }
        } catch (e: SerializationException) {
            Log.w("PinSync", e) { "The shared pins don't read; leaving them out" }
            null
        }
    }

    /** Shares [keys] as [profileId]'s pins, newer than any this device knows; [oldest]: but older than any it doesn't. */
    internal suspend fun offer(profileId: String, keys: List<String>, oldest: Boolean = false) {
        val agreed = agreed(profileId)
        val known = maxOf(agreed?.at ?: 0, read(profileId)?.at ?: 0)
        val at = if (oldest) known + 1 else maxOf(now(), known + 1)
        agree(profileId, PinAgreement(at, met = agreed?.met == true))
        values.write(key(profileId), Json.encodeToString(SharedPins.serializer(), SharedPins(at, keys)))
    }
}

/** These playlists with the [pinned] ones (global keys) first, in [pinned]'s order; the others keep theirs. */
internal fun List<MediaPlaylist>.pinnedFirst(pinned: List<String>): List<MediaPlaylist> {
    if (pinned.isEmpty()) return this
    val place = pinned.withIndex().associate { (index, key) -> key to index }
    return sortedBy { place[it.globalKey] ?: pinned.size }
}
