package com.swordfish.lemuroid.lib.saves

import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SaveFilePolicyTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun legacyBackupWithoutBaseStillInvokesAtomicReader() = runBlocking {
        val base = File(temporary.root, "game.srm")
        File(base.path + ".bak").writeBytes(byteArrayOf(4, 2))
        var migrated = false
        val read = readSaveRamFile(base, { requested ->
            assertEquals(base, requested)
            atomicSaveSource(requested).readBytes()
        }) { migrated = true; null }
        assertArrayEquals(byteArrayOf(4, 2), read)
        assertFalse(migrated)
    }

    @Test fun backupTimestampWinsOverUncommittedBaseForCoherency() {
        val base = temporary.newFile("game.state").apply { writeBytes(byteArrayOf(9)); setLastModified(100_000) }
        File(base.path + ".bak").apply { writeBytes(byteArrayOf(3)); setLastModified(50_000) }
        assertTrue(atomicSaveInfo(base).exists)
        assertEquals(50_000L, atomicSaveInfo(base).date)
    }

    @Test fun readFailureCannotBecomeMissingSaveOrTriggerMigration() = runBlocking {
        val base = temporary.newFile("game.srm").apply { writeBytes(byteArrayOf(7)) }
        var migrated = false
        try {
            readSaveRamFile(base, { throw IOException("read failed") }) { migrated = true; null }
            fail("Unreadable existing save must abort loading")
        } catch (expected: IOException) { assertEquals("read failed", expected.message) }
        assertFalse(migrated)
        assertArrayEquals(byteArrayOf(7), base.readBytes())
    }

    @Test fun missingOrEmptySaveRetainsLegacyMigration() = runBlocking {
        val base = File(temporary.root, "missing.srm")
        assertArrayEquals(byteArrayOf(1), readSaveRamFile(base, { fail("No file to read"); byteArrayOf() }) { byteArrayOf(1) })
        base.createNewFile()
        assertArrayEquals(byteArrayOf(2), readSaveRamFile(base, { it.readBytes() }) { byteArrayOf(2) })
    }
}
