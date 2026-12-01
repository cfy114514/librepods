package me.kavishdevar.librepods.presentation.screens

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.bluetooth.AACPManager
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsViewModel

@Composable
fun MicrophoneSettingsRoute(
    viewModel: AirPodsViewModel
) {
    val state by viewModel.uiState.collectAsState()


    val id = AACPManager.Companion.ControlCommandIdentifiers.MIC_MODE

    SettingsHost { topPadding, bottomPadding ->
        MicrophoneSettingsScreen(
            selectedMode = state.controlStates[id]?.getOrNull(0)?.toInt() ?: 0,
            topPadding = topPadding,
            bottomPadding = bottomPadding,
            onMicrophoneSettingsChanged = {
                viewModel.setControlCommandInt(id, it)
            }
        )
    }
}

@Composable
fun MicrophoneSettingsScreen(
    selectedMode: Int,
    topPadding: Dp = 16.dp,
    bottomPadding: Dp = 16.dp,
    onMicrophoneSettingsChanged: (Int) -> Unit
) {
    val scrollState = rememberScrollState()

    SettingsColumn(
        modifier = Modifier.settingsSurface().verticalScroll(scrollState).padding(top = 8.dp),
        topPadding = topPadding,
        bottomPadding = bottomPadding
    ) {
        ChoiceList(
            microphoneLabels.map { stringResource(it) },
            selected = { selectedMode == it },
            onSelect = onMicrophoneSettingsChanged
        )
    }
}

internal val microphoneLabels = listOf(R.string.microphone_automatic, R.string.microphone_always_right, R.string.microphone_always_left)
