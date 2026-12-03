package com.swordfish.lemuroid.app.shared.hub

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Xml
import androidx.documentfile.provider.DocumentFile
import com.swordfish.lemuroid.app.shared.network.SharedHttpClient
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.File
import java.io.StringReader
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.Normalizer
import java.util.concurrent.TimeUnit
import java.util.zip.CRC32

/**
 * High-performance HTTP and Metadata Bridge for Locadora, designed for Android TV (2 GB RAM, 32-bit armeabi-v7a).
 *
 * Capabilities:
 * - OkHttp3 with strict timeouts and bounded memory buffers.
 * - HTTP cache capped at 15 MB in cacheDir/locadora_http_cache with LRU eviction and ETag support.
 * - WebDAV PROPFIND directory listing with XmlPullParser.
 * - EmulationStation / Batocera gamelist.xml parser.
 * - Streaming SAF single-pass file hasher (CRC32, MD5, SHA-1) with 64 MB cap.
 * - Enriched game metadata pipeline: Hasheous (hash lookup), ScreenScraper, Wikipedia (PT -> EN with token verification), SteamGridDB.
 */
class LocadoraHttpBridge(
    private val context: Context,
    private val repoStore: LocadoraRepoStore,
) {
    private val callTag = Any()

    private val client: OkHttpClient =
        SharedHttpClient.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

    private val cacheDir: File =
        File(context.cacheDir, "locadora_http_cache").apply {
            if (!exists()) mkdirs()
        }

    private fun newTaggedCall(request: Request): Call =
        client.newCall(request.newBuilder().tag(callTag).build())

    fun shutdown() {
        runCatching {
            for (call in client.dispatcher.queuedCalls()) {
                if (call.request().tag() === callTag) call.cancel()
            }
            for (call in client.dispatcher.runningCalls()) {
                if (call.request().tag() === callTag) call.cancel()
            }
        }
    }

    // -------------------------------------------------------------------------
    // 1. HTTP Request with Cache, ETag & LRU pruning
    // -------------------------------------------------------------------------

    fun httpRequest(
        urlStr: String,
        method: String = "GET",
        headers: JSONObject? = null,
        sourceId: String? = null,
        cacheTtlSec: Int = DEFAULT_CACHE_TTL_SEC,
        maxBytes: Long = DEFAULT_MAX_BYTES,
    ): JSONObject {
        val cleanMethod = method.trim().uppercase()
        if (cleanMethod != "GET" && cleanMethod != "HEAD") {
            return JSONObject()
                .put("ok", false)
                .put("status", 0)
                .put("body", "")
                .put("fromCache", false)
                .put("contentType", "")
                .put("error", "Método HTTP '$cleanMethod' não permitido. Suportados: GET, HEAD.")
        }

        if (urlStr.toHttpUrlOrNull() == null) {
            return JSONObject()
                .put("ok", false)
                .put("status", 0)
                .put("body", "")
                .put("fromCache", false)
                .put("contentType", "")
                .put("error", "URL HTTP/HTTPS inválida.")
        }

        val payloadLimit = maxBytes.coerceIn(0L, DEFAULT_MAX_BYTES)
        val authHeaders = repoStore.resolveAuthHeaders(sourceId)
        val requestHeaders = sortedMapOf<String, String>()
        headers?.let { h ->
            h.keys().forEach { key -> requestHeaders[key.lowercase(java.util.Locale.ROOT)] = h.optString(key, "") }
        }
        authHeaders.forEach { (key, value) -> requestHeaders[key.lowercase(java.util.Locale.ROOT)] = value }
        // Isolate authenticated catalogs and header-dependent representations without persisting secrets.
        val cacheKey = sha256Hex(JSONObject().put("url", urlStr).put("headers", JSONObject(requestHeaders)).toString())
        val useCache = cacheTtlSec > 0 && cleanMethod == "GET"
        val bodyFile = File(cacheDir, "$cacheKey.body")
        val metaFile = File(cacheDir, "$cacheKey.meta")
        val now = System.currentTimeMillis()

        // Check valid cache entry
        if (useCache && bodyFile.exists() && metaFile.exists()) {
            val meta = readCacheMeta(metaFile)
            if (meta != null && now < meta.expiresAt) {
                val cachedBody = runCatching {
                    bodyFile.inputStream().use { String(it.readBoundedBytes(payloadLimit), Charsets.UTF_8) }
                }.getOrNull()
                if (cachedBody != null) {
                    return JSONObject()
                        .put("ok", true)
                        .put("status", meta.status)
                        .put("body", cachedBody)
                        .put("fromCache", true)
                        .put("contentType", meta.contentType)
                }
            }
        }

        val reqBuilder = Request.Builder().url(urlStr)
        reqBuilder.header("User-Agent", USER_AGENT)

        // Inject custom headers if provided
        headers?.let { h ->
            val keys = h.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                reqBuilder.header(k, h.optString(k, ""))
            }
        }

        // Inject source authentication
        authHeaders.forEach { (k, v) -> reqBuilder.header(k, v) }

        // If cached expired but has ETag / Last-Modified, use conditional request
        val existingMeta = if (useCache && bodyFile.exists() && metaFile.exists()) readCacheMeta(metaFile) else null
        if (existingMeta != null) {
            if (existingMeta.etag.isNotBlank()) {
                reqBuilder.header("If-None-Match", existingMeta.etag)
            }
            if (existingMeta.lastModified.isNotBlank()) {
                reqBuilder.header("If-Modified-Since", existingMeta.lastModified)
            }
        }

        if (cleanMethod == "HEAD") {
            reqBuilder.head()
        } else {
            reqBuilder.get()
        }

        return try {
            val response = newTaggedCall(reqBuilder.build()).execute()
            response.use { res ->
                val code = res.code
                val contentType = res.header("Content-Type").orEmpty()
                val etag = res.header("ETag").orEmpty()
                val lastModified = res.header("Last-Modified").orEmpty()

                if (code == 304 && bodyFile.exists() && existingMeta != null) {
                    // Not Modified - refresh TTL and serve cached body
                    val newExpiresAt = now + (cacheTtlSec * 1000L)
                    writeCacheMeta(metaFile, existingMeta.copy(expiresAt = newExpiresAt))
                    val cachedBody = bodyFile.inputStream().use { String(it.readBoundedBytes(payloadLimit), Charsets.UTF_8) }
                    return JSONObject()
                        .put("ok", true)
                        .put("status", 200)
                        .put("body", cachedBody)
                        .put("fromCache", true)
                        .put("contentType", existingMeta.contentType)
                }

                if (!res.isSuccessful) {
                    val errBody = runCatching { res.body?.readBoundedText(payloadLimit).orEmpty() }.getOrDefault("")
                    return JSONObject()
                        .put("ok", false)
                        .put("status", code)
                        .put("body", errBody)
                        .put("fromCache", false)
                        .put("contentType", contentType)
                        .put("error", "HTTP $code")
                }

                val contentLength = res.body?.contentLength() ?: -1L
                if (cleanMethod != "HEAD" && contentLength > payloadLimit) {
                    return JSONObject()
                        .put("ok", false)
                        .put("status", code)
                        .put("body", "")
                        .put("fromCache", false)
                        .put("contentType", contentType)
                        .put("error", "Resposta excedeu o tamanho máximo ($contentLength > $payloadLimit bytes).")
                }

                val bodyBytes = res.body?.byteStream()?.use { it.readBoundedBytes(payloadLimit) } ?: ByteArray(0)
                val bodyStr = String(bodyBytes, Charsets.UTF_8)

                if (useCache) {
                    runCatching {
                        bodyFile.writeBytes(bodyBytes)
                        writeCacheMeta(
                            metaFile,
                            CacheMeta(
                                status = code,
                                contentType = contentType,
                                etag = etag,
                                lastModified = lastModified,
                                expiresAt = now + (cacheTtlSec * 1000L),
                                cachedAt = now,
                            ),
                        )
                        pruneCacheIfNeeded()
                    }
                }

                JSONObject()
                    .put("ok", true)
                    .put("status", code)
                    .put("body", bodyStr)
                    .put("fromCache", false)
                    .put("contentType", contentType)
            }
        } catch (e: Exception) {
            JSONObject()
                .put("ok", false)
                .put("status", 0)
                .put("body", "")
                .put("fromCache", false)
                .put("contentType", "")
                .put("error", e.message ?: "Erro de rede")
        }
    }

    private fun ResponseBody.readBoundedText(limit: Long = DEFAULT_MAX_BYTES): String =
        byteStream().use { String(it.readBoundedBytes(limit), contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8) }

    fun clearHttpCache(): JSONObject {
        var cleared = 0L
        runCatching {
            cacheDir.listFiles()?.forEach { f ->
                cleared += f.length()
                f.delete()
            }
        }
        return JSONObject().put("ok", true).put("clearedBytes", cleared)
    }

    private fun pruneCacheIfNeeded() {
        val files = cacheDir.listFiles() ?: return
        var totalBytes = files.sumOf { it.length() }
        if (totalBytes <= MAX_CACHE_BYTES) return

        val sorted = files.sortedBy { it.lastModified() }
        for (f in sorted) {
            if (totalBytes <= TARGET_CACHE_BYTES) break
            val len = f.length()
            if (f.delete()) {
                totalBytes -= len
            }
        }
    }

    private data class CacheMeta(
        val status: Int,
        val contentType: String,
        val etag: String,
        val lastModified: String,
        val expiresAt: Long,
        val cachedAt: Long,
    )

    private fun writeCacheMeta(file: File, meta: CacheMeta) {
        val json = JSONObject()
            .put("status", meta.status)
            .put("contentType", meta.contentType)
            .put("etag", meta.etag)
            .put("lastModified", meta.lastModified)
            .put("expiresAt", meta.expiresAt)
            .put("cachedAt", meta.cachedAt)
        file.writeText(json.toString(), Charsets.UTF_8)
    }

    private fun readCacheMeta(file: File): CacheMeta? =
        runCatching {
            val json = JSONObject(file.readText(Charsets.UTF_8))
            CacheMeta(
                status = json.optInt("status", 200),
                contentType = json.optString("contentType", ""),
                etag = json.optString("etag", ""),
                lastModified = json.optString("lastModified", ""),
                expiresAt = json.optLong("expiresAt", 0L),
                cachedAt = json.optLong("cachedAt", 0L),
            )
        }.getOrNull()

    // -------------------------------------------------------------------------
    // 2. WebDAV PROPFIND directory listing
    // -------------------------------------------------------------------------

    fun fetchWebDavDir(sourceId: String?, path: String?): JSONObject {
        val source = if (!sourceId.isNullOrBlank()) repoStore.getCustomSource(sourceId) else null
        val baseUrl = source?.baseUrl ?: return JSONObject().put("ok", false).put("error", "Fonte WebDAV não encontrada.")

        val targetUrl = buildCleanUrl(baseUrl, path)
        val bodyXml =
            """<?xml version="1.0" encoding="utf-8" ?><D:propfind xmlns:D="DAV:"><D:prop><D:resourcetype/><D:getcontentlength/><D:getlastmodified/><D:displayname/></D:prop></D:propfind>"""
        val mediaType = "application/xml; charset=utf-8".toMediaType()

        val reqBuilder = Request.Builder()
            .url(targetUrl)
            .method("PROPFIND", bodyXml.toRequestBody(mediaType))
            .header("User-Agent", USER_AGENT)
            .header("Depth", "1")

        repoStore.resolveAuthHeaders(sourceId).forEach { (k, v) -> reqBuilder.header(k, v) }

        return try {
            val response = newTaggedCall(reqBuilder.build()).execute()
            response.use { res ->
                val code = res.code
                if (code !in 200..299 && code != 207) {
                    return JSONObject()
                        .put("ok", false)
                        .put("error", "Erro WebDAV PROPFIND HTTP $code")
                }
                val xmlStr = res.body?.readBoundedText().orEmpty()
                val entries = parseWebDavXml(xmlStr, targetUrl)
                JSONObject().put("ok", true).put("entries", entries)
            }
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("error", e.message ?: "Erro WebDAV")
        }
    }

    private fun parseWebDavXml(xmlContent: String, requestUrl: String): JSONArray {
        val arr = JSONArray()
        if (xmlContent.isBlank()) return arr

        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xmlContent))

        var eventType = parser.eventType
        var inResponse = false
        var currentHref = ""
        var currentDisplayName = ""
        var currentSize = 0L
        var isDir = false

        val reqParsed = requestUrl.toHttpUrlOrNull()
        val reqPath = reqParsed?.encodedPath?.trimEnd('/') ?: ""

        while (eventType != XmlPullParser.END_DOCUMENT) {
            val tagLocal = parser.name?.substringAfterLast(':').orEmpty().lowercase()
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (tagLocal) {
                        "response" -> {
                            inResponse = true
                            currentHref = ""
                            currentDisplayName = ""
                            currentSize = 0L
                            isDir = false
                        }
                        "href" -> {
                            if (inResponse) currentHref = parser.nextText().trim()
                        }
                        "displayname" -> {
                            if (inResponse) currentDisplayName = parser.nextText().trim()
                        }
                        "getcontentlength" -> {
                            if (inResponse) currentSize = parser.nextText().trim().toLongOrNull() ?: 0L
                        }
                        "collection" -> {
                            if (inResponse) isDir = true
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (tagLocal == "response" && inResponse) {
                        inResponse = false
                        if (currentHref.isNotBlank()) {
                            val decodedHref = runCatching { Uri.decode(currentHref) }.getOrDefault(currentHref)
                            if (currentHref.endsWith("/")) isDir = true

                            val itemHrefParsed = currentHref.toHttpUrlOrNull()
                            val itemPath = itemHrefParsed?.encodedPath?.trimEnd('/') ?: currentHref.trimEnd('/')

                            // Skip the self/parent directory entry
                            if (itemPath != reqPath && itemPath.isNotEmpty()) {
                                val name = when {
                                    currentDisplayName.isNotBlank() -> currentDisplayName
                                    else -> decodedHref.trimEnd('/').substringAfterLast('/')
                                }
                                if (name.isNotBlank()) {
                                    val fullUrl = resolveAbsoluteUrl(requestUrl, currentHref)
                                    val item = JSONObject()
                                        .put("name", name)
                                        .put("href", currentHref)
                                        .put("url", fullUrl)
                                        .put("isDir", isDir)
                                        .put("size", currentSize)
                                    arr.put(item)
                                }
                            }
                        }
                    }
                }
            }
            eventType = parser.next()
        }
        return arr
    }

    // -------------------------------------------------------------------------
    // 3. Gamelist.xml Parser (EmulationStation / Batocera / Recalbox)
    // -------------------------------------------------------------------------

    fun fetchGamelistXml(urlStr: String, sourceId: String? = null): JSONObject {
        if (urlStr.isBlank()) {
            return JSONObject().put("ok", false).put("error", "URL vazia.")
        }
        val reqBuilder = Request.Builder().url(urlStr).header("User-Agent", USER_AGENT)
        repoStore.resolveAuthHeaders(sourceId).forEach { (k, v) -> reqBuilder.header(k, v) }

        return try {
            val response = newTaggedCall(reqBuilder.build()).execute()
            response.use { res ->
                if (!res.isSuccessful) {
                    return JSONObject()
                        .put("ok", false)
                        .put("error", "HTTP ${res.code} ao obter gamelist.xml")
                }
                val xmlStr = res.body?.readBoundedText().orEmpty()
                val games = parseGamelistXml(xmlStr)
                JSONObject().put("ok", true).put("games", games)
            }
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("error", e.message ?: "Erro ao parsear gamelist.xml")
        }
    }

    private fun parseGamelistXml(xmlContent: String): JSONArray {
        val arr = JSONArray()
        if (xmlContent.isBlank()) return arr

        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xmlContent))

        var eventType = parser.eventType
        var inGame = false
        var gameObj = JSONObject()

        while (eventType != XmlPullParser.END_DOCUMENT) {
            val tag = parser.name?.lowercase().orEmpty()
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    if (tag == "game") {
                        inGame = true
                        gameObj = JSONObject()
                    } else if (inGame) {
                        when (tag) {
                            "path", "name", "desc", "image", "rating", "genre", "releasedate", "developer", "publisher" -> {
                                val text = parser.nextText().trim()
                                gameObj.put(tag, text)
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (tag == "game" && inGame) {
                        inGame = false
                        if (gameObj.has("name") || gameObj.has("path")) {
                            arr.put(gameObj)
                        }
                    }
                }
            }
            eventType = parser.next()
        }
        return arr
    }

    // -------------------------------------------------------------------------
    // 4. Single-pass SAF File Hasher (CRC32, MD5, SHA-1) with 64 MB TV Safeguard
    // -------------------------------------------------------------------------

    fun hashLocalFile(docUriStr: String?, treeUriStr: String?, filename: String?): JSONObject {
        val targetUri: Uri? = when {
            !docUriStr.isNullOrBlank() -> runCatching { Uri.parse(docUriStr) }.getOrNull()
            !treeUriStr.isNullOrBlank() && !filename.isNullOrBlank() -> {
                runCatching {
                    DocumentFile.fromTreeUri(context, Uri.parse(treeUriStr))?.findFile(filename)?.uri
                }.getOrNull()
            }
            else -> null
        }

        if (targetUri == null) {
            return JSONObject().put("ok", false).put("error", "URI de arquivo local não especificada.")
        }

        // Check declared size via OpenableColumns or DocumentFile
        var declaredSize = -1L
        runCatching {
            context.contentResolver.query(targetUri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !cursor.isNull(idx)) {
                        declaredSize = cursor.getLong(idx)
                    }
                }
            }
        }
        if (declaredSize < 0L) {
            declaredSize = runCatching { DocumentFile.fromSingleUri(context, targetUri)?.length() ?: -1L }.getOrDefault(-1L)
        }

        if (declaredSize > MAX_HASHABLE_FILE_BYTES) {
            val mb = declaredSize / (1024 * 1024)
            return JSONObject()
                .put("ok", false)
                .put("error", "Arquivo muito grande para cálculo de hash na TV ($mb MB > 64 MB).")
        }

        val inStream = runCatching { context.contentResolver.openInputStream(targetUri) }.getOrNull()
            ?: return JSONObject().put("ok", false).put("error", "Não foi possível abrir o arquivo para leitura.")

        val crc = CRC32()
        val md5 = MessageDigest.getInstance("MD5")
        val sha1 = MessageDigest.getInstance("SHA-1")
        val buffer = ByteArray(32 * 1024)
        var totalRead = 0L

        return try {
            inStream.use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    totalRead += read
                    if (totalRead > MAX_HASHABLE_FILE_BYTES) {
                        return JSONObject()
                            .put("ok", false)
                            .put("error", "Arquivo ultrapassou o limite de 64 MB durante o cálculo.")
                    }
                    crc.update(buffer, 0, read)
                    md5.update(buffer, 0, read)
                    sha1.update(buffer, 0, read)
                }
            }

            val crcHex = String.format("%08x", crc.value)
            val md5Hex = md5.digest().joinToString("") { "%02x".format(it) }
            val sha1Hex = sha1.digest().joinToString("") { "%02x".format(it) }

            JSONObject()
                .put("ok", true)
                .put("size", totalRead)
                .put("crc32", crcHex)
                .put("md5", md5Hex)
                .put("sha1", sha1Hex)
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("error", e.message ?: "Erro ao calcular hash do arquivo.")
        }
    }

    // -------------------------------------------------------------------------
    // 5. Enriched Game Metadata (Hasheous, ScreenScraper, Wikipedia, SteamGridDB)
    // -------------------------------------------------------------------------

    fun fetchGameMetadata(
        consoleId: String?,
        title: String,
        rom: String?,
        file: String?,
        hash: JSONObject?,
    ): JSONObject {
        val cleanTitle = cleanGameTitle(title)
        val crc32 = hash?.optString("crc32", "")?.trim()?.takeIf { it.isNotBlank() }
        val md5 = hash?.optString("md5", "")?.trim()?.takeIf { it.isNotBlank() }
        val sha1 = hash?.optString("sha1", "")?.trim()?.takeIf { it.isNotBlank() }
        val romFilename = file?.trim()?.ifBlank { rom?.trim() } ?: ""

        var synopsis: String? = null
        var synopsisSource: String? = null
        var synopsisLang: String? = null
        var year: String? = null
        var genre: String? = null
        var developer: String? = null
        var publisher: String? = null
        var players: String? = null
        var rating: String? = null
        var heroUrl: String? = null
        var logoUrl: String? = null
        var hashMatch: JSONObject? = null

        // 1. Hasheous lookup (if enabled and hash is available)
        if (repoStore.isHasheousEnabled() && (crc32 != null || md5 != null || sha1 != null)) {
            runCatching {
                val reqBody = JSONObject()
                crc32?.let { reqBody.put("crc32", it) }
                md5?.let { reqBody.put("md5", it) }
                sha1?.let { reqBody.put("sha1", it) }

                val mediaType = "application/json; charset=utf-8".toMediaType()
                val req = Request.Builder()
                    .url("https://hasheous.org/api/v1/Lookup/ByHash")
                    .post(reqBody.toString().toRequestBody(mediaType))
                    .header("User-Agent", USER_AGENT)
                    .build()

                newTaggedCall(req).execute().use { res ->
                    if (res.isSuccessful) {
                        val bodyStr = res.body?.readBoundedText().orEmpty()
                        val resJson = runCatching { JSONObject(bodyStr) }.getOrNull()
                        if (resJson != null) {
                            val matchedTitle = resJson.optString("title", "").ifBlank {
                                resJson.optString("gameName", "")
                            }
                            val matchedSystem = resJson.optString("system", "").ifBlank {
                                resJson.optString("platform", "")
                            }
                            if (matchedTitle.isNotBlank()) {
                                hashMatch = JSONObject()
                                    .put("matched", true)
                                    .put("title", matchedTitle)
                                    .put("system", matchedSystem)
                                    .put("source", "hasheous")
                            }
                        }
                    }
                }
            }
        }

        // 2. ScreenScraper lookup (if enabled with credentials)
        val ssUser = repoStore.getScreenScraperUser()
        val ssPass = repoStore.getScreenScraperPassword()
        if (repoStore.isScreenScraperEnabled() && ssUser.isNotBlank() && ssPass.isNotBlank()) {
            runCatching {
                val urlBuilder = "https://www.screenscraper.fr/api2/jeuInfos.php".toHttpUrlOrNull()!!.newBuilder()
                    .addQueryParameter("ssid", ssUser)
                    .addQueryParameter("sspassword", ssPass)
                    .addQueryParameter("output", "json")
                    .addQueryParameter("softname", "VideoGameLocadora")

                if (crc32 != null) urlBuilder.addQueryParameter("crc", crc32)
                if (md5 != null) urlBuilder.addQueryParameter("md5", md5)
                if (sha1 != null) urlBuilder.addQueryParameter("sha1", sha1)
                if (romFilename.isNotBlank()) urlBuilder.addQueryParameter("romnom", romFilename)
                if (crc32 == null && md5 == null && sha1 == null && romFilename.isBlank()) {
                    urlBuilder.addQueryParameter("recherche", cleanTitle)
                }

                val req = Request.Builder().url(urlBuilder.build()).header("User-Agent", USER_AGENT).build()
                newTaggedCall(req).execute().use { res ->
                    if (res.isSuccessful) {
                        val bodyStr = res.body?.readBoundedText().orEmpty()
                        val resJson = runCatching { JSONObject(bodyStr) }.getOrNull()
                        val jeu = resJson?.optJSONObject("response")?.optJSONObject("jeu")
                        if (jeu != null) {
                            // Extract synopsis prioritizing pt/pt_BR -> en -> fr
                            val synopsesArr = jeu.optJSONArray("synopsis")
                            if (synopsesArr != null) {
                                var bestSyn: String? = null
                                var bestLang: String? = null
                                for (i in 0 until synopsesArr.length()) {
                                    val item = synopsesArr.optJSONObject(i) ?: continue
                                    val lang = item.optString("langue", "").lowercase()
                                    val text = item.optString("texte", "").trim()
                                    if (text.isNotBlank()) {
                                        if (lang == "pt" || lang == "pt_br" || lang == "br") {
                                            bestSyn = text
                                            bestLang = "pt"
                                            break
                                        } else if (lang == "en" && bestSyn == null) {
                                            bestSyn = text
                                            bestLang = "en"
                                        }
                                    }
                                }
                                if (bestSyn != null) {
                                    synopsis = bestSyn
                                    synopsisSource = "screenscraper"
                                    synopsisLang = bestLang
                                }
                            }

                            // Dates / Year
                            val datesArr = jeu.optJSONArray("dates")
                            if (datesArr != null && datesArr.length() > 0) {
                                val dText = datesArr.optJSONObject(0)?.optString("text", "") ?: ""
                                val m = Regex("\\b(19\\d\\d|20\\d\\d)\\b").find(dText)
                                if (m != null) year = m.value
                            }

                            // Developer & Publisher
                            val devText = jeu.optJSONObject("developpeur")?.optString("text", "")
                            if (!devText.isNullOrBlank()) developer = devText
                            val pubText = jeu.optJSONObject("editeur")?.optString("text", "")
                            if (!pubText.isNullOrBlank()) publisher = pubText

                            // Players & Rating
                            val playersText = jeu.optJSONObject("joueurs")?.optString("text", "")
                            if (!playersText.isNullOrBlank()) players = playersText
                            val noteText = jeu.optJSONObject("note")?.optString("text", "")
                            if (!noteText.isNullOrBlank()) rating = noteText
                        }
                    }
                }
            }
        }

        // 3. Wikipedia lookup (if enabled and synopsis is still missing)
        if (repoStore.isWikipediaEnabled() && synopsis.isNullOrBlank()) {
            val wikiResult = queryWikipediaStrict(cleanTitle)
            if (wikiResult != null) {
                synopsis = wikiResult.synopsis
                synopsisSource = "wikipedia"
                synopsisLang = wikiResult.lang
            }
        }

        // 4. SteamGridDB lookup for hero/logo (if enabled with API key)
        if (repoStore.isSteamGridDbEnabled() && repoStore.getSteamGridDbKey().isNotBlank()) {
            runCatching {
                val apiKey = repoStore.getSteamGridDbKey()
                val searchUrl = "https://www.steamgriddb.com/api/v2/search/autocomplete/${URLEncoder.encode(cleanTitle, "UTF-8")}"
                val searchReq = Request.Builder()
                    .url(searchUrl)
                    .header("Authorization", "Bearer $apiKey")
                    .header("User-Agent", USER_AGENT)
                    .build()

                newTaggedCall(searchReq).execute().use { res ->
                    if (res.isSuccessful) {
                        val searchJson = JSONObject(res.body?.readBoundedText().orEmpty())
                        val dataArr = searchJson.optJSONArray("data")
                        if (dataArr != null && dataArr.length() > 0) {
                            val gameId = dataArr.optJSONObject(0)?.optInt("id", 0) ?: 0
                            if (gameId > 0) {
                                // Fetch hero
                                val heroUrlReq = Request.Builder()
                                    .url("https://www.steamgriddb.com/api/v2/heroes/game/$gameId")
                                    .header("Authorization", "Bearer $apiKey")
                                    .header("User-Agent", USER_AGENT)
                                    .build()
                                newTaggedCall(heroUrlReq).execute().use { heroRes ->
                                    if (heroRes.isSuccessful) {
                                        val hJson = JSONObject(heroRes.body?.readBoundedText().orEmpty())
                                        heroUrl = hJson.optJSONArray("data")?.optJSONObject(0)?.optString("url", "")?.takeIf { it.isNotBlank() }
                                    }
                                }

                                // Fetch logo
                                val logoUrlReq = Request.Builder()
                                    .url("https://www.steamgriddb.com/api/v2/logos/game/$gameId")
                                    .header("Authorization", "Bearer $apiKey")
                                    .header("User-Agent", USER_AGENT)
                                    .build()
                                newTaggedCall(logoUrlReq).execute().use { logoRes ->
                                    if (logoRes.isSuccessful) {
                                        val lJson = JSONObject(logoRes.body?.readBoundedText().orEmpty())
                                        logoUrl = lJson.optJSONArray("data")?.optJSONObject(0)?.optString("url", "")?.takeIf { it.isNotBlank() }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        val result = JSONObject().put("ok", true)
        synopsis?.let { result.put("synopsis", it) }
        synopsisSource?.let { result.put("synopsisSource", it) }
        synopsisLang?.let { result.put("synopsisLang", it) }
        year?.let { result.put("year", it) }
        genre?.let { result.put("genre", it) }
        developer?.let { result.put("developer", it) }
        publisher?.let { result.put("publisher", it) }
        players?.let { result.put("players", it) }
        rating?.let { result.put("rating", it) }
        heroUrl?.let { result.put("heroUrl", it) }
        logoUrl?.let { result.put("logoUrl", it) }
        hashMatch?.let { result.put("hashMatch", it) }
        return result
    }

    private data class WikiSummaryResult(val synopsis: String, val lang: String)

    /**
     * Strict Wikipedia search meeting AGENTS.md requirements:
     * Validates candidate article titles with token normalization against the searched title.
     * Never blindly accepts the 1st search hit. Falls back to English (en.wikipedia.org).
     */
    private fun queryWikipediaStrict(cleanTitle: String): WikiSummaryResult? {
        // Step 1: PT Wikipedia
        val ptResult = searchAndFetchWikiSummary("pt", cleanTitle)
        if (ptResult != null) return ptResult

        // Step 2: Fallback to EN Wikipedia
        return searchAndFetchWikiSummary("en", cleanTitle)
    }

    private fun searchAndFetchWikiSummary(lang: String, cleanTitle: String): WikiSummaryResult? =
        runCatching {
            val encodedQuery = URLEncoder.encode(cleanTitle, "UTF-8")
            val searchUrl = "https://$lang.wikipedia.org/w/api.php?action=query&list=search&format=json&srlimit=5&srsearch=$encodedQuery"
            val searchReq = Request.Builder().url(searchUrl).header("User-Agent", USER_AGENT).build()

            var matchedPageTitle: String? = null
            newTaggedCall(searchReq).execute().use { res ->
                if (res.isSuccessful) {
                    val json = JSONObject(res.body?.readBoundedText().orEmpty())
                    val searchArr = json.optJSONObject("query")?.optJSONArray("search")
                    if (searchArr != null) {
                        for (i in 0 until searchArr.length()) {
                            val candidateTitle = searchArr.optJSONObject(i)?.optString("title", "").orEmpty()
                            if (titlesMatch(cleanTitle, candidateTitle)) {
                                matchedPageTitle = candidateTitle
                                break
                            }
                        }
                    }
                }
            }

            val page = matchedPageTitle ?: return null
            val encodedPage = URLEncoder.encode(page.replace(' ', '_'), "UTF-8")
            val summaryUrl = "https://$lang.wikipedia.org/api/rest_v1/page/summary/$encodedPage"
            val sumReq = Request.Builder().url(summaryUrl).header("User-Agent", USER_AGENT).build()

            newTaggedCall(sumReq).execute().use { res ->
                if (res.isSuccessful) {
                    val sJson = JSONObject(res.body?.readBoundedText().orEmpty())
                    val extract = sJson.optString("extract", "").trim()
                    if (extract.isNotBlank()) {
                        WikiSummaryResult(extract, lang)
                    } else null
                } else null
            }
        }.getOrNull()

    private fun cleanGameTitle(raw: String): String {
        var t = raw.replace(Regex("\\(.*?\\)|\\[.*?\\]"), "").trim()
        t = t.replace(Regex("[_\\-]+"), " ").trim()
        return t.ifBlank { raw }
    }

    private fun titlesMatch(searched: String, candidate: String): Boolean {
        val searchedTokens = normalizeTokens(searched)
        val candidateTokens = normalizeTokens(candidate)
        if (searchedTokens.isEmpty() || candidateTokens.isEmpty()) return false

        val overlap = searchedTokens.count { it in candidateTokens }
        return if (searchedTokens.size <= 2) {
            overlap == searchedTokens.size
        } else {
            overlap.toDouble() / searchedTokens.size >= 0.6
        }
    }

    private fun normalizeTokens(text: String): List<String> {
        val nfd = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        val stripped = nfd.replace(Regex("\\p{M}"), "")
        val alphanumeric = stripped.replace(Regex("[^a-z0-9]"), " ")
        return alphanumeric.split(Regex("\\s+"))
            .filter { it.isNotBlank() && it !in STOP_WORDS }
    }

    private fun buildCleanUrl(baseUrl: String, path: String?): String {
        val base = baseUrl.trimEnd('/')
        if (path.isNullOrBlank()) return base
        return base + "/" + path.trimStart('/')
    }

    private fun resolveAbsoluteUrl(parentUrl: String, href: String): String {
        if (href.startsWith("http://", ignoreCase = true) || href.startsWith("https://", ignoreCase = true)) {
            return href
        }
        val parent = parentUrl.toHttpUrlOrNull() ?: return href
        return parent.resolve(href)?.toString() ?: href
    }

    private fun sha256Hex(input: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val bytes = md.digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val USER_AGENT = "VideoGameLocadora/1.17 (Android)"
        private const val DEFAULT_CACHE_TTL_SEC = 3600
        private const val DEFAULT_MAX_BYTES = 8L * 1024L * 1024L // 8 MB default payload cap
        private const val MAX_CACHE_BYTES = 15L * 1024L * 1024L // 15 MB max cache dir
        private const val TARGET_CACHE_BYTES = 12L * 1024L * 1024L // prune target
        private const val MAX_HASHABLE_FILE_BYTES = 64L * 1024L * 1024L // 64 MB TV safeguard

        private val STOP_WORDS = setOf(
            "the", "a", "an", "and", "or", "of", "to", "in", "on", "for", "with", "by", "at",
            "o", "a", "os", "as", "um", "uma", "uns", "umas", "de", "do", "da", "dos", "das",
            "em", "no", "na", "nos", "nas", "por", "para", "com", "e", "ou", "vs", "versus"
        )
    }
}
