package com.swordfish.lemuroid.app.shared.covers

import android.content.Context
import com.swordfish.lemuroid.app.shared.metadata.GameMediaIdentity
import com.swordfish.lemuroid.app.shared.metadata.GamePresentationRepository
import com.swordfish.lemuroid.app.shared.metadata.SharedWikipediaMetadata
import com.swordfish.lemuroid.lib.library.GameSystem
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import timber.log.Timber
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

object CoverFallbackInterceptor : Interceptor {
    const val HEADER_GAME_FILENAME = "X-Lemuroid-Game-Filename"
    const val HEADER_GAME_SYSTEM = "X-Lemuroid-Game-System"
    const val HEADER_MEDIA_KIND = "X-Lemuroid-Media-Kind"
    const val HEADER_MEDIA_SCOPE = "X-Lemuroid-Media-Scope"
    const val SCOPE_GRID = "grid"
    const val SCOPE_HERO = "hero"

    private const val MAX_NOT_FOUND_ENTRIES = 512
    private const val NOT_FOUND_TTL_MS = 120_000L
    private const val TRANSIENT_ERROR_TTL_MS = 20_000L
    private const val MAX_ROOT_TREE_BYTES = 128 * 1024
    private const val MAX_BOXARTS_TREE_BYTES = 2 * 1024 * 1024
    private const val MAX_FILENAME_FALLBACKS = 4

    @Volatile private var applicationContext: Context? = null
    @Volatile private var constrainedMemoryDevice: Boolean = false

    fun initialize(context: Context) {
        val appContext = context.applicationContext
        if (applicationContext === appContext) return
        constrainedMemoryDevice = runCatching { CoverUtils.isConstrainedMemoryDevice(appContext) }.getOrDefault(false)
        applicationContext = appContext
    }

    private fun now() = System.nanoTime() / 1_000_000

    private data class CompactArtIndex(
        val files: List<String>,
        val expiresAt: Long,
    )

    private val notFoundCache = LinkedHashMap<String, Long>(64, 0.75f, true)
    private val systemBoxartsCache = LinkedHashMap<String, CompactArtIndex>(4, 0.75f, true)
    private val systemFetchLocks = Array(32) { Any() }

    private fun maxCachedSystemIndices(): Int = if (constrainedMemoryDevice) 1 else 2

    fun clearCaches() {
        synchronized(systemBoxartsCache) {
            systemBoxartsCache.clear()
        }
        synchronized(notFoundCache) {
            notFoundCache.clear()
        }
        ThrottleFailedThumbnailsInterceptor.clear()
    }

