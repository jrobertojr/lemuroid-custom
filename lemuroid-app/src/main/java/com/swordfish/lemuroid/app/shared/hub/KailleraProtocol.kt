package com.swordfish.lemuroid.app.shared.hub

import android.view.KeyEvent
import com.swordfish.libretrodroid.GLRetroView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class KailleraServerInfo(
    val name: String,
    val host: String,
    val port: Int,
    val usersText: String,
    val gameCount: Int,
    val version: String,
    val location: String,
)

/**
 * Kaillera / EmuLinker v0.83 open UDP protocol client for server discovery,
 * room listing, and live 2+ player joypad synchronization.
 */
object KailleraDirectoryClient {
    private const val MASTER_LIST_URL = "http://kaillera.com/raw_server_list2.php?version=0.9"
    private const val FALLBACK_MASTER_URL = "http://www.kaillera.com/raw_server_list2.php?version=0.9"

    suspend fun fetchPublicServers(): List<KailleraServerInfo> =
        withContext(Dispatchers.IO) {
            val urls = listOf(MASTER_LIST_URL, FALLBACK_MASTER_URL)
            for (urlStr in urls) {
                val parsed =
                    runCatching {
                        val conn =
                            (URL(urlStr).openConnection() as HttpURLConnection).apply {
                                connectTimeout = 7_000
                                readTimeout = 9_000
                                setRequestProperty("User-Agent", "Kaillera/0.9")
                            }
                        val body =
                            try {
                                if (conn.responseCode !in 200..299) {
                                    throw IllegalStateException("HTTP ${conn.responseCode}")
                                }
                                conn.inputStream.bufferedReader(Charsets.ISO_8859_1).use { it.readText() }
                            } finally {
                                conn.disconnect()
                            }
                        parseMasterList(body)
                    }.getOrNull()
                if (!parsed.isNullOrEmpty()) return@withContext parsed
            }
            emptyList()
        }

    fun pickBestHostServer(servers: List<KailleraServerInfo>): KailleraServerInfo? {
        val publicServers =
            servers.filter { s ->
                !s.host.startsWith("192.168.") &&
                    !s.host.startsWith("10.") &&
                    !s.host.startsWith("127.")
            }
        val preferredLocs = listOf("brazil", "brasil", "peru", "south", "chile", "arg", "usa", "us", "atlanta", "canada")
        return publicServers.firstOrNull { s ->
            val loc = s.location.lowercase(Locale.ROOT)
            preferredLocs.any { it in loc }
        } ?: publicServers.firstOrNull()
    }

    enum class RegionFilter {
        SOUTH_AMERICA,
        AMERICAS_EUROPE,
        EUROPE,
        ASIA,
        ALL,
    }

    internal fun isSouthAmericaServer(server: KailleraServerInfo): Boolean {
        val loc = "${server.location} ${server.name}".lowercase(Locale.ROOT)
        return listOf(
            "brazil",
            "brasil",
            "sao paulo",
            "são paulo",
            "curitiba",
            "fortaleza",
            "argentina",
            "buenos aires",
            "chile",
            "santiago",
            "peru",
            "lima",
            "colombia",
            "bogota",
            "uruguay",
            "paraguay",
            "ecuador",
            "venezuela",
            "bolivia",
            "south america",
            "america do sul",
            "américa do sul",
            "latam",
            "mexico",
            "méxico",
        ).any { it in loc }
    }

    internal fun isEuropeServer(server: KailleraServerInfo): Boolean {
        val loc = "${server.location} ${server.name}".lowercase(Locale.ROOT)
        return listOf(
            "europe",
            "europa",
            "united kingdom",
            "london",
            "england",
            "france",
            "paris",
            "germany",
            "frankfurt",
            "berlin",
            "spain",
            "madrid",
            "barcelona",
            "italy",
            "milan",
            "rome",
            "poland",
            "warsaw",
            "netherlands",
            "amsterdam",
            "sweden",
            "stockholm",
            "portugal",
            "lisbon",
            "russia",
            "moscow",
            "czech",
            "belgium",
            "austria",
            "switzerland",
            "finland",
            "norway",
            "greece",
            "ireland",
            "romania",
            "hungary",
            "ukraine",
            "turkey",
            " uk",
            "(uk)",
        ).any { it in loc }
    }

    internal fun isAsiaServer(server: KailleraServerInfo): Boolean {
        val loc = "${server.location} ${server.name}".lowercase(Locale.ROOT)
        return listOf(
            "korea",
            "china",
            "guangzhou",
            "beijing",
            "shanghai",
            "vietnam",
            "japan",
            "tokyo",
            "singapore",
            "taiwan",
            "hk",
            "asia",
            "kfs",
            "kaixin",
            "natsu",
        ).any { it in loc }
    }

