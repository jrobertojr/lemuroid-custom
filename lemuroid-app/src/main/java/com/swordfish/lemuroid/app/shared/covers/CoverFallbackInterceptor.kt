package com.swordfish.lemuroid.app.shared.covers

import android.content.Context
import android.net.Uri
import com.swordfish.lemuroid.app.shared.metadata.GameMediaIdentity
import com.swordfish.lemuroid.app.shared.metadata.GamePresentationRepository
import com.swordfish.lemuroid.app.shared.metadata.SharedWikipediaMetadata
import com.swordfish.lemuroid.lib.library.GameSystem
import java.util.concurrent.TimeUnit
import android.util.LruCache
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Protocol
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import okhttp3.Response
import org.json.JSONObject
import timber.log.Timber
import java.util.Locale
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

object CoverFallbackInterceptor : Interceptor {
    const val HEADER_GAME_FILENAME = "X-Lemuroid-Game-Filename"
    const val HEADER_GAME_SYSTEM = "X-Lemuroid-Game-System"
    const val HEADER_MEDIA_KIND = "X-Lemuroid-Media-Kind"
    @Volatile private var applicationContext: Context? = null
    fun initialize(context: Context) { applicationContext = context.applicationContext }
    private fun now() = System.nanoTime() / 1_000_000
    private data class ArtIndex(val entries: List<BoxartCandidate>, val expiresAt: Long)

    private data class BoxartCandidate(
        val fileName: String,
        val tokens: Set<String>,
        val collapsed: String,
        val regionBonus: Int,
        val penalty: Int,
    )

    private val notFoundCache = LruCache<String, Long>(512)
    private val systemBoxartsCache = LruCache<String, ArtIndex>(3)
    private val systemFetchLocks = Array(32) { Any() }

    fun clearCaches() {
        systemBoxartsCache.evictAll()
        notFoundCache.evictAll()
    }

    private val NON_ALNUM_RUN = Regex("[^a-z0-9]+")
    private val NON_ALNUM_CHAR = Regex("[^a-z0-9]")
    private val PARENS_OR_BRACKETS = Regex("\\s*[(\\[][^)\\]]*[)\\]]")
    private val DISC_SUFFIX = Regex("\\s+(?:CD|Disc|Disk)\\s*\\d+.*$", RegexOption.IGNORE_CASE)
    private val VERSION_SUFFIX = Regex("\\s+v\\d+(?:\\.\\d+)*$", RegexOption.IGNORE_CASE)
    private val LEADING_ARTICLE = Regex("^(The|A|An)\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val TRAILING_ARTICLE = Regex("^(.+),\\s*(The|A|An)$", RegexOption.IGNORE_CASE)
    private val THUMB_REPLACE = Regex("[&*/:`<>?\\\\|]")
    private val FALLBACK_REGIONS = listOf("USA", "World", "Europe", "Japan", "Europe, Brazil")
    private val STOP_WORDS = setOf("the", "and", "for", "of", "a", "an")
    private val TOKEN_NORMALIZATIONS =
        mapOf(
            "ii" to "2",
            "iii" to "3",
            "iv" to "4",
            "vi" to "6",
            "vii" to "7",
            "viii" to "8",
            "ix" to "9",
            "bros" to "brothers",
            "vs" to "versus",
        )
    private val PENALTY_TAGS =
        listOf("(Beta", "(Proto", "(Demo", "(Sample", "(Aftermarket", "(Unl)", "(Pirate", "(Virtual Console", "(Switch Online")

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val originalUrl = request.url.toString()
        val gameFileName = request.header(HEADER_GAME_FILENAME)?.let(Uri::decode).orEmpty()
        val suppliedSystem = request.header(HEADER_GAME_SYSTEM).orEmpty()
        val kind = request.header(HEADER_MEDIA_KIND) ?: when {
            originalUrl.contains("/Named_Snaps/") -> "snap"
            originalUrl.contains("/Named_Titles/") -> "title"
            else -> "cover"
        }
        val clean = request.newBuilder().removeHeader(HEADER_GAME_FILENAME).removeHeader(HEADER_GAME_SYSTEM)
            .removeHeader(HEADER_MEDIA_KIND).build()
        val initial = try {
            chain.proceed(clean)
        } catch (failure: IOException) {
            if (chain.call().isCanceled() || request.url.host != "thumbnails.libretro.com") throw failure
            Response.Builder().request(clean).protocol(Protocol.HTTP_1_1).code(502)
                .message("Image source unavailable").body(ByteArray(0).toResponseBody()).build()
        }
        val imageType = initial.header("Content-Type")?.substringBefore(';')
        if (request.url.host != "thumbnails.libretro.com" ||
            (initial.isSuccessful && (imageType == null || imageType.startsWith("image/") || imageType == "application/octet-stream"))) return initial
        val key = "$originalUrl|$gameFileName|$suppliedSystem|$kind"
        if ((notFoundCache[key] ?: 0L) > now()) return initial
        initial.close()
        if (chain.call().isCanceled()) throw java.io.IOException("Image request cancelled")
        mirrorUrl(originalUrl)?.let { tryProceed(chain, clean, it)?.let { response -> return response } }
        val fileTitle = GameMediaIdentity.cleanTitle(gameFileName)
        val urlTitle = extractCleanTitle(originalUrl)
        // Resolve exact title/region variants within the same media type, never a different sequel.
        tryLibretroIndexFallback(chain, clean, originalUrl, fileTitle, urlTitle)?.let { return it }
        if (gameFileName.isNotBlank()) tryFilenameFallback(chain, clean, originalUrl, gameFileName, urlTitle)?.let { return it }
        if (kind == "cover") {
            // Title screens and gameplay remain legitimate cover fallbacks, with the same mirror.
            for (type in listOf("Named_Titles", "Named_Snaps")) {
                val url = originalUrl.replace("/Named_Boxarts/", "/$type/")
                tryProceed(chain, clean, url)?.let { return it }
                mirrorUrl(url)?.let { tryProceed(chain, clean, it)?.let { response -> return response } }
            }
            val system = suppliedSystem.ifBlank { systemFromUrl(originalUrl) }
            val query = fileTitle.takeIf { GameMediaIdentity.matchesTitle(urlTitle, it) } ?: urlTitle
            val context = applicationContext
            val cover = if (context != null) GamePresentationRepository.fallbackCover(context, system, query, gameFileName) { chain.call().isCanceled() }
                else SharedWikipediaMetadata.lookupBlocking(query, system)?.imageUrl
            if (cover != null && cover != originalUrl) tryProceed(chain, clean, cover)?.let { return it }
        }
        notFoundCache.put(key, now() + 30_000L)
        return initial.newBuilder().body(ByteArray(0).toResponseBody()).build()
    }

