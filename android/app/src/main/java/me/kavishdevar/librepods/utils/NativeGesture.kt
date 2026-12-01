package me.kavishdevar.librepods.utils

import java.nio.ByteBuffer

/** The enclosing detector holds its monitor for each call. No other code can access the storage. */
internal class NativeGesture {
    private val storage = ByteBuffer.allocateDirect(stateBytes())
    val scores = DoubleArray(4)

    fun clear() = reset(storage)
    fun update(h: Int, v: Int, horizontalTime: Long, verticalTime: Long) =
        sample(storage, h, v, horizontalTime, verticalTime)
    fun recognize(): Int = detect(storage, scores)

    private companion object {
        init { System.loadLibrary("librepods_core") }
        @JvmStatic private external fun stateBytes(): Int
        @JvmStatic private external fun reset(state: ByteBuffer)
        @JvmStatic private external fun sample(state: ByteBuffer, h: Int, v: Int, horizontalTime: Long, verticalTime: Long)
        @JvmStatic private external fun detect(state: ByteBuffer, scores: DoubleArray): Int
    }
}
