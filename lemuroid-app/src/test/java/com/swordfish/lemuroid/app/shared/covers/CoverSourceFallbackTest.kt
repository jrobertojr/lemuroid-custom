package com.swordfish.lemuroid.app.shared.covers

import java.io.IOException
import java.lang.reflect.Proxy
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class CoverSourceFallbackTest {
    private val source = Request.Builder().url("https://thumbnails.libretro.com/Nintendo/Named_Boxarts/Game.png").build()
    private fun chain(call: Call, proceed: (Request) -> Response): Interceptor.Chain = Proxy.newProxyInstance(
        Interceptor.Chain::class.java.classLoader, arrayOf(Interceptor.Chain::class.java),
    ) { _, method, args ->
        when (method.name) {
            "request" -> source
            "call" -> call
            "proceed" -> proceed(args!![0] as Request)
            else -> error("Unexpected chain operation: ${method.name}")
        }
    } as Interceptor.Chain

    @Test fun sourceNetworkFailureStillTriesExactMirror() {
        val requests = mutableListOf<Request>()
        val call = OkHttpClient().newCall(source)
        val response = CoverFallbackInterceptor.intercept(chain(call) { request ->
            requests.add(request)
            if (requests.size == 1) throw IOException("Primary source offline")
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .header("Content-Type", "image/png").body(byteArrayOf(1).toResponseBody()).build()
        })
        response.use {
            assertEquals(200, it.code)
            assertEquals(2, requests.size)
            assertEquals("raw.githubusercontent.com", requests[1].url.host)
            assertTrue(requests[1].url.encodedPath.endsWith("/Named_Boxarts/Game.png"))
        }
    }

    @Test fun cancellationStopsInsteadOfStartingAnotherSource() {
        var attempts = 0
        val call = OkHttpClient().newCall(source)
        call.cancel()
        try {
            CoverFallbackInterceptor.intercept(chain(call) { attempts++; throw IOException("Cancelled") })
            fail("Cancellation must propagate")
        } catch (_: IOException) { assertEquals(1, attempts) }
    }
}
