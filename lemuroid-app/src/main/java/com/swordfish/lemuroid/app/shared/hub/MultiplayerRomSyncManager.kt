package com.swordfish.lemuroid.app.shared.hub

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import com.swordfish.lemuroid.app.shared.library.LibraryIndexScheduler
import com.swordfish.lemuroid.lib.library.GameSystem
import com.swordfish.lemuroid.lib.library.db.entity.Game
import com.swordfish.lemuroid.lib.preferences.SharedPreferencesHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.Reader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

enum class LocalMatchConfidence {
    EXACT_CRC,
    NAME_REGION,
    NONE,
}

data class LocalGameMatch(
    val game: Game,
    val confidence: LocalMatchConfidence,
)

data class MultiplayerRoom(
    val id: String,
    val hostName: String,
    val gameName: String,
    val romVersionName: String,
    val gameCrc: String,
    val coreName: String,
    val coreVersion: String = "",
    val frontend: String = "",
    val consoleId: String,
    val country: String,
    val ip: String,
    val port: Int,
    val mitmIp: String = "",
    val mitmPort: Int = 55435,
    val mitmSession: String = "",
    val hostMethod: Int = 0,
    val hasPassword: Boolean,
    val hasSpectatePassword: Boolean = false,
    val connectable: Boolean = true,
    val isLan: Boolean = false,
    val romTransferPort: Int = 0,
    val protocol: MultiplayerProtocol = MultiplayerProtocol.RETROARCH,
    val kailleraGameId: Int = 0,
    val romTransferToken: String = "",
    val pingMs: Int? = null,
)

data class MultiplayerRoomConnectionTarget(
    val host: String,
    val port: Int,
    val usesRelay: Boolean,
)

enum class CatalogCrcVerification {
    EXACT_MATCH,
    MISMATCH,
    UNVERIFIED,
}

data class CatalogRomMatch(
    val consoleId: String,
    val title: String,
    val filename: String,
    val downloadUrl: String,
    val isDirectFromHost: Boolean = false,
    val romTransferToken: String = "",
    val romsetWarning: String? = null,
    val crcVerification: CatalogCrcVerification = CatalogCrcVerification.UNVERIFIED,
    val verifiedCrcHex: String = "",
    val expectedRoomCrcHex: String = "",
)

data class LocalRoomResolution(
    val match: LocalGameMatch?,
    val mismatchedLocalGame: Game? = null,
    val mismatchedLocalCrcHex: String = "",
    val expectedRoomCrcHex: String = "",
)

