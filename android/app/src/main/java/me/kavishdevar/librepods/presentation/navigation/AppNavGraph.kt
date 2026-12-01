package me.kavishdevar.librepods.presentation.navigation

import androidx.activity.BackEventCompat.Companion.EDGE_LEFT
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi
import me.kavishdevar.librepods.data.updates.updates
import me.kavishdevar.librepods.presentation.screens.AccessibilitySettingsScreen
import me.kavishdevar.librepods.presentation.screens.AdaptiveStrengthScreen
import me.kavishdevar.librepods.presentation.screens.AirPodsSettingsRoute
import me.kavishdevar.librepods.presentation.screens.AppSettingsScreen
import me.kavishdevar.librepods.presentation.screens.CallControlScreen
import me.kavishdevar.librepods.presentation.screens.EqualizerRoute
import me.kavishdevar.librepods.presentation.screens.HeadTrackingScreen
import me.kavishdevar.librepods.presentation.screens.HearingAidAdjustmentsScreen
import me.kavishdevar.librepods.presentation.screens.HearingAidScreen
import me.kavishdevar.librepods.presentation.screens.HearingProtectionScreen
import me.kavishdevar.librepods.presentation.screens.LoadingScreen
import me.kavishdevar.librepods.presentation.screens.LongPress
import me.kavishdevar.librepods.presentation.screens.MicrophoneSettingsRoute
import me.kavishdevar.librepods.presentation.screens.LiveTranslationScreen
import me.kavishdevar.librepods.presentation.screens.LiveListenScreen
import me.kavishdevar.librepods.presentation.screens.CameraControlScreen
import me.kavishdevar.librepods.presentation.screens.BatteryHistoryScreen
import me.kavishdevar.librepods.presentation.screens.OpenSourceLicensesScreen
import me.kavishdevar.librepods.presentation.screens.PurchaseScreen
import me.kavishdevar.librepods.presentation.screens.ReleaseNotesScreen
import me.kavishdevar.librepods.presentation.screens.RenameScreen
import me.kavishdevar.librepods.presentation.screens.TransparencySettingsScreen
import me.kavishdevar.librepods.presentation.screens.TroubleshootingScreen
import me.kavishdevar.librepods.presentation.screens.UpdateHearingTestRoute
import me.kavishdevar.librepods.presentation.screens.VersionScreen
import me.kavishdevar.librepods.presentation.screens.onboarding.OnboardingScreen
import me.kavishdevar.librepods.presentation.theme.DesignSystem
import me.kavishdevar.librepods.presentation.theme.LocalDesignSystem
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsViewModel
import me.kavishdevar.librepods.presentation.viewmodel.AppSettingsViewModel
import me.kavishdevar.librepods.presentation.viewmodel.PurchaseViewModel

