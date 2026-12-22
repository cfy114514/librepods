package me.kavishdevar.librepods.presentation.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsViewModel

@Composable
fun MicrophoneSettingsScreen(viewModel: AirPodsViewModel) {
    val state by viewModel.uiState.collectAsState()
    val id = ControlCommandIdentifiers.MIC_MODE
    val selectedMode = state.controlStates[id]?.firstOrNull()?.toInt() ?: 0
    SettingsHost { topPadding, bottomPadding ->
        SettingsColumn(Modifier.controlChoicesSurface(), topPadding = topPadding, bottomPadding = bottomPadding) {
            ChoiceList(microphoneLabels.indices.toList(), label = { stringResource(microphoneLabels[it]) }, selected = { selectedMode == it }) {
                viewModel.setControlCommandInt(id, it)
            }
        }
    }
}

internal val microphoneLabels = listOf(R.string.microphone_automatic, R.string.microphone_always_right, R.string.microphone_always_left)
