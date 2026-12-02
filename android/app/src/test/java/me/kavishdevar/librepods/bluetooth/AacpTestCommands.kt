package me.kavishdevar.librepods.bluetooth

import me.kavishdevar.librepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers

internal fun AACPManager.observeCommand(
    id: ControlCommandIdentifiers,
    receive: AACPManager.ControlCommandListener.(AACPManager.ControlCommand) -> Unit
): AACPManager.ControlCommandListener = object : AACPManager.ControlCommandListener {
    override fun onControlCommandReceived(controlCommand: AACPManager.ControlCommand) = receive(controlCommand)
}.also { registerControlCommandListener(id, it) }

internal fun AACPManager.controlPacket(id: Byte, data: ByteArray) =
    createDataPacket(createControlCommandPacket(id, data))

internal fun AACPManager.storeControlPacket(packet: ByteArray, canStore: () -> Boolean = { true }) =
    storeReceivedControlCommand(NativeAacp.inspectFrame(packet), canStore)
