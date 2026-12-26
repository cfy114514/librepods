package me.kavishdevar.librepods.presentation.screens.apple

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.delete
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.aacp.DiagnosticEntry
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.AACPPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.AACPPacketType
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.BatteryInfoPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.ControlCommandPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.EarDetectionResponsePacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.PacketSummary
import me.kavishdevar.librepods.core.devices.PacketDestination
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledIconButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledInputField
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemContent
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.icons.LocalIcons
import me.kavishdevar.librepods.presentation.navigation.ProtectEdits
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel

@Composable
fun DebugRoute(
    viewModel: AppleViewModel,
    navigateBack: (() -> Unit)?
) {
    key(viewModel) {
        val packets by viewModel.controls.packetTrace.collectAsStateWithLifecycle()
        DebugScreen(
            packets = packets,
            navigateBack = navigateBack,
            sendPacket = viewModel::sendRawPacket
        )
    }
}

@Composable
internal fun DebugScreen(
    packets: List<DiagnosticEntry>,
    navigateBack: (() -> Unit)?,
    sendPacket: suspend (ByteArray) -> Boolean,
) {
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val scrolled by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0 } }
    // Keep the editor and its navigation guard alive when scrolling it off screen.
    val input = remember { TextFieldState() }
    val hex by remember { derivedStateOf { input.text.toString().replace(" ", "") } }
    var sending by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<Boolean?>(null) }
    ProtectEdits(hex.isNotEmpty() && hex != sent)

    StyledScaffold(
        title = stringResource(R.string.debug_title),
        navigateBack = navigateBack,
        actionButtons = listOf(
            { haze ->
                StyledIconButton(
                    hazeInput = haze,
                    enabled = scrolled,
                    onClick = { scope.launch { list.scrollToItem(0) } }
                ) {
                    Icon(Icons.Default.KeyboardArrowUp, stringResource(R.string.trace_top))
                }
            }
        )
    ) { topPadding, bottomPadding ->
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = topPadding + 16.dp, bottom = bottomPadding + 16.dp)
        ) {
            item(key = "editor") {
                PacketEditor(input, hex, sending, result) { submitted ->
                    if (sending) return@PacketEditor
                    sending = true
                    result = null
                    scope.launch {
                        try {
                            val success = sendPacket(submitted.hexToByteArray())
                            if (success) sent = submitted
                            result = success
                        } finally {
                            sending = false
                        }
                    }
                }
                Text(
                    text = stringResource(R.string.debug_packets, packets.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp)
                        .semantics { heading() }
                )
            }
            if (packets.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = stringResource(R.string.trace_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                    )
                }
            }
            // The header stays put at the top. Below it, keep the visible entry
            // anchored by id even as the full history evicts an older entry.
            items(
                count = packets.size,
                key = { position -> packets[packets.lastIndex - position].id },
                contentType = { "report" }
            ) { position ->
                val packet = packets[packets.lastIndex - position].packet
                DiagnosticRow(packet, position, packets.size, input)
            }
        }
    }
}

@Composable
private fun PacketEditor(
    input: TextFieldState,
    hex: String,
    sending: Boolean,
    result: Boolean?,
    onSubmit: (String) -> Unit
) {
    val valid = remember(hex) {
        hex.length in 12..2048 && hex.length % 2 == 0 &&
            hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        StyledInputField(
            inputState = input,
            focusRequester = remember { FocusRequester() },
            placeholder = stringResource(R.string.debug_hex_data)
        )
        StyledButton(
            modifier = Modifier.fillMaxWidth(),
            onClick = { if (valid && !sending) onSubmit(hex) },
            enabled = valid && !sending
        ) {
            val foreground = if (valid && !sending) LocalContentColor.current
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
            Icon(LocalIcons.current.Send, null, Modifier.size(20.dp), tint = foreground)
            Text(
                text = stringResource(R.string.debug_send),
                style = MaterialTheme.typography.labelLarge,
                color = foreground,
                modifier = Modifier.weight(1f, fill = false).padding(horizontal = 6.dp),
                textAlign = TextAlign.Center
            )
        }
        if (result != null) {
            Text(
                text = stringResource(if (result) R.string.debug_sent else R.string.debug_failed),
                style = MaterialTheme.typography.labelMedium,
                color = if (result) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun DiagnosticRow(packet: AACPPacket, index: Int, count: Int, input: TextFieldState) {
    val incoming = packet.destination == PacketDestination.HOST
    StyledListItemContent(
        index = index,
        count = count,
        orientation = StyledListItemOrientation.Vertical,
        onClick = if (packet is ControlCommandPacket) {
            {
                input.edit {
                    delete(0, length)
                    append(packet.rawPacket.toHexString())
                }
            }
        } else null,
        content = {
            val title = when {
                packet.type != AACPPacketType.MESSAGE -> packet.type.toString()
                packet is EarDetectionResponsePacket -> packet.componentStates.joinToString(" · ") {
                    "${it.component} ${it.status}"
                }
                packet is ControlCommandPacket -> "${packet.controlCommand.identifier.name} · ${packet.controlCommand.value.toHexString()}"
                packet is BatteryInfoPacket -> stringResource(R.string.battery)
                else -> packet.opcode.toString()
            }
            Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        },
        supportingContent = {
            val detail = when (packet) {
                is BatteryInfoPacket -> packet.batteries.joinToString("\n") {
                    "${it.component} ${it.status} ${if (it.level in 0..100) "${it.level}%" else "—"}"
                }
                is ControlCommandPacket, is EarDetectionResponsePacket -> packet.payload.toHexString()
                else -> {
                    val bytes = (packet as? PacketSummary)?.byteCount ?: packet.payload.size
                    pluralStringResource(R.plurals.debug_hidden, bytes, bytes)
                }
            }
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        },
        leadingContent = {
            Icon(
                imageVector = if (incoming) LocalIcons.current.Incoming else LocalIcons.current.Outgoing,
                contentDescription = stringResource(if (incoming) R.string.trace_incoming else R.string.trace_outgoing),
                tint = if (incoming) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
            )
        }
    )
}
