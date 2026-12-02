package me.kavishdevar.librepods.bluetooth

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AttResponseMailboxTest {
    private val mailbox = AttResponseMailbox()

    private fun offer(data: ByteArray, size: Int = data.size) {
        val route = NativeAtt.route(data, size)
        if (route.isReply) mailbox.offer(data, size, route)
    }

    @Test fun attRequestsKeepBothHandleBytesAndDistinguishEmptyWritesFromReads() {
        assertArrayEquals(byteArrayOf(0x0a, 0x34, 0x12), NativeAtt.encodeRequest(0x1234, null))
        assertArrayEquals(byteArrayOf(0x12, 0x34, 0x12), NativeAtt.encodeRequest(0x1234, byteArrayOf()))
        val longValue = ByteArray(650) { it.toByte() }
        assertArrayEquals(byteArrayOf(0x12, -1, -1) + longValue, NativeAtt.encodeRequest(0xffff, longValue))
        assertThrows(IllegalArgumentException::class.java) { NativeAtt.encodeRequest(0x10000, null) }
    }

    @Test fun frameRoutingUsesTheDeclaredLengthAndDoesNotAliasUnsupportedHandles() {
        val notification = byteArrayOf(0x1b, 0x34, 0x00, 0x55, 0x66)
        assertEquals(0x34, NativeAtt.route(notification, 3).notificationHandle)
        val short = NativeAtt.route(notification, 2)
        assertTrue(short.truncatedNotification)
        assertEquals(-1, short.notificationHandle)
        assertEquals(-1, NativeAtt.route(notification, 6).notificationHandle)
        notification[2] = 0x12
        assertEquals(-1, NativeAtt.route(notification, 3).notificationHandle)

        val error = byteArrayOf(0x01, 0x0a, 0x34, 0x12, 0x01, 0)
        assertTrue(NativeAtt.route(error, 5).matchesReply(0x0b, 0x0a))
        assertFalse(NativeAtt.route(error, 6).isReply)
        assertFalse(NativeAtt.route(error, 5).matchesReply(0x0b, 0x12))
    }

    @Test fun matchingErrorReleasesRequestButUnrelatedAndShortErrorsDoNot() {
        val pending = mailbox.expect(0x0B, 0x0A)
        offer(byteArrayOf(1, 0x12, 0x18, 0, 3))
        offer(byteArrayOf(1, 0x0A))
        assertNull(pending.await(0))
        val error = byteArrayOf(1, 0x0A, 0x18, 0, 3)
        offer(error)
        assertArrayEquals(error, pending.await(0))
        mailbox.finish(pending)
    }
    @Test fun unsolicitedNotificationsAndRepliesAreNotSavedForFutureRequests() {
        repeat(100_000) {
            offer(byteArrayOf(0x1B, 0x18, 0, 1))
            offer(byteArrayOf(0x0B, 1))
        }
        val pending = mailbox.expect(0x0B)
        assertNull(pending.await(0))
        mailbox.finish(pending)
    }

    @Test fun responseArrivingBeforeAwaitIsRetainedAndNotificationsDoNotConsumeIt() {
        val pending = mailbox.expect(0x0B)
        offer(byteArrayOf(0x1B, 0x18, 0, 1))
        offer(byteArrayOf(0x13))
        offer(byteArrayOf(0x0B, 42))
        assertArrayEquals(byteArrayOf(0x0B, 42), pending.await(0))
        assertNull(pending.await(0))
        mailbox.finish(pending)
    }

    @Test fun reusableSocketBufferIsCopiedOnlyForACompleteMatchingReply() {
        val pending = mailbox.expect(0x0B, 0x0A)
        val scratch = byteArrayOf(1, 0x0A, 0x18, 0, 3)
        offer(scratch, 2)
        assertNull(pending.await(0))

        scratch[0] = 0x0B
        scratch[1] = 42
        offer(scratch, 2)
        scratch.fill(0)
        assertArrayEquals(byteArrayOf(0x0B, 42), pending.await(0))
        mailbox.finish(pending)
    }

    @Test fun duplicateRepliesCannotBuildAnUnboundedBacklog() {
        val pending = mailbox.expect(0x0B)
        offer(byteArrayOf(0x0B, 42))
        repeat(100_000) { offer(byteArrayOf(0x0B, 43)) }
        assertArrayEquals(byteArrayOf(0x0B, 42), pending.await(0))
        assertNull(pending.await(0))
        mailbox.finish(pending)
    }

    @Test fun finishedRequestDoesNotLeakAReplyToTheNextRequest() {
        val first = mailbox.expect(0x0B)
        offer(byteArrayOf(0x0B, 1))
        mailbox.finish(first)
        offer(byteArrayOf(0x0B, 2))
        val second = mailbox.expect(0x0B)
        assertNull(second.await(0))
        offer(byteArrayOf(0x0B, 3))
        assertArrayEquals(byteArrayOf(0x0B, 3), second.await(0))
        mailbox.finish(second)
    }

    @Test fun disconnectReleasesWaitingRequestAndAllowsANewSession() {
        val pending = mailbox.expect(0x13)
        val executor = Executors.newSingleThreadExecutor()
        try {
            val waiting = executor.submit<ByteArray?> { pending.await(30_000) }
            mailbox.clear()
            assertNull(waiting.get(1, TimeUnit.SECONDS))
            val next = mailbox.expect(0x13)
            mailbox.finish(pending)
            offer(byteArrayOf(0x13))
            assertArrayEquals(byteArrayOf(0x13), next.await(0))
            mailbox.finish(next)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test(expected = IllegalStateException::class)
    fun overlappingRequestsMustBeSerializedByTheCaller() {
        mailbox.expect(0x0B)
        mailbox.expect(0x13)
    }
}
