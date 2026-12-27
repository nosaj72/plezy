package com.edde746.plezy.presentation.home

import com.edde746.plezy.settings.SharedValues
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** [PinnedPlaylists] on two devices of one person, over a cloud the test carries between them. */
class PinnedPlaylistsTest {
    private class Cloud : SharedValues {
        val values = mutableMapOf<String, String>()
        private var listener: () -> Unit = {}

        override fun read(key: String): String? = values[key]

        override fun write(key: String, value: String) {
            values[key] = value
        }

        override fun onArrival(listener: () -> Unit) {
            this.listener = listener
        }

        /** What [other] wrote arrives here. */
        fun receive(other: Cloud) {
            values += other.values
            listener()
        }
    }

    private var time = 0L

    private inner class Device(scope: TestScope, pins: List<String>? = null) {
        val cloud = Cloud()
        val stored = MutableStateFlow(pins)
        private var agreed: PinAgreement? = null
        val pins = PinnedPlaylists(
            MutableStateFlow("profile"), { stored }, { _, keys -> stored.value = keys }, scope.backgroundScope,
            PinSync(cloud, { "pins.$it" }, { agreed }, { _, agreement -> agreed = agreement }, now = { ++time }),
        )
    }

    private fun TestScope.carry(from: Device, to: Device) {
        runCurrent()
        to.cloud.receive(from.cloud)
        runCurrent()
    }

    @Test
    fun aPinOrderAndUnpinReachTheOtherDevice() = runTest {
        val den = Device(this)
        val loft = Device(this)
        listOf("a", "b", "c").forEach { den.pins.set(it, true) }
        carry(den, loft)
        assertEquals(listOf("a", "b", "c"), loft.pins.state.value)

        loft.pins.arrange(listOf("c", "a", "b"))
        carry(loft, den)
        assertEquals(listOf("c", "a", "b"), den.pins.state.value)

        listOf("a", "b", "c").forEach { den.pins.set(it, false) }
        carry(den, loft)
        assertNull(loft.stored.value, "the last unpin arrives too")
    }

    @Test
    fun pinsMadeBeforeSyncingJoinOnceAndThenFollow() = runTest {
        val den = Device(this, listOf("a", "b"))
        val loft = Device(this, listOf("b", "c"))
        carry(den, loft)
        assertEquals(listOf("a", "b", "c"), loft.pins.state.value)
        carry(loft, den)
        assertEquals(listOf("a", "b", "c"), den.pins.state.value)

        den.pins.set("c", false)
        carry(den, loft)
        assertEquals(listOf("a", "b"), loft.pins.state.value, "an unpinned one doesn't come back")
    }

    @Test
    fun anOlderCopyOfTheSharedPinsDoesntUndoTheLastChange() = runTest {
        val den = Device(this)
        den.pins.set("a", true)
        runCurrent()
        val older = Cloud().apply { values += den.cloud.values }
        den.pins.set("b", true)
        runCurrent()
        den.cloud.receive(older)
        runCurrent()
        assertEquals(listOf("a", "b"), den.pins.state.value)

        // This device's pins are the shared ones again.
        val loft = Device(this)
        carry(den, loft)
        assertEquals(listOf("a", "b"), loft.pins.state.value)
    }

    @Test
    fun anOlderCopyDoesntBringBackAnUnpinnedPlaylist() = runTest {
        val den = Device(this, listOf("a"))
        val loft = Device(this, listOf("b"))
        carry(den, loft)
        carry(loft, den)
        val older = Cloud().apply { values += den.cloud.values }
        den.pins.set("a", false)
        runCurrent()
        den.cloud.receive(older)
        runCurrent()
        assertEquals(listOf("b"), den.pins.state.value)
        carry(den, loft)
        assertEquals(listOf("b"), loft.pins.state.value)
    }

    @Test
    fun pinsMadeOnTwoDevicesThatStartedTwiceBeforeSyncingStillJoin() = runTest {
        val den = Device(this, listOf("a"))
        val loft = Device(this, listOf("b"))
        runCurrent()
        listOf(den, loft).forEach { it.cloud.receive(it.cloud) }
        carry(den, loft)
        carry(loft, den)
        assertEquals(listOf("a", "b"), loft.pins.state.value)
        assertEquals(listOf("a", "b"), den.pins.state.value)
    }

    @Test
    fun pinsThatDontReadLeaveTheDevicesOwn() = runTest {
        val den = Device(this, listOf("a"))
        den.cloud.values["pins.profile"] = "{"
        runCurrent()
        assertEquals(listOf("a"), den.pins.state.value)
    }

    @Test
    fun arrangingOneServersPinsLeavesTheOthersInTheirPlaces() = runTest {
        val den = Device(this, listOf("one:1", "two:1", "one:2", "one:3"))
        runCurrent()
        den.pins.arrange(listOf("one:3", "one:gone", "one:1", "one:2"))
        runCurrent()
        assertEquals(listOf("one:3", "two:1", "one:1", "one:2"), den.pins.state.value)
    }
}
