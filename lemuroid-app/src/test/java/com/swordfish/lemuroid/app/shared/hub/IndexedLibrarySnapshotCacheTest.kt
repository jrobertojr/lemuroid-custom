package com.swordfish.lemuroid.app.shared.hub

import com.swordfish.lemuroid.lib.library.db.entity.Game
import org.junit.Assert.*
import org.junit.Test

class IndexedLibrarySnapshotCacheTest {
    private fun game(uri: String, scan: Long) = Game(fileName = "same.zip", fileUri = uri, title = "Game", systemId = "fbneo", developer = null, coverFrontUrl = null, lastIndexedAt = scan)

    @Test fun confirmedDeletionIsExactByUriAndAnOlderScanCannotResurrectIt() {
        val cache = IndexedLibrarySnapshotCache()
        val deleted = game("content://tree/a", 10)
        val other = game("content://tree/b", 10)
        cache.replace(listOf(deleted, other))
        cache.markDeleted(deleted.fileUri, 20)
        assertEquals(listOf(other), cache.snapshot())
        cache.replace(listOf(deleted.copy(lastIndexedAt = 15), other))
        assertEquals(listOf(other), cache.snapshot())
    }

    @Test fun aLaterAuthoritativeScanCanPublishAFileDownloadedAgainAtTheSameUri() {
        val cache = IndexedLibrarySnapshotCache()
        val original = game("content://tree/a", 10)
        cache.replace(listOf(original))
        cache.markDeleted(original.fileUri, 20)
        val downloadedAgain = original.copy(lastIndexedAt = 21)
        assertEquals(listOf(downloadedAgain), cache.replace(listOf(downloadedAgain)))
    }

    @Test fun staleDatabaseCleanupUsesExactDeletionCutoffsAndPreservesRedownloads() {
        val cache = IndexedLibrarySnapshotCache()
        val deleted = game("content://tree/a", 10)
        cache.markDeleted(deleted.fileUri, 20)
        val other = game("content://tree/b", 10)
        assertEquals(mapOf(deleted.fileUri to 20L), cache.staleDeletionCutoffs(listOf(deleted, other)))
        assertEquals(mapOf(deleted.fileUri to 20L), cache.staleDeletionCutoffs(listOf(deleted.copy(lastIndexedAt = 20))))
        val newer = deleted.copy(lastIndexedAt = 21)
        assertTrue(cache.staleDeletionCutoffs(listOf(newer, other)).isEmpty())
        cache.replace(listOf(newer))
        assertTrue(cache.staleDeletionCutoffs(listOf(deleted)).isEmpty())
    }

    @Test fun aFailureWithoutAnAuthoritativeEmissionPreservesReadinessAndPreviousSnapshot() {
        val cache = IndexedLibrarySnapshotCache()
        assertFalse(cache.loaded)
        assertTrue(cache.snapshot().isEmpty())
        val initial = listOf(game("content://tree/a", 10))
        cache.replace(initial)
        assertTrue(cache.loaded)
        assertEquals(initial, cache.snapshot())
        assertTrue(cache.replace(emptyList()).isEmpty())
        assertTrue("An authoritative empty DB is still loaded", cache.loaded)
    }
}