    private val NON_ALNUM_RUN = Regex("[^a-z0-9]+")
    private val NON_ALNUM_CHAR = Regex("[^a-z0-9]")
    private val DIACRITICS = Regex("\\p{M}+")
    private val PARENS_OR_BRACKETS = Regex("\\s*[(\\[][^)\\]]*[)\\]]")
    private val DISC_SUFFIX = Regex("\\s+(?:CD|Disc|Disk)\\s*\\d+.*$", RegexOption.IGNORE_CASE)
    private val VERSION_SUFFIX = Regex("\\s+v\\d+(?:\\.\\d+)*$", RegexOption.IGNORE_CASE)
    private val LEADING_ARTICLE = Regex("^(The|A|An)\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val TRAILING_ARTICLE = Regex("^(.+),\\s*(The|A|An)$", RegexOption.IGNORE_CASE)
    private val THUMB_REPLACE = Regex("[&*/:`<>?\\\\|]")
    private val FALLBACK_REGIONS = listOf("USA", "World", "Europe")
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
    private val NORMALIZED_VALUES = TOKEN_NORMALIZATIONS.values.toSet()
    private val PENALTY_TAGS =
        listOf("(Beta", "(Proto", "(Demo", "(Sample", "(Aftermarket", "(Unl)", "(Pirate", "(Virtual Console", "(Switch Online")

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val originalUrl = request.url.toString()
        val gameFileName = request.header(HEADER_GAME_FILENAME)?.let(::decodeComponent).orEmpty()
        val suppliedSystem = request.header(HEADER_GAME_SYSTEM).orEmpty()
        val scope = request.header(HEADER_MEDIA_SCOPE).orEmpty()
        val isGridScope = scope == SCOPE_GRID
        val kind = request.header(HEADER_MEDIA_KIND) ?: when {
            originalUrl.contains("/Named_Snaps/") -> "snap"
            originalUrl.contains("/Named_Titles/") -> "title"
            else -> "cover"
        }
        val clean =
            request.newBuilder()
                .removeHeader(HEADER_GAME_FILENAME)
                .removeHeader(HEADER_GAME_SYSTEM)
                .removeHeader(HEADER_MEDIA_KIND)
                .removeHeader(HEADER_MEDIA_SCOPE)
                .build()
        val initial =
            try {
                chain.proceed(clean)
            } catch (failure: IOException) {
                if (chain.call().isCanceled() || request.url.host != "thumbnails.libretro.com") throw failure
                Response.Builder().request(clean).protocol(Protocol.HTTP_1_1).code(502)
                    .message("Image source unavailable").body(ByteArray(0).toResponseBody()).build()
            }
        val imageType = initial.header("Content-Type")?.substringBefore(';')
        if (request.url.host != "thumbnails.libretro.com" ||
            (initial.isSuccessful && (imageType == null || imageType.startsWith("image/") || imageType == "application/octet-stream"))
        ) {
            return initial
        }
        val key = "$originalUrl|$gameFileName|$suppliedSystem|$kind|$scope"
        val cachedExpiry = synchronized(notFoundCache) { notFoundCache[key] ?: 0L }
        if (cachedExpiry > now()) return initial
        val initialCode = initial.code
        initial.close()
        if (chain.call().isCanceled()) throw IOException("Image request cancelled")

        mirrorUrl(originalUrl)?.let { tryProceed(chain, clean, it)?.let { response -> return response } }
        val fileTitle = GameMediaIdentity.cleanTitle(gameFileName)
        val urlTitle = extractCleanTitle(originalUrl)

        // Resolve exact title/region variants within the same media type, never a different sequel.
        // On constrained devices (32-bit/TV), avoid downloading extra multi-MB GitHub trees for snap/title views.
        val allowIndexFetch = kind == "cover" || !constrainedMemoryDevice
        if (allowIndexFetch) {
            tryLibretroIndexFallback(chain, clean, originalUrl, fileTitle, urlTitle)?.let { return it }
        }
        if (gameFileName.isNotBlank()) {
            tryFilenameFallback(chain, clean, originalUrl, gameFileName)?.let { return it }
        }
        if (kind == "cover") {
            // Title screens and gameplay remain legitimate cover fallbacks, with the same mirror.
            for (type in listOf("Named_Titles", "Named_Snaps")) {
                if (chain.call().isCanceled()) throw IOException("Image request cancelled")
                val url = originalUrl.replace("/Named_Boxarts/", "/$type/")
                tryProceed(chain, clean, url)?.let { return it }
                mirrorUrl(url)?.let { tryProceed(chain, clean, it)?.let { response -> return response } }
            }
            val system = suppliedSystem.ifBlank { systemFromUrl(originalUrl) }
            val query = fileTitle.takeIf { GameMediaIdentity.matchesTitle(urlTitle, it) } ?: urlTitle
            val context = applicationContext
            // Scrolling grid thumbnails only reuse already-cached enrichment to avoid mass scraping storms;
            // focused hero/detail requests run optional network enrichment when needed.
            val cover =
                when {
                    isGridScope && context != null ->
                        GamePresentationRepository.cachedFallbackCover(context, system, query, gameFileName)
                    isGridScope -> null
                    context != null ->
                        GamePresentationRepository.fallbackCover(context, system, query, gameFileName) { chain.call().isCanceled() }
                    else ->
                        SharedWikipediaMetadata.lookupBlocking(query, system)?.imageUrl
                }
            if (cover != null && cover != originalUrl) {
                tryProceed(chain, clean, cover)?.let { return it }
            }
        }
        if (chain.call().isCanceled()) throw IOException("Image request cancelled")
        val ttl = if (initialCode == 404 || initialCode == 410) NOT_FOUND_TTL_MS else TRANSIENT_ERROR_TTL_MS
        synchronized(notFoundCache) {
            notFoundCache[key] = now() + ttl
            while (notFoundCache.size > MAX_NOT_FOUND_ENTRIES) {
                notFoundCache.remove(notFoundCache.keys.first())
            }
        }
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
        val name = decodeComponent(url.substringAfter("thumbnails.libretro.com/").substringBefore('/'))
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
                .map { "$basePrefix${encodePathSegment(it)}.png" }
                .filter { it != originalUrl }
                .take(MAX_FILENAME_FALLBACKS)

        for (candidateUrl in candidateUrls) {
            if (chain.call().isCanceled()) return null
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

        val systemName = decodeComponent(systemSegment)
        val repoName = systemName.replace(' ', '_')
        val type = originalUrl.substringAfter("/$systemSegment/").substringBefore('/')
        val files = getOrFetchSystemBoxarts(chain, repoName, type)
        if (files.isEmpty()) return null

        val queries = listOf(fileCleanTitle, urlCleanTitle).filter { it.isNotBlank() }.distinct()
        val bestFile = findBestMatchingFilename(files, queries) { chain.call().isCanceled() } ?: return null

        val basePrefix = originalUrl.substringBeforeLast('/') + "/"
        val matchedUrl = "$basePrefix${encodePathSegment(bestFile)}"
        if (matchedUrl == originalUrl) return null

        return tryProceed(chain, template, matchedUrl)
    }

    internal fun findBestMatchingFilename(
        files: List<String>,
        queries: List<String>,
        isCanceled: () -> Boolean = { false },
    ): String? {
        var bestFile: String? = null
        var bestScore = Int.MIN_VALUE

        for (query in queries) {
            val queryTokens = tokenizeForMatch(query)
            if (queryTokens.isEmpty()) continue
            val queryNumeric = queryTokens.filter { it.all(Char::isDigit) }.toSet()
            val queryCollapsed = collapseAlphaNum(query)
            val anchor = selectPrefilterAnchor(query)

            for (index in files.indices) {
                if ((index and 255) == 0 && isCanceled()) return null
                val fileName = files[index]
                if (anchor != null && !fileName.contains(anchor, ignoreCase = true) && !hasNonAscii(fileName)) {
                    continue
                }
                val stem = fileName.removeSuffix(".png")
                val cleaned = cleanTitle(stem)
                if (!GameMediaIdentity.matchesTitle(query, cleaned)) continue

                val candTokens = tokenizeForMatch(cleaned)
                if (candTokens.isEmpty()) continue
                val matchedCount = queryTokens.count { it in candTokens }
                if (matchedCount == 0) continue

                val candNumeric = candTokens.filter { it.all(Char::isDigit) }.toSet()
                if (queryNumeric != candNumeric) continue

                val extraTokens = (candTokens - queryTokens).size
                val missingTokens = queryTokens.size - matchedCount
                val exactBonus = if (queryCollapsed.isNotEmpty() && queryCollapsed == collapseAlphaNum(cleaned)) 200 else 0

                val score =
                    (matchedCount * 100) / queryTokens.size -
                        (extraTokens * 15) -
                        (missingTokens * 25) +
                        exactBonus +
                        computeRegionBonus(stem) -
                        computePenalty(stem)

                if (score > bestScore) {
                    bestScore = score
                    bestFile = fileName
                }
            }
        }

        return if (bestFile != null && bestScore >= 70) bestFile else null
    }

    private fun selectPrefilterAnchor(query: String): String? {
        return query
            .lowercase(Locale.ROOT)
            .split(NON_ALNUM_RUN)
            .asSequence()
            .filter { token ->
                token.length >= 3 &&
                    token !in STOP_WORDS &&
                    token !in TOKEN_NORMALIZATIONS &&
                    token !in NORMALIZED_VALUES &&
                    !hasNonAscii(token)
            }
            .maxByOrNull { it.length }
    }

    private fun hasNonAscii(value: String): Boolean {
        for (i in value.indices) {
            if (value[i].code > 127) return true
        }
        return false
    }

    private fun computeRegionBonus(stem: String): Int =
        when {
            stem.contains("(USA", ignoreCase = true) -> 30
            stem.contains("(World", ignoreCase = true) -> 28
            stem.contains("(Europe", ignoreCase = true) -> 25
            stem.contains("(Brazil", ignoreCase = true) -> 22
            stem.contains("(Japan", ignoreCase = true) -> 5
            else -> 0
        }

    private fun computePenalty(stem: String): Int {
        var penalty = 0
        for (tag in PENALTY_TAGS) {
            if (stem.contains(tag, ignoreCase = true)) {
                penalty += 40
            }
        }
        return penalty
    }

    private fun getOrFetchSystemBoxarts(
        chain: Interceptor.Chain,
        repoName: String,
        type: String,
    ): List<String> {
        val key = "$repoName/$type"
        synchronized(systemBoxartsCache) {
            systemBoxartsCache[key]?.takeIf { it.expiresAt > now() }?.let { return it.files }
        }

        val lock = systemFetchLocks[(key.hashCode() and Int.MAX_VALUE) % systemFetchLocks.size]
        synchronized(lock) {
            synchronized(systemBoxartsCache) {
                systemBoxartsCache[key]?.takeIf { it.expiresAt > now() }?.let { return it.files }
            }
            if (chain.call().isCanceled()) return emptyList()

            // A compact snapshot ships names only (no artwork), so name/region matching
            // remains available when GitHub's anonymous API quota is exhausted.
            val fetched = bundledSystemArtwork(repoName, type).ifEmpty {
                fetchSystemBoxartsFromGitHub(chain, repoName, type)
            }
            if (chain.call().isCanceled()) return emptyList()
            val ttl = if (fetched.isEmpty()) 30_000L else TimeUnit.HOURS.toMillis(6)
            synchronized(systemBoxartsCache) {
                systemBoxartsCache[key] = CompactArtIndex(fetched, now() + ttl)
                val cap = maxCachedSystemIndices()
                while (systemBoxartsCache.size > cap) {
                    systemBoxartsCache.remove(systemBoxartsCache.keys.first())
                }
            }
            return fetched
        }
    }

    private fun bundledSystemArtwork(repoName: String, type: String): List<String> {
        if (!Regex("[A-Za-z0-9_().-]+").matches(repoName) || type !in setOf("Named_Boxarts", "Named_Snaps", "Named_Titles")) return emptyList()
        val context = applicationContext ?: return emptyList()
        return runCatching {
            context.assets.open("game-media-index/$repoName/$type.idx").use { source ->
                GZIPInputStream(source).use { readBundledArtworkIndex(it) }
            }
        }.getOrDefault(emptyList())
    }

    internal fun readBundledArtworkIndex(input: InputStream): List<String> {
        val files = ArrayList<String>()
        var chars = 0
        input.bufferedReader(Charsets.UTF_8).use { reader ->
            while (true) {
                val line = reader.readLine() ?: break
                chars += line.length + 1
                if (chars > MAX_BOXARTS_TREE_BYTES || files.size >= 30_000) return emptyList()
                if (line.endsWith(".png", ignoreCase = true) && !line.contains('/') && !line.contains('\\') && line.length <= 1024) files.add(line)
            }
        }
        return files
    }

    private fun fetchSystemBoxartsFromGitHub(
        chain: Interceptor.Chain,
        repoName: String,
        type: String,
    ): List<String> {
        return try {
            val rootUrl = "https://api.github.com/repos/libretro-thumbnails/$repoName/git/trees/master"
            val rootJson = fetchJson(chain, rootUrl, MAX_ROOT_TREE_BYTES) ?: return emptyList()
            val rootTree = rootJson.optJSONArray("tree") ?: return emptyList()

            var boxartsSha: String? = null
            for (i in 0 until rootTree.length()) {
                val entry = rootTree.optJSONObject(i) ?: continue
                if (entry.optString("path") == type) {
                    boxartsSha = entry.optString("sha")
                    break
                }
            }
            if (boxartsSha.isNullOrBlank() || chain.call().isCanceled()) return emptyList()

            val boxartsUrl = "https://api.github.com/repos/libretro-thumbnails/$repoName/git/trees/$boxartsSha"
            val req =
                Request.Builder()
                    .url(boxartsUrl)
                    .header("User-Agent", "LemuroidCustom/1.0")
                    .header("Accept", "application/vnd.github+json")
                    .build()
            chain.proceed(req).use { res ->
                if (!res.isSuccessful) return emptyList()
                val body = res.body ?: return emptyList()
                if (body.contentLength() > MAX_BOXARTS_TREE_BYTES) return emptyList()
                body.byteStream().use { stream ->
                    extractPngPathsFromTreeStream(
                        input = stream,
                        maxChars = MAX_BOXARTS_TREE_BYTES,
                        isCanceled = { chain.call().isCanceled() },
                    )
                }
            }
        } catch (e: Exception) {
            Timber.d(e, "Failed to fetch libretro-thumbnails index for $repoName")
            emptyList()
        }
    }

    /**
     * Streams `"path": "*.png"` strings directly out of a GitHub Trees API JSON payload without
     * constructing a multi-megabyte `JSONObject` / `JSONArray` AST on the heap.
     */
    internal fun extractPngPathsFromTreeStream(
        input: InputStream,
        maxChars: Int = MAX_BOXARTS_TREE_BYTES,
        isCanceled: () -> Boolean = { false },
    ): List<String> {
        val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8), 8192)
        val result = ArrayList<String>(256)
        val stringBuf = StringBuilder(96)
        var readChars = 0
        var stringsSeen = 0

