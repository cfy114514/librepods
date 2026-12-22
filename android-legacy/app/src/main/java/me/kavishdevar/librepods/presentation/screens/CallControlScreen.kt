package me.kavishdevar.librepods.presentation.screens

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsUiState
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallControlScreen(viewModel: AirPodsViewModel, action: String) {
    val state by viewModel.uiState.collectAsState()
    val muteAction = action == stringResource(R.string.mute_unmute)
    val devicePressOnce = state.flippedCallControls()
    var pressOnce by remember(muteAction, devicePressOnce) {
        mutableStateOf(muteAction != devicePressOnce)
    }

    SettingsColumn(modifier = Modifier.controlChoicesSurface()) {
        ChoiceList(listOf(true, false),
            label = { stringResource(if (it) R.string.press_once else R.string.press_twice) },
            selected = { it == pressOnce }) {
            pressOnce = it
            val flipped = pressOnce != muteAction
            viewModel.setControlCommandValue(ControlCommandIdentifiers.CALL_MANAGEMENT_CONFIG, byteArrayOf(0, if (flipped) 2 else 3))
        }
    }
}

internal fun AirPodsUiState.flippedCallControls(): Boolean =
    controlStates[ControlCommandIdentifiers.CALL_MANAGEMENT_CONFIG]?.getOrNull(1)?.toInt() == 2
