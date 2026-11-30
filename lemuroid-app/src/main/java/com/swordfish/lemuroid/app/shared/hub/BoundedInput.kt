package com.swordfish.lemuroid.app.shared.hub

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URLConnection

/** URLConnection.contentLengthLong was only added on Android API 24. */
internal val URLConnection.contentLengthCompat: Long
    get() = getHeaderField("Content-Length")?.trim()?.toLongOrNull()?.takeIf { it >= 0L } ?: -1L

/** Enforce payload limits while reading, including chunked and compressed responses. */
internal fun InputStream.readBoundedBytes(maxBytes: Long): ByteArray {
    require(maxBytes in 0..Int.MAX_VALUE.toLong())
    val output = ByteArrayOutputStream(minOf(maxBytes, 8192L).toInt())
    val buffer = ByteArray(8192)
    var total = 0L
    while (true) {
        val count = read(buffer, 0, minOf(buffer.size.toLong(), maxBytes - total + 1).toInt())
        if (count < 0) break
        if (count == 0) {
            val next = read()
            if (next < 0) break
            if (++total > maxBytes) throw IOException("Resposta excedeu o limite de $maxBytes bytes.")
            output.write(next)
        } else {
            total += count
            if (total > maxBytes) throw IOException("Resposta excedeu o limite de $maxBytes bytes.")
            output.write(buffer, 0, count)
        }
    }
    return output.toByteArray()
}