        fun nextChar(): Int {
            if (readChars >= maxChars) return -2
            val c = reader.read()
            if (c >= 0) readChars++
            return c
        }

        fun readJsonString(): String? {
            stringBuf.setLength(0)
            while (true) {
                val ch = nextChar()
                if (ch < 0) return null
                when (ch) {
                    '"'.code -> return stringBuf.toString()
                    '\\'.code -> {
                        val esc = nextChar()
                        if (esc < 0) return null
                        when (esc) {
                            '"'.code -> stringBuf.append('"')
                            '\\'.code -> stringBuf.append('\\')
                            '/'.code -> stringBuf.append('/')
                            'b'.code -> stringBuf.append('\b')
                            'f'.code -> stringBuf.append('\u000C')
                            'n'.code -> stringBuf.append('\n')
                            'r'.code -> stringBuf.append('\r')
                            't'.code -> stringBuf.append('\t')
                            'u'.code -> {
                                var codePoint = 0
                                for (k in 0 until 4) {
                                    val hex = nextChar()
                                    if (hex < 0) return null
                                    val digit = Character.digit(hex.toChar(), 16)
                                    if (digit < 0) return null
                                    codePoint = (codePoint shl 4) or digit
                                }
                                stringBuf.append(codePoint.toChar())
                            }
                            else -> stringBuf.append(esc.toChar())
                        }
                    }
                    else -> stringBuf.append(ch.toChar())
                }
            }
        }

