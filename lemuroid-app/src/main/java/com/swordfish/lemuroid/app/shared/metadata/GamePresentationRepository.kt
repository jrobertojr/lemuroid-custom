package com.swordfish.lemuroid.app.shared.metadata

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.webkit.WebResourceResponse
import com.swordfish.lemuroid.app.LemuroidApplication
import com.swordfish.lemuroid.app.shared.covers.CoverFallbackInterceptor
import com.swordfish.lemuroid.app.shared.hub.HubConfigManager
import com.swordfish.lemuroid.app.shared.hub.LocadoraRepoStore
import com.swordfish.lemuroid.app.shared.network.SharedHttpClient
import com.swordfish.lemuroid.lib.library.GameSystem
import com.swordfish.lemuroid.lib.library.db.entity.Game
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Request
import java.util.Locale

/** One presentation identity, enrichment policy and Coil loader for Jogar and the WebView. */
object GamePresentationRepository {
    data class Seed(val system: String, val title: String, val filename: String, val cover: String?, val custom: String?)
    private val seeds = TimedMetadataCache<Seed>(256, TimeUnit.MINUTES.toMillis(10), 30_000)
    private val extras = TimedMetadataCache<String>(192, TimeUnit.MINUTES.toMillis(15), 30_000)
    private val locks = Array(32) { Mutex() }
    private val imagePermits = Semaphore(2)
    private val metadataPermits = Semaphore(2)
    private val fallbackCoverPermits = Semaphore(if (Build.SUPPORTED_64_BIT_ABIS?.isEmpty() == true) 1 else 2)
    private val webImageNotFound = TimedMetadataCache<Boolean>(512, 30_000, 30_000)
    @Volatile private var cachedPolicyState: Pair<String, String>? = null
    private const val FALLBACK_COVER_TIMEOUT_MS = 5_000L

