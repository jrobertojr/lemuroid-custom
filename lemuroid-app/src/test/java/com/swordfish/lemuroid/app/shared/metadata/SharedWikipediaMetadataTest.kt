package com.swordfish.lemuroid.app.shared.metadata

import java.io.IOException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.Timeout
import okio.buffer
import org.junit.Assert.*
import org.junit.Test

class SharedWikipediaMetadataTest {
    @Test fun cancellingConsumerCancelsTheActualHttpCall() = runBlocking {
        val call = FakeCall()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            with(SharedWikipediaMetadata) { call.awaitBoundedBody() }
        }
        assertTrue(call.executed)
        assertFalse(call.cancelled)
        job.cancel()
        job.join()
        assertTrue(call.cancelled)
        // A late network callback must not resume a cancelled UI lookup.
        call.callback!!.onFailure(call, IOException("cancelled"))
        assertTrue(job.isCancelled)
    }

    @Test fun oversizedResponseIsRejectedAndClosed() = runBlocking {
        val call = FakeCall()
        var result: String? = "pending"
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            result = with(SharedWikipediaMetadata) { call.awaitBoundedBody() }
        }
        var closed = false
        val source = object : ForwardingSource(Buffer()) {
            override fun close() { closed = true; super.close() }
        }.buffer()
        val body = object : ResponseBody() {
            override fun contentType() = null
            override fun contentLength() = 512L * 1024 + 1
            override fun source() = source
        }
        call.callback!!.onResponse(call, Response.Builder()
            .request(call.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body).build())
        job.join()
        assertNull(result)
        assertTrue(closed)
    }

    private class FakeCall : Call {
        var executed = false
        var cancelled = false
        var callback: Callback? = null
        override fun request(): Request = Request.Builder().url("https://example.invalid/").build()
        override fun execute(): Response = error("No real network in tests")
        override fun enqueue(responseCallback: Callback) { executed = true; callback = responseCallback }
        override fun cancel() { cancelled = true }
        override fun isExecuted(): Boolean = executed
        override fun isCanceled(): Boolean = cancelled
        override fun timeout(): Timeout = Timeout.NONE
        override fun clone(): Call = FakeCall()
    }
}
