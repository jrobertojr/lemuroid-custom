package com.swordfish.lemuroid.app.shared.hub

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

class SafDownloadStorageTest {
    private fun space(available: Long, key: String = "usb") = SafDownloadStorage.VolumeSpace(
        totalBytes = 1_000, availableBytes = available, usedBytes = 1_000 - available,
        label = key, volumeKey = key, known = true,
    )
    private fun expectIo(block: () -> Unit) {
        try { block(); fail("Expected insufficient space/invalid length") } catch (_: IOException) { }
    }
    private fun allocatingOutput(available: AtomicLong) = object : OutputStream() {
        override fun write(value: Int) { available.decrementAndGet() }
        override fun write(buffer: ByteArray, offset: Int, count: Int) { available.addAndGet(-count.toLong()) }
    }

    @Test fun externalStorageVolumeIsNotAnAppInternalFallback() {
        assertEquals("620F-B493", SafDownloadStorage.externalVolumeId("com.android.externalstorage.documents", "620F-B493:DOS"))
        assertEquals("primary", SafDownloadStorage.externalVolumeId("com.android.externalstorage.documents", "primary:ROMs"))
        assertNull(SafDownloadStorage.externalVolumeId("com.google.android.apps.docs.storage", "620F-B493:DOS"))
        assertNull(SafDownloadStorage.externalVolumeId("com.android.externalstorage.documents", "../primary:ROMs"))
        assertNull(SafDownloadStorage.externalVolumeId("com.android.externalstorage.documents", "malformed"))
    }

    @Test fun storageSizesUseReadableStableDecimalUnits() {
        assertEquals("desconhecido", SafDownloadStorage.formatBytes(null))
        assertEquals("999 B", SafDownloadStorage.formatBytes(999))
        assertEquals("1 MB", SafDownloadStorage.formatBytes(1_000_000))
        assertEquals("1,5 GB", SafDownloadStorage.formatBytes(1_500_000_000))
        assertEquals("1 TB", SafDownloadStorage.formatBytes(1_000_000_000_000))
    }

    @Test fun filesystemUsedExcludesReservedBlocksAndOverflowIsUnknown() {
        val result = SafDownloadStorage.fromBlocks(100, 30, 20, 4, "USB", "usb")
        assertTrue(result.known)
        assertEquals(400L, result.totalBytes)
        assertEquals(280L, result.usedBytes)
        assertEquals(80L, result.availableBytes)
        assertFalse(SafDownloadStorage.fromBlocks(Long.MAX_VALUE, 1, 1, 4096, "USB", "usb").known)
        assertFalse(SafDownloadStorage.fromBlocks(100, 30, 31, 4, "USB", "usb").known)
    }

    @Test fun concurrentReservationsShareVolumeAndDoNotDoubleSubtractWrittenBytes() {
        val manager = StorageReservationManager()
        val available = AtomicLong(100)
        val probe = { space(available.get()) }
        val first = manager.reserve(30, probe = probe)
        val second = manager.reserve(70, probe = probe)
        expectIo { manager.reserve(1, probe = probe) }
        val output = allocatingOutput(available)
        first.write(output, ByteArray(10), 0, 10)
        assertEquals(90L, available.get())
        // 20 + 70 bytes remain reserved; already written 10 bytes are reflected in free space.
        first.write(output, ByteArray(20), 0, 20)
        second.write(output, ByteArray(70), 0, 70)
        assertEquals(0L, available.get())
        first.close(); second.close()
    }

    @Test fun physicalChunkAndReservationAccountingAreAtomicAcrossDownloadThreads() {
        val manager = StorageReservationManager()
        val available = AtomicLong(100)
        val probe = { space(available.get()) }
        val first = manager.reserve(50, probe = probe)
        val second = manager.reserve(50, probe = probe)
        val allocated = CountDownLatch(1)
        val finishWrite = CountDownLatch(1)
        val secondStarted = CountDownLatch(1)
        val secondFinished = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>(null)
        val firstOutput = object : OutputStream() {
            override fun write(value: Int) = Unit
            override fun write(buffer: ByteArray, offset: Int, count: Int) {
                available.addAndGet(-count.toLong())
                allocated.countDown()
                check(finishWrite.await(2, TimeUnit.SECONDS))
            }
        }
        val a = Thread { try { first.write(firstOutput, ByteArray(50), 0, 50) } catch (error: Throwable) { failure.set(error) } }
        val b = Thread {
            secondStarted.countDown()
            try { second.write(allocatingOutput(available), ByteArray(50), 0, 50) } catch (error: Throwable) { failure.set(error) }
            finally { secondFinished.countDown() }
        }
        try {
            a.start(); assertTrue(allocated.await(2, TimeUnit.SECONDS))
            b.start(); assertTrue(secondStarted.await(2, TimeUnit.SECONDS))
            assertFalse(secondFinished.await(50, TimeUnit.MILLISECONDS))
            finishWrite.countDown()
            a.join(2_000); b.join(2_000)
            assertFalse(a.isAlive); assertFalse(b.isAlive)
            assertNull(failure.get())
            assertEquals(0L, available.get())
        } finally { finishWrite.countDown(); first.close(); second.close() }
    }

