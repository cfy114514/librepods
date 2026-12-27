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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.presentation.components.apple.aboutModel
import me.kavishdevar.librepods.presentation.components.apple.modelTitle
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel

private const val FIRMWARE_NOTES = "https://support.apple.com/106340"

@Composable
fun VersionScreen(viewModel: AppleViewModel, navigateBack: (() -> Unit)?) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    FirmwareScreen(uiState.metadata, navigateBack)
}

@Composable
internal fun FirmwareScreen(metadata: AppleMetadata, navigateBack: (() -> Unit)?) {
    val family = remember(metadata) { metadata.aboutModel(null, null).family }
    val build = metadata.firmwareVersion
    val decoded = build != null && build != metadata.version3.trim()
    val uriHandler = LocalUriHandler.current
    var showAddress by remember { mutableStateOf(false) }

    StyledScaffold(title = stringResource(R.string.firmware_build), navigateBack = navigateBack) { top, bottom ->
        Box(Modifier.fillMaxSize().padding(top = top, bottom = bottom), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (family != AirPodsModel.UNKNOWN) {
                    Text(family.modelTitle(), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                }
                if (build != null) {
                    SelectionContainer {
                        Text(
                            build, modifier = Modifier.semantics { heading() },
                            style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center
                        )
                    }
                }
                if (build == null || decoded) {
                    Text(
                        text = stringResource(if (decoded) R.string.firmware_decoded else R.string.firmware_unrecognized),
                        style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center
                    )
                }
                StyledList {
                    styledListItem(
                        contentText = stringResource(R.string.firmware_notes),
                        orientation = StyledListItemOrientation.Vertical,
                        onClick = {
                            showAddress = try {
                                uriHandler.openUri(FIRMWARE_NOTES)
                                false
                            } catch (_: RuntimeException) {
                                true
                            }
                        }
                    )
                }
                if (showAddress) SelectionContainer { Text(FIRMWARE_NOTES) }

                val reports = listOf(
                    metadata.version1, metadata.version2, metadata.version3.takeUnless { it == build }.orEmpty()
                )
                if (reports.any { it.isNotBlank() }) {
                    StyledList(title = stringResource(R.string.firmware_report)) {
                        reports.forEachIndexed { index, raw ->
                            if (raw.isNotBlank()) styledListItem(
                                contentText = stringResource(R.string.version) + " " + (index + 1),
                                orientation = StyledListItemOrientation.Vertical,
                                supportingContent = {
                                    SelectionContainer {
                                        Text(raw, style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
