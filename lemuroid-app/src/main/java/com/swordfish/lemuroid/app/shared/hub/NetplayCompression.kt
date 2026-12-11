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

/**
 * RetroArch v7+ state container. A recognized but malformed container must never
 * fall back to raw bytes: those bytes would reach native core_unserialize.
 * Length arithmetic uses the remaining extent so a uint32 block cannot overflow Int.
 */
internal fun unwrapNetplayState(data: ByteArray): ByteArray? {
    if (data.isEmpty()) return null
    val magic = "NETPLAY".toByteArray(Charsets.US_ASCII)
    if (data.size < magic.size || !magic.indices.all { data[it] == magic[it] }) return data
    if (data.size < 8 || data[7] != 1.toByte()) return null
    var offset = 8
    var memoryOffset = -1
    var memorySize = 0
    while (data.size - offset >= 8) {
        val tag = String(data, offset, 4, Charsets.US_ASCII)
        var size = 0L
        for (i in 0..3) size = size or ((data[offset + 4 + i].toLong() and 0xFFL) shl (i * 8))
        offset += 8
        if (size > (data.size - offset).toLong()) return null
        if (tag == "END ") {
            return if (size == 0L && memoryOffset >= 0) data.copyOfRange(memoryOffset, memoryOffset + memorySize) else null
        }
        val alignedSize = (size + 7L) and 7L.inv()
        if (alignedSize > (data.size - offset).toLong()) return null
        if (tag == "MEM ") {
            if (size == 0L || memoryOffset >= 0) return null
            memoryOffset = offset
            memorySize = size.toInt()
        }
        offset += alignedSize.toInt()
    }
    return null
}
