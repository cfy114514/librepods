package me.kavishdevar.librepods.data

import me.kavishdevar.librepods.QueuedTestDispatcher
import org.junit.Assert.*
import org.junit.Test

class AppSettingsPreferencesTest {
    private val dispatcher = QueuedTestDispatcher()
    private val values = AppSetting.snapshot(emptyMap<String, Any>()).toMutableMap()
    private var reads = 0
    private var registers = 0
    private var removes = 0
    private var failRead = false
    private var failRegister = false
    private var failWrite = false
    private var onRead: (() -> Unit)? = null
    private var onWrite: (() -> Unit)? = null
    private var onRegister: (() -> Unit)? = null
    private var listener: (() -> Unit)? = null
    private val writes = mutableListOf<Map<AppSetting, Any?>>()
    private val backend = object : AppSettingsPreferenceBackend {
        override fun read(): Map<AppSetting, Any> {
            check(dispatcher.running); reads++
            if (failRead) error("read")
            val captured = values.toMap(); onRead?.also { onRead = null; it() }
            return captured
        }
        override fun write(changes: Map<AppSetting, Any?>): Boolean {
            check(dispatcher.running); writes.add(changes.toMap())
            changes.forEach { (key, value) -> values[key] = value ?: key.default }
            onWrite?.also { onWrite = null; it() }
            return !failWrite
        }
        override fun register(listener: () -> Unit) {
            check(dispatcher.running); registers++; this@AppSettingsPreferencesTest.listener = listener
            onRegister?.also { onRegister = null; it() }
            if (failRegister) error("register")
        }
        override fun unregister(listener: () -> Unit) { check(dispatcher.running); removes++; this@AppSettingsPreferencesTest.listener = null }
    }
    private var opens = 0
    private val store = AppSettingsPreferences(dispatcher) { check(dispatcher.running); opens++; backend }
    private val state get() = store.state.value
    private fun start(): AppSettingsPreferences.Subscription = store.subscribe().also { dispatcher.drain() }
    private fun stop() { store.close(); dispatcher.drain(); assertNull(listener) }

    @Test fun constructingAndSubscribingNeverOpenPreferencesUntilTheIoWorkerRuns() {
        val sub = store.subscribe()
        assertEquals(0, opens); assertNull(state.values)
        dispatcher.drain(); assertEquals(1, opens); assertEquals(1, registers)
        assertEquals(sub.minimumReadVersion, state.readVersion)
        assertEquals(43, state.values!![AppSetting.VOLUME]); stop()
    }
    @Test fun initialReadAndPartialRegistrationFailuresCanBothRetry() {
        failRegister = true; val sub = start()
        assertTrue(state.failed); assertNull(state.values); assertNull(listener)
        failRegister = false; failRead = true; sub.retry(); dispatcher.drain()
        assertTrue(state.failed); failRead = false; sub.retry(); dispatcher.drain()
        assertFalse(state.failed); assertNotNull(state.values); stop()
    }
    @Test fun fiveHundredRefreshesWhileReadingRetainOnlyTheLatestSnapshot() {
        onRead = {
            values[AppSetting.CONNECTION] = true
            repeat(500) { listener!!.invoke() }
        }
        start(); assertEquals(2, reads); assertEquals(true, state.values!![AppSetting.CONNECTION]); stop()
    }
    @Test fun fiveHundredSliderChangesWhileCommittingSaveOnlyTheLatestPendingInteger() {
        start()
        onWrite = { repeat(500) { store.set(AppSetting.VOLUME, it % 101) }; store.set(AppSetting.VOLUME, 99) }
        store.set(AppSetting.VOLUME, 0); dispatcher.drain()
        assertEquals(listOf(0, 99), writes.map { it[AppSetting.VOLUME] })
        assertEquals(99, values[AppSetting.VOLUME]); assertEquals(99, state.values!![AppSetting.VOLUME]); stop()
    }
    private fun repeatVolumeDuringWrite(afterReplacement: () -> Unit) {
        start()
        onWrite = {
            store.set(AppSetting.VOLUME, 80)
            store.set(AppSetting.VOLUME, 60)
            afterReplacement()
        }
        store.set(AppSetting.VOLUME, 60)
        dispatcher.drain()
        assertEquals(listOf(60, 60), writes.map { it[AppSetting.VOLUME] })
        assertEquals(60, values[AppSetting.VOLUME])
        assertEquals(60, state.values!![AppSetting.VOLUME])
        assertFalse(state.failed)
        stop()
    }

