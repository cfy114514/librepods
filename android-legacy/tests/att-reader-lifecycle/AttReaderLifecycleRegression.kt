package me.kavishdevar.librepods.bluetooth

import android.bluetooth.BluetoothSocket
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.lang.management.ManagementFactory
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.LockSupport

private const val DEADLINE_SECONDS = 3L

private fun CountDownLatch.awaitRequired(description: String) {
    check(await(DEADLINE_SECONDS, TimeUnit.SECONDS)) { "Timed out: $description" }
}

/** Bluetooth I/O can ignore Java thread interruption until its socket closes. */
private fun CountDownLatch.awaitUninterruptibly() {
    var interrupted = false
    while (true) {
        try { await(); break } catch (_: InterruptedException) { interrupted = true }
    }
    if (interrupted) Thread.currentThread().interrupt()
}

private class ReadControl(val reader: Thread) {
    private val packets = LinkedBlockingQueue<ByteArray>()
    @Volatile private var failure: IOException? = null

    fun send(vararg packet: Byte) { packets.add(packet) }
    fun eof() { send() }
    fun fail() { failure = IOException("synthetic ATT read failure"); eof() }

    fun read(bytes: ByteArray, offset: Int, length: Int): Int {
        val packet = takePacket()
        if (packet.isEmpty()) {
            failure?.let { throw it }
            return -1
        }
        check(packet.size <= length)
        packet.copyInto(bytes, offset)
        return packet.size
    }

    private fun takePacket(): ByteArray {
        var interrupted = false
        try {
            while (true) {
                try { return packets.take() } catch (_: InterruptedException) { interrupted = true }
            }
        } finally {
            if (interrupted) Thread.currentThread().interrupt()
        }
    }

    fun join() {
        reader.join(TimeUnit.SECONDS.toMillis(DEADLINE_SECONDS))
        check(!reader.isAlive) { "ATT reader did not finish its finally block" }
    }
}

private class FakeSocket : BluetoothSocket() {
    private val connected = AtomicBoolean(true)
    val closeCount = AtomicInteger()
    val closeEntered = CountDownLatch(1)
    val closeRelease = CountDownLatch(1)
    val writes = LinkedBlockingQueue<ByteArray>()
    val readEntries = LinkedBlockingQueue<ReadControl>()
    val readers = ConcurrentHashMap<Thread, ReadControl>()
    @Volatile var blockClose = false
    @Volatile var releaseReadsOnClose = true
    @Volatile var onWrite: (() -> Unit)? = null
    override val isConnected: Boolean get() = connected.get()
    override val inputStream = object : InputStream() {
        override fun read(): Int = error("Expected a buffered socket read")

        override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
            val thread = Thread.currentThread()
            val control = readers[thread] ?: ReadControl(thread).also {
                readers[thread] = it
                readEntries.add(it)
            }
            return control.read(bytes, offset, length)
        }
    }
    override val outputStream = object : OutputStream() {
        override fun write(value: Int) = recordWrite(byteArrayOf(value.toByte()))
        override fun write(bytes: ByteArray, offset: Int, length: Int) =
            recordWrite(bytes.copyOfRange(offset, offset + length))
    }
    private fun recordWrite(value: ByteArray) {
        writes.add(value)
        onWrite?.invoke()
    }
    override fun close() {
        closeCount.incrementAndGet()
        connected.set(false)
        closeEntered.countDown()
        if (blockClose) closeRelease.awaitUninterruptibly()
        if (releaseReadsOnClose) readers.values.forEach(ReadControl::eof)
    }
    fun enteredReader(): ReadControl = checkNotNull(readEntries.poll(DEADLINE_SECONDS, TimeUnit.SECONDS)) {
        "ATT reader did not enter InputStream.read"
    }

    fun expectWrite(vararg expected: Byte) {
        val written = writes.poll(DEADLINE_SECONDS, TimeUnit.SECONDS)
        check(expected.contentEquals(written)) { "Expected ATT write ${expected.toList()}, got ${written?.toList()}" }
    }
}

private class Fixture : AutoCloseable {
    val manager = ATTManagerv2()
    val sockets = CopyOnWriteArrayList<FakeSocket>()
    val workers = Executors.newCachedThreadPool { Thread(it, "ATT-test-worker").apply { isDaemon = true } }
    fun socket(): FakeSocket = FakeSocket().also(sockets::add)
    fun read(lease: ATTManagerv2.ReaderLease, forceRefresh: Boolean = true): ByteArray? =
        readForFixture(manager, lease, ATTHandles.TRANSPARENCY, forceRefresh, 30_000)