    internal fun mirrorUrl(url: String): String? {
        val parsed = url.toHttpUrlOrNull() ?: return null
        if (parsed.host != "thumbnails.libretro.com" || parsed.pathSegments.size < 3) return null
        val system = parsed.pathSegments[0]
        val type = parsed.pathSegments[1]
        if (type !in setOf("Named_Boxarts", "Named_Titles", "Named_Snaps")) return null
        return "https://raw.githubusercontent.com/libretro-thumbnails/${GamePresentationRepository.encode(system.replace(' ', '_'))}/master/$type/${GamePresentationRepository.encode(parsed.pathSegments.last())}"
    }

    private fun systemFromUrl(url: String): String {
        val name = Uri.decode(url.substringAfter("thumbnails.libretro.com/").substringBefore('/'))
        if (name == "MAME") return "mame2003plus"
        return com.swordfish.lemuroid.lib.library.SystemID.values().firstOrNull { id ->
            runCatching { GameSystem.findById(id.dbname).libretroFullName == name }.getOrDefault(false)
        }?.dbname.orEmpty()
    }

    private fun tryProceed(
        chain: Interceptor.Chain,
        template: Request,
        url: String,
    ): Response? {
        return try {
            if (chain.call().isCanceled()) return null
            val req = template.newBuilder().url(url).build()
            val res = chain.proceed(req)
            if (res.isSuccessful && (res.header("Content-Type")?.substringBefore(';')?.let { it.startsWith("image/") || it == "application/octet-stream" } != false)) {
                res
            } else {
                res.close()
                null
            }
        } catch (e: Exception) {
            Timber.d(e, "Fallback cover request failed for $url")
            null
        }
    }

