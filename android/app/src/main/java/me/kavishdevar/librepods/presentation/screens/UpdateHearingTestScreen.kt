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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.bluetooth.ATTHandles
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsUiState
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsViewModel
import me.kavishdevar.librepods.presentation.viewmodel.demoState

@Composable
fun UpdateHearingTestRoute(viewModel: AirPodsViewModel) {
    val state by viewModel.uiState.collectAsState()

    SettingsHost { topPadding, bottomPadding ->
        UpdateHearingTestScreen(
            state = state,
            topPadding = topPadding,
            bottomPadding = bottomPadding,
            setATTCharacteristicValue = viewModel::setATTCharacteristicValue
        )
    }
}

@Composable
fun UpdateHearingTestScreen(
    state: AirPodsUiState,
    topPadding: Dp = 16.dp,
    bottomPadding: Dp = 16.dp,
    setATTCharacteristicValue: (ATTHandles, ByteArray) -> Unit
) {
    val verticalScrollState = rememberScrollState()

    SettingsColumn(
        modifier = Modifier.verticalScroll(verticalScrollState),
        spacing = 16.dp,
        alignment = Alignment.CenterHorizontally,
        topPadding = topPadding,
        bottomPadding = bottomPadding
    ) {
        Text(
            text = stringResource(R.string.hearing_test_value_instruction),
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
        )
        val draft = rememberHearingDraft(HearingPage.Test, { state.hearingAidData }, setATTCharacteristicValue)
        val frequencies =
            listOf("250Hz", "500Hz", "1kHz", "2kHz", "3kHz", "4kHz", "6kHz", "8kHz")

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Spacer(modifier = Modifier.width(60.dp))
            for (ear in listOf(R.string.left, R.string.right)) {
                Text(
                    text = stringResource(ear),
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelMediumEmphasized
                )
            }
        }

        frequencies.forEachIndexed { index, freq ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = freq,
                    modifier = Modifier
                        .width(60.dp)
                        .align(Alignment.CenterVertically),
                    textAlign = TextAlign.End,
                    style = MaterialTheme.typography.labelSmall
                )
                for ((side, bands) in listOf("Left" to draft.value.leftEq, "Right" to draft.value.rightEq)) {
                    OutlinedTextField(
                        value = bands[index].toString(),
                        onValueChange = { text ->
                            text.toFloatOrNull()?.let { value ->
                                draft.editBand(side == "Left", index, value)
                                Log.d("UpdateHearingTestScreen", "$side EQ updated at index $index to $value")
                            }
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        textStyle = TextStyle(fontFamily = FontFamily(Font(R.font.sf_pro)), fontSize = 14.sp),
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
