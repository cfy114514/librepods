package me.kavishdevar.librepods.data

enum class CustomEqBand { LOW, MID, HIGH }

data class CustomEq(val state: Int, val low: Int, val mid: Int, val high: Int) {

    fun isEnabled(): Boolean {
        return state == 2
    }

    fun toPacket(): ByteArray =
        NativeEqualizer.encode(state, low, mid, high, framed = false)

    internal fun toFramedPacket(): ByteArray =
        NativeEqualizer.encode(state, low, mid, high, framed = true)

    init {
        require(low in 0..100) { "low must be between 0 and 100, was $low" }
        require(mid in 0..100) { "mid must be between 0 and 100, was $mid" }
        require(high in 0..100) { "high must be between 0 and 100, was $high" }
    }
}
