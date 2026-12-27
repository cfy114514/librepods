// SPDX-License-Identifier: GPL-3.0-or-later
// Adapted from Howenxiang's librepods-org/librepods#1042 (f28ec991).
package me.kavishdevar.librepods.presentation.screens.apple

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.att.ATTHandle
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.media.MediaControl
import me.kavishdevar.librepods.media.MediaCurve
import me.kavishdevar.librepods.media.MediaState
import me.kavishdevar.librepods.media.MediaStatus
import me.kavishdevar.librepods.media.MediaStorage
import me.kavishdevar.librepods.presentation.components.primitives.StyledConfirmationDialog
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.components.primitives.styledToggle
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel
import me.kavishdevar.librepods.utils.AudioOwner

@Composable
internal fun MediaEqRoute(device: AppleDevice, viewModel: AppleViewModel, navigateBack: (() -> Unit)?) {
    val app = LocalContext.current.applicationContext as LibrePodsApplication
    val service by app.activeService.collectAsStateWithLifecycle()
    val session = viewModel.currentControlSession()
    val live = key(service) {
        service?.let { running ->
            val devices by running.devices.collectAsStateWithLifecycle()
            running.takeIf { devices[device.macAddress] === device }
        }
    }
    if (live == null || session == null) {
        StyledScaffold(title = stringResource(R.string.media_eq), navigateBack = navigateBack) { top, _ ->
            Text(stringResource(R.string.not_connected), Modifier.padding(top = top).padding(16.dp))
        }
        return
    }
    val allowed by remember(viewModel) {
        viewModel.uiState.map { it.vendorIdHook && ATTHandle.HEARING_AID.supportedBy(it.metadata.model) }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(false)
    MediaEqScreen(live.mediaEq, AudioOwner(device.macAddress, session), navigateBack,
        readCurve = if (allowed) suspend { viewModel.importMediaCurve(session) } else null)
}

private enum class Prompt(@StringRes val action: Int, @StringRes val message: Int) {
    IMPORT(R.string.media_eq_import, R.string.media_eq_import_message),
    REPLACE(R.string.eq_replace_curve, R.string.eq_local_copy),
    DELETE(R.string.media_eq_delete, R.string.media_eq_delete_message)
}

@Composable
internal fun MediaEqScreen(
    control: MediaControl,
    owner: AudioOwner,
    navigateBack: (() -> Unit)?,
    readCurve: (suspend () -> MediaCurve?)? = null
) = key(control, owner) {
    LaunchedEffect(Unit) { control.open(owner) }
    val profiles by control.profiles.collectAsStateWithLifecycle()
    val state = profiles[owner] ?: MediaState()
    val curve = state.curve
    var prompt by remember { mutableStateOf<Prompt?>(null) }
    var reading by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<Int?>(null) }
    val editable = state.editable && !reading
    val canRead = readCurve != null && !state.enabled && state.editable
    LaunchedEffect(reading, canRead) {
        if (!canRead) {
            if (prompt == Prompt.IMPORT) prompt = null
            reading = false
        } else if (reading) {
            val imported = readCurve()
            failure = when {
                imported == null -> R.string.att_unavailable
                !control.finishImport(owner, state, imported) -> R.string.media_eq_import_changed
                else -> null
            }
            reading = false
        }
    }

    StyledScaffold(title = stringResource(R.string.media_eq), navigateBack = navigateBack) { top, bottom ->
        Column(
            // A focused control must scroll fully below the fixed navigation bar.
            Modifier.padding(top = top, bottom = bottom).padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            StyledList(description = stringResource(R.string.media_eq_safety)) {
                styledToggle(
                    label = stringResource(R.string.media_eq_apply),
                    description = stringResource(state.status.label()),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    checked = state.enabled,
                    enabled = state.enabled || editable,
                    onCheckedChange = { control.enable(owner, it) }
                )
                if (state.status == MediaStatus.NEED_PLAYER || state.status == MediaStatus.UNAVAILABLE) {
                    styledListItem(
                        contentText = stringResource(R.string.media_eq_player_reset),
                        enabled = editable,
                        onClick = { control.resetPlayer(owner) }
                    )
                }
            }
            when (state.storage) {
                MediaStorage.LOADING -> MediaMessage(R.string.media_eq_loading, progress = true)
                MediaStorage.LOAD_ERROR, MediaStorage.DELETE_ERROR -> {
                    val loading = state.storage == MediaStorage.LOAD_ERROR
                    MediaMessage(if (loading) R.string.storage_load_failed else R.string.media_eq_delete_error, error = true)
                    StyledList {
                        if (loading) styledListItem(
                            contentText = stringResource(R.string.storage_retry),
                            onClick = { control.retryLoad(owner) }
                        )
                        styledListItem(
                            contentText = stringResource(R.string.media_eq_delete),
                            onClick = { prompt = Prompt.DELETE }
                        )
                    }
                }
                else -> {
                    MediaEqEditor(curve, editable) { edit -> control.edit(owner, edit) }
                    if (readCurve != null) {
                        StyledList(description = if (state.enabled) stringResource(R.string.media_eq_import_off) else null) {
                            styledListItem(
                                contentText = stringResource(R.string.media_eq_import),
                                enabled = canRead && !reading,
                                onClick = { prompt = Prompt.IMPORT }
                            )
                        }
                        if (reading) MediaMessage(R.string.att_reading, progress = true)
                        else failure?.let { MediaMessage(it, error = true) }
                    }
                    when (state.storage) {
                        MediaStorage.SAVING -> MediaMessage(R.string.media_eq_saving, progress = true)
                        MediaStorage.DELETING -> MediaMessage(R.string.media_eq_deleting, progress = true)
                        MediaStorage.SAVE_ERROR -> MediaMessage(R.string.storage_save_failed, error = true)
                        else -> if (state.changed) MediaMessage(R.string.media_eq_unsaved)
                            else if (state.saved != null) MediaMessage(R.string.media_eq_saved)
                    }
                    StyledList(description = stringResource(R.string.media_eq_store)) {
                        styledListItem(
                            contentText = stringResource(if (state.saved == null) R.string.media_eq_save else R.string.eq_replace_curve),
                            enabled = editable && state.changed,
                            onClick = { if (state.saved == null) control.save(owner) else prompt = Prompt.REPLACE }
                        )
                        if (state.changed) styledListItem(
                            contentText = stringResource(R.string.att_undo),
                            enabled = editable,
                            onClick = { control.edit(owner) { state.saved ?: MediaCurve.flat } }
                        )
                        if (state.saved != null) styledListItem(
                            contentText = stringResource(R.string.media_eq_delete),
                            enabled = editable,
                            onClick = { prompt = Prompt.DELETE }
                        )
                    }
                }
            }
        }
    }
    prompt?.let { pending ->
        val action = stringResource(pending.action)
        StyledConfirmationDialog(
            visible = true,
            title = action,
            message = stringResource(pending.message),
            confirmText = action,
            dismissText = stringResource(R.string.cancel),
            onConfirm = {
                when (pending) {
                    Prompt.DELETE -> control.delete(owner)
                    Prompt.REPLACE -> control.save(owner)
                    Prompt.IMPORT -> if (canRead) reading = true
                }
                failure = null
                prompt = null
            },
            onDismiss = { prompt = null }
        )
    }
}

@Composable
private fun MediaMessage(@StringRes message: Int, progress: Boolean = false, error: Boolean = false) {
    Column(Modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(message),
            style = MaterialTheme.typography.bodyMedium,
            color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
        )
        if (progress) LinearProgressIndicator()
    }
}

@StringRes
private fun MediaStatus.label(): Int = when (this) {
    MediaStatus.OFF -> R.string.media_eq_summary
    MediaStatus.FLAT -> R.string.media_eq_flat
    MediaStatus.WAITING -> R.string.media_eq_waiting
    MediaStatus.WRONG_ROUTE -> R.string.media_eq_route
    MediaStatus.SUSPENDED -> R.string.media_eq_suspended
    MediaStatus.NEED_PLAYER -> R.string.media_eq_player
    MediaStatus.ACTIVE -> R.string.media_eq_active
    MediaStatus.UNAVAILABLE -> R.string.media_eq_unavailable
}