@OptIn(ExperimentalHazeMaterialsApi::class)
@Composable
fun AppNavGraph(
    showReleaseNotes: Boolean = false,
    updatesShown: () -> Unit = {},
    showOnboarding: Boolean = false,
    onboardingComplete: () -> Unit = {},
    backStack: SnapshotStateList<Screen>,
    airPodsViewModel: AirPodsViewModel,
) {
    val navigate: (Screen) -> Unit = { backStack.add(it) }
    val navigateToPurchase = { navigate(Screen.Purchase) }
    val m3eEnabled = LocalDesignSystem.current == DesignSystem.Material

    SharedTransitionLayout {
        NavDisplay(
            sharedTransitionScope = this,
            backStack = backStack,
            onBack = {
                if (backStack.size > 1) {
                    backStack.removeAt(backStack.lastIndex)
                }
            },
            entryProvider = { screen ->
                NavEntry(screen) {
                    if (screen.usesDeviceSettings && !airPodsViewModel.isReady) LoadingScreen()
                    when (screen) {
                        Screen.Onboarding -> OnboardingScreen {
                            onboardingComplete()
                            navigate(if (showReleaseNotes) Screen.ReleaseNotes else Screen.AirPodsSettings)
                            backStack.remove(screen)
                        }
                        Screen.AirPodsSettings -> AirPodsSettingsRoute(airPodsViewModel, navigate, navigateToPurchase)
                        Screen.AppSettings -> AppSettingsScreen(
                            viewModel = viewModel<AppSettingsViewModel>(),
                            navigate = navigate,
                            navigateToPurchase = navigateToPurchase
                        )
                        Screen.Accessibility -> AccessibilitySettingsScreen(
                            viewModel = airPodsViewModel,
                            navigateToPurchase = navigateToPurchase,
                            navigateToTransparencyCustomization = { navigate(Screen.TransparencyCustomization) }
                        )
                        Screen.HearingAid -> HearingAidScreen(
                            viewModel = airPodsViewModel,
                            onNavigateHearingAidAdjustments = { navigate(Screen.HearingAidAdjustments) },
                            onNavigateHearingTest = { navigate(Screen.UpdateHearingTest) },
                        )
                        is Screen.CallControl -> CallControlScreen(airPodsViewModel, screen.action)
                        Screen.ReleaseNotes -> ReleaseNotesScreen(updates = updates, releaseNotesShown = {
                            if (showReleaseNotes) {
                                navigate(Screen.AirPodsSettings)
                                backStack.remove(screen)
                                updatesShown()
                            } else {
                                backStack.removeAt(backStack.lastIndex)
                            }
                        })
                        Screen.Rename -> RenameScreen(airPodsViewModel)
                        Screen.Troubleshooting -> TroubleshootingScreen()
                        Screen.HeadTracking -> HeadTrackingScreen(airPodsViewModel, navigateToPurchase)
                        Screen.TransparencyCustomization -> TransparencySettingsScreen(airPodsViewModel)
                        Screen.HearingAidAdjustments -> HearingAidAdjustmentsScreen(airPodsViewModel)
                        Screen.AdaptiveStrength -> AdaptiveStrengthScreen(airPodsViewModel, navigateToPurchase)
                        Screen.OpenSourceLicenses -> OpenSourceLicensesScreen()
                        Screen.UpdateHearingTest -> UpdateHearingTestRoute(airPodsViewModel)
                        Screen.VersionInfo -> VersionScreen(airPodsViewModel)
                        Screen.HearingProtection -> HearingProtectionScreen(
                            viewModel = airPodsViewModel, navigateToPurchase = navigateToPurchase
                        )
                        Screen.Purchase -> PurchaseScreen(viewModel<PurchaseViewModel>(), backStack)
                        Screen.Equalizer -> EqualizerRoute(airPodsViewModel)
                        is Screen.LongPress -> LongPress(
                            viewModel = airPodsViewModel, name = screen.bud, navigateToPurchase = navigateToPurchase
                        )
                        Screen.LiveListen -> LiveListenScreen()
                        Screen.LiveTranslation -> LiveTranslationScreen()
                        Screen.CameraControl -> CameraControlScreen()
                        Screen.BatteryHistory -> BatteryHistoryScreen()
                        Screen.MicrophoneSettings -> MicrophoneSettingsRoute(viewModel = airPodsViewModel)
                    }
                }
            },
            transitionSpec = {
                slideInHorizontally { it } togetherWith slideOutHorizontally { -it / 4 }
            },
            popTransitionSpec = { backSlide() },
            predictivePopTransitionSpec = { swipeEdge ->
                if (m3eEnabled) {
                    val direction = if (swipeEdge == EDGE_LEFT) 1 else -1
                    val enter = fadeIn(tween(250)) + slideInHorizontally(tween(250)) { -direction * it / 6 }
                    val exit = fadeOut(tween(250), targetAlpha = 0.75f) +
                        scaleOut(tween(250), targetScale = 0.85f) +
                        slideOutHorizontally(tween(250)) { direction * it / 8 }
                    enter togetherWith exit
                } else {
                    backSlide()
                }
            },
        )
    }
}

private fun backSlide() = slideInHorizontally { -it / 4 } togetherWith slideOutHorizontally { it }

private val Screen.usesDeviceSettings: Boolean
    get() = when (this) {
        Screen.AirPodsSettings, Screen.Rename, Screen.HeadTracking, Screen.Accessibility,
        Screen.TransparencyCustomization, Screen.HearingAid, Screen.HearingAidAdjustments,
        Screen.AdaptiveStrength, Screen.VersionInfo, Screen.HearingProtection, Screen.Equalizer,
        is Screen.LongPress, is Screen.CallControl, Screen.MicrophoneSettings -> true
        else -> false
    }
