package com.edde746.plezy.image

import com.edde746.plezy.log.Log
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Choose Image, from a Continue Watching card's menu: the images with the title in them TMDB has for [item]'s movie or
 * show, the automatic one first and the one in use checked. [select] takes one and closes the picker ([onDone]).
 */
class BackdropPickerStore internal constructor(
    private val item: MediaItem,
    private val titled: TitledBackdrops,
    private val picks: BackdropPicks,
    private val onDone: () -> Unit,
    private val scope: CoroutineScope,
) {
    private val mutableState = MutableStateFlow(BackdropPickerState())
    val state: StateFlow<BackdropPickerState> = mutableState.asStateFlow()

    private var choices: TitledBackdrops.Choices? = null
    private var loading: Job? = null

    init {
        load()
    }

    /** Loads the images again after an error. */
    fun retry() = load()

    /** Takes the image of the tile at [index]. */
    fun select(index: Int) {
        val choices = choices ?: return
        val path = choices.paths.getOrNull(index) ?: return
        // The first is the automatic one: the title follows it again, whatever TMDB comes to rate best.
        picks.set(choices.title, path.takeIf { it != choices.automatic })
        onDone()
    }

    internal fun release() {
        loading?.cancel()
    }

    private fun load() {
        loading?.cancel()
        mutableState.value = BackdropPickerState()
        loading = scope.launch {
            try {
                val found = titled.choices(item)
                choices = found
                mutableState.value = BackdropPickerState(loading = false, tiles = found?.let(::tiles).orEmpty())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("BackdropPicker", e) { "Failed to load the images" }
                mutableState.value = BackdropPickerState(loading = false, error = T.mediaMenu.imagesFailed)
            }
        }
    }

    private fun tiles(found: TitledBackdrops.Choices): List<BackdropTileUi> {
        val used = picks.state.value[found.title]?.path ?: found.automatic
        return found.paths.mapIndexed { index, path ->
            val name = if (path == found.automatic) T.mediaMenu.automaticImage else null
            val option = if (path == used) T.metadataEdit.selectedArtworkOption("${index + 1}") else T.metadataEdit.artworkOption("${index + 1}")
            BackdropTileUi(TitledBackdrops.TILE_BASE + path, path == used, name, listOfNotNull(name, option).joinToString(", "))
        }
    }
}

data class BackdropPickerState(
    val loading: Boolean = true,
    val tiles: List<BackdropTileUi> = emptyList(),
    val error: String? = null,
    val title: String = T.mediaMenu.chooseImageTitle,
    val emptyText: String = T.metadataEdit.noArtworkAvailable,
)

/** An image to choose: [selected] the one in use, [caption] drawn on it (Automatic), [label] its spoken name. */
data class BackdropTileUi(val imageUrl: String, val selected: Boolean, val caption: String?, val label: String)
