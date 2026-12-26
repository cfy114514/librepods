package me.kavishdevar.librepods.presentation.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavBackStack
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.Device
import me.kavishdevar.librepods.data.StemShortcutSide
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.screens.DeviceListScreen
import me.kavishdevar.librepods.presentation.screens.OpenSourceLicensesScreen
import me.kavishdevar.librepods.presentation.screens.PurchaseScreen
import me.kavishdevar.librepods.presentation.screens.ReleaseNotesScreen
import me.kavishdevar.librepods.presentation.screens.ReleaseNotice
import me.kavishdevar.librepods.presentation.screens.apple.AccessibilitySettingsScreen
import me.kavishdevar.librepods.presentation.screens.apple.AppleSettingsRoute
import me.kavishdevar.librepods.presentation.screens.apple.CallControlScreen
import me.kavishdevar.librepods.presentation.screens.apple.CameraControlScreen
import me.kavishdevar.librepods.presentation.screens.apple.DebugRoute
import me.kavishdevar.librepods.presentation.screens.apple.EqualizerRoute
import me.kavishdevar.librepods.presentation.screens.apple.HeadTrackingScreen
import me.kavishdevar.librepods.presentation.screens.apple.HearingAidAdjustmentsScreen
import me.kavishdevar.librepods.presentation.screens.apple.HearingAidScreen
import me.kavishdevar.librepods.presentation.screens.apple.HearingProtectionScreen
import me.kavishdevar.librepods.presentation.screens.apple.HeartRateRoute
import me.kavishdevar.librepods.presentation.screens.apple.LongPress
import me.kavishdevar.librepods.presentation.screens.apple.MicrophoneSettingsRoute
import me.kavishdevar.librepods.presentation.screens.apple.OverlaySettingsRoute
import me.kavishdevar.librepods.presentation.screens.apple.ProxConnectSettingsRoute
import me.kavishdevar.librepods.presentation.screens.apple.RecordingScreenRoute
import me.kavishdevar.librepods.presentation.screens.apple.RenameScreen
import me.kavishdevar.librepods.presentation.screens.apple.SleepTimerRoute
import me.kavishdevar.librepods.presentation.screens.apple.TransparencySettingsScreen
import me.kavishdevar.librepods.presentation.screens.apple.UpdateHearingTestRoute
import me.kavishdevar.librepods.presentation.screens.apple.VersionScreen
import me.kavishdevar.librepods.presentation.screens.apple.sleepTimerSummary
import me.kavishdevar.librepods.presentation.screens.live.LiveListenScreen
import me.kavishdevar.librepods.presentation.screens.live.LiveTranslationScreen
import me.kavishdevar.librepods.presentation.screens.onboarding.OnboardingScreen
import me.kavishdevar.librepods.presentation.screens.settings.AppAccessibilitySettingsRoute
import me.kavishdevar.librepods.presentation.screens.settings.AppSettingsScreen
import me.kavishdevar.librepods.presentation.screens.settings.BLESettingsScreenRoute
import me.kavishdevar.librepods.presentation.screens.settings.TroubleshootingRoute
import me.kavishdevar.librepods.presentation.screens.settings.appearance.AppAppearanceSettingsRoute
import me.kavishdevar.librepods.presentation.screens.settings.appearance.AppColorSettingsRoute
import me.kavishdevar.librepods.presentation.screens.settings.appearance.HazeSettingsRoute
import me.kavishdevar.librepods.presentation.screens.settings.island.IslandCompactCustomizeRoute
import me.kavishdevar.librepods.presentation.screens.settings.island.IslandCompactSizeAndPositionRoute
import me.kavishdevar.librepods.presentation.screens.settings.island.IslandExpandedCustomizeRoute
import me.kavishdevar.librepods.presentation.screens.settings.island.IslandExpandedSizeAndPositionRoute
import me.kavishdevar.librepods.presentation.screens.settings.island.IslandSettingsRoute
import me.kavishdevar.librepods.presentation.screens.settings.proxcard.ProximityCardCustomizeRoute
import me.kavishdevar.librepods.presentation.screens.settings.proxcard.ProximityCardSizeAndPositionRoute
import me.kavishdevar.librepods.presentation.viewmodel.AppSettingsViewModel
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel
import me.kavishdevar.librepods.presentation.viewmodel.PurchaseViewModel
import me.kavishdevar.librepods.repository.AppDataRepository
import me.kavishdevar.librepods.shortcuts.supportsCameraRemote

/** A preview page remains composed during a swipe and may still have pending callbacks. */
internal fun NavBackStack<Screen>.navigateFrom(origin: Screen, target: Screen): Boolean {
    if (lastOrNull() != origin || target in this) return false
    add(target)
    return true
}

