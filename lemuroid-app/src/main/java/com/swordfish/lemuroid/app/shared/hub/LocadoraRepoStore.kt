package com.swordfish.lemuroid.app.shared.hub

import android.content.Context
import android.util.Base64
import com.swordfish.lemuroid.lib.preferences.SharedPreferencesHelper
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persistent store for Locadora repositories, custom LAN/self-hosted sources,
 * and API credentials (Hasheous, ScreenScraper, Wikipedia, SteamGridDB).
 *
 * Security & TV Constraints:
 * - Secrets (passwords, tokens, API keys) are persisted strictly inside Android SharedPreferences.
 * - Secrets are NEVER exposed to JS / localStorage / webview payloads.
 * - Defaults are fully functional offline or with zero-config.
 */
class LocadoraRepoStore(private val context: Context) {

    private val prefs by lazy {
        SharedPreferencesHelper.getSharedPreferences(context)
    }

    data class CustomSource(
        val id: String,
        val type: String,
        val name: String,
        val baseUrl: String,
        val consoleId: String? = null,
        val authType: String? = null,
        val username: String? = null,
        val secret: String? = null,
    ) {
        fun toJsJson(): JSONObject =
            JSONObject()
                .put("id", id)
                .put("type", type)
                .put("name", name)
                .put("baseUrl", baseUrl)
                .put("consoleId", consoleId.orEmpty())
                .put("hasAuth", !secret.isNullOrBlank() || !username.isNullOrBlank())
                .put("username", username.orEmpty())

        fun toInternalJson(): JSONObject =
            JSONObject()
                .put("id", id)
                .put("type", type)
                .put("name", name)
                .put("baseUrl", baseUrl)
                .put("consoleId", consoleId.orEmpty())
                .put("authType", authType.orEmpty())
                .put("username", username.orEmpty())
                .put("secret", secret.orEmpty())

        companion object {
            fun fromInternalJson(json: JSONObject): CustomSource =
                CustomSource(
                    id = json.optString("id", ""),
                    type = json.optString("type", "repo_json"),
                    name = json.optString("name", ""),
                    baseUrl = json.optString("baseUrl", ""),
                    consoleId = json.optString("consoleId", "").takeIf { it.isNotBlank() },
                    authType = json.optString("authType", "").takeIf { it.isNotBlank() },
                    username = json.optString("username", "").takeIf { it.isNotBlank() },
                    secret = json.optString("secret", "").takeIf { it.isNotBlank() },
                )
        }
    }

    fun getRepoConfig(): JSONObject {
        val builtIns = getEnabledBuiltIns()
        val builtInsObj = JSONObject()
        builtIns.forEach { (k, v) -> builtInsObj.put(k, v) }

        val customSourcesArr = JSONArray()
        getCustomSources().forEach { source ->
            customSourcesArr.put(source.toJsJson())
        }

        val apiConfigObj = JSONObject()
            .put("wikipediaEnabled", isWikipediaEnabled())
            .put("hasheousEnabled", isHasheousEnabled())
            .put("screenscraperEnabled", isScreenScraperEnabled())
            .put("screenscraperHasAuth", getScreenScraperPassword().isNotBlank())
            .put("screenscraperUser", getScreenScraperUser())
            .put("steamgriddbEnabled", isSteamGridDbEnabled())
            .put("steamgriddbHasKey", getSteamGridDbKey().isNotBlank())

        return JSONObject()
            .put("enabledBuiltIns", builtInsObj)
            .put("customSources", customSourcesArr)
            .put("apiConfig", apiConfigObj)
    }

