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

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.aacp.types.CustomEq
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import me.kavishdevar.librepods.presentation.viewmodel.AppleUiState
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel

@Composable
fun EqualizerRoute(viewModel: AppleViewModel, navigateBack: (() -> Unit)?) {
    val state by viewModel.uiState.collectAsState()
    val owner = viewModel.currentControlSession()?.takeIf { (state.metadata.firmwareMajor ?: 0) >= 9 }
    EqualizerScreen(
        uiState = state,
        navigateBack = navigateBack,
        session = owner,
        setCustomEqEnabled = { enabled -> owner?.let { viewModel.setCustomEqEnabled(enabled, it) } },
        setCustomEq = { low, mid, high -> owner?.let { viewModel.setCustomEq(low, mid, high, it) } },
        saveCurve = { previous, next ->
            viewModel.updateSettings { it.updateSavedEq(previous, next) }
        }
    )
}

@Composable
internal fun EqualizerScreen(
    uiState: AppleUiState,
    navigateBack: (() -> Unit)?,
    setCustomEqEnabled: (Boolean) -> Unit,
    setCustomEq: (Int, Int, Int) -> Unit,
    session: Long?,
    saveCurve: (CustomEq?, CustomEq?) -> Unit = { _, _ -> }
) {
    val saved = uiState.settings.savedEq?.takeIf(CustomEq::isEnabled)
    val known = uiState.state.editableEq
    val eq = known ?: CustomEq(1, 50, 50, 50)
    val custom = eq.isEnabled()
    val canEdit = session != null && custom
    val write by rememberUpdatedState(setCustomEq)
    val edit = rememberLevelEdit(session.takeIf { custom }, eq) {
        EqualizerEdit(eq) { low, mid, high -> write(low, mid, high) }
    }
    StyledScaffold(title = stringResource(R.string.equalizer), navigateBack = navigateBack) { top, bottom ->
        Column(
            modifier = Modifier.padding(horizontal = 16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(Modifier.height(top))
            StyledList {
                styledListItem(
                    contentText = stringResource(R.string.recommended),
                    selected = known != null && !custom,
                    enabled = session != null,
                    onClick = {
                        if ((custom || known == null) && session != null) {
                            edit.flush()
                            setCustomEqEnabled(false)
                        }
                    }
                )
                styledListItem(
                    contentText = stringResource(R.string.custom),
                    selected = custom,
                    enabled = session != null,
                    onClick = { if (!custom && session != null) setCustomEqEnabled(true) }
                )
            }
            val hint = when {
                session == null -> R.string.att_unsupported
                uiState.state.requestedEq != null -> R.string.eq_unconfirmed
                known == null -> R.string.eq_no_report
                else -> null
            }
            if (hint != null) {
                Text(
                    stringResource(hint),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            AnimatedVisibility(visible = custom) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    EqualizerCard(edit, canEdit, saved)
                    ResetCurve(edit, canEdit)
                    SavedEqualizer(edit, saved, canEdit, saveCurve)
                }
            }
            Spacer(Modifier.height(bottom))
        }
    }
}

@Composable
private fun ResetCurve(edit: EqualizerEdit, canEdit: Boolean) {
    StyledButton(
        onClick = edit::resetOrUndo,
        modifier = Modifier.fillMaxWidth(),
        isInteractive = false,
        enabled = canEdit && (edit.canReset || edit.canUndo)
    ) {
        Text(
            text = stringResource(if (edit.canUndo) R.string.undo else R.string.reset),
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

@Composable
private fun PreviewEqualizer(system: DesignSystem) {
    LibrePodsTheme(design = Design(system = system)) {
        var eq by remember { mutableStateOf(CustomEq(2, 72, 42, 64)) }
        EqualizerScreen(
            uiState = AppleUiState(state = AppleState(customEq = eq)),
            navigateBack = null,
            setCustomEqEnabled = { eq = eq.copy(state = if (it) 2 else 1) },
            setCustomEq = { low, mid, high -> eq = eq.copy(low = low, mid = mid, high = high) },
            session = 1L
        )
    }
}

@Preview(name = "Apple")
@Composable
private fun EqualizerScreenPreviewApple() = PreviewEqualizer(DesignSystem.Apple)

@Preview(name = "Material")
@Composable
private fun EqualizerScreenPreviewMaterial() = PreviewEqualizer(DesignSystem.Material)
