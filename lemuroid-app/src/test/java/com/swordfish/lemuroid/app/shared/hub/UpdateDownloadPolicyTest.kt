package com.swordfish.lemuroid.app.shared.hub

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class UpdateDownloadPolicyTest {
    @Test fun concurrentDownloadIsRejectedWithoutCancellingOwnerAndGateRecovers() = runBlocking {
        val coordinator = UpdateDownloadCoordinator()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val first = async { coordinator.runExclusive { entered.complete(Unit); release.await(); 7 } }
        entered.await()
        try { coordinator.runExclusive { fail("Duplicate download ran") }; fail("Expected rejection") }
        catch (_: IllegalStateException) { }
        release.complete(Unit)
        assertEquals(7, first.await())
        assertEquals(9, coordinator.runExclusive { 9 })
    }
    @Test fun failedDownloadReleasesCoordinator() = runBlocking {
        val coordinator = UpdateDownloadCoordinator()
        try { coordinator.runExclusive { error("download failed") } } catch (_: IllegalStateException) { }
        assertTrue(coordinator.runExclusive { true })
    }
    @Test fun installerSourceIsRetainedDuringGracePeriod() {
        val now = UPDATE_CACHE_RETENTION_MS * 3
        assertFalse(staleUpdateFile("update-current.apk", now - 10, now))
        assertFalse(staleUpdateFile("unknown.txt", 1, now))
        assertFalse(staleUpdateFile("update-clock.apk", now + 1, now))
        assertTrue(staleUpdateFile("old.apk", 1, now))
        assertTrue(staleUpdateFile("old.part", 1, now))
    }
    @Test fun downloadCannotFillStorageOrTrustUnboundedMetadata() {
        assertThrows(IllegalStateException::class.java) { requireUpdateDownloadSpace(100, 100) }
        assertThrows(IllegalStateException::class.java) { requireUpdateDownloadSpace(-1, 0) }
        assertThrows(IllegalStateException::class.java) { requireUpdateDownloadSpace(MAX_UPDATE_APK_BYTES + 1, Long.MAX_VALUE) }
        requireUpdateDownloadSpace(100, 8L * 1024L * 1024L)
    }
}
