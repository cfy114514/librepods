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

package me.kavishdevar.librepods.presentation.screens.apple

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.att.ATTHandle
import me.kavishdevar.librepods.data.HearingSettings
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel

@Composable
fun UpdateHearingTestRoute(viewModel: AppleViewModel, navigateBack: (() -> Unit)?) {
    HearingEditor(viewModel, navigateBack, ATTHandle.HEARING_AID, R.string.update_hearing_test, hearingTest = true)
}

internal val hearingFrequencies = listOf(250, 500, 1000, 2000, 3000, 4000, 6000, 8000)

private val decimal = Regex("[0-9]+([.,][0-9]+)?")
private val maximumLoss = 100.toBigDecimal()

internal fun parseLoss(text: String): Float? {
    val raw = text.trim()
    if (raw.length > 64 || !decimal.matches(raw)) return null
    // Rounding to the device's float first would turn 100.0000001 into a valid 100.
    val number = raw.replace(',', '.').toBigDecimalOrNull() ?: return null
    if (number > maximumLoss) return null
    return number.toFloat().takeUnless { it == 0f && number.signum() != 0 }
}

/** Untouched results from another device can be outside our input range. */
internal class HearingInputs(private val profile: HearingSettings) {
    private val values = profile.left.eq + profile.right.eq
    private val original = values.map { it.toString().removeSuffix(".0") }
    val fields = mutableStateListOf<String>().apply { addAll(original) }

    fun discard() {
        original.forEachIndexed { index, text -> fields[index] = text }
    }

    fun value(index: Int): Float? {
        if (fields[index] == original[index]) return values[index]
        val parsed = parseLoss(fields[index]) ?: return null
        return if (parsed == values[index]) values[index] else parsed
    }

    fun candidate(): HearingSettings? {
        if (fields.toList() == original) return profile
        val parsed = FloatArray(values.size) { value(it) ?: return null }
        return profile.copy(
            left = profile.left.copy(eq = parsed.copyOfRange(0, 8)),
            right = profile.right.copy(eq = parsed.copyOfRange(8, 16))
        )
    }
}

@Composable
internal fun HearingTestFields(input: HearingInputs) {
    Text(stringResource(R.string.att_eq_range), style = MaterialTheme.typography.bodyMedium)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < 280.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            hearingFrequencies.forEachIndexed { band, hz ->
                @Composable fun result(side: Int, modifier: Modifier) {
                    val index = band + 8 * side
                    val label = stringResource(if (side == 0) R.string.left else R.string.right)
                    val description = stringResource(R.string.att_eq_side, label, hz)
                    OutlinedTextField(
                        value = input.fields[index],
                        onValueChange = { input.fields[index] = it },
                        label = { Text(label) },
                        singleLine = true,
                        isError = input.value(index) == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = modifier.semantics { contentDescription = description }
                    )
                }
                if (stacked) {
                    Text(stringResource(R.string.att_frequency, hz), style = MaterialTheme.typography.labelLarge)
                    result(0, Modifier.fillMaxWidth())
                    result(1, Modifier.fillMaxWidth())
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.att_frequency, hz), modifier = Modifier.width(70.dp),
                            style = MaterialTheme.typography.labelMedium)
                        result(0, Modifier.weight(1f))
                        result(1, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
