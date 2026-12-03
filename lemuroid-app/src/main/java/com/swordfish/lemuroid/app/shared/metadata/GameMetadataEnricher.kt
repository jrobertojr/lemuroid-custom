package com.swordfish.lemuroid.app.shared.metadata

import android.content.Context
import com.swordfish.lemuroid.app.shared.hub.LocadoraRepoStore
import com.swordfish.lemuroid.app.shared.network.SharedHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.coroutines.resume
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Optional enrichment shared by Jogar and Locadora. Call only from an IO dispatcher. */
object GameMetadataEnricher {
    private const val MAX_BODY = 2 * 1024 * 1024
    private val client by lazy {
        SharedHttpClient.newBuilder().connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS).writeTimeout(4, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS).build()
    }

    suspend fun fetch(context: Context, systemId: String, title: String, filename: String, hash: JSONObject?): JSONObject {
        val result = JSONObject().put("ok", true)
        val clean = GameMediaIdentity.cleanTitle(title.ifBlank { filename })
        if (clean.isBlank()) return result
        val system = GameMediaIdentity.canonicalSystem(systemId)
        val store = LocadoraRepoStore(context.applicationContext)
        val hashes = safeHashes(filename, hash)

        if (store.isHasheousEnabled() && hashes.isNotEmpty()) optional {
            // Hasheous uses CRC (not crc32); do not mistake a successful HTTP response for a match.
            val body = JSONObject()
            hashes.forEach { (name, value) -> body.put(if (name == "crc32") "CRC" else name.uppercase(Locale.ROOT), value) }
            val json = request(Request.Builder().url("https://hasheous.org/api/v1/Lookup/ByHash")
                .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType())))
            if (json != null) confirmedHashMatch(clean, system, hashes, json)?.let { result.put("hashMatch", it) }
        }

        val ssUser = store.getScreenScraperUser()
        val ssPassword = store.getScreenScraperPassword()
        if (store.isScreenScraperEnabled() && ssUser.isNotBlank() && ssPassword.isNotBlank()) optional {
            // Developer credentials are not configured by the app. Never borrow another scraper's
            // identity: accounts without API authorization simply fall through to other providers.
            val url = "https://api.screenscraper.fr/api2/jeuInfos.php".toHttpUrlOrNull()!!.newBuilder()
                .addQueryParameter("ssid", ssUser).addQueryParameter("sspassword", ssPassword)
                .addQueryParameter("output", "json").addQueryParameter("softname", "VideoGame")
            hashes.forEach { (name, value) -> url.addQueryParameter(if (name == "crc32") "crc" else name, value) }
            if (filename.isNotBlank()) url.addQueryParameter("romnom", filename.substringAfterLast('/'))
            val game = request(Request.Builder().url(url.build()))?.optJSONObject("response")?.optJSONObject("jeu")
            if (game != null) mergeScreenScraper(result, clean, system, game)
        }

        if (store.isWikipediaEnabled() && result.optString("synopsis").isBlank()) optional {
            SharedWikipediaMetadata.lookup(clean, system)?.let { wiki ->
                result.put("synopsis", wiki.synopsis).put("synopsisSource", "wikipedia")
                    .put("synopsisLang", wiki.language)
                safeImageUrl(wiki.imageUrl.orEmpty())?.let { result.put("wikiImageUrl", it) }
            }
        }

        val steamKey = store.getSteamGridDbKey()
        if (store.isSteamGridDbEnabled() && steamKey.isNotBlank()) optional {
            val search = "https://www.steamgriddb.com/api/v2/search/autocomplete/".toHttpUrlOrNull()!!
                .newBuilder().addPathSegment(clean).build()
            val games = request(Request.Builder().url(search).header("Authorization", "Bearer $steamKey"))?.optJSONArray("data")
            val selected = selectSteamGame(clean, games)
            if (selected != null) {
                val id = selected.optInt("id")
                for ((endpoint, field) in listOf("heroes" to "heroUrl", "logos" to "logoUrl", "grids" to "coverUrl")) {
                    if (result.optString(field).isNotBlank()) continue
                    val data = request(Request.Builder().url("https://www.steamgriddb.com/api/v2/$endpoint/game/$id")
                        .header("Authorization", "Bearer $steamKey"))?.optJSONArray("data")
                    objects(data).firstNotNullOfOrNull { image -> safeImageUrl(image.optString("url")) }
                        ?.let { result.put(field, it) }
                }
            }
        }
        return result
    }

    private suspend inline fun optional(block: () -> Unit) {
        try { block() } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { /* Other providers remain available. */ }
    }

    /** Ambiguous same-name games are rejected; autocomplete order is never identity evidence. */
    internal fun selectSteamGame(title: String, data: JSONArray?): JSONObject? {
        val games = objects(data)
        val id = selectSteamId(title, games.map { it.optInt("id") to it.optString("name") }) ?: return null
        return games.firstOrNull { it.optInt("id") == id }
    }

    internal fun selectSteamId(title: String, candidates: List<Pair<Int, String>>): Int? = candidates
        .filter { (id, name) -> id > 0 && GameMediaIdentity.matchesTitle(title, name) }
        .map { it.first }.distinct().singleOrNull()

    internal fun safeHashes(filename: String, hash: JSONObject?): Map<String, String> {
        // Archive CRC/MD5 identify the container, not its inner ROM. Reject unless an upstream
        // reader explicitly supplies the inner entry name, which then replaces filename here.
        if (hash == null || Regex("\\.(zip|7z|rar|dosz|chd|cso|cue|m3u)$", RegexOption.IGNORE_CASE).containsMatchIn(filename)) return emptyMap()
        if (hash.optBoolean("partial", false) || hash.optBoolean("truncated", false)) return emptyMap()
        return listOf("crc32" to 8, "md5" to 32, "sha1" to 40).mapNotNull { (name, length) ->
            val value = hash.optString(name).trim().lowercase(Locale.ROOT)
            if (value.length == length && value.all { it in "0123456789abcdef" } && value.any { it != '0' }) name to value else null
        }.toMap()
    }

    internal fun confirmedHashMatch(title: String, system: String, sent: Map<String, String>, candidate: JSONObject): JSONObject? {
        if (!candidate.optBoolean("matched", false)) return null
        val matchedTitle = candidate.optString("title").ifBlank { candidate.optString("gameName") }
        val matchedSystem = candidate.optString("system").ifBlank { candidate.optString("platform") }
        if (!GameMediaIdentity.matchesTitle(title, matchedTitle) || !sameSystem(system, matchedSystem)) return null
        val echoed = candidate.optJSONObject("hashes") ?: candidate
        val confirmed = sent.isNotEmpty() && sent.all { (name, value) ->
            val returned = echoed.optString(name).ifBlank { echoed.optString(if (name == "crc32") "crc" else name.uppercase(Locale.ROOT)) }
            value.equals(returned, ignoreCase = true)
        }
        if (!confirmed) return null
        return JSONObject().put("matched", true).put("title", matchedTitle).put("system", system).put("source", "hasheous")
    }

    internal fun mergeScreenScraper(result: JSONObject, title: String, system: String, game: JSONObject) {
        val names = objects(game.optJSONArray("noms")).map { it.optString("text") }.toMutableList()
        names += game.optString("nom")
        val systemObject = game.optJSONObject("systeme")
        val systemName = systemObject?.optString("text").orEmpty().ifBlank { systemObject?.optString("nom").orEmpty() }
        // A numeric ID without a verified name mapping cannot prove platform compatibility.
        if (systemObject != null && !sameSystem(system, systemName)) return
        if (names.none { GameMediaIdentity.matchesTitle(title, it) }) return
        val synopsis = objects(game.optJSONArray("synopsis")).mapNotNull { item ->
            val lang = item.optString("langue").lowercase(Locale.ROOT).replace('-', '_')
            val text = item.optString("text").ifBlank { item.optString("texte") }.trim()
            val rank = when (lang) { "pt", "pt_br", "br" -> 0; "en" -> 1; else -> 2 }
            if (text.isBlank() || rank == 2) null else Triple(rank, lang, text)
        }.minByOrNull { it.first }
        synopsis?.let { result.put("synopsis", it.third).put("synopsisSource", "screenscraper")
            .put("synopsisLang", if (it.first == 0) "pt" else "en") }
        for ((source, target) in listOf("developpeur" to "developer", "editeur" to "publisher", "joueurs" to "players", "note" to "rating")) {
            val text = game.optJSONObject(source)?.optString("text").orEmpty().ifBlank { game.opt(source) as? String ?: "" }
            if (text.isNotBlank()) result.put(target, text)
        }
        objects(game.optJSONArray("dates")).firstNotNullOfOrNull {
            Regex("\\b(?:19|20)\\d{2}\\b").find(it.optString("text"))?.value
        }?.let { result.put("year", it) }
        objects(game.optJSONArray("genres")).firstNotNullOfOrNull { genre ->
            objects(genre.optJSONArray("noms")).sortedBy { if (it.optString("langue") == "pt") 0 else 1 }
                .firstOrNull { it.optString("langue") in listOf("pt", "en") }?.optString("text")?.takeIf { it.isNotBlank() }
        }?.let { result.put("genre", it) }
        val media = objects(game.optJSONArray("medias"))
        for ((types, field) in listOf(listOf("box-2D", "box-3D") to "coverUrl", listOf("ss", "screenshot") to "snapUrl", listOf("sstitle") to "titleUrl")) {
            media.filter { it.optString("type") in types }.sortedWith(compareBy<JSONObject>(
                { types.indexOf(it.optString("type")) }, { regionRank(it.optString("region")) }))
                .firstNotNullOfOrNull { safeImageUrl(it.optString("url")) }?.let { result.put(field, it) }
        }
    }

    private fun regionRank(region: String): Int = when (region.lowercase(Locale.ROOT)) { "br" -> 0; "wor" -> 1; "us" -> 2; "eu" -> 3; "jp" -> 4; else -> 5 }

    private fun sameSystem(expected: String, returned: String): Boolean {
        val name = returned.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
        val aliases = mapOf(
            "nes" to listOf("nes", "nintendoentertainmentsystem", "famicom"),
            "snes" to listOf("snes", "supernintendo", "supernintendoentertainmentsystem", "superfamicom"),
            "psx" to listOf("playstation", "sonyplaystation", "ps1", "psx"),
            "psp" to listOf("psp", "sonypsp", "playstationportable"),
            "gb" to listOf("gameboy", "nintendogameboy"), "gbc" to listOf("gameboycolor", "nintendogameboycolor"),
            "gba" to listOf("gameboyadvance", "nintendogameboyadvance"), "nds" to listOf("nintendods", "nds"),
            "n64" to listOf("nintendo64", "n64"), "megadrive" to listOf("megadrive", "segamegadrive", "segagenesis", "genesis"),
            "mastersystem" to listOf("mastersystem", "segamastersystem"), "segacd" to listOf("segacd", "megacd", "segamegacd"),
            "gg" to listOf("gamegear", "segagamegear"), "pce" to listOf("pcengine", "turbografx16"),
            "gamegear" to listOf("gamegear", "segagamegear"),
            "atari2600" to listOf("atari2600"), "atari7800" to listOf("atari7800"), "lynx" to listOf("atarilynx", "lynx"),
            "dos" to listOf("dos", "msdos"), "ngp" to listOf("neogeopocket"), "ngpc" to listOf("neogeopocketcolor"),
            "ws" to listOf("wonderswan"), "wsc" to listOf("wonderswancolor"),
            "ngc" to listOf("neogeopocketcolor"),
        )
        return name.isNotBlank() && (name == GameMediaIdentity.canonicalSystem(expected) || name in aliases[expected].orEmpty())
    }

    internal fun safeImageUrl(raw: String): String? {
        val url = raw.toHttpUrlOrNull() ?: return null
        if (url.scheme != "https" || url.username.isNotBlank() || url.password.isNotBlank()) return null
        // A media response can include API URLs with account secrets: never return these to JS.
        if (url.queryParameterNames.any { it.lowercase(Locale.ROOT) in setOf("ssid", "sspassword", "devid", "devpassword", "apikey", "api_key", "token", "password") }) return null
        return url.toString()
    }

    private fun objects(array: JSONArray?): List<JSONObject> =
        if (array == null) emptyList() else (0 until array.length()).mapNotNull { array.optJSONObject(it) }

    private suspend fun request(builder: Request.Builder): JSONObject? = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(builder.header("User-Agent", "VideoGame/metadata").build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resume(null)
            }

            override fun onResponse(call: Call, response: Response) {
                val result = runCatching { readResponse(response) }.getOrNull()
                if (continuation.isActive) continuation.resume(result)
            }
        })
    }

    private fun readResponse(response: Response): JSONObject? = response.use {
            if (!response.isSuccessful) return null
            val body = response.body ?: return null
            if (body.contentLength() > MAX_BODY) return null
            body.byteStream().use { stream ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    if (out.size() + count > MAX_BODY) return null
                    out.write(buffer, 0, count)
                }
                JSONObject(out.toString("UTF-8"))
            }
    }
}
