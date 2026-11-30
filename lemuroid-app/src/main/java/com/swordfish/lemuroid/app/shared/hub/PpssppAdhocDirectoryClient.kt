package com.swordfish.lemuroid.app.shared.hub

import android.content.Context
import com.swordfish.lemuroid.lib.storage.DirectoriesManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import timber.log.Timber
import java.io.File
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URL
import java.util.Locale

/**
 * Live public directory client & INI configurator for PPSSPP PRO Ad-Hoc servers
 * (EA Nation Hub, Madness Gaming Network, PSP Brasil & official adhoc-servers.json).
 */
object PpssppAdhocDirectoryClient {
    private const val EAHUB_JSON_URL = "https://adhoc.eahub.eu/data.json"
    private const val MGN_XML_URL = "http://psp.mgn.pub/status.xml"
    private const val OFFICIAL_SERVERS_JSON =
        "https://raw.githubusercontent.com/hrydgard/ppsspp/master/assets/adhoc-servers.json"
    private const val DEFAULT_MAC_HEX = "021122334455"
    private val NAMED_ADHOC_SERVERS = setOf("socom.cc", "myneighborsushicat.com", "localhost")

    suspend fun fetchEaHubRooms(): Result<List<MultiplayerRoom>> =
        withContext(Dispatchers.IO) {
            try {
                val body = httpGet(EAHUB_JSON_URL)
                val root = JSONObject(body)
                val games = root.optJSONArray("games") ?: return@withContext Result.success(emptyList())
                val rooms = mutableListOf<MultiplayerRoom>()
                for (i in 0 until games.length()) {
                    val g = games.optJSONObject(i) ?: continue
                    val gameName = g.optString("name", "").trim().ifBlank { "Sala PSP Ad-Hoc" }
                    val totalUsers = g.optString("usercount", "0")
                    val groups = g.optJSONArray("groups")
                    if (groups != null && groups.length() > 0) {
                        for (j in 0 until groups.length()) {
                            val grp = groups.optJSONObject(j) ?: continue
                            val groupName = grp.optString("name", "Lobby")
                            val grpUsers = grp.optString("usercount", totalUsers)
                            val usersArr = grp.optJSONArray("users")
                            val hostNick =
                                usersArr?.optJSONObject(0)?.optString("name", "")?.ifBlank { groupName } ?: groupName
                            rooms +=
                                MultiplayerRoom(
                                    id = "psp_eahub_${i}_${j}_${groupName.hashCode()}",
                                    hostName = "$hostNick ($grpUsers jog.) • EA Hub",
                                    gameName = gameName,
                                    romVersionName = gameName,
                                    gameCrc = "",
                                    coreName = "PPSSPP Ad-Hoc",
                                    coreVersion = groupName,
                                    consoleId = "psp",
                                    country = "EU",
                                    ip = "eahub.eu",
                                    port = 27312,
                                    hasPassword = false,
                                    connectable = true,
                                    isLan = false,
                                    protocol = MultiplayerProtocol.PPSSPP_ADHOC,
                                )
                        }
                    } else {
                        rooms +=
                            MultiplayerRoom(
                                id = "psp_eahub_${i}_${gameName.hashCode()}",
                                hostName = "EA Nation Hub ($totalUsers jog.)",
                                gameName = gameName,
                                romVersionName = gameName,
                                gameCrc = "",
                                coreName = "PPSSPP Ad-Hoc",
                                consoleId = "psp",
                                country = "EU",
                                ip = "eahub.eu",
                                port = 27312,
                                hasPassword = false,
                                connectable = true,
                                isLan = false,
                                protocol = MultiplayerProtocol.PPSSPP_ADHOC,
                            )
                    }
                }
                Result.success(rooms.distinctBy { it.id })
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun fetchMgnRooms(): Result<List<MultiplayerRoom>> =
        withContext(Dispatchers.IO) {
            try {
                val xml = httpGet(MGN_XML_URL)
                Result.success(parseMgnStatusXml(xml))
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    fun parseMgnStatusXml(xml: String): List<MultiplayerRoom> {
        if (xml.isBlank()) return emptyList()
        val factory =
            XmlPullParserFactory.newInstance().apply {
                isNamespaceAware = false
            }
        val parser = factory.newPullParser()
        parser.setInput(StringReader(xml))

        val rooms = mutableListOf<MultiplayerRoom>()
        var idx = 0
        var inGame = false
        var currentGameName = ""
        var currentGameUsers = "0"
        var currentGameHadGroups = false

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (parser.name?.lowercase(Locale.ROOT)) {
                        "game" -> {
                            inGame = true
                            currentGameName = parser.getAttributeValue(null, "name")?.trim().orEmpty()
                            currentGameUsers =
                                parser.getAttributeValue(null, "usercount")?.trim().orEmpty().ifBlank { "0" }
                            currentGameHadGroups = false
                        }
                        "group" -> {
                            if (inGame) {
                                currentGameHadGroups = true
                                val gName = parser.getAttributeValue(null, "name")?.trim().orEmpty()
                                val gUsers =
                                    parser.getAttributeValue(null, "usercount")
                                        ?.trim()
                                        .orEmpty()
                                        .ifBlank { currentGameUsers }
                                val isEmptyGroupless =
                                    gName.equals("Groupless", ignoreCase = true) && currentGameName.isBlank()
                                if (!isEmptyGroupless) {
                                    val displayTitle = currentGameName.ifBlank { "Sala PSP: $gName" }
                                    rooms +=
                                        MultiplayerRoom(
                                            id = "psp_mgn_${idx++}_${gName.hashCode()}",
                                            hostName = "MGN ($gUsers jog.) • $gName",
                                            gameName = displayTitle,
                                            romVersionName = currentGameName.ifBlank { gName },
                                            gameCrc = "",
                                            coreName = "PPSSPP Ad-Hoc",
                                            coreVersion = gName,
                                            consoleId = "psp",
                                            country = "US",
                                            ip = "psp.mgn.pub",
                                            port = 27312,
                                            hasPassword = false,
                                            connectable = true,
                                            isLan = false,
                                            protocol = MultiplayerProtocol.PPSSPP_ADHOC,
                                        )
                                }
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name?.equals("game", ignoreCase = true) == true) {
                        if (inGame && !currentGameHadGroups && currentGameName.isNotBlank()) {
                            rooms +=
                                MultiplayerRoom(
                                    id = "psp_mgn_${idx++}_${currentGameName.hashCode()}",
                                    hostName = "Madness Gaming ($currentGameUsers jog.)",
                                    gameName = currentGameName,
                                    romVersionName = currentGameName,
                                    gameCrc = "",
                                    coreName = "PPSSPP Ad-Hoc",
                                    consoleId = "psp",
                                    country = "US",
                                    ip = "psp.mgn.pub",
                                    port = 27312,
                                    hasPassword = false,
                                    connectable = true,
                                    isLan = false,
                                    protocol = MultiplayerProtocol.PPSSPP_ADHOC,
                                )
                        }
                        inGame = false
                        currentGameName = ""
                        currentGameUsers = "0"
                        currentGameHadGroups = false
                    }
                }
            }
            eventType = parser.next()
        }
        return rooms.distinctBy { it.id }
    }

    suspend fun fetchBrazilAdhocRelays(): Result<List<MultiplayerRoom>> =
        withContext(Dispatchers.IO) {
            val fallback =
                listOf(
                    Triple("Sprawl Relay — Brasil", "brazil-01.sprawl-relay.link", "BR"),
                    Triple("NT Arena Brasil", "ntarena.duckdns.org", "BR"),
                    Triple("Relay Brasileiro (São Paulo)", "jpa36a7.glddns.com", "BR"),
                    Triple("PSP Brasil (São Paulo)", "pspbrasil.duckdns.org", "BR"),
                    Triple("Socom Ad-Hoc (Oficial)", "socom.cc", "EU"),
                    Triple("Psi-Hate (EUA)", "psi-hate.com", "US"),
                    Triple("ArenaAnywhere (EUA)", "relay-usa.arenaanywhere.site", "US"),
                    Triple("Games Nexus (Itália)", "adhoc.gamesnexus.ovh", "EU"),
                )
            val entries =
                runCatching {
                    val root = JSONObject(httpGet(OFFICIAL_SERVERS_JSON))
                    val arr = root.optJSONArray("servers") ?: return@runCatching fallback
                    val merged = LinkedHashMap<String, Triple<String, String, String>>()
                    for (item in fallback) {
                        merged[item.second.lowercase(Locale.ROOT)] = item
                    }
                    for (i in 0 until arr.length()) {
                        val s = arr.optJSONObject(i) ?: continue
                        val name = s.optString("name", "").trim()
                        val host = s.optString("host", "").trim()
                        val loc = s.optString("location", "").trim()
                        if (host.isBlank()) continue
                        val locLower = loc.lowercase(Locale.ROOT)
                        val nameLower = name.lowercase(Locale.ROOT)
                        val isBrOrTop =
                            "brazil" in locLower ||
                                "brasil" in nameLower ||
                                host in setOf("socom.cc", "eahub.eu", "psp.mgn.pub")
                        if (isBrOrTop) {
                            val code =
                                if ("brazil" in locLower || "brasil" in nameLower) {
                                    "BR"
                                } else {
                                    loc.take(6).uppercase(Locale.ROOT).ifBlank { "PSP" }
                                }
                            val key = host.lowercase(Locale.ROOT)
                            // This map belongs exclusively to this coroutine;
                            // ordinary lookup/insertion preserves the fallback entry.
                            if (!merged.containsKey(key)) {
                                merged[key] = Triple(name.ifBlank { host }, host, code)
                            }
                        }
                    }
                    merged.values.toList()
                }.getOrDefault(fallback)

            val rooms =
                entries.mapIndexed { idx, (name, host, country) ->
                    MultiplayerRoom(
                        id = "psp_relay_${idx}_$host",
                        hostName = name,
                        gameName = "Conectar PSP Ad-Hoc em $host",
                        romVersionName = "",
                        gameCrc = "",
                        coreName = "PPSSPP Ad-Hoc",
                        consoleId = "psp",
                        country = country,
                        ip = host,
                        port = 27312,
                        hasPassword = false,
                        connectable = true,
                        isLan = false,
                        protocol = MultiplayerProtocol.PPSSPP_ADHOC,
                    )
                }
            Result.success(rooms)
        }

    suspend fun fetchPresetRelayRoom(server: MultiplayerServerPreset): Result<List<MultiplayerRoom>> =
        withContext(Dispatchers.IO) {
            val host = server.relayHost.trim()
            if (host.isEmpty()) return@withContext Result.success(emptyList())
            val idAndName = "${server.id} ${server.displayName} $host".lowercase(Locale.ROOT)
            val country =
                when {
                    "brasil" in idAndName || "brazil" in idAndName || "são paulo" in idAndName -> "BR"
                    "eua" in idAndName || "usa" in idAndName || "psi-hate" in idAndName || "arenaanywhere" in idAndName ->
                        "US"
                    "socom" in idAndName || "itália" in idAndName || "gamesnexus" in idAndName || "eahub" in idAndName ->
                        "EU"
                    else -> "PSP"
                }
            Result.success(
                listOf(
                    MultiplayerRoom(
                        id = "psp_relay_${server.id}",
                        hostName = server.displayName,
                        gameName = "Conectar PSP Ad-Hoc em $host",
                        romVersionName = "",
                        gameCrc = "",
                        coreName = "PPSSPP Ad-Hoc",
                        consoleId = "psp",
                        country = country,
                        ip = host,
                        port = server.relayPort,
                        hasPassword = false,
                        connectable = true,
                        isLan = false,
                        protocol = MultiplayerProtocol.PPSSPP_ADHOC,
                    ),
                ),
            )
        }

    /**
     * Writes `[Network]` Pro Ad-Hoc settings into Lemuroid's PPSSPP `ppsspp.ini` so the
     * PPSSPP libretro core connects directly to [adhocHost] when a PSP game launches.
     */
    fun configurePpssppAdhocServer(
        context: Context,
        adhocHost: String,
        enableBuiltinServer: Boolean = false,
    ) {
        val trimmedHost = adhocHost.trim()
        if (trimmedHost.isEmpty()) return
        runCatching {
            val dirs = DirectoriesManager(context)
            val macAddress = HubConfigManager.getOrCreatePpssppMacAddress(context)
            val candidateDirs =
                listOf(
                    File(dirs.getSavesDirectory(), "PSP/SYSTEM"),
                    File(dirs.getSystemDirectory(), "PPSSPP/PSP/SYSTEM"),
                )
            for (dir in candidateDirs) {
                dir.mkdirs()
                val ini = File(dir, "ppsspp.ini")
                val lines = if (ini.exists()) ini.readLines().toMutableList() else mutableListOf()
                upsertIniKey(lines, "[Network]", "EnableWlan", "True")
                upsertIniKey(
                    lines,
                    "[Network]",
                    "EnableAdhocServer",
                    if (enableBuiltinServer) "True" else "False",
                )
                upsertIniKey(lines, "[Network]", "proAdhocServer", trimmedHost)
                upsertIniKey(lines, "[Network]", "PortOffset", "0")
                upsertIniKey(lines, "[Network]", "MacAddress", macAddress)
                ini.writeText(lines.joinToString("\n") + "\n")
            }
            Timber.i(
                "PpssppAdhoc: configured proAdhocServer=%s builtinServer=%s mac=%s",
                trimmedHost,
                enableBuiltinServer,
                macAddress,
            )
        }.onFailure {
            Timber.w(it, "PpssppAdhoc: failed to write ppsspp.ini")
        }
    }

    /**
     * Builds per-session libretro core variables for the PPSSPP core so Pro Ad-Hoc networking,
     * unique MAC address, and target server address are applied even without relying solely on
     * `ppsspp.ini`.
     */
    fun buildSessionCoreVariables(
        context: Context,
        adhocHost: String,
        enableBuiltinServer: Boolean = false,
    ): HashMap<String, String> {
        val trimmedHost = adhocHost.trim()
        val macAddress = HubConfigManager.getOrCreatePpssppMacAddress(context)
        val resolvedIpv4 =
            if (trimmedHost.isEmpty() || trimmedHost.lowercase(Locale.ROOT) in NAMED_ADHOC_SERVERS) {
                null
            } else if (parseIpv4Digits(trimmedHost) != null) {
                trimmedHost
            } else {
                runCatching {
                    val addresses = InetAddress.getAllByName(trimmedHost)
                    addresses.firstOrNull { it is Inet4Address }?.hostAddress
                        ?: InetAddress.getByName(trimmedHost).hostAddress
                }.getOrNull()
            }
        return buildSessionCoreVariablesForIp(
            adhocHost = trimmedHost,
            resolvedIpv4 = resolvedIpv4,
            macAddress = macAddress,
            enableBuiltinServer = enableBuiltinServer,
        )
    }

    fun buildSessionCoreVariablesForIp(
        adhocHost: String,
        resolvedIpv4: String?,
        macAddress: String,
        enableBuiltinServer: Boolean = false,
    ): HashMap<String, String> {
        val vars = HashMap<String, String>()
        vars["ppsspp_enable_wlan"] = "enabled"
        vars["ppsspp_enable_builtin_pro_ad_hoc_server"] =
            if (enableBuiltinServer) "enabled" else "disabled"
        vars["ppsspp_port_offset"] = "0"
        vars["ppsspp_wlan_channel"] = "Auto"
        vars["ppsspp_change_mac_address"] = "enabled"

        val normalizedMac = normalizeMacHex(macAddress)
        for (i in 1..12) {
            vars["ppsspp_change_mac_address%02d".format(Locale.ROOT, i)] =
                normalizedMac[i - 1].toString()
        }

        val trimmedHost = adhocHost.trim()
        val lowerHost = trimmedHost.lowercase(Locale.ROOT)
        if (lowerHost in NAMED_ADHOC_SERVERS) {
            vars["ppsspp_change_pro_ad_hoc_server_address"] = lowerHost
        } else {
            val ipv4Digits = parseIpv4Digits(resolvedIpv4) ?: parseIpv4Digits(trimmedHost)
            if (ipv4Digits != null) {
                vars["ppsspp_change_pro_ad_hoc_server_address"] = "IP address"
                for (i in 1..12) {
                    vars["ppsspp_pro_ad_hoc_server_address%02d".format(Locale.ROOT, i)] =
                        ipv4Digits[i - 1].toString()
                }
            }
        }
        return vars
    }

    private fun normalizeMacHex(macAddress: String): String {
        val stripped = macAddress.trim().replace(":", "").lowercase(Locale.ROOT)
        val valid = stripped.length == 12 && stripped.all { it in '0'..'9' || it in 'a'..'f' }
        return if (valid) stripped else DEFAULT_MAC_HEX
    }

    private fun parseIpv4Digits(ip: String?): String? {
        val candidate = ip?.trim().orEmpty()
        if (candidate.isEmpty()) return null
        val parts = candidate.split('.')
        if (parts.size != 4) return null
        val octets = IntArray(4)
        for (i in 0..3) {
            val part = parts[i]
            if (part.isEmpty() || !part.all { it in '0'..'9' }) return null
            val value = part.toIntOrNull() ?: return null
            if (value !in 0..255) return null
            octets[i] = value
        }
        return "%03d%03d%03d%03d".format(
            Locale.ROOT,
            octets[0],
            octets[1],
            octets[2],
            octets[3],
        )
    }

    private fun upsertIniKey(
        lines: MutableList<String>,
        section: String,
        key: String,
        value: String,
    ) {
        val secIdx = lines.indexOfFirst { it.trim().equals(section, ignoreCase = true) }
        if (secIdx < 0) {
            lines.add("")
            lines.add(section)
            lines.add("$key = $value")
            return
        }
        var endIdx = secIdx + 1
        while (endIdx < lines.size && !lines[endIdx].trim().startsWith("[")) {
            if (lines[endIdx].trim().startsWith("$key ", ignoreCase = true) ||
                lines[endIdx].trim().startsWith("$key=", ignoreCase = true)
            ) {
                lines[endIdx] = "$key = $value"
                return
            }
            endIdx++
        }
        lines.add(endIdx, "$key = $value")
    }

    private fun httpGet(urlStr: String): String {
        val conn =
            (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 7_000
                readTimeout = 9_000
                setRequestProperty("User-Agent", "PPSSPP/1.17")
            }
        return try {
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${conn.responseCode}")
            }
            conn.inputStream.use {
                String(it.readBoundedBytes(8L * 1024L * 1024L), Charsets.UTF_8)
            }
        } finally {
            conn.disconnect()
        }
    }
}
