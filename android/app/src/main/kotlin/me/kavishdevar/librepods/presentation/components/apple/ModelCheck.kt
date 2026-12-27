// SPDX-License-Identifier: GPL-3.0-or-later
package me.kavishdevar.librepods.presentation.components.apple

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.core.devices.ModelReport
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledDialogFrame

private val reportedNumber = Regex("A[0-9]{4}")

internal data class AboutModel(val number: String?, val family: AirPodsModel, val live: Boolean)

@Composable
internal fun AirPodsModel.modelTitle(): String = when (this) {
    AirPodsModel.AIRPODS_5_WCC -> stringResource(R.string.model_wireless_case)
    AirPodsModel.AIRPODS_PRO_2_LIGHTNING -> stringResource(R.string.model_magsafe_case, "Lightning")
    AirPodsModel.AIRPODS_PRO_2_USBC -> stringResource(R.string.model_magsafe_case, "USB-C")
    AirPodsModel.UNKNOWN -> stringResource(R.string.connection_health_unknown)
    else -> AirPodsSpecs.getSpec(this).name
}

internal fun AppleMetadata.aboutModel(report: ModelReport?, session: Long?): AboutModel {
    val number = modelNumber.takeIf { reportedNumber.matches(it) }
    val family = if (number == null) model else AirPodsModel.fromModelNumber(number)
    return AboutModel(number, family, number != null && report?.number == number && report.session == session)
}

/** Accept printed A-numbers and a four-digit shortcut. Never extract a
 * plausible fragment from a longer serial number, case label or paste. */
internal fun printedNumber(raw: String): String? {
    if (raw.length > 16) return null
    val value = raw.trim()
    val digits = when (value.firstOrNull()) {
        'a', 'A', 'Ａ', 'ａ' -> value.drop(1).trimStart()
        else -> value
    }
    if (digits.length != 4) return null
    return buildString {
        append('A')
        for (d in digits) append(d.digitToIntOrNull() ?: return null)
    }
}

internal data class PrintedModel(val number: String, val family: AirPodsModel, @StringRes val result: Int?)

internal fun AboutModel.lookup(input: String): PrintedModel? {
    val printed = printedNumber(input) ?: return null
    val family = AirPodsModel.fromModelNumber(printed)
    val result = when {
        family == AirPodsModel.UNKNOWN -> R.string.model_unlisted
        number == null || this.family == AirPodsModel.UNKNOWN -> null
        printed == number -> R.string.model_agrees
        family == this.family -> R.string.model_related
        else -> R.string.model_differs
    }
    return PrintedModel(printed, family, result)
}

@Composable
internal fun AboutModel.label(): String = when {
    number == null -> stringResource(R.string.model_report_missing)
    live -> stringResource(R.string.model_report_live, number)
    else -> stringResource(R.string.model_report_saved, number)
}

@Composable
internal fun ModelCheck(model: AboutModel, dismiss: () -> Unit) {
    var input by remember { mutableStateOf("") }
    var oversized by remember { mutableStateOf(false) }
    val match = remember(model, input) { model.lookup(input) }
    StyledDialogFrame(stringResource(R.string.model_check), dismiss) {
        Column {
            if (model.family != AirPodsModel.UNKNOWN) Text(model.family.modelTitle(), style = MaterialTheme.typography.titleMedium)
            Text(model.label(), style = MaterialTheme.typography.bodyMedium)
        }
        Text(stringResource(R.string.model_lookup_detail), style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            value = input,
            onValueChange = {
                oversized = it.length > 16
                input = if (oversized) "" else it
            },
            label = { Text(stringResource(R.string.model_printed)) },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Ascii, capitalization = KeyboardCapitalization.Characters,
                autoCorrectEnabled = false
            ),
            singleLine = true,
            isError = oversized || (match == null && input.count(Char::isDigit) >= 4),
            supportingText = { if (match == null) Text(stringResource(R.string.model_format)) },
            modifier = Modifier.fillMaxWidth()
        )
        if (match != null) {
            Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
                Text(match.number, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                if (match.family != AirPodsModel.UNKNOWN) {
                    Text(match.family.modelTitle(), style = MaterialTheme.typography.titleMedium)
                }
                match.result?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium) }
            }
        }
        StyledButton(onClick = dismiss, modifier = Modifier.fillMaxWidth()) { Text(stringResource(android.R.string.ok)) }
    }
}
