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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.bluetooth.att.ATTHandle
import me.kavishdevar.librepods.presentation.components.primitives.StyledConfirmationDialog
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItem
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.styledToggle
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel

@Composable
fun HearingAidScreen(
    viewModel: AppleViewModel,
    navigateBack: (() -> Unit)?,
    navigateToHearingAidAdjustments: () -> Unit,
    navigateToHearingTest: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()

    val state = uiState.state

    val aid = ControlCommandIdentifier.HEARING_AID
    val assist = ControlCommandIdentifier.HEARING_ASSIST_CONFIG
    val hearingAidEnabled = state.controlStates[aid]?.getOrNull(1)?.toInt() == 1 &&
        state.controlStates[assist]?.firstOrNull()?.toInt() == 1
    val allowed = uiState.vendorIdHook && ATTHandle.HEARING_AID.supportedBy(uiState.metadata.model)
    HearingAidControls(
        session = viewModel.currentControlSession(),
        allowed = allowed,
        hearingAidEnabled = hearingAidEnabled,
        navigateBack = navigateBack,
        navigateToHearingAidAdjustments = navigateToHearingAidAdjustments,
        navigateToHearingTest = navigateToHearingTest,
        setHearingEnabled = viewModel::setHearingEnabled
    )
}

@Composable
internal fun HearingAidControls(
    session: Long?,
    allowed: Boolean,
    hearingAidEnabled: Boolean,
    navigateBack: (() -> Unit)?,
    navigateToHearingAidAdjustments: () -> Unit,
    navigateToHearingTest: () -> Unit,
    setHearingEnabled: suspend (Boolean, Long) -> Boolean
) = key(session, allowed) {
    val verticalScrollState = rememberScrollState()
    val showDialog = remember(hearingAidEnabled) { mutableStateOf(false) }
    val failed = remember { mutableStateOf(false) }
    val saving = remember { mutableStateOf(false) }
    val operation = rememberCoroutineScope()
    val available = allowed && session != null && !saving.value

    fun change(enabled: Boolean) {
        if (session == null || !allowed || saving.value) return
        saving.value = true
        operation.launch {
            try {
                failed.value = !setHearingEnabled(enabled, session)
            } finally {
                saving.value = false
            }
        }
    }

    StyledScaffold(
        title = stringResource(R.string.hearing_aid),
        navigateBack = navigateBack
    ) { topPadding, bottomPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(verticalScrollState)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Spacer(modifier = Modifier.height(topPadding))

            if (session == null || !allowed) Text(
                stringResource(if (session == null) R.string.not_connected else R.string.att_unsupported),
                style = MaterialTheme.typography.bodyMedium
            )
            if (failed.value) Text(
                stringResource(R.string.att_unverified),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium
            )

            StyledList(title = stringResource(R.string.hearing_aid)) {
                styledToggle(
                    label = stringResource(R.string.hearing_aid),
                    checked = hearingAidEnabled,
                    enabled = available,
                    onCheckedChange = { if (it) showDialog.value = true else change(false) },
                )
                styledListItem(
                    contentText = stringResource(R.string.adjustments),
                    onClick = navigateToHearingAidAdjustments,
                    enabled = available,
                )
            }

            Text(
                text = stringResource(R.string.hearing_aid_description),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Light),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            Spacer(modifier = Modifier.height(16.dp))

            StyledListItem(
                contentText = stringResource(R.string.update_hearing_test),
                onClick = navigateToHearingTest,
                enabled = available,
            )

            Spacer(modifier = Modifier.height(bottomPadding))
        }
    }

    StyledConfirmationDialog(
        visible = available && showDialog.value,
        title = stringResource(R.string.att_enable_title),
        message = stringResource(R.string.att_enable_message),
        confirmText = stringResource(R.string.att_enable),
        dismissText = stringResource(R.string.cancel),
        onConfirm = {
            if (showDialog.value && !hearingAidEnabled) {
                showDialog.value = false
                change(true)
            }
        },
        onDismiss = { showDialog.value = false }
    )
}
