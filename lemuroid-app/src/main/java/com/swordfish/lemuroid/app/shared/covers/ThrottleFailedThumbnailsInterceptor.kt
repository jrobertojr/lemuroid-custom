package com.swordfish.lemuroid.app.shared.covers

import android.util.LruCache
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/** Short-lived HTTP misses; transient failures remain immediately retryable. Application interceptor. */
object ThrottleFailedThumbnailsInterceptor : Interceptor {
    private data class Miss(val status: Int, val expires: Long)
    private val misses = LruCache<String, Miss>(512)
    private fun now() = System.nanoTime() / 1_000_000
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val key = request.url.toString()
        misses[key]?.takeIf { it.expires > now() }?.let {
            return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(it.status)
                .message("Cached image miss").body(ByteArray(0).toResponseBody()).build()
        }
        val response = chain.proceed(request)
        if (response.code == 404 || response.code == 410) misses.put(key, Miss(response.code, now() + 30_000L))
        return response
    }
}
