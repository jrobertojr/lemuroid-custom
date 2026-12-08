package com.swordfish.lemuroid.app.shared.metadata

import com.swordfish.lemuroid.app.shared.network.SharedHttpClient
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject

/** Shared, conservative Wikipedia identification for descriptions and artwork in every frontend. */
object SharedWikipediaMetadata {
    data class Result(val title: String, val synopsis: String, val language: String, val imageUrl: String?)

    private const val MAX_BODY_BYTES = 512 * 1024
    private val cache = TimedMetadataCache<Result>(192, TimeUnit.HOURS.toMillis(6), TimeUnit.SECONDS.toMillis(30))
    private val permits = Semaphore(3)
    private val locks = Array(32) { Mutex() }

    fun clearCache() {
        cache.clear()
    }
    private val client by lazy {
        SharedHttpClient.newBuilder().connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS).callTimeout(8, TimeUnit.SECONDS).build()
    }

    suspend fun lookup(title: String, systemId: String = ""): Result? {
        val clean = GameMediaIdentity.cleanTitle(title)
        if (clean.isBlank()) return null
        val key = "${GameMediaIdentity.canonicalSystem(systemId)}:${GameMediaIdentity.titleKey(clean)}"
        cache.get(key)?.let { return it.value }
        return locks[(key.hashCode() and Int.MAX_VALUE) % locks.size].withLock {
            cache.get(key)?.let { return@withLock it.value }
            permits.withPermit {
                currentCoroutineContext().ensureActive()
                val result = search("pt", clean) ?: search("en", clean)
                currentCoroutineContext().ensureActive()
                cache.put(key, result)
                result
            }
        }
    }

    /** Safe for existing synchronous OkHttp interceptors; interruption cancels the underlying call. */
    fun lookupBlocking(title: String, systemId: String = ""): Result? = runBlocking { lookup(title, systemId) }

    private suspend fun search(language: String, title: String): Result? = try {
        val suffix = if (language == "pt") "jogo" else "video game"
        val query = encode("$title $suffix")
        val search = getJson("https://$language.wikipedia.org/w/api.php?action=query&list=search&srsearch=$query&srlimit=5&format=json")
        val entries = search?.optJSONObject("query")?.optJSONArray("search")
        var matched: Result? = null
        if (entries != null) {
            for (index in 0 until entries.length()) {
                currentCoroutineContext().ensureActive()
                val candidate = entries.optJSONObject(index)?.optString("title", "").orEmpty()
                if (!GameMediaIdentity.matchesTitle(title, candidate)) continue
                val summary = getJson("https://$language.wikipedia.org/api/rest_v1/page/summary/${encode(candidate)}") ?: continue
                if (summary.optString("type") == "disambiguation") continue
                val resolvedTitle = summary.optString("title", candidate)
                if (!GameMediaIdentity.matchesTitle(title, resolvedTitle)) continue
                val synopsis = summary.optString("extract", "").trim()
                if (synopsis.length < 45) continue
                val image = summary.optJSONObject("thumbnail")?.optString("source")
                    ?.takeIf(::safeImageUrl)
                    ?: summary.optJSONObject("originalimage")?.optString("source")?.takeIf(::safeImageUrl)
                matched = Result(resolvedTitle, synopsis, language, image)
                break
            }
        }
        matched
    } catch (exception: CancellationException) {
        throw exception
    } catch (_: Exception) {
        currentCoroutineContext().ensureActive()
        null
    }

    private fun safeImageUrl(url: String): Boolean = url.startsWith("https://upload.wikimedia.org/")

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private suspend fun getJson(url: String): JSONObject? {
        val request = Request.Builder().url(url).header("User-Agent", "LemuroidCustom/1.0").build()
        val text = client.newCall(request).awaitBoundedBody() ?: return null
        currentCoroutineContext().ensureActive()
        return JSONObject(text)
    }

    /** Cancellation closes network/body reading as well as queued/header waits. */
    internal suspend fun Call.awaitBoundedBody(): String? = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, exception: IOException) {
                if (continuation.isActive) continuation.resumeWithException(exception)
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val text = response.use responseBlock@ {
                        if (!it.isSuccessful) return@responseBlock null
                        val body = it.body ?: return@responseBlock null
                        if (body.contentLength() > MAX_BODY_BYTES) return@responseBlock null
                        body.byteStream().use streamBlock@ { stream ->
                            val output = ByteArrayOutputStream()
                            val buffer = ByteArray(8192)
                            var total = 0
                            while (true) {
                                if (!continuation.isActive) return@streamBlock null
                                val count = stream.read(buffer, 0, minOf(buffer.size, MAX_BODY_BYTES + 1 - total))
                                if (count < 0) break
                                total += count
                                if (total > MAX_BODY_BYTES) return@streamBlock null
                                output.write(buffer, 0, count)
                            }
                            output.toString("UTF-8")
                        }
                    }
                    if (continuation.isActive) continuation.resume(text)
                } catch (exception: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(exception)
                }
            }
        })
    }
}

/** Nullable entries distinguish a cached miss from no cache; both success and failure expire. */
internal class TimedMetadataCache<T>(
    private val capacity: Int,
    private val successTtl: Long,
    private val missTtl: Long,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    data class Entry<T>(val value: T?, val expiresAt: Long)
    private val entries = LinkedHashMap<String, Entry<T>>(16, 0.75f, true)

    @Synchronized fun get(key: String): Entry<T>? {
        val entry = entries[key] ?: return null
        if (now() >= entry.expiresAt) {
            entries.remove(key)
            return null
        }
        return entry
    }

    @Synchronized fun put(key: String, value: T?) {
        entries[key] = Entry(value, now() + if (value == null) missTtl else successTtl)
        while (entries.size > capacity) entries.remove(entries.keys.first())
    }

    @Synchronized fun clear() {
        entries.clear()
    }
}
