package me.kavishdevar.librepods.presentation.screens.apple

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.media.*
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.components.apple.AudioSettings
import me.kavishdevar.librepods.presentation.saveSnapshot
import me.kavishdevar.librepods.utils.AudioOwner
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33], qualifiers = "w360dp-h800dp-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
internal class MediaEqScreenTest : ComposeScreenTest(), MediaStore {
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var target by mutableStateOf(AudioOwner(MacAddress("00:11:22:33:44:55"), 17))
    private val processor = object : MediaProcessor {
        override fun start(owner: AudioOwner, curve: MediaCurve, report: (MediaStatus) -> Unit) {
            starts += owner.session
            publish = report
            report(MediaStatus.NEED_PLAYER)
        }
        override fun edit(curve: MediaCurve) {}
        override fun checkPlayback() {}
        override fun stop() { stops++ }
        override fun close() {}
    }
    private val control = MediaControl(main, { it == target }, this, processor, Dispatchers.Unconfined)
    private val state get() = control.profiles.value.getValue(target)
    private var disk: MediaCurve? = null
    private var failDisk = false
    private var saves = 0
    private var deletes = 0
    private val starts = mutableListOf<Long>()
    private var stops = 0
    private var publish: (MediaStatus) -> Unit = {}
    private var read by mutableStateOf<(suspend () -> MediaCurve?)?>(null)
    private val shape = MediaCurve.flat.importThresholds(List(16) { (it * 6).toFloat() })!!
        .setStrength(14).setBalance(7).setLevel(13, -18)

    override fun load(address: String): MediaCurve? {
        check(!failDisk)
        return disk
    }
    override fun save(address: String, curve: MediaCurve) {
        saves++
        disk = curve
    }
    override fun delete(address: String) {
        deletes++
        disk = null
    }

    @After fun release() {
        control.close()
        main.cancel()
    }

    private fun show(design: DesignSystem = DesignSystem.Material, scale: Float = 1f) = render(design, scale) {
        MediaEqScreen(control, target, {}, read)
    }

    private fun tap(id: Int) {
        row(id).performScrollTo().assertIsDisplayed().performClick()
        compose.waitForIdle()
    }

    private fun confirm(id: Int) {
        compose.onNode(hasAnyAncestor(isDialog()) and hasClickAction() and hasText(host.get().getString(id)))
            .performScrollTo().assertIsDisplayed().performClick()
        compose.waitForIdle()
    }

    private fun band(hz: Int) = compose.onNodeWithContentDescription(host.get().getString(R.string.att_frequency, hz))
    private fun level(side: Int, hz: Int) = compose.onNodeWithContentDescription(
        host.get().getString(R.string.att_eq_side, host.get().getString(side), hz)
    )

    private fun SemanticsNodeInteraction.set(value: Float) {
        performScrollTo().assertIsDisplayed().performSemanticsAction(SemanticsActions.SetProgress) {
            assertTrue(it(value))
        }
        compose.waitForIdle()
    }

    private fun reconnect() {
        compose.runOnIdle {
            target = AudioOwner(target.address, target.session + 1)
            control.sessionChanged(target.address)
        }
        compose.waitForIdle()
    }

    @Test fun selectBothEarsAndHalfStepsBeforeApplyingInMaterial() = editBands(DesignSystem.Material)

    @Test fun selectBothEarsAndHalfStepsBeforeApplyingInApple() = editBands(DesignSystem.Apple)

