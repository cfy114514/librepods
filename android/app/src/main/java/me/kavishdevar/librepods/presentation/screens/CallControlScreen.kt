package me.kavishdevar.librepods.presentation.screens

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsUiState
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallControlScreen(
    viewModel: AirPodsViewModel,
    action: String,
    onCallControlValueChanged: (Boolean) -> Unit = { flipped ->
        viewModel.setControlCommandValue(ControlCommandIdentifiers.CALL_MANAGEMENT_CONFIG, byteArrayOf(0, if (flipped) 2 else 3))
    }
) {
    val state by viewModel.uiState.collectAsState()

    val scrollState = rememberScrollState()

    val flipped = state.flippedCallControls()

    val pressOnceText = stringResource(R.string.press_once)
    val pressTwiceText = stringResource(R.string.press_twice)
    val muteUnmuteText = stringResource(R.string.mute_unmute)

    var singlePressAction by remember { mutableStateOf(if ((action == muteUnmuteText) == !flipped) pressOnceText else pressTwiceText) }

    val pressOnceIsAction by remember { derivedStateOf { singlePressAction == pressOnceText } }
    val flippedValue = action != muteUnmuteText

    SettingsColumn(modifier = Modifier.settingsSurface().verticalScroll(scrollState).padding(top = 8.dp)) {
        val labels = listOf(pressOnceText, pressTwiceText)
        ChoiceList(labels, selected = { (it == 0) == pressOnceIsAction }) { index ->
            singlePressAction = labels[index]
            onCallControlValueChanged(if (index == 0) flippedValue else !flippedValue)
        }
    }
}

internal fun AirPodsUiState.flippedCallControls(): Boolean =
    controlStates[ControlCommandIdentifiers.CALL_MANAGEMENT_CONFIG]?.getOrNull(1)?.toInt() == 2
