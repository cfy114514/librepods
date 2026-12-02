package me.kavishdevar.librepods.bluetooth

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BleLidStateTest {
    private val state = BleLidState()
    private val order = BleObservationOrder(15_000)

    private fun observe(lidOpen: Boolean, timestampNanos: Long): Boolean =
        order.accept(timestampNanos, timestampNanos) && state.observe(lidOpen, timestampNanos / 1_000_000)

    private fun expireIfTimedOut(now: Long) = state.expireIfTimedOut(now, timeoutMillis = 2_500)

    @Test fun unchangedOpenAdvertisementDoesNotReopenAfterTimeout() {
        assertTrue(observe(lidOpen = true, timestampNanos = 1_000_000_000))
        assertTrue(expireIfTimedOut(now = 10_000))

        // The address remains cached for 15 seconds, with its previous lid value still true.
        assertFalse(observe(lidOpen = true, timestampNanos = 11_000_000_000))
        assertFalse(observe(lidOpen = true, timestampNanos = 12_000_000_000))
        assertFalse(expireIfTimedOut(now = 20_000))
    }

    @Test fun authenticatedCloseAfterExpiryStillRearmsTheNextOpen() {
        assertTrue(observe(lidOpen = true, timestampNanos = 1_000_000_000))
        assertTrue(expireIfTimedOut(now = 10_000))
        assertTrue(observe(lidOpen = false, timestampNanos = 11_000_000_000))
        assertTrue(observe(lidOpen = true, timestampNanos = 12_000_000_000))
    }

    @Test fun cachedAddressCanCloseTheLidAfterAnotherAddressOpenedIt() {
        assertTrue(observe(lidOpen = false, timestampNanos = 1_000_000_000))
        assertTrue(observe(lidOpen = true, timestampNanos = 2_000_000_000))

        // The first address still has a closed advertisement cached, but reports it again later.
        assertTrue(observe(lidOpen = false, timestampNanos = 3_000_000_000))
        assertFalse(observe(lidOpen = false, timestampNanos = 4_000_000_000))
    }

    @Test fun aNewAddressDoesNotRepeatTheSameGlobalLidState() {
        assertTrue(observe(lidOpen = true, timestampNanos = 1_000_000_000))
        assertFalse(observe(lidOpen = true, timestampNanos = 2_000_000_000))
        assertTrue(expireIfTimedOut(now = 10_000))
        assertFalse(observe(lidOpen = true, timestampNanos = 11_000_000_000))
    }

    @Test fun timeoutIsStrictlyAfterTheExistingThresholdAndExpiresOnlyOnce() {
        assertTrue(observe(lidOpen = true, timestampNanos = 1_000_000_000))
        assertFalse(expireIfTimedOut(now = 3_500))
        assertTrue(expireIfTimedOut(now = 3_501))
        assertFalse(expireIfTimedOut(now = 10_000))
    }

    @Test fun freshBroadcastPreventsTimeoutWithoutRepeatingTheOpenEvent() {
        assertTrue(observe(lidOpen = true, timestampNanos = 1_000_000_000))
        assertFalse(observe(lidOpen = true, timestampNanos = 9_000_000_000))
        assertFalse(expireIfTimedOut(now = 10_000))
        assertTrue(expireIfTimedOut(now = 11_501))
    }

    @Test fun unknownAndClosedStatesDoNotEmitTimeout() {
        assertFalse(expireIfTimedOut(now = 10_000))
        assertTrue(observe(lidOpen = false, timestampNanos = 11_000_000_000))
        assertFalse(observe(lidOpen = false, timestampNanos = 12_000_000_000))
        assertFalse(expireIfTimedOut(now = 20_000))
    }

    @Test fun pausingClearsOnlyExpiryAndRetainsTheLastAuthenticatedLidState() {
        assertTrue(observe(lidOpen = true, timestampNanos = 1_000_000_000))
        state.pause()
        assertFalse(expireIfTimedOut(now = 10_000))
        assertFalse(observe(lidOpen = true, timestampNanos = 11_000_000_000))
        assertTrue(observe(lidOpen = false, timestampNanos = 12_000_000_000))
    }

    @Test fun resetForgetsThePreviousOwnerLidStateAndTimestamp() {
        assertTrue(observe(lidOpen = true, timestampNanos = 10_000_000_000))
        state.reset()
        order.reset()
        assertFalse(expireIfTimedOut(now = 10_000))
        assertTrue(observe(lidOpen = true, timestampNanos = 1_000_000_000))
    }

    @Test fun olderAddressInADescendingBatchCannotOverrideANewerLidObservation() {
        // Both addresses previously advertised closed. The batch visits newer B, then older A.
        assertTrue(observe(lidOpen = false, timestampNanos = 1_000_000_000))
        assertFalse(observe(lidOpen = false, timestampNanos = 2_000_000_000))
        assertTrue(observe(lidOpen = true, timestampNanos = 4_000_000_000))
        assertFalse(observe(lidOpen = false, timestampNanos = 3_000_000_000))
        assertFalse(observe(lidOpen = true, timestampNanos = 5_000_000_000))
    }

    @Test fun equalTimestampCannotChangeTheLidOrReopenItAfterTimeout() {
        assertTrue(observe(lidOpen = true, timestampNanos = 1_000_000_000))
        assertFalse(observe(lidOpen = false, timestampNanos = 1_000_000_000))
        assertTrue(expireIfTimedOut(now = 10_000))
        assertFalse(observe(lidOpen = true, timestampNanos = 1_000_000_000))
        assertFalse(observe(lidOpen = true, timestampNanos = 11_000_000_000))
    }

    @Test fun anOlderOpenAdvertisementCannotReopenAfterTimeout() {
        assertTrue(observe(lidOpen = true, timestampNanos = 2_000_000_000))
        assertTrue(expireIfTimedOut(now = 10_000))
        assertFalse(observe(lidOpen = true, timestampNanos = 1_000_000_000))
        assertFalse(observe(lidOpen = true, timestampNanos = 11_000_000_000))
    }

    @Test fun unchangedNewerAdvertisementStillAdvancesTheObservationTime() {
        assertTrue(observe(lidOpen = true, timestampNanos = 1_000_000_000))
        assertFalse(observe(lidOpen = true, timestampNanos = 3_000_000_000))
        assertFalse(observe(lidOpen = false, timestampNanos = 2_000_000_000))
        assertFalse(observe(lidOpen = true, timestampNanos = 4_000_000_000))
    }

    @Test fun theFirstTimestampMayBeZero() {
        assertTrue(observe(lidOpen = true, timestampNanos = 0))
        assertFalse(observe(lidOpen = false, timestampNanos = 0))
        assertTrue(observe(lidOpen = false, timestampNanos = 1))
    }
}