    private fun editBands(design: DesignSystem) {
        show(design)
        assertTrue(starts.isEmpty())
        row(R.string.media_eq_apply).assertIsOff()
        row(R.string.media_eq_save).assertIsNotEnabled()
        row(R.string.media_eq_import).assertDoesNotExist()
        band(1000).assertIsSelected()
        band(3000).performClick()
        band(3000).assertIsSelected()
        level(R.string.left, 3000).set(-4.37f)
        level(R.string.right, 3000).set(-1f)
        assertEquals(-9, state.curve.level(4))
        assertEquals(-2, state.curve.level(12))
        val slider = level(R.string.left, 3000).fetchSemanticsNode().config
        assertEquals(-4.5f, slider[SemanticsProperties.ProgressBarRangeInfo].current)
        assertEquals("−4.5 dB", slider[SemanticsProperties.StateDescription])
        compose.onNodeWithContentDescription(host.get().getString(R.string.balance)).set(-4f)
        assertEquals(-8, state.curve.balance)
        assertEquals(0, saves)
        assertTrue(starts.isEmpty())
        tap(R.string.media_eq_apply)
        row(R.string.media_eq_apply).assertIsOn()
        row(R.string.media_eq_player).assertIsDisplayed()
        compose.runOnIdle { publish(MediaStatus.ACTIVE) }
        row(R.string.media_eq_active).assertIsDisplayed()
        snapshot("media-curve-$design")
        tap(R.string.media_eq_match_left)
        assertEquals(-9, state.curve.level(12))
        tap(R.string.media_eq_center)
        assertEquals(0, state.curve.balance)
        tap(R.string.media_eq_save)
        assertEquals(state.curve, disk)
        row(R.string.media_eq_saved).assertExists()
        tap(R.string.media_eq_reset)
        assertTrue(state.curve.neutral)
        tap(R.string.att_undo)
        assertEquals(disk, state.curve)
        reconnect()
        row(R.string.media_eq_apply).assertIsOff()
        assertEquals(disk, state.curve)
        assertEquals(listOf(17L), starts)
        assertEquals(1, stops)
        assertEquals(1, saves)
    }

    @Test fun anImportCanBeCancelledAndTheResultIsNeverSavedWithoutConsent() {
        var reads = 0
        read = { reads++; shape }
        show(DesignSystem.Apple)
        tap(R.string.media_eq_apply)
        row(R.string.media_eq_import).assertIsNotEnabled()
        tap(R.string.media_eq_apply)
        tap(R.string.media_eq_import)
        row(R.string.media_eq_import_message).assertIsDisplayed()
        row(R.string.cancel).performClick()
        assertEquals(0, reads)
        tap(R.string.media_eq_import)
        confirm(R.string.media_eq_import)
        assertEquals(1, reads)
        assertEquals(shape, state.curve)
        row(R.string.media_eq_unsaved).assertExists()
        assertFalse(state.enabled)
        assertEquals(0, saves)
        tap(R.string.media_eq_flat_action)
        assertEquals(MediaCurve.flat, state.curve)
    }

    @Test fun resettingAnAbandonedPlayerKeepsTheCurveAndRejectsStaleFeedback() {
        disk = shape
        show()
        tap(R.string.media_eq_apply)
        val stale = publish
        tap(R.string.media_eq_player_reset)
        assertEquals(1, stops)
        assertEquals(listOf(17L, 17L), starts)
        compose.runOnIdle { stale(MediaStatus.ACTIVE) }
        row(R.string.media_eq_player).assertExists()
        compose.runOnIdle { publish(MediaStatus.ACTIVE) }
        row(R.string.media_eq_player_reset).assertDoesNotExist()
        assertEquals(shape, state.curve)
        assertTrue(state.enabled)
        assertEquals(0, saves)
    }

    @Test fun aLastMomentEnableOrEditCannotApplyAnImportedCurve() {
        read = {
            control.enable(target, true)
            shape
        }
        show()
        tap(R.string.media_eq_import)
        confirm(R.string.media_eq_import)
        assertTrue(state.enabled)
        assertEquals(MediaCurve.flat, state.curve)
        tap(R.string.media_eq_apply)
        compose.runOnIdle {
            read = {
                control.edit(target) { it.setBalance(13) }
                shape
            }
        }
        tap(R.string.media_eq_import)
        confirm(R.string.media_eq_import)
        assertFalse(state.enabled)
        assertEquals(MediaCurve.flat.setBalance(13), state.curve)
        assertEquals(0, saves)
    }

    @Test fun aReadCannotOverrideANewConnectionOrARevokedSetting() {
        val delayed = CompletableDeferred<MediaCurve?>()
        read = { delayed.await() }
        show()
        tap(R.string.media_eq_import)
        confirm(R.string.media_eq_import)
        row(R.string.att_reading).assertExists()
        row(R.string.media_eq_apply).assertIsNotEnabled()
        compose.runOnIdle { read = null }
        row(R.string.media_eq_import).assertDoesNotExist()
        assertEquals(MediaCurve.flat, state.curve)
        compose.runOnIdle { read = { delayed.await() } }
        tap(R.string.media_eq_import)
        confirm(R.string.media_eq_import)
        reconnect()
        delayed.complete(shape)
        compose.waitForIdle()
        assertEquals(MediaCurve.flat, state.curve)
        assertEquals(0, saves)
    }

