package com.edde746.plezy.presentation.libraries

import com.edde746.plezy.presentation.home.PinAgreement
import com.edde746.plezy.presentation.home.PinSync
import com.edde746.plezy.servers.LibraryPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * [preferences] whose libraries' order is the same on the person's other devices, through [sync] (its keys here the
 * libraries' global keys): an order the user makes ([setLibraryOrder]) goes to them, and theirs come here once
 * [start]ed. The hidden libraries stay each device's own.
 */
class LibraryOrderSync(
    private val preferences: LibraryPreferences,
    private val activeProfileId: StateFlow<String?>,
    private val sync: PinSync,
    private val scope: CoroutineScope,
) : LibraryPreferences by preferences {
    private val writes = Mutex()

    /** Takes the shared order now, for each profile that becomes active, and as it arrives; [onTaken] after a new one. */
    fun start(onTaken: suspend () -> Unit) {
        suspend fun follow(profileId: String?) {
            if (profileId != null && take(profileId)) onTaken()
        }
        sync.values.onArrival { scope.launch { follow(activeProfileId.value) } }
        scope.launch { activeProfileId.collect(::follow) }
    }

    override suspend fun setLibraryOrder(keys: List<String>, profileId: String?) = writes.withLock {
        val id = profileId ?: activeProfileId.value
        preferences.setLibraryOrder(keys, profileId)
        if (id != null) sync.offer(id, keys)
    }

    /**
     * Saves the shared order for [profileId] where this device has none newer; whether it was another than this device's.
     * An order from before the devices shared any is offered as the oldest there can be, so it never replaces one the
     * user made since on another device.
     */
    private suspend fun take(profileId: String): Boolean = writes.withLock {
        val mine = preferences.libraryOrder(profileId)
        val shared = sync.read(profileId)?.takeIf { it.keys.isNotEmpty() }
        val agreed = sync.agreed(profileId)
        if (shared == null || agreed != null && shared.at < agreed.at) {
            if (!mine.isNullOrEmpty()) sync.offer(profileId, mine, oldest = agreed == null)
            return@withLock false
        }
        val new = shared.keys != mine
        if (new) preferences.setLibraryOrder(shared.keys, profileId)
        if (shared.at != agreed?.at) sync.agree(profileId, PinAgreement(shared.at, met = true))
        new
    }
}
