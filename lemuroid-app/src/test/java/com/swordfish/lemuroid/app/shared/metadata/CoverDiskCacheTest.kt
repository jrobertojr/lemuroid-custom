package com.swordfish.lemuroid.app.shared.metadata

import android.content.Context
import android.content.ContextWrapper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

class CoverDiskCacheTest {
    private lateinit var tempDir: File
    private lateinit var testContext: Context

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("cover_disk_cache_test").toFile()
        testContext =
            object : ContextWrapper(null) {
                override fun getApplicationContext(): Context = this

                override fun getCacheDir(): File = tempDir
            }
        CoverDiskCache.clearMemoryIndex()
    }

    @After
    fun tearDown() {
        CoverDiskCache.clearMemoryIndex()
        tempDir.deleteRecursively()
    }

    @Test
    fun cacheSweepNeverDeletesUnrelatedFilesInSharedCashFolder() {
        val cashDir = File(tempDir, CoverDiskCache.CACHE_FOLDER_NAME).apply { mkdirs() }
        val userFile = File(cashDir, "my-cover.png").apply { writeText("user artwork"); setLastModified(1L) }
        val backup = File(cashDir, "notes.txt").apply { writeText("keep"); setLastModified(1L) }
        CoverDiskCache.warmUpAndPrune(testContext, forceSweep = true)
        assertTrue(userFile.isFile)
        assertTrue(backup.isFile)
        assertTrue(CoverDiskCache.isManagedFileName("0123456789abcdef01234567.webp"))
        assertTrue(!CoverDiskCache.isManagedFileName("0123456789abcdef01234567.webp.part"))
        assertTrue(!CoverDiskCache.isManagedFileName("my-cover (1).png"))
        assertTrue(!CoverDiskCache.isManagedFileName("0123456789abcdef01234567 (notes).png"))
    }

    @Test
    fun providerDuplicateNamesRetainOriginalCacheKeyAndNewestBytesAfterReindex() {
        val key = "0123456789abcdef01234567"
        val now = System.currentTimeMillis()
        val cashDir = File(tempDir, CoverDiskCache.CACHE_FOLDER_NAME).apply { mkdirs() }
        val old = File(cashDir, "$key.png").apply { writeText("old"); setLastModified(now - 1000) }
        val newest = File(cashDir, "$key (1).png").apply { writeText("new"); setLastModified(now) }
        assertEquals(key, CoverDiskCache.managedKey(newest.name))
        val hit = CoverDiskCache.openIfPresent(testContext, key, nowMs = now)
        assertNotNull(hit)
        assertEquals("new", hit!!.stream.use { it.readBytes().toString(Charsets.UTF_8) })
        assertTrue(newest.isFile)
        assertTrue(!old.exists())
    }

    @Test
    fun storesCoverInsideCashSubfolderAndPrunesExpiredEntries() {
        val t0 = 1_700_000_000_000L
        val keyOld = CoverDiskCache.cacheKey("cover", "snes", "old")
        val keyFresh = CoverDiskCache.cacheKey("cover", "snes", "fresh")
        val sample = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3, 4)

        CoverDiskCache.put(testContext, keyOld, sample, "image/png", nowMs = t0)
        val cashDir = File(tempDir, CoverDiskCache.CACHE_FOLDER_NAME)
        assertTrue("Expected cash/ subfolder to be created", cashDir.isDirectory)
        assertTrue("Expected .nomedia inside cash/", File(cashDir, ".nomedia").isFile)

        // Fresh read succeeds
        val hit = CoverDiskCache.openIfPresent(testContext, keyOld, nowMs = t0 + TimeUnit.HOURS.toMillis(1))
        assertNotNull(hit)
        assertEquals("image/png", hit!!.mimeType)
        hit.stream.use { stream ->
            assertEquals(sample.size, stream.readBytes().size)
        }

        // Write a newer entry 2 days later
        val tMid = t0 + TimeUnit.DAYS.toMillis(2)
        CoverDiskCache.put(testContext, keyFresh, sample, "image/webp", nowMs = tMid)

        // After 4 days from t0, keyOld (> 3 days) must be pruned while keyFresh (2 days old) remains
        val tLater = t0 + TimeUnit.DAYS.toMillis(4)
        val pruned = CoverDiskCache.warmUpAndPrune(testContext, forceSweep = true, nowMs = tLater)
        assertEquals(1, pruned)
        assertNull(CoverDiskCache.openIfPresent(testContext, keyOld, nowMs = tLater))
        val freshHit = CoverDiskCache.openIfPresent(testContext, keyFresh, nowMs = tLater)
        assertNotNull(freshHit)
        freshHit!!.stream.close()
    }
}
