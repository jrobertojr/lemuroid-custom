package com.swordfish.lemuroid.app.shared.hub

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.DeflaterOutputStream

class NetplayCompressionTest {
    private val state = ByteArray(32768) { (it % 251).toByte() }

    private fun compress(bytes: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        DeflaterOutputStream(output).use { it.write(bytes) }
        return output.toByteArray()
    }

    @Test
    fun completeStateRoundTrips() {
        assertArrayEquals(state, inflateNetplayState(compress(state), state.size, state.size))
    }

    @Test
    fun missingZlibTrailerIsRejectedEvenWhenAllStateBytesInflate() {
        val compressed = compress(state)
        assertNull(inflateNetplayState(compressed.copyOf(compressed.size - 4), state.size, state.size))
    }

    @Test
    fun declaredLengthMismatchIsRejected() {
        val compressed = compress(state)
        assertNull(inflateNetplayState(compressed, state.size - 1, state.size))
        assertNull(inflateNetplayState(compressed, state.size + 1, state.size + 1))
    }

    @Test
    fun oversizedAndCorruptStatesAreRejected() {
        assertNull(inflateNetplayState(compress(state), state.size, state.size - 1))
        assertNull(inflateNetplayState(byteArrayOf(1, 2, 3), state.size, state.size))
        assertNull(inflateNetplayState(ByteArray(0), state.size, state.size))
    }
}