@Composable
internal fun RenderScreenContent(
    screen: Screen,
    splitPane: Boolean,
    backStack: NavBackStack<Screen>,
    navigateBack: (() -> Unit)?,
    devices: Map<MacAddress, Device<*, *, *>>,
    appDataRepository: AppDataRepository,
    models: DeviceModelScope,
    createModel: (AppleDevice) -> AppleViewModel,
    showReleaseNotes: Boolean,
    updatesShown: () -> Unit,
    onboardingComplete: () -> Unit
) {
    val navigate: (Screen) -> Unit = { target -> backStack.navigateFrom(screen, target) }
    fun navigateToPurchase() = navigate(Screen.Purchase)
    fun openReleaseNotes() {
        if (backStack.navigateFrom(screen, Screen.ReleaseNotes) && showReleaseNotes) updatesShown()
    }

    when (screen) {
        Screen.Onboarding -> {
            OnboardingScreen { onboardingComplete() }
        }

        Screen.DeviceList -> {
            DeviceListScreen(
                splitPane = splitPane,
                releaseNotice = if (!showReleaseNotes) null else {
                    {
                        ReleaseNotice(::openReleaseNotes) {
                            if (backStack.lastOrNull() == screen) updatesShown()
                        }
                    }
                },
                devices = devices,
                navigateToAppSettings = { navigate(Screen.AppSettings) },
                navigateToDevice = { macAddress ->
                    when (devices[macAddress]) {
                        is AppleDevice -> navigate(Screen.AppleScreen(macAddress))
                        else -> {}
                    }
                },
                navigateToHeartRateScreen = { macAddress ->
                    when (devices[macAddress]) {
                        is AppleDevice -> navigate(Screen.HeartRate(macAddress))
                        else -> {}
                    }
                }
            )
        }

        is DeviceScreen -> {
            val device = devices[screen.macAddress] as? AppleDevice
            if (device == null) {
                StyledScaffold(title = stringResource(R.string.devices), navigateBack = navigateBack) { _, _ ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
            } else {
                RenderDeviceScreen(screen, device, navigateBack, navigate) {
                    viewModel(viewModelStoreOwner = models.owner(device)) { createModel(device) }
                }
            }
        }

        is Screen.LiveListen -> LiveListenScreen(screen.initialDevice, devices, navigateBack)
        is Screen.LiveTranslation -> LiveTranslationScreen(screen.initialDevice, devices, navigateBack)

        Screen.Troubleshooting -> TroubleshootingRoute(navigateBack)

        Screen.AppSettings -> {
            AppSettingsScreen(
                viewModel = settingsModel(appDataRepository),
                navigateBack = navigateBack,
                navigateToPurchase = ::navigateToPurchase,
                navigateToTroubleshooting = { navigate(Screen.Troubleshooting) },
                navigateToLiveListen = { navigate(Screen.LiveListen()) },
                navigateToLiveTranslation = { navigate(Screen.LiveTranslation()) },
                navigateToOpenSourceLicenses = { navigate(Screen.OpenSourceLicenses) },
                navigateToReleaseNotesScreen = ::openReleaseNotes,
                navigateToBleSettingsScreen = { navigate(Screen.BLESettings) },
                navigateToAppAppearanceScreen = { navigate(Screen.AppAppearance) },
                navigateToAppAccessibilityScreen = { navigate(Screen.AppAccessibilitySettings) },
                navigateToIslandSettingsScreen = { navigate(Screen.IslandSettings) },
                navigateToProxCardSizeAndPosition = { navigate(Screen.ProxCardSizeAndPosition) },
                navigateToProxCardCustomize = { navigate(Screen.ProxCardCustomize) }
            )
        }

        Screen.OpenSourceLicenses -> OpenSourceLicensesScreen(navigateBack)

        is Screen.Purchase -> {
            val viewModel: PurchaseViewModel = viewModel()
            PurchaseScreen(
                viewModel = viewModel,
                navigateBack = navigateBack
            )
        }

        Screen.ReleaseNotes -> ReleaseNotesScreen(navigateBack)

        is Screen.BLESettings -> {
            BLESettingsScreenRoute(
                viewModel = settingsModel(appDataRepository),
                navigateBack = navigateBack
            )
        }

        Screen.AppAccessibilitySettings -> {
            AppAccessibilitySettingsRoute(
                viewModel = settingsModel(appDataRepository),
                navigateBack = navigateBack
            )
        }

        Screen.AppAppearance -> {
            AppAppearanceSettingsRoute(
                viewModel = settingsModel(appDataRepository),
                navigateBack = navigateBack,
                navigateToAppColorSettingsScreen = { navigate(Screen.AppColorSettings) },
                navigateToHazeSettingsScreen = { navigate(Screen.HazeSettings) }
            )
        }

        Screen.IslandSettings -> {
            IslandSettingsRoute(
                viewModel = settingsModel(appDataRepository),
                navigateBack = navigateBack,

                navigateToExpandedSizeAndPosition = { navigate(Screen.IslandExpandedSizeAndPosition) },
                navigateToCompactSizeAndPosition = { navigate(Screen.IslandCompactSizeAndPosition) },
                navigateToExpandedCustomize = { navigate(Screen.IslandExpandedCustomize) },
                navigateToCompactCustomize = { navigate(Screen.IslandCompactCustomize) }
            )
        }

        Screen.IslandCompactCustomize -> {
            IslandCompactCustomizeRoute(
                viewModel = settingsModel(appDataRepository),
                navigateBack = navigateBack
            )
        }

        Screen.IslandCompactSizeAndPosition -> {
            IslandCompactSizeAndPositionRoute(
                viewModel = settingsModel(appDataRepository),
                navigateBack = navigateBack
            )
        }

        Screen.IslandExpandedSizeAndPosition -> {
            IslandExpandedSizeAndPositionRoute(
                viewModel = settingsModel(appDataRepository),
                navigateBack = navigateBack
            )
        }

        Screen.IslandExpandedCustomize -> {
            IslandExpandedCustomizeRoute(
                viewModel = settingsModel(appDataRepository),
                navigateBack = navigateBack
            )
        }

        Screen.AppColorSettings -> {
            AppColorSettingsRoute(
                viewModel = settingsModel(appDataRepository),
                navigateBack = navigateBack
            )
        }

        Screen.HazeSettings -> {
            HazeSettingsRoute(
                viewModel = settingsModel(appDataRepository),
                navigateBack = navigateBack
            )
        }

        Screen.ProxCardSizeAndPosition -> {
            ProximityCardSizeAndPositionRoute(
                viewModel = settingsModel(appDataRepository),
                navigateBack = navigateBack
            )
        }

        Screen.ProxCardCustomize -> {
            ProximityCardCustomizeRoute(
                viewModel = settingsModel(appDataRepository),
                navigateBack = navigateBack
            )
        }

    }
}

@Composable
private fun settingsModel(repository: AppDataRepository): AppSettingsViewModel =
    viewModel { AppSettingsViewModel(repository) }

@Composable
private fun RenderDeviceScreen(
    screen: DeviceScreen,
    device: AppleDevice,
    navigateBack: (() -> Unit)?,
    navigate: (Screen) -> Unit,
    model: @Composable () -> AppleViewModel
) {
    fun navigateToPurchase() = navigate(Screen.Purchase)

    when (screen) {
        is Screen.AppleScreen -> {
            AppleSettingsRoute(
                viewModel = model(),
                navigateBack = navigateBack,
                navigateToRename = { navigate(Screen.Rename(screen.macAddress)) },
                navigateToHearingProtection = { navigate(Screen.HearingProtection(screen.macAddress)) },
                navigateToHearingAid = { navigate(Screen.HearingAid(screen.macAddress)) },
                navigateToLeftLongPress = { navigate(Screen.LongPress(screen.macAddress, StemShortcutSide.LEFT)) },
                navigateToRightLongPress = { navigate(Screen.LongPress(screen.macAddress, StemShortcutSide.RIGHT)) },
                navigateToPurchase = ::navigateToPurchase,
                navigateToEqualizer = { navigate(Screen.Equalizer(screen.macAddress)) },
                navigateToHeadTracking = { navigate(Screen.HeadTracking(screen.macAddress)) },
                navigateToAccessibility = { navigate(Screen.Accessibility(screen.macAddress)) },
                navigateToVersion = { navigate(Screen.VersionInfo(screen.macAddress)) },
                navigateToCallControlScreen = { navigate(Screen.CallControl(screen.macAddress, it)) },
                navigateToMicrophoneSettings = { navigate(Screen.MicrophoneSettings(screen.macAddress)) },
                navigateToRecordingScreen = { navigate(Screen.Recording(screen.macAddress)) },
                navigateToCamera = { navigate(Screen.CameraControl(screen.macAddress)) },
                timerSummary = sleepTimerSummary(screen.macAddress),
                navigateToSleepTimer = { navigate(Screen.SleepTimer(screen.macAddress)) },
                navigateToLiveListen = { navigate(Screen.LiveListen(screen.macAddress)) },
                navigateToLiveTranslation = { navigate(Screen.LiveTranslation(screen.macAddress)) },
                navigateToHeartRateScreen = { navigate(Screen.HeartRate(screen.macAddress)) },
                navigateToDebugScreen = { navigate(Screen.Debug(screen.macAddress)) },
                navigateToOverlaySettings = { navigate(Screen.OverlaySettings(screen.macAddress)) },
                navigateToProxConnectSettings = { navigate(Screen.ProxConnectSettings(screen.macAddress)) }
            )
        }

        is Screen.Rename -> {
            RenameScreen(
                viewModel = model(),
                navigateBack = navigateBack,
            )
        }

        is Screen.HeadTracking -> {
            HeadTrackingScreen(
                viewModel = model(),
                navigateBack = navigateBack,
                navigateToPurchase = ::navigateToPurchase
            )
        }

        is Screen.Accessibility -> {
            AccessibilitySettingsScreen(
                viewModel = model(),
                navigateBack = navigateBack,
                navigateToPurchase = ::navigateToPurchase,
                navigateToTransparencyCustomization = {
                    navigate(Screen.TransparencyCustomization(screen.macAddress))
                }
            )
        }

        is Screen.TransparencyCustomization -> {
            TransparencySettingsScreen(
                viewModel = model(),
                navigateBack = navigateBack,
            )
        }

        is Screen.HearingAid -> {
            HearingAidScreen(
                viewModel = model(),
                navigateBack = navigateBack,
                navigateToHearingAidAdjustments = { navigate(Screen.HearingAidAdjustments(screen.macAddress)) },
                navigateToHearingTest = { navigate(Screen.UpdateHearingTest(screen.macAddress)) }
            )
        }

        is Screen.HearingAidAdjustments -> {
            HearingAidAdjustmentsScreen(
                viewModel = model(),
                navigateBack = navigateBack,
            )
        }

        is Screen.UpdateHearingTest -> {
            UpdateHearingTestRoute(
                viewModel = model(),
                navigateBack = navigateBack,
            )
        }

        is Screen.VersionInfo -> {
            VersionScreen(
                viewModel = model(),
                navigateBack = navigateBack
            )
        }

        is Screen.HearingProtection -> {
            HearingProtectionScreen(
                viewModel = model(),
                navigateBack = navigateBack,
                navigateToPurchase = ::navigateToPurchase
            )
        }

        is Screen.Equalizer -> {
            EqualizerRoute(
                viewModel = model(),
                navigateBack = navigateBack
            )
        }

        is Screen.LongPress -> {
            LongPress(
                viewModel = model(),
                bud = screen.bud,
                navigateBack = navigateBack,
                navigateToPurchase = ::navigateToPurchase
            )
        }

        is Screen.SleepTimer -> {
            SleepTimerRoute(device, navigateBack)
        }

        is Screen.CameraControl -> {
            if (!device.metadata.collectAsState().value.model.supportsCameraRemote()) return
            CameraControlScreen(
                settings = device.settings.collectAsState().value,
                updateSettings = device::updateSettings,
                navigateBack = navigateBack
            )
        }

        is Screen.CallControl -> {
            CallControlScreen(
                viewModel = model(),
                action = screen.action,
                navigateBack = navigateBack,
                onCallControlValueChanged = { flipped ->
                    device.setControlCommand(
                        ControlCommandIdentifier.CALL_MANAGEMENT_CONFIG,
                        if (flipped) byteArrayOf(0x00, 0x02) else byteArrayOf(0x00, 0x03)
                    )
                }
            )
        }

        is Screen.MicrophoneSettings -> {
            MicrophoneSettingsRoute(
                viewModel = model(),
                navigateBack = navigateBack
            )
        }

        is Screen.Recording -> {
            RecordingScreenRoute(
                viewModel = model(),
                navigateBack = navigateBack
            )
        }

        is Screen.Debug -> {
            DebugRoute(
                viewModel = model(),
                navigateBack = navigateBack
            )
        }

        is Screen.HeartRate -> {
            HeartRateRoute(
                viewModel = model(),
                navigateBack = navigateBack
            )
        }

        is Screen.OverlaySettings -> {
            OverlaySettingsRoute(
                viewModel = model(),
                navigateBack = navigateBack,
                navigateToAppSettings = { navigate(Screen.AppSettings) }
            )
        }

        is Screen.ProxConnectSettings -> {
            ProxConnectSettingsRoute(
                viewModel = model(),
                navigateBack = navigateBack,
            )
        }
    }
}
