package com.edde746.plezy.image

import com.edde746.plezy.data.settings.DeviceSettingsRepository
import com.edde746.plezy.log.Log
import com.edde746.plezy.settings.AppSettings
import com.edde746.plezy.settings.SharedValues
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * The image chosen for a [title] (TMDB's `movie/<id>` or `tv/<id>`), as changed [at] a time in Unix milliseconds: its
 * [path] at TMDB, or null once the title went back to the automatic one, which has to reach the other devices too.
 */
@Serializable
data class BackdropPick(val title: String, val path: String? = null, val at: Long)

/**
 * The Continue Watching images chosen by hand ([state], by title), one set for every profile. Kept on this device
 * ([AppSettings.backdropPicks]) and the same on the person's other devices through [values], where the system has them:
 * the devices' picks are merged title by title, the newest of each winning, so picks made on two devices at once both
 * stay. Main thread only.
 */
class BackdropPicks(
    private val settings: DeviceSettingsRepository,
    private val values: SharedValues?,
    private val now: () -> Long,
    private val scope: CoroutineScope,
) {
    private val mutableState = MutableStateFlow<Map<String, BackdropPick>>(emptyMap())
    val state: StateFlow<Map<String, BackdropPick>> = mutableState.asStateFlow()

    private val writes = Mutex()

    init {
        scope.launch {
            writes.withLock { mutableState.value = settings.value(AppSettings.backdropPicks).associateBy { it.title } }
            meet()
        }
        values?.onArrival { scope.launch { meet() } }
    }

    /** Chooses the image [path] for [title]; null: the automatic one again. */
    fun set(title: String, path: String?) {
        scope.launch {
            writes.withLock {
                val before = state.value[title]
                if (before?.path == path) return@withLock
                val pick = BackdropPick(title, path, maxOf(now(), (before?.at ?: 0) + 1))
                keep(merged(state.value.values, listOf(pick)))
            }
            meet()
        }
    }

    /** Merges this device's picks with the shared ones, each side taking what it lacks. */
    private suspend fun meet() = writes.withLock {
        val values = values ?: return@withLock
        val shared = read(values)
        val merged = merged(state.value.values, shared)
        keep(merged)
        if (merged.values.toSet() != shared.toSet()) values.write(KEY, Json.encodeToString(serializer, merged.values.toList()))
    }

    private suspend fun keep(picks: Map<String, BackdropPick>) {
        if (picks == state.value) return
        mutableState.value = picks
        settings.set(AppSettings.backdropPicks, picks.values.toList())
    }

    private fun read(values: SharedValues): List<BackdropPick> = values.read(KEY)?.let {
        try {
            Json.decodeFromString(serializer, it)
        } catch (e: SerializationException) {
            Log.w("BackdropPicks", e) { "The shared image picks don't read; leaving them out" }
            null
        }
    }.orEmpty()

    companion object {
        internal const val KEY = "backdrops"
        private const val LIMIT = 1000
        private val serializer = ListSerializer(BackdropPick.serializer())

        /** The newest pick of each title, the same whichever side is [mine]; the oldest go past [LIMIT] titles. */
        internal fun merged(mine: Collection<BackdropPick>, others: Collection<BackdropPick>): Map<String, BackdropPick> =
            (mine + others)
                .sortedWith(compareByDescending<BackdropPick> { it.at }.thenBy { it.title }.thenBy { it.path.orEmpty() })
                .distinctBy { it.title }
                .take(LIMIT)
                .associateBy { it.title }
    }
}