    @Test fun savedCopiesNeedConfirmationAndAReconnectionDismissesTheDialog() {
        disk = shape
        show()
        tap(R.string.media_eq_reset)
        tap(R.string.eq_replace_curve)
        row(R.string.eq_local_copy).assertIsDisplayed()
        reconnect()
        row(R.string.eq_local_copy).assertDoesNotExist()
        assertEquals(shape, state.curve)
        assertEquals(0, saves)
        tap(R.string.media_eq_reset)
        tap(R.string.eq_replace_curve)
        confirm(R.string.eq_replace_curve)
        assertEquals(shape.reset(), disk)
        tap(R.string.media_eq_apply)
        tap(R.string.media_eq_delete)
        row(R.string.cancel).performClick()
        assertEquals(0, deletes)
        tap(R.string.media_eq_delete)
        confirm(R.string.media_eq_delete)
        assertEquals(1, deletes)
        assertEquals(1, stops)
        assertFalse(state.enabled)
        assertNull(disk)
        assertEquals(MediaCurve.flat, state.curve)
    }

    @Test fun readableDeleteAndRetryAfterALoadError() {
        disk = shape
        failDisk = true
        show()
        row(R.string.storage_load_failed).assertIsDisplayed()
        row(R.string.media_eq_apply).assertIsNotEnabled()
        tap(R.string.media_eq_delete)
        row(R.string.cancel).performClick()
        assertEquals(shape, disk)
        failDisk = false
        tap(R.string.storage_retry)
        assertEquals(shape, state.curve)
        assertTrue(starts.isEmpty())
        assertEquals(0, deletes)
    }

    @Test @Config(sdk = [37], qualifiers = "zh-rCN-w411dp-h890dp-night-hdpi")
    fun chineseDarkApplePreview() {
        disk = shape
        show(DesignSystem.Apple)
        band(4000).performClick()
        band(4000).assertIsSelected()
        snapshot("media-zh-apple")
        level(R.string.right, 4000).set(-5f)
        assertEquals(-10, state.curve.level(13))
        snapshot("media-zh-slider")
    }

    @Test @Config(sdk = [37], qualifiers = "de-w320dp-h600dp-hdpi")
    fun doubledGermanTextKeepsBandPickerAndConfirmationsReachable() {
        disk = shape
        show(DesignSystem.Material, 2f)
        snapshot("media-de-2x-top")
        band(8000).performScrollTo().assertIsDisplayed().performClick()
        band(8000).assertIsSelected()
        snapshot("media-de-2x-bands")
        level(R.string.left, 8000).set(-9.5f)
        assertEquals(-19, state.curve.level(7))
        snapshot("media-de-2x-slider")
        tap(R.string.media_eq_delete)
        compose.onNode(isDialog()).saveSnapshot("media-de-2x-confirm")
        confirm(R.string.media_eq_delete)
        assertEquals(1, deletes)
    }

    @Test fun theTwoEqualizersRemainIndependentOnOlderCapabilities() {
        var device = 0
        var media = 0
        var firmware by mutableStateOf(false)
        render {
            AudioSettings(
                adaptiveVolumeCapability = false, conversationAwarenessCapability = false,
                loudSoundReductionCapability = false, customEqCapability = firmware,
                adaptiveVolumeChecked = false, onAdaptiveVolumeCheckedChange = {},
                conversationAwarenessChecked = false, onConversationAwarenessCheckedChange = {},
                loudSoundReductionChecked = false, loudSoundReady = false, onLoudSoundReductionCheckedChange = {},
                navigateToEqualizer = { device++ }, navigateToMediaEqualizer = { media++ },
                vendorIdHook = false, isPremium = false
            )
        }
        row(R.string.equalizer).assertDoesNotExist()
        row(R.string.media_eq).assertIsDisplayed().performClick()
        compose.runOnIdle { firmware = true }
        row(R.string.equalizer).assertIsDisplayed().performClick()
        assertEquals(1, media)
        assertEquals(1, device)
    }
}
