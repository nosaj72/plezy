package com.edde746.plezy.app

import com.edde746.plezy.downloads.testMediaItem
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.presentation.browse.MenuGates
import com.edde746.plezy.presentation.browse.MenuPlace
import com.edde746.plezy.presentation.browse.MenuTarget
import com.edde746.plezy.presentation.browse.itemMenuEntries
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Choose Image in a Continue Watching card's menu. */
class BackdropMenuEntriesTest {
    private val chosen = mutableListOf<MediaItem>()
    private val menu = BackdropMenuEntries { chosen += it }
    private val home = MenuPlace(continueWatching = true, titledImage = true)

    @Test
    fun aCardThatShowsATitledImageOffersItAfterViewDetails() = runTest {
        val movie = testMediaItem("m", MediaKind.MOVIE, "s")
        val offered = menu.entries(MenuTarget.Item(movie), home)
        val ids = itemMenuEntries(movie, home, MenuGates(), mapOf(menu.slot to offered)).map { it.id }
        assertEquals(1, ids.indexOf(BackdropMenuEntries.CHOOSE_IMAGE) - ids.indexOf("details"))
        menu.perform(MenuTarget.Item(movie), home, BackdropMenuEntries.CHOOSE_IMAGE)
        assertEquals(listOf(movie), chosen)
    }

    @Test
    fun otherCardsDontOfferIt() {
        assertEquals(emptyList(), menu.entries(MenuTarget.Item(testMediaItem("m", MediaKind.MOVIE, "s")), MenuPlace(continueWatching = true)))
        assertEquals(emptyList(), menu.entries(MenuTarget.Item(testMediaItem("c", MediaKind.CLIP, "s")), home))
    }
}
