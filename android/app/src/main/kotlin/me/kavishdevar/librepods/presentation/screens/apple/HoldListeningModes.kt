package me.kavishdevar.librepods.presentation.screens.apple

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.SharedListeningModes
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.navigation.ProtectEdits

private enum class HoldMode(val id: Int, val label: Int, val description: Int, val icon: Int) {
    Off(1, R.string.off, R.string.listening_mode_off_description, R.drawable.ic_listening_off),
    Transparency(3, R.string.transparency, R.string.listening_mode_transparency_description, R.drawable.ic_transparency),
    Adaptive(4, R.string.adaptive, R.string.listening_mode_adaptive_description, R.drawable.ic_adaptive),
    Cancellation(2, R.string.noise_cancellation, R.string.listening_mode_noise_cancellation_description,
        R.drawable.ic_noise_cancellation);

    val bit = 1 shl (id - 1)
}

/** Keep the original immediate toggles for working lists. An empty list cannot
 * reach the two-mode minimum one toggle at a time, so stage a replacement. */
@Composable
internal fun HoldListeningModes(
    session: Long?,
    modes: List<Int>,
    local: Int?,
    shared: SharedListeningModes?,
    toggle: (Int) -> Unit,
    repair: suspend (Long, SharedListeningModes, Int) -> Boolean,
    request: @Composable (Long) -> Unit
) = key(session, modes, local != null, shared) {
    val missing = local == null && (session == null || shared == null)
    val fixing = !missing && local == null && shared?.needsRepair == true
    val initial = shared?.selected ?: 0
    var draft by remember { mutableIntStateOf(initial) }
    var sending by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf<Boolean?>(null) }
    val scope = rememberCoroutineScope()
    val selected = local ?: if (fixing) draft else initial
    val dirty = fixing && draft != initial
    ProtectEdits(dirty)
    val hint = when {
        missing && session == null -> R.string.not_connected
        missing -> R.string.stem_list_unavailable
        fixing -> R.string.stem_list_repair
        selected.countOneBits() <= 2 -> R.string.stem_list_minimum
        else -> R.string.press_and_hold_listening_mode_description
    }
    StyledList(
        title = stringResource(R.string.listening_mode),
        description = stringResource(hint),
        key = modes
    ) {
        for (mode in HoldMode.entries) {
            if (mode.id !in modes) continue
            val checked = selected and mode.bit != 0
            styledListItem(
                contentText = stringResource(mode.label),
                supportingText = stringResource(mode.description),
                selected = checked,
                enabled = !missing && !sending && (fixing || !checked || selected.countOneBits() > 2),
                onClick = {
                    if (fixing) {
                        draft = draft xor mode.bit
                        sent = null
                    } else toggle(mode.bit)
                },
                orientation = StyledListItemOrientation.Vertical,
                leadingContent = {
                    Icon(
                        painter = painterResource(mode.icon),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.height(42.dp).wrapContentWidth()
                    )
                }
            )
        }
    }
    if (fixing && session != null) {
        Spacer(Modifier.height(12.dp))
        StyledButton(
            modifier = Modifier.fillMaxWidth(),
            enabled = !sending && sent != true && shared.replacement(shared, draft) != null,
            onClick = {
                if (!sending && sent != true) {
                    val choice = draft
                    sending = true
                    scope.launch {
                        try {
                            val submitted = repair(session, shared, choice)
                            // Until a report arrives show what the earbuds last reported,
                            // even if they return the same unusable list a second time.
                            if (submitted) draft = initial
                            sent = submitted
                        } finally {
                            sending = false
                        }
                    }
                }
            }
        ) {
            Text(stringResource(if (sending) R.string.waiting_ellipsis else R.string.att_apply))
        }
        if (dirty) {
            Spacer(Modifier.height(8.dp))
            TextButton(
                modifier = Modifier.fillMaxWidth(), enabled = !sending,
                onClick = { draft = initial; sent = null }
            ) { Text(stringResource(R.string.att_undo)) }
        }
        sent?.let { sentToHeadphones ->
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(if (sentToHeadphones) R.string.stem_list_sent else R.string.control_request_unsent),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
    }
    if ((missing || fixing) && session != null && !sending) {
        Spacer(Modifier.height(12.dp))
        request(session)
    }
}
