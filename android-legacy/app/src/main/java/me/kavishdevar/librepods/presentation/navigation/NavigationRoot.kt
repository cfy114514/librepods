package me.kavishdevar.librepods.presentation.navigation

import android.util.Log
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.kyant.backdrop.backdrops.LayerBackdrop
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.MaterialIcons
import me.kavishdevar.librepods.presentation.components.StyledIconButton
import me.kavishdevar.librepods.presentation.components.StyledScaffold
import me.kavishdevar.librepods.presentation.theme.DesignSystem
import me.kavishdevar.librepods.presentation.theme.LocalDesignSystem
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsViewModel

@Composable
fun NavigationRoot(
    showReleaseNotes: Boolean = false,
    updatesShown: () -> Unit = {},
    showOnboarding: Boolean = false,
    onboardingComplete: () -> Unit = {},
    airPodsViewModel: AirPodsViewModel
) {
    val backStack = remember {
        mutableStateListOf(
            when {
                showOnboarding -> Screen.Onboarding
                showReleaseNotes -> Screen.ReleaseNotes
                else -> Screen.AirPodsSettings
            }
        )
    }

    val currentScreen = backStack.last()

    val state = airPodsViewModel.uiState.collectAsState()
    val connectedName by remember(state) {
        derivedStateOf { state.value.takeIf { it.isLocallyConnected }?.deviceName }
    }
    val headTrackingActive by remember(state) { derivedStateOf { state.value.headTrackingActive } }
    val m3eEnabled = LocalDesignSystem.current == DesignSystem.Material

    val title = when (currentScreen) {
        Screen.Onboarding, Screen.ReleaseNotes -> ""
        Screen.AirPodsSettings -> connectedName ?: stringResource(R.string.app_name)
        is Screen.LongPress -> currentScreen.bud
        is Screen.CallControl -> currentScreen.action
        is Screen.WithTitle -> stringResource(currentScreen.titleResource)
    }

    val actionButtons: List<@Composable (LayerBackdrop) -> Unit> =
        if (currentScreen != Screen.AirPodsSettings && currentScreen != Screen.HeadTracking) emptyList()
        else listOf { backdrop ->
            val settings = currentScreen == Screen.AirPodsSettings
            val active = !settings && headTrackingActive
            fun toggle(enabled: Boolean) {
                if (enabled) airPodsViewModel.startHeadTracking() else airPodsViewModel.stopHeadTracking()
            }
            fun performAction() {
                if (settings) backStack.add(Screen.AppSettings)
                else {
                    val enable = !headTrackingActive
                    toggle(enable)
                    if (!m3eEnabled) Log.d("HeadTrackingScreen", if (enable) "Head tracking started" else "Head tracking stopped")
                }
            }

            if (m3eEnabled) {
                val modifier = Modifier.minimumInteractiveComponentSize()
                    .size(IconButtonDefaults.mediumContainerSize(IconButtonDefaults.IconButtonWidthOption.Uniform))
                val icon: @Composable () -> Unit = {
                    Icon(
                        imageVector = if (settings) Icons.Outlined.Settings else if (active) MaterialIcons.pause else Icons.Default.PlayArrow,
                        contentDescription = if (settings) "settings" else "Play/Pause",
                        modifier = Modifier.size(IconButtonDefaults.mediumIconSize)
                    )
                }
                if (settings) FilledTonalIconButton(onClick = ::performAction, modifier = modifier, content = icon)
                else FilledTonalIconToggleButton(
                    checked = active, onCheckedChange = ::toggle, modifier = modifier,
                    shape = IconButtonDefaults.mediumRoundShape, content = icon
                )
            } else {
                StyledIconButton(
                    onClick = ::performAction, icon = if (settings) "􀍟" else if (active) "􀊅" else "􀊃",
                    backdrop = backdrop
                )
            }
        }

    StyledScaffold(
        visible = currentScreen.showTopBar,
        title = title,
        showBackButton = backStack.size > 1,
        onNavigateBack = { backStack.removeAt(backStack.lastIndex) },
        actionButtons = actionButtons
    ) {
        AppNavGraph(
            showReleaseNotes = showReleaseNotes,
            updatesShown = updatesShown,
            onboardingComplete = onboardingComplete,
            backStack = backStack,
            airPodsViewModel = airPodsViewModel,
        )
    }
}
