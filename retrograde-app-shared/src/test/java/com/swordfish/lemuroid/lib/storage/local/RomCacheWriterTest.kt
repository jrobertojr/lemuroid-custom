package com.swordfish.lemuroid.lib.storage.local

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RomCacheWriterTest {
    @get:Rule val temporaryFolder = TemporaryFolder()
    private fun fails(block: () -> Unit) {
        try { block(); fail("Expected failed ROM copy") } catch (_: IOException) { }
    }

    private fun brokenStream() = object : InputStream() {
        private var count = 0
        override fun read(): Int {
            if (count++ < 8) return 42
            throw IOException("USB disconnected")
        }
    }

    @Test fun interruptedFirstCopyNeverLooksLikeAnExistingRom() {
        val target = File(temporaryFolder.root, "game.chd")
        fails { brokenStream().writeRomCacheAtomically(target) }
        assertFalse(target.exists())
        assertEquals(0, temporaryFolder.root.listFiles()!!.size)
    }

    @Test fun failedReplacementPreservesTheCompleteExistingCache() {
        val target = temporaryFolder.newFile("game.chd").apply { writeText("valid cache") }
        fails { brokenStream().writeRomCacheAtomically(target) }
        assertEquals("valid cache", target.readText())
        assertEquals(1, temporaryFolder.root.listFiles()!!.size)
    }

    @Test fun completeCopyPublishesExactContentAndClosesSource() {
        val target = File(temporaryFolder.root, "nested/game.chd")
        var closed = false
        val bytes = ByteArray(150_000) { (it % 251).toByte() }
        object : ByteArrayInputStream(bytes) { override fun close() { closed = true; super.close() } }
            .writeRomCacheAtomically(target)
        assertTrue(closed)
        assertArrayEquals(bytes, target.readBytes())
        assertEquals(1, target.parentFile!!.listFiles()!!.size)
    }

    @Test fun migrationCannotWalkIntoItsOwnDestinationOrItsParent() {
        val source = File(temporaryFolder.root, "cache")
        fails { requireDisjointCacheDirectories(source, source) }
        fails { requireDisjointCacheDirectories(source, File(source, "external/cache")) }
        fails { requireDisjointCacheDirectories(File(source, "external/cache"), source) }
        requireDisjointCacheDirectories(source, File(temporaryFolder.root, "cache-other"))
    }

    private fun zip(): ByteArray {
        val result = ByteArrayOutputStream()
        ZipOutputStream(result).use { zip ->
            zip.putNextEntry(ZipEntry("manual.txt")); zip.write("manual".toByteArray()); zip.closeEntry()
            zip.putNextEntry(ZipEntry("game.nes")); zip.write(byteArrayOf(1, 2, 3)); zip.closeEntry()
            zip.putNextEntry(ZipEntry("tracks/track01.bin")); zip.write(byteArrayOf(4, 5, 6)); zip.closeEntry()
        }
        return result.toByteArray()
    }

    @Test fun missingZipEntryIsExplicitAndDoesNotPublishCache() {
        val target = File(temporaryFolder.root, "game.nes")
        fails { ZipInputStream(ByteArrayInputStream(zip())).extractRomEntryAtomically("absent.nes", target) }
        assertFalse(target.exists())
        assertEquals(0, temporaryFolder.root.listFiles()!!.size)
    }

    @Test fun nestedZipTracksKeepTheirExactNameAndCacheSubdirectory() {
        val target = File(temporaryFolder.root, "tracks/track01.bin")
        ZipInputStream(ByteArrayInputStream(zip())).extractRomEntryAtomically("tracks/track01.bin", target)
        assertArrayEquals(byteArrayOf(4, 5, 6), target.readBytes())
    }

    @Test fun zipCopiesOnlyTheRequestedEntry() {
        val target = File(temporaryFolder.root, "game.nes")
        ZipInputStream(ByteArrayInputStream(zip())).extractRomEntryAtomically("game.nes", target)
        assertArrayEquals(byteArrayOf(1, 2, 3), target.readBytes())
    }
}
