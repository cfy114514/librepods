package me.kavishdevar.librepods.bluetooth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BleScanLifecycleTest {
    private val deduplicator = BleAdvertisementDeduplicator()
    private val scheduled = mutableListOf<Runnable>()
    private var runs = 0

    private fun maintenance(maintain: () -> Unit = { runs++ }) = BleMaintenanceTask(
        schedule = scheduled::add,
        cancel = { callback -> scheduled.removeAll { it === callback } },
        maintain = maintain
    )

    @Test fun duplicateAddressesAreIgnoredOnlyWithinOneBatch() {
        repeat(100) {
            deduplicator.inBatch {
                assertFalse(deduplicator.wasProcessed("AirPods"))
                deduplicator.markProcessed("AirPods")
                assertTrue(deduplicator.wasProcessed("AirPods"))
                assertFalse(deduplicator.wasProcessed("Other AirPods"))
            }
            assertFalse(deduplicator.wasProcessed("AirPods"))
        }
    }

    @Test fun individualAdvertisementsNeverLeaveAnAddressBlocked() {
        repeat(10_000) {
            assertFalse(deduplicator.wasProcessed("AirPods"))
            deduplicator.markProcessed("AirPods")
        }
    }

    @Test fun aFailedBatchReleasesItsAddresses() {
        try {
            deduplicator.inBatch {
                deduplicator.markProcessed("AirPods")
                throw IllegalStateException("Scan processing failed")
            }
        } catch (_: IllegalStateException) {
            // Simulate the scanner's failure boundary.
        }
        assertFalse(deduplicator.wasProcessed("AirPods"))
    }

    @Test fun restartingScanningDoesNotMultiplyMaintenanceLoops() {
        val task = maintenance()
        repeat(100) { task.start() }
        assertEquals(1, scheduled.size)
        repeat(100) {
            scheduled.removeAt(0).run()
            assertEquals(1, scheduled.size)
        }
        assertEquals(100, runs)
        val dispatchedBeforeStop = scheduled.first()
        task.stop()
        assertTrue(scheduled.isEmpty())
        dispatchedBeforeStop.run()
        assertTrue(scheduled.isEmpty())
        assertEquals(100, runs)
    }

    @Test fun callbackDispatchedBeforeRestartCannotCreateASecondLoop() {
        val task = maintenance()
        task.start()
        val oldDispatchedCallback = scheduled.removeAt(0)
        task.start()
        oldDispatchedCallback.run()
        assertEquals(0, runs)
        assertEquals(1, scheduled.size)
        scheduled.removeAt(0).run()
        assertEquals(1, runs)
        assertEquals(1, scheduled.size)
    }

    private fun runMaintenanceWith(action: (BleMaintenanceTask) -> Unit) {
        lateinit var task: BleMaintenanceTask
        task = maintenance { action(task) }
        task.start()
        scheduled.removeAt(0).run()
    }

    @Test fun aListenerRestartDuringMaintenanceStillLeavesOneCallback() {
        runMaintenanceWith(BleMaintenanceTask::start)
        assertEquals(1, scheduled.size)
    }

    @Test fun aListenerStopDuringMaintenancePreventsRescheduling() {
        runMaintenanceWith(BleMaintenanceTask::stop)
        assertTrue(scheduled.isEmpty())
    }
}