        while (true) {
            val ch = nextChar()
            if (ch == -2) return emptyList()
            if (ch < 0) break
            if (ch == '"'.code) {
                stringsSeen++
                if ((stringsSeen and 127) == 0 && isCanceled()) return emptyList()
                val key = readJsonString() ?: return emptyList()
                if (key == "path") {
                    var sep = nextChar()
                    while (sep == ' '.code || sep == '\t'.code || sep == '\n'.code || sep == '\r'.code) {
                        sep = nextChar()
                    }
                    if (sep == ':'.code) {
                        var valStart = nextChar()
                        while (valStart == ' '.code || valStart == '\t'.code || valStart == '\n'.code || valStart == '\r'.code) {
                            valStart = nextChar()
                        }
                        if (valStart == '"'.code) {
                            val pathValue = readJsonString() ?: return emptyList()
                            if (pathValue.endsWith(".png", ignoreCase = true) && !pathValue.contains('/')) {
                                result.add(pathValue)
                            }
                        }
                    }
                }
            }
        }
        return result
    }

    private fun fetchJson(
        chain: Interceptor.Chain,
        url: String,
        maxBytes: Int,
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
            if (body.contentLength() > maxBytes) return null
            val source = body.source()
            source.request(maxBytes.toLong() + 1L)
            if (source.buffer.size > maxBytes.toLong()) return null
            val text = source.buffer.readUtf8()
            JSONObject(text)
        }
    }

    private fun foldAsciiLower(title: String): String {
        val normalized = if (hasNonAscii(title)) Normalizer.normalize(title, Normalizer.Form.NFD).replace(DIACRITICS, "") else title
        return normalized.lowercase(Locale.ROOT)
    }

    private fun tokenizeForMatch(title: String): Set<String> {
        return foldAsciiLower(title)
            .split(NON_ALNUM_RUN)
            .map { TOKEN_NORMALIZATIONS[it] ?: it }
            .filter {
                (it.length >= 2 || (it.isNotEmpty() && it.all(Char::isDigit))) &&
                    it !in STOP_WORDS
            }
            .toSet()
    }

    private fun collapseAlphaNum(title: String): String {
        return foldAsciiLower(title).replace(NON_ALNUM_CHAR, "")
    }

    private fun sanitizeThumbName(name: String): String {
        return name.replace(THUMB_REPLACE, "_")
    }

    private fun decodeComponent(raw: String): String {
        return runCatching { URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8") }.getOrElse { raw }
    }

    private fun encodePathSegment(raw: String): String {
        return URLEncoder.encode(raw, "UTF-8")
            .replace("+", "%20")
            .replace("%28", "(")
            .replace("%29", ")")
    }

    private fun extractCleanTitle(libretroUrl: String): String {
        val fileName = decodeComponent(libretroUrl.substringAfterLast('/'))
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
