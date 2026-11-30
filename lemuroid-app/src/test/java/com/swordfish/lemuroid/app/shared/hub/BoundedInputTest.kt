package com.swordfish.lemuroid.app.shared.hub

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URL
import java.net.URLConnection

class BoundedInputTest {
    private fun connection(length: String?): URLConnection = object : URLConnection(URL("https://example.invalid")) {
        override fun connect() = Unit
        override fun getHeaderField(name: String?): String? = if (name == "Content-Length") length else null
    }

    @Test fun contentLengthSupportsFilesLargerThanTwoGiB() {
        assertEquals(4294967296L, connection(" 4294967296 ").contentLengthCompat)
    }

    @Test fun invalidContentLengthIsUnknown() {
        listOf(null, "", "abc", "-1", "9223372036854775808").forEach {
            assertEquals(-1L, connection(it).contentLengthCompat)
        }
    }

    @Test fun zeroContentLengthRemainsKnown() {
        assertEquals(0L, connection("0").contentLengthCompat)
    }

    @Test fun acceptsExactLimit() {
        val data = ByteArray(9000) { it.toByte() }
        assertArrayEquals(data, ByteArrayInputStream(data).readBoundedBytes(9000))
    }

    @Test(expected = IOException::class) fun rejectsPayloadWithoutDeclaredLength() {
        ByteArrayInputStream(ByteArray(9001)).readBoundedBytes(9000)
    }

    @Test fun toleratesShortAndZeroReads() {
        val stream = object : InputStream() {
            private val source = ByteArrayInputStream(byteArrayOf(1, 2, 3))
            override fun read(): Int = source.read()
            override fun read(b: ByteArray, off: Int, len: Int): Int = 0
        }
        assertArrayEquals(byteArrayOf(1, 2, 3), stream.readBoundedBytes(3))
    }

    @Test fun acceptsEmptyPayloadWithZeroLimit() {
        assertArrayEquals(byteArrayOf(), ByteArrayInputStream(byteArrayOf()).readBoundedBytes(0))
    }

    @Test(expected = IOException::class) fun rejectsNonemptyPayloadWithZeroLimit() {
        ByteArrayInputStream(byteArrayOf(1)).readBoundedBytes(0)
    }
}
