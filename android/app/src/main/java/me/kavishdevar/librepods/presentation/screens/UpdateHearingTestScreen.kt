/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package me.kavishdevar.librepods.presentation.screens

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.bluetooth.ATTHandles
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsUiState
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsViewModel
import me.kavishdevar.librepods.presentation.viewmodel.demoState

@Composable
fun UpdateHearingTestRoute(viewModel: AirPodsViewModel) {
    val state by viewModel.uiState.collectAsState()
    SettingsHost { top, bottom -> UpdateHearingTestScreen(state, top, bottom, viewModel::setATTCharacteristicValue) }
}

private val hearingTestFrequencies = listOf("250Hz", "500Hz", "1kHz", "2kHz", "3kHz", "4kHz", "6kHz", "8kHz")

@Composable
fun UpdateHearingTestScreen(
    state: AirPodsUiState, topPadding: Dp = 16.dp, bottomPadding: Dp = 16.dp,
    setATTCharacteristicValue: (ATTHandles, ByteArray) -> Unit
) {
    SettingsColumn(Modifier.verticalScroll(rememberScrollState()), spacing = 12.dp,
        topPadding = topPadding, bottomPadding = bottomPadding) {
        Text(stringResource(R.string.hearing_test_value_instruction), style = MaterialTheme.typography.bodyMedium)
        val draft = rememberHearingDraft(HearingPage.Test, { state.hearingAidData }, setATTCharacteristicValue)
        hearingTestFrequencies.forEachIndexed { index, frequency ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (ear in listOf(R.string.left, R.string.right)) {
                    val left = ear == R.string.left
                    val bands = if (left) draft.value.leftEq else draft.value.rightEq
                    OutlinedTextField(
                        value = bands[index].toString(),
                        label = { Text("$frequency · ${stringResource(ear)}") },
                        onValueChange = { text ->
                            text.toFloatOrNull()?.let { value ->
                                draft.editBand(left, index, value)
                                val side = if (left) "Left" else "Right"
                                Log.d("UpdateHearingTestScreen", "$side EQ updated at index $index to $value")
                            }
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Preview(name = "Apple")
@Composable
fun UpdateHearingTestScreenPreviewApple() = HearingTestPreview(material = false)

@Preview(name = "Material")
@Composable
fun UpdateHearingTestScreenPreviewMaterial() = HearingTestPreview(material = true)

@Composable
private fun HearingTestPreview(material: Boolean) {
    SettingsPreview(material) { UpdateHearingTestScreen(demoState, setATTCharacteristicValue = { _, _ -> }) }
}
