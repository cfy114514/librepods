// SPDX-License-Identifier: GPL-3.0-or-later
package me.kavishdevar.librepods.bluetooth

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import me.kavishdevar.librepods.bluetooth.ControlReplayFixture.Link
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.core.devices.ModelReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelReportTest : ControlReplayFixture() {
    private fun info(number: String) = byteArrayOf(4, 0, 4, 0, 29, 0) +
        listOf("Buds", number, "Apple Inc.").joinToString("\u0000").encodeToByteArray()

    @Test fun reconnectNeedsANewReportEvenWhenTheStoredModelIsIdentical() = runBlocking {
        val clock = TestCoroutineScheduler()
        Link.clock = clock
        val peer = device("Buds", connection = ConnectionState.DISCONNECTED, startupDispatcher = StandardTestDispatcher(clock))
        val controls = peer.aacp
        try {
            assertTrue(peer.connect(controls.sessionId))
            assertNull(peer.state.value.modelReport)
            val original = controls.sessionId
            val old = Link.incoming
            old.add(info("A3441"))
            peer.afterSensorReads(1)
            assertEquals(ModelReport(original, "A3441"), peer.state.value.modelReport)
            assertEquals(AirPodsModel.AIRPODS_5_WCC, peer.metadata.value.model)
            assertTrue(peer.linkLost(controls.linkId))
            assertNull(peer.state.value.modelReport)
            assertEquals("A3441", peer.metadata.value.modelNumber)
            assertTrue(peer.connect(controls.sessionId))
            val owner = controls.sessionId
            assertTrue(owner != original)
            old.add(info("A3049"))
            Link.incoming.add(info("bad"))
            peer.afterSensorReads(2)
            assertNull(peer.state.value.modelReport)
            assertEquals("A3441", peer.metadata.value.modelNumber)
            Link.incoming.add(info("A3441"))
            peer.afterSensorReads(3)
            assertEquals(ModelReport(owner, "A3441"), peer.state.value.modelReport)
            Link.incoming.add(info("A3454"))
            peer.afterSensorReads(4)
            assertEquals(ModelReport(owner, "A3454"), peer.state.value.modelReport)
            assertEquals(AirPodsModel.AIRPODS_MAX_2, peer.metadata.value.model)
        } finally {
            peer.linkLost(controls.linkId)
        }
    }
}
