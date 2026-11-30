package com.swordfish.lemuroid.app.shared.hub

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

class NetplayCompatibilityTest {
    @Test
    fun base64MatchesRfc4648Vectors() {
        val vectors = listOf(
            "" to "",
            "f" to "Zg==",
            "fo" to "Zm8=",
            "foo" to "Zm9v",
            "foob" to "Zm9vYg==",
            "fooba" to "Zm9vYmE=",
            "foobar" to "Zm9vYmFy",
        )
        for ((plain, encoded) in vectors) {
            val bytes = plain.toByteArray(Charsets.UTF_8)
            assertEquals(encoded, encodeNetplayBase64(bytes))
            assertArrayEquals(bytes, decodeNetplayBase64(encoded))
        }
    }

    @Test
    fun base64SupportsRelayUrlSafeUnpaddedAndWhitespaceForms() {
        val bytes = byteArrayOf(0xfb.toByte(), 0xff.toByte())
        assertEquals("+/8=", encodeNetplayBase64(bytes))
        assertArrayEquals(bytes, decodeNetplayBase64("-_8"))
        assertArrayEquals(bytes, decodeNetplayBase64(" +/8=\n"))
        assertNull(decodeNetplayBase64("!invalid!"))
        assertNull(decodeNetplayBase64("A"))
    }

    @Test
    fun casUpdatesRemainAtomicUnderContentionAndReturnUpdatedValue() {
        val counter = AtomicInteger()
        assertEquals(1, counter.updateWithCas { it + 1 })
        val startSignal = CountDownLatch(1)
        val workers = List(4) {
            Thread {
                startSignal.await()
                repeat(10000) { counter.updateWithCas { it + 1 } }
            }.apply {
                isDaemon = true
                start()
            }
        }
        startSignal.countDown()
        workers.forEach {
            it.join(5000)
            assertFalse(it.isAlive)
        }
        assertEquals(40001, counter.get())
    }
}
