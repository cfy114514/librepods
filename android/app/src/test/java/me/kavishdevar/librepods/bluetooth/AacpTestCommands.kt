package me.kavishdevar.librepods.bluetooth

import me.kavishdevar.librepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers

internal fun AACPManager.observeCommand(
    id: ControlCommandIdentifiers,
    receive: AACPManager.ControlCommandListener.(AACPManager.ControlCommand) -> Unit
): AACPManager.ControlCommandListener = object : AACPManager.ControlCommandListener {
    override fun onControlCommandReceived(controlCommand: AACPManager.ControlCommand) = receive(controlCommand)
}.also { registerControlCommandListener(id, it) }

internal fun AACPManager.controlPacket(id: Byte, data: ByteArray) =
    createFramedControlCommandPacket(id, data)

internal fun AACPManager.storeControlPacket(packet: ByteArray, canStore: () -> Boolean = { true }) =
    storeReceivedControlCommand(NativeAacp.inspectFrame(packet), canStore)

internal enum class RoutingFixture(val resourceName: String, val hasSource: Boolean = false) {
    NEW_MEDIA("media_new", true), STOPPED("media_no", true), PLAYING("media_yes", true),
    TAKEOVER("takeover"), NEARBY_UI("nearby_ui"), REVERSE("reverse"), ADD_PEER("add_peer", true);

    fun packet(target: String, source: String? = null) = NativeAacp.encodeRoutingRequest(ordinal, target, source)
}
