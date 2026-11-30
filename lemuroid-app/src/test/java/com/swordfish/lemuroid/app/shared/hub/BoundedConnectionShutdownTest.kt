package com.swordfish.lemuroid.app.shared.hub

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable
import java.io.IOException
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class BoundedConnectionShutdownTest {
    @Test
    fun blockedSenderCannotPreventClosingEverySocket() {
        val first = Socket()
        val second = Socket()
        val sending = CountDownLatch(1)
        val releaseSender = CountDownLatch(1)
        val threads = closeConnectionsWithDeadline(
            listOf(first, Closeable { throw IOException("close failed") }, second),
            timeoutMs = 100L,
        ) {
            sending.countDown()
            check(releaseSender.await(5, TimeUnit.SECONDS))
        }
        try {
            assertTrue(sending.await(1, TimeUnit.SECONDS))
            threads.watchdog.join(2000)
            assertFalse("Watchdog must terminate after closing sockets", threads.watchdog.isAlive)
            assertTrue(first.isClosed)
            assertTrue(second.isClosed)
            assertTrue("Sender is still blocked independently", threads.sender.isAlive)
        } finally {
            releaseSender.countDown()
            threads.sender.join(2000)
            first.close()
            second.close()
        }
        assertFalse(threads.sender.isAlive)
    }

    @Test
    fun successfulDisconnectReleasesWatchdogWithoutWaitingForDeadline() {
        val socket = Socket()
        var disconnectSent = false
        val threads = closeConnectionsWithDeadline(listOf(socket), timeoutMs = 60_000L) {
            disconnectSent = true
        }
        threads.sender.join(2000)
        threads.watchdog.join(2000)
        assertFalse(threads.sender.isAlive)
        assertFalse("Completed sender must wake watchdog immediately", threads.watchdog.isAlive)
        assertTrue(disconnectSent)
        assertTrue(socket.isClosed)
    }

    @Test
    fun failedDisconnectStillClosesSocketAndReleasesWatchdog() {
        val socket = Socket()
        val threads = closeConnectionsWithDeadline(listOf(socket), timeoutMs = 60_000L) {
            throw IOException("disconnected peer")
        }
        threads.sender.join(2000)
        threads.watchdog.join(2000)
        assertTrue(socket.isClosed)
        assertFalse(threads.sender.isAlive)
        assertFalse(threads.watchdog.isAlive)
    }
}
