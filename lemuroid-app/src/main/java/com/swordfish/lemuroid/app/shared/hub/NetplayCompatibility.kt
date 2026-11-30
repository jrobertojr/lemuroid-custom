package com.swordfish.lemuroid.app.shared.hub

import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import java.util.concurrent.atomic.AtomicInteger

/** AtomicInteger.updateAndGet requires API 24; this CAS loop also works on API 23. */
internal inline fun AtomicInteger.updateWithCas(transform: (Int) -> Int): Int {
    while (true) {
        val previous = get()
        val next = transform(previous)
        if (compareAndSet(previous, next)) return next
    }
}

/** Okio is already supplied by OkHttp and works on Android 23 and plain JVM tests. */
internal fun encodeNetplayBase64(bytes: ByteArray): String = bytes.toByteString().base64()

internal fun decodeNetplayBase64(raw: String): ByteArray? = raw.decodeBase64()?.toByteArray()
