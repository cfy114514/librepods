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
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.navigation.ProtectEdits
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.bluetooth.att.ATTHandle
import me.kavishdevar.librepods.core.bluetooth.att.AttReading
import me.kavishdevar.librepods.core.bluetooth.att.AttStatus
import me.kavishdevar.librepods.data.HearingSettings
import me.kavishdevar.librepods.data.decodeHearingSettings
import me.kavishdevar.librepods.data.encodeHearingSettings
import me.kavishdevar.librepods.data.withLevels
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledConfirmationDialog
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.StyledSlider
import me.kavishdevar.librepods.presentation.components.primitives.StyledToggle
import me.kavishdevar.librepods.presentation.icons.LocalIcons
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel

@Composable
private fun VerifiedHearingStatus() {
    Text(
        stringResource(R.string.att_verified),
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite }
    )
}

@Composable
internal fun CharacteristicStatus(handle: ATTHandle, reading: AttReading?, read: () -> Unit) {
    if (reading?.status == AttStatus.READY) {
        if (reading.verifiedWrite) VerifiedHearingStatus()
        return
    }
    val status = when (reading?.status) {
        AttStatus.READING -> R.string.att_reading
        AttStatus.SAVING -> R.string.att_saving
        AttStatus.UNAVAILABLE -> R.string.att_unavailable
        AttStatus.CHANGED -> R.string.att_changed
        AttStatus.UNVERIFIED -> R.string.att_unverified
        else -> null
    }
    if (status != null) Text(
        text = stringResource(status),
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(12.dp)
    )
    if (reading?.busy != true) {
        StyledButton(modifier = Modifier.fillMaxWidth(), onClick = read) {
            Text(stringResource(if (handle == ATTHandle.LOUD_SOUND_REDUCTION) R.string.att_read_reduction else R.string.att_read))
        }
    }
}

@Composable
fun HearingAidAdjustmentsScreen(viewModel: AppleViewModel, navigateBack: (() -> Unit)?) {
    HearingEditor(viewModel, navigateBack, ATTHandle.HEARING_AID, R.string.adjustments)
}

@Composable
internal fun HearingEditor(
    viewModel: AppleViewModel,
    navigateBack: (() -> Unit)?,
    handle: ATTHandle,
    title: Int,
    hearingTest: Boolean = false
) {
    val ui by viewModel.uiState.collectAsState()
    val session = viewModel.currentControlSession()
    val reading = ui.state.characteristics[handle]
    val custom = handle == ATTHandle.TRANSPARENCY
    val allowed = ui.vendorIdHook && handle.supportedBy(ui.metadata.model) && (!custom || ui.isPremium)
    LaunchedEffect(handle, allowed, session, reading == null) {
        if (allowed && session != null && reading == null) viewModel.readCharacteristic(handle)
    }
    StyledScaffold(title = stringResource(title), navigateBack = navigateBack) { top, bottom ->
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Spacer(Modifier.height(top))
            if (!allowed || session == null) {
                Text(stringResource(if (session == null) R.string.not_connected else R.string.att_unsupported))
            } else {
                val bytes = remember(reading) { reading?.bytes() }
                val profile = remember(reading) { bytes?.let { decodeHearingSettings(handle, it) } }
                if (reading?.status == AttStatus.READY && profile != null && bytes != null) {
                    key(session, reading) {
                        HearingProfileEditor(profile, custom, hearingTest, reading.verifiedWrite) { confirmed ->
                            encodeHearingSettings(handle, bytes, confirmed)?.let { data ->
                                viewModel.saveCharacteristic(handle, reading, data)
                            }
                        }
                        if (!custom && !hearingTest) {
                            val command = ControlCommandIdentifier.HPS_GAIN_SWIPE
                            StyledToggle(
                                label = stringResource(R.string.swipe_to_control_amplification),
                                checked = ui.state.controlStates[command]?.firstOrNull()?.toInt() == 1,
                                onCheckedChange = { viewModel.setHearingSwipe(it, session) },
                                description = stringResource(R.string.swipe_amplification_description)
                            )
                        }
                    }
                } else {
                    CharacteristicStatus(handle, reading) { viewModel.readCharacteristic(handle) }
                }
            }
            Spacer(Modifier.height(bottom))
        }
    }
}

