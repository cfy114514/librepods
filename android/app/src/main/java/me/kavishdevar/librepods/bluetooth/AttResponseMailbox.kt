package me.kavishdevar.librepods.bluetooth

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Holds only the reply to the one ATT request currently in flight. */
internal class AttResponseMailbox {
    internal class PendingResponse internal constructor(val opcode: Byte, val requestOpcode: Byte?) {
        private val reply = ArrayBlockingQueue<ByteArray>(1)

        @Volatile
        private var cancelled = false

        fun await(timeoutMillis: Long): ByteArray? {
            val value = reply.poll(timeoutMillis, TimeUnit.MILLISECONDS)
            return value?.takeUnless { cancelled || it.isEmpty() }
        }

        internal fun offer(data: ByteArray) {
            if (!cancelled) reply.offer(data)
        }

        internal fun cancel() {
            cancelled = true
            reply.clear()
            // Wake an in-flight request on disconnect instead of waiting for its timeout.
            reply.offer(ByteArray(0))
        }
    }

    private val pending = AtomicReference<PendingResponse?>()

    fun expect(opcode: Byte, requestOpcode: Byte? = null): PendingResponse {
        val response = PendingResponse(opcode, requestOpcode)
        check(pending.compareAndSet(null, response)) { "An ATT request is already pending" }
        return response
    }

    /** Read only the valid bytes of the socket buffer and take ownership of a matching reply. */
    fun offer(data: ByteArray, size: Int = data.size) {
        val response = pending.get() ?: return
        if (size > 0 && (data[0] == response.opcode ||
                (size == 5 && data[0] == 0x01.toByte() && data[1] == response.requestOpcode))) {
            response.offer(data.copyOf(size))
        }
    }

    fun finish(response: PendingResponse) {
        pending.compareAndSet(response, null)
    }

    fun clear() {
        pending.getAndSet(null)?.cancel()
    }
}