    fun getEnabledBuiltIns(): Map<String, Boolean> {
        val result = LinkedHashMap(DEFAULT_ENABLED_BUILTINS)
        val raw = prefs.getString(PREF_ENABLED_BUILTINS, null) ?: return result
        return runCatching {
            val json = JSONObject(raw)
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                result[key] = json.optBoolean(key, result[key] ?: true)
            }
            result
        }.getOrDefault(result)
    }

    fun toggleRepoSource(sourceId: String, enabled: Boolean): JSONObject {
        val current = LinkedHashMap(getEnabledBuiltIns())
        current[sourceId] = enabled
        val json = JSONObject()
        current.forEach { (k, v) -> json.put(k, v) }
        prefs.edit().putString(PREF_ENABLED_BUILTINS, json.toString()).apply()
        return getRepoConfig()
    }

    fun getCustomSources(): List<CustomSource> {
        val raw = prefs.getString(PREF_CUSTOM_SOURCES, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = mutableListOf<CustomSource>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val source = CustomSource.fromInternalJson(obj)
                if (source.id.isNotBlank() && source.baseUrl.isNotBlank()) {
                    list.add(source)
                }
            }
            list
        }.getOrDefault(emptyList())
    }

    fun getCustomSource(sourceId: String): CustomSource? =
        getCustomSources().firstOrNull { it.id == sourceId }

    fun saveCustomSource(
        id: String?,
        type: String,
        name: String,
        baseUrl: String,
        consoleId: String?,
        authType: String?,
        username: String?,
        secret: String?,
    ): JSONObject {
        val cleanType = type.trim().lowercase()
        if (cleanType !in VALID_SOURCE_TYPES) {
            return JSONObject()
                .put("ok", false)
                .put("error", "Tipo de fonte inválido ($cleanType). Suportados: ${VALID_SOURCE_TYPES.joinToString()}")
        }
        val cleanUrl = baseUrl.trim()
        if (!cleanUrl.startsWith("http://", ignoreCase = true) && !cleanUrl.startsWith("https://", ignoreCase = true)) {
            return JSONObject()
                .put("ok", false)
                .put("error", "URL inválida: deve iniciar com http:// ou https://")
        }

        val cleanName = name.trim().ifBlank { "Fonte $cleanType" }
        val sources = getCustomSources().toMutableList()
        val targetId = if (id.isNullOrBlank()) {
            "source_" + System.currentTimeMillis().toString(36)
        } else {
            id.trim()
        }

        val existingIdx = sources.indexOfFirst { it.id == targetId }
        val effectiveSecret = if (secret.isNullOrBlank()) {
            if (existingIdx >= 0) sources[existingIdx].secret else null
        } else {
            secret.trim()
        }

        val updated = CustomSource(
            id = targetId,
            type = cleanType,
            name = cleanName,
            baseUrl = cleanUrl,
            consoleId = consoleId?.trim()?.ifBlank { null },
            authType = authType?.trim()?.ifBlank { null },
            username = username?.trim()?.ifBlank { null },
            secret = effectiveSecret,
        )

        if (existingIdx >= 0) {
            sources[existingIdx] = updated
        } else {
            sources.add(updated)
        }

        saveCustomSources(sources)

        return JSONObject()
            .put("ok", true)
            .put("source", updated.toJsJson())
            .put("config", getRepoConfig())
    }

    fun deleteCustomSource(id: String): JSONObject {
        val cleanId = id.trim()
        val sources = getCustomSources().filterNot { it.id == cleanId }
        saveCustomSources(sources)
        return JSONObject()
            .put("ok", true)
            .put("config", getRepoConfig())
    }

    private fun saveCustomSources(sources: List<CustomSource>) {
        val arr = JSONArray()
        sources.forEach { arr.put(it.toInternalJson()) }
        prefs.edit().putString(PREF_CUSTOM_SOURCES, arr.toString()).apply()
    }

    fun saveApiCredentials(
        provider: String,
        enabled: Boolean?,
        username: String?,
        password: String?,
        apiKey: String?,
    ): JSONObject {
        val p = provider.trim().lowercase()
        if (p !in VALID_API_PROVIDERS) {
            return JSONObject()
                .put("ok", false)
                .put("error", "Provedor desconhecido: $provider. Suportados: ${VALID_API_PROVIDERS.joinToString()}")
        }

        val editor = prefs.edit()
        when (p) {
            "wikipedia" -> {
                if (enabled != null) editor.putBoolean(PREF_API_WIKIPEDIA_ENABLED, enabled)
            }
            "hasheous" -> {
                if (enabled != null) editor.putBoolean(PREF_API_HASHEOUS_ENABLED, enabled)
            }
            "screenscraper" -> {
                if (enabled != null) editor.putBoolean(PREF_API_SCREENSCRAPER_ENABLED, enabled)
                if (username != null) editor.putString(PREF_API_SCREENSCRAPER_USER, username.trim())
                if (!password.isNullOrBlank()) editor.putString(PREF_API_SCREENSCRAPER_PASS, password.trim())
            }
            "steamgriddb" -> {
                if (enabled != null) editor.putBoolean(PREF_API_STEAMGRIDDB_ENABLED, enabled)
                if (!apiKey.isNullOrBlank()) editor.putString(PREF_API_STEAMGRIDDB_KEY, apiKey.trim())
            }
        }
        editor.apply()

        return JSONObject()
            .put("ok", true)
            .put("config", getRepoConfig())
    }

    fun resolveAuthHeaders(sourceId: String?): Map<String, String> {
        if (sourceId.isNullOrBlank()) return emptyMap()
        if (sourceId.equals("steamgriddb", ignoreCase = true)) {
            val key = getSteamGridDbKey()
            return if (key.isNotBlank()) mapOf("Authorization" to "Bearer $key") else emptyMap()
        }

        val source = getCustomSource(sourceId) ?: return emptyMap()
        val user = source.username.orEmpty().trim()
        val sec = source.secret.orEmpty().trim()
        if (sec.isEmpty()) return emptyMap()

        return when (source.type.lowercase()) {
            "romm" -> {
                if (user.isEmpty()) {
                    mapOf("Authorization" to "Bearer $sec")
                } else {
                    val creds = "$user:$sec"
                    val encoded = Base64.encodeToString(creds.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                    mapOf("Authorization" to "Basic $encoded")
                }
            }
            "webdav", "http_autoindex" -> {
                if (user.isNotEmpty()) {
                    val creds = "$user:$sec"
                    val encoded = Base64.encodeToString(creds.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                    mapOf("Authorization" to "Basic $encoded")
                } else {
                    mapOf("Authorization" to "Bearer $sec")
                }
            }
            else -> {
                if (user.isNotEmpty()) {
                    val creds = "$user:$sec"
                    val encoded = Base64.encodeToString(creds.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                    mapOf("Authorization" to "Basic $encoded")
                } else {
                    mapOf("Authorization" to "Bearer $sec")
                }
            }
        }
    }

    fun isWikipediaEnabled(): Boolean =
        prefs.getBoolean(PREF_API_WIKIPEDIA_ENABLED, true)

    fun isHasheousEnabled(): Boolean =
        prefs.getBoolean(PREF_API_HASHEOUS_ENABLED, true)

    fun isScreenScraperEnabled(): Boolean =
        prefs.getBoolean(PREF_API_SCREENSCRAPER_ENABLED, false)

    fun getScreenScraperUser(): String =
        prefs.getString(PREF_API_SCREENSCRAPER_USER, "")?.trim().orEmpty()

    fun getScreenScraperPassword(): String =
        prefs.getString(PREF_API_SCREENSCRAPER_PASS, "")?.trim().orEmpty()

    fun isSteamGridDbEnabled(): Boolean =
        prefs.getBoolean(PREF_API_STEAMGRIDDB_ENABLED, false)

    fun getSteamGridDbKey(): String =
        prefs.getString(PREF_API_STEAMGRIDDB_KEY, "")?.trim().orEmpty()

    companion object {
        private const val PREFIX = "pref_key_locadora_repo_"
        private const val PREF_ENABLED_BUILTINS = "${PREFIX}enabled_builtins"
        private const val PREF_CUSTOM_SOURCES = "${PREFIX}custom_sources"
        private const val PREF_API_WIKIPEDIA_ENABLED = "${PREFIX}api_wikipedia_enabled"
        private const val PREF_API_HASHEOUS_ENABLED = "${PREFIX}api_hasheous_enabled"
        private const val PREF_API_SCREENSCRAPER_ENABLED = "${PREFIX}api_screenscraper_enabled"
        private const val PREF_API_SCREENSCRAPER_USER = "${PREFIX}api_screenscraper_user"
        private const val PREF_API_SCREENSCRAPER_PASS = "${PREFIX}api_screenscraper_pass"
        private const val PREF_API_STEAMGRIDDB_ENABLED = "${PREFIX}api_steamgriddb_enabled"
        private const val PREF_API_STEAMGRIDDB_KEY = "${PREFIX}api_steamgriddb_key"

        private val VALID_SOURCE_TYPES = setOf("repo_json", "romm", "http_autoindex", "webdav")
        private val VALID_API_PROVIDERS = setOf("wikipedia", "hasheous", "screenscraper", "steamgriddb")

        val DEFAULT_ENABLED_BUILTINS = mapOf(
            "bundled" to true,
            "homebrew-hub" to true,
            "universal-db" to true,
            "pspdev-homebrew" to false,
            "ppsspp-store" to false,
            "ia-psp-cso" to true,
            "ia-psp-psn" to true,
            "ia-psx-chd-usa" to false,
            "ia-ps1-rip-chd-ck" to true,
            "ia-ps1-arquivista" to false,
            "ia-exodos" to true,
            "ia-gg-public" to true,
            "ia-segacd-chd" to true,
            "ia-ngp-public" to true,
            "ia-ngc-public" to true,
            "ia-ws-public" to true,
            "ia-wsc-public" to true,
            "ia-fbneo-parent" to true,
            "ia-mame2003plus-public" to true,
            "ia-ps1-chd-public" to true,
            "libretro-buildbot" to true,
            "ia-dos-shareware" to true,
            "freedos-games" to true,
            "pouet-dos" to false,
        )
    }
}