    @Test fun finishingAWriteCannotRemoveALaterRequestWithTheSameValue() = repeatVolumeDuringWrite {
        assertEquals(60, state.values!![AppSetting.VOLUME])
    }

    @Test fun failingAWriteCannotMarkALaterRequestWithTheSameValueAsFailed() = repeatVolumeDuringWrite {
        failWrite = true
        onWrite = {
            assertTrue(state.failedWrites.isEmpty())
            failWrite = false
        }
    }

    @Test fun consecutiveEquivalentValuesAvoidRepeatedEditsButOtherKeysAndPremiumRemainIndependent() {
        start()
        repeat(500) { store.set(AppSetting.VOLUME, 80) }
        store.set(AppSetting.MATERIAL, false)
        store.setPremium(mapOf(AppSetting.PREMIUM_EXPIRY to 1000L, AppSetting.FOSS_UPGRADED to true))
        dispatcher.drain(); assertEquals(3, writes.size)
        assertEquals(2, writes.last().size); assertEquals(false, values[AppSetting.MATERIAL]); stop()
    }
    @Test fun failedCommitThatUpdatedSdkMemoryStillRetriesTheDurableWrite() {
        val sub = start(); failWrite = true
        store.set(AppSetting.MATERIAL, false); dispatcher.drain()
        assertTrue(state.failed); assertEquals(false, values[AppSetting.MATERIAL])
        failWrite = false; sub.retry(); dispatcher.drain()
        assertEquals(2, writes.size); assertFalse(state.failed); stop()
    }
    @Test fun acceptedEditsPersistAfterTheLastSubscriberCloses() {
        val sub = start()
        store.set(AppSetting.CAMERA_PACKAGE, "com.example.camera"); sub.close()
        assertEquals(0, removes); dispatcher.drain()
        assertEquals("com.example.camera", values[AppSetting.CAMERA_PACKAGE]); assertEquals(1, removes); stop()
    }
    @Test fun retiringAnOldSubscriberCannotUnregisterTheReplacement() {
        val old = start(); val fresh = store.subscribe()
        old.close(); old.close(); dispatcher.drain()
        assertEquals(1, registers); assertEquals(0, removes)
        assertEquals(fresh.minimumReadVersion, state.readVersion)
        fresh.close(); dispatcher.drain(); assertEquals(1, removes); stop()
    }
    @Test fun closingDuringRegistrationCleansTheNewListenerWithoutReadingOrPublishing() {
        val sub = store.subscribe(); onRegister = sub::close; dispatcher.drain()
        assertEquals(0, reads); assertNull(state.values); assertEquals(1, removes); stop()
    }
    @Test fun aWriteReadbackInvalidatedByAnExternalChangeCannotPublishAnOldOtherKey() {
        val sub = start()
        onRead = { values[AppSetting.CONNECTION] = true; listener!!.invoke() }
        store.set(AppSetting.VOLUME, 70); dispatcher.drain()
        assertEquals(true, state.values!![AppSetting.CONNECTION]); assertEquals(70, values[AppSetting.VOLUME])
        failRead = true; sub.refresh(); dispatcher.drain()
        assertTrue(state.failed); assertEquals(true, state.values!![AppSetting.CONNECTION])
        failRead = false; sub.retry(); dispatcher.drain(); assertFalse(state.failed); stop()
    }
    @Test fun malformedPreferenceTypesFailInsteadOfInventingValuesAndVolumeIsBounded() {
        assertEquals(100, AppSetting.snapshot(mapOf("conversational_awareness_volume" to 999))[AppSetting.VOLUME])
        assertEquals(0, AppSetting.snapshot(mapOf("conversational_awareness_volume" to -1))[AppSetting.VOLUME])
        try { AppSetting.snapshot(mapOf("m3e_enabled" to "true")); fail("Wrong type accepted") } catch (_: IllegalArgumentException) {}
        start()
        try { store.set(AppSetting.VOLUME, 101); fail("Unbounded edit accepted") } catch (_: IllegalArgumentException) {}
        try { store.set(AppSetting.CONNECTION, true); fail("Read-only flag writable") } catch (_: IllegalArgumentException) {}
        stop(); assertFalse(store.set(AppSetting.MATERIAL, true))
    }
}