@Composable
internal fun HearingProfileEditor(
    profile: HearingSettings,
    custom: Boolean,
    hearingTest: Boolean,
    verified: Boolean = false,
    save: (HearingSettings) -> Unit
) {
    var draft by remember(profile) { mutableStateOf(profile) }
    val fields = if (hearingTest) remember(profile) { HearingInputs(profile) } else null
    val candidate = if (fields != null) fields.candidate() else draft
    val dirty = candidate != profile
    ProtectEdits(dirty)

    if (verified && !dirty) VerifiedHearingStatus()
    if (fields != null) {
        HearingTestFields(fields)
    } else {
        HearingSliders(draft, custom) { draft = it }
    }

    var review by remember(profile) { mutableStateOf<HearingSettings?>(null) }
    StyledButton(
        modifier = Modifier.fillMaxWidth(),
        enabled = candidate != null && dirty,
        onClick = { review = candidate }
    ) { Text(stringResource(R.string.att_review)) }
    if (dirty) {
        StyledButton(
            modifier = Modifier.fillMaxWidth(),
            onClick = { draft = profile; fields?.discard() }
        ) { Text(stringResource(R.string.att_undo)) }
    }
    review?.let { proposed ->
        val details = LocalResources.current.describeHearingChanges(profile, proposed, custom)
        val message = if (hearingTest) stringResource(R.string.att_save_message) + "\n\n" + details else details
        StyledConfirmationDialog(
            visible = true,
            title = stringResource(if (hearingTest) R.string.att_save_title else R.string.att_review),
            message = message,
            confirmText = stringResource(R.string.att_apply),
            dismissText = stringResource(R.string.cancel),
            onConfirm = {
                if (review === proposed && proposed == candidate) {
                    review = null
                    save(proposed)
                }
            },
            onDismiss = { review = null }
        )
    }
}

@Composable
private fun HearingSliders(draft: HearingSettings, custom: Boolean, edit: (HearingSettings) -> Unit) {
    if (custom) StyledToggle(
        label = stringResource(R.string.transparency_mode),
        description = stringResource(R.string.customize_transparency_mode_description),
        checked = draft.enabled,
        onCheckedChange = { edit(draft.copy(enabled = it)) }
    )
    var selected by remember { mutableStateOf(HearingTarget.initial(draft, custom)) }
    val target = selected
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().selectableGroup()
    ) {
        for (side in HearingTarget.entries) {
            FilterChip(
                selected = target == side,
                onClick = { selected = side },
                label = { Text(stringResource(side.label)) }
            )
        }
    }
    val shared = target == HearingTarget.Both
    if (shared) Text(
        stringResource(R.string.att_both_description),
        style = MaterialTheme.typography.bodyMedium
    )
    // Reset in-progress drags when switching ears.
    key(target) {
        val channel = target.channel(draft)
        val limit = if (shared) draft.sharedGainLimit else 1f
        StyledSlider(
            label = stringResource(R.string.amplification), independent = true,
            valueRange = if (limit > 0f) -limit..limit else -1f..1f,
            enabled = limit > 0f,
            value = if (shared) draft.netAmplification else channel.amplification,
            onValueChange = { gain ->
                edit(if (shared) draft.withLevels(gain = gain)
                    else target.edit(draft) { it.copy(amplification = gain) })
            },
            startImageVector = LocalIcons.current.SpeakerMin, endImageVector = LocalIcons.current.SpeakerMax
        )
        if (shared) StyledSlider(
            label = stringResource(R.string.balance), independent = true, valueRange = -2f..2f,
            value = draft.balance, onValueChange = { edit(draft.withLevels(pan = it)) },
            snapPoints = listOf(-2f, 0f, 2f),
            startLabel = stringResource(R.string.left), endLabel = stringResource(R.string.right)
        )
        StyledSlider(
            label = stringResource(R.string.tone), independent = true, valueRange = -1f..1f,
            value = channel.tone, onValueChange = { tone -> edit(target.edit(draft) { it.copy(tone = tone) }) },
            startLabel = stringResource(R.string.darker), endLabel = stringResource(R.string.brighter)
        )
        StyledSlider(
            label = stringResource(R.string.ambient_noise_reduction), independent = true, valueRange = 0f..1f,
            value = channel.noiseReduction,
            onValueChange = { reduction -> edit(target.edit(draft) { it.copy(noiseReduction = reduction) }) },
            startLabel = stringResource(R.string.less), endLabel = stringResource(R.string.more)
        )
        StyledToggle(
            label = stringResource(R.string.conversation_boost),
            description = stringResource(R.string.conversation_boost_description),
            checked = channel.conversationBoost,
            onCheckedChange = { boost -> edit(target.edit(draft) { it.copy(conversationBoost = boost) }) }
        )
        if (custom) TransparencyBands(draft, target, edit)
    }
}
