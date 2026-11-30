package com.swordfish.lemuroid.app.shared.hub

import java.io.Closeable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal data class ConnectionShutdownThreads(val sender: Thread, val watchdog: Thread)

/** A blocked writer/monitor must never prevent the independent socket-close deadline. */
internal fun closeConnectionsWithDeadline(
    connections: List<Closeable>,
    timeoutMs: Long = 300L,
    sendDisconnect: () -> Unit,
): ConnectionShutdownThreads {
    require(timeoutMs >= 0)
    val finished = CountDownLatch(1)
    fun closeAll() {
        connections.forEach { connection -> runCatching { connection.close() } }
    }
    val watchdog = Thread({
        try {
            if (!finished.await(timeoutMs, TimeUnit.MILLISECONDS)) closeAll()
        } catch (_: InterruptedException) {
            // Interruption must not cancel resource cleanup.
            closeAll()
            Thread.currentThread().interrupt()
        }
    }, "netplay-close-watchdog").apply { isDaemon = true }
    val sender = Thread({
        try {
            runCatching { sendDisconnect() }
        } finally {
            try {
                closeAll()
            } finally {
                finished.countDown()
            }
        }
    }, "netplay-disconnect").apply { isDaemon = true }
    watchdog.start()
    try {
        sender.start()
    } catch (error: Throwable) {
        closeAll()
        finished.countDown()
        throw error
    }
    return ConnectionShutdownThreads(sender, watchdog)
}