    @Test fun cachedSpaceWritesRemainAtomicWhenAnotherTicketReachesItsProbeInterval() {
        val mebibyte = 1024 * 1024
        val total = 100L * mebibyte
        val available = AtomicLong(total)
        val probes = java.util.concurrent.atomic.AtomicInteger()
        val manager = StorageReservationManager()
        val probe = {
            probes.incrementAndGet()
            val free = available.get()
            SafDownloadStorage.VolumeSpace(total, free, total - free, "USB", "usb", true)
        }
        val first = manager.reserve(50L * mebibyte, probe = probe)
        val second = manager.reserve(50L * mebibyte, probe = probe)
        val allocated = CountDownLatch(1)
        val finishWrite = CountDownLatch(1)
        val secondStarted = CountDownLatch(1)
        val secondFinished = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>(null)
        val buffer = ByteArray(mebibyte)
        val blockedOutput = object : OutputStream() {
            override fun write(value: Int) = Unit
            override fun write(bytes: ByteArray, offset: Int, count: Int) {
                available.addAndGet(-count.toLong())
                allocated.countDown()
                check(finishWrite.await(2, TimeUnit.SECONDS))
            }
        }
        val a = Thread {
            try { first.write(blockedOutput, buffer, 0, buffer.size) }
            catch (error: Throwable) { failure.compareAndSet(null, error) }
        }
        val b = Thread {
            secondStarted.countDown()
            try {
                repeat(4) { second.write(allocatingOutput(available), buffer, 0, buffer.size) }
            } catch (error: Throwable) { failure.compareAndSet(null, error) }
            finally { secondFinished.countDown() }
        }
        try {
            a.start()
            assertTrue(allocated.await(2, TimeUnit.SECONDS))
            b.start()
            assertTrue(secondStarted.await(2, TimeUnit.SECONDS))
            // All free-space samples are above 64 MiB. A's first chunk uses the cache,
            // while B's fourth chunk crosses 4 MiB and needs a fresh filesystem probe.
            assertFalse(secondFinished.await(50, TimeUnit.MILLISECONDS))
            finishWrite.countDown()
            a.join(2_000)
            b.join(2_000)
            assertFalse(a.isAlive)
            assertFalse(b.isAlive)
            assertNull(failure.get())
            assertEquals(95L * mebibyte, available.get())
            assertEquals("Keep periodic probing rather than probing every chunk", 3, probes.get())
        } finally {
            finishWrite.countDown()
            first.close()
            second.close()
        }
    }

    @Test fun authoritativeLengthRejectsExcessWhileCatalogHintAllowsGrowth() {
        val manager = StorageReservationManager()
        val probe = { space(100) }
        val exact = manager.reserve(10, authoritativeLength = true, probe = probe)
        expectIo { exact.beforeWrite(11) }; exact.close()
        val estimated = manager.reserve(10, authoritativeLength = false, probe = probe)
        estimated.write(object : OutputStream() { override fun write(value: Int) = Unit }, ByteArray(20), 0, 20)
        estimated.close()
        val unknown = manager.reserve(null, probe = { space(3) })
        expectIo { unknown.beforeWrite(4) }
        unknown.beforeWrite(3); unknown.written(3); unknown.close()
    }

    @Test fun unknownRemoteSpaceDoesNotInventCapacityOrPromiseSuccess() {
        val manager = StorageReservationManager()
        val remote = SafDownloadStorage.VolumeSpace(label = "Remote provider", reason = "No volume statistics")
        assertFalse(remote.known); assertNull(remote.availableBytes); assertNull(remote.volumeKey)
        val ticket = manager.reserve(Long.MAX_VALUE, probe = { remote })
        ticket.beforeWrite(32); ticket.written(32); ticket.close()
    }

    @Test fun externalConsumptionIsRecheckedAndCloseReleasesOnlyReservation() {
        val manager = StorageReservationManager()
        val available = AtomicLong(10)
        val ticket = manager.reserve(10, probe = { space(available.get()) })
        available.set(8)
        expectIo { ticket.beforeWrite(1) }
        ticket.close(); ticket.close()
        manager.reserve(8, probe = { space(available.get()) }).close()
        expectIo { manager.reserve(9, probe = { space(available.get()) }) }
    }

    @Test fun aliasesShareDeviceKeyAndDifferentVolumesRemainIndependentWithoutOverflow() {
        val manager = StorageReservationManager()
        val ticket = manager.reserve(Long.MAX_VALUE, probe = { space(Long.MAX_VALUE, "local:42") })
        expectIo { manager.reserve(1, probe = { space(Long.MAX_VALUE, "local:42") }) }
        manager.reserve(100, probe = { space(100, "local:43") }).close()
        ticket.close()
        manager.reserve(Long.MAX_VALUE, probe = { space(Long.MAX_VALUE, "local:42") }).close()
    }

    @Test fun changedVolumeFailsAndWriteFailureLeavesCleanupToTheCaller() {
        val manager = StorageReservationManager()
        var key = "usb"
        val ticket = manager.reserve(10, probe = { space(100, key) })
        key = "internal"
        expectIo { ticket.beforeWrite(1) }; ticket.close()
        val failed = manager.reserve(100, probe = { space(100) })
        val broken = object : OutputStream() { override fun write(value: Int) { throw IOException("ENOSPC") } }
        expectIo { failed.write(broken, byteArrayOf(1), 0, 1) }
        failed.close()
        manager.reserve(100, probe = { space(100) }).close()
    }
}
