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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.navigation.ProtectEdits
import me.kavishdevar.librepods.core.bluetooth.att.ATTHandle
import me.kavishdevar.librepods.core.bluetooth.att.AttReading
import me.kavishdevar.librepods.data.HearingSettings
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel

@Composable
fun UpdateHearingTestRoute(viewModel: AppleViewModel, navigateBack: (() -> Unit)?) {
    HearingEditor(viewModel, navigateBack, ATTHandle.HEARING_AID, R.string.update_hearing_test, hearingTest = true)
}

private val frequencies = listOf(250, 500, 1000, 2000, 3000, 4000, 6000, 8000)

private val decimal = Regex("[0-9]+([.,][0-9]+)?")

internal fun parseLoss(text: String): Float? = text.trim().takeIf(decimal::matches)
    ?.replace(',', '.')?.toFloatOrNull()?.takeIf { it in 0f..100f }

@Composable
internal fun HearingTestFields(profile: HearingSettings, reading: AttReading, edit: (HearingSettings) -> Unit) {
    val original = remember(reading) { (profile.left.eq + profile.right.eq).map { it.toString() } }
    val fields = remember(reading) { mutableStateListOf<String>().apply { addAll(original) } }
    ProtectEdits(fields.toList() != original)

    fun update() {
        val values = fields.map { parseLoss(it) ?: return edit(profile) }
        edit(profile.copy(
            left = profile.left.copy(eq = values.take(8).toFloatArray()),
            right = profile.right.copy(eq = values.drop(8).toFloatArray())
        ))
    }

    Text(stringResource(R.string.att_eq_range), style = MaterialTheme.typography.bodyMedium)
    frequencies.forEachIndexed { band, hz ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.att_frequency, hz), modifier = Modifier.width(70.dp),
                style = MaterialTheme.typography.labelMedium)
            for (side in 0..1) {
                val index = band + 8 * side
                val label = stringResource(if (side == 0) R.string.left else R.string.right)
                val description = stringResource(R.string.att_eq_side, label, hz)
                OutlinedTextField(
                    value = fields[index],
                    onValueChange = { text ->
                        fields[index] = text
                        update()
                    },
                    label = { Text(label) },
                    singleLine = true,
                    isError = parseLoss(fields[index]) == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f).semantics { contentDescription = description }
                )
            }
        }
    }
}