    suspend fun fetchActiveRooms(region: RegionFilter = RegionFilter.AMERICAS_EUROPE): Result<List<MultiplayerRoom>> =
        withContext(Dispatchers.IO) {
            try {
                val servers = fetchPublicServers()
                if (servers.isEmpty()) {
                    return@withContext Result.failure(IllegalStateException("Lista de servidores Kaillera indisponível."))
                }
                val regionServers =
                    servers.filter { s ->
                        !s.host.startsWith("192.168.") &&
                            !s.host.startsWith("10.") &&
                            !s.host.startsWith("127.") &&
                            when (region) {
                                RegionFilter.SOUTH_AMERICA -> isSouthAmericaServer(s)
                                RegionFilter.EUROPE -> isEuropeServer(s)
                                RegionFilter.ASIA -> isAsiaServer(s)
                                RegionFilter.AMERICAS_EUROPE -> !isAsiaServer(s)
                                RegionFilter.ALL -> true
                            }
                    }
                val withGames = regionServers.filter { it.gameCount > 0 }.sortedByDescending { it.gameCount }
                val candidates =
                    if (withGames.size >= 10) {
                        withGames.take(10)
                    } else {
                        val fallbackOnline = regionServers.filter { it.gameCount <= 0 }
                        (withGames + fallbackOnline).take(10)
                    }
                val rooms =
                    coroutineScope {
                        candidates.map { srv ->
                            async(Dispatchers.IO) {
                                runCatching { queryServerRooms(srv) }.getOrDefault(emptyList())
                            }
                        }.awaitAll().flatten()
                    }
                val sorted =
                    rooms
                        .filter { it.connectable }
                        .distinctBy { it.id }
                        .sortedBy { it.pingMs ?: Int.MAX_VALUE }
                        .take(50)
                Result.success(sorted)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun parseMasterList(text: String): List<KailleraServerInfo> {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val list = mutableListOf<KailleraServerInfo>()
        var i = 0
        while (i + 1 < lines.size) {
            val name = lines[i]
            val meta = lines[i + 1]
            i += 2
            val parts = meta.split(';')
            if (parts.size < 5) continue
            val hostPort = parts[0].split(':')
            if (hostPort.size != 2) continue
            val host = hostPort[0].trim()
            val port = hostPort[1].trim().toIntOrNull() ?: continue
            val users = parts[1].trim()
            val games = parts[2].trim().toIntOrNull() ?: 0
            val version = parts[3].trim()
            val location = parts[4].trim()
            list += KailleraServerInfo(name, host, port, users, games, version, location)
        }
        return list
    }

    internal fun queryServerRooms(server: KailleraServerInfo): List<MultiplayerRoom> {
        val addr = InetAddress.getByName(server.host)
        DatagramSocket().use { sock ->
            sock.soTimeout = 1_200
            val hello = "HELLO0.83\u0000".toByteArray(Charsets.ISO_8859_1)
            val t0 = System.nanoTime()
            val buf = ByteArray(8192)
            val respPkt = DatagramPacket(buf, buf.size)
            var receivedHello = false
            for (attempt in 0 until 2) {
                sock.send(DatagramPacket(hello, hello.size, addr, server.port))
                try {
                    respPkt.length = buf.size
                    sock.receive(respPkt)
                    receivedHello = true
                    break
                } catch (_: SocketTimeoutException) {
                    // Retry once on UDP loss before skipping server
                }
            }
            if (!receivedHello) return emptyList()
            val measuredPingMs = ((System.nanoTime() - t0) / 1_000_000L).toInt().coerceAtLeast(1)
            val respStr = String(respPkt.data, 0, respPkt.length, Charsets.ISO_8859_1)
            if (!respStr.startsWith("HELLOD00D")) return emptyList()
            val gamePort = respStr.removePrefix("HELLOD00D").substringBefore('\u0000').trim().toIntOrNull()
                ?: return emptyList()

            var outSeq = 0
            val userInfo =
                ByteArrayOutputStream().apply {
                    write("VideoGame\u0000".toByteArray(Charsets.ISO_8859_1))
                    write("VideoGame 1.17\u0000".toByteArray(Charsets.ISO_8859_1))
                    write(2) // Excellent connection
                }.toByteArray()
            val loginBundle = KailleraWire.encodeBundle(listOf(KailleraMsg(outSeq++, 0x03, userInfo)))
            sock.send(DatagramPacket(loginBundle, loginBundle.size, addr, gamePort))

            val receiveWindow = KailleraReceiveWindow()
            val found = mutableListOf<MultiplayerRoom>()
            var receivedStatus = false
            var statusDrainDeadline = 0L
            val hardDeadline = System.currentTimeMillis() + 3_800L
            sock.soTimeout = 350
            while (System.currentTimeMillis() < hardDeadline) {
                if (receivedStatus && System.currentTimeMillis() >= statusDrainDeadline) break
                try {
                    val pkt = DatagramPacket(buf, buf.size)
                    sock.receive(pkt)
                    val msgs =
                        runCatching {
                            receiveWindow.accept(KailleraWire.decodeBundle(pkt.data, pkt.length))
                        }.getOrDefault(emptyList())
                    for (m in msgs) {
                        when (m.id) {
                            0x05 -> { // Server ACK -> reply Client ACK (0x06)
                                val ackBody =
                                    ByteBuffer.allocate(17).order(ByteOrder.LITTLE_ENDIAN)
                                        .put(0.toByte())
                                        .putInt(0)
                                        .putInt(1)
                                        .putInt(2)
                                        .putInt(3)
                                        .array()
                                val ackBundle = KailleraWire.encodeBundle(listOf(KailleraMsg(outSeq++, 0x06, ackBody)))
                                sock.send(DatagramPacket(ackBundle, ackBundle.size, addr, gamePort))
                            }
                            0x04 -> { // SERVER_STATUS — EmuLinker-K splits large user/game lists across multiple 0x04 messages
                                found += parseServerStatusGames(m.body, server, measuredPingMs)
                                receivedStatus = true
                                statusDrainDeadline = System.currentTimeMillis() + 300L
                            }
                            0x02, 0x17 -> { // UserJoined / Server Info follow the last ServerStatus chunk
                                if (receivedStatus) {
                                    statusDrainDeadline = minOf(statusDrainDeadline, System.currentTimeMillis() + 60L)
                                }
                            }
                            0x16 -> { // Connection rejected
                                return found
                            }
                        }
                    }
                } catch (_: SocketTimeoutException) {
                    if (receivedStatus) break
                }
            }
            if (receivedStatus) {
                // Valid EmuLinker-K QuitRequest (0x01): empty username (0x00) + userId 0xFFFF + message
                val quitBody = byteArrayOf(0, 0xFF.toByte(), 0xFF.toByte()) + "bye\u0000".toByteArray(Charsets.ISO_8859_1)
                val quitBundle = KailleraWire.encodeBundle(listOf(KailleraMsg(outSeq++, 0x01, quitBody)))
                runCatching { sock.send(DatagramPacket(quitBundle, quitBundle.size, addr, gamePort)) }
            }
            return found
        }
    }

    internal fun parseServerStatusGames(
        body: ByteArray,
        server: KailleraServerInfo,
        pingMs: Int? = null,
    ): List<MultiplayerRoom> {
        if (body.size < 9) return emptyList()
        val bb = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 1 // leading 0x00
        val numUsers = bb.getInt(pos)
        val numGames = bb.getInt(pos + 4)
        pos += 8
        for (u in 0 until numUsers.coerceIn(0, 1000)) {
            if (pos >= body.size) break
            pos = KailleraWire.skipZStr(body, pos)
            pos += 8 // ping(4) + status(1) + userId(2) + connType(1)
        }
        val result = mutableListOf<MultiplayerRoom>()
        for (g in 0 until numGames.coerceIn(0, 500)) {
            if (pos >= body.size) break
            val (gameName, p1) = KailleraWire.readZStr(body, pos)
            if (p1 + 4 > body.size) break
            val gameId = bb.getInt(p1)
            val (emuName, p2) = KailleraWire.readZStr(body, p1 + 4)
            val (owner, p3) = KailleraWire.readZStr(body, p2)
            val (players, p4) = KailleraWire.readZStr(body, p3)
            if (p4 >= body.size) break
            val status = body[p4].toInt() and 0xFF
            pos = p4 + 1
            if (gameName.isBlank()) continue
            val inferredConsole = inferConsoleFromKaillera(emuName, gameName)
            val rawEmu = emuName.trim().ifBlank { "Kaillera" }
            val isVideoGameRoom = rawEmu.contains("VideoGame", ignoreCase = true)
            val displayCoreName =
                if (isVideoGameRoom) {
                    rawEmu
                } else {
                    "$rawEmu (emulador externo)"
                }
            result +=
                MultiplayerRoom(
                    id = "kaillera_${server.host}_${server.port}_$gameId",
                    hostName = "$owner • ${server.name.take(18)}",
                    gameName = gameName,
                    romVersionName = gameName,
                    gameCrc = "",
                    coreName = displayCoreName,
                    coreVersion = players,
                    consoleId = inferredConsole,
                    country = server.location.take(10).ifBlank { "KLR" },
                    ip = server.host,
                    port = server.port,
                    hasPassword = false,
                    // Kaillera/EmuLinker-K only permits joining rooms in Waiting state (status == 0);
                    // Playing (1) and Netsync (2) rooms reject joins with "You may not join a game in-progress!".
                    connectable = status == 0,
                    isLan = false,
                    protocol = MultiplayerProtocol.KAILLERA,
                    kailleraGameId = gameId,
                    pingMs = pingMs,
                )
        }
        return result
    }

    private fun inferConsoleFromKaillera(
        emuName: String,
        gameName: String,
    ): String {
        val e = emuName.lowercase(Locale.ROOT)
        val g = gameName.lowercase(Locale.ROOT)
        return when {
            "snes" in e || "zsnes" in e || "bsnes" in e || ".sfc" in g || ".smc" in g -> "snes"
            "nes" in e || "fce" in e || "nestopia" in e || ".nes" in g -> "nes"
            "gens" in e || "kega" in e || "genesis" in e || "mega" in e -> "md"
            "project64" in e || "mupen" in e || "n64" in e || "1964" in e -> "n64"
            "epsxe" in e || "pcsx" in e || "psx" in e || "tekken" in g -> "psx"
            "vba" in e || "gba" in e || "mgba" in e -> "gba"
            "mame" in e || "fba" in e || "fbneo" in e || "kawaks" in e || "nebula" in e -> "mame"
            else -> "mame"
        }
    }
}

internal data class KailleraMsg(
    val seq: Int,
    val id: Int,
    val body: ByteArray,
)

internal object KailleraWire {
    fun encodeBundle(messages: List<KailleraMsg>): ByteArray {
        val bos = ByteArrayOutputStream(64)
        bos.write(messages.size and 0xFF)
        for (m in messages) {
            val len = 1 + m.body.size
            bos.write(m.seq and 0xFF)
            bos.write((m.seq ushr 8) and 0xFF)
            bos.write(len and 0xFF)
            bos.write((len ushr 8) and 0xFF)
            bos.write(m.id and 0xFF)
            bos.write(m.body)
        }
        return bos.toByteArray()
    }

    fun decodeBundle(
        data: ByteArray,
        length: Int,
    ): List<KailleraMsg> {
        if (length < 1 || length > data.size) return emptyList()
        val count = data[0].toInt() and 0xFF
        var pos = 1
        val out = ArrayList<KailleraMsg>(count.coerceAtMost(16))
        for (i in 0 until count) {
            if (pos + 4 > length) break
            val seq = (data[pos].toInt() and 0xFF) or ((data[pos + 1].toInt() and 0xFF) shl 8)
            val msgLen = (data[pos + 2].toInt() and 0xFF) or ((data[pos + 3].toInt() and 0xFF) shl 8)
            pos += 4
            if (msgLen <= 0 || pos + msgLen > length) break
            val id = data[pos].toInt() and 0xFF
            val body = data.copyOfRange(pos + 1, pos + msgLen)
            pos += msgLen
            out += KailleraMsg(seq, id, body)
        }
        return out
    }

    fun readZStr(
        b: ByteArray,
        start: Int,
    ): Pair<String, Int> {
        var end = start
        while (end < b.size && b[end] != 0.toByte()) end++
        val str = String(b, start, (end - start).coerceAtLeast(0), Charsets.ISO_8859_1)
        return str to (if (end < b.size) end + 1 else b.size)
    }

    fun skipZStr(
        b: ByteArray,
        start: Int,
    ): Int {
        var end = start
        while (end < b.size && b[end] != 0.toByte()) end++
        return if (end < b.size) end + 1 else b.size
    }
}

/**
 * Orders redundant newest-first UDP bundles before stateful cache/control processing.
 * Reference: EmuLinker-K V086ClientHandler handles Multi messages from last index down to zero.
 * Sequence comparison is modulo 65536; a lifetime set incorrectly rejects every message on wrap.
 */
internal class KailleraReceiveWindow {
    private var expected = 0
    private val pending = HashMap<Int, KailleraMsg>()

    fun accept(messages: List<KailleraMsg>): List<KailleraMsg> {
        for (message in messages) {
            val distance = (message.seq - expected) and 0xFFFF
            if (distance >= 0x8000) continue // duplicate or an old datagram, including across wrap
            check(distance < 256) { "Kaillera perdeu mensagens além da janela de retransmissão." }
            if (!pending.containsKey(message.seq)) pending[message.seq] = message
        }
        val ready = ArrayList<KailleraMsg>()
        while (true) {
            val message = pending.remove(expected) ?: break
            ready += message
            expected = (expected + 1) and 0xFFFF
        }
        return ready
    }
}

/**
 * Kaillera v0.83 data cache: FIFO logical indices (oldest at zero), matching EmuLinker.
 * A full insertion shifts all surviving indices; wire indices are not physical ring slots.
 * Reference: EmuLinker-K GameDataCache/FastGameDataCache (FIFO, latest duplicate lookup).
 */
class KailleraDataCache(
    capacity: Int = 256,
) {
    val capacity: Int = capacity.coerceIn(1, 256)
    private val entries = arrayOfNulls<ByteArray>(this.capacity)
    private var head: Int = 0
    private var size: Int = 0

    fun indexOf(payload: ByteArray): Int {
        for (i in size - 1 downTo 0) {
            val existing = entries[(head + i) % capacity]
            if (existing != null && existing.contentEquals(payload)) {
                return i
            }
        }
        return -1
    }

    fun put(payload: ByteArray): Int {
        if (size == capacity) {
            head = (head + 1) % capacity
            size--
        }
        val index = size++
        entries[(head + index) % capacity] = payload.copyOf()
        return index
    }

    fun get(index: Int): ByteArray? {
        if (index !in 0 until size) return null
        return entries[(head + index) % capacity]?.copyOf()
    }

    fun clear() {
        entries.fill(null)
        head = 0
        size = 0
    }
}

data class KailleraRoomPlayer(
    val username: String,
    val pingMs: Int = 0,
    val isSelf: Boolean = false,
)

/**
 * Holds live pre-game [KailleraNetplaySession] instances during the seamless transition
 * from [KailleraRoomLobbyScreen] into [BaseGameActivity], avoiding UDP disconnect/reconnect.
 */
object KailleraSessionHandoff {
    private val sessions = java.util.concurrent.ConcurrentHashMap<String, KailleraNetplaySession>()

    fun store(session: KailleraNetplaySession): String {
        val token = java.util.UUID.randomUUID().toString()
        sessions[token] = session
        return token
    }

    fun take(token: String): KailleraNetplaySession? {
        if (token.isBlank()) return null
        return sessions.remove(token)
    }

    fun discard(token: String) {
        if (token.isBlank()) return
        sessions.remove(token)?.close()
    }
}

/**
 * Live Kaillera v0.83 UDP Netplay session (Host or Client) implementing [NetplaySessionHandle].
 */
class KailleraNetplaySession(
    private val config: MultiplayerSessionConfig,
    onStatusNotice: (String) -> Unit,
    onRemoteKeyEvent: (action: Int, keyCode: Int, port: Int) -> Unit,
    onRemoteMotionEvent: (source: Int, x: Float, y: Float, port: Int) -> Unit = { _, _, _, _ -> },
    private val manualStartLobby: Boolean = false,
) : NetplaySessionHandle {
    @Volatile
    private var statusNoticeCallback: (String) -> Unit = onStatusNotice

    @Volatile
    private var remoteKeyCallback: (action: Int, keyCode: Int, port: Int) -> Unit = onRemoteKeyEvent

    @Volatile
    private var remoteMotionCallback: (source: Int, x: Float, y: Float, port: Int) -> Unit = onRemoteMotionEvent

    fun attachGameCallbacks(
        onStatusNotice: (String) -> Unit,
        onRemoteKeyEvent: (action: Int, keyCode: Int, port: Int) -> Unit,
        onRemoteMotionEvent: (source: Int, x: Float, y: Float, port: Int) -> Unit,
    ) {
        statusNoticeCallback = onStatusNotice
        remoteKeyCallback = onRemoteKeyEvent
        remoteMotionCallback = onRemoteMotionEvent
    }
    companion object {
        private const val DEFAULT_CONNECTION_TYPE = 2
        private const val MAX_RETRANSMIT_WINDOW = 5
        private const val FALLBACK_FRAME_MS = 16L
        private const val DPAD_BITS_MASK = (1 shl 4) or (1 shl 5) or (1 shl 6) or (1 shl 7)
        private const val TRANSPORT_MODE_KAILLERA_UDP = "KAILLERA UDP"

        internal fun selectAdaptiveConnectionType(handshakeRttMs: Int): Int =
            when {
                handshakeRttMs < 35 -> 1
                handshakeRttMs <= 85 -> 2
                else -> 3
            }

        internal fun parseJoinedUsername(body: ByteArray): String? {
            if (body.size <= 5) return null
            val (username, _) = KailleraWire.readZStr(body, 5)
            return username.trim().ifEmpty { null }
        }

        internal fun translateServerReason(raw: String): String {
            val clean = raw.trim()
            if (clean.isEmpty()) return "Entrada na sala Kaillera recusada."
            val lower = clean.lowercase(Locale.ROOT)
            return when {
                "in-progress" in lower || "in progress" in lower || "already started" in lower ->
                    "Partida já está em andamento (Kaillera não permite entrar após o início)."
                "game is full" in lower || "room is full" in lower || "max users" in lower || "maximum" in lower ->
                    "Sala Kaillera já está cheia."
                "different emulator" in lower || "emulator" in lower && "match" in lower ->
                    "Emulador incompatível com o host da sala."
                "banned" in lower ->
                    "Acesso bloqueado nesta sala Kaillera."
                "does not exist" in lower || "not found" in lower ->
                    "A sala Kaillera não existe mais."
                "flood" in lower ->
                    "Muitas tentativas seguidas. Aguarde alguns segundos e tente novamente."
                else -> clean
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val closed = AtomicBoolean(false)
    private val started = AtomicBoolean(false)
    private var socket: DatagramSocket? = null
    private var serverAddr: InetAddress? = null
    private var gamePort: Int = 0
    private val outSeq = AtomicInteger(0)
    private val sendLock = Any()
    private val remoteMaskLock = Any()
    private val recentSentMsgs = ArrayDeque<KailleraMsg>(MAX_RETRANSMIT_WINDOW)

    @Volatile
    private var connectionType: Int = DEFAULT_CONNECTION_TYPE

    @Volatile
    private var frameDelay: Int = DEFAULT_CONNECTION_TYPE

    @Volatile
    private var handshakePingMs: Int? = null

    private val localUsername: String = config.hostDisplayName.take(24).ifBlank { "VideoGame" }
    private val localUsernameKey: String = localUsername.trim().lowercase(Locale.ROOT)
    private val joinedPlayers = LinkedHashSet<String>()

    private val incomingCache = KailleraDataCache()
    private val outgoingCache = KailleraDataCache()
    private val frameCounter = AtomicInteger(0)
    private val lastGlFrameAtMs = AtomicLong(0L)
    private val inputSendTrigger = Channel<Unit>(Channel.CONFLATED)

    @Volatile
    private var resolvedRoomAddress: String = buildInitialRoomAddress()

    @Volatile
    private var connectedPlayersCount: Int = 1

    @Volatile
    override var isPeerConnected: Boolean = false
        private set

    @Volatile
    override var isConnecting: Boolean = false
        private set

    override val isHost: Boolean
        get() = config.isHost

    override val isClient: Boolean
        get() = !config.isHost

    @Volatile
    override var localPortIndex: Int = if (config.isHost) 0 else 1
        private set

    @Volatile
    private var inGame: Boolean = false

    override val isPlayingLocally: Boolean
        get() = config.isHost || inGame

    private val _hudState =
        MutableStateFlow(
            NetplayHudState(
                protocol = MultiplayerProtocol.KAILLERA,
                role = if (config.isHost) NetplayRole.HOST else NetplayRole.PLAYER,
                localPortIndex = localPortIndex,
                isConnecting = false,
                isPeerConnected = false,
                connectedPlayers = 1,
                maxPlayers = config.maxPlayers.coerceIn(2, 4),
                spectatorCount = 0,
                pingMs = null,
                currentFrame = 0,
                roomAddress = resolvedRoomAddress,
                statusText = "",
                supportsSavestateSync = false,
                delayFrames = frameDelay,
                transportMode = TRANSPORT_MODE_KAILLERA_UDP,
            ),
        )
    override val hudState: StateFlow<NetplayHudState> = _hudState.asStateFlow()

    private val chatIdCounter = AtomicLong(1L)
    private val _chatMessages = MutableStateFlow<List<MultiplayerChatMessage>>(emptyList())
    override val chatMessages: StateFlow<List<MultiplayerChatMessage>> = _chatMessages.asStateFlow()

    private val _roomPlayers = MutableStateFlow<List<KailleraRoomPlayer>>(emptyList())
    val roomPlayers: StateFlow<List<KailleraRoomPlayer>> = _roomPlayers.asStateFlow()

    private val _roomReady = MutableStateFlow(false)
    val roomReady: StateFlow<Boolean> = _roomReady.asStateFlow()
    private val _connectionUnconfirmed = MutableStateFlow(false)
    val connectionUnconfirmed: StateFlow<Boolean> = _connectionUnconfirmed.asStateFlow()

    private val _gameStarted = MutableStateFlow(false)
    val gameStarted: StateFlow<Boolean> = _gameStarted.asStateFlow()

    private val _failureReason = MutableStateFlow<String?>(null)
    val failureReason: StateFlow<String?> = _failureReason.asStateFlow()

    private val readyToPlaySent = AtomicBoolean(false)
    private val roomPlayerMap = LinkedHashMap<String, KailleraRoomPlayer>()

    private fun updateRoomPlayer(
        username: String,
        pingMs: Int = 0,
        isSelf: Boolean = false,
    ) {
        val clean = username.trim()
        if (clean.isEmpty()) return
        val key = clean.lowercase(Locale.ROOT)
        synchronized(roomPlayerMap) {
            val prev = roomPlayerMap[key]
            roomPlayerMap[key] =
                KailleraRoomPlayer(
                    username = prev?.username ?: clean,
                    pingMs = if (pingMs > 0) pingMs else (prev?.pingMs ?: 0),
                    isSelf = isSelf || (prev?.isSelf == true),
                )
            _roomPlayers.value = roomPlayerMap.values.toList()
        }
    }

    private fun removeRoomPlayer(username: String) {
        val key = username.trim().lowercase(Locale.ROOT)
        if (key.isEmpty()) return
        synchronized(roomPlayerMap) {
            if (roomPlayerMap.remove(key) != null) {
                _roomPlayers.value = roomPlayerMap.values.toList()
            }
        }
    }

    /** Host manually presses Play/START inside the pre-game room lobby to begin the match. */
    fun requestHostStartGame() {
        if (!config.isHost || closed.get() || inGame || _gameStarted.value || gamePort <= 0) return
        scope.launch {
            val startBody =
                ByteBuffer.allocate(5).order(ByteOrder.LITTLE_ENDIAN)
                    .put(0.toByte())
                    .putShort(0xFFFF.toShort())
                    .put(0xFF.toByte())
                    .put(0xFF.toByte())
                    .array()
            sendMsg(0x11, startBody)
            emitStatus("Iniciando partida para todos os jogadores...")
        }
    }

    /** Called by [BaseGameActivity] once the emulator has booted and rendered its first frame. */
    fun notifyEmulatorReady() {
        if (closed.get() || gamePort <= 0) return
        if (readyToPlaySent.compareAndSet(false, true)) {
            scope.launch {
                sendMsg(0x15, byteArrayOf(0)) // READY_TO_PLAY
            }
        }
    }

    private fun appendChatMessage(
        sender: String,
        text: String,
        isSystem: Boolean = false,
    ) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return
        val cleanSender = sender.trim().ifBlank { "Servidor" }
        val isSelf = !isSystem && cleanSender.equals(localUsername, ignoreCase = true)
        val entry =
            MultiplayerChatMessage(
                id = chatIdCounter.getAndIncrement(),
                sender = cleanSender,
                text = cleanText,
                isSystem = isSystem,
                isSelf = isSelf,
            )
        _chatMessages.value = (_chatMessages.value + entry).takeLast(120)
        if (!isSystem && !isSelf) {
            statusNoticeCallback("💬 $cleanSender: $cleanText")
        }
    }

    private val localJoypadMask = AtomicInteger(0)
    private val remoteJoypadMasks = IntArray(4)
    private val latestNetworkMasks = IntArray(4)
    private val pendingDownMasks = IntArray(4)
    private var pumpJob: Job? = null
    private var keepAliveJob: Job? = null

    private fun buildInitialRoomAddress(): String {
        val host = config.hostIp.trim()
        val port = if (config.port > 0) config.port else 27888
        return if (host.isNotEmpty()) "$host:$port" else ""
    }

    private fun updateHudState(statusText: String? = null) {
        val prev = _hudState.value
        _hudState.value =
            prev.copy(
                protocol = MultiplayerProtocol.KAILLERA,
                role = if (config.isHost) NetplayRole.HOST else NetplayRole.PLAYER,
                localPortIndex = localPortIndex,
                isConnecting = isConnecting,
                isPeerConnected = isPeerConnected,
                connectedPlayers = connectedPlayersCount.coerceAtLeast(1),
                maxPlayers = config.maxPlayers.coerceIn(2, 4),
                pingMs = handshakePingMs,
                currentFrame = frameCounter.get(),
                roomAddress = resolvedRoomAddress,
                statusText = statusText ?: prev.statusText,
                supportsSavestateSync = false,
                delayFrames = frameDelay,
                transportMode = TRANSPORT_MODE_KAILLERA_UDP,
            )
    }

    private fun emitStatus(message: String) {
        updateHudState(statusText = message)
        statusNoticeCallback(message)
    }

    override fun start() {
        if (closed.get() || !started.compareAndSet(false, true)) return
        scope.launch {
            if (closed.get() || !isActive) return@launch
            var activeSocket: DatagramSocket? = null
            isConnecting = true
            updateHudState()
            try {
                val targetHost =
                    if (config.hostIp.isNotBlank()) {
                        config.hostIp
                    } else {
                        val servers = KailleraDirectoryClient.fetchPublicServers()
                        val best = KailleraDirectoryClient.pickBestHostServer(servers)
                            ?: throw IllegalStateException("Nenhum servidor Kaillera disponível.")
                        emitStatus("Conectando ao servidor Kaillera ${best.name}...")
                        best.host
                    }
                val targetPort = if (config.port > 0) config.port else 27888
                resolvedRoomAddress = "$targetHost:$targetPort"
                updateHudState()

                val addr = InetAddress.getByName(targetHost)
                serverAddr = addr
                val sock = DatagramSocket()
                activeSocket = sock
                runCatching { sock.trafficClass = 0xB8 }
                    .onFailure { runCatching { sock.trafficClass = 0x10 } }
                runCatching { sock.receiveBufferSize = 65536 }
                runCatching { sock.sendBufferSize = 65536 }
                sock.soTimeout = 3_000
                socket = sock
                if (closed.get() || !isActive) return@launch
                synchronized(sendLock) {
                    recentSentMsgs.clear()
                }

                // 1. HELLO0.83 handshake (measure RTT for adaptive connectionType/frameDelay)
                val hello = "HELLO0.83\u0000".toByteArray(Charsets.ISO_8859_1)
                val handshakeStartNs = System.nanoTime()
                sock.send(DatagramPacket(hello, hello.size, addr, targetPort))
                val buf = ByteArray(65507)
                val respPkt = DatagramPacket(buf, buf.size)
                sock.soTimeout = 1_000
                var receivedHello = false
                for (attempt in 0 until 3) {
                    if (attempt > 0) sock.send(DatagramPacket(hello, hello.size, addr, targetPort))
                    try {
                        respPkt.length = buf.size
                        sock.receive(respPkt)
                        if (respPkt.address == addr && respPkt.port == targetPort) {
                            receivedHello = true
                            break
                        }
                    } catch (_: SocketTimeoutException) {
                        // Reuse this socket/source port; creating a new login would leak a server slot.
                    }
                }
                if (!receivedHello) throw SocketTimeoutException("Handshake Kaillera sem resposta.")
                val handshakeRttMs =
                    ((System.nanoTime() - handshakeStartNs) / 1_000_000L).toInt().coerceAtLeast(1)
                val respStr = String(respPkt.data, 0, respPkt.length, Charsets.ISO_8859_1)
                if (respStr.startsWith("TOO")) {
                    throw IllegalStateException("Servidor Kaillera está cheio.")
                }
                if (!respStr.startsWith("HELLOD00D")) {
                    throw IllegalStateException("Servidor Kaillera recusou handshake ($respStr).")
                }
                gamePort = respStr.removePrefix("HELLOD00D").substringBefore('\u0000').trim().toInt()
                require(gamePort in 1..65535) { "Porta Kaillera inválida." }
                sock.connect(addr, gamePort) // Ignore datagrams from unrelated peers/old control-port replies.
                handshakePingMs = handshakeRttMs
                val selectedConnType = selectAdaptiveConnectionType(handshakeRttMs)
                connectionType = selectedConnType
                frameDelay = selectedConnType.coerceIn(1, 6)
                updateHudState()

                // 2. USER_INFORMATION (0x03)
                val userInfo =
                    ByteArrayOutputStream().apply {
                        write("$localUsername\u0000".toByteArray(Charsets.ISO_8859_1))
                        write("VideoGame 1.17\u0000".toByteArray(Charsets.ISO_8859_1))
                        write(connectionType)
                    }.toByteArray()
                sendMsg(0x03, userInfo)

                var loggedIn = false
                var awaitingAllReady = false
                var lastServerInfoMessage = ""
                val receiveWindow = KailleraReceiveWindow()
                val loginDeadlineNs = System.nanoTime() + 12_000_000_000L
                var lastServerMessageNs = System.nanoTime()
                sock.soTimeout = 1_000

                keepAliveJob =
                    launch {
                        while (!closed.get() && isActive) {
                            delay(15_000L)
                            if (loggedIn) {
                                sendMsg(0x09, byteArrayOf(0))
                            }
                        }
                    }

                while (!closed.get() && isActive) {
                    val nowNs = System.nanoTime()
                    _connectionUnconfirmed.value = MultiplayerUiPolicy.confirmationOverdue(loggedIn, lastServerMessageNs, nowNs)
                    if (!loggedIn && nowNs >= loginDeadlineNs) throw SocketTimeoutException("Login Kaillera sem confirmação.")
                    if (inGame && nowNs - lastServerMessageNs >= 15_000_000_000L) {
                        throw SocketTimeoutException("Servidor Kaillera parou de enviar dados da partida.")
                    }
                    val pkt = DatagramPacket(buf, buf.size)
                    try {
                        sock.receive(pkt)
                    } catch (_: SocketTimeoutException) {
                        if (!loggedIn) resendRecentMessages()
                        continue
                    }
                    for (m in receiveWindow.accept(KailleraWire.decodeBundle(pkt.data, pkt.length))) {
                        lastServerMessageNs = System.nanoTime()
                        _connectionUnconfirmed.value = false
                        when (m.id) {
                            0x16 -> { // CONNECTION_REJECTED: username zstr, user id, reason zstr
                                val (_, afterName) = KailleraWire.readZStr(m.body, 0)
                                val reason = if (afterName + 2 < m.body.size) KailleraWire.readZStr(m.body, afterName + 2).first else "Login recusado"
                                throw IllegalStateException(translateServerReason(reason))
                            }
                            0x01 -> { // QUIT_NOTIFICATION for this user is a real disconnect.
                                val username = KailleraWire.readZStr(m.body, 0).first.trim().lowercase(Locale.ROOT)
                                if (username == localUsernameKey) throw IllegalStateException("Servidor encerrou a conexão Kaillera.")
                            }
                            0x05 -> { // Server ACK
                                val ack =
                                    ByteBuffer.allocate(17).order(ByteOrder.LITTLE_ENDIAN)
                                        .put(0.toByte()).putInt(0).putInt(1).putInt(2).putInt(3).array()
                                sendMsg(0x06, ack)
                            }
                            0x04 -> { // SERVER_STATUS -> logged in!
                                if (!loggedIn) {
                                    loggedIn = true
                                    joinedPlayers.clear()
                                    joinedPlayers.add(localUsernameKey)
                                    synchronized(roomPlayerMap) { roomPlayerMap.clear() }
                                    updateRoomPlayer(localUsername, handshakePingMs ?: 0, isSelf = true)
                                    connectedPlayersCount = joinedPlayers.size
                                    if (config.isHost) {
                                        val createBody =
                                            ByteArrayOutputStream().apply {
                                                write(0)
                                                write(
                                                    "${config.gameTitle.ifBlank { "Game" }}\u0000"
                                                        .toByteArray(Charsets.ISO_8859_1),
                                                )
                                                write(0)
                                                write(
                                                    byteArrayOf(
                                                        0xFF.toByte(),
                                                        0xFF.toByte(),
                                                        0xFF.toByte(),
                                                        0xFF.toByte(),
                                                    ),
                                                )
                                            }.toByteArray()
                                        sendMsg(0x0A, createBody)
                                        _roomReady.value = true
                                        appendChatMessage("Sistema", "Sala criada! Aguardando jogadores entrarem...", isSystem = true)
                                        emitStatus("Sala Kaillera criada! Aguardando jogadores...")
                                    } else {
                                        val joinBody =
                                            ByteBuffer.allocate(13).order(ByteOrder.LITTLE_ENDIAN)
                                                .put(0.toByte())
                                                .putInt(config.kailleraGameId)
                                                .put(0.toByte())
                                                .putInt(0)
                                                .putShort(0xFFFF.toShort())
                                                .put(connectionType.toByte())
                                                .array()
                                        sendMsg(0x0C, joinBody)
                                        _roomReady.value = true
                                        appendChatMessage("Sistema", "Entrou na sala #${config.kailleraGameId}. Aguardando o host iniciar...", isSystem = true)
                                        val isExternalEmu =
                                            config.coreName.isNotBlank() &&
                                                !config.coreName.contains("VideoGame", ignoreCase = true)
                                        val notice =
                                            if (isExternalEmu) {
                                                "Entrando na sala Kaillera #${config.kailleraGameId} " +
                                                    "(emulador externo: pode dessincronizar)..."
                                            } else {
                                                "Entrando na sala Kaillera #${config.kailleraGameId}..."
                                            }
                                        emitStatus(notice)
                                    }
                                }
                            }
                            0x07, 0x08 -> { // GLOBAL_CHAT / GAME_CHAT
                                val (sender, afterSender) = KailleraWire.readZStr(m.body, 0)
                                if (afterSender < m.body.size) {
                                    val msg = KailleraWire.readZStr(m.body, afterSender).first
                                    appendChatMessage(sender = sender, text = msg, isSystem = false)
                                }
                            }
                            0x0B -> { // QUIT_GAME_NOTIFICATION (also sent by EmuLinker-K when JoinGame/CreateGame is denied)
                                val (quitUser, _) = KailleraWire.readZStr(m.body, 0)
                                val normalized = quitUser.trim().lowercase(Locale.ROOT)
                                if (normalized == localUsernameKey) {
                                    throw IllegalStateException(translateServerReason(lastServerInfoMessage))
                                } else if (normalized.isNotEmpty()) {
                                    joinedPlayers.remove(normalized)
                                    removeRoomPlayer(quitUser)
                                    appendChatMessage("Sistema", "${quitUser.trim()} saiu da sala.", isSystem = true)
                                    connectedPlayersCount = joinedPlayers.size.coerceAtLeast(1)
                                    updateHudState()
                                }
                            }
                            0x0D -> { // PLAYER_INFORMATION (list of existing players already in the room)
                                if (m.body.size >= 5) {
                                    val bb = ByteBuffer.wrap(m.body).order(ByteOrder.LITTLE_ENDIAN)
                                    val count = bb.getInt(1).coerceIn(0, 16)
                                    var pos = 5
                                    for (idx in 0 until count) {
                                        if (pos >= m.body.size) break
                                        val (pName, afterName) = KailleraWire.readZStr(m.body, pos)
                                        val pPing = if (afterName + 4 <= m.body.size) bb.getInt(afterName) else 0
                                        val norm = pName.trim().lowercase(Locale.ROOT)
                                        if (norm.isNotEmpty()) {
                                            joinedPlayers.add(norm)
                                            updateRoomPlayer(pName, pPing, isSelf = norm == localUsernameKey)
                                        }
                                        pos = afterName + 7 // ping(4) + userId(2) + connType(1)
                                    }
                                    connectedPlayersCount = joinedPlayers.size.coerceAtLeast(1)
                                    updateHudState()
                                }
                            }
                            0x0C -> { // PLAYER_JOINED
                                val joinedUser = parseJoinedUsername(m.body)
                                val normalized = joinedUser?.lowercase(Locale.ROOT).orEmpty()
                                if (normalized.isNotEmpty() && normalized != localUsernameKey) {
                                    joinedPlayers.add(normalized)
                                    val pingVal =
                                        if (m.body.size >= 5) {
                                            val (_, afterName) = KailleraWire.readZStr(m.body, 5)
                                            if (afterName + 4 <= m.body.size) {
                                                ByteBuffer.wrap(m.body).order(ByteOrder.LITTLE_ENDIAN).getInt(afterName)
                                            } else {
                                                0
                                            }
                                        } else {
                                            0
                                        }
                                    updateRoomPlayer(joinedUser!!, pingVal, isSelf = false)
                                    appendChatMessage("Sistema", "$joinedUser entrou na sala!", isSystem = true)
                                }
                                connectedPlayersCount = joinedPlayers.size.coerceAtLeast(1)
                                updateHudState()
                                if (config.isHost && !inGame && joinedPlayers.size >= 2) {
                                    if (manualStartLobby) {
                                        emitStatus("Jogador entrou (${joinedPlayers.size} na sala)! Pressione START para iniciar.")
                                    } else {
                                        val startBody =
                                            ByteBuffer.allocate(5).order(ByteOrder.LITTLE_ENDIAN)
                                                .put(0.toByte())
                                                .putShort(0xFFFF.toShort())
                                                .put(0xFF.toByte())
                                                .put(0xFF.toByte())
                                                .array()
                                        sendMsg(0x11, startBody)
                                    }
                                }
                            }
                            0x10 -> { // CLOSE_GAME
                                if (!config.isHost && !inGame && m.body.size >= 5) {
                                    val closedGameId = ByteBuffer.wrap(m.body).order(ByteOrder.LITTLE_ENDIAN).getInt(1)
                                    if (closedGameId == config.kailleraGameId) {
                                        throw IllegalStateException("Sala Kaillera foi encerrada pelo host.")
                                    }
                                }
                            }
                            0x11 -> { // START_GAME (EmuLinker-K: [0x00][frameDelay:u16LE][playerNum:u8][numPlayers:u8])
                                synchronized(incomingCache) { incomingCache.clear() }
                                synchronized(outgoingCache) { outgoingCache.clear() }
                                if (m.body.size >= 5) {
                                    val serverDelay =
                                        (m.body[1].toInt() and 0xFF) or ((m.body[2].toInt() and 0xFF) shl 8)
                                    if (serverDelay in 1..15) {
                                        frameDelay = serverDelay
                                    }
                                    val playerNum = (m.body[3].toInt() and 0xFF).coerceIn(1, 4)
                                    localPortIndex = playerNum - 1
                                    val totalPlayers = (m.body[4].toInt() and 0xFF).coerceIn(1, 4)
                                    connectedPlayersCount = maxOf(totalPlayers, joinedPlayers.size)
                                } else {
                                    connectedPlayersCount = maxOf(2, joinedPlayers.size)
                                }
                                awaitingAllReady = true
                                isConnecting = false
                                isPeerConnected = true
                                _gameStarted.value = true
                                if (!manualStartLobby) {
                                    readyToPlaySent.set(true)
                                    sendMsg(0x15, byteArrayOf(0)) // READY_TO_PLAY
                                }
                                emitStatus("Kaillera sincronizando (Jogador ${localPortIndex + 1}, delay ${frameDelay}f)...")
                            }
                            0x15 -> { // ALL_READY: all players ready -> reset caches (UserReadyAction.kt:23) and begin gameplay
                                synchronized(incomingCache) { incomingCache.clear() }
                                synchronized(outgoingCache) { outgoingCache.clear() }
                                awaitingAllReady = false
                                isConnecting = false
                                isPeerConnected = true
                                if (!inGame) {
                                    inGame = true
                                    emitStatus("Kaillera conectado! Você é o Jogador ${localPortIndex + 1}.")
                                    startInputPump()
                                }
                            }
                            0x12 -> { // GAME_DATA
                                if (awaitingAllReady && !inGame) {
                                    // Fallback for legacy/mock servers that begin streaming GAME_DATA without echoing 0x15
                                    awaitingAllReady = false
                                    inGame = true
                                    startInputPump()
                                }
                                if (m.body.size >= 3) {
                                    val dataLen =
                                        (m.body[1].toInt() and 0xFF) or ((m.body[2].toInt() and 0xFF) shl 8)
                                    if (dataLen > 0 && m.body.size >= 3 + dataLen) {
                                        val payload = m.body.copyOfRange(3, 3 + dataLen)
                                        synchronized(incomingCache) {
                                            incomingCache.put(payload)
                                        }
                                        applyGameDataPayload(payload)
                                    }
                                }
                            }
                            0x13 -> { // GAME_CACHE_DATA
                                if (awaitingAllReady && !inGame) {
                                    awaitingAllReady = false
                                    inGame = true
                                    startInputPump()
                                }
                                if (m.body.size >= 2) {
                                    val cacheIdx = m.body[1].toInt() and 0xFF
                                    val payload = synchronized(incomingCache) { incomingCache.get(cacheIdx) }
                                    if (payload != null) {
                                        applyGameDataPayload(payload)
                                    }
                                }
                            }
                            0x17 -> { // SERVER_INFORMATION_MESSAGE
                                val (_, afterSender) = KailleraWire.readZStr(m.body, 0)
                                if (afterSender < m.body.size) {
                                    val msg = KailleraWire.readZStr(m.body, afterSender).first.trim()
                                    if (msg.isNotEmpty()) {
                                        lastServerInfoMessage = msg
                                        Timber.i("KailleraNetplay: server info: %s", msg)
                                    }
                                }
                            }
                            0x14 -> { // PLAYER_DROPPED
                                if (m.body.size > 1) {
                                    val (droppedUser, _) = KailleraWire.readZStr(m.body, 1)
                                    val normalized = droppedUser.trim().lowercase(Locale.ROOT)
                                    if (normalized.isNotEmpty() && normalized != localUsernameKey) {
                                        joinedPlayers.remove(normalized)
                                        removeRoomPlayer(droppedUser)
                                        appendChatMessage("Sistema", "${droppedUser.trim()} saiu da sala.", isSystem = true)
                                    }
                                }
                                releaseAllRemoteKeys()
                                connectedPlayersCount = joinedPlayers.size.coerceAtLeast(1)
                                isPeerConnected = joinedPlayers.size >= 2
                                emitStatus("Outro jogador saiu da sala Kaillera.")
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                if (!closed.get()) {
                    Timber.w(e, "KailleraNetplay: session error")
                    inGame = false
                    isConnecting = false
                    isPeerConnected = false
                    connectedPlayersCount = 1
                    releaseAllRemoteKeys()
                    val reason = e.message ?: "tempo esgotado"
                    _failureReason.value = reason
                    _roomReady.value = false
                    _connectionUnconfirmed.value = false
                    emitStatus("Kaillera indisponível ($reason). Conexão encerrada.")
                }
            } finally {
                pumpJob?.cancel()
                keepAliveJob?.cancel()
                runCatching { activeSocket?.close() }
                if (socket === activeSocket) socket = null
            }
        }
    }

    internal fun applyGameDataPayload(payload: ByteArray) {
        if (payload.size < 2) return
        val numPlayers = (payload.size / 2).coerceIn(1, 4)
        for (p in 0 until numPlayers) {
            if (p == localPortIndex) continue
            val off = p * 2
            val mask =
                (payload[off].toInt() and 0xFF) or
                    ((payload[off + 1].toInt() and 0xFF) shl 8)
            applyNetworkRemoteMask(p, mask)
        }
    }

    private fun startInputPump() {
        pumpJob?.cancel()
        val fallbackTickMs = FALLBACK_FRAME_MS * frameDelay
        pumpJob =
            scope.launch {
                while (!closed.get() && isActive && inGame) {
                    val triggeredByFrame = withTimeoutOrNull(fallbackTickMs) { inputSendTrigger.receive() } != null
                    if (closed.get() || !inGame) break
                    if (triggeredByFrame) {
                        sendLocalInputPacket()
                    } else {
                        val lastGl = lastGlFrameAtMs.get()
                        val now = System.currentTimeMillis()
                        if (lastGl == 0L || now - lastGl >= fallbackTickMs * 2) {
                            sendLocalInputPacket()
                        }
                    }
                }
            }
    }

    private fun sendLocalInputPacket() {
        val mask = localJoypadMask.get()
        val payload =
            byteArrayOf(
                (mask and 0xFF).toByte(),
                ((mask ushr 8) and 0xFF).toByte(),
            )
        val cachedIdx =
            synchronized(outgoingCache) {
                val existing = outgoingCache.indexOf(payload)
                if (existing >= 0) {
                    existing
                } else {
                    outgoingCache.put(payload)
                    -1
                }
            }
        if (cachedIdx >= 0) {
            sendMsg(0x13, byteArrayOf(0, cachedIdx.toByte()))
        } else {
            sendMsg(0x12, byteArrayOf(0, 2, 0, payload[0], payload[1]))
        }
    }

    private fun sendMsg(
        msgId: Int,
        body: ByteArray,
    ) {
        val sock = socket ?: return
        val addr = serverAddr ?: return
        if (gamePort <= 0) return
        synchronized(sendLock) {
            val seq = outSeq.getAndIncrement() and 0xFFFF
            val msg = KailleraMsg(seq, msgId, body)
            recentSentMsgs.addFirst(msg)
            while (recentSentMsgs.size > MAX_RETRANSMIT_WINDOW) {
                recentSentMsgs.removeLast()
            }
            val bytes = KailleraWire.encodeBundle(recentSentMsgs.toList())
            runCatching { sock.send(DatagramPacket(bytes, bytes.size, addr, gamePort)) }
        }
    }

    private fun resendRecentMessages() {
        val sock = socket ?: return
        synchronized(sendLock) {
            if (recentSentMsgs.isEmpty()) return
            val bytes = KailleraWire.encodeBundle(recentSentMsgs.toList())
            sock.send(DatagramPacket(bytes, bytes.size))
        }
    }

    override fun isGameplayKey(keyCode: Int): Boolean = keyCodeToBit(keyCode) != null

    override fun sendLocalKey(
        action: Int,
        keyCode: Int,
    ) {
        val bit = keyCodeToBit(keyCode) ?: return
        while (true) {
            val prev = localJoypadMask.get()
            val next = if (action == KeyEvent.ACTION_DOWN) prev or (1 shl bit) else prev and (1 shl bit).inv()
            if (localJoypadMask.compareAndSet(prev, next)) break
        }
    }

    override fun sendLocalAnalog(
        source: Int,
        xAxis: Float,
        yAxis: Float,
    ) {
        // Digital mapping for Kaillera 16-bit joypad packet
        val deadzone = 0.35f
        if (source == GLRetroView.MOTION_SOURCE_ANALOG_LEFT || source == GLRetroView.MOTION_SOURCE_DPAD) {
            sendLocalKey(if (xAxis < -deadzone) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT)
            sendLocalKey(if (xAxis > deadzone) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT)
            sendLocalKey(if (yAxis < -deadzone) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_UP)
            sendLocalKey(if (yAxis > deadzone) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN)
        }
    }

    override fun sendPause(paused: Boolean) = Unit

    override fun sendReset() = Unit

    override fun onEmulatorFrameRendered() {
        flushPendingRemoteReleases()
        val frame = frameCounter.incrementAndGet()
        lastGlFrameAtMs.set(System.currentTimeMillis())
        _hudState.value = _hudState.value.copy(currentFrame = frame)
        if (inGame && !closed.get() && frame % frameDelay == 0) {
            inputSendTrigger.trySend(Unit)
        }
    }

    override fun requestResync() = Unit

    override fun requestToggleSpectatorOrPlay() = Unit

    override fun sendChatMessage(text: String) {
        val clean = text.trim().take(120)
        if (clean.isEmpty() || closed.get() || gamePort <= 0) return
        val body = byteArrayOf(0) + "$clean\u0000".toByteArray(Charsets.ISO_8859_1)
        sendMsg(0x08, body)
    }

    private fun applyNetworkRemoteMask(
        port: Int,
        networkMask: Int,
    ) {
        synchronized(remoteMaskLock) {
            val idx = port.coerceIn(0, remoteJoypadMasks.lastIndex)
            val prevNetwork = latestNetworkMasks[idx]
            val newlyPressed = networkMask and prevNetwork.inv()
            pendingDownMasks[idx] = pendingDownMasks[idx] or newlyPressed
            latestNetworkMasks[idx] = networkMask
            val effectiveMask = networkMask or pendingDownMasks[idx]
            applyRemoteJoypadMaskLocked(port, effectiveMask)
        }
    }

    private fun flushPendingRemoteReleases() {
        synchronized(remoteMaskLock) {
            for (port in remoteJoypadMasks.indices) {
                if (pendingDownMasks[port] == 0) continue
                pendingDownMasks[port] = 0
                val latest = latestNetworkMasks[port]
                if (remoteJoypadMasks[port] != latest) {
                    applyRemoteJoypadMaskLocked(port, latest)
                }
            }
        }
    }

    private fun applyRemoteJoypadMaskLocked(
        port: Int,
        newMask: Int,
    ) {
        val idx = port.coerceIn(0, remoteJoypadMasks.lastIndex)
        val oldMask = remoteJoypadMasks[idx]
        if (oldMask == newMask) return
        remoteJoypadMasks[idx] = newMask
        val diff = oldMask xor newMask
        for (bit in 0 until 16) {
            if ((diff and (1 shl bit)) != 0) {
                val kc = bitToKeyCode(bit) ?: continue
                val action = if ((newMask and (1 shl bit)) != 0) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP
                remoteKeyCallback(action, kc, port)
            }
        }
        if ((diff and DPAD_BITS_MASK) != 0) {
            val up = (newMask and (1 shl 4)) != 0
            val down = (newMask and (1 shl 5)) != 0
            val left = (newMask and (1 shl 6)) != 0
            val right = (newMask and (1 shl 7)) != 0
            val dx = (if (right) 1f else 0f) - (if (left) 1f else 0f)
            val dy = (if (down) 1f else 0f) - (if (up) 1f else 0f)
            remoteMotionCallback(GLRetroView.MOTION_SOURCE_DPAD, dx, dy, port)
        }
    }

    private fun releaseAllRemoteKeys() {
        synchronized(remoteMaskLock) {
            for (port in remoteJoypadMasks.indices) {
                pendingDownMasks[port] = 0
                latestNetworkMasks[port] = 0
                val oldMask = remoteJoypadMasks[port]
                if (oldMask == 0) continue
                remoteJoypadMasks[port] = 0
                for (bit in 0 until 16) {
                    if ((oldMask and (1 shl bit)) != 0) {
                        val kc = bitToKeyCode(bit) ?: continue
                        remoteKeyCallback(KeyEvent.ACTION_UP, kc, port)
                    }
                }
                if ((oldMask and DPAD_BITS_MASK) != 0) {
                    remoteMotionCallback(GLRetroView.MOTION_SOURCE_DPAD, 0f, 0f, port)
                }
            }
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        inGame = false
        isPeerConnected = false
        isConnecting = false
        _roomReady.value = false
        _connectionUnconfirmed.value = false
        releaseAllRemoteKeys()
        pumpJob?.cancel()
        keepAliveJob?.cancel()
        inputSendTrigger.close()
        // Valid EmuLinker-K QuitRequest (0x01): empty username (0x00) + userId 0xFFFF + message
        val quitBody = byteArrayOf(0, 0xFF.toByte(), 0xFF.toByte()) + "bye\u0000".toByteArray(Charsets.ISO_8859_1)
        runCatching { sendMsg(0x01, quitBody) }
        synchronized(sendLock) {
            recentSentMsgs.clear()
        }
        synchronized(incomingCache) { incomingCache.clear() }
        synchronized(outgoingCache) { outgoingCache.clear() }
        runCatching { socket?.close() }
        socket = null
        updateHudState()
        scope.cancel()
    }

    private fun keyCodeToBit(keyCode: Int): Int? =
        when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_B -> 0
            KeyEvent.KEYCODE_BUTTON_Y -> 1
            KeyEvent.KEYCODE_BUTTON_SELECT -> 2
            KeyEvent.KEYCODE_BUTTON_START -> 3
            KeyEvent.KEYCODE_DPAD_UP -> 4
            KeyEvent.KEYCODE_DPAD_DOWN -> 5
            KeyEvent.KEYCODE_DPAD_LEFT -> 6
            KeyEvent.KEYCODE_DPAD_RIGHT -> 7
            KeyEvent.KEYCODE_BUTTON_A -> 8
            KeyEvent.KEYCODE_BUTTON_X -> 9
            KeyEvent.KEYCODE_BUTTON_L1 -> 10
            KeyEvent.KEYCODE_BUTTON_R1 -> 11
            KeyEvent.KEYCODE_BUTTON_L2 -> 12
            KeyEvent.KEYCODE_BUTTON_R2 -> 13
            KeyEvent.KEYCODE_BUTTON_THUMBL -> 14
            KeyEvent.KEYCODE_BUTTON_THUMBR -> 15
            else -> null
        }

    private fun bitToKeyCode(bit: Int): Int? =
        when (bit) {
            0 -> KeyEvent.KEYCODE_BUTTON_B
            1 -> KeyEvent.KEYCODE_BUTTON_Y
            2 -> KeyEvent.KEYCODE_BUTTON_SELECT
            3 -> KeyEvent.KEYCODE_BUTTON_START
            4 -> KeyEvent.KEYCODE_DPAD_UP
            5 -> KeyEvent.KEYCODE_DPAD_DOWN
            6 -> KeyEvent.KEYCODE_DPAD_LEFT
            7 -> KeyEvent.KEYCODE_DPAD_RIGHT
            8 -> KeyEvent.KEYCODE_BUTTON_A
            9 -> KeyEvent.KEYCODE_BUTTON_X
            10 -> KeyEvent.KEYCODE_BUTTON_L1
            11 -> KeyEvent.KEYCODE_BUTTON_R1
            12 -> KeyEvent.KEYCODE_BUTTON_L2
            13 -> KeyEvent.KEYCODE_BUTTON_R2
            14 -> KeyEvent.KEYCODE_BUTTON_THUMBL
            15 -> KeyEvent.KEYCODE_BUTTON_THUMBR
            else -> null
        }
}

/**
 * Lightweight pre-game Kaillera / EmuLinker-K v0.83 lobby chat client (`0x07` Global Chat).
 * Allows players to converse in the server lobby before launching a game room, then disconnects
 * cleanly with a valid `QuitRequest (0x01, 0xFFFF)` before the game session opens its own slot.
 */
class KailleraLobbyChatClient(
    private val host: String,
    private val port: Int,
    username: String,
    private val serverLabel: String = "",
) {
    private val localUsername: String = username.trim().take(24).ifBlank { "VideoGame" }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val closed = AtomicBoolean(false)
    private val started = AtomicBoolean(false)
    private val outSeq = AtomicInteger(0)
    private val sendLock = Any()
    private val recentSentMsgs = ArrayDeque<KailleraMsg>(5)
    private val msgIdCounter = AtomicLong(1L)

    @Volatile
    private var socket: DatagramSocket? = null

    @Volatile
    private var serverAddr: InetAddress? = null

    @Volatile
    private var gamePort: Int = 0

    private val _messages = MutableStateFlow<List<MultiplayerChatMessage>>(emptyList())
    val messages: StateFlow<List<MultiplayerChatMessage>> = _messages.asStateFlow()

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()
    private val _connectionUnconfirmed = MutableStateFlow(false)
    val connectionUnconfirmed: StateFlow<Boolean> = _connectionUnconfirmed.asStateFlow()

    private val _statusText = MutableStateFlow("Conectando ao chat Kaillera...")
    val statusText: StateFlow<String> = _statusText.asStateFlow()

    private val _onlineUsersCount = MutableStateFlow(0)
    val onlineUsersCount: StateFlow<Int> = _onlineUsersCount.asStateFlow()

    private val onlineUsers = LinkedHashSet<String>()

    fun start() {
        if (closed.get() || !started.compareAndSet(false, true)) return
        scope.launch {
            if (closed.get() || !isActive) return@launch
            var keepAliveJob: Job? = null
            var activeSocket: DatagramSocket? = null
            try {
                val label = serverLabel.ifBlank { "$host:$port" }
                _statusText.value = "Conectando a $label..."
                val addr = InetAddress.getByName(host)
                serverAddr = addr
                val sock = DatagramSocket()
                activeSocket = sock
                sock.soTimeout = 1_200
                socket = sock
                if (closed.get() || !isActive) return@launch

                val hello = "HELLO0.83\u0000".toByteArray(Charsets.ISO_8859_1)
                val buf = ByteArray(16384)
                val respPkt = DatagramPacket(buf, buf.size)
                var receivedHello = false
                for (attempt in 0 until 3) {
                    sock.send(DatagramPacket(hello, hello.size, addr, port))
                    try {
                        respPkt.length = buf.size
                        sock.receive(respPkt)
                        if (respPkt.address == addr && respPkt.port == port) {
                            receivedHello = true
                            break
                        }
                    } catch (_: SocketTimeoutException) {
                        // retry HELLO
                    }
                }
                if (!receivedHello) throw SocketTimeoutException("Servidor Kaillera não respondeu.")
                val respStr = String(respPkt.data, 0, respPkt.length, Charsets.ISO_8859_1)
                if (respStr.startsWith("TOO")) throw IllegalStateException("Servidor Kaillera está cheio.")
                if (!respStr.startsWith("HELLOD00D")) throw IllegalStateException("Handshake recusado ($respStr).")
                gamePort = respStr.removePrefix("HELLOD00D").substringBefore('\u0000').trim().toInt()
                require(gamePort in 1..65535) { "Porta Kaillera inválida." }
                sock.connect(addr, gamePort)

                val userInfo =
                    ByteArrayOutputStream().apply {
                        write("$localUsername\u0000".toByteArray(Charsets.ISO_8859_1))
                        write("VideoGame 1.17\u0000".toByteArray(Charsets.ISO_8859_1))
                        write(2)
                    }.toByteArray()
                sendMsg(0x03, userInfo)

                var loggedIn = false
                val receiveWindow = KailleraReceiveWindow()
                val loginDeadlineNs = System.nanoTime() + 10_000_000_000L
                var lastServerMessageNs = System.nanoTime()
                sock.soTimeout = 1_000

                keepAliveJob =
                    launch {
                        while (!closed.get() && isActive) {
                            delay(15_000L)
                            if (loggedIn) sendMsg(0x09, byteArrayOf(0))
                        }
                    }

                while (!closed.get() && isActive) {
                    _connectionUnconfirmed.value = MultiplayerUiPolicy.confirmationOverdue(loggedIn, lastServerMessageNs, System.nanoTime())
                    if (!loggedIn && System.nanoTime() >= loginDeadlineNs) {
                        throw SocketTimeoutException("Login no chat Kaillera sem resposta.")
                    }
                    val pkt = DatagramPacket(buf, buf.size)
                    try {
                        sock.receive(pkt)
                    } catch (_: SocketTimeoutException) {
                        if (!loggedIn) resendRecentMessages()
                        continue
                    }
                    val decoded =
                        runCatching {
                            receiveWindow.accept(KailleraWire.decodeBundle(pkt.data, pkt.length))
                        }.getOrDefault(emptyList())
                    for (m in decoded) {
                        lastServerMessageNs = System.nanoTime()
                        _connectionUnconfirmed.value = false
                        when (m.id) {
                            0x05 -> { // SERVER_ACK -> CLIENT_ACK
                                val ack =
                                    ByteBuffer.allocate(17).order(ByteOrder.LITTLE_ENDIAN)
                                        .put(0.toByte()).putInt(0).putInt(1).putInt(2).putInt(3).array()
                                sendMsg(0x06, ack)
                            }
                            0x04 -> { // SERVER_STATUS (may arrive in multiple chunks on EmuLinker-K)
                                parseStatusUsers(m.body)
                                if (!loggedIn) {
                                    loggedIn = true
                                    _isConnected.value = true
                                    _statusText.value = "Conectado ao chat de $label"
                                    appendMessage("Sistema", "Conectado ao lobby de $label.", isSystem = true)
                                }
                            }
                            0x02 -> { // USER_JOINED
                                val (user, _) = KailleraWire.readZStr(m.body, 0)
                                val clean = user.trim()
                                if (clean.isNotEmpty() && onlineUsers.add(clean.lowercase(Locale.ROOT))) {
                                    _onlineUsersCount.value = onlineUsers.size
                                }
                            }
                            0x01 -> { // USER_QUIT
                                val (user, _) = KailleraWire.readZStr(m.body, 0)
                                val clean = user.trim()
                                if (clean.isNotEmpty()) {
                                    onlineUsers.remove(clean.lowercase(Locale.ROOT))
                                    _onlineUsersCount.value = onlineUsers.size
                                }
                                if (clean.equals(localUsername, ignoreCase = true)) {
                                    throw IllegalStateException("Desconectado pelo servidor.")
                                }
                            }
                            0x07, 0x08 -> { // GLOBAL_CHAT / GAME_CHAT
                                val (sender, afterSender) = KailleraWire.readZStr(m.body, 0)
                                if (afterSender < m.body.size) {
                                    val msg = KailleraWire.readZStr(m.body, afterSender).first
                                    appendMessage(sender, msg, isSystem = false)
                                }
                            }
                            0x17 -> { // SERVER_INFORMATION_MESSAGE
                                val (_, afterSender) = KailleraWire.readZStr(m.body, 0)
                                if (afterSender < m.body.size) {
                                    val msg = KailleraWire.readZStr(m.body, afterSender).first.trim()
                                    if (msg.isNotEmpty()) {
                                        appendMessage("Servidor", msg, isSystem = true)
                                    }
                                }
                            }
                            0x16 -> { // CONNECTION_REJECTED
                                val (_, afterName) = KailleraWire.readZStr(m.body, 0)
                                val reason =
                                    if (afterName + 2 < m.body.size) {
                                        KailleraWire.readZStr(m.body, afterName + 2).first
                                    } else {
                                        "Login recusado"
                                    }
                                throw IllegalStateException(KailleraNetplaySession.translateServerReason(reason))
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                if (!closed.get()) {
                    _isConnected.value = false
                    _connectionUnconfirmed.value = false
                    val reason = e.message?.take(80) ?: "tempo esgotado"
                    _statusText.value = "Chat offline: $reason"
                    appendMessage("Sistema", "Conexão encerrada: $reason", isSystem = true)
                }
            } finally {
                keepAliveJob?.cancel()
                runCatching { activeSocket?.close() }
                if (socket === activeSocket) socket = null
            }
        }
    }

    fun sendGlobalChat(text: String) {
        val clean = text.trim().take(120)
        if (clean.isEmpty() || closed.get() || !_isConnected.value || gamePort <= 0) return
        scope.launch {
            val body = byteArrayOf(0) + "$clean\u0000".toByteArray(Charsets.ISO_8859_1)
            sendMsg(0x07, body)
        }
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        _isConnected.value = false
        val quitBody = byteArrayOf(0, 0xFF.toByte(), 0xFF.toByte()) + "bye\u0000".toByteArray(Charsets.ISO_8859_1)
        runCatching { sendMsg(0x01, quitBody) }
        synchronized(sendLock) { recentSentMsgs.clear() }
        runCatching { socket?.close() }
        socket = null
        scope.cancel()
    }

    private fun parseStatusUsers(body: ByteArray) {
        if (body.size < 9) return
        val bb = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN)
        val numUsers = bb.getInt(1).coerceIn(0, 1000)
        var pos = 9
        onlineUsers.add(localUsername.lowercase(Locale.ROOT))
        for (u in 0 until numUsers) {
            if (pos >= body.size) break
            val (name, afterName) = KailleraWire.readZStr(body, pos)
            val clean = name.trim()
            if (clean.isNotEmpty()) onlineUsers.add(clean.lowercase(Locale.ROOT))
            pos = afterName + 8 // ping(4) + status(1) + userId(2) + connType(1)
        }
        _onlineUsersCount.value = onlineUsers.size
    }

    private fun appendMessage(
        sender: String,
        text: String,
        isSystem: Boolean,
    ) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return
        val cleanSender = sender.trim().ifBlank { "Servidor" }
        val isSelf = !isSystem && cleanSender.equals(localUsername, ignoreCase = true)
        val entry =
            MultiplayerChatMessage(
                id = msgIdCounter.getAndIncrement(),
                sender = cleanSender,
                text = cleanText,
                isSystem = isSystem,
                isSelf = isSelf,
            )
        _messages.value = (_messages.value + entry).takeLast(150)
    }

    private fun sendMsg(
        msgId: Int,
        body: ByteArray,
    ) {
        val sock = socket ?: return
        val addr = serverAddr ?: return
        if (gamePort <= 0) return
        synchronized(sendLock) {
            val seq = outSeq.getAndIncrement() and 0xFFFF
            val msg = KailleraMsg(seq, msgId, body)
            recentSentMsgs.addFirst(msg)
            while (recentSentMsgs.size > 5) recentSentMsgs.removeLast()
            val bytes = KailleraWire.encodeBundle(recentSentMsgs.toList())
            runCatching { sock.send(DatagramPacket(bytes, bytes.size, addr, gamePort)) }
        }
    }

    private fun resendRecentMessages() {
        val sock = socket ?: return
        synchronized(sendLock) {
            if (recentSentMsgs.isEmpty()) return
            val bytes = KailleraWire.encodeBundle(recentSentMsgs.toList())
            runCatching { sock.send(DatagramPacket(bytes, bytes.size)) }
        }
    }
}
