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
    var pressOnce by remember { mutableStateOf(muteAction != state.flippedCallControls()) }

    SettingsColumn(modifier = Modifier.controlChoicesSurface()) {
        val labels = listOf(stringResource(R.string.press_once), stringResource(R.string.press_twice))
        ChoiceList(labels, selected = { (it == 0) == pressOnce }) { index ->
            pressOnce = index == 0
            val flipped = pressOnce != muteAction
            viewModel.setControlCommandValue(ControlCommandIdentifiers.CALL_MANAGEMENT_CONFIG, byteArrayOf(0, if (flipped) 2 else 3))
        }
    }
}

internal fun AirPodsUiState.flippedCallControls(): Boolean =
    controlStates[ControlCommandIdentifiers.CALL_MANAGEMENT_CONFIG]?.getOrNull(1)?.toInt() == 2
