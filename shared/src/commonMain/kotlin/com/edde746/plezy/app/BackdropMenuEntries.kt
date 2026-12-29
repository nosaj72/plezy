package com.edde746.plezy.app

import com.edde746.plezy.image.titledBackdropKey
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.presentation.browse.MenuEntry
import com.edde746.plezy.presentation.browse.MenuEntryProvider
import com.edde746.plezy.presentation.browse.MenuIcon
import com.edde746.plezy.presentation.browse.MenuMessage
import com.edde746.plezy.presentation.browse.MenuPlace
import com.edde746.plezy.presentation.browse.MenuSlot
import com.edde746.plezy.presentation.browse.MenuTarget
import com.edde746.plezy.strings.T

/** Choose Image, in the menu of a card that shows its title's titled image ([MenuPlace.titledImage]): [choose] opens the picker. */
internal class BackdropMenuEntries(private val choose: (MediaItem) -> Unit) : MenuEntryProvider {
    override val slot: MenuSlot get() = MenuSlot.IMAGE

    override fun entries(target: MenuTarget, place: MenuPlace): List<MenuEntry> {
        val item = (target as? MenuTarget.Item)?.item ?: return emptyList()
        if (!place.titledImage || item.titledBackdropKey == null) return emptyList()
        return listOf(MenuEntry(CHOOSE_IMAGE, T.mediaMenu.chooseImage, MenuIcon.IMAGE))
    }

    override suspend fun perform(target: MenuTarget, place: MenuPlace, entryId: String): MenuMessage? {
        (target as? MenuTarget.Item)?.let { choose(it.item) }
        return null
    }

    companion object {
        const val CHOOSE_IMAGE = "choose_image"
    }
}
