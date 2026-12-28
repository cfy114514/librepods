package me.kavishdevar.librepods.bluetooth

import android.app.Application
import android.bluetooth.BluetoothSocket
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.LinkedBlockingQueue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.withTimeout
import me.kavishdevar.librepods.core.bluetooth.aacp.ControlRecovery
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.presentation.AccessoryScreenTest
import me.kavishdevar.librepods.presentation.screens.apple.ControlsTestRunner
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject

@RunWith(ControlsTestRunner::class)
@Config(sdk = [33, 37], application = Application::class, shadows = [ControlReplayFixture.Link::class])
abstract class ControlReplayFixture : AccessoryScreenTest() {
    @Implements(BluetoothSocket::class)
    class Link {
        companion object {
            lateinit var clock: TestCoroutineScheduler
            val requests = mutableListOf<Pair<Long, Int>>()
            var partial = false
            lateinit var incoming: LinkedBlockingQueue<ByteArray>
            @Volatile var onOutput: (() -> Unit)? = null
            @Volatile var onClose: (() -> Unit)? = null
            @Volatile var onConnect: (() -> Unit)? = null
            @Volatile var receiveSize = 0
            @Volatile var capture: LinkedBlockingQueue<ByteArray>? = null
        }

        @RealObject private lateinit var socket: BluetoothSocket
        private var passes = 0
        @Volatile private var open = false
        private val frames = LinkedBlockingQueue<ByteArray>()
        private val source = object : InputStream() {
            override fun read(): Int = error("Expected a packet read")
            override fun read(bytes: ByteArray, offset: Int, count: Int): Int {
                val frame = frames.take()
                if (frame.isEmpty()) return -1
                frame.copyInto(bytes, offset)
                return frame.size
            }
        }
        private val sink = object : OutputStream() {
            override fun write(b: Int) = error("Expected a packet write")
            override fun write(bytes: ByteArray, offset: Int, count: Int) {
                val opcode = bytes[offset + 4].toInt()
                requests.add(clock.currentTime to opcode)
                capture?.add(bytes.copyOfRange(offset, offset + count))
                if (opcode == 0x29) {
                    passes++
                    val info = listOf("Buds", "A3063", "Apple Inc.", "PAIR", "1", "2", "H", "U", "L", "R", "9A348")
                    frames.add(byteArrayOf(4, 0, 4, 0, 29, 0) + info.joinToString("\u0000").encodeToByteArray())
                    frames.add(byteArrayOf(4, 0, 4, 0, 9, 0, 1, 2))
                    if (partial) frames.add(byteArrayOf(4, 0, 4, 0, 4, 0, 3))
                    frames.add(byteArrayOf(
                        4, 0, 4, 0, 4, 0, 3, 4, 1, (72 - passes).toByte(), 2, 1, 2, 1, 65, 2, 1, 8, 1, 59, 2, 1
                    ))
                }
            }
        }
        @Implementation fun connect() {
            onConnect?.invoke()
            incoming = frames
            open = true
        }
        @Implementation fun isConnected(): Boolean = open
        @Implementation fun getMaxReceivePacketSize(): Int = receiveSize
        @Implementation fun getInputStream(): InputStream = source
        @Implementation fun getOutputStream(): OutputStream {
            onOutput?.invoke()
            return sink
        }
        @Implementation fun close() {
            // Android can take the socket's own monitor to start closing it.
            synchronized(socket) {
                open = false
                onClose?.invoke()
                frames.offer(byteArrayOf())
            }
        }
    }

    protected fun withQuietControls(
        owned: Boolean = true, block: suspend AppleDevice.(ControlRecovery) -> Unit
    ) = runBlocking {
        val clock = TestCoroutineScheduler()
        Link.clock = clock
        val peer = device("Quiet", connection = ConnectionState.DISCONNECTED, startupDispatcher = StandardTestDispatcher(clock))
        val controls = peer.aacp
        try {
            assertTrue(peer.connect(controls.sessionId))
            if (!owned) Link.incoming.add(byteArrayOf(4, 0, 4, 0, 9, 0, 6, 0, 0, 0, 0))
            peer.afterSensorReads(2)
            Link.onOutput = {
                Link.onOutput = null
                throw java.io.IOException("No output stream")
            }
            assertTrue(controls.requestControlUpdates(controls.sessionId))
            val retry = withTimeout(4_000) { controls.controlRecovery.first { it != null }!! }
            peer.block(retry)
        } finally {
            Link.onOutput = null
            Link.onClose = null
            Link.onConnect = null
            peer.linkLost(controls.linkId)
        }
    }

    // An ordinary control report queues behind the sensor bytes on the same
    // socket, so no wall-clock sleep is needed to assert the final reading.
    protected suspend fun AppleDevice.afterSensorReads(marker: Int): Int? {
        Link.incoming.add(byteArrayOf(4, 0, 4, 0, 9, 0, 13, marker.toByte()))
        val last = withTimeout(5_000) {
            state.first { it.controlStates[ControlCommandIdentifier.LISTENING_MODE]?.firstOrNull()?.toInt() == marker }
        }
        return last.currentHeartRate?.bpm
    }
}