    fun start(socket: FakeSocket): ReadControl {
        BluetoothConnectionManager.attSocket = socket
        check(manager.startReader(socket)) { "Reader did not start" }
        return socket.enteredReader()
    }
    override fun close() {
        sockets.forEach { it.closeRelease.countDown(); it.readers.values.forEach(ReadControl::eof) }
        manager.stopReader()
        sockets.forEach { socket -> socket.readers.values.forEach(ReadControl::join) }
        workers.shutdownNow()
        BluetoothConnectionManager.attSocket = null
    }
}

private fun idleTerminationClosesSocket(failure: Boolean) = Fixture().use { f ->
    val socket = f.socket()
    val reader = f.start(socket)
    val lease = checkNotNull(f.manager.captureReader(socket))
    if (failure) reader.fail() else reader.eof()
    reader.join()
    check(!f.manager.isCurrentReader(lease)) { "Terminated reader is still current" }
    check(socket.closeCount.get() == 1) { "Expected one socket close after reader termination, got ${socket.closeCount.get()}" }
    f.manager.stopReader(socket)
    check(socket.closeCount.get() == 1) { "stopReader closed an already retired socket again" }
}

private fun eofReleasesPendingRequest() = Fixture().use { f ->
    val socket = f.socket()
    val reader = f.start(socket)
    val lease = checkNotNull(f.manager.captureReader(socket))
    val request = f.workers.submit<ByteArray?> { f.read(lease) }
    socket.expectWrite(0x0a, 0x18, 0)
    reader.eof()
    check(request.get(DEADLINE_SECONDS, TimeUnit.SECONDS) == null) { "Terminated request returned a value" }
    reader.join()
    check(!f.manager.isCurrentReader(lease)) { "Reader lease survived EOF" }
    check(socket.closeCount.get() == 1) { "Pending request was released, but expected one socket close; got ${socket.closeCount.get()}" }
}

private fun stopIsIdempotent() = Fixture().use { f ->
    val socket = f.socket()
    val reader = f.start(socket)
    val lease = checkNotNull(f.manager.captureReader(socket))
    f.manager.stopReader(socket)
    reader.join()
    f.manager.stopReader(socket)
    f.manager.stopReader()
    check(!f.manager.isCurrentReader(lease)) { "Stopped reader lease is still current" }
    check(socket.closeCount.get() == 1) { "Expected exactly one close across stopReader/disconnected, got ${socket.closeCount.get()}" }
}

private fun oldReaderCannotCloseReplacement() = Fixture().use { f ->
    val previous = f.socket().apply { releaseReadsOnClose = false }
    val oldReader = f.start(previous)
    val next = f.socket()
    f.start(next)
    val nextLease = checkNotNull(f.manager.captureReader(next))
    oldReader.eof()
    oldReader.join()
    check(previous.closeCount.get() == 1) { "Old socket close count changed after its delayed reader finally" }
    check(next.closeCount.get() == 0) { "Old reader closed the replacement socket" }
    check(f.manager.isCurrentReader(nextLease)) { "Old reader revoked the replacement lease" }
}

private fun blockingCloseDoesNotPreventReplacement() = Fixture().use { f ->
    val previous = f.socket().apply { blockClose = true }
    val oldReader = f.start(previous)
    oldReader.eof()
    previous.closeEntered.awaitRequired("EOF-triggered socket close")
    val next = f.socket()
    BluetoothConnectionManager.attSocket = next
    val starting = f.workers.submit<Boolean> { f.manager.startReader(next) }
    check(starting.get(DEADLINE_SECONDS, TimeUnit.SECONDS)) { "Replacement reader did not start during old close" }
    next.enteredReader()
    val nextLease = checkNotNull(f.manager.captureReader(next))
    check(f.manager.isCurrentReader(nextLease)) { "Replacement is not current while old close is blocked" }
    previous.closeRelease.countDown()
    oldReader.join()
    check(next.closeCount.get() == 0) { "Finishing old close also closed replacement" }
    check(f.manager.isCurrentReader(nextLease)) { "Finishing old close revoked replacement" }
}