    private fun tryFilenameFallback(
        chain: Interceptor.Chain,
        template: Request,
        originalUrl: String,
        gameFileName: String,
        urlCleanTitle: String,
    ): Response? {
        val basePrefix = originalUrl.substringBeforeLast('/') + "/"
        val fileStem = gameFileName.substringBeforeLast('.').trim()
        if (fileStem.isBlank()) return null

        val candidateNames = linkedSetOf<String>()
        candidateNames.add(sanitizeThumbName(fileStem))
        candidateNames.add(fileStem.replace(" & ", "-").let(::sanitizeThumbName))

        val fileCleanTitle = cleanTitle(fileStem)
        if (fileCleanTitle.isNotBlank()) {
            val titleForms = buildTitleVariants(fileCleanTitle)
            for (form in titleForms) {
                val sanitized = sanitizeThumbName(form)
                for (region in FALLBACK_REGIONS) {
                    candidateNames.add("$sanitized ($region)")
                }
                candidateNames.add(sanitized)
            }
        }

        val candidateUrls =
            candidateNames
                .map { "$basePrefix${Uri.encode(it)}.png" }
                .filter { it != originalUrl }
                .take(8)

        for (candidateUrl in candidateUrls) {
            val res = tryProceed(chain, template, candidateUrl)
            if (res != null) {
                return res
            }
        }

        return null
    }

    private fun buildTitleVariants(title: String): List<String> {
        val variants = linkedSetOf<String>()
        variants.add(title)
        variants.add(title.replace(" & ", "-"))
        variants.add(title.replace(": ", " - "))

        LEADING_ARTICLE.matchEntire(title)?.let { m ->
            variants.add("${m.groupValues[2]}, ${m.groupValues[1]}")
        }
        TRAILING_ARTICLE.matchEntire(title)?.let { m ->
            variants.add("${m.groupValues[2]} ${m.groupValues[1]}")
        }

        return variants.toList()
    }

    private fun tryLibretroIndexFallback(
        chain: Interceptor.Chain,
        template: Request,
        originalUrl: String,
        fileCleanTitle: String,
        urlCleanTitle: String,
    ): Response? {
        val systemSegment =
            originalUrl
                .substringAfter("thumbnails.libretro.com/", "")
                .substringBefore("/Named_", "")
        if (systemSegment.isBlank()) return null

        val systemName = Uri.decode(systemSegment)
        val repoName = systemName.replace(' ', '_')
        val type = originalUrl.substringAfter("/$systemSegment/").substringBefore('/')
        val candidates = getOrFetchSystemBoxarts(chain, repoName, type)
        if (candidates.isEmpty()) return null

        val queries = listOf(fileCleanTitle, urlCleanTitle).filter { it.isNotBlank() }.distinct()
        var bestMatch: BoxartCandidate? = null
        var bestScore = Int.MIN_VALUE

        for (query in queries) {
            val queryTokens = tokenizeForMatch(query)
            if (queryTokens.isEmpty()) continue
            val queryNumeric = queryTokens.filter { it.all(Char::isDigit) }.toSet()
            val queryCollapsed = collapseAlphaNum(query)

            for (candidate in candidates) {
                val matchedCount = queryTokens.count { it in candidate.tokens }
                if (matchedCount == 0 || !GameMediaIdentity.matchesTitle(query, cleanTitle(candidate.fileName.removeSuffix(".png")))) continue

                val candNumeric = candidate.tokens.filter { it.all(Char::isDigit) }.toSet()
                if (queryNumeric != candNumeric) continue

                val extraTokens = (candidate.tokens - queryTokens).size
                val missingTokens = queryTokens.size - matchedCount
                val exactBonus = if (queryCollapsed.isNotEmpty() && queryCollapsed == candidate.collapsed) 200 else 0

                val score =
                    (matchedCount * 100) / queryTokens.size -
                        (extraTokens * 15) -
                        (missingTokens * 25) +
                        exactBonus +
                        candidate.regionBonus -
                        candidate.penalty

                if (score > bestScore) {
                    bestScore = score
                    bestMatch = candidate
                }
            }
        }

        if (bestMatch == null || bestScore < 70) return null

        val basePrefix = originalUrl.substringBeforeLast('/') + "/"
        val matchedUrl = "$basePrefix${Uri.encode(bestMatch.fileName)}"
        if (matchedUrl == originalUrl) return null

        return tryProceed(chain, template, matchedUrl)
    }

    private fun getOrFetchSystemBoxarts(
        chain: Interceptor.Chain,
        repoName: String,
        type: String,
    ): List<BoxartCandidate> {
        val key = "$repoName/$type"
        systemBoxartsCache[key]?.takeIf { it.expiresAt > now() }?.let { return it.entries }

        val lock = systemFetchLocks[(key.hashCode() and Int.MAX_VALUE) % systemFetchLocks.size]
        synchronized(lock) {
            systemBoxartsCache[key]?.takeIf { it.expiresAt > now() }?.let { return it.entries }

            val fetched = fetchSystemBoxartsFromGitHub(chain, repoName, type)
            systemBoxartsCache.put(key, ArtIndex(fetched, now() + if (fetched.isEmpty()) 30_000L else TimeUnit.HOURS.toMillis(6)))
            return fetched
        }
    }