    fun clearTransientCaches() {
        seeds.clear()
        extras.clear()
        webImageNotFound.clear()
        SharedWikipediaMetadata.clearCache()
        cachedPolicyState = null
    }
    private val webImageClient: OkHttpClient by lazy {
        SharedHttpClient.newBuilder()
            .addInterceptor(CoverFallbackInterceptor)
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
    private const val MAX_WEB_IMAGE_BYTES = 1024 * 1024
    private const val GRID_COVER_MAX_DIM_PX = 320
    private const val GRID_COVER_MAX_DIM_32BIT_PX = 240
    private const val DETAIL_MEDIA_MAX_DIM_PX = 720
    private const val DETAIL_MEDIA_MAX_DIM_32BIT_PX = 560

    internal fun safeHintUrl(raw: String): String? {
        val url = raw.toHttpUrlOrNull() ?: return null
        if (url.host == "locadoura.local" || url.username.isNotBlank() || url.password.isNotBlank()) return null
        if (url.queryParameterNames.any { it.lowercase(Locale.ROOT) in setOf("ssid", "sspassword", "devid", "devpassword", "apikey", "api_key", "token", "password") }) return null
        return url.toString()
    }

    internal fun nativeSystem(system: String): String = when (system) {
        "megadrive" -> "md"
        "mastersystem" -> "sms"
        "segacd" -> "scd"
        else -> system
    }

    internal fun findLocal(games: List<Game>, systemId: String, filename: String, docUri: String = ""): Game? {
        val system = GameMediaIdentity.canonicalSystem(systemId)
        val basename = filename.substringAfterLast('/').substringAfterLast('\\')
        if (docUri.isBlank() && basename.isBlank()) return null

        var uriMatch: Game? = null
        var uriMatchCount = 0
        var nameMatch: Game? = null
        var nameMatchCount = 0

        for (i in games.indices) {
            val game = games[i]
            val candidate = GameMediaIdentity.canonicalSystem(game.systemId)
            val systemMatches = candidate == system || (system == "mame" && (candidate == "fbneo" || candidate == "mame2003plus"))
            if (!systemMatches) continue

            if (docUri.isNotBlank() && game.fileUri == docUri && (basename.isBlank() || game.fileName.equals(basename, ignoreCase = true))) {
                uriMatch = game
                uriMatchCount++
            }
            if (basename.isNotBlank() && game.fileName.equals(basename, ignoreCase = true)) {
                nameMatch = game
                nameMatchCount++
            }
        }
        // An explicit document identity must never borrow a different document's custom art.
        if (docUri.isNotBlank()) return if (uriMatchCount == 1) uriMatch else null
        if (basename.isBlank()) return null
        // Approximate/mod/region matches must never steal another file's personalized cover.
        return if (nameMatchCount == 1) nameMatch else null
    }

    suspend fun seed(context: Context, systemId: String, title: String, filename: String, docUri: String = ""): Seed = withContext(Dispatchers.IO) {
        val system = GameMediaIdentity.canonicalSystem(systemId)
        val basename = filename.substringAfterLast('/').substringAfterLast('\\')
        val local = findLocal(HubConfigManager.getIndexedGamesSnapshot(), system, basename, docUri)
        if (local != null) {
            return@withContext Seed(system, local.title, local.fileName, local.coverFrontUrl, local.customCoverUri)
        }
        val key = "$system\u0000$basename\u0000$title"
        seeds.get(key)?.value?.let { return@withContext it }
        val app = context.applicationContext as? LemuroidApplication
        val matched = try {
            app?.gameMetadataProvider?.get()?.retrieveCatalogMetadata(nativeSystem(system), basename, title)
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) { null }
        val canonical = matched?.name?.ifBlank { null } ?: title.ifBlank { basename }
        val cover = matched?.thumbnail ?: defaultCover(system, canonical)
        Seed(system, canonical, basename, cover, null).also { seeds.put(key, it) }
    }

    private fun defaultCover(system: String, title: String): String? {
        if (title.isBlank()) return null
        val name = if (system == "mame" || system == "mame2003plus") "MAME" else
            runCatching { GameSystem.findById(nativeSystem(system)).libretroFullName }.getOrNull() ?: return null
        val stem = title.replace(Regex("[&*/:`<>?\\\\|]"), "_").removeSuffix(".zip")
        return "https://thumbnails.libretro.com/${encode(name)}/Named_Boxarts/${encode(stem)}.png"
    }

    /** Network enrichment runs only for selection/details or a failed visible cover, not a catalog scan. */
    suspend fun metadata(context: Context, systemId: String, title: String, filename: String, hash: JSONObject? = null, docUri: String = ""): JSONObject = withContext(Dispatchers.IO) {
        val seed = seed(context, systemId, title, filename, docUri)
        val extra = enrichment(context, seed, hash)
        val result = JSONObject(extra.toString())
        result.put("canonicalTitle", seed.title).put("systemId", seed.system)
        if (!seed.custom.isNullOrBlank()) result.put("coverUrl", seed.custom)
        else if (result.optString("coverUrl").isBlank()) seed.cover?.let { result.put("coverUrl", it) }
        if (result.optString("snapUrl").isBlank()) derive(seed.cover, "Named_Snaps")?.let { result.put("snapUrl", it) }
        if (result.optString("titleUrl").isBlank()) derive(seed.cover, "Named_Titles")?.let { result.put("titleUrl", it) }
        result
    }

    private suspend fun enrichment(context: Context, seed: Seed, hash: JSONObject?): JSONObject {
        val cleanTitle = GameMediaIdentity.cleanTitle(seed.title)
        val key = "${seed.system}\u0000${GameMediaIdentity.titleKey(cleanTitle)}\u0000${seed.filename}\u0000${hash ?: ""}\u0000${policyKey(context)}"
        extras.get(key)?.let { return it.value?.let(::JSONObject) ?: JSONObject().put("ok", true) }
        return locks[(key.hashCode() and Int.MAX_VALUE) % locks.size].withLock {
            extras.get(key)?.let { return@withLock it.value?.let(::JSONObject) ?: JSONObject().put("ok", true) }
            val value = withTimeoutOrNull(20_000) {
                metadataPermits.withPermit { GameMetadataEnricher.fetch(context, seed.system, cleanTitle, seed.filename, hash) }
            }
            currentCoroutineContext().ensureActive()
            if (value != null) extras.put(key, value.takeIf { it.length() > 1 }?.toString())
            value ?: JSONObject().put("ok", false).put("transient", true)
        }
    }

    /** Changes in provider preferences/credentials invalidate shared results without logging secrets. */
    private fun policyKey(context: Context): String {
        val store = LocadoraRepoStore(context.applicationContext)
        val state = listOf(store.isWikipediaEnabled(), store.isHasheousEnabled(), store.isScreenScraperEnabled(),
            store.isSteamGridDbEnabled(), store.getScreenScraperUser(), store.getScreenScraperPassword(), store.getSteamGridDbKey()).joinToString("\u0000")
        cachedPolicyState?.let { (prevState, prevHash) ->
            if (prevState == state) return prevHash
        }
        val hash = MessageDigest.getInstance("SHA-256").digest(state.toByteArray()).joinToString("") { "%02x".format(it) }
        cachedPolicyState = state to hash
        return hash
    }

    internal fun galleryFromMetadata(meta: JSONObject): List<String> =
        listOf("snapUrl", "titleUrl", "heroUrl", "coverUrl", "wikiImageUrl", "logoUrl").mapNotNull {
            meta.optString(it).takeIf(String::isNotBlank)
        }.distinct()

    suspend fun gallery(context: Context, game: Game): List<String> {
        val meta = metadata(context, game.systemId, game.title, game.fileName, docUri = game.fileUri)
        return galleryFromMetadata(meta)
    }

    /** Memory-only fallback lookup used by scrolling grid thumbnails (zero network, zero blocking). */
    fun cachedFallbackCover(context: Context, systemId: String, title: String, filename: String): String? {
        val system = GameMediaIdentity.canonicalSystem(systemId)
        val cleanTitle = GameMediaIdentity.cleanTitle(title)
        val key = "$system\u0000${GameMediaIdentity.titleKey(cleanTitle)}\u0000$filename\u0000\u0000${policyKey(context)}"
        val raw = extras.get(key)?.value ?: return null
        val extra = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        return listOf("coverUrl", "wikiImageUrl", "heroUrl").firstNotNullOfOrNull { field ->
            GameMetadataEnricher.safeImageUrl(extra.optString(field))
        }
    }

    /** Called by the shared image interceptor only after exact Libretro candidates have failed. */
    fun fallbackCover(context: Context, systemId: String, title: String, filename: String, cancelled: () -> Boolean = { false }): String? = runBlocking {
        if (cancelled()) return@runBlocking null
        val lookup = async {
            withTimeoutOrNull(FALLBACK_COVER_TIMEOUT_MS) {
                fallbackCoverPermits.withPermit {
                    enrichment(context, Seed(GameMediaIdentity.canonicalSystem(systemId), title, filename, null, null), null)
                }
            }
        }
        val watcher = launch {
            while (lookup.isActive) {
                if (cancelled()) { lookup.cancel(); break }
                delay(50L)
            }
        }
        try {
            val extra = lookup.await() ?: return@runBlocking null
            listOf("coverUrl", "wikiImageUrl", "heroUrl").firstNotNullOfOrNull { field ->
                GameMetadataEnricher.safeImageUrl(extra.optString(field))
            }
        } catch (failure: CancellationException) {
            // The synchronous interceptor translates cancellation to IOException at
            // its boundary; do not leak a coroutine cancellation onto OkHttp's worker.
            if (cancelled()) null else throw failure
        } finally { watcher.cancel() }
    }

    /** Only admitted Game custom URIs are read. URL query parameters never authorize local files. */
    suspend fun webImage(context: Context, uri: Uri): WebResourceResponse = withContext(Dispatchers.IO) {
        // Locadora may be the first screen opened, before Coil initializes the shared interceptor.
        CoverFallbackInterceptor.initialize(context)
        val kind = uri.lastPathSegment.orEmpty()
        if (kind !in setOf("cover", "snap", "title")) return@withContext emptyImage()
        val seed = seed(context, uri.getQueryParameter("system").orEmpty(), uri.getQueryParameter("title").orEmpty(),
            uri.getQueryParameter("file")?.ifBlank { null } ?: uri.getQueryParameter("rom").orEmpty(), uri.getQueryParameter("docUri").orEmpty())
        val hint = safeHintUrl(uri.getQueryParameter("hint").orEmpty())
        val isFullDetail = uri.getQueryParameter("full") == "1" || kind != "cover"
        val is32BitOnly = Build.SUPPORTED_64_BIT_ABIS.isEmpty()
        val maxDimPx =
            if (isFullDetail) {
                if (is32BitOnly) DETAIL_MEDIA_MAX_DIM_32BIT_PX else DETAIL_MEDIA_MAX_DIM_PX
            } else {
                if (is32BitOnly) GRID_COVER_MAX_DIM_32BIT_PX else GRID_COVER_MAX_DIM_PX
            }
        val sizeBucket = if (isFullDetail) "f$maxDimPx" else "t$maxDimPx"
        // Disk cache in `cash/` owns persistence; `no-store` prevents Chromium from duplicating bitmaps in WebView cache/RAM.
        val cacheHeader = "no-store"
        val diskKey = CoverDiskCache.cacheKey(kind, sizeBucket, seed.system, seed.custom.orEmpty(), seed.cover.orEmpty(), hint.orEmpty())

        // 1. Fast zero-RAM disk cache hit from `cash/` folder alongside ROMs.
        CoverDiskCache.openIfPresent(context, diskKey)?.let { cached ->
            return@withContext WebResourceResponse(
                cached.mimeType,
                null,
                200,
                "OK",
                mapOf("Cache-Control" to cacheHeader, "Access-Control-Allow-Origin" to "https://locadoura.local"),
                cached.stream,
            )
        }

        if (webImageNotFound.get(diskKey) != null) return@withContext emptyImage()

        val candidates = buildList {
            when (kind) {
                "cover" -> {
                    seed.custom?.let { add(it) }
                    seed.cover?.let { cover ->
                        add(cover)
                        CoverFallbackInterceptor.mirrorUrl(cover)?.let { add(it) }
                    }
                    hint?.let { h ->
                        add(h)
                        CoverFallbackInterceptor.mirrorUrl(h)?.let { add(it) }
                    }
                    derive(seed.cover, "Named_Titles")?.let { t ->
                        add(t)
                        CoverFallbackInterceptor.mirrorUrl(t)?.let { add(it) }
                    }
                    derive(seed.cover, "Named_Snaps")?.let { s ->
                        add(s)
                        CoverFallbackInterceptor.mirrorUrl(s)?.let { add(it) }
                    }
                }
                "snap" -> {
                    derive(seed.cover, "Named_Snaps")?.let { s ->
                        add(s)
                        CoverFallbackInterceptor.mirrorUrl(s)?.let { add(it) }
                    }
                    hint?.let { add(it) }
                }
                else -> {
                    derive(seed.cover, "Named_Titles")?.let { t ->
                        add(t)
                        CoverFallbackInterceptor.mirrorUrl(t)?.let { add(it) }
                    }
                    hint?.let { add(it) }
                }
            }
        }.distinct()

        // Queue time is not a failed download. Only active work consumes the timeout.
        val fetched = imagePermits.withPermit {
            withTimeoutOrNull(12_000) {
                for (url in candidates) {
                    currentCoroutineContext().ensureActive()
                    val result =
                        if (url.startsWith("content://", ignoreCase = true) || url.startsWith("file://", ignoreCase = true)) {
                            readLocalCustomCover(context, url)
                        } else {
                            fetchRemoteImageBytes(url, seed, kind, isFullDetail)
                        }
                    if (result != null) {
                        val (rawBytes, rawMime) = result
                        val compact = compactForWebView(rawBytes, rawMime, maxDimPx)
                        CoverDiskCache.put(context, diskKey, compact.first, compact.second)
                        return@withTimeoutOrNull compact
                    }
                }
                null
            }
        }
        if (fetched == null) {
            webImageNotFound.put(diskKey, true)
            emptyImage()
        } else {
            WebResourceResponse(
                fetched.second,
                null,
                200,
                "OK",
                mapOf("Cache-Control" to cacheHeader, "Access-Control-Allow-Origin" to "https://locadoura.local"),
                ByteArrayInputStream(fetched.first),
            )
        }
    }

    private fun readLocalCustomCover(context: Context, uriStr: String): Pair<ByteArray, String>? =
        runCatching {
            val uri = Uri.parse(uriStr)
            val stream = context.contentResolver.openInputStream(uri) ?: return@runCatching null
            val bytes = stream.use { readBoundedImageBytes(it, MAX_WEB_IMAGE_BYTES) } ?: return@runCatching null
            val mime = sniffImageMime(bytes) ?: context.contentResolver.getType(uri)?.takeIf { it.startsWith("image/") } ?: "image/png"
            bytes to mime
        }.getOrNull()

    private suspend fun fetchRemoteImageBytes(url: String, seed: Seed, kind: String, isFullDetail: Boolean): Pair<ByteArray, String>? =
        suspendCancellableCoroutine { continuation ->
            val req = Request.Builder().url(url)
                .header(CoverFallbackInterceptor.HEADER_GAME_FILENAME, encode(seed.filename))
                .header(CoverFallbackInterceptor.HEADER_GAME_SYSTEM, seed.system)
                .header(CoverFallbackInterceptor.HEADER_MEDIA_KIND, kind)
                .header(CoverFallbackInterceptor.HEADER_MEDIA_SCOPE,
                    if (isFullDetail) CoverFallbackInterceptor.SCOPE_HERO else CoverFallbackInterceptor.SCOPE_GRID)
                .get().build()
            val call = webImageClient.newCall(req)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resume(null)
                }
                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching { readRemoteImage(response) }.getOrNull()
                    if (continuation.isActive) continuation.resume(result)
                }
            })
        }

    private fun readRemoteImage(response: Response): Pair<ByteArray, String>? = response.use { res ->
        if (!res.isSuccessful) return null
        val headerMime = res.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
        if (headerMime != null && !headerMime.startsWith("image/") && headerMime != "application/octet-stream") return null
        if ((res.body?.contentLength() ?: -1L) > MAX_WEB_IMAGE_BYTES) return null
        val bytes = res.body?.byteStream()?.use { readBoundedImageBytes(it, MAX_WEB_IMAGE_BYTES) } ?: return null
        val mime = sniffImageMime(bytes) ?: headerMime?.takeIf { it.startsWith("image/") } ?: return null
        bytes to mime
    }

    private fun readBoundedImageBytes(input: InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream(16 * 1024)
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buf)
            if (read < 0) break
            total += read
            if (total > maxBytes) return null
            out.write(buf, 0, read)
        }
        return if (total > 0) out.toByteArray() else null
    }

    private fun sniffImageMime(bytes: ByteArray): String? {
        if (bytes.size < 4) return null
        if (bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()) {
            return "image/png"
        }
        if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()) {
            return "image/jpeg"
        }
        if (bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() && bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
        ) {
            return "image/webp"
        }
        if (bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte()) {
            return "image/gif"
        }
        return null
    }

    /**
     * Downsamples oversized cover/screenshot images before writing to `cash/` and streaming to WebView.
     * Prevents 32-bit Android TV WebView renderers from decoding 1000x1000+ PNGs (4+ MB RGBA each)
     * into GPU/Skia memory for 180px grid cards.
     */
    internal fun compactForWebView(
        rawBytes: ByteArray,
        rawMime: String,
        maxDimPx: Int,
    ): Pair<ByteArray, String> {
        if (rawMime.equals("image/gif", ignoreCase = true) || maxDimPx <= 0) {
            return rawBytes to rawMime
        }
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
            val srcW = bounds.outWidth
            val srcH = bounds.outHeight
            if (srcW <= 0 || srcH <= 0) return@runCatching rawBytes to rawMime
            val longest = maxOf(srcW, srcH)
            if (longest <= maxDimPx && rawBytes.size <= 48 * 1024) {
                return@runCatching rawBytes to rawMime
            }
            var sampleSize = 1
            while ((longest / (sampleSize * 2)) >= maxDimPx) {
                sampleSize *= 2
            }
            val decodeOpts =
                BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
            val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
                ?: return@runCatching rawBytes to rawMime
            var working: Bitmap = decoded
            try {
                val curLongest = maxOf(decoded.width, decoded.height)
                if (curLongest > maxDimPx) {
                    val scale = maxDimPx.toFloat() / curLongest.toFloat()
                    val dstW = (decoded.width * scale).toInt().coerceAtLeast(1)
                    val dstH = (decoded.height * scale).toInt().coerceAtLeast(1)
                    working = Bitmap.createScaledBitmap(decoded, dstW, dstH, true)
                }
                val out = ByteArrayOutputStream(16 * 1024)
                val (format, outMime) =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        Bitmap.CompressFormat.WEBP_LOSSY to "image/webp"
                    } else {
                        @Suppress("DEPRECATION")
                        Bitmap.CompressFormat.WEBP to "image/webp"
                    }
                val ok = working.compress(format, 82, out)
                if (ok && out.size() > 0) {
                    out.toByteArray() to outMime
                } else {
                    rawBytes to rawMime
                }
            } finally {
                if (working !== decoded) working.recycle()
                decoded.recycle()
            }
        }.getOrElse { rawBytes to rawMime }
    }

    internal fun derive(cover: String?, type: String): String? = cover?.takeIf { it.contains("/Named_Boxarts/") }?.replace("/Named_Boxarts/", "/$type/")
    internal fun encode(text: String): String = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
    fun webUrl(system: String, title: String, file: String, kind: String, hint: String = "", docUri: String = ""): String =
        "https://locadoura.local/__game_media/$kind?system=${encode(system)}&title=${encode(title)}&file=${encode(file)}&hint=${encode(hint)}&docUri=${encode(docUri)}"
    private fun emptyImage() = WebResourceResponse("image/png", null, 404, "Not Found", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(ByteArray(0)))
}
