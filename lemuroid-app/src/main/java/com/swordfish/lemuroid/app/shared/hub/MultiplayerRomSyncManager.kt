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

data class CatalogRomMatch(
    val consoleId: String,
    val title: String,
    val filename: String,
    val downloadUrl: String,
    val isDirectFromHost: Boolean = false,
    val romTransferToken: String = "",
    val romsetWarning: String? = null,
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
        Regex("\\.(zip|7z|nds|gba|gbc|gb|nes|sfc|smc|bin|cue|iso|chd|pbp)$", RegexOption.IGNORE_CASE)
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
        if (room.protocol == MultiplayerProtocol.RETROARCH && (room.hostMethod == 3 || room.mitmSession.isNotBlank())) {
            return if (room.mitmSession.isNotBlank() && room.mitmIp.isNotBlank() && room.mitmPort in 1..65535) {
                MultiplayerRoomConnectionTarget(room.mitmIp.trim(), room.mitmPort, usesRelay = true)
            } else {
                null
            }
        }
        return if (room.connectable && room.ip.isNotBlank() && room.port in 1..65535) {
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
            "pcsx" in lower || "swanstation" in lower || "beetle psx" in lower -> "psx"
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

    /**
     * Resolves a downloadable ROM for [room]:
     * 1. For VideoGame LAN rooms that expose a direct ROM transfer port, downloads byte-for-byte from the Host.
     * 2. For public RetroArch rooms (whose protocol never transmits ROMs), streams the bundled Locadora
     *    columnar JSON catalog (`assets/locadoura/data/`) with O(1) RAM and exact, region-normalized,
     *    and base-title matching.
     */
    suspend fun findCatalogMatch(
        context: Context,
        room: MultiplayerRoom,
    ): CatalogRomMatch? =
        withContext(Dispatchers.IO) {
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
            for (candConsole in candidateConsoles) {
                val dataFile =
                    if (candConsole == "mame") {
                        "locadoura/data/games.json"
                    } else {
                        "locadoura/data/consoles/$candConsole.json"
                    }
                val match =
                    runCatching {
                        context.assets.open(dataFile).bufferedReader().use { reader ->
                            findCatalogMatchInJsonStream(
                                reader = reader,
                                candConsole = candConsole,
                                room = room,
                                checkActive = { coroutineContext.ensureActive() },
                            )
                        }
                    }.onFailure { if (it is CancellationException) throw it }.getOrNull()
                if (match != null) return@withContext match
            }
            null
        }

    /**
     * Streams a Locadora catalog JSON (`baseUrl`, `fields`, `games: [[...]]` or `[{...}]`) in O(1) memory,
     * usable both on Android and in pure JVM unit tests without loading the entire file into RAM.
     */
    fun findCatalogMatchInJsonStream(
        reader: Reader,
        candConsole: String,
        room: MultiplayerRoom,
        checkActive: () -> Unit = {},
    ): CatalogRomMatch? {
        val rawTarget = room.romVersionName.ifBlank { room.gameName }
        val targetNorm = normalizeName(rawTarget)
        val targetAltNorm = normalizeName(room.gameName)
        val targetBase = normalizeBaseTitle(rawTarget).ifBlank { normalizeBaseTitle(room.gameName) }
        val targetRegion = extractCanonicalRegion(rawTarget).ifBlank { extractCanonicalRegion(room.gameName) }
        val warning = buildRomsetWarning(candConsole, room)

        val cursor = StreamingJsonCursor(reader)
        cursor.skipWhitespace()
        if (!cursor.expect('{')) return null

        var baseUrl = ""
        var fileIdx = -1
        var titleIdx = -1
        var nameIdx = -1
        var romIdx = -1
        var cloneOfIdx = -1

        var bestScore = 0
        var bestFile = ""
        var bestRom = ""
        var bestTitle = ""
        var bestFilename = ""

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

                                if (score > 0 && !isClone) {
                                    score += 2
                                }

                                if (score > bestScore) {
                                    bestScore = score
                                    bestFile = file
                                    bestRom = rom
                                    bestFilename = candidateName.substringAfterLast('/').ifBlank { "${room.gameName}.zip" }
                                    bestTitle = resolvedTitle.ifBlank { bestFilename }
                                    if (bestScore >= 102 && baseUrl.isNotEmpty()) {
                                        return buildCatalogMatch(
                                            candConsole = candConsole,
                                            room = room,
                                            baseUrl = baseUrl,
                                            file = bestFile,
                                            rom = bestRom,
                                            title = bestTitle,
                                            filename = bestFilename,
                                            romsetWarning = warning,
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
        if (bestScore <= 0) return null
        return buildCatalogMatch(
            candConsole = candConsole,
            room = room,
            baseUrl = baseUrl,
            file = bestFile,
            rom = bestRom,
            title = bestTitle,
            filename = bestFilename,
            romsetWarning = warning,
        )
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
