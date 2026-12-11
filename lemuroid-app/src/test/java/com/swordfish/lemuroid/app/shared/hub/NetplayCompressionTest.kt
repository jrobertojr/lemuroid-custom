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

    private fun container(vararg blocks: Pair<String, ByteArray>): ByteArray {
        val output = ByteArrayOutputStream()
        output.write("NETPLAY".toByteArray(Charsets.US_ASCII))
        output.write(1)
        for ((tag, bytes) in blocks) {
            output.write(tag.toByteArray(Charsets.US_ASCII))
            repeat(4) { output.write((bytes.size ushr (it * 8)) and 0xFF) }
            output.write(bytes)
            repeat((8 - bytes.size % 8) % 8) { output.write(0) }
        }
        return output.toByteArray()
    }

    @Test
    fun stateContainerExtractsExactMemoryAndSkipsAlignedExtensionBlocks() {
        val memory = byteArrayOf(1, 2, 3)
        assertArrayEquals(memory, unwrapNetplayState(container("ACHV" to byteArrayOf(9), "MEM " to memory, "END " to byteArrayOf())))
        assertArrayEquals(memory, unwrapNetplayState(memory))
    }

    @Test
    fun recognizedMalformedContainerNeverFallsBackToNativeRawState() {
        val valid = container("MEM " to byteArrayOf(1, 2, 3), "END " to byteArrayOf())
        for (length in 7 until valid.size) assertNull("Truncation at $length", unwrapNetplayState(valid.copyOf(length)))
        assertNull(unwrapNetplayState(container("END " to byteArrayOf())))
        assertNull(unwrapNetplayState(container("MEM " to byteArrayOf(), "END " to byteArrayOf())))
        assertNull(unwrapNetplayState(container("MEM " to byteArrayOf(1), "MEM " to byteArrayOf(2), "END " to byteArrayOf())))
        assertNull(unwrapNetplayState(valid.copyOf().also { it[7] = 2 }))
        assertNull(unwrapNetplayState(valid.copyOf().also { for (i in 12..15) it[i] = 0xFF.toByte() }))
        assertNull(unwrapNetplayState(valid.copyOf().also { it[12] = 0xFF.toByte(); it[15] = 0x7F.toByte() }))
    }
}
