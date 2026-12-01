package com.swordfish.lemuroid.app.shared.hub

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream

class NetplayContentCrcTest {
    @Test fun standardFullContentHasExpectedCrc() {
        assertEquals("CBF43926", LanDiscoveryHelper.computeStreamCrc32Hex("123456789".byteInputStream(), 20))
    }

    @Test fun exactLimitRequiresAndAcceptsEof() {
        assertEquals("CBF43926", LanDiscoveryHelper.computeStreamCrc32Hex("123456789".byteInputStream(), 9))
    }

    @Test fun longerContentNeverReturnsPrefixHashAndReadsOnlyOneExtraByte() {
        val source = object : ByteArrayInputStream("1234567890000".toByteArray()) {
            var bytesRead = 0
            override fun read(): Int = super.read().also { if (it >= 0) bytesRead++ }
            override fun read(bytes: ByteArray, offset: Int, length: Int): Int =
                super.read(bytes, offset, length).also { if (it > 0) bytesRead += it }
        }
        assertEquals("", LanDiscoveryHelper.computeStreamCrc32Hex(source, 9))
        assertEquals(10, source.bytesRead)
    }

    @Test fun transientZeroReadCannotProducePartialHash() {
        val source = object : InputStream() {
            val bytes = "123456789".byteInputStream()
            override fun read(): Int = bytes.read()
            override fun read(target: ByteArray, offset: Int, length: Int): Int = 0
        }
        assertEquals("CBF43926", LanDiscoveryHelper.computeStreamCrc32Hex(source, 9))
    }

    @Test fun discDescriptorIsNotMisrepresentedAsDiscContent() {
        val file = File.createTempFile("netplay-disc-", ".cue")
        try {
            file.writeText("FILE game.bin BINARY")
            assertEquals("", LanDiscoveryHelper.computeRomCrc32HexFromFile(file))
        } finally {
            file.delete()
        }
    }
}