private fun detachedReaderCannotCloseSameSocketSuccessor() = Fixture().use { f ->
    val socket = f.socket()
    val oldReader = f.start(socket)
    val oldLease = checkNotNull(f.manager.captureReader(socket))
    f.manager.detachReader(socket)
    check(!f.manager.isCurrentReader(oldLease)) { "Detached reader is still current" }
    f.start(socket)
    val newLease = checkNotNull(f.manager.captureReader(socket))
    oldReader.eof()
    oldReader.join()
    check(socket.closeCount.get() == 0) { "Detached reader closed the reused socket" }
    check(f.manager.isCurrentReader(newLease)) { "Detached reader revoked the same-socket successor" }
}

private fun awaitRequestMonitor(worker: Thread, monitor: Any) {
    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(DEADLINE_SECONDS)
    val threads = ManagementFactory.getThreadMXBean()
    val identity = System.identityHashCode(monitor)
    while (System.nanoTime() < deadline) {
        val info = threads.getThreadInfo(worker.id)
        if (info?.threadState == Thread.State.BLOCKED &&
            info.lockInfo?.identityHashCode == identity && info.lockOwnerId == Thread.currentThread().id) return
        check(worker.isAlive) { "Read completed before waiting for the request monitor" }
        LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1))
    }
    error("Read did not block on the exact request monitor")
}

private fun ATTManagerv2.monitor(name: String): Any =
    javaClass.getDeclaredField(name).apply { isAccessible = true }.get(this)

private fun queuedReadCannotBorrowReplacement(forceRefresh: Boolean) {
    for (reuseSocket in listOf(false, true)) {
        Fixture().use { f ->
            val original = f.socket()
            f.start(original)
            val lease = checkNotNull(f.manager.captureReader(original))
            val lock = f.manager.monitor("requestLock")
            val pending = FutureTask<ByteArray?> { f.read(lease, forceRefresh) }
            val waiter = Thread(pending, "ATT-request-waiter").apply { isDaemon = true }
            val replacement = if (reuseSocket) original else f.socket()
            synchronized(lock) {
                waiter.start()
                awaitRequestMonitor(waiter, lock)
                if (reuseSocket) f.manager.detachReader(original)
                val nextReader = f.start(replacement)
                replacement.onWrite = { nextReader.send(0x0b, 0x56) }
            }
            check(pending.get(DEADLINE_SECONDS, TimeUnit.SECONDS) == null) {
                "Retired read returned the replacement's reply (same socket: $reuseSocket)"
            }
            check(original.writes.isEmpty() && replacement.writes.isEmpty()) {
                "A captured old lease sent a request after the reader was replaced"
            }
            val nextLease = checkNotNull(f.manager.captureReader(replacement))
            check(byteArrayOf(0x56).contentEquals(f.read(nextLease, forceRefresh)))
            replacement.expectWrite(0x0a, 0x18, 0)
        }
    }
}

private fun startupRefreshBypassesCacheAndSettingsReuseIt() = Fixture().use { f ->
    val socket = f.socket()
    val reader = f.start(socket)
    val lease = checkNotNull(f.manager.captureReader(socket))
    var response: Byte = 0x31
    socket.onWrite = { reader.send(0x0b, response) }
    check(byteArrayOf(0x31).contentEquals(f.read(lease, forceRefresh = false)))
    socket.expectWrite(0x0a, 0x18, 0)

    val cached = checkNotNull(f.read(lease, forceRefresh = false))
    cached[0] = 0x7f
    check(byteArrayOf(0x31).contentEquals(f.read(lease, forceRefresh = false)))
    check(socket.writes.isEmpty()) { "Cached settings reads used the socket again" }

    response = 0x55
    check(byteArrayOf(0x55).contentEquals(f.read(lease, forceRefresh = true)))
    socket.expectWrite(0x0a, 0x18, 0)
    check(byteArrayOf(0x55).contentEquals(f.read(lease, forceRefresh = false)))
    check(socket.writes.isEmpty()) { "Settings did not reuse the refreshed value" }
}

private fun startupWarmupUsesOneReaderAcrossHandles() = Fixture().use { f ->
    val socket = f.socket()
    val reader = f.start(socket)
    val lease = checkNotNull(f.manager.captureReader(socket))
    socket.onWrite = { reader.send(0x0b, 0x31) }
    check(byteArrayOf(0x31).contentEquals(f.read(lease)))
    socket.expectWrite(0x0a, 0x18, 0)
    socket.onWrite = null

    val announced = AtomicBoolean(false)
    val warmup = f.workers.submit { warmupForFixture(f.manager, socket) { announced.set(true) } }
    socket.expectWrite(0x0a, 0x18, 0) // A cache hit would skip this handle.
    check(announced.get()) { "The socket was read before ATT_CONNECTED" }
    synchronized(f.manager.monitor("readerLock")) {
        f.manager.detachReader(socket)
        val successor = f.start(socket)
        socket.onWrite = { successor.send(0x0b, 0x56) }
    }
    warmup.get(DEADLINE_SECONDS, TimeUnit.SECONDS)
    check(socket.writes.isEmpty()) { "Warm-up retargeted the same socket's replacement reader" }
}

