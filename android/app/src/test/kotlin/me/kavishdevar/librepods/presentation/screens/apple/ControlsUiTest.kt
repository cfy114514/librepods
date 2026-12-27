package me.kavishdevar.librepods.presentation.screens.apple

import me.kavishdevar.librepods.presentation.saveSnapshot
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import me.kavishdevar.librepods.database.Converters
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.geometry.Offset
import me.kavishdevar.librepods.presentation.components.primitives.StyledToggle
import androidx.compose.ui.test.assertHasClickAction
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import android.provider.Settings
import android.content.pm.PackageManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import me.kavishdevar.librepods.services.requiredBluetoothPermissions
import android.net.Uri
import android.content.ContextWrapper
import android.content.Intent
import android.content.ActivityNotFoundException
import me.kavishdevar.librepods.presentation.screens.settings.IssueFormChoices
import me.kavishdevar.librepods.presentation.screens.settings.IssueDetails
import me.kavishdevar.librepods.presentation.screens.settings.issueForm
import me.kavishdevar.librepods.presentation.screens.settings.openContactIntent
import me.kavishdevar.librepods.utils.androidSdkLabel
import me.kavishdevar.librepods.presentation.screens.onboarding.OnboardingScreen
import me.kavishdevar.librepods.presentation.screens.onboarding.scrollPolicyTo
import me.kavishdevar.librepods.utils.hasCompatibilityOverride
import me.kavishdevar.librepods.core.utils.PostureTracker
import me.kavishdevar.librepods.core.utils.HeadTracking
import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
import me.kavishdevar.librepods.presentation.screens.settings.TroubleshootingScreen
import me.kavishdevar.librepods.presentation.screens.settings.SupportReport
import me.kavishdevar.librepods.data.HealthBackgroundPolicy
import me.kavishdevar.librepods.repository.LoadStatus
import me.kavishdevar.librepods.core.devices.CameraGesture
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextReplacement
import me.kavishdevar.librepods.presentation.screens.live.LiveListenScreen
import me.kavishdevar.librepods.presentation.screens.live.LiveTranslationScreen
import me.kavishdevar.librepods.translation.TranslationPair
import me.kavishdevar.librepods.translation.TranslationOutput
import me.kavishdevar.librepods.translation.TranslationLine
import me.kavishdevar.librepods.translation.LiveTranslationController
import me.kavishdevar.librepods.audio.CapturePhase
import me.kavishdevar.librepods.audio.LiveListenController
import me.kavishdevar.librepods.presentation.activities.WidgetDevicePickerContent
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import android.Manifest
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import org.robolectric.Shadows.shadowOf
import me.kavishdevar.librepods.services.hasBluetoothAccess
import me.kavishdevar.librepods.presentation.screens.onboarding.PermissionsPage
import androidx.compose.ui.test.onRoot
import org.robolectric.internal.bytecode.InstrumentationConfiguration
import org.junit.runners.model.FrameworkMethod
import android.bluetooth.BluetoothManager
import android.os.Build
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.presentation.components.apple.BatterySummary
import me.kavishdevar.librepods.presentation.TestAppleSettings
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.ConnectionState
import org.robolectric.RuntimeEnvironment
import me.kavishdevar.librepods.core.data.audio.MicrophoneState
import me.kavishdevar.librepods.core.data.recording.RecordingError
import me.kavishdevar.librepods.core.data.recording.RecordingState
import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.onNodeWithContentDescription
import me.kavishdevar.librepods.presentation.components.apple.NoiseControlSettings
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.aacp.types.CustomEq
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.components.apple.ConversationControls
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import me.kavishdevar.librepods.presentation.screens.DeviceListGuide
import me.kavishdevar.librepods.presentation.screens.DeviceListPrompt
import me.kavishdevar.librepods.presentation.viewmodel.AppleUiState
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Both Android SDK sandboxes run in one JVM. Only share the stateless JNI entry points with
// the parent loader, so it owns the host library once. Android objects stay in their sandbox.
class ControlsTestRunner(testClass: Class<*>) : RobolectricTestRunner(testClass) {
    override fun createClassLoaderConfig(method: FrameworkMethod): InstrumentationConfiguration =
        InstrumentationConfiguration.Builder(super.createClassLoaderConfig(method))
            // Robolectric 4.18 keys the sandbox cache on class exclusions but ignores package
            // exclusions. Use exact names so a standard runner cannot donate its class loader.
            .doNotAcquirePackage("me.kavishdevar.librepods.data.Native")
            .doNotAcquireClass("me.kavishdevar.librepods.data.NativeBatteryIdentity")
            .doNotAcquireClass("me.kavishdevar.librepods.bluetooth.NativeAacp")
            .doNotAcquireClass("me.kavishdevar.librepods.utils.NativeCameraShortcut")
            .doNotAcquireClass("me.kavishdevar.librepods.utils.NativeConversationVolume")
            .doNotAcquireClass("me.kavishdevar.librepods.utils.NativeSleepTimer")
            .build()
}

