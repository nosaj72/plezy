package com.edde746.plezy.image

import com.edde746.plezy.app.testData
import com.edde746.plezy.settings.SharedValues
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** [BackdropPicks] on two devices of one person, over a cloud the test carries between them. */
class BackdropPicksTest {
    private class Cloud : SharedValues {
        val values = mutableMapOf<String, String>()
        var writes = 0
        private var listener: () -> Unit = {}

        override fun read(key: String): String? = values[key]

        override fun write(key: String, value: String) {
            writes++
            values[key] = value
        }

        override fun onArrival(listener: () -> Unit) {
            this.listener = listener
        }

        /** What [other] wrote arrives here, over what this device wrote. */
        fun receive(other: Cloud) {
            values += other.values
            listener()
        }
    }

    private var time = 0L

    private inner class Device(scope: TestScope) {
        val cloud = Cloud()
        val picks = BackdropPicks(scope.testData().deviceSettings, cloud, { ++time }, scope.backgroundScope)

        suspend fun choose(title: String, path: String?) {
            picks.set(title, path)
            picks.state.first { it[title]?.path == path && it.containsKey(title) }
            settle { cloud.values[BackdropPicks.KEY].orEmpty().contains(assertNotNull(picks.state.value[title]).at.toString()) }
        }

        suspend fun sees(title: String, path: String?) = picks.state.first { it.containsKey(title) && it[title]?.path == path }
    }

    private suspend fun settle(done: () -> Boolean) {
        while (!done()) kotlinx.coroutines.yield()
    }

    @Test
    fun aPickAndItsRemovalReachTheOtherDevice() = runTest {
        val den = Device(this)
        val loft = Device(this)
        den.choose("tv/1", "/a.jpg")
        loft.cloud.receive(den.cloud)
        loft.sees("tv/1", "/a.jpg")
        loft.choose("tv/1", null)
        den.cloud.receive(loft.cloud)
        den.sees("tv/1", null)
    }

    @Test
    fun picksMadeOnTwoDevicesAtOnceBothStay() = runTest {
        val den = Device(this)
        val loft = Device(this)
        den.choose("tv/1", "/a.jpg")
        loft.choose("movie/2", "/b.jpg")
        // The loft's value replaces the den's in iCloud: the den puts its own back beside it.
        den.cloud.receive(loft.cloud)
        den.sees("movie/2", "/b.jpg")
        settle { "tv/1" in den.cloud.values.getValue(BackdropPicks.KEY) }
        loft.cloud.receive(den.cloud)
        loft.sees("tv/1", "/a.jpg")
        assertEquals(den.picks.state.value, loft.picks.state.value)
        assertEquals(1, loft.cloud.writes, "what arrived is not written again")
    }

    @Test
    fun theNewestPickOfATitleWinsWhicheverSideItIsOn() {
        val old = BackdropPick("tv/1", "/old.jpg", 1)
        val new = BackdropPick("tv/1", null, 2)
        val tied = BackdropPick("tv/1", "/tied.jpg", 2)
        assertEquals(mapOf("tv/1" to new), BackdropPicks.merged(listOf(old), listOf(new)))
        assertEquals(mapOf("tv/1" to new), BackdropPicks.merged(listOf(new), listOf(old)))
        assertEquals(BackdropPicks.merged(listOf(new), listOf(tied)), BackdropPicks.merged(listOf(tied), listOf(new)))
    }
}