private fun socketRoutesNotificationsReadWriteAndErrorReplies() = Fixture().use { f ->
    val socket = f.socket()
    val reader = f.start(socket)
    val lease = checkNotNull(f.manager.captureReader(socket))
    val notifications = CopyOnWriteArrayList<Pair<Byte, ByteArray>>()
    f.manager.registerReaderNotifications { source, handle, value ->
        check(source.socket === socket && source.identity === lease.identity)
        notifications.add(handle to value)
    }.use {
        val read = f.workers.submit<ByteArray?> { f.read(lease) }
        socket.expectWrite(0x0a, 0x18, 0)
        reader.send(0x01, 0x12, 0x18, 0, 3) // Error for another request.
        reader.send(0x01, 0x0a) // The stale tail cannot turn this into a valid error.
        reader.send(0x1d, 0x18, 0, 0x12)
        reader.send(0x1b, 0x18, 1, 0x14)
        reader.send(0x1b, 0x18)
        reader.send(0x1b, 0x7f, 0, 0x33)
        reader.send(0x1b, 0x18, 0, 0x42)
        reader.send(0x0b, 0x31)
        check(byteArrayOf(0x42).contentEquals(read.get(DEADLINE_SECONDS, TimeUnit.SECONDS))) {
            "The newer notification must win over the read reply"
        }
        check(notifications.map { (handle, value) -> handle to value.toList() } ==
            listOf(0x7f.toByte() to listOf(0x33.toByte()), 0x18.toByte() to listOf(0x42.toByte()))) {
            "Only complete one-byte-handle notifications should dispatch owned values"
        }

        val write = f.workers.submit<Boolean> {
            f.manager.writeCharacteristicIfCurrent(lease, ATTHandles.TRANSPARENCY, byteArrayOf(0x21), { true }, 30_000)
        }
        socket.expectWrite(0x12, 0x18, 0, 0x21)
        reader.send(0x13)
        check(write.get(DEADLINE_SECONDS, TimeUnit.SECONDS)) { "Write response did not complete the request" }

        val error = f.workers.submit<ByteArray?> { f.read(lease) }
        socket.expectWrite(0x0a, 0x18, 0)
        reader.send(0x01, 0x0a, 0x18, 0, 3)
        check(error.get(DEADLINE_SECONDS, TimeUnit.SECONDS) == null && f.manager.isCurrentReader(lease)) {
            "The complete matching error must release the request without retiring the reader"
        }
    }
}

fun main() {
    val cases = listOf(
        "EOF without pending request closes socket" to { idleTerminationClosesSocket(false) },
        "IOException without pending request closes socket" to { idleTerminationClosesSocket(true) },
        "EOF releases pending request and closes socket" to ::eofReleasesPendingRequest,
        "stopReader is idempotent" to ::stopIsIdempotent,
        "old reader cannot close replacement socket" to ::oldReaderCannotCloseReplacement,
        "blocked old close permits replacement reader" to ::blockingCloseDoesNotPreventReplacement,
        "detached reader cannot close same-socket successor" to ::detachedReaderCannotCloseSameSocketSuccessor,
        "queued startup refresh cannot borrow a replacement reader" to { queuedReadCannotBorrowReplacement(true) },
        "queued settings read cannot borrow a replacement reader" to { queuedReadCannotBorrowReplacement(false) },
        "startup refresh bypasses cache and settings reuse it" to ::startupRefreshBypassesCacheAndSettingsReuseIt,
        "startup warm-up keeps one reader across handles" to ::startupWarmupUsesOneReaderAcrossHandles,
        "socket routes notifications and read, write, and error replies" to ::socketRoutesNotificationsReadWriteAndErrorReplies
    )
    var failures = 0
    for ((name, test) in cases) {
        try { test(); println("PASS: $name") } catch (failure: Throwable) {
            failures++
            println("FAIL: $name: ${failure.message}")
            failure.printStackTrace(System.out)
        }
    }
    println("ATT lifecycle regression: ${cases.size - failures}/${cases.size} passed")
    check(failures == 0) { "$failures ATT lifecycle regression(s) failed" }
}
