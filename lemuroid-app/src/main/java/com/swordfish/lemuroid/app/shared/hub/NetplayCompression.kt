package com.swordfish.lemuroid.app.shared.hub

import java.io.ByteArrayOutputStream
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/** Reject incomplete or oversized states before they reach native core deserialization. */
internal fun inflateNetplayState(compressed: ByteArray, expectedSize: Int, maxSize: Int): ByteArray? {
    if (expectedSize <= 0 || expectedSize > maxSize) return null
    val inflater = Inflater()
    return try {
        inflater.setInput(compressed)
        val output = ByteArrayOutputStream(minOf(expectedSize, 8192))
        val buffer = ByteArray(8192)
        var total = 0
        while (!inflater.finished()) {
            val count = inflater.inflate(buffer)
            if (count > expectedSize - total) return null
            if (count == 0) {
                if (inflater.finished()) break
                // Truncation, unsupported dictionaries and no-progress streams are invalid.
                return null
            }
            output.write(buffer, 0, count)
            total += count
        }
        if (total == expectedSize) output.toByteArray() else null
    } catch (_: DataFormatException) {
        null
    } finally {
        inflater.end()
    }
}
