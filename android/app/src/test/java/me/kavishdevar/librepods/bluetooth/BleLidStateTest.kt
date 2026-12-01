package me.kavishdevar.librepods.bluetooth

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BleLidStateTest {
    private val state = BleLidState()

    @Test fun unchangedOpenAdvertisementReopensAfterTimeout() {
        assertTrue(state.observe(lidOpen = true, timestampNanos = 1_000_000_000))
        assertTrue(state.closeIfTimedOut(now = 10_000, lastBroadcastTime = 1_000, timeoutMillis = 2_500))

        // The address remains cached for 15 seconds, with its previous lid value still true.
        assertTrue(state.observe(lidOpen = true, timestampNanos = 11_000_000_000))
        assertFalse(state.observe(lidOpen = true, timestampNanos = 12_000_000_000))
    }

    @Test fun cachedAddressCanCloseTheLidAfterAnotherAddressOpenedIt() {
        assertTrue(state.observe(lidOpen = false, timestampNanos = 1_000_000_000))
        assertTrue(state.observe(lidOpen = true, timestampNanos = 2_000_000_000))

        // The first address still has a closed advertisement cached, but reports it again later.
        assertTrue(state.observe(lidOpen = false, timestampNanos = 3_000_000_000))
        assertFalse(state.observe(lidOpen = false, timestampNanos = 4_000_000_000))
    }

    @Test fun aNewAddressDoesNotRepeatTheSameGlobalLidState() {
        assertTrue(state.observe(lidOpen = true, timestampNanos = 1_000_000_000))
        assertFalse(state.observe(lidOpen = true, timestampNanos = 2_000_000_000))
        assertTrue(state.closeIfTimedOut(now = 10_000, lastBroadcastTime = 2_000, timeoutMillis = 2_500))
        assertTrue(state.observe(lidOpen = true, timestampNanos = 11_000_000_000))
    }

    @Test fun timeoutIsStrictlyAfterTheExistingThresholdAndClosesOnlyOnce() {
        assertTrue(state.observe(lidOpen = true, timestampNanos = 1_000_000_000))
        assertFalse(state.closeIfTimedOut(now = 3_500, lastBroadcastTime = 1_000, timeoutMillis = 2_500))
        assertTrue(state.closeIfTimedOut(now = 3_501, lastBroadcastTime = 1_000, timeoutMillis = 2_500))
        assertFalse(state.closeIfTimedOut(now = 10_000, lastBroadcastTime = 1_000, timeoutMillis = 2_500))
    }

    @Test fun freshBroadcastPreventsTimeoutWithoutRepeatingTheOpenEvent() {
        assertTrue(state.observe(lidOpen = true, timestampNanos = 1_000_000_000))
        assertFalse(state.observe(lidOpen = true, timestampNanos = 9_000_000_000))
        assertFalse(state.closeIfTimedOut(now = 10_000, lastBroadcastTime = 9_000, timeoutMillis = 2_500))
        assertTrue(state.closeIfTimedOut(now = 11_501, lastBroadcastTime = 9_000, timeoutMillis = 2_500))
    }

    @Test fun unknownAndClosedStatesDoNotEmitTimeoutClosures() {
        assertFalse(state.closeIfTimedOut(now = 10_000, lastBroadcastTime = 0, timeoutMillis = 2_500))
        assertTrue(state.observe(lidOpen = false, timestampNanos = 11_000_000_000))
        assertFalse(state.observe(lidOpen = false, timestampNanos = 12_000_000_000))
        assertFalse(state.closeIfTimedOut(now = 20_000, lastBroadcastTime = 12_000, timeoutMillis = 2_500))
    }

    @Test fun resetForgetsThePreviousOwnerLidStateAndTimestamp() {
        assertTrue(state.observe(lidOpen = true, timestampNanos = 10_000_000_000))
        state.reset()
        assertFalse(state.closeIfTimedOut(now = 10_000, lastBroadcastTime = 0, timeoutMillis = 2_500))
        assertTrue(state.observe(lidOpen = true, timestampNanos = 1_000_000_000))
    }

    @Test fun olderAddressInADescendingBatchCannotOverrideANewerLidObservation() {
        // Both addresses previously advertised closed. The batch visits newer B, then older A.
        assertTrue(state.observe(lidOpen = false, timestampNanos = 1_000_000_000))
        assertFalse(state.observe(lidOpen = false, timestampNanos = 2_000_000_000))
        assertTrue(state.observe(lidOpen = true, timestampNanos = 4_000_000_000))
        assertFalse(state.observe(lidOpen = false, timestampNanos = 3_000_000_000))
        assertFalse(state.observe(lidOpen = true, timestampNanos = 5_000_000_000))
    }

    @Test fun equalTimestampCannotChangeTheLidOrReopenItAfterTimeout() {
        assertTrue(state.observe(lidOpen = true, timestampNanos = 1_000_000_000))
        assertFalse(state.observe(lidOpen = false, timestampNanos = 1_000_000_000))
        assertTrue(state.closeIfTimedOut(now = 10_000, lastBroadcastTime = 1_000, timeoutMillis = 2_500))
        assertFalse(state.observe(lidOpen = true, timestampNanos = 1_000_000_000))
        assertTrue(state.observe(lidOpen = true, timestampNanos = 11_000_000_000))
    }

    @Test fun anOlderOpenAdvertisementCannotReopenAfterTimeout() {
        assertTrue(state.observe(lidOpen = true, timestampNanos = 2_000_000_000))
        assertTrue(state.closeIfTimedOut(now = 10_000, lastBroadcastTime = 2_000, timeoutMillis = 2_500))
        assertFalse(state.observe(lidOpen = true, timestampNanos = 1_000_000_000))
        assertTrue(state.observe(lidOpen = true, timestampNanos = 11_000_000_000))
    }

    @Test fun unchangedNewerAdvertisementStillAdvancesTheObservationTime() {
        assertTrue(state.observe(lidOpen = true, timestampNanos = 1_000_000_000))
        assertFalse(state.observe(lidOpen = true, timestampNanos = 3_000_000_000))
        assertFalse(state.observe(lidOpen = false, timestampNanos = 2_000_000_000))
        assertFalse(state.observe(lidOpen = true, timestampNanos = 4_000_000_000))
    }

    @Test fun theFirstTimestampMayBeZero() {
        assertTrue(state.observe(lidOpen = true, timestampNanos = 0))
        assertFalse(state.observe(lidOpen = false, timestampNanos = 0))
        assertTrue(state.observe(lidOpen = false, timestampNanos = 1))
    }
}
