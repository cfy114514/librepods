package me.kavishdevar.librepods.presentation.screens.apple

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.navigation.ProtectEdits
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.AACPPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.PacketSummary
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.delete
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.AACPPacketType
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.BatteryInfoPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.ControlCommandPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.EarDetectionResponsePacket
import me.kavishdevar.librepods.core.devices.DeviceComponent
import me.kavishdevar.librepods.core.devices.PacketDestination
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledInputField
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.icons.richText
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel
import me.kavishdevar.librepods.utils.nonScaledSp

@Composable
fun DebugRoute(
    viewModel: AppleViewModel,
    navigateBack: (() -> Unit)?
) {
    val packets by viewModel.controls.packetTrace.collectAsState()

    DebugScreen(
        packets = packets,
        navigateBack = navigateBack,
        sendPacket = viewModel::sendRawPacket,
    )
}

@Composable
fun DebugScreen(
    packets: List<AACPPacket>,
    navigateBack: (() -> Unit)?,
    sendPacket: suspend (ByteArray) -> Boolean,
) {
    val scope = rememberCoroutineScope()
    val sending = remember { mutableStateOf(false) }

    StyledScaffold(
        title = stringResource(R.string.debug_title),
        navigateBack = navigateBack
    ) { topPadding, bottomPadding ->
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(modifier = Modifier.height(topPadding))

            val inputState = remember { TextFieldState() }
            val focusRequester = remember { FocusRequester() }

            val success = remember { mutableStateOf(false) }
            val sent = remember { mutableStateOf<String?>(null) }
            val firstPacketSent = remember { mutableStateOf(false) }

            LaunchedEffect(Unit) {
                focusRequester.requestFocus()
            }

            val hex = inputState.text.toString().replace(" ", "")
            ProtectEdits(hex.isNotEmpty() && hex != sent.value)
            val valid = hex.length in 12..2048 && hex.length % 2 == 0 &&
                hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

            StyledInputField(
                inputState = inputState,
                focusRequester = focusRequester,
                placeholder = stringResource(R.string.debug_hex_data),
            )

            StyledButton(
                modifier = Modifier
                    .fillMaxWidth(),
                onClick = {
                    if (valid && !sending.value) {
                        val data = hex.hexToByteArray()
                        sending.value = true
                        firstPacketSent.value = false
                        scope.launch {
                            try {
                                success.value = sendPacket(data)
                                if (success.value) sent.value = hex
                                firstPacketSent.value = true
                            } finally {
                                sending.value = false
                            }
                        }
                    }
                },
                enabled = valid && !sending.value
            ) {
                val text = richText("\\icon{Send,onPrimary} " + stringResource(R.string.debug_send))
                Text(
                    text = text.text,
                    inlineContent = text.inlineContent,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimary,
                    textAlign = TextAlign.Center
                )
            }

            if (firstPacketSent.value) {
                Text(
                    text = stringResource(if (success.value) R.string.debug_sent else R.string.debug_failed),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (success.value) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center
                )
            }

            StyledList(
                modifier = Modifier
                    .weight(1f),
                scrollEnabled = true,
                title = stringResource(R.string.debug_packets, packets.size),
            ) {
                packets.asReversed().forEach { packet ->
                    styledListItem(
                        content = {
                            val text = richText(
                                if (packet.type == AACPPacketType.MESSAGE) {
                                    when (packet) {
                                        is EarDetectionResponsePacket -> {
                                            val left = packet.componentStates.find { it.component == DeviceComponent.LEFT }
                                            val right = packet.componentStates.find { it.component == DeviceComponent.RIGHT }
                                            val HEADSET = packet.componentStates.find { it.component == DeviceComponent.HEADSET }

                                            if (left != null && right != null) {
                                                "\\icon{LeftCircleFill} ${left.status.name} " +
                                                    "\\icon{RightCircleFill} ${right.status.name}"
                                            } else {
                                                HEADSET?.status?.name ?: "Unknown"
                                            }
                                        }

                                        is ControlCommandPacket -> {
                                            val controlCommand = packet.controlCommand
                                            "${controlCommand.identifier.name} - ${controlCommand.value.toHexString()}"
                                        }

                                        is BatteryInfoPacket -> {
                                            "Battery Info"
                                        }

                                        else -> packet.opcode.toString()
                                    }
                                } else {
                                    packet.type.toString()
                                }
                            )

                            Text(
                                text = text.text,
                                inlineContent = text.inlineContent,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        },
                        supportingContent = {
                            val text = richText(
                                when (packet) {
                                    is BatteryInfoPacket -> buildString {
                                        for (battery in packet.batteries) {
                                            append("${battery.component} ${battery.status} ${battery.level}\n")
                                        }
                                    }
                                    is PacketSummary -> pluralStringResource(R.plurals.debug_hidden, packet.byteCount, packet.byteCount)
                                    else -> packet.payload.toHexString()
                                }
                            )
                            Text(
                                text = text.text,
                                inlineContent = text.inlineContent,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onBackground.copy(0.8f)
                            )
                        },
                        leadingContent = {
                            val text = richText(
                                when (packet.destination) {
                                    PacketDestination.HOST -> "\\icon{Incoming,primary}"
                                    PacketDestination.DEVICE -> "\\icon{Outgoing,tertiary}"
                                }
                            )
                            Text(
                                text = text.text,
                                inlineContent = text.inlineContent,
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 28.nonScaledSp()),
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        },
                        orientation = StyledListItemOrientation.Vertical,
                        onClick = if (packet is ControlCommandPacket) {
                            {
                                inputState.edit {
                                    delete(0, inputState.text.length)
                                    append(packet.rawPacket.toHexString())
                                }
                            }
                        } else null
                    )
                }
            }

            Spacer(modifier = Modifier.padding(top = bottomPadding))
        }
    }
}
