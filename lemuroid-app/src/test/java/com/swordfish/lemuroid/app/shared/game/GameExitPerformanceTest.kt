package com.swordfish.lemuroid.app.shared.game

import com.swordfish.lemuroid.common.kotlin.writeGzipWithoutClosing
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream

class GameExitPerformanceTest {
    @Test
    fun writeGzipWithoutClosingUsesBulkWritesKeepsTargetOpenAndRoundTrips() {
        val payload = ByteArray(2 * 1024 * 1024) { index ->
            // Mix repeating and varying bytes resembling emulator RAM state.
            if (index % 64 < 40) (index / 64).toByte() else ((index * 31) xor (index ushr 7)).toByte()
        }
        val sink = ByteArrayOutputStream()
        var singleByteWrites = 0
        var bulkWrites = 0
        var closed = false
        var flushed = false

        val trackingTarget =
            object : OutputStream() {
                override fun write(b: Int) {
                    singleByteWrites++
                    sink.write(b)
                }

                override fun write(
                    b: ByteArray,
                    off: Int,
                    len: Int,
                ) {
                    bulkWrites++
                    sink.write(b, off, len)
                }

                override fun flush() {
                    flushed = true
                    sink.flush()
                }

                override fun close() {
                    closed = true
                }
            }

        writeGzipWithoutClosing(trackingTarget, payload)

        assertFalse("Underlying AtomicFile stream must remain open for finishWrite()", closed)
        assertTrue("Underlying stream must be flushed before finishWrite()", flushed)
        assertEquals(
            "FilterOutputStream byte-by-byte write regression detected",
            0,
            singleByteWrites,
        )
        assertTrue(
            "Expected buffered bulk writes (actual=$bulkWrites for ${sink.size()} compressed bytes)",
            bulkWrites in 1..128,
        )

        val decoded = GZIPInputStream(ByteArrayInputStream(sink.toByteArray())).use { it.readBytes() }
        assertArrayEquals(payload, decoded)
    }

    @Test
    fun awaitPreviousGameProcessExitReturnsImmediatelyWhenUnlocked() =
        runBlocking {
            val checks = AtomicInteger(0)
            val cleared =
                GameLauncher.awaitPreviousGameProcessExit(
                    isLockHeld = {
                        checks.incrementAndGet()
                        false
                    },
                    timeoutMs = 500L,
                    pollIntervalMs = 10L,
                )
            assertTrue(cleared)
            assertEquals(1, checks.get())
        }

    @Test
    fun awaitPreviousGameProcessExitWaitsForBackgroundSaveFlushToFinish() =
        runBlocking {
            val checks = AtomicInteger(0)
            val cleared =
                GameLauncher.awaitPreviousGameProcessExit(
                    isLockHeld = { checks.incrementAndGet() < 4 },
                    timeoutMs = 1_000L,
                    pollIntervalMs = 10L,
                )
            assertTrue(cleared)
            assertEquals(4, checks.get())
        }

    @Test
    fun awaitPreviousGameProcessExitTimesOutIfAnotherGameStaysOpen() =
        runBlocking {
            val cleared =
                GameLauncher.awaitPreviousGameProcessExit(
                    isLockHeld = { true },
                    timeoutMs = 60L,
                    pollIntervalMs = 10L,
                )
            assertFalse(cleared)
        }
}
