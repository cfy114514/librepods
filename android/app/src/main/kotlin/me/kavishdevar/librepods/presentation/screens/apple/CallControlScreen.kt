package me.kavishdevar.librepods.presentation.screens.apple

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.data.CallAction
import me.kavishdevar.librepods.data.singleCallPress
import me.kavishdevar.librepods.presentation.components.apple.title
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel

@Composable
internal fun CallControlRoute(viewModel: AppleViewModel, action: CallAction, navigateBack: (() -> Unit)?) {
    val uiState by viewModel.uiState.collectAsState()
    val session = viewModel.currentControlSession()
    CallControlScreen(action, uiState.state.singleCallPress, session != null, navigateBack) { singlePress ->
        if (session != null) viewModel.controls.queueControl(
            ControlCommandIdentifier.CALL_MANAGEMENT_CONFIG, singlePress.singlePressCommand(), session
        )
    }
}

@Composable
internal fun CallControlScreen(
    action: CallAction,
    singlePress: CallAction?,
    connected: Boolean,
    navigateBack: (() -> Unit)?,
    assignSinglePress: (CallAction) -> Unit
) {
    StyledScaffold(title = stringResource(action.title), navigateBack = navigateBack) { top, bottom ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(top = top + 8.dp, bottom = bottom)
        ) {
            StyledList(
                description = when {
                    !connected -> stringResource(R.string.not_connected)
                    action == CallAction.MUTE -> stringResource(R.string.mute_unmute_notice)
                    else -> null
                }
            ) {
                styledListItem(
                    contentText = stringResource(R.string.press_once),
                    selected = action == singlePress,
                    enabled = connected,
                    onClick = { if (connected && action != singlePress) assignSinglePress(action) }
                )
                styledListItem(
                    contentText = stringResource(R.string.press_twice),
                    selected = action.other == singlePress,
                    enabled = connected,
                    onClick = { if (connected && action.other != singlePress) assignSinglePress(action.other) }
                )
            }
        }
    }
}
