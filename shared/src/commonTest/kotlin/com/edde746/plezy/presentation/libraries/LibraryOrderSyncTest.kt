package com.edde746.plezy.presentation.libraries

import com.edde746.plezy.presentation.home.PinAgreement
import com.edde746.plezy.presentation.home.PinSync
import com.edde746.plezy.servers.LibraryPreferences
import com.edde746.plezy.settings.SharedValues
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** [LibraryOrderSync] on two devices of one person, over a cloud the test carries between them. */
class LibraryOrderSyncTest {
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

        fun receive(other: Map<String, String>) {
            values += other
            listener()
        }
    }

    private class Saved(var order: List<String>?) : LibraryPreferences {
        override suspend fun libraryOrder(profileId: String?) = order

        override suspend fun setLibraryOrder(keys: List<String>, profileId: String?) {
            order = keys
        }

        override suspend fun hiddenLibraries(profileId: String?): Set<String> = emptySet()

        override suspend fun setHiddenLibraries(keys: Set<String>, profileId: String?) = Unit
    }

    private var time = 1000L

    private inner class Device(scope: TestScope, order: List<String>? = null, val cloud: Cloud = Cloud()) {
        val saved = Saved(order)
        var taken = 0
        private var agreed: PinAgreement? = null
        val prefs = LibraryOrderSync(
            saved, MutableStateFlow("profile"),
            PinSync(cloud, { "libraries.$it" }, { agreed }, { _, agreement -> agreed = agreement }, now = { ++time }),
            scope.backgroundScope,
        ).apply { start { taken++ } }
    }

    private fun TestScope.carry(from: Device, to: Device) {
        runCurrent()
        to.cloud.receive(from.cloud.values.toMap())
        runCurrent()
    }

    @Test
    fun anOrderMadeOnOneDeviceReachesTheOther() = runTest {
        val den = Device(this, listOf("a", "b"))
        val loft = Device(this, listOf("a", "b"))
        carry(den, loft)
        assertEquals(0, loft.taken, "the same order changes nothing")

        den.prefs.setLibraryOrder(listOf("b", "a"), null)
        carry(den, loft)
        assertEquals(listOf("b", "a"), loft.saved.order)
        assertEquals(1, loft.taken)

        loft.prefs.setLibraryOrder(listOf("a", "b"), null)
        carry(loft, den)
        assertEquals(listOf("a", "b"), den.saved.order)
    }

    @Test
    fun aDeviceMeetingASharedOrderTakesItOverItsOwn() = runTest {
        val den = Device(this, listOf("a", "b", "c"))
        runCurrent()
        val loft = Device(this, listOf("a", "c", "b"), Cloud().apply { values += den.cloud.values })
        runCurrent()
        assertEquals(listOf("a", "b", "c"), loft.saved.order)
        assertEquals(den.cloud.values, loft.cloud.values)
    }

    @Test
    fun anOrderFromBeforeSharingNeverReplacesOneMadeSince() = runTest {
        val den = Device(this, listOf("a", "b"))
        den.prefs.setLibraryOrder(listOf("b", "a"), null)
        runCurrent()
        // Started before the shared order arrived: it offered its own.
        val loft = Device(this, listOf("a", "b"))
        carry(loft, den)
        assertEquals(listOf("b", "a"), den.saved.order)
        carry(den, loft)
        assertEquals(listOf("b", "a"), loft.saved.order)
    }

    @Test
    fun aDeviceThatLostItsOrderTakesTheSharedOne() = runTest {
        val den = Device(this, listOf("a", "b"))
        runCurrent()
        den.saved.order = null
        den.cloud.receive(emptyMap())
        runCurrent()
        assertEquals(listOf("a", "b"), den.saved.order)
    }
}