data class RomDownloadProgress(
    val filename: String,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val status: String,
    val error: String? = null,
) {
    val percent: Int
        get() =
            if (totalBytes > 0L) {
                ((bytesDownloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
            } else {
                0
            }
}

object MultiplayerRomSyncManager {
    private const val LAN_DISCOVERY_PORT = 55436
    private const val PREF_KEY_DOWNLOADED_ROM_ALIASES = "hub_mp_downloaded_rom_aliases"
    private val ROM_EXTENSION =
        Regex(
            "\\.(zip|7z|nds|gba|gbc|gb|nes|sfc|smc|md|gen|smd|n64|z64|v64|sms|gg|pce|a26|a78|lnx|ngp|ngc|ws|wsc|3ds|bin|cue|iso|chd|cso|pbp|dosz)$",
            RegexOption.IGNORE_CASE,
        )
    private val NAME_SEPARATORS = Regex("[^a-z0-9]+")

    @Volatile
    private var appContext: Context? = null
    private val aliasesLoaded = AtomicBoolean(false)
    private val downloadedAliasesByRoomKey = ConcurrentHashMap<String, MutableSet<String>>()

    private fun aliasesForRoomKey(key: String): MutableSet<String> {
        downloadedAliasesByRoomKey[key]?.let { return it }
        val candidate = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
        // ConcurrentMap.putIfAbsent is available before API 24. Always use the
        // winning set so simultaneous downloads cannot lose each other's aliases.
        return downloadedAliasesByRoomKey.putIfAbsent(key, candidate) ?: candidate
    }

    private fun ensureAliasesLoaded(context: Context?) {
        val ctx = (context ?: appContext)?.applicationContext ?: return
        appContext = ctx
        if (!aliasesLoaded.compareAndSet(false, true)) return
        runCatching {
            val raw =
                SharedPreferencesHelper.getSharedPreferences(ctx)
                    .getString(PREF_KEY_DOWNLOADED_ROM_ALIASES, null)
                    ?.trim()
                    .orEmpty()
            if (raw.isEmpty()) return@runCatching
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val roomKey = keys.next()
                val arr = obj.optJSONArray(roomKey) ?: continue
                val set = aliasesForRoomKey(roomKey)
                for (i in 0 until arr.length()) {
                    val alias = arr.optString(i, "").trim()
                    if (alias.isNotEmpty()) set.add(alias)
                }
            }
        }
    }

    private fun persistAliases(context: Context?) {
        val ctx = (context ?: appContext)?.applicationContext ?: return
        runCatching {
            val obj = JSONObject()
            for ((roomKey, aliases) in downloadedAliasesByRoomKey) {
                val arr = JSONArray()
                for (alias in aliases) {
                    arr.put(alias)
                }
                obj.put(roomKey, arr)
            }
            SharedPreferencesHelper.getSharedPreferences(ctx)
                .edit()
                .putString(PREF_KEY_DOWNLOADED_ROM_ALIASES, obj.toString())
                .commit()
        }
    }

    private fun buildRoomAliasKeys(room: MultiplayerRoom): List<String> {
        val sys = matchingSystemKey(room.consoleId)
        val primaryBase = normalizeBaseTitle(room.romVersionName.ifBlank { room.gameName })
        val altBase = normalizeBaseTitle(room.gameName)
        val keys = ArrayList<String>(2)
        if (primaryBase.isNotBlank()) keys += "$sys|$primaryBase"
        if (altBase.isNotBlank() && altBase != primaryBase) keys += "$sys|$altBase"
        return keys
    }

    private fun getDownloadedAliasesForRoom(room: MultiplayerRoom): Set<String> {
        ensureAliasesLoaded(null)
        val keys = buildRoomAliasKeys(room)
        if (keys.isEmpty()) return emptySet()
        val result = HashSet<String>()
        for (key in keys) {
            downloadedAliasesByRoomKey[key]?.let { result.addAll(it) }
        }
        return result
    }

    /**
     * Records a downloaded ROM's filename and catalog title against [room] so MAME shortnames
     * (e.g. `dino.zip`) and region variants match immediately after download and across restarts.
     */
    fun recordDownloadedRomForRoom(
        room: MultiplayerRoom,
        filename: String,
        title: String,
        context: Context? = null,
    ) {
        ensureAliasesLoaded(context)
        val aliases =
            listOf(
                normalizeName(filename),
                normalizeBaseTitle(filename),
                normalizeName(title),
                normalizeBaseTitle(title),
            ).filter { it.isNotBlank() }
        if (aliases.isEmpty()) return
        val keys = buildRoomAliasKeys(room)
        if (keys.isEmpty()) return
        for (key in keys) {
            val set = aliasesForRoomKey(key)
            set.addAll(aliases)
        }
        persistAliases(context)
    }

    /**
     * Checks whether [filename] is already present inside the user's writable SAF console folder.
     */
    fun hasLocalFileInConsoleFolder(
        context: Context,
        consoleId: String,
        filename: String,
    ): Boolean {
        if (filename.isBlank() || '/' in filename || '\\' in filename) return false
        return runCatching {
            val dir = HubConfigManager.resolveWritableConsoleDir(context, consoleId) ?: return false
            dir.findFile(filename) != null
        }.getOrDefault(false)
    }

    /**
     * Fetches live rooms from the selected server preset (RetroArch public lobby API for Internet
     * presets, or local Wi-Fi UDP broadcast discovery for [MultiplayerServerPreset.LOCAL_LAN]).
     */
    suspend fun fetchRooms(
        server: MultiplayerServerPreset,
        context: Context? = null,
    ): Result<List<MultiplayerRoom>> =
        withContext(Dispatchers.IO) {
            ensureAliasesLoaded(context)
            if (server.isLan) {
                val lanRooms = discoverLanRooms(context)
                return@withContext Result.success(lanRooms.distinctBy { it.id })
            }
            if (server == MultiplayerServerPreset.KAILLERA_SOUTH_AMERICA) {
                return@withContext KailleraDirectoryClient.fetchActiveRooms(KailleraDirectoryClient.RegionFilter.SOUTH_AMERICA)
            }
            if (server == MultiplayerServerPreset.KAILLERA_PUBLIC) {
                return@withContext KailleraDirectoryClient.fetchActiveRooms(KailleraDirectoryClient.RegionFilter.AMERICAS_EUROPE)
            }
            if (server == MultiplayerServerPreset.KAILLERA_EUROPE) {
                return@withContext KailleraDirectoryClient.fetchActiveRooms(KailleraDirectoryClient.RegionFilter.EUROPE)
            }
            if (server == MultiplayerServerPreset.KAILLERA_ASIA) {
                return@withContext KailleraDirectoryClient.fetchActiveRooms(KailleraDirectoryClient.RegionFilter.ASIA)
            }
            if (server == MultiplayerServerPreset.KAILLERA_ALL) {
                return@withContext KailleraDirectoryClient.fetchActiveRooms(KailleraDirectoryClient.RegionFilter.ALL)
            }
            if (server == MultiplayerServerPreset.PPSSPP_EAHUB) {
                return@withContext PpssppAdhocDirectoryClient.fetchEaHubRooms()
            }
            if (server == MultiplayerServerPreset.PPSSPP_MGN) {
                return@withContext PpssppAdhocDirectoryClient.fetchMgnRooms()
            }
            if (server == MultiplayerServerPreset.PPSSPP_BRASIL) {
                return@withContext PpssppAdhocDirectoryClient.fetchBrazilAdhocRelays()
            }
            if (
                server == MultiplayerServerPreset.PPSSPP_SPRAWL_BRASIL ||
                server == MultiplayerServerPreset.PPSSPP_NT_ARENA_BRASIL ||
                server == MultiplayerServerPreset.PPSSPP_SOCOM ||
                server == MultiplayerServerPreset.PPSSPP_PSI_HATE ||
                server == MultiplayerServerPreset.PPSSPP_ARENA_ANYWHERE ||
                server == MultiplayerServerPreset.PPSSPP_GAMES_NEXUS
            ) {
                return@withContext PpssppAdhocDirectoryClient.fetchPresetRelayRoom(server)
            }
            if (server == MultiplayerServerPreset.DIRECT_IP) {
                val host = context?.let { HubConfigManager.getCustomDirectHost(it) }.orEmpty()
                val port = context?.let { HubConfigManager.getCustomDirectPort(it) } ?: 55435
                return@withContext if (host.isBlank()) {
                    Result.success(emptyList())
                } else {
                    Result.success(
                        listOf(
                            MultiplayerRoom(
                                id = "direct_${host}_$port",
                                hostName = "Conexão Direta ($host:$port)",
                                gameName = "Conectar ao servidor $host:$port",
                                romVersionName = "",
                                gameCrc = "",
                                coreName = "RetroArch Netplay",
                                consoleId = "",
                                country = "IP",
                                ip = host,
                                port = port,
                                hasPassword = false,
                                connectable = true,
                                isLan = false,
                                protocol = MultiplayerProtocol.RETROARCH,
                            ),
                        ),
                    )
                }
            }
            try {
                val resolvedRelayIps =
                    if (server != MultiplayerServerPreset.GLOBAL_ALL && server.relayHost.isNotBlank()) {
                        runCatching {
                            InetAddress.getAllByName(server.relayHost).mapNotNull { it.hostAddress }.toSet()
                        }.getOrDefault(emptySet())
                    } else {
                        emptySet()
                    }
                val conn =
                    (URL(server.lobbyListUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 10_000
                        readTimeout = 12_000
                        setRequestProperty("User-Agent", "RetroArch/1.19.1")
                        setRequestProperty("Accept", "application/json")
                    }
                val body =
                    try {
                        if (conn.responseCode !in 200..299) {
                            throw IllegalStateException("Servidor respondeu HTTP ${conn.responseCode}")
                        }
                        conn.inputStream.use {
                            String(it.readBoundedBytes(8L * 1024L * 1024L), Charsets.UTF_8)
                        }
                    } finally {
                        conn.disconnect()
                    }
                currentCoroutineContext().ensureActive()
                val publicRooms = parseRetroArchLobbyJson(body, server, resolvedRelayIps)
                Result.success(publicRooms.distinctBy { it.id })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            }
        }

    private fun JSONObject.optCleanString(
        key: String,
        fallback: String = "",
    ): String {
        if (isNull(key)) return fallback
        val v = optString(key, "").trim()
        return if (v.isEmpty() || v.equals("null", ignoreCase = true)) fallback else v
    }

    private fun JSONObject.optFlag(
        key: String,
        defaultValue: Boolean = false,
    ): Boolean {
        if (isNull(key)) return defaultValue
        val raw = opt(key)
        return when (raw) {
            is Boolean -> raw
            is Number -> raw.toInt() != 0
            is String -> raw.equals("true", ignoreCase = true) || raw == "1"
            else -> defaultValue
        }
    }

    private fun parseRetroArchLobbyJson(
        jsonText: String,
        server: MultiplayerServerPreset,
        resolvedRelayIps: Set<String>,
    ): List<MultiplayerRoom> {
        val arr = JSONArray(jsonText)
        val rooms = mutableListOf<MultiplayerRoom>()
        for (i in 0 until arr.length()) {
            val wrapper = arr.optJSONObject(i) ?: continue
            val fields = wrapper.optJSONObject("fields") ?: wrapper
            val gameName = fields.optCleanString("game_name")
            val coreName = fields.optCleanString("core_name")
            if (gameName.isBlank()) continue
            val consoleId = inferConsoleIdFromCore(coreName)
            val connectable = fields.optFlag("connectable", true)
            val hasPassword = fields.optFlag("has_password", false)
            val hasSpectatePassword = fields.optFlag("has_spectate_password", false)
            rooms +=
                MultiplayerRoom(
                    id = wrapper.optCleanString("pk", fields.optCleanString("id", "${i}_${gameName.hashCode()}")),
                    hostName = fields.optCleanString("username", "Jogador"),
                    gameName = gameName,
                    romVersionName = gameName,
                    gameCrc = fields.optCleanString("game_crc"),
                    coreName = coreName,
                    coreVersion = fields.optCleanString("core_version"),
                    frontend = fields.optCleanString("frontend"),
                    consoleId = consoleId,
                    country = fields.optCleanString("country", "--"),
                    ip = fields.optCleanString("ip"),
                    port = fields.optInt("port", 55435),
                    mitmIp = fields.optCleanString("mitm_ip"),
                    mitmPort = fields.optInt("mitm_port", 55435),
                    mitmSession = fields.optCleanString("mitm_session"),
                    hostMethod = fields.optInt("host_method", 0),
                    hasPassword = hasPassword,
                    hasSpectatePassword = hasSpectatePassword,
                    connectable = connectable,
                    isLan = false,
                )
        }
        val regionCountries =
            when (server) {
                MultiplayerServerPreset.DEFAULT_SAO_PAULO ->
                    setOf("br", "ar", "cl", "co", "pe", "uy", "py", "ec", "ve", "bo")
                MultiplayerServerPreset.RETROARCH_SOUTH_AMERICA_ALL ->
                    setOf(
                        "br", "ar", "cl", "co", "pe", "uy", "py", "ec", "ve", "bo",
                        "mx", "cr", "pa", "do", "gt", "sv", "hn", "ni", "pr",
                    )
                MultiplayerServerPreset.SECONDARY_USA ->
                    setOf("us", "ca", "mx")
                MultiplayerServerPreset.SECONDARY_EUROPE ->
                    setOf("es", "pt", "fr", "de", "gb", "uk", "it", "nl", "pl", "se", "no", "fi", "be", "ch", "at", "ie", "cz", "ro", "gr")
                MultiplayerServerPreset.SECONDARY_ASIA ->
                    setOf("jp", "kr", "cn", "sg", "tw", "hk", "th", "vn", "my", "id", "ph", "au", "nz", "in")
                else -> emptySet()
            }
        val filtered =
            rooms
                .distinctBy { it.id }
                .filter { connectionTargetForRoom(it) != null }
                .filter { room ->
                    when (server) {
                        MultiplayerServerPreset.GLOBAL_ALL -> true
                        MultiplayerServerPreset.LOCAL_LAN -> false
                        else -> {
                            val matchesRelay =
                                resolvedRelayIps.isNotEmpty() && room.mitmIp in resolvedRelayIps
                            val matchesRegion =
                                room.country.lowercase(Locale.ROOT) in regionCountries
                            if (room.mitmIp.isNotBlank() && resolvedRelayIps.isNotEmpty()) {
                                matchesRelay || matchesRegion
                            } else {
                                matchesRegion
                            }
                        }
                    }
                }
        return filtered
            .sortedWith(
                compareBy<MultiplayerRoom> { it.hasPassword || it.hasSpectatePassword }
                    .thenBy { it.mitmSession.isBlank() }
                    .thenBy { it.country.lowercase(Locale.ROOT) },
            )
            .take(50)
    }

    /** A relay address without its session is not a direct game server. */
    fun connectionTargetForRoom(room: MultiplayerRoom): MultiplayerRoomConnectionTarget? {
        fun isRoutableHost(host: String): Boolean {
            val h = host.trim()
            return h.isNotBlank() && h != "0.0.0.0" && h != "::"
        }
        if (room.protocol == MultiplayerProtocol.RETROARCH && (room.hostMethod == 3 || room.mitmSession.isNotBlank())) {
            return if (room.mitmSession.isNotBlank() && isRoutableHost(room.mitmIp) && room.mitmPort in 1..65535) {
                MultiplayerRoomConnectionTarget(room.mitmIp.trim(), room.mitmPort, usesRelay = true)
            } else {
                null
            }
        }
        return if (room.connectable && isRoutableHost(room.ip) && room.port in 1..65535) {
            MultiplayerRoomConnectionTarget(room.ip.trim(), room.port, usesRelay = false)
        } else {
            null
        }
    }

    /** Lobby cores can support more than one system (Genesis Plus GX, Gambatte, etc.). */
    private fun matchingSystemKeysForRoom(room: MultiplayerRoom): Set<String> {
        if (room.protocol != MultiplayerProtocol.RETROARCH || room.isLan) {
            return setOf(matchingSystemKey(room.consoleId))
        }
        val compatible = GameSystem.all().filter {
            MultiplayerCoreResolver.resolveCoreForRoom(it, room.coreName) != null
        }.mapTo(HashSet()) { matchingSystemKey(it.id.dbname) }
        return compatible.ifEmpty {
            room.consoleId.takeIf { it.isNotBlank() }?.let { setOf(matchingSystemKey(it)) } ?: emptySet()
        }
    }

    fun hasSupportedRoomCore(room: MultiplayerRoom, supportedAbis: Set<String>? = null): Boolean =
        room.protocol != MultiplayerProtocol.RETROARCH || GameSystem.all().any { system ->
            val config = MultiplayerCoreResolver.resolveCoreForRoom(system, room.coreName)
            config != null && (supportedAbis == null || config.supportedOnlyArchitectures?.any { it in supportedAbis } != false)
        }

    fun supportsRoomCoreForGame(room: MultiplayerRoom, game: Game, supportedAbis: Set<String>? = null): Boolean =
        room.protocol != MultiplayerProtocol.RETROARCH || runCatching {
            val config = MultiplayerCoreResolver.resolveCoreForRoom(GameSystem.findById(game.systemId), room.coreName)
            config != null && (supportedAbis == null || config.supportedOnlyArchitectures?.any { it in supportedAbis } != false)
        }.getOrDefault(false)

    /**
     * Measures TCP connect RTT in milliseconds to [host]:[port], returning `null` on timeout or error.
     */
    suspend fun measureTcpPingMs(
        host: String,
        port: Int,
        timeoutMs: Int = 1200,
    ): Int? =
        withContext(Dispatchers.IO) {
            val trimmedHost = host.trim()
            if (trimmedHost.isBlank() || port !in 1..65535) return@withContext null
            val boundedTimeout = timeoutMs.coerceIn(100, 10_000)
            val socket = Socket()
            try {
                val startNs = System.nanoTime()
                socket.connect(InetSocketAddress(trimmedHost, port), boundedTimeout)
                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).toInt()
                elapsedMs.coerceAtLeast(1)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            } finally {
                runCatching { socket.close() }
            }
        }

    /**
     * Probes TCP ping for [rooms] without an existing [MultiplayerRoom.pingMs], deduplicating
     * `(host, port)` targets and bounding concurrency to 8 sockets at a time.
     */
    suspend fun measureRoomPings(
        rooms: List<MultiplayerRoom>,
        timeoutMs: Int = 1200,
    ): Map<String, Int?> =
        withContext(Dispatchers.IO) {
            val result = LinkedHashMap<String, Int?>(rooms.size)
            val targetsByRoomId = LinkedHashMap<String, Pair<String, Int>>()
            val uniqueTargets = LinkedHashSet<Pair<String, Int>>()

            for (room in rooms) {
                if (room.pingMs != null) {
                    result[room.id] = room.pingMs
                    continue
                }
                val target = connectionTargetForRoom(room)?.let { it.host to it.port }
                if (target != null) {
                    targetsByRoomId[room.id] = target
                    uniqueTargets += target
                } else {
                    result[room.id] = null
                }
            }

            if (uniqueTargets.isEmpty()) return@withContext result

            val semaphore = Semaphore(8)
            val pingByTarget =
                coroutineScope {
                    uniqueTargets.map { target ->
                        async {
                            semaphore.withPermit {
                                target to measureTcpPingMs(target.first, target.second, timeoutMs)
                            }
                        }
                    }.awaitAll().toMap()
                }

            for ((roomId, target) in targetsByRoomId) {
                result[roomId] = pingByTarget[target]
            }
            result
        }

    /**
     * Probes TCP ping for all [presets] with a non-blank [MultiplayerServerPreset.relayHost],
     * deduplicating `(relayHost, relayPort)` targets with bounded concurrency (max 8).
     */
    suspend fun measurePresetPings(
        presets: List<MultiplayerServerPreset>,
        timeoutMs: Int = 1200,
    ): Map<String, Int?> =
        withContext(Dispatchers.IO) {
            val targetsByPresetId = LinkedHashMap<String, Pair<String, Int>>()
            val uniqueTargets = LinkedHashSet<Pair<String, Int>>()

            for (preset in presets) {
                val host = preset.relayHost.trim()
                if (host.isNotBlank() && preset.relayPort in 1..65535) {
                    val target = host to preset.relayPort
                    targetsByPresetId[preset.id] = target
                    uniqueTargets += target
                }
            }

            if (uniqueTargets.isEmpty()) return@withContext emptyMap()

            val semaphore = Semaphore(8)
            val pingByTarget =
                coroutineScope {
                    uniqueTargets.map { target ->
                        async {
                            semaphore.withPermit {
                                target to measureTcpPingMs(target.first, target.second, timeoutMs)
                            }
                        }
                    }.awaitAll().toMap()
                }

            val result = LinkedHashMap<String, Int?>(targetsByPresetId.size)
            for ((presetId, target) in targetsByPresetId) {
                result[presetId] = pingByTarget[target]
            }
            result
        }

    private fun discoverLanRooms(context: Context? = null): List<MultiplayerRoom> {
        val found = mutableListOf<MultiplayerRoom>()
        var multicastLock: WifiManager.MulticastLock? = null
        try {
            if (context != null) {
                runCatching {
                    val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                    multicastLock =
                        wifi?.createMulticastLock("LemuroidLanDiscovery")?.apply {
                            setReferenceCounted(false)
                            acquire()
                        }
                }
            }
            runCatching {
                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    socket.soTimeout = 700
                    val probe = "LEMUROID_HUB_DISCOVER".toByteArray()
                    val broadcastTargets =
                        runCatching { LanDiscoveryHelper.getBroadcastAddresses() }
                            .getOrDefault(emptyList())
                            .ifEmpty { listOf(InetAddress.getByName("255.255.255.255")) }
                    for (target in broadcastTargets) {
                        runCatching {
                            val packet =
                                DatagramPacket(
                                    probe,
                                    probe.size,
                                    target,
                                    LAN_DISCOVERY_PORT,
                                )
                            socket.send(packet)
                        }
                    }

                    val buf = ByteArray(1024)
                    val deadline = System.currentTimeMillis() + 750L
                    while (System.currentTimeMillis() < deadline) {
                        val resp = DatagramPacket(buf, buf.size)
                        try {
                            socket.receive(resp)
                            val text = String(resp.data, 0, resp.length)
                            val obj = JSONObject(text)
                            val hostIp = resp.address.hostAddress.orEmpty()
                            val roomPort = obj.optInt("port", 55435)
                            val rawId = obj.optString("id", "lan")
                            found +=
                                MultiplayerRoom(
                                    id = "lan_${hostIp}_${roomPort}_$rawId",
                                    hostName = obj.optString("host", "Host LAN"),
                                    gameName = obj.optString("game", "Jogo LAN"),
                                    romVersionName = obj.optString("version", obj.optString("game", "")),
                                    gameCrc = obj.optString("crc", ""),
                                    coreName = obj.optString("core", "FBNeo"),
                                    consoleId = obj.optString("consoleId", "mame"),
                                    country = "LAN",
                                    ip = hostIp,
                                    port = roomPort,
                                    hasPassword = false,
                                    isLan = true,
                                    romTransferPort = obj.optInt("romPort", 0),
                                    romTransferToken = obj.optCleanString("romToken"),
                                )
                        } catch (_: SocketTimeoutException) {
                            break
                        } catch (_: JSONException) {
                            continue
                        } catch (_: Exception) {
                            break
                        }
                    }
                }
            }
            if (context != null) {
                runCatching {
                    found += LanDiscoveryHelper.discoverNsdRooms(context, 700L)
                }
            }
        } finally {
            runCatching {
                if (multicastLock?.isHeld == true) {
                    multicastLock?.release()
                }
            }
        }
        val merged = ArrayList<MultiplayerRoom>(found.size)
        val seenIds = HashSet<String>()
        val seenEndpoints = HashSet<String>()
        val ordered =
            found.sortedByDescending { room ->
                (if (room.romTransferToken.isNotBlank()) 2 else 0) +
                    (if (room.romTransferPort > 0) 1 else 0)
            }
        for (room in ordered) {
            val endpointKey =
                if (room.ip.isNotBlank() && room.port > 0) "${room.ip}:${room.port}" else ""
            if (room.id in seenIds) continue
            if (endpointKey.isNotEmpty() && endpointKey in seenEndpoints) continue
            seenIds += room.id
            if (endpointKey.isNotEmpty()) seenEndpoints += endpointKey
            merged += room
        }
        return merged
    }

    fun inferConsoleIdFromCore(coreName: String): String {
        val lower = coreName.lowercase(Locale.ROOT)
        return when {
            "fbneo" in lower || "fbalpha" in lower || "mame" in lower || "finalburn" in lower -> "mame"
            "snes" in lower || "bsnes" in lower || "mesen-s" in lower -> "snes"
            "fceumm" in lower || "nestopia" in lower || "mesen" in lower || "quicknes" in lower -> "nes"
            "genesis" in lower || "picodrive" in lower || "megadrive" in lower -> "md"
            "gearsystem" in lower -> "sms"
            "mgba" in lower || "vba" in lower || "gpsp" in lower -> "gba"
            "gambatte" in lower || "sameboy" in lower -> "gbc"
            "pcsx" in lower || "swanstation" in lower || "duckstation" in lower || "beetle psx" in lower -> "psx"
            "mupen" in lower || "parallel" in lower -> "n64"
            "ppsspp" in lower -> "psp"
            "desmume" in lower || "melonds" in lower || "noods" in lower || "dsperate" in lower -> "nds"
            "stella" in lower -> "atari2600"
            "dosbox" in lower -> "dos"
            "handy" in lower || "lynx" in lower -> "lynx"
            "prosystem" in lower -> "atari7800"
            lower == "race" || "neopop" in lower || "mednafen_ngp" in lower -> "ngp"
            "cygne" in lower || "wswan" in lower -> "ws"
            "citra" in lower -> "3ds"
            "pce" in lower || "mednafen_pce" in lower -> "pce"
            else -> ""
        }
    }

    /**
     * Finds a local candidate for [room], prioritizing exact 8-hex CRC32 match when [crcByUri]
     * is provided, followed by exact normalized name/title, recorded download aliases,
     * canonical base title + region, and same-system base-title fallback.
     */
    fun findMatchingLocalGameWithConfidence(
        localGames: List<Game>,
        room: MultiplayerRoom,
        crcByUri: Map<String, String> = emptyMap(),
    ): LocalGameMatch? {
        val roomSystemKeys = matchingSystemKeysForRoom(room)
        val sameSystem = localGames.filter { "" in roomSystemKeys || matchingSystemKey(it.systemId) in roomSystemKeys }
        fun validCrc(raw: String?): String? = raw?.trim()?.uppercase(Locale.ROOT)?.takeIf {
            it.length == 8 && it != "00000000" && it.all { ch -> ch in '0'..'9' || ch in 'A'..'F' }
        }
        val normalizedRoomCrc = validCrc(room.gameCrc)
        if (normalizedRoomCrc != null) {
            sameSystem.firstOrNull { validCrc(crcByUri[it.fileUri]) == normalizedRoomCrc }
                ?.let { return LocalGameMatch(it, LocalMatchConfidence.EXACT_CRC) }
        }
        // A known mismatch cannot become a match just because the title is identical.
        val nameCandidates = sameSystem.filter { game ->
            val localCrc = validCrc(crcByUri[game.fileUri])
            normalizedRoomCrc == null || localCrc == null || localCrc == normalizedRoomCrc
        }

        val rawRoom = room.romVersionName.ifBlank { room.gameName }
        val normRoom = normalizeName(rawRoom)
        val normGameName = normalizeName(room.gameName)
        val roomBase = normalizeBaseTitle(rawRoom)
        val roomRegion = extractCanonicalRegion(rawRoom)

        // 2. Exact normalized filename or title
        nameCandidates.firstOrNull { g ->
            val nf = normalizeName(g.fileName)
            val nt = normalizeName(g.title)
            (normRoom.isNotBlank() && (nf == normRoom || nt == normRoom)) ||
                (normGameName.isNotBlank() && (nf == normGameName || nt == normGameName))
        }?.let { return LocalGameMatch(it, LocalMatchConfidence.NAME_REGION) }

        // 2b. Downloaded room -> filename/title alias registry (e.g. MAME shortname dino.zip)
        val aliases = getDownloadedAliasesForRoom(room)
        if (aliases.isNotEmpty()) {
            nameCandidates.firstOrNull { g ->
                normalizeName(g.fileName) in aliases ||
                    normalizeBaseTitle(g.fileName) in aliases ||
                    normalizeName(g.title) in aliases ||
                    normalizeBaseTitle(g.title) in aliases
            }?.let { return LocalGameMatch(it, LocalMatchConfidence.NAME_REGION) }
        }

        // 3. Canonical base title + region match (e.g. "(USA)" <-> "(U)" or regionless local game)
        if (roomBase.isNotBlank()) {
            nameCandidates.firstOrNull { g ->
                val fBase = normalizeBaseTitle(g.fileName)
                val tBase = normalizeBaseTitle(g.title)
                val sameBase = fBase == roomBase || tBase == roomBase
                if (!sameBase) return@firstOrNull false
                val gReg = extractCanonicalRegion(g.fileName).ifBlank { extractCanonicalRegion(g.title) }
                roomRegion.isBlank() || gReg.isBlank() || roomRegion == gReg
            }?.let { return LocalGameMatch(it, LocalMatchConfidence.NAME_REGION) }

            // 4. Fallback: same-system base title match across region variants
            nameCandidates.firstOrNull { g ->
                normalizeBaseTitle(g.fileName) == roomBase || normalizeBaseTitle(g.title) == roomBase
            }?.let { return LocalGameMatch(it, LocalMatchConfidence.NAME_REGION) }
        }
        return null
    }

    /**
     * Finds a local candidate by system and complete filename. This does not verify the host CRC.
     */
    fun findMatchingLocalGame(
        localGames: List<Game>,
        room: MultiplayerRoom,
    ): Game? = findMatchingLocalGameWithConfidence(localGames, room)?.game

    /** Index once per library update, rather than scanning the library for every visible row. */
    fun matchingRoomIds(
        localGames: List<Game>,
        rooms: List<MultiplayerRoom>,
    ): Set<String> {
        val exactNames = HashSet<Pair<String, String>>(localGames.size * 2)
        val anyExactNames = HashSet<String>(localGames.size * 2)
        val baseRegionKeys = HashSet<Triple<String, String, String>>(localGames.size * 2)
        val baseNoRegionKeys = HashSet<Pair<String, String>>(localGames.size * 2)
        val baseOnlyKeys = HashSet<Pair<String, String>>(localGames.size * 2)
        val anyBaseOnlyKeys = HashSet<String>(localGames.size * 2)
        localGames.forEach { game ->
            val system = matchingSystemKey(game.systemId)
            val normFile = normalizeName(game.fileName)
            val normTitle = normalizeName(game.title)
            if (normFile.isNotBlank()) {
                exactNames.add(system to normFile)
                anyExactNames.add(normFile)
            }
            if (normTitle.isNotBlank()) {
                exactNames.add(system to normTitle)
                anyExactNames.add(normTitle)
            }
            val reg = extractCanonicalRegion(game.fileName).ifBlank { extractCanonicalRegion(game.title) }
            val fBase = normalizeBaseTitle(game.fileName)
            val tBase = normalizeBaseTitle(game.title)
            if (fBase.isNotBlank()) {
                baseOnlyKeys.add(system to fBase)
                anyBaseOnlyKeys.add(fBase)
                if (reg.isNotBlank()) {
                    baseRegionKeys.add(Triple(system, fBase, reg))
                } else {
                    baseNoRegionKeys.add(system to fBase)
                }
            }
            if (tBase.isNotBlank()) {
                baseOnlyKeys.add(system to tBase)
                anyBaseOnlyKeys.add(tBase)
                if (reg.isNotBlank()) {
                    baseRegionKeys.add(Triple(system, tBase, reg))
                } else {
                    baseNoRegionKeys.add(system to tBase)
                }
            }
        }
        return rooms.filter { room ->
            val raw = room.romVersionName.ifBlank { room.gameName }
            val normRaw = normalizeName(raw)
            val normGame = normalizeName(room.gameName)
            val aliases = getDownloadedAliasesForRoom(room)
            val base = normalizeBaseTitle(raw)
            val reg = extractCanonicalRegion(raw)

            fun matchesSystem(sys: String): Boolean {
                if (sys.isBlank()) {
                    if (normRaw.isNotBlank() && normRaw in anyExactNames) return true
                    if (normGame.isNotBlank() && normGame in anyExactNames) return true
                    if (aliases.any { it in anyExactNames || it in anyBaseOnlyKeys }) return true
                    return base.isNotBlank() && base in anyBaseOnlyKeys
                }

                if (normRaw.isNotBlank() && (sys to normRaw) in exactNames) return true
                if (normGame.isNotBlank() && (sys to normGame) in exactNames) return true
                if (aliases.any { (sys to it) in exactNames || (sys to it) in baseOnlyKeys }) return true
                if (base.isBlank()) return false
                return (reg.isNotBlank() && (Triple(sys, base, reg) in baseRegionKeys || (sys to base) in baseNoRegionKeys)) ||
                    (sys to base) in baseOnlyKeys
            }
            matchingSystemKeysForRoom(room).any(::matchesSystem)
        }.mapTo(HashSet()) { it.id }
    }

    fun normalizeValidCrc(raw: String?): String? =
        raw?.trim()?.removePrefix("0x")?.removePrefix("0X")?.uppercase(Locale.ROOT)?.takeIf {
            it.length == 8 && it != "00000000" && it.all { ch -> ch in '0'..'9' || ch in 'A'..'F' }
        }

    /**
     * Resolves a local game for [room], computing local CRC32 on title-matching candidates when
     * the room advertises a valid 8-hex CRC32 so mismatches are caught before launching the game.
     */
    suspend fun resolveVerifiedLocalGameForRoom(
        context: Context,
        localGames: List<Game>,
        room: MultiplayerRoom,
    ): LocalRoomResolution =
        withContext(Dispatchers.IO) {
            val expectedCrc = normalizeValidCrc(room.gameCrc)
            if (expectedCrc == null) {
                return@withContext LocalRoomResolution(
                    match = findMatchingLocalGameWithConfidence(localGames, room),
                )
            }
            val candidates = findLocalGameCandidates(localGames, room)
            if (candidates.isEmpty()) {
                return@withContext LocalRoomResolution(match = null, expectedRoomCrcHex = expectedCrc)
            }
            val crcByUri = HashMap<String, String>(candidates.size)
            var firstMismatchGame: Game? = null
            var firstMismatchCrc = ""
            for (game in candidates) {
                currentCoroutineContext().ensureActive()
                val isArcade = game.systemId.equals("fbneo", ignoreCase = true) ||
                    game.systemId.equals("mame2003plus", ignoreCase = true) ||
                    game.systemId.equals("mame", ignoreCase = true)
                val localCrc =
                    normalizeValidCrc(
                        LanDiscoveryHelper.computeRomCrc32Hex(
                            context = context,
                            fileUriString = game.fileUri,
                            isArcade = isArcade,
                        ),
                    )
                if (localCrc != null) {
                    crcByUri[game.fileUri] = localCrc
                    if (localCrc == expectedCrc) {
                        return@withContext LocalRoomResolution(
                            match = LocalGameMatch(game, LocalMatchConfidence.EXACT_CRC),
                            expectedRoomCrcHex = expectedCrc,
                        )
                    } else if (firstMismatchGame == null) {
                        firstMismatchGame = game
                        firstMismatchCrc = localCrc
                    }
                }
            }
            val fallbackMatch = findMatchingLocalGameWithConfidence(candidates, room, crcByUri)
            LocalRoomResolution(
                match = fallbackMatch,
                mismatchedLocalGame = if (fallbackMatch == null) firstMismatchGame else null,
                mismatchedLocalCrcHex = if (fallbackMatch == null) firstMismatchCrc else "",
                expectedRoomCrcHex = expectedCrc,
            )
        }

    private fun findLocalGameCandidates(
        localGames: List<Game>,
        room: MultiplayerRoom,
    ): List<Game> {
        val roomSystemKeys = matchingSystemKeysForRoom(room)
        val sameSystem = localGames.filter { "" in roomSystemKeys || matchingSystemKey(it.systemId) in roomSystemKeys }
        if (sameSystem.isEmpty()) return emptyList()
        val rawRoom = room.romVersionName.ifBlank { room.gameName }
        val normRoom = normalizeName(rawRoom)
        val normGameName = normalizeName(room.gameName)
        val roomBase = normalizeBaseTitle(rawRoom)
        val aliases = getDownloadedAliasesForRoom(room)
        return sameSystem.filter { g ->
            val nf = normalizeName(g.fileName)
            val nt = normalizeName(g.title)
            val fb = normalizeBaseTitle(g.fileName)
            val tb = normalizeBaseTitle(g.title)
            (normRoom.isNotBlank() && (nf == normRoom || nt == normRoom)) ||
                (normGameName.isNotBlank() && (nf == normGameName || nt == normGameName)) ||
                (aliases.isNotEmpty() && (nf in aliases || fb in aliases || nt in aliases || tb in aliases)) ||
                (roomBase.isNotBlank() && (fb == roomBase || tb == roomBase))
        }
    }

    /**
     * Resolves a downloadable ROM for [room]:
     * 1. For VideoGame LAN rooms that expose a direct ROM transfer port, downloads byte-for-byte from the Host.
     * 2. For public RetroArch rooms (whose protocol never transmits ROMs), streams the bundled Locadora
     *    columnar JSON catalog (`assets/locadoura/data/`) with O(1) RAM, ranks candidate versions, and
     *    verifies the remote ROM's CRC32 BEFORE downloading when the room advertises a valid CRC32.
     */
    suspend fun findCatalogMatch(
        context: Context,
        room: MultiplayerRoom,
        alreadyPresentMismatchedFilenames: Set<String> = emptySet(),
        alreadyPresentMismatchCrcHex: String = "",
    ): CatalogRomMatch? =
        withContext(Dispatchers.IO) {
            val expectedCrc = normalizeValidCrc(room.gameCrc).orEmpty()
            if (room.isLan && room.romTransferPort > 0 && room.ip.isNotBlank()) {
                val rawName = room.romVersionName.ifBlank { "${room.gameName}.zip" }
                val safeFilename =
                    rawName
                        .substringAfterLast('/')
                        .substringAfterLast('\\')
                        .replace(Regex("[^a-zA-Z0-9._()\\- \\[\\]!+]"), "_")
                        .ifBlank { "lan_game.zip" }
                return@withContext CatalogRomMatch(
                    consoleId = room.consoleId.ifBlank { "mame" },
                    title = room.gameName.ifBlank { safeFilename },
                    filename = safeFilename,
                    downloadUrl = "http://${room.ip}:${room.romTransferPort}/rom",
                    isDirectFromHost = true,
                    romTransferToken = room.romTransferToken,
                    // Advertising a host file is not a measurement of its current contents.
                    crcVerification = CatalogCrcVerification.UNVERIFIED,
                    verifiedCrcHex = "",
                    expectedRoomCrcHex = expectedCrc,
                )
            }

            val catalogConsoleId = mapSystemToCatalogId(room.consoleId)
            val candidateConsoles =
                when {
                    catalogConsoleId == "gbc" -> listOf("gbc", "gb")
                    catalogConsoleId.isBlank() ->
                        listOf("mame", "snes", "nes", "megadrive", "gba", "n64", "gbc", "gb", "nds", "mastersystem", "atari2600")
                    else -> listOf(catalogConsoleId)
                }

            val coroutineContext = currentCoroutineContext()
            val allCandidates = ArrayList<CatalogRomMatch>(12)
            for (candConsole in candidateConsoles) {
                val dataFile =
                    if (candConsole == "mame") {
                        "locadoura/data/games.json"
                    } else {
                        "locadoura/data/consoles/$candConsole.json"
                    }
                val candidates =
                    runCatching {
                        context.assets.open(dataFile).bufferedReader().use { reader ->
                            findCatalogCandidatesInJsonStream(
                                reader = reader,
                                candConsole = candConsole,
                                room = room,
                                maxCandidates = 8,
                                checkActive = { coroutineContext.ensureActive() },
                            )
                        }
                    }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyList())
                allCandidates.addAll(candidates)
                if (allCandidates.size >= 8) break
            }
            if (allCandidates.isEmpty()) return@withContext null

            val normalizedExcluded =
                alreadyPresentMismatchedFilenames
                    .flatMap { listOf(it.trim().lowercase(Locale.ROOT), normalizeName(it)) }
                    .filter { it.isNotBlank() }
                    .toSet()
            val filteredCandidates =
                if (normalizedExcluded.isEmpty()) {
                    allCandidates
                } else {
                    allCandidates.filterNot { cand ->
                        val fn = cand.filename.trim().lowercase(Locale.ROOT)
                        fn in normalizedExcluded ||
                            normalizeName(cand.filename) in normalizedExcluded ||
                            hasLocalFileInConsoleFolder(context, cand.consoleId, cand.filename)
                    }
                }
            if (filteredCandidates.isEmpty()) {
                // Every catalog candidate is already present locally with a known mismatched CRC:
                // never offer to re-download the exact same file in an infinite loop.
                val existing = allCandidates.first()
                return@withContext existing.copy(
                    crcVerification = CatalogCrcVerification.MISMATCH,
                    verifiedCrcHex = normalizeValidCrc(alreadyPresentMismatchCrcHex).orEmpty(),
                    expectedRoomCrcHex = expectedCrc,
                )
            }

            val isArcade = catalogConsoleId == "mame"
            resolveBestCatalogMatchByCrc(
                room = room,
                candidates = filteredCandidates,
                crcProbe = { candidate ->
                    probeRemoteRomCrc32Hex(
                        downloadUrl = candidate.downloadUrl,
                        isArcade = isArcade || mapSystemToCatalogId(candidate.consoleId) == "mame",
                    )
                },
            )
        }

    /**
     * Probes top catalog [candidates] against [room.gameCrc] using [crcProbe] BEFORE downloading:
     * - Returns the first candidate with `EXACT_MATCH` when found.
     * - Returns the top candidate marked `MISMATCH` if probed candidates all have a known different CRC32.
     * - Returns the top candidate marked `UNVERIFIED` when the room has no CRC32 or probing failed.
     */
    suspend fun resolveBestCatalogMatchByCrc(
        room: MultiplayerRoom,
        candidates: List<CatalogRomMatch>,
        crcProbe: suspend (CatalogRomMatch) -> String?,
    ): CatalogRomMatch? {
        if (candidates.isEmpty()) return null
        val expectedCrc = normalizeValidCrc(room.gameCrc)
            ?: return candidates.first().copy(
                crcVerification = CatalogCrcVerification.UNVERIFIED,
                verifiedCrcHex = "",
                expectedRoomCrcHex = "",
            )

        val toProbe = candidates.distinctBy { it.downloadUrl }.take(6)
        val semaphore = Semaphore(4)
        val probedResults =
            coroutineScope {
                toProbe.map { candidate ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            val probed = runCatching { normalizeValidCrc(crcProbe(candidate)) }
                                .onFailure { if (it is CancellationException) throw it }
                                .getOrNull()
                            candidate to probed
                        }
                    }
                }.awaitAll()
            }

        probedResults.firstOrNull { (_, probed) -> probed == expectedCrc }?.let { (exact, probed) ->
            return exact.copy(
                crcVerification = CatalogCrcVerification.EXACT_MATCH,
                verifiedCrcHex = probed.orEmpty(),
                expectedRoomCrcHex = expectedCrc,
            )
        }

        // Unprobed/failed candidates are unknown, not evidence that the catalog has no exact ROM.
        val unknownCandidate = probedResults.firstOrNull { it.second == null }?.first
            ?: candidates.distinctBy { it.downloadUrl }.drop(toProbe.size).firstOrNull()
        if (unknownCandidate != null) {
            return unknownCandidate.copy(
                crcVerification = CatalogCrcVerification.UNVERIFIED,
                verifiedCrcHex = "", expectedRoomCrcHex = expectedCrc,
            )
        }
        val mismatch = probedResults.firstOrNull() ?: return null
        return mismatch.first.copy(
            crcVerification = CatalogCrcVerification.MISMATCH,
            verifiedCrcHex = mismatch.second.orEmpty(), expectedRoomCrcHex = expectedCrc,
        )
    }

    /**
     * Probes the CRC32 of a remote ROM URL without downloading the whole file:
     * - For non-arcade `.zip` files, fetches the ZIP Central Directory tail (`Range: bytes=-4096`)
     *   and, if needed, a larger bounded suffix. Only a complete central directory identifies the selected ROM.
     * - For uncompressed ROMs or Arcade `.zip` files hosted on `archive.org`, looks up the file's
     *   exact `crc32` from Archive.org's item metadata stream in O(1) RAM.
     */
    suspend fun probeRemoteRomCrc32Hex(
        downloadUrl: String,
        isArcade: Boolean,
        timeoutMs: Int = 4500,
    ): String? =
        withContext(Dispatchers.IO) {
            val trimmed = downloadUrl.trim()
            if (trimmed.isBlank()) return@withContext null
            resolveRemoteRomCrcIdentity(
                downloadUrl = trimmed, isArcade = isArcade,
                zipProbe = {
                    val tail = fetchHttpRangeBytes(trimmed, "bytes=-4096", timeoutMs, maxBytes = 4096)
                    val initial = tail?.let(::extractLargestRomCrcFromZipTail)
                    if (initial != null) initial else {
                        fetchHttpRangeBytes(trimmed, "bytes=-131072", timeoutMs, maxBytes = 131072)
                            ?.let(::extractLargestRomCrcFromZipTail)
                    }
                },
                fileProbe = { probeArchiveOrgFileCrc32Hex(trimmed, timeoutMs) },
            )
        }

    /** Container CRC and selected-ROM CRC are different identities; never interchange them. */
    internal suspend fun resolveRemoteRomCrcIdentity(
        downloadUrl: String,
        isArcade: Boolean,
        zipProbe: suspend () -> String?,
        fileProbe: suspend () -> String?,
    ): String? {
        val path = runCatching { URL(downloadUrl).path.lowercase(Locale.ROOT) }.getOrDefault("")
        if (!isArcade && path.endsWith(".zip")) return normalizeValidCrc(zipProbe())
        if (path.substringAfterLast('.', "") in setOf("cue", "m3u", "m3u8", "ccd", "gdi", "chd", "cso", "pbp")) return null
        return normalizeValidCrc(fileProbe())
    }

    private fun fetchHttpRangeBytes(
        urlStr: String,
        rangeHeader: String,
        timeoutMs: Int,
        maxBytes: Int,
    ): ByteArray? {
        var currentUrl = urlStr
        repeat(4) {
            var conn: HttpURLConnection? = null
            try {
                conn =
                    (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = false
                        connectTimeout = timeoutMs
                        readTimeout = timeoutMs
                        setRequestProperty("User-Agent", "LemuroidHub/1.0")
                        setRequestProperty("Range", rangeHeader)
                        setRequestProperty("Accept-Encoding", "identity")
                    }
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location")?.trim().orEmpty()
                    if (loc.isBlank()) return null
                    currentUrl = URL(URL(currentUrl), loc).toString()
                    return@repeat
                }
                if (code != 206 && code != 200) return null
                // If server ignored Range (HTTP 200) on a large file, only read if it's small or we asked for head bytes.
                if (code == 200 && rangeHeader.startsWith("bytes=-")) {
                    val contentLen = conn.contentLengthCompat
                    if (contentLen <= 0L || contentLen > maxBytes.toLong()) return null
                }
                return conn.inputStream.use { input ->
                    val out = java.io.ByteArrayOutputStream(minOf(maxBytes, 4096))
                    val buf = ByteArray(2048)
                    var total = 0
                    while (total < maxBytes) {
                        val toRead = minOf(buf.size, maxBytes - total)
                        val r = input.read(buf, 0, toRead)
                        if (r <= 0) break
                        out.write(buf, 0, r)
                        total += r
                    }
                    out.toByteArray()
                }
            } catch (_: Exception) {
                return null
            } finally {
                runCatching { conn?.disconnect() }
            }
        }
        return null
    }

    /**
     * Parses ZIP Central Directory File Headers (`PK\x01\x02`) from a tail byte buffer and returns
     * the 8-hex CRC32 of the largest non-ignored ROM entry (matching [LanDiscoveryHelper]).
     */
    internal fun extractLargestRomCrcFromZipTail(tailBytes: ByteArray): String? {
        // The EOCD must delimit the complete central directory. A partial suffix or first local
        // header cannot prove which member the frontend will load from a multi-entry archive.
        var eocd = tailBytes.size - 22
        while (eocd >= maxOf(0, tailBytes.size - 65557)) {
            if (readLeUInt32(tailBytes, eocd) == 0x06054B50L &&
                eocd + 22 + readLeUInt16(tailBytes, eocd + 20) == tailBytes.size
            ) break
            eocd--
        }
        if (eocd < maxOf(0, tailBytes.size - 65557)) return null
        val entries = readLeUInt16(tailBytes, eocd + 10)
        val directorySize = readLeUInt32(tailBytes, eocd + 12)
        if (readLeUInt16(tailBytes, eocd + 4) != 0 || readLeUInt16(tailBytes, eocd + 6) != 0 ||
            entries != readLeUInt16(tailBytes, eocd + 8) || entries == 65535 || directorySize > eocd.toLong()
        ) return null // Split/ZIP64/incomplete directories remain unknown.
        var offset = eocd - directorySize.toInt()
        var bestCrc: String? = null
        var bestSize = -1L
        repeat(entries) {
            if (offset + 46 > eocd || readLeUInt32(tailBytes, offset) != 0x02014B50L) return null
            val size = readLeUInt32(tailBytes, offset + 24)
            val nameLen = readLeUInt16(tailBytes, offset + 28)
            val end = offset + 46 + nameLen + readLeUInt16(tailBytes, offset + 30) + readLeUInt16(tailBytes, offset + 32)
            if (nameLen == 0 || end > eocd || size == 0xFFFFFFFFL) return null
            val name = String(tailBytes, offset + 46, nameLen, Charsets.UTF_8)
            if (name.substringAfterLast('.', "").lowercase(Locale.ROOT) in setOf("cue", "m3u", "m3u8", "ccd", "gdi", "chd", "cso", "pbp")) return null
            if (!isIgnoredCatalogZipEntry(name, name.endsWith("/")) && size > bestSize) {
                bestSize = size
                bestCrc = normalizeValidCrc(String.format(Locale.US, "%08X", readLeUInt32(tailBytes, offset + 16)))
            }
            offset = end
        }
        return if (offset == eocd) bestCrc else null
    }

    private fun isIgnoredCatalogZipEntry(
        name: String,
        isDirectory: Boolean,
    ): Boolean {
        if (isDirectory || name.contains("__MACOSX", ignoreCase = true)) return true
        val base = name.substringAfterLast('/')
        if (base.isBlank() || base.startsWith("._")) return true
        val ext = base.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in setOf("txt", "nfo", "png", "jpg", "jpeg", "gif", "xml", "md", "diz", "url", "pdf", "htm", "html", "cue", "m3u", "chd", "pbp")
    }

    private fun readLeUInt16(b: ByteArray, offset: Int): Int =
        (b[offset].toInt() and 0xFF) or ((b[offset + 1].toInt() and 0xFF) shl 8)

    private fun readLeUInt32(b: ByteArray, offset: Int): Long =
        (b[offset].toLong() and 0xFFL) or
            ((b[offset + 1].toLong() and 0xFFL) shl 8) or
            ((b[offset + 2].toLong() and 0xFFL) shl 16) or
            ((b[offset + 3].toLong() and 0xFFL) shl 24)

    private fun probeArchiveOrgFileCrc32Hex(
        downloadUrl: String,
        timeoutMs: Int,
    ): String? {
        val parsed = runCatching { URL(downloadUrl) }.getOrNull() ?: return null
        if (!parsed.host.equals("archive.org", ignoreCase = true) && !parsed.host.endsWith(".archive.org", ignoreCase = true)) {
            return null
        }
        val path = parsed.path.removePrefix("/")
        if (!path.startsWith("download/")) return null
        val rest = path.removePrefix("download/")
        val slashIdx = rest.indexOf('/')
        if (slashIdx <= 0 || slashIdx >= rest.lastIndex) return null
        val itemId = rest.substring(0, slashIdx)
        val encodedFilePath = rest.substring(slashIdx + 1)
        val targetFileName =
            runCatching { java.net.URLDecoder.decode(encodedFilePath, "UTF-8") }
                .getOrDefault(encodedFilePath)
                .removePrefix("/")

        var conn: HttpURLConnection? = null
        return try {
            conn =
                (URL("https://archive.org/metadata/$itemId/files").openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = timeoutMs
                    readTimeout = timeoutMs + 1500
                    setRequestProperty("User-Agent", "LemuroidHub/1.0")
                    setRequestProperty("Accept", "application/json")
                }
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                extractArchiveOrgFileCrcFromMetadata(reader, targetFileName)
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    internal fun extractArchiveOrgFileCrcFromMetadata(
        reader: Reader,
        targetFileName: String,
    ): String? {
        val cursor = StreamingJsonCursor(reader)
        cursor.skipWhitespace()
        if (!cursor.expect('{')) return null
        while (true) {
            cursor.skipWhitespace()
            val p = cursor.peekChar()
            if (p == -1 || p == '}'.code) break
            val key = cursor.readString()
            cursor.skipWhitespace()
            if (!cursor.expect(':')) break
            if (key == "result") {
                cursor.skipWhitespace()
                if (cursor.expect('[')) {
                    while (true) {
                        cursor.skipWhitespace()
                        val itemPeek = cursor.peekChar()
                        if (itemPeek == -1 || itemPeek == ']'.code) break
                        if (itemPeek == '{'.code) {
                            cursor.nextChar()
                            var name = ""
                            var crc32 = ""
                            while (true) {
                                cursor.skipWhitespace()
                                val fp = cursor.peekChar()
                                if (fp == -1 || fp == '}'.code) {
                                    if (fp == '}'.code) cursor.nextChar()
                                    break
                                }
                                val fKey = cursor.readString()
                                cursor.skipWhitespace()
                                if (!cursor.expect(':')) break
                                when (fKey) {
                                    "name" -> name = cursor.readScalarAsString()
                                    "crc32" -> crc32 = cursor.readScalarAsString()
                                    else -> cursor.skipValue()
                                }
                                cursor.skipWhitespace()
                                if (cursor.peekChar() == ','.code) cursor.nextChar()
                            }
                            if (name.equals(targetFileName, ignoreCase = true)) {
                                return normalizeValidCrc(crc32)
                            }
                        } else {
                            cursor.skipValue()
                        }
                        cursor.skipWhitespace()
                        if (cursor.peekChar() == ','.code) cursor.nextChar()
                    }
                }
                return null
            } else {
                cursor.skipValue()
            }
            cursor.skipWhitespace()
            if (cursor.peekChar() == ','.code) cursor.nextChar()
        }
        return null
    }

    /**
     * Streams a Locadora catalog JSON (`baseUrl`, `fields`, `games: [[...]]` or `[{...}]`) in O(1) memory,
     * returning the top candidate match (preserved for backwards compatibility).
     */
    fun findCatalogMatchInJsonStream(
        reader: Reader,
        candConsole: String,
        room: MultiplayerRoom,
        checkActive: () -> Unit = {},
    ): CatalogRomMatch? =
        findCatalogCandidatesInJsonStream(
            reader = reader,
            candConsole = candConsole,
            room = room,
            maxCandidates = 1,
            checkActive = checkActive,
        ).firstOrNull()

    /**
     * Streams a Locadora catalog JSON in O(1) memory and returns up to [maxCandidates] ranked
     * matches so pre-download CRC32 verification can pick the exact revision matching the room.
     */
    fun findCatalogCandidatesInJsonStream(
        reader: Reader,
        candConsole: String,
        room: MultiplayerRoom,
        maxCandidates: Int = 8,
        checkActive: () -> Unit = {},
    ): List<CatalogRomMatch> {
        val rawTarget = room.romVersionName.ifBlank { room.gameName }
        val targetNorm = normalizeName(rawTarget)
        val targetAltNorm = normalizeName(room.gameName)
        val targetBase = normalizeBaseTitle(rawTarget).ifBlank { normalizeBaseTitle(room.gameName) }
        val targetRegion = extractCanonicalRegion(rawTarget).ifBlank { extractCanonicalRegion(room.gameName) }
        val targetRevision = extractRevisionTag(rawTarget).ifBlank { extractRevisionTag(room.gameName) }
        val warning = buildRomsetWarning(candConsole, room)
        val limit = maxCandidates.coerceIn(1, 20)

        data class ScoredCandidate(
            val score: Int,
            val file: String,
            val rom: String,
            val title: String,
            val filename: String,
        )

        val cursor = StreamingJsonCursor(reader)
        cursor.skipWhitespace()
        if (!cursor.expect('{')) return emptyList()

        var baseUrl = ""
        var fileIdx = -1
        var titleIdx = -1
        var nameIdx = -1
        var romIdx = -1
        var cloneOfIdx = -1

        val topCandidates = ArrayList<ScoredCandidate>(limit + 1)

        fun insertCandidate(cand: ScoredCandidate) {
            val insertIdx = topCandidates.indexOfFirst { cand.score > it.score }
            if (insertIdx >= 0) {
                topCandidates.add(insertIdx, cand)
                if (topCandidates.size > limit) {
                    topCandidates.removeAt(topCandidates.lastIndex)
                }
            } else if (topCandidates.size < limit) {
                topCandidates.add(cand)
            }
        }

        while (true) {
            cursor.skipWhitespace()
            val peek = cursor.peekChar()
            if (peek == -1 || peek == '}'.code) {
                if (peek == '}'.code) cursor.nextChar()
                break
            }
            val key = cursor.readString()
            cursor.skipWhitespace()
            if (!cursor.expect(':')) break

            when (key) {
                "baseUrl" -> baseUrl = cursor.readScalarAsString()
                "fields" -> {
                    val fields = cursor.readStringArray()
                    fileIdx = fields.indexOfFirst { it.equals("file", ignoreCase = true) }
                    titleIdx = fields.indexOfFirst { it.equals("title", ignoreCase = true) }
                    nameIdx = fields.indexOfFirst { it.equals("name", ignoreCase = true) }
                    romIdx = fields.indexOfFirst { it.equals("rom", ignoreCase = true) }
                    cloneOfIdx = fields.indexOfFirst { it.equals("cloneof", ignoreCase = true) }
                }
                "games" -> {
                    cursor.skipWhitespace()
                    if (cursor.expect('[')) {
                        var rowCount = 0
                        while (true) {
                            cursor.skipWhitespace()
                            val rowPeek = cursor.peekChar()
                            if (rowPeek == -1 || rowPeek == ']'.code) {
                                if (rowPeek == ']'.code) cursor.nextChar()
                                break
                            }
                            if ((rowCount and 0x3FF) == 0) checkActive()
                            rowCount++

                            var file = ""
                            var rom = ""
                            var title = ""
                            var fallbackName = ""
                            var cloneOf = ""

                            if (rowPeek == '['.code) {
                                cursor.nextChar()
                                var col = 0
                                while (true) {
                                    cursor.skipWhitespace()
                                    val cPeek = cursor.peekChar()
                                    if (cPeek == -1 || cPeek == ']'.code) {
                                        if (cPeek == ']'.code) cursor.nextChar()
                                        break
                                    }
                                    when (col) {
                                        fileIdx -> file = cursor.readScalarAsString()
                                        romIdx -> rom = cursor.readScalarAsString()
                                        titleIdx -> title = cursor.readScalarAsString()
                                        nameIdx -> fallbackName = cursor.readScalarAsString()
                                        cloneOfIdx -> cloneOf = cursor.readScalarAsString()
                                        else -> cursor.skipValue()
                                    }
                                    col++
                                    cursor.skipWhitespace()
                                    if (cursor.peekChar() == ','.code) cursor.nextChar()
                                }
                            } else if (rowPeek == '{'.code) {
                                cursor.nextChar()
                                while (true) {
                                    cursor.skipWhitespace()
                                    val oPeek = cursor.peekChar()
                                    if (oPeek == -1 || oPeek == '}'.code) {
                                        if (oPeek == '}'.code) cursor.nextChar()
                                        break
                                    }
                                    val rowKey = cursor.readString()
                                    cursor.skipWhitespace()
                                    if (!cursor.expect(':')) break
                                    when (rowKey) {
                                        "file" -> file = cursor.readScalarAsString()
                                        "rom" -> rom = cursor.readScalarAsString()
                                        "title" -> title = cursor.readScalarAsString()
                                        "name" -> fallbackName = cursor.readScalarAsString()
                                        "cloneof" -> cloneOf = cursor.readScalarAsString()
                                        else -> cursor.skipValue()
                                    }
                                    cursor.skipWhitespace()
                                    if (cursor.peekChar() == ','.code) cursor.nextChar()
                                }
                            } else {
                                cursor.skipValue()
                            }

                            val resolvedTitle = title.ifBlank { fallbackName }
                            val isClone = cloneOf.isNotBlank()
                            val candidateName = file.ifBlank { if (rom.isNotBlank()) "$rom.zip" else resolvedTitle }
                            if (candidateName.isNotBlank()) {
                                val candFileNorm = normalizeName(candidateName)
                                val candTitleNorm = normalizeName(resolvedTitle)
                                val candRomNorm = normalizeName(rom)

                                var score = 0
                                if (
                                    (
                                        targetNorm.isNotBlank() &&
                                            (candFileNorm == targetNorm || candTitleNorm == targetNorm || candRomNorm == targetNorm)
                                    ) ||
                                    (
                                        targetAltNorm.isNotBlank() &&
                                            (candFileNorm == targetAltNorm || candTitleNorm == targetAltNorm || candRomNorm == targetAltNorm)
                                    )
                                ) {
                                    score = 100
                                } else if (targetBase.isNotBlank()) {
                                    val candBase = normalizeBaseTitle(resolvedTitle.ifBlank { candidateName })
                                    if (candBase == targetBase) {
                                        val candRegion =
                                            extractCanonicalRegion(candidateName).ifBlank { extractCanonicalRegion(resolvedTitle) }
                                        score =
                                            when {
                                                targetRegion.isNotBlank() && candRegion == targetRegion -> 92
                                                candRegion == "USA" || candRegion == "WORLD" -> 80
                                                candRegion == "EUR" -> 76
                                                else -> 72
                                            }
                                    }
                                }

                                if (score > 0) {
                                    val candRevision =
                                        extractRevisionTag(candidateName).ifBlank { extractRevisionTag(resolvedTitle) }
                                    if (targetRevision.isNotBlank()) {
                                        score += if (candRevision == targetRevision) 6 else -4
                                    } else if (candRevision.isNotBlank()) {
                                        score -= 1
                                    }
                                    if (candidateName.contains("[!]")) score += 3
                                    if (isNonStandardDump(candidateName) || isNonStandardDump(resolvedTitle)) score -= 12
                                    if (!isClone) score += 2
                                    if (score > 0) {
                                        val cleanFilename = candidateName.substringAfterLast('/').ifBlank { "${room.gameName}.zip" }
                                        insertCandidate(
                                            ScoredCandidate(
                                                score = score,
                                                file = file,
                                                rom = rom,
                                                title = resolvedTitle.ifBlank { cleanFilename },
                                                filename = cleanFilename,
                                            ),
                                        )
                                    }
                                }
                            }

                            cursor.skipWhitespace()
                            if (cursor.peekChar() == ','.code) cursor.nextChar()
                        }
                    } else {
                        cursor.skipValue()
                    }
                }
                else -> cursor.skipValue()
            }

            cursor.skipWhitespace()
            if (cursor.peekChar() == ','.code) cursor.nextChar()
        }

        checkActive()
        if (topCandidates.isEmpty()) return emptyList()
        return topCandidates.map { cand ->
            buildCatalogMatch(
                candConsole = candConsole,
                room = room,
                baseUrl = baseUrl,
                file = cand.file,
                rom = cand.rom,
                title = cand.title,
                filename = cand.filename,
                romsetWarning = warning,
            )
        }
    }

    private fun extractRevisionTag(raw: String): String {
        val m = Regex("\\((rev\\s*[a-z0-9.]+|v\\d+(?:\\.\\d+)*|prg\\s*\\d+)\\)", RegexOption.IGNORE_CASE).find(raw)
        return m?.groupValues?.getOrNull(1)?.lowercase(Locale.ROOT)?.replace(Regex("\\s+"), "") ?: ""
    }

    private fun isNonStandardDump(raw: String): Boolean {
        val lower = raw.lowercase(Locale.ROOT)
        return "(beta" in lower || "(proto" in lower || "(sample" in lower || "(demo" in lower ||
            "(hack" in lower || "(unl" in lower || "(pirate" in lower ||
            "[b" in lower || "[t" in lower || "[h" in lower || "[o" in lower
    }

    private fun buildCatalogMatch(
        candConsole: String,
        room: MultiplayerRoom,
        baseUrl: String,
        file: String,
        rom: String,
        title: String,
        filename: String,
        romsetWarning: String?,
    ): CatalogRomMatch {
        val url =
            if (candConsole == "mame" && rom.isNotBlank()) {
                baseUrl + URLEncoder.encode("$rom.zip", "UTF-8").replace("+", "%20")
            } else {
                val encodedPath =
                    file.split("/").joinToString("/") { part ->
                        URLEncoder.encode(part, "UTF-8").replace("+", "%20")
                    }
                baseUrl + encodedPath
            }
        return CatalogRomMatch(
            consoleId = if (candConsole == "gb") "gb" else room.consoleId.ifBlank { candConsole },
            title = title.ifBlank { filename },
            filename = filename,
            downloadUrl = url,
            isDirectFromHost = false,
            romsetWarning = romsetWarning,
        )
    }

    private fun buildRomsetWarning(
        candConsole: String,
        room: MultiplayerRoom,
    ): String? {
        if (candConsole != "mame") return null
        val consoleLower = room.consoleId.lowercase(Locale.ROOT)
        val coreLower = room.coreName.lowercase(Locale.ROOT)
        val hasMismatchRisk =
            "fbneo" in consoleLower ||
                "fbalpha" in consoleLower ||
                "mame2003" in consoleLower ||
                "fbneo" in coreLower ||
                "finalburn" in coreLower ||
                "fbalpha" in coreLower ||
                "fba" in coreLower ||
                "mame 2003" in coreLower ||
                "mame2003" in coreLower
        return if (hasMismatchRisk) {
            "Catálogo usa ROMset MAME 0.260; verifique compatibilidade com o núcleo da sala (${room.coreName})."
        } else {
            null
        }
    }

    /**
     * Downloads the host's exact ROM version directly into Lemuroid's global SAF console folder,
     * reporting live progress and scheduling a library rescan upon completion.
     */
    suspend fun downloadRomToGlobalFolder(
        context: Context,
        match: CatalogRomMatch,
        onProgress: (RomDownloadProgress) -> Unit,
    ): Result<String> =
        withContext(Dispatchers.IO) {
            var conn: HttpURLConnection? = null
            var partialFile: androidx.documentfile.provider.DocumentFile? = null
            var committed = false

            suspend fun report(progress: RomDownloadProgress) {
                withContext(Dispatchers.Main.immediate) { onProgress(progress) }
            }
            try {
                ensureAliasesLoaded(context)
                require(match.filename.isNotBlank() && '/' !in match.filename && '\\' !in match.filename) {
                    "Nome de arquivo inválido."
                }
                val targetDir =
                    HubConfigManager.resolveWritableConsoleDir(context, match.consoleId)
                        ?: return@withContext Result.failure(
                            IllegalStateException("Configure a pasta global de jogos na Tela Inicial antes de baixar."),
                        )

                if (targetDir.findFile(match.filename) != null) {
                    LibraryIndexScheduler.scheduleLibrarySync(context.applicationContext)
                    report(
                        RomDownloadProgress(
                            filename = match.filename,
                            bytesDownloaded = 1L,
                            totalBytes = 1L,
                            status = "Arquivo já existe na pasta! Atualizando biblioteca...",
                        ),
                    )
                    return@withContext Result.success(match.filename)
                }
                report(RomDownloadProgress(match.filename, 0L, 0L, "Conectando..."))
                val targetFile =
                    targetDir.createFile("application/octet-stream", ".${match.filename}.${System.nanoTime()}.part")
                        ?: return@withContext Result.failure(
                            IllegalStateException("Não foi possível criar ${match.filename} na pasta global."),
                        )

                partialFile = targetFile
                var total = 0L
                var downloaded = 0L
                var lastUpdate = 0L

                if (match.isDirectFromHost && match.romTransferToken.isNotBlank()) {
                    val parsedUrl = URL(match.downloadUrl)
                    val host = parsedUrl.host
                    val port = parsedUrl.port
                    require(host.isNotBlank() && port in 1..65535) {
                        "Endereço de transferência LAN inválido."
                    }
                    val stream =
                        context.contentResolver.openOutputStream(targetFile.uri)
                            ?: throw IllegalStateException("Não foi possível gravar na pasta global.")
                    val coroutineContext = currentCoroutineContext()
                    val mainHandler = Handler(Looper.getMainLooper())
                    downloaded =
                        stream.use { output ->
                            val written =
                                LanDiscoveryHelper.downloadRomOverTcp(
                                    host = host,
                                    port = port,
                                    token = match.romTransferToken,
                                    output = output,
                                    onProgress = { bytes, totalBytes ->
                                        if (totalBytes > 0L) total = totalBytes
                                        val now = System.currentTimeMillis()
                                        if (now - lastUpdate >= 150L) {
                                            lastUpdate = now
                                            mainHandler.post {
                                                onProgress(
                                                    RomDownloadProgress(
                                                        filename = match.filename,
                                                        bytesDownloaded = bytes,
                                                        totalBytes = totalBytes.coerceAtLeast(0L),
                                                        status = "Baixando do host na rede local...",
                                                    ),
                                                )
                                            }
                                        }
                                    },
                                    isActiveCheck = { coroutineContext.ensureActive() },
                                )
                            output.flush()
                            written
                        }
                } else {
                    conn =
                        (URL(match.downloadUrl).openConnection() as HttpURLConnection).apply {
                            instanceFollowRedirects = true
                            connectTimeout = 20_000
                            readTimeout = 30_000
                            setRequestProperty("User-Agent", "LemuroidHub/1.0")
                        }
                    val code = conn.responseCode
                    if (code !in 200..299) {
                        targetFile.delete()
                        return@withContext Result.failure(IllegalStateException("Erro HTTP $code ao baixar ROM."))
                    }

                    total = conn.contentLengthCompat.coerceAtLeast(0L)

                    conn.inputStream.use { input ->
                        val stream =
                            context.contentResolver.openOutputStream(targetFile.uri)
                                ?: throw IllegalStateException("Não foi possível gravar na pasta global.")
                        stream.use { output ->
                            val buf = ByteArray(32 * 1024)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val r = input.read(buf)
                                if (r <= 0) break
                                output.write(buf, 0, r)
                                downloaded += r
                                val now = System.currentTimeMillis()
                                if (now - lastUpdate >= 150L) {
                                    lastUpdate = now
                                    report(
                                        RomDownloadProgress(
                                            filename = match.filename,
                                            bytesDownloaded = downloaded,
                                            totalBytes = total,
                                            status = "Baixando para pasta global...",
                                        ),
                                    )
                                }
                            }
                            output.flush()
                        }
                    }
                }

                currentCoroutineContext().ensureActive()
                check(downloaded > 0L && (total <= 0L || downloaded == total)) {
                    "Download incompleto; nenhum jogo existente foi substituído."
                }
                check(targetDir.findFile(match.filename) == null && targetFile.renameTo(match.filename)) {
                    "Não foi possível concluir o arquivo; os jogos existentes foram preservados."
                }
                check(
                    targetFile.name == match.filename,
                ) { "O armazenamento alterou o nome do arquivo; download cancelado." }
                committed = true
                LibraryIndexScheduler.scheduleLibrarySync(context.applicationContext)
                report(
                    RomDownloadProgress(
                        filename = match.filename,
                        bytesDownloaded = downloaded,
                        totalBytes = total.coerceAtLeast(downloaded),
                        status = "Concluído! Atualizando biblioteca...",
                    ),
                )
                Result.success(match.filename)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                if (!committed) runCatching { partialFile?.delete() }
                runCatching { conn?.disconnect() }
            }
        }

    private class StreamingJsonCursor(private val reader: Reader) {
        private val buf = CharArray(8192)
        private var pos = 0
        private var len = 0
        private val sb = StringBuilder(128)

        private fun fill(): Boolean {
            if (pos < len) return true
            len = reader.read(buf)
            pos = 0
            return len > 0
        }

        fun peekChar(): Int = if (fill()) buf[pos].code else -1

        fun nextChar(): Int = if (fill()) buf[pos++].code else -1

        fun skipWhitespace() {
            while (true) {
                val c = peekChar()
                if (c == ' '.code || c == '\t'.code || c == '\r'.code || c == '\n'.code) {
                    pos++
                } else {
                    return
                }
            }
        }

        fun expect(ch: Char): Boolean {
            if (peekChar() == ch.code) {
                pos++
                return true
            }
            return false
        }

        fun readString(): String {
            skipWhitespace()
            if (!expect('"')) return ""
            sb.setLength(0)
            while (true) {
                val c = nextChar()
                if (c == -1 || c == '"'.code) break
                if (c == '\\'.code) {
                    when (val esc = nextChar()) {
                        -1 -> break
                        '"'.code -> sb.append('"')
                        '\\'.code -> sb.append('\\')
                        '/'.code -> sb.append('/')
                        'b'.code -> sb.append('\b')
                        'f'.code -> sb.append('\u000C')
                        'n'.code -> sb.append('\n')
                        'r'.code -> sb.append('\r')
                        't'.code -> sb.append('\t')
                        'u'.code -> {
                            var code = 0
                            for (i in 0 until 4) {
                                val h = nextChar()
                                val digit =
                                    when {
                                        h in '0'.code..'9'.code -> h - '0'.code
                                        h in 'a'.code..'f'.code -> h - 'a'.code + 10
                                        h in 'A'.code..'F'.code -> h - 'A'.code + 10
                                        else -> 0
                                    }
                                code = (code shl 4) or digit
                            }
                            sb.append(code.toChar())
                        }
                        else -> sb.append(esc.toChar())
                    }
                } else {
                    sb.append(c.toChar())
                }
            }
            return sb.toString()
        }

        fun readScalarAsString(): String {
            skipWhitespace()
            val c = peekChar()
            if (c == -1) return ""
            if (c == '"'.code) return readString()
            if (c == '{'.code || c == '['.code) {
                skipValue()
                return ""
            }
            sb.setLength(0)
            while (true) {
                val ch = peekChar()
                if (
                    ch == -1 ||
                    ch == ','.code ||
                    ch == ']'.code ||
                    ch == '}'.code ||
                    ch == ' '.code ||
                    ch == '\t'.code ||
                    ch == '\r'.code ||
                    ch == '\n'.code
                ) {
                    break
                }
                sb.append(nextChar().toChar())
            }
            val raw = sb.toString()
            return if (raw == "null") "" else raw
        }

        fun readStringArray(): List<String> {
            skipWhitespace()
            if (!expect('[')) {
                skipValue()
                return emptyList()
            }
            val result = ArrayList<String>()
            while (true) {
                skipWhitespace()
                val c = peekChar()
                if (c == -1 || c == ']'.code) {
                    if (c == ']'.code) nextChar()
                    break
                }
                result += readScalarAsString()
                skipWhitespace()
                if (peekChar() == ','.code) nextChar()
            }
            return result
        }

        fun skipValue() {
            skipWhitespace()
            when (peekChar()) {
                -1 -> return
                '"'.code -> skipString()
                '['.code -> {
                    nextChar()
                    while (true) {
                        skipWhitespace()
                        val c = peekChar()
                        if (c == -1 || c == ']'.code) {
                            if (c == ']'.code) nextChar()
                            return
                        }
                        skipValue()
                        skipWhitespace()
                        if (peekChar() == ','.code) nextChar()
                    }
                }
                '{'.code -> {
                    nextChar()
                    while (true) {
                        skipWhitespace()
                        val c = peekChar()
                        if (c == -1 || c == '}'.code) {
                            if (c == '}'.code) nextChar()
                            return
                        }
                        skipValue()
                        skipWhitespace()
                        if (peekChar() == ':'.code) nextChar()
                        skipValue()
                        skipWhitespace()
                        if (peekChar() == ','.code) nextChar()
                    }
                }
                else -> {
                    while (true) {
                        val ch = peekChar()
                        if (
                            ch == -1 ||
                            ch == ','.code ||
                            ch == ']'.code ||
                            ch == '}'.code ||
                            ch == ' '.code ||
                            ch == '\t'.code ||
                            ch == '\r'.code ||
                            ch == '\n'.code
                        ) {
                            return
                        }
                        pos++
                    }
                }
            }
        }

        private fun skipString() {
            if (!expect('"')) return
            while (true) {
                val c = nextChar()
                if (c == -1 || c == '"'.code) return
                if (c == '\\'.code) {
                    nextChar()
                }
            }
        }
    }

    private fun mapSystemToCatalogId(consoleId: String): String =
        when (consoleId.lowercase(Locale.ROOT)) {
            "fbneo", "mame2003plus", "arcade", "mame" -> "mame"
            "md", "genesis", "megadrive" -> "megadrive"
            "sms", "mastersystem" -> "mastersystem"
            "nds", "ds" -> "nds"
            else -> consoleId.lowercase(Locale.ROOT)
        }

    private fun matchingSystemKey(consoleId: String): String =
        when (val cat = mapSystemToCatalogId(consoleId)) {
            "gb", "gbc" -> "gb_gbc"
            else -> cat
        }

    private fun normalizeName(raw: String): String =
        raw.replace(ROM_EXTENSION, "")
            .lowercase(Locale.ROOT)
            .replace(NAME_SEPARATORS, "")
            .trim()

    private fun normalizeBaseTitle(raw: String): String =
        raw.replace(ROM_EXTENSION, "")
            .replace(Regex("\\([^)]*\\)|\\[[^]]*]"), " ")
            .lowercase(Locale.ROOT)
            .replace(NAME_SEPARATORS, "")
            .trim()

    private fun extractCanonicalRegion(raw: String): String {
        val lower = raw.lowercase(Locale.ROOT)
        return when {
            Regex("\\((usa|u|us|usa, europe|u/e)\\b").containsMatchIn(lower) -> "USA"
            Regex("\\((world|w)\\b").containsMatchIn(lower) -> "WORLD"
            Regex("\\((europe|eur|e)\\b").containsMatchIn(lower) -> "EUR"
            Regex("\\((japan|jpn|jp|j)\\b").containsMatchIn(lower) -> "JPN"
            Regex("\\((brazil|br|pt-br)\\b").containsMatchIn(lower) -> "BRA"
            else -> ""
        }
    }
}