    private fun fetchSystemBoxartsFromGitHub(
        chain: Interceptor.Chain,
        repoName: String,
        type: String,
    ): List<BoxartCandidate> {
        return try {
            val rootUrl = "https://api.github.com/repos/libretro-thumbnails/$repoName/git/trees/master"
            val rootJson = fetchJson(chain, rootUrl) ?: return emptyList()
            val rootTree = rootJson.optJSONArray("tree") ?: return emptyList()

            var boxartsSha: String? = null
            for (i in 0 until rootTree.length()) {
                val entry = rootTree.optJSONObject(i) ?: continue
                if (entry.optString("path") == type) {
                    boxartsSha = entry.optString("sha")
                    break
                }
            }
            if (boxartsSha.isNullOrBlank()) return emptyList()

            val boxartsUrl = "https://api.github.com/repos/libretro-thumbnails/$repoName/git/trees/$boxartsSha"
            val boxartsJson = fetchJson(chain, boxartsUrl) ?: return emptyList()
            val boxartsTree = boxartsJson.optJSONArray("tree") ?: return emptyList()

            val result = ArrayList<BoxartCandidate>(boxartsTree.length())
            for (i in 0 until boxartsTree.length()) {
                val entry = boxartsTree.optJSONObject(i) ?: continue
                val path = entry.optString("path")
                if (!path.endsWith(".png", ignoreCase = true)) continue

                val stem = path.removeSuffix(".png")
                val cleaned = cleanTitle(stem)
                val tokens = tokenizeForMatch(cleaned)
                if (tokens.isEmpty()) continue

                val regionBonus =
                    when {
                        stem.contains("(USA", ignoreCase = true) -> 30
                        stem.contains("(World", ignoreCase = true) -> 28
                        stem.contains("(Europe", ignoreCase = true) -> 25
                        stem.contains("(Brazil", ignoreCase = true) -> 22
                        stem.contains("(Japan", ignoreCase = true) -> 5
                        else -> 0
                    }

                var penalty = 0
                for (tag in PENALTY_TAGS) {
                    if (stem.contains(tag, ignoreCase = true)) {
                        penalty += 40
                    }
                }

                result.add(
                    BoxartCandidate(
                        fileName = path,
                        tokens = tokens,
                        collapsed = collapseAlphaNum(cleaned),
                        regionBonus = regionBonus,
                        penalty = penalty,
                    ),
                )
            }
            result
        } catch (e: Exception) {
            Timber.d(e, "Failed to fetch libretro-thumbnails index for $repoName")
            emptyList()
        }
    }

    private fun fetchJson(
        chain: Interceptor.Chain,
        url: String,
    ): JSONObject? {
        val req =
            Request.Builder()
                .url(url)
                .header("User-Agent", "LemuroidCustom/1.0")
                .header("Accept", "application/vnd.github+json")
                .build()
        return chain.proceed(req).use { res ->
            if (!res.isSuccessful) return null
            val body = res.body ?: return null
            if (body.contentLength() > 2 * 1024 * 1024) return null
            val source = body.source()
            source.request(2 * 1024 * 1024L + 1)
            if (source.buffer.size > 2 * 1024 * 1024L) return null
            val text = source.buffer.readUtf8()
            JSONObject(text)
        }
    }

    private fun tokenizeForMatch(title: String): Set<String> {
        return title
            .lowercase(Locale.ROOT)
            .split(NON_ALNUM_RUN)
            .map { TOKEN_NORMALIZATIONS[it] ?: it }
            .filter {
                (it.length >= 2 || (it.isNotEmpty() && it.all(Char::isDigit))) &&
                    it !in STOP_WORDS
            }
            .toSet()
    }

    private fun collapseAlphaNum(title: String): String {
        return title.lowercase(Locale.ROOT).replace(NON_ALNUM_CHAR, "")
    }

    private fun sanitizeThumbName(name: String): String {
        return name.replace(THUMB_REPLACE, "_")
    }

    private fun extractCleanTitle(libretroUrl: String): String {
        val fileName = Uri.decode(libretroUrl.substringAfterLast('/'))
        return cleanTitle(fileName.removeSuffix(".png"))
    }

    private fun cleanTitle(rawName: String): String {
        return rawName
            .replace('_', ' ')
            .replace(PARENS_OR_BRACKETS, "")
            .replace(DISC_SUFFIX, "")
            .replace(VERSION_SUFFIX, "")
            .trim(' ', '-', '_')
    }

}
