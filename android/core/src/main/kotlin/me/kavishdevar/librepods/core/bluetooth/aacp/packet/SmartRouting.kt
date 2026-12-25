package me.kavishdevar.librepods.core.bluetooth.aacp.packet

import java.io.ByteArrayOutputStream
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ConnectedDevice
import me.kavishdevar.librepods.core.bluetooth.aacp.types.MessageOpcode

internal val addressFormat = HexFormat {
    upperCase = true
    bytes { byteSeparator = ":" }
}

internal fun routingAddress(bytes: ByteArray, offset: Int): MacAddress =
    MacAddress(bytes.copyOfRange(offset, offset + 6).reversedArray().toHexString(addressFormat))

internal data class RoutingReply(
    val sender: MacAddress,
    val deviceType: String?,
    val release: Boolean,
    val reverse: Boolean,
    val showNearby: Boolean,
) {
    fun updateLabels(devices: List<ConnectedDevice>): List<ConnectedDevice> {
        if (deviceType == null) return devices
        return devices.map { if (it.macAddress == sender) it.copy(type = deviceType) else it }
    }

    companion object {
        private val types = listOf("iPad", "Mac", "iPhone", "Linux", "Android")

        fun parse(frame: ByteArray): RoutingReply? {
            if (frame.size < 12 || frame[4] != MessageOpcode.SMART_ROUTING_RESPONSE.value) return null
            // The sender is binary data and must never be searched for device names.
            val message = frame.decodeToString(startIndex = 12)
            return RoutingReply(
                routingAddress(frame, 6),
                types.firstOrNull { it in message },
                "SetOwnershipToFalse" in message,
                "ReverseBannerTapped" in message,
                "ShowNearbyUI" in message,
            )
        }
    }
}

/** Flat OPACK dictionaries used by the relay. Lengths count encoded bytes, including the version. */
internal object SmartRouting {
    private val address = Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}")
    fun validAddress(value: String) = address.matches(value)

    private class Fields {
        private val bytes = ByteArrayOutputStream()
        private var count = 0

        private fun string(value: String) {
            val data = value.encodeToByteArray()
            require(data.size <= 32)
            bytes.write(0x40 + data.size)
            bytes.write(data)
        }

        fun text(key: String, value: String) {
            string(key)
            string(value)
            count++
        }

        fun flag(key: String) {
            string(key)
            bytes.write(1)
            count++
        }

        fun number(key: String, value: Int) {
            string(key)
            require(value in 0..Short.MAX_VALUE.toInt())
            when (value) {
                in 0..39 -> bytes.write(8 + value)
                in 40..127 -> {
                    bytes.write(0x30)
                    bytes.write(value)
                }
                else -> {
                    bytes.write(0x31)
                    bytes.write(value)
                    bytes.write(value ushr 8)
                }
            }
            count++
        }

        fun encode(): ByteArray {
            require(count in 1..14)
            return byteArrayOf(1, (0xe0 + count).toByte()) + bytes.toByteArray()
        }
    }

    private fun relay(target: String, write: Fields.() -> Unit): AACPPacket {
        require(validAddress(target)) { "Invalid relay address" }
        val peer = target.hexToByteArray(addressFormat).reversedArray()
        val body = Fields().apply(write).encode()
        val length = byteArrayOf(body.size.toByte(), (body.size ushr 8).toByte())
        return AACPPacket.createUnknownPacket(MessageOpcode.SMART_ROUTING, peer + length + body)
    }

    fun media(target: String, local: String, playing: Boolean) = relay(target) {
        require(validAddress(local))
        // No package is supplied by the playback callback. Do not invent an application identity.
        text("playingApp", "NA")
        text("hostStreamingState", if (playing) "YES" else "NO")
        text("btAddress", local)
        text("btName", "Android")
        number("otherDeviceAudioCategory", if (playing) 301 else 100)
    }

    fun join(target: String, local: String) = relay(target) {
        require(validAddress(local))
        number("idleTime", 0)
        flag("newTipi")
        text("btAddress", local)
        text("btName", "Android")
        number("nearbyAudioScore", 6)
    }

    fun takeover(target: String, showNearby: Boolean = false) = relay(target) {
        if (showNearby) flag("SmartRoutingKeyShowNearbyUI")
        number("localscore", if (showNearby) 301 else 100)
        text("reason", "Hijackv2")
        number("audioRoutingScore", 301)
        flag("audioRoutingSetOwnershipToFalse")
        number("remotescore", 301)
    }

    fun reverse(target: String) = relay(target) {
        flag("audioRoutingSetOwnershipToFalse")
        flag("audioRoutingShowReverseUI")
        text("reason", "ReverseBannerTapped")
    }
}