@RunWith(ControlsTestRunner::class)
@Config(sdk = [33, 37], application = Application::class, qualifiers = "w390dp-h840dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ControlsUiTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var controller: ActivityController<ComponentActivity>

    private fun render(system: DesignSystem = DesignSystem.Material, content: @Composable () -> Unit) {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller.get().setContent {
            LibrePodsTheme(design = Design(system = system), content = content)
        }
        compose.waitForIdle()
    }

    @After fun cleanup() {
        if (::controller.isInitialized) controller.pause().stop().destroy()
    }

    @Test
    @Config(qualifiers = "zh-rCN-w390dp-h840dp-xxhdpi")
    fun chineseDevicePageInAppleTheme() = checkPage(DesignSystem.Apple)

    @Test
    @Config(qualifiers = "zh-rCN-w390dp-h840dp-xxhdpi")
    fun chineseDevicePageInMaterialTheme() = checkPage(DesignSystem.Material)

    private fun checkPage(system: DesignSystem) {
        val context = RuntimeEnvironment.getApplication()
        val adapter = context.getSystemService(BluetoothManager::class.java).adapter
        val peer = adapter.getRemoteDevice("00:11:22:33:44:55")
        val device = AppleDevice(context, adapter, peer, ConnectionState.DISCONNECTED)
        fun charge(component: BatteryComponent, level: Int) =
            Battery(component, level, BatteryStatus.NOT_CHARGING, BatterySource.AACP, 1_000)
        val state = AppleUiState(
            metadata = AppleMetadata(name = "AirPods Pro 3", model = AirPodsModel.AIRPODS_PRO_3, version3 = "9A348"),
            state = AppleState(
                battery = setOf(
                    charge(BatteryComponent.LEFT, 87),
                    charge(BatteryComponent.RIGHT, 83),
                    charge(BatteryComponent.CASE, 56)
                ),
                controlStates = mapOf(ControlCommandIdentifier.LISTENING_MODE to byteArrayOf(2))
            )
        )
        var writes = 0
        try {
            render(system) {
                TestAppleSettings(state, device, onWrite = { writes++ })
            }
            val activity = controller.get()
            compose.onNodeWithText(activity.getString(R.string.battery_history_title)).assertIsDisplayed()
            compose.onNodeWithText(activity.resources.getQuantityString(R.plurals.battery_history_range, 7, 7)).assertIsDisplayed()
            snapshot("device-$system")
            compose.onNodeWithText(activity.getString(R.string.scene_presets_title))
                .performScrollTo().assertIsDisplayed().performClick()
            compose.onNodeWithText(activity.getString(R.string.scene_manual_explanation)).assertIsDisplayed()
            compose.runOnIdle { assertEquals(0, writes) }
        } finally {
            device.aacp.stopMonitoring()
        }
    }

    private fun snapshot(name: String) = compose.onRoot().saveSnapshot(name)

    @Test
    @Config(qualifiers = "zh-rCN-w390dp-h840dp-xxhdpi")
    fun postureRequiresAnExplicitBaselineAndClearsWhenPreviewStops() {
        val head = HeadTracking()
        val packet = ByteArray(9 + 49).apply {
            this[9] = 3
            this[9 + 36] = 4 // one g along the first axis
        }
        assertTrue(head.updateFromPayload(packet))
        var now = 0L
        val tracker = PostureTracker { now }
        val upright = requireNotNull(head.motionReport.value)
        val bent = upright.copy(filteredAcceleration = listOf(0.866f, 0f, 0.5f))
        tracker.evaluatePosture(upright)
        render(DesignSystem.Apple) { Column { PostureFeedback(tracker) } }
        val activity = controller.get()
        compose.onNodeWithText(activity.getString(R.string.posture_ready)).assertIsDisplayed()
        compose.onNodeWithText(activity.getString(R.string.posture_calibrate)).performClick()
        compose.onNodeWithText(activity.getString(R.string.posture_monitoring)).assertIsDisplayed()
        compose.runOnIdle {
            repeat(11) {
                now += 500L
                tracker.evaluatePosture(bent)
            }
        }
        val reminder = activity.getString(R.string.posture_hint)
        compose.onNodeWithText(reminder).assertIsDisplayed()
        compose.onNodeWithText(activity.getString(R.string.posture_recalibrate)).performClick()
        compose.onNodeWithText(reminder).assertDoesNotExist()
        compose.runOnIdle { tracker.reset() }
        compose.onNodeWithText(activity.getString(R.string.posture_recalibrate)).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "zh-rCN-w390dp-h840dp-xxhdpi")
    fun heartHistoryShowsReadingsAndRequiresConfirmationBeforeClearing() {
        val actions = mutableListOf<String>()
        render(DesignSystem.Apple) {
            Column {
                HeartRateHistory(
                    enabled = true,
                    samples = listOf(73, 77, 69).map { HeartRateSample(it, kotlin.time.Instant.fromEpochMilliseconds(0)) },
                    onEnabledChange = { actions += "local:$it" },
                    onClear = { actions += "clear" }
                )
            }
        }
        val activity = controller.get()
        compose.onNodeWithText(activity.resources.getQuantityString(R.plurals.hrm_history_summary, 3, 3, 73)).assertIsDisplayed()
        compose.onNodeWithText(activity.getString(R.string.hrm_history_detail, 69, 77)).assertIsDisplayed()
        val clear = activity.getString(R.string.hrm_history_clear)
        compose.onNodeWithText(clear).performClick()
        compose.onNodeWithText(activity.getString(R.string.cancel)).performClick()
        compose.runOnIdle { assertEquals(emptyList<String>(), actions) }
        compose.onNodeWithText(clear).performClick()
        compose.onNodeWithText(activity.getString(R.string.hrm_history_clear_action)).performClick()
        compose.runOnIdle { assertEquals(listOf("local:false", "clear"), actions) }
    }

    @Test fun renameRequiresExplicitSaveAndCanRetryAfterFailedWrite() {
        val writes = mutableListOf<String>()
        render {
            RenameEditor("Original", true, null) { name ->
                writes += name
                writes.size > 1
            }
        }
        val activity = controller.get()
        val save = activity.getString(R.string.rename_save)
        compose.onNodeWithText(save).assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextReplacement("听".repeat(86))
        compose.onNodeWithText(activity.getString(R.string.rename_too_long)).assertIsDisplayed()
        compose.onNodeWithText(save).assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextReplacement("工作 🎧")
        compose.runOnIdle { assertEquals(emptyList<String>(), writes) }
        compose.onNodeWithText(save).performClick()
        compose.onNodeWithText(activity.getString(R.string.rename_failed)).assertIsDisplayed()
        compose.onNodeWithText(save).performClick()
        compose.onNodeWithText(activity.getString(R.string.rename_sent)).assertIsDisplayed()
        compose.onNodeWithText(save).assertIsNotEnabled()
        compose.runOnIdle { assertEquals(listOf("工作 🎧", "工作 🎧"), writes) }
    }

    @Test fun materialRecorderRequiresUserActionAndShowsElapsedAudio() = checkRecorder(DesignSystem.Material)

    @Test fun appleRecorderRequiresUserActionAndShowsElapsedAudio() = checkRecorder(DesignSystem.Apple)

    private fun checkRecorder(system: DesignSystem) {
        val state = mutableStateOf(AppleState())
        val samples = kotlinx.coroutines.flow.MutableStateFlow(MicrophoneState())
        var starts = 0
        var stops = 0
        render(system) {
            RecordingScreen(
                status = state.value.recordingState,
                samples = samples,
                navigateBack = null,
                recordings = emptyList(),
                connected = true,
                startRecording = { starts++ },
                stopRecording = { stops++ }
            )
        }
        val activity = controller.get()
        compose.onNodeWithText(activity.getString(R.string.recorder_empty)).assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, starts) }
        compose.onNodeWithText(activity.getString(R.string.recorder_start)).performClick()
        compose.runOnIdle {
            assertEquals(1, starts)
            state.value = state.value.copy(recordingState = RecordingState(isRecording = true))
        }
        compose.onNodeWithText(activity.getString(R.string.recorder_wait)).assertIsDisplayed()
        compose.runOnIdle {
            samples.value = MicrophoneState(
                isActive = true, packetsReceived = 123, durationMs = 65_432, level = .6f
            )
        }
        compose.onNodeWithText("01:05").assertIsDisplayed()
        compose.onNodeWithText(activity.getString(R.string.recorder_stop)).performClick()
        compose.runOnIdle {
            assertEquals(1, stops)
            state.value = AppleState(recordingState = RecordingState(error = RecordingError.STORAGE))
        }
        compose.onNodeWithText(activity.getString(R.string.recorder_storage_failed)).assertIsDisplayed()
        compose.onNodeWithText(activity.getString(R.string.recorder_start)).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "zh-rCN-w390dp-h840dp-xxhdpi")
    fun liveListenChangingGainDoesNotAcquireTheMicrophone() {
        val context = RuntimeEnvironment.getApplication()
        val adapter = context.getSystemService(BluetoothManager::class.java).adapter
        val peer = adapter.getRemoteDevice("00:11:22:33:44:55")
        val device = AppleDevice(context, adapter, peer, ConnectionState.DISCONNECTED)
        val address = MacAddress(peer.address)
        try {
            render(DesignSystem.Apple) {
                LiveListenScreen(address, mapOf(address to device), null)
            }
            compose.onNodeWithText(address.toRedactedString()).performScrollTo().assertIsDisplayed()
            snapshot("live-listen")
            compose.onNodeWithText("0.5×").performScrollTo().performClick()
            compose.runOnIdle {
                assertEquals(0.5f, LiveListenController.gain)
                assertEquals(CapturePhase.IDLE, LiveListenController.state.value.phase)
            }
        } finally {
            device.aacp.stopMonitoring()
            LiveListenController.gain = 1f
        }
    }

    @Test fun liveTranslationWithNoModelsCanRefreshAndNeverStartsByItself() {
        val installed = listOf(TranslationPair("en", "zh"), TranslationPair("zh", "en"))
        var available = emptyList<TranslationPair>()
        render { LiveTranslationScreen(null, emptyMap(), null) { available } }
        val activity = controller.get()
        fun node(id: Int) = compose.onNodeWithText(activity.getString(id))
        node(R.string.translation_no_translator).performScrollTo().assertIsDisplayed()
        node(R.string.translation_swap).assertDoesNotExist()
        available = installed
        node(R.string.translation_refresh).performScrollTo().performClick()
        node(R.string.translation_swap).performScrollTo().performClick()
        node(R.string.translation_speaker_warning).assertDoesNotExist()
        node(R.string.translation_output_speaker).performScrollTo().performClick()
        node(R.string.translation_speaker_warning).performScrollTo().assertIsDisplayed()
        node(R.string.translation_output_airpods).performScrollTo().performClick()
        node(R.string.live_listen_no_headphones).performScrollTo().assertIsDisplayed()
        node(R.string.translation_output_captions).performScrollTo().performClick()
        node(R.string.live_listen_no_headphones).assertDoesNotExist()
        assertEquals(CapturePhase.IDLE, LiveTranslationController.state.value.phase)
    }

    @Test
    @Config(qualifiers = "zh-rCN-w390dp-h840dp-xxhdpi")
    fun liveTranslationShowsThenClearsCompletedSubtitles() {
        val sessions = LiveTranslationController.sessions
        val pair = TranslationPair("en", "zh")
        val session = sessions.begin(pair, TranslationOutput.CAPTIONS)!!
        sessions.listening(session)
        sessions.addLine(session, TranslationLine(1, "Good morning", "早上好"))
        try {
            render(DesignSystem.Apple) { LiveTranslationScreen(null, emptyMap(), null) { listOf(pair) } }
            val activity = controller.get()
            val clear = activity.getString(R.string.translation_clear)
            compose.onNodeWithText(clear).assertDoesNotExist()
            compose.onNodeWithText("早上好").assertIsDisplayed()
            snapshot("live-translation")
            compose.runOnIdle {
                sessions.stop(session)
                sessions.finish(session)
            }
            compose.onNodeWithText(clear).performScrollTo().performClick()
            compose.onNodeWithText("早上好").assertDoesNotExist()
            compose.onNodeWithText("Good morning").assertDoesNotExist()
        } finally {
            sessions.stop(session)
            sessions.finish(session)
            sessions.clearTranscript()
        }
    }

    @Test
    @Config(qualifiers = "zh-rCN-w390dp-h840dp-xxhdpi")
    fun cameraRemoteRequiresExplicitSelectionAndValidatesThePackage() {
        val settings = mutableStateOf(AppleSettings())
        var edits = 0
        render(DesignSystem.Apple) {
            CameraControlScreen(settings.value, { change ->
                settings.value = change(settings.value)
                edits++
            }, null)
        }
        val activity = controller.get()
        fun node(id: Int) = compose.onNodeWithText(activity.getString(id))
        assertEquals(0, edits)
        assertEquals(CameraGesture.OFF, settings.value.cameraGesture)
        node(R.string.press_once).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(CameraGesture.SINGLE_PRESS, settings.value.cameraGesture) }
        compose.onNode(hasSetTextAction()).performScrollTo().performTextReplacement("bad package")
        node(R.string.camera_package_invalid).performScrollTo().assertIsDisplayed()
        node(R.string.camera_save_package).assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextReplacement("net.sourceforge.opencamera")
        node(R.string.camera_save_package).performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(2, edits)
            assertEquals("net.sourceforge.opencamera", settings.value.cameraPackage)
        }
    }

    @Test fun materialSleepTimerValidatesDurationAndTarget() = exerciseTimer(DesignSystem.Material)

    @Test fun appleSleepTimerValidatesDurationAndTarget() = exerciseTimer(DesignSystem.Apple)

    private fun exerciseTimer(system: DesignSystem) {
        val active = mutableStateOf<Int?>(null)
        val modes = mutableStateOf(listOf(3, 4, 2))
        var last = 0
        render(system) {
            SleepTimerScreen(
                modes = modes.value,
                summary = active.value?.let { "Timer armed" },
                savedMode = active.value,
                busy = false, failed = false,
                onStart = { minutes, mode -> last = minutes; active.value = mode },
                onCancel = { active.value = null },
                navigateBack = null
            )
        }
        val activity = controller.get()
        fun node(id: Int) = compose.onNodeWithText(activity.getString(id))
        node(R.string.off).assertDoesNotExist()
        val input = compose.onNode(hasSetTextAction())
        input.performScrollTo().performTextReplacement("1441")
        node(R.string.sleep_timer_range).assertExists()
        node(R.string.sleep_timer_starts).assertIsNotEnabled()
        input.performTextReplacement("1440")
        node(R.string.adaptive).performScrollTo().performClick()
        compose.runOnIdle { modes.value = listOf(3, 2) }
        node(R.string.adaptive).assertDoesNotExist()
        node(R.string.sleep_timer_starts).assertIsNotEnabled()
        node(R.string.transparency).performScrollTo().performClick()
        node(R.string.sleep_timer_starts).performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(1440, last)
            assertEquals(3, active.value)
        }
        node(R.string.sleep_timer_replace).assertExists()
        node(R.string.sleep_timer_cancel).performScrollTo().performClick()
        compose.runOnIdle { assertNull(active.value) }
        node(R.string.sleep_timer_cancel).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "zh-rCN-w390dp-h840dp-xxhdpi")
    fun supportReportWorksWithoutAServiceAndExportsOnlyAfterReview() {
        val report = SupportReport(37, true, true, true, HealthBackgroundPolicy.UNKNOWN, false,
            null, LoadStatus.READY, emptyList())
        var saved: String? = null
        var starts = 0
        render {
            TroubleshootingScreen(report, false, false, false, null, {}, {}, { starts++ }) { saved = it }
        }
        val activity = controller.get()
        compose.onNodeWithText(activity.getString(R.string.support_service)).assertIsDisplayed()
        assertEquals(0, starts)
        assertNull(saved)
        compose.onNodeWithText(activity.getString(R.string.support_service_start)).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, starts) }
        compose.onNodeWithText(report.text()).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(activity.getString(R.string.support_save)).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(report.text(), saved) }
    }

    @Test fun batteryWidgetCanReturnToAutomaticAfterThePinnedDeviceIsGone() {
        val pin = mutableStateOf<MacAddress?>(MacAddress("00:11:22:33:44:55"))
        var saved = false
        render {
            WidgetDevicePickerContent(
                battery = true, devices = emptyMap(), pickedDevice = pin.value, saving = false,
                onDevicePicked = { pin.value = it }, onDoneClicked = { saved = true }, onCancelClicked = {}
            )
        }
        val activity = controller.get()
        compose.onNodeWithText(activity.getString(R.string.widget_done)).assertIsNotEnabled()
        compose.onNodeWithText(activity.getString(R.string.widget_auto)).performScrollTo().performClick()
        compose.onNodeWithText(activity.getString(R.string.widget_done)).assertIsEnabled().performClick()
        compose.runOnIdle {
            assertNull(pin.value)
            assertTrue(saved)
        }
    }

    @Test fun listeningWidgetNeverOffersAnAutomaticCommandTarget() {
        render {
            WidgetDevicePickerContent(
                battery = false, devices = emptyMap(), pickedDevice = null, saving = false,
                onDevicePicked = {}, onDoneClicked = {}, onCancelClicked = {}
            )
        }
        val activity = controller.get()
        compose.onNodeWithText(activity.getString(R.string.widget_auto)).assertDoesNotExist()
        compose.onNodeWithText(activity.getString(R.string.widget_no_devices)).assertIsDisplayed()
    }

    @Test fun issueFormWaitsForExplicitSelectionAndOffersBlankForm() {
        val opened = mutableListOf<Uri>()
        var cancelled = false
        render { IssueFormChoices({ opened += it }, { cancelled = true }) }
        fun click(label: Int) = compose.onNodeWithText(controller.get().getString(label))
            .performScrollTo().assertIsDisplayed().performClick()
        click(R.string.cancel)
        compose.runOnIdle {
            assertTrue(cancelled)
            assertTrue(opened.isEmpty())
        }

        click(R.string.issue_open_blank)
        compose.runOnIdle {
            val url = opened.single()
            assertEquals("https", url.scheme)
            assertEquals("github.com", url.host)
            assertEquals("/kavishdevar/librepods/issues/new", url.path)
            assertEquals(setOf("template"), url.queryParameterNames)
            assertEquals("01-bug-report-android.yml", url.getQueryParameter("template"))
        }
        click(R.string.issue_include_details)
        compose.runOnIdle {
            assertEquals(2, opened.size)
            assertEquals(issueForm(IssueDetails()), opened.last())
            assertEquals(5, opened.last().queryParameterNames.size)
        }
    }

    @Test fun issueFormKeepsDeviceTextInsideItsOwnField() {
        val details = IssueDetails("1.2 & 3", "手机 + a&b#test?x", "id (ref+abc)", "Built from source")
        val uri = issueForm(details)
        assertEquals(details.device, uri.getQueryParameter("device"))
        assertEquals(details.android, uri.getQueryParameter("android-version"))
        assertEquals(details.version, uri.getQueryParameter("app-version"))
        assertEquals(details.source, uri.getQueryParameter("app-source"))
        assertNull(uri.fragment)
    }

    @Test fun issueFormReportsWhenNoContactHandlerIsAvailable() {
        val missing = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun startActivity(intent: Intent) { throw ActivityNotFoundException() }
        }
        assertFalse(missing.openContactIntent(Intent(Intent.ACTION_SENDTO), R.string.contact_email_unavailable))
    }

    @Test fun onboardingExplainsCompatibilityAndHonorsBothBackActions() {
        val app = RuntimeEnvironment.getApplication()
        val preferences = app.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE)
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        shadowOf(app).denyPermissions(Manifest.permission.BLUETOOTH_SCAN)
        render { OnboardingScreen { fail("Continued without scan permission") } }
        val activity = controller.get()
        fun icon(label: Int) = compose.onNodeWithContentDescription(activity.getString(label))
        fun text(label: Int) = compose.onNodeWithText(activity.getString(label))
        icon(R.string.onboarding_read_privacy).assertIsDisplayed().performClick()

        assertEquals(Build.VERSION.SDK_INT.toString(), androidSdkLabel().substringBefore('.'))
        val needsOverride = Build.VERSION.SDK_INT < 37
        for (systemBack in listOf(false, true)) {
            assertFalse(hasCompatibilityOverride(preferences))
            if (!needsOverride || !systemBack) {
                compose.scrollPolicyTo(activity.getString(R.string.i_agree)).assertIsDisplayed().performClick()
            }
            if (needsOverride) {
                text(R.string.bypass_compatibility_check).performScrollTo().assertIsDisplayed().performClick()
            }
            icon(R.string.permissions_continue).assertIsNotEnabled()
            assertEquals(needsOverride, hasCompatibilityOverride(preferences))
            if (systemBack) compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
            else icon(R.string.back).performClick()
            if (needsOverride) {
                text(R.string.bypass_compatibility_check).performScrollTo().assertIsDisplayed()
            } else {
                compose.scrollPolicyTo(activity.getString(R.string.i_agree)).assertIsDisplayed()
            }
            assertFalse(hasCompatibilityOverride(preferences))
        }
    }

    @Test
    @Config(qualifiers = "w640dp-h320dp-land-xhdpi")
    fun onboardingCanOpenThePolicyInLandscape() {
        render { OnboardingScreen { fail("Continued without onboarding") } }
        val activity = controller.get()
        compose.onNodeWithContentDescription(activity.getString(R.string.onboarding_read_privacy))
            .performScrollTo().assertIsDisplayed().performClick()
        compose.scrollPolicyTo(activity.getString(R.string.i_agree)).assertIsDisplayed()
    }

    @Test fun onboardingOnlyWarnsAboutCompatibilityWhenPairing() {
        val prompt = mutableStateOf(DeviceListPrompt.LOADING)
        val warn = mutableStateOf(true)
        render { DeviceListGuide(prompt.value, warn.value) {} }
        val message = controller.get().getString(R.string.compatibility_check_bypassed)
        for (next in DeviceListPrompt.entries) {
            compose.runOnIdle { prompt.value = next }
            if (next == DeviceListPrompt.PAIR) compose.onNodeWithText(message).assertIsDisplayed()
            else compose.onNodeWithText(message).assertDoesNotExist()
        }
        compose.runOnIdle { warn.value = false }
        compose.onNodeWithText(message).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "zh-rCN-w390dp-h840dp-xxhdpi")
    fun proximityRulesKeepOtherCallsProtectedInApple() = checkCallSwitching(DesignSystem.Apple)

    @Test
    @Config(qualifiers = "zh-rCN-w390dp-h840dp-xxhdpi")
    fun proximityRulesKeepOtherCallsProtectedInMaterial() = checkCallSwitching(DesignSystem.Material)

    private fun checkCallSwitching(system: DesignSystem) {
        // An empty CBOR map represents settings written before either call rule existed.
        val original = Converters.bytesToAppleSettings(byteArrayOf(0xa0.toByte()))
        assertFalse(original.connectOnPhoneWhenAccessoryCall || original.connectOnMediaWhenAccessoryCall)
        val settings = mutableStateOf(original)
        render(system) {
            ProxConnectSettingsScreen({}, settings.value) { update -> settings.value = update(settings.value) }
        }
        val activity = controller.get()
        fun option(label: Int) = compose.onNodeWithText(activity.getString(label)).performScrollTo()
        option(R.string.prox_call_phone).assertIsNotSelected().performClick()
        option(R.string.prox_call_phone).assertIsSelected()
        option(R.string.prox_call_media).assertIsNotSelected().assertIsDisplayed()
        snapshot("proximity-$system")
        option(R.string.prox_call_media).performClick()
        option(R.string.prox_call_media).assertIsSelected()
        option(R.string.prox_call_phone).assertIsSelected().performClick()
        compose.runOnIdle {
            val loaded = Converters.bytesToAppleSettings(Converters.appleSettingsToBytes(settings.value))
            assertEquals(original.copy(connectOnMediaWhenAccessoryCall = true), loaded)
        }
    }

    @Test fun switchDragSendsOneChangeEvenBeforeTheDeviceConfirms() {
        val writes = mutableListOf<Boolean>()
        render(DesignSystem.Apple) {
            StyledToggle(label = "Bluetooth control", checked = false, onCheckedChange = { writes += it })
        }
        compose.onNodeWithText("Bluetooth control").performTouchInput {
            swipe(Offset(right - 58.dp.toPx(), centerY), Offset(right - 4.dp.toPx(), centerY), 320)
        }
        compose.runOnIdle { assertEquals(listOf(true), writes) }
    }

    @Test fun switchCancelledUnchangedAndDisabledDragsNeverWrite() {
        val writes = mutableListOf<Boolean>()
        val enabled = mutableStateOf(true)
        render(DesignSystem.Apple) {
            StyledToggle(label = "Test switch", enabled = enabled.value, onCheckedChange = { writes += it })
        }
        val row = compose.onNodeWithText("Test switch")
        row.performTouchInput {
            down(Offset(right - 58.dp.toPx(), centerY))
            moveTo(Offset(right - 4.dp.toPx(), centerY), 160)
            cancel()
        }
        row.performTouchInput {
            val start = Offset(right - 58.dp.toPx(), centerY)
            down(start)
            moveTo(Offset(right - 4.dp.toPx(), centerY), 120)
            moveTo(start, 120)
            up()
        }
        compose.runOnIdle { enabled.value = false }
        row.assertIsNotEnabled().performTouchInput {
            swipe(Offset(right - 58.dp.toPx(), centerY), Offset(right - 4.dp.toPx(), centerY), 250)
        }
        compose.runOnIdle { assertEquals(emptyList<Boolean>(), writes) }
    }

    @Test fun switchRowUsesTheCurrentStateInApple() = checkSwitchActions(DesignSystem.Apple)

    @Test fun switchRowUsesTheCurrentStateInMaterial() = checkSwitchActions(DesignSystem.Material)

    private fun checkSwitchActions(system: DesignSystem) {
        val active = mutableStateOf(true)
        val checked = mutableStateOf(false)
        val writes = mutableListOf<Boolean>()
        render(system) {
            StyledToggle(
                label = "Control", checked = checked.value, enabled = active.value,
                onCheckedChange = {
                    writes += it
                    checked.value = it
                }
            )
        }
        val row = compose.onNodeWithText("Control")
        row.assertIsOff().performClick()
        row.assertIsOn().performClick()
        compose.runOnIdle { active.value = false }
        row.assertIsOff().assertIsNotEnabled()
        compose.runOnIdle { assertEquals(listOf(true, false), writes) }
    }

    @Test fun styledListUpdatesRowsAndActionsInMaterial() = checkDynamicList(DesignSystem.Material)

    @Test fun styledListUpdatesRowsAndActionsInApple() = checkDynamicList(DesignSystem.Apple)

    private fun checkDynamicList(system: DesignSystem) {
        val enabled = mutableStateOf(false)
        val clicks = mutableListOf<Boolean>()
        render(system) {
            StyledList {
                val current = enabled.value
                styledListItem(contentText = "always", onClick = { clicks += current })
                if (current) styledListItem(contentText = "sometimes", onClick = {})
            }
        }
        for (show in listOf(false, true, false, true)) {
            compose.runOnIdle { enabled.value = show }
            if (show) compose.onNodeWithText("sometimes").assertIsDisplayed()
            else compose.onNodeWithText("sometimes").assertDoesNotExist()
            compose.onNodeWithText("always").assertHasClickAction().performClick()
        }
        compose.runOnIdle { assertEquals(listOf(false, true, false, true), clicks) }
    }

    @Test fun setupDeniedBluetoothStopsOptionalPromptsAndOffersAppSettings() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).denyPermissions(
            Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.POST_NOTIFICATIONS
        )
        render { PermissionsPage({}, { fail("Continued without Bluetooth access") }) }
        val activity = controller.get()
        val settings = activity.getString(R.string.permission_open_settings)
        compose.onNodeWithText(settings).assertDoesNotExist()
        compose.onNodeWithText(activity.getString(R.string.bluetooth)).assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.StateDescription, activity.getString(R.string.permission_not_granted)
            )
        )
        compose.onNodeWithText(activity.getString(R.string.permissions_grant_all)).performScrollTo().performClick()
        compose.runOnIdle {
            val request = checkNotNull(shadowOf(activity).lastRequestedPermission)
            assertEquals(requiredBluetoothPermissions, request.requestedPermissions.toList())
            activity.onRequestPermissionsResult(
                request.requestCode, request.requestedPermissions,
                IntArray(request.requestedPermissions.size) { PackageManager.PERMISSION_DENIED }
            )
        }
        compose.onNodeWithContentDescription(activity.getString(R.string.permissions_continue)).assertIsNotEnabled()
        compose.onNodeWithText(settings).performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(requiredBluetoothPermissions, shadowOf(activity).lastRequestedPermission.requestedPermissions.toList())
            val opened = shadowOf(activity).nextStartedActivity
            assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, opened.action)
            assertEquals("package:${activity.packageName}", opened.dataString)
            controller.pause()
            shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
            controller.resume()
        }
        compose.onNodeWithText(settings).assertDoesNotExist()
        compose.onNodeWithContentDescription(activity.getString(R.string.permissions_continue)).assertIsEnabled()
    }

    @Test fun setupContinuesWithConnectAndScanAlone() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).denyPermissions(
            Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.ANSWER_PHONE_CALLS,
            Manifest.permission.READ_PHONE_STATE, Manifest.permission.BLUETOOTH_ADVERTISE
        )
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        assertTrue(app.hasBluetoothAccess())
        var continued = false
        render { PermissionsPage({}, { continued = true }) }
        val activity = controller.get()
        compose.onNodeWithText(activity.getString(R.string.bluetooth)).assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.StateDescription, activity.getString(R.string.permission_granted)
            )
        )
        compose.onNodeWithContentDescription(activity.getString(R.string.permissions_continue))
            .assertIsEnabled().performClick()
        compose.runOnIdle { assertTrue(continued) }
    }

    @Test fun setupRequiresBothConnectAndScan() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        shadowOf(app).denyPermissions(Manifest.permission.BLUETOOTH_SCAN)
        assertFalse(app.hasBluetoothAccess())
        render { PermissionsPage({}, { fail("Onboarding advanced without scan access") }) }
        compose.onNodeWithContentDescription(controller.get().getString(R.string.permissions_continue))
            .assertIsNotEnabled()
    }

    @Test fun pairingGuideShowsTheRightRecoveryActionForEachState() {
        val prompt = mutableStateOf(DeviceListPrompt.LOADING)
        val actions = mutableListOf<DeviceListPrompt>()
        render { DeviceListGuide(prompt.value) { actions += prompt.value } }
        val activity = controller.get()
        compose.onNodeWithText(activity.getString(R.string.devices_loading)).assertIsDisplayed()
        compose.onNodeWithText(activity.getString(R.string.devices_settings)).assertDoesNotExist()
        for (case in DeviceListPrompt.entries.filter { it.button != null }) {
            compose.runOnIdle { prompt.value = case }
            compose.onNodeWithText(activity.getString(case.title)).assertIsDisplayed()
            compose.onNodeWithText(activity.getString(checkNotNull(case.button))).assertIsDisplayed().performClick()
            compose.runOnIdle { assertEquals(case, actions.last()) }
        }
    }

    @Test fun openingEqualizerDoesNotWriteAndResetSendsOneChange() {
        val writes = mutableListOf<Triple<Int, Int, Int>>()
        val state = AppleUiState(state = AppleState(customEq = CustomEq(2, 10, 67, 90)))
        render {
            EqualizerScreen(state, null, {}, { low, mid, high -> writes += Triple(low, mid, high) }, 1L)
        }
        compose.mainClock.advanceTimeBy(500)
        compose.runOnIdle { assertTrue("Opening the equalizer wrote $writes", writes.isEmpty()) }
        compose.onNodeWithText(controller.get().getString(R.string.reset)).performScrollTo().performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.runOnIdle { assertEquals(listOf(Triple(50, 50, 50)), writes) }
    }

    @Test fun materialModeOptionsRespectModelCapabilities() = checkModes(DesignSystem.Material)

    @Test fun deviceBatterySummarySupportsPartialAndMissingReadings() {
        val left = Battery(BatteryComponent.LEFT, 0, BatteryStatus.NOT_CHARGING, BatterySource.AACP, 10L)
        val right = left.copy(component = BatteryComponent.RIGHT, level = 80)
        val case = left.copy(component = BatteryComponent.CASE, level = 30)
        val invalid = left.copy(component = BatteryComponent.HEADSET, level = -1, status = BatteryStatus.DISCONNECTED)
        val state = mutableStateOf(setOf(left))
        render {
            BatterySummary(state.value, AirPodsSpecs.getSpec(AirPodsModel.AIRPODS_PRO_1))
        }
        fun level(value: Int) = compose.onNodeWithContentDescription("$value%", substring = true)
        level(0).assertIsDisplayed()
        compose.runOnIdle { state.value = setOf(right, case, invalid) }
        level(80).assertIsDisplayed()
        level(30).assertIsDisplayed()
        level(-1).assertDoesNotExist()
        compose.runOnIdle { state.value = setOf(left.copy(level = 82), right) }
        level(80).assertIsDisplayed()
        level(82).assertDoesNotExist()
        compose.runOnIdle { state.value = setOf(invalid, right.copy(level = 127)) }
        compose.onNodeWithText(controller.get().getString(R.string.battery_not_available)).assertIsDisplayed()
    }

    @Test fun appleModeOptionsRespectModelCapabilities() = checkModes(DesignSystem.Apple)

    @Test fun appleModeSelectorClearsStaleAdaptiveAfterModelIdentification() {
        val adaptive = mutableStateOf(true)
        val actions = mutableListOf<Int>()
        render(DesignSystem.Apple) {
            NoiseControlSettings(
                modifier = Modifier.height(100.dp),
                showOffListeningMode = false,
                noiseControlModeValue = 4,
                onNoiseControlModeChanged = { actions += it },
                onAdaptiveStrengthChanged = { fail("Unexpected strength change") },
                supportsAdaptive = adaptive.value
            )
        }
        fun button(id: Int) = compose.onNodeWithContentDescription(controller.get().getString(id))
        button(R.string.adaptive).assertIsSelected()
        compose.runOnIdle { adaptive.value = false }
        button(R.string.adaptive).assertDoesNotExist()
        button(R.string.noise_cancellation).assertIsNotSelected()
        button(R.string.transparency).assertIsNotSelected().performClick()
        compose.runOnIdle { assertEquals(listOf(3), actions) }
    }

    private fun checkModes(system: DesignSystem) {
        val actions = mutableListOf<Int>()
        render(system) {
            NoiseControlSettings(
                modifier = Modifier.height(100.dp),
                showOffListeningMode = false,
                noiseControlModeValue = 3,
                onNoiseControlModeChanged = { actions += it },
                onAdaptiveStrengthChanged = { fail("Unexpected strength change") },
                supportsAdaptive = false
            )
        }
        fun button(id: Int) = compose.onNodeWithContentDescription(controller.get().getString(id))
        button(R.string.adaptive).assertDoesNotExist()
        button(R.string.off).assertDoesNotExist()
        button(R.string.transparency).assertIsDisplayed()
        button(R.string.noise_cancellation).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf(2), actions) }
    }

    @Test
    @Config(qualifiers = "zh-rCN-w390dp-h840dp-xxhdpi")
    fun historyDialogKeepsTheChosenWindowWhenTemporarilyHidden() {
        val preferences = mutableStateOf(AppleSettings())
        render {
            BatteryHistorySettings(preferences.value) { edit -> preferences.value = edit(preferences.value) }
        }
        val activity = controller.get()
        compose.onNodeWithText(activity.getString(R.string.battery_history_title)).performClick()
        compose.onNodeWithText("30 天").performClick()
        val visible = activity.getString(R.string.show_battery_history)
        compose.onNodeWithText(visible).performClick()
        compose.runOnIdle {
            assertEquals(30, preferences.value.batteryHistoryDays)
            assertFalse(preferences.value.showBatteryHistory)
        }
        compose.onNodeWithText(visible).performClick()
        compose.runOnIdle {
            assertTrue(preferences.value.showBatteryHistory)
            assertEquals(30, preferences.value.batteryHistoryDays)
        }
    }

    @Test fun materialPauseChoiceHidesVolumeControls() = checkConversation(DesignSystem.Material)

    @Test
    @Config(qualifiers = "zh-rCN-w390dp-h840dp-xxhdpi")
    fun applePauseChoiceHidesVolumeControls() = checkConversation(DesignSystem.Apple)

    private fun checkConversation(system: DesignSystem) {
        val settings = mutableStateOf(AppleSettings())
        val model = mutableStateOf(AirPodsModel.AIRPODS_PRO_3)
        val warning = mutableStateOf(false)
        val canRestore = mutableStateOf(false)
        var restores = 0
        render(system) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val restore: (() -> Unit)? = if (canRestore.value) {
                    {
                        restores++
                        canRestore.value = false
                    }
                } else null
                ConversationControls(settings.value, AirPodsSpecs.getSpec(model.value).hasSeparateEarbuds,
                    warning.value, restore) {
                    settings.value = it(settings.value)
                }
            }
        }
        val activity = controller.get()
        val both = activity.getString(R.string.conversation_only_both)
        compose.onNodeWithText(both).performClick()
        compose.runOnIdle {
            val loaded = Converters.bytesToAppleSettings(Converters.appleSettingsToBytes(settings.value))
            assertTrue(loaded.conversationAwarenessBothBudsOnly)
            assertFalse(loaded.conversationAwarenessPauseMusicEnabled)
        }
        snapshot("conversation-$system")
        val before = activity.getString(R.string.conversation_volume_before)
        val maximum = activity.getString(R.string.conversation_volume_maximum)
        val disable = activity.getString(
            R.string.conversation_disable_hint,
            activity.getString(R.string.conversation_awareness),
            activity.getString(R.string.audio)
        )
        compose.onNodeWithText(before).performScrollTo().assertIsSelected()
        compose.onNodeWithText(maximum).performScrollTo().assertIsNotSelected().performClick()
        compose.onNodeWithText(before).assertIsNotSelected()
        compose.onNodeWithText(maximum).assertIsSelected()
        compose.onNodeWithText(disable).performScrollTo().assertIsDisplayed()
        compose.runOnIdle {
            val saved = Converters.bytesToAppleSettings(Converters.appleSettingsToBytes(settings.value))
            assertFalse(saved.relativeConversationAwarenessVolumeEnabled)
            assertEquals(43f, saved.conversationAwarenessVolume)
            assertEquals(20f, saved.conversationAwarenessReducedVolume)
            settings.value = saved
        }
        snapshot("conversation-maximum-$system")
        fun stage(label: Int, amount: Int) = compose.onNodeWithContentDescription(activity.getString(label, amount))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "$amount%"))
        compose.onNodeWithText("100%").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("43%").performScrollTo().assertIsDisplayed()
        stage(R.string.conversation_reduced, 20).performSemanticsAction(SemanticsActions.SetProgress) { it(92f) }
        compose.runOnIdle { assertEquals(43f, settings.value.conversationAwarenessReducedVolume) }
        stage(R.string.conversation_initial, 43).performSemanticsAction(SemanticsActions.SetProgress) { it(15f) }
        compose.onNodeWithText("15%").performScrollTo().assertIsDisplayed()
        stage(R.string.conversation_reduced, 15).assertExists()
        compose.runOnIdle { assertEquals(15f, settings.value.conversationAwarenessReducedVolume) }
        stage(R.string.conversation_initial, 15).performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
        compose.onNodeWithText("15%").assertDoesNotExist()
        compose.onNodeWithContentDescription(activity.getString(R.string.conversation_reduced, 15)).assertDoesNotExist()
        stage(R.string.conversation_initial, 0).performSemanticsAction(SemanticsActions.SetProgress) { it(43f) }
        stage(R.string.conversation_reduced, 0).performSemanticsAction(SemanticsActions.SetProgress) { it(20f) }
        compose.onNodeWithText(before).performScrollTo().performClick().assertIsSelected()
        compose.runOnIdle { assertTrue(settings.value.relativeConversationAwarenessVolumeEnabled) }
        val hint = activity.getString(if (Build.VERSION.SDK_INT >= 37) R.string.conversation_volume_background
            else R.string.conversation_volume_unconfirmed)
        compose.onNodeWithText(hint).assertDoesNotExist()
        compose.runOnIdle { warning.value = true }
        compose.onNodeWithText(hint).performScrollTo().assertIsDisplayed()
        snapshot("conversation-unconfirmed-$system")
        compose.runOnIdle { warning.value = false }
        compose.onNodeWithText(hint).assertDoesNotExist()
        val restoreLabel = activity.getString(R.string.conversation_restore_volume)
        compose.onNodeWithText(restoreLabel).assertDoesNotExist()
        compose.runOnIdle { canRestore.value = true }
        compose.onNodeWithText(restoreLabel).performScrollTo().assertIsDisplayed()
        snapshot("conversation-restore-$system")
        compose.onNodeWithText(restoreLabel).performClick()
        compose.runOnIdle { assertEquals(1, restores) }
        compose.onNodeWithText(restoreLabel).assertDoesNotExist()
        compose.runOnIdle { warning.value = true }
        val label = activity.getString(R.string.conversation_initial, 43)
        compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(activity.getString(R.string.conversation_awareness_pause_music))
            .performScrollTo().performClick()
        compose.runOnIdle { assertTrue(settings.value.conversationAwarenessPauseMusicEnabled) }
        compose.onNodeWithText(hint).assertDoesNotExist()
        compose.onNodeWithText(before).assertDoesNotExist()
        compose.onNodeWithText(maximum).assertDoesNotExist()
        compose.onNodeWithText(disable).assertDoesNotExist()
        compose.onNodeWithText(label).assertDoesNotExist()
        compose.onNodeWithText(both).performScrollTo().assertIsDisplayed()
        compose.runOnIdle { model.value = AirPodsModel.AIRPODS_MAX_2 }
        compose.onNodeWithText(both).assertDoesNotExist()
        compose.onNodeWithText(activity.getString(R.string.conversation_awareness_pause_music)).assertIsDisplayed()
    }
}
