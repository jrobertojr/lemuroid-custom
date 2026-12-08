package com.swordfish.lemuroid.app.shared.covers

import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/** Short-lived HTTP misses; transient failures remain immediately retryable. Application interceptor. */
object ThrottleFailedThumbnailsInterceptor : Interceptor {
    private const val MAX_ENTRIES = 512
    private const val MISS_TTL_MS = 120_000L

    private data class Miss(val status: Int, val expires: Long)

    private val misses = LinkedHashMap<String, Miss>(64, 0.75f, true)
    private fun now() = System.nanoTime() / 1_000_000

    fun clear() {
        synchronized(misses) {
            misses.clear()
        }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val key = request.url.toString()
        val cached =
            synchronized(misses) {
                misses[key]?.takeIf { it.expires > now() }
            }
        if (cached != null) {
            return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(cached.status)
                .message("Cached image miss").body(ByteArray(0).toResponseBody()).build()
        }
        val response = chain.proceed(request)
        if (response.code == 404 || response.code == 410) {
            synchronized(misses) {
                misses[key] = Miss(response.code, now() + MISS_TTL_MS)
                while (misses.size > MAX_ENTRIES) {
                    misses.remove(misses.keys.first())
                }
            }
        }
        return response
    }
}
