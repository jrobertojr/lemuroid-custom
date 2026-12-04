package com.swordfish.lemuroid.app.shared.metadata

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.webkit.WebResourceResponse
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.swordfish.lemuroid.app.LemuroidApplication
import com.swordfish.lemuroid.app.shared.covers.CoverFallbackInterceptor
import com.swordfish.lemuroid.app.shared.hub.HubConfigManager
import com.swordfish.lemuroid.app.shared.hub.LocadoraRepoStore
import com.swordfish.lemuroid.lib.library.GameSystem
import com.swordfish.lemuroid.lib.library.db.entity.Game
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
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
import java.util.Locale

/** One presentation identity, enrichment policy and Coil loader for Jogar and the WebView. */
object GamePresentationRepository {
    data class Seed(val system: String, val title: String, val filename: String, val cover: String?, val custom: String?)
    private val seeds = TimedMetadataCache<Seed>(256, TimeUnit.MINUTES.toMillis(10), 30_000)
    private val extras = TimedMetadataCache<String>(192, TimeUnit.MINUTES.toMillis(15), 30_000)
    private val locks = Array(32) { Mutex() }
    private val imagePermits = Semaphore(3)
    private val metadataPermits = Semaphore(3)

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
        val scoped = games.filter {
            val candidate = GameMediaIdentity.canonicalSystem(it.systemId)
            candidate == system || (system == "mame" && candidate in setOf("fbneo", "mame2003plus"))
        }
        val basename = filename.substringAfterLast('/').substringAfterLast('\\')
        if (docUri.isNotBlank()) scoped.singleOrNull { it.fileUri == docUri && (basename.isBlank() || it.fileName.equals(basename, ignoreCase = true)) }?.let { return it }
        if (basename.isBlank()) return null
        // Approximate/mod/region matches must never steal another file's personalized cover.
        return scoped.filter { it.fileName.equals(basename, ignoreCase = true) }.singleOrNull()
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
        return MessageDigest.getInstance("SHA-256").digest(state.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    suspend fun gallery(context: Context, game: Game): List<String> {
        val meta = metadata(context, game.systemId, game.title, game.fileName, docUri = game.fileUri)
        return listOf("snapUrl", "titleUrl", "heroUrl", "coverUrl", "wikiImageUrl", "logoUrl").mapNotNull {
            meta.optString(it).takeIf(String::isNotBlank)
        }.distinct()
    }

    /** Called by the shared image interceptor only after exact Libretro candidates have failed. */
    fun fallbackCover(context: Context, systemId: String, title: String, filename: String, cancelled: () -> Boolean = { false }): String? = runBlocking {
        val lookup = async { enrichment(context, Seed(GameMediaIdentity.canonicalSystem(systemId), title, filename, null, null), null) }
        val watcher = launch {
            while (lookup.isActive) {
                if (cancelled()) { lookup.cancel(); break }
                delay(50L)
            }
        }
        try {
            val extra = lookup.await()
            listOf("coverUrl", "wikiImageUrl", "heroUrl").firstNotNullOfOrNull { field ->
                GameMetadataEnricher.safeImageUrl(extra.optString(field))
            }
        } finally { watcher.cancel() }
    }

    /** Only admitted Game custom URIs are read. URL query parameters never authorize local files. */
    suspend fun webImage(context: Context, uri: Uri): WebResourceResponse = withContext(Dispatchers.IO) {
        val kind = uri.lastPathSegment.orEmpty()
        if (kind !in setOf("cover", "snap", "title")) return@withContext emptyImage()
        val seed = seed(context, uri.getQueryParameter("system").orEmpty(), uri.getQueryParameter("title").orEmpty(),
            uri.getQueryParameter("file")?.ifBlank { null } ?: uri.getQueryParameter("rom").orEmpty(), uri.getQueryParameter("docUri").orEmpty())
        val hint = safeHintUrl(uri.getQueryParameter("hint").orEmpty())
        val candidates = when (kind) {
            "cover" -> listOfNotNull(seed.custom, seed.cover, hint)
            "snap" -> listOfNotNull(derive(seed.cover, "Named_Snaps"), hint)
            else -> listOfNotNull(derive(seed.cover, "Named_Titles"), hint)
        }.distinct()
        val bytes = withTimeoutOrNull(12_000) {
            imagePermits.withPermit {
                for (url in candidates) {
                    currentCoroutineContext().ensureActive()
                    val request = ImageRequest.Builder(context.applicationContext)
                        .data(url)
                        .size(if (kind == "cover") 384 else 640)
                        .allowHardware(false)
                        .memoryCachePolicy(CachePolicy.DISABLED)
                        .diskCachePolicy(CachePolicy.ENABLED)
                        .setHeader(CoverFallbackInterceptor.HEADER_GAME_FILENAME, Uri.encode(seed.filename))
                        .setHeader(CoverFallbackInterceptor.HEADER_MEDIA_KIND, kind)
                        .setHeader(CoverFallbackInterceptor.HEADER_GAME_SYSTEM, seed.system)
                        .build()
                    val loaded = context.imageLoader.execute(request)
                    if (loaded is SuccessResult) {
                        val output = ByteArrayOutputStream(16 * 1024)
                        val format =
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                Bitmap.CompressFormat.WEBP_LOSSY
                            } else {
                                @Suppress("DEPRECATION")
                                Bitmap.CompressFormat.WEBP
                            }
                        loaded.drawable.toBitmap().compress(format, 82, output)
                        return@withPermit output.toByteArray()
                    }
                }
                null
            }
        }
        val cacheHeader = if (!seed.custom.isNullOrBlank()) "private, max-age=120" else "private, max-age=1800"
        if (bytes == null) emptyImage() else WebResourceResponse("image/webp", null, 200, "OK",
            mapOf("Cache-Control" to cacheHeader, "Access-Control-Allow-Origin" to "https://locadoura.local"), ByteArrayInputStream(bytes))
    }

    internal fun derive(cover: String?, type: String): String? = cover?.takeIf { it.contains("/Named_Boxarts/") }?.replace("/Named_Boxarts/", "/$type/")
    internal fun encode(text: String): String = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
    fun webUrl(system: String, title: String, file: String, kind: String, hint: String = "", docUri: String = ""): String =
        "https://locadoura.local/__game_media/$kind?system=${encode(system)}&title=${encode(title)}&file=${encode(file)}&hint=${encode(hint)}&docUri=${encode(docUri)}"
    private fun emptyImage() = WebResourceResponse("image/png", null, 404, "Not Found", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(ByteArray(0)))
}
