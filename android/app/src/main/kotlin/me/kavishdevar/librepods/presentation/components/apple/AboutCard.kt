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

package me.kavishdevar.librepods.presentation.components.apple

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.core.devices.ModelReport
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledDialogFrame
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme

private data class Serial(@StringRes val part: Int, val value: String)

private enum class AboutDetail { MODEL, SERIALS }

@Composable
internal fun AboutCard(
    metadata: AppleMetadata,
    report: ModelReport?,
    session: Long?,
    navigateToVersion: () -> Unit
) {
    val model = remember(metadata, report, session) { metadata.aboutModel(report, session) }
    val serials = remember(metadata, model.family) {
        buildList<Serial> {
            fun include(@StringRes label: Int, value: String) {
                if (value.isNotBlank()) add(Serial(label, value.trim()))
            }
            include(R.string.headphones, metadata.serialNumber)
            if (!AirPodsSpecs.getSpec(model.family).isHeadset) {
                include(R.string.left, metadata.leftSerialNumber)
                include(R.string.right, metadata.rightSerialNumber)
            }
        }
    }
    // Do not keep a serial number visible after leaving, switching devices,
    // replacing a control session or receiving a different set of serials.
    var detail by remember(session, model.number, serials) { mutableStateOf<AboutDetail?>(null) }
    if (detail != null) {
        LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { detail = null }
    }
    StyledList(title = stringResource(R.string.about)) {
        styledListItem(
            contentText = stringResource(R.string.model_name),
            supportingText = model.family.modelTitle(),
            orientation = StyledListItemOrientation.Vertical
        )
        styledListItem(
            contentText = stringResource(R.string.model_number),
            supportingText = model.label(),
            orientation = StyledListItemOrientation.Vertical,
            onClick = { detail = AboutDetail.MODEL }
        )
        styledListItem(
            contentText = stringResource(R.string.serial_number),
            supportingText = stringResource(if (serials.isEmpty()) R.string.not_available else R.string.reveal_serials),
            onClick = if (serials.isEmpty()) null else { { detail = AboutDetail.SERIALS } }
        )
        styledListItem(
            contentText = stringResource(R.string.version),
            supportingText = metadata.firmwareVersion ?: metadata.version3.ifBlank { null },
            onClick = navigateToVersion
        )
    }

    when (detail) {
        AboutDetail.MODEL -> ModelCheck(model) { detail = null }
        AboutDetail.SERIALS -> SerialNumbers(serials) { detail = null }
        null -> Unit
    }
}

@Composable
private fun SerialNumbers(values: List<Serial>, dismiss: () -> Unit) {
    StyledDialogFrame(stringResource(R.string.serial_number), dismiss) {
        for (entry in values) {
            Column {
                Text(stringResource(entry.part), style = MaterialTheme.typography.labelLarge)
                SelectionContainer {
                    Text(entry.value, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        StyledButton(onClick = dismiss, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(android.R.string.ok))
        }
    }
}

@Preview
@Composable
private fun AboutCardPreview() {
    LibrePodsTheme(design = Design(system = DesignSystem.Apple)) {
        AboutCard(
            AppleMetadata(modelNumber = "A2084", serialNumber = "Example", version3 = "9A348"),
            report = ModelReport(1, "A2084"),
            session = 1,
            navigateToVersion = {}
        )
    }
}
