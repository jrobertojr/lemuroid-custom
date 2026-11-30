package com.swordfish.lemuroid.lib.storage.scanner

import com.swordfish.lemuroid.lib.library.SystemID
import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SerialScannerTest {
    @Test
    fun emptyAndTruncatedImagesDoNotThrowOrInventIdentifiers() {
        for (size in listOf(0, 1, 16, 128, 8192, 32768)) {
            assertEquals(SerialScanner.DiskInfo(null, null), scan("game.iso", ByteArray(size)))
            assertEquals(SerialScanner.DiskInfo(null, null), scan("game.pbp", ByteArray(size)))
        }
        assertNull(scan("game.3ds", ByteArray(12)).serial)
    }

    @Test
    fun identifiesDiscFromStreamWithoutAvailableBytesAndWithPartialReads() {
        val bytes = psxImage("SLUS_123.45")
        val stream = object : ByteArrayInputStream(bytes) {
            override fun available() = 0
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                super.read(buffer, offset, minOf(length, 7))
            override fun skip(count: Long): Long = 0
        }
        assertEquals(SerialScanner.DiskInfo("SLUS-12345", SystemID.PSX), SerialScanner.extractInfo("game.bin", stream))
    }

    @Test
    fun supportsSerialsWithAndWithoutSeparators() {
        for (serial in listOf("SLUS12345", "SLUS-12345", "SLUS_123.45", "SLUS123.45")) {
            assertEquals("SLUS-12345", scan("game.iso", psxImage(serial)).serial)
        }
    }

    @Test
    fun incompleteSerialAtEndOfImageIsIgnored() {
        val bytes = psxImage("").copyOf(40000)
        "SLUS".toByteArray().copyInto(bytes, bytes.size - 4)
        assertEquals(SerialScanner.DiskInfo(null, SystemID.PSX), scan("game.bin", bytes))
    }

    @Test
    fun findsSerialAcrossSearchWindowBoundary() {
        val bytes = psxImage("")
        "SLUS_123.45".toByteArray().copyInto(bytes, 8180 - 3)
        assertEquals("SLUS-12345", scan("game.bin", bytes).serial)
    }

    @Test
    fun shortPbpCanStillIdentifyItsSystem() {
        val bytes = ByteArray(1024)
        "ULUS-12345".toByteArray().copyInto(bytes, 100)
        assertEquals(SerialScanner.DiskInfo("ULUS-12345", SystemID.PSP), scan("game.pbp", bytes))
    }

    private fun psxImage(serial: String): ByteArray = ByteArray(65536).apply {
        "PLAYSTATION".toByteArray().copyInto(this, 0x8008)
        serial.toByteArray().copyInto(this, 40000)
    }

    private fun scan(name: String, bytes: ByteArray) = SerialScanner.extractInfo(name, ByteArrayInputStream(bytes))
}
