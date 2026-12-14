package com.swordfish.lemuroid.app.shared.hub

import android.content.Context
import android.net.wifi.WifiManager
import android.view.KeyEvent
import com.swordfish.libretrodroid.GLRetroView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import timber.log.Timber
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.net.URL
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.LockSupport
import java.util.zip.Deflater

/**
 * Audited RetroArch Netplay Protocol (v5-v8) + Official MITM Relay (`RATS`/`RATL`/`RATP`)
 * + Public Lobby (`lobby.libretro.com/add`) + Deterministic Lockstep & `VGU1` UDP engine for VideoGame.
 *
 * Supports multi-peer Host (2-4 players + concurrent spectators), password authentication,
 * cross-ABI protection (32-bit TV <-> 64-bit phone), deterministic Frame-0 Lockstep over
 * GGPO-style 8-frame redundant UDP (`VGU1`) with TCP fallback, sub-frame latch for external
 * RetroArch rooms, dual D-Pad (`MOTION_SOURCE_DPAD`) injection, active RTT ping measurement,
 * token-authenticated LAN ROM sharing, and NSD/mDNS LAN discovery.
 */
class MultiplayerNetplaySession(
    private val config: MultiplayerSessionConfig,
    private val onStatusNotice: (String) -> Unit,
    private val onRemoteKeyEvent: (action: Int, keyCode: Int, port: Int) -> Unit,
    private val onRemoteMotionEvent: (source: Int, x: Float, y: Float, port: Int) -> Unit,
    private val onRequestSerializeState: () -> ByteArray?,
    private val onApplyRemoteState: (ByteArray) -> Unit,
    private val appContext: Context? = null,
    private val onStallRequested: (Int) -> Unit = {},
    private val onRemoteReset: () -> Unit = {},
    private val onPeerCountChanged: (Int, Int) -> Unit = { _, _ -> },
    private val onLockstepModeChanged: (Boolean) -> Unit = {},
    private val onStepLockstepFrame: (((() -> Unit)) -> Boolean)? = null,
) : NetplaySessionHandle {
    private class PeerConnection(
        val clientNum: Int,
        val socket: Socket,
        val output: DataOutputStream,
        val peerPlatformMagic: Int,
        val peerImplMagic: Int,
        val isDirectLan: Boolean,
        val writeLock: Any = Any(),
        @Volatile var nick: String = "Jogador",
        @Volatile var peerUsesZlib: Boolean = true,
        @Volatile var negotiatedProtocol: Int = HIGH_PROTOCOL_VERSION,
        @Volatile var assignedPort: Int? = null,
        @Volatile var pingMs: Int? = null,
        @Volatile var udpAddress: SocketAddress? = null,
        @Volatile var udpActive: Boolean = false,
    ) {
        val isPlaying: Boolean
            get() = assignedPort != null
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val txExecutor: ExecutorService =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "netplay-tx").apply { isDaemon = true }
        }
    private val closed = AtomicBoolean(false)
    private val secureRandom = SecureRandom()
    private val localPlatformMagic: Int = detectLocalPlatformMagic()

    // Lockstep & Frame-Latch engines
    private val lockstepEngine = LockstepFrameSyncEngine(capacity = 512)
    private val remoteInputLatch = RemoteInputFrameLatch()
    private val epochCounter = AtomicInteger(0)
    private val lockstepDriverStarted = AtomicBoolean(false)

    @Volatile
    private var currentEpochId: Int = 0

    @Volatile
    private var isVideoGameLockstepActive: Boolean = false

    @Volatile
    private var lastScheduledLocalFrame: Int = 0

    @Volatile
    private var lockstepPendingSnapshot: LockstepFrameSnapshot? = null

    @Volatile
    private var lockstepWaitSinceNs: Long = 0L

    @Volatile
    private var lastUdpResendNs: Long = 0L

    @Volatile
    private var lockstepDriverThread: Thread? = null

    // UDP fast channel (`VGU1`)
    @Volatile
    private var udpFastSocket: DatagramSocket? = null

    @Volatile
    private var udpClientTargetAddress: InetSocketAddress? = null

    @Volatile
    private var clientUdpActive: Boolean = false

    // Multi-peer Host state
    private val peers = ConcurrentHashMap<Int, PeerConnection>()
    // Accepted/connecting sockets have an owner even before the RetroArch handshake admits them.
    private val pendingHostSockets = ConcurrentHashMap<Socket, Boolean>()
    private val reservedClientNums = HashSet<Int>()
    private val portAllocationLock = Any()

    // Client-side connection state
    private val clientWriteLock = Any()

    @Volatile
    private var clientSocket: Socket? = null

    @Volatile
    private var clientOutputStream: DataOutputStream? = null

    @Volatile
    private var clientPingMs: Int? = null

    @Volatile
    private var connectedHostImplMagic: Int = 0

    @Volatile
    private var connectedHostPlatformMagic: Int = 0

    @Volatile
    private var useMitmClient: Boolean = false

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var boundServerPort: Int = config.port

    @Volatile
    private var relayControlSocket: Socket? = null

    @Volatile
    private var lanBeaconSocket: DatagramSocket? = null

    @Volatile
    private var romShareServerSocket: ServerSocket? = null

    @Volatile
    private var boundRomSharePort: Int = 0

    @Volatile
    private var nsdRegistration: Closeable? = null

    @Volatile
    private var currentRoomAddress: String = ""

    @Volatile
    private var lastStatusText: String = ""

    val boundPort: Int
        get() = boundServerPort

    val boundRomPort: Int
        get() = boundRomSharePort

    val activeRomShareToken: String =
        config.romShareToken.ifBlank { LanDiscoveryHelper.generateSessionToken() }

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
    private var myClientNum: Int = if (config.isHost) 0 else 1

    @Volatile
    private var peerUsesZlib: Boolean = true

    @Volatile
    private var negotiatedProtocol: Int = HIGH_PROTOCOL_VERSION

    @Volatile
    private var clientInputWords: Int = 1

    @Volatile
    private var clientIsPlaying: Boolean = false

    @Volatile
    private var isRemotePaused: Boolean = false

    override val isPlayingLocally: Boolean
        get() = config.isHost || clientIsPlaying

    override val handlesLocalInputInjection: Boolean
        get() = isVideoGameLockstepActive && !isRemotePaused && !closed.get()

    private val hostMaxPlayers: Int
        get() = config.maxPlayers.coerceIn(2, 4)

    private val hostDeviceType: Int
        get() = if (isAnalogSystem(config.consoleId)) RETRO_DEVICE_ANALOG else RETRO_DEVICE_JOYPAD

    private val hostInputWords: Int
        get() = inputWordsForDevice(hostDeviceType)

    private val hostConfigDevices: IntArray by lazy {
        IntArray(MAX_INPUT_DEVICES) { if (it < hostMaxPlayers) hostDeviceType else 0 }
    }

    private val hostFrame = AtomicInteger(0)
    private val clientSendFrame = AtomicInteger(0)
    private val lastClientSentFrame = AtomicInteger(Int.MIN_VALUE)
    private val lastEmulatorFrameMs = AtomicLong(0L)
    private val localJoypadMask = AtomicInteger(0)
    private val localAnalogLeft = AtomicInteger(0)
    private val localAnalogRight = AtomicInteger(0)
    private val appliedJoypadMasks = IntArray(4)
    private val appliedAnalogLeft = IntArray(4)
    private val appliedAnalogRight = IntArray(4)
    private val clientPortMap = ConcurrentHashMap<Int, Int>()

    private val lastReportedPlayers = AtomicInteger(1)
    private val lastReportedSpectators = AtomicInteger(0)

    private val _hudState =
        MutableStateFlow(
            NetplayHudState(
                protocol = config.protocol,
                role = if (config.isHost) NetplayRole.HOST else NetplayRole.SPECTATOR,
                localPortIndex = if (config.isHost) 0 else 1,
                isConnecting = !config.isHost,
                isPeerConnected = false,
                connectedPlayers = 1,
                maxPlayers = config.maxPlayers.coerceIn(2, 4),
                spectatorCount = 0,
                pingMs = null,
                currentFrame = 0,
                roomAddress = "",
                statusText = "",
                supportsSavestateSync = config.supportsSavestateSync,
                delayFrames = 0,
                transportMode = "",
            ),
        )
    override val hudState: StateFlow<NetplayHudState> = _hudState.asStateFlow()

    private val chatIdCounter = AtomicLong(1L)
    private val _chatMessages = MutableStateFlow<List<MultiplayerChatMessage>>(emptyList())
    override val chatMessages: StateFlow<List<MultiplayerChatMessage>> = _chatMessages.asStateFlow()

    private fun appendChatMessage(
        sender: String,
        text: String,
        isSystem: Boolean = false,
        notifyUi: Boolean = true,
    ) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return
        val cleanSender = sender.trim().ifBlank { "Jogador" }
        val isSelf = !isSystem && cleanSender.equals(config.hostDisplayName, ignoreCase = true)
        val entry =
            MultiplayerChatMessage(
                id = chatIdCounter.getAndIncrement(),
                sender = cleanSender,
                text = cleanText,
                isSystem = isSystem,
                isSelf = isSelf,
            )
        _chatMessages.value = (_chatMessages.value + entry).takeLast(120)
        if (notifyUi && !isSystem && !isSelf) {
            onStatusNotice("💬 $cleanSender: $cleanText")
        }
    }

    override fun start() {
        if (config.isHost) {
            startPublicAndLanHost()
        } else {
            startRetroArchClient()
        }
    }

    private fun emitStatusNotice(message: String) {
        lastStatusText = message
        updateHudState()
        onStatusNotice(message)
    }

    private fun canTransferBinaryState(peerPlatformMagic: Int): Boolean =
        // LibretroDroid does not expose per-core serialization quirks. A console name
        // cannot establish portability; keep the real platform identity requirement.
        config.supportsSavestateSync && peerPlatformMagic == localPlatformMagic

    private fun isVideoGamePeerConnected(): Boolean =
        if (config.isHost) {
            peers.values.any { it.peerImplMagic == IMPL_MAGIC }
        } else {
            isPeerConnected && connectedHostImplMagic == IMPL_MAGIC
        }

    private fun isUdpActive(): Boolean =
        if (config.isHost) {
            peers.values.any { it.udpActive }
        } else {
            clientUdpActive
        }

    private fun currentPlayerCount(): Int =
        if (config.isHost) {
            1 + peers.values.count { it.isPlaying }
        } else if (isPeerConnected) {
            val mapped = clientPortMap.size
            if (mapped > 0) mapped else if (clientIsPlaying) 2 else 1
        } else {
            1
        }

    private fun currentSpectatorCount(): Int =
        if (config.isHost) {
            peers.values.count { !it.isPlaying }
        } else if (isPeerConnected && !clientIsPlaying) {
            1
        } else {
            0
        }

    private fun updateHudState() {
        val players = currentPlayerCount()
        val spectators = currentSpectatorCount()
        val role =
            when {
                config.isHost -> NetplayRole.HOST
                clientIsPlaying -> NetplayRole.PLAYER
                else -> NetplayRole.SPECTATOR
            }
        val ping =
            if (config.isHost) {
                peers.values.mapNotNull { it.pingMs }.maxOrNull()
            } else {
                clientPingMs
            }
        val transportMode =
            when {
                isVideoGameLockstepActive && isUdpActive() -> "UDP LOCKSTEP"
                isVideoGameLockstepActive -> "TCP LOCKSTEP"
                !config.isHost && useMitmClient && isPeerConnected -> "RELAY"
                isPeerConnected -> "TCP"
                else -> ""
            }
        val delay = if (isVideoGameLockstepActive) lockstepEngine.currentDelayFrames() else 0
        _hudState.value =
            NetplayHudState(
                protocol = config.protocol,
                role = role,
                localPortIndex = localPortIndex,
                isConnecting = isConnecting,
                isPeerConnected = isPeerConnected,
                connectedPlayers = players,
                maxPlayers = hostMaxPlayers,
                spectatorCount = spectators,
                pingMs = ping,
                currentFrame = hostFrame.get(),
                roomAddress = currentRoomAddress,
                statusText = lastStatusText,
                supportsSavestateSync = config.supportsSavestateSync || isVideoGamePeerConnected(),
                delayFrames = delay,
                transportMode = transportMode,
            )
        val prevP = lastReportedPlayers.getAndSet(players)
        val prevS = lastReportedSpectators.getAndSet(spectators)
        if (prevP != players || prevS != spectators) {
            runCatching { onPeerCountChanged(players, spectators) }
        }
    }

    // =========================================================================
    // HOST MODE (Multi-Peer TCP + UDP VGU1 + Public MITM Relay + Lobby + LAN/NSD)
    // =========================================================================

    private fun startPublicAndLanHost() {
        // Shared fallback frame ticker for non-lockstep peers (e.g. external RetroArch clients)
        scope.launch {
            while (!closed.get() && scope.isActive) {
                if (isVideoGameLockstepActive || peers.isEmpty() || isRemotePaused) {
                    delay(250L)
                    continue
                }
                delay(17L)
                if (!isVideoGameLockstepActive && peers.isNotEmpty() && !isRemotePaused) {
                    val elapsed = System.currentTimeMillis() - lastEmulatorFrameMs.get()
                    if (elapsed > FALLBACK_FRAME_IDLE_MS) {
                        submitTx { advanceHostFrameAndBroadcastInput() }
                    }
                }
            }
        }

        // Shared active RTT ping loop for Host (every 2s, VideoGame peers only)
        scope.launch {
            while (!closed.get() && scope.isActive) {
                delay(PING_INTERVAL_MS)
                val activePeers = peers.values.filter { it.peerImplMagic == IMPL_MAGIC }
                if (activePeers.isNotEmpty()) {
                    val nowNanos = System.nanoTime()
                    for (peer in activePeers) {
                        writePeerPacket(peer) {
                            writeInt(CMD_PING_REQUEST)
                            writeInt(8)
                            writeLong(nowNanos)
                        }
                    }
                }
            }
        }

        // 1. Local TCP server + UDP VGU1 fast socket + LAN ROM share + LAN UDP broadcast responder + NSD/mDNS
        scope.launch {
            runCatching {
                val server = ServerSocket(config.port)
                serverSocket = server
                // close() may have run between socket creation and publication.
                if (closed.get() || !scope.isActive) {
                    server.close()
                    return@launch
                }
                boundServerPort = server.localPort
                val localIp = LanDiscoveryHelper.resolveLocalIpv4()
                currentRoomAddress =
                    if (localIp != null) "$localIp:$boundServerPort" else ":$boundServerPort"
                updateHudState()

                startHostUdpFastChannel(boundServerPort)
                startLanRomShareServer()
                startLanDiscoveryResponder(boundServerPort)
                registerLanNsdService(boundServerPort)

                if (config.relayHost.isBlank()) {
                    emitStatusNotice(
                        if (localIp != null) {
                            "Sala LAN criada em $localIp:$boundServerPort! Aguardando Jogador 2..."
                        } else {
                            "Sala LAN criada na porta $boundServerPort! Aguardando Jogador 2..."
                        },
                    )
                }
                while (!closed.get() && scope.isActive) {
                    val client =
                        try {
                            server.accept()
                        } catch (_: Exception) {
                            break
                        }
                    if (closed.get()) {
                        runCatching { client.close() }
                        break
                    }
                    if (trackPendingHostSocket(client)) {
                        scope.launch { runHostPeerSession(client, isDirectLan = true) }
                    }
                }
            }.onFailure { error ->
                if (!closed.get()) {
                    Timber.w(error, "Netplay: local listener failed on port %s", config.port)
                    if (config.relayHost.isBlank()) {
                        emitStatusNotice("Não foi possível hospedar na porta ${config.port}. Ela pode estar ocupada. Volte ao Multiplayer e escolha outra porta.")
                        close()
                    } else {
                        emitStatusNotice("Rede Local indisponível na porta ${config.port}; a conexão pelo relay será tratada separadamente.")
                    }
                }
            }
        }

        // 2. Public RetroArch MITM Relay + lobby.libretro.com/add announcement
        if (config.relayHost.isNotBlank()) {
            scope.launch {
                runPublicMitmRelayHost()
            }
        }
    }

    private fun startHostUdpFastChannel(port: Int) {
        val udp =
            runCatching {
                DatagramSocket(port).also { applyLowLatencyQos(it) }
            }.getOrNull() ?: return
        udpFastSocket = udp
        if (closed.get() || !scope.isActive) {
            udp.close()
            return
        }
        scope.launch {
            val buf = ByteArray(512)
            while (!closed.get() && scope.isActive) {
                val packet = DatagramPacket(buf, buf.size)
                try {
                    udp.receive(packet)
                    handleHostUdpPacket(packet)
                } catch (_: Exception) {
                    if (closed.get()) break
                }
            }
        }
    }

    private fun handleHostUdpPacket(packet: DatagramPacket) {
        val len = packet.length
        if (len < VGU1_HEADER_BYTES) return
        val bb = ByteBuffer.wrap(packet.data, 0, len)
        val magic = bb.int
        if (magic != VGU1_MAGIC) return
        val epochId = bb.int
        val senderClientNum = bb.get().toInt() and 0xFF
        val hasAnalogs = (bb.get().toInt() and 0xFF) != 0
        val count = (bb.get().toInt() and 0xFF).coerceIn(0, VGU1_MAX_HISTORY)

        val peer = peers[senderClientNum] ?: return
        peer.udpAddress = packet.socketAddress
        if (!peer.udpActive) {
            peer.udpActive = true
            updateHudState()
        }
        if (count == 0 || epochId != currentEpochId) return
        val assignedPort = peer.assignedPort ?: return
        if (assignedPort !in 1..3) return

        val entrySize = if (hasAnalogs) 16 else 8
        if (len < VGU1_HEADER_BYTES + count * entrySize) return

        val newEntries = ArrayList<Pair<Int, FramePortInput>>(count)
        for (i in 0 until count) {
            val frame = bb.int
            val mask = bb.int
            val analogL = if (hasAnalogs) bb.int else 0
            val analogR = if (hasAnalogs) bb.int else 0
            val input = FramePortInput(mask, analogL, analogR)
            if (lockstepEngine.recordInput(assignedPort, frame, input)) {
                newEntries.add(frame to input)
            }
        }

        // Relay to other connected peers in 3P/4P sessions
        if (newEntries.isNotEmpty() && peers.size > 1) {
            val rawCopy = packet.data.copyOf(len)
            for (other in peers.values) {
                if (other.clientNum == peer.clientNum) continue
                val otherUdp = other.udpAddress
                val sock = udpFastSocket
                if (otherUdp != null && sock != null) {
                    runCatching { sock.send(DatagramPacket(rawCopy, rawCopy.size, otherUdp)) }
                } else {
                    for ((frame, inp) in newEntries) {
                        val words = if (hasAnalogs) 3 else 1
                        writePeerPacket(other) {
                            writeInt(CMD_INPUT)
                            writeInt(8 + words * 4)
                            writeInt(frame)
                            writeInt(peer.clientNum)
                            writeInt(inp.joypadMask)
                            if (words >= 2) writeInt(inp.analogLeftPacked)
                            if (words >= 3) writeInt(inp.analogRightPacked)
                        }
                    }
                }
            }
        }
    }

    private fun registerLanNsdService(boundPort: Int) {
        val ctx = appContext ?: return
        val crcHex = String.format(Locale.US, "%08X", parseCrc32(config.gameCrcHex))
        val attrs =
            mapOf(
                "id" to "lan_${config.gameTitle.hashCode()}_$boundPort",
                "host" to config.hostDisplayName.take(31),
                "game" to config.gameTitle.take(64),
                "version" to config.romFileName.ifBlank { config.gameTitle }.take(64),
                "crc" to crcHex,
                "core" to normalizeRetroArchCoreName(config.coreName, config.consoleId),
                "consoleId" to config.consoleId,
                "romPort" to boundRomSharePort.toString(),
                "romToken" to activeRomShareToken,
                "hasPassword" to if (config.roomPassword.isNotBlank()) "1" else "0",
            )
        val serviceName = "${config.hostDisplayName.take(24)}-${config.gameTitle.take(24)}".ifBlank { "VideoGame" }
        nsdRegistration = LanDiscoveryHelper.registerNsdService(ctx, boundPort, serviceName, attrs)
    }

    private suspend fun runPublicMitmRelayHost() {
        var announceJob: Job? = null
        var controlSocket: Socket? = null
        try {
            emitStatusNotice("Conectando ao servidor público (${config.mitmHandle})...")
            val ctrl = Socket()
            controlSocket = ctrl
            relayControlSocket = ctrl
            if (closed.get() || !scope.isActive) return
            ctrl.tcpNoDelay = true
            ctrl.keepAlive = true
            applyLowLatencyQos(ctrl)
            ctrl.connect(InetSocketAddress(config.relayHost, config.relayPort), 6000)
            val input = DataInputStream(BufferedInputStream(ctrl.getInputStream()))
            val output = DataOutputStream(BufferedOutputStream(ctrl.getOutputStream()))

            // Request new MITM session: [MITM_SESSION_MAGIC][12 zero bytes]
            output.writeInt(MITM_SESSION_MAGIC)
            output.write(ByteArray(12))
            output.flush()

            ctrl.soTimeout = 6000
            val respMagic = input.readInt()
            val sessionUnique = ByteArray(12)
            input.readFully(sessionUnique)
            if (respMagic != MITM_SESSION_MAGIC) {
                emitStatusNotice("Servidor público recusou sessão. Verifique o aviso de disponibilidade da Rede Local.")
                return
            }
            ctrl.soTimeout = 0

            val mitmSessionB64 = encodeBase64NoWrap(sessionUnique)
            Timber.i("MultiplayerNetplay: Public MITM session granted: %s", mitmSessionB64)
            emitStatusNotice("Sala pública online! Aguardando jogadores no lobby...")

            // Announce room to http://lobby.libretro.com/add every 30s
            announceJob =
                scope.launch {
                    while (!closed.get() && scope.isActive) {
                        announceToPublicLobby(mitmSessionB64)
                        delay(30_000L)
                    }
                }

            val linkPayload = ByteArray(12)
            val addrSkip = ByteArray(28)
            while (!closed.get() && scope.isActive) {
                val magic = input.readInt()
                when (magic) {
                    MITM_PING_MAGIC -> {
                        synchronized(ctrl) {
                            output.writeInt(MITM_PING_MAGIC)
                            output.flush()
                        }
                    }
                    MITM_LINK_MAGIC -> {
                        input.readFully(linkPayload)
                        val linkId = linkPayload.copyOf()
                        scope.launch {
                            runCatching {
                                Socket().use { dataSock ->
                                    if (!trackPendingHostSocket(dataSock)) return@use
                                    try {
                                        dataSock.tcpNoDelay = true
                                        dataSock.keepAlive = true
                                        applyLowLatencyQos(dataSock)
                                        dataSock.connect(InetSocketAddress(config.relayHost, config.relayPort), 6000)
                                        val dOut = DataOutputStream(BufferedOutputStream(dataSock.getOutputStream()))
                                        dOut.writeInt(MITM_LINK_MAGIC)
                                        dOut.write(linkId)
                                        dOut.flush()
                                        runHostPeerSession(dataSock, isDirectLan = false)
                                    } finally {
                                        pendingHostSockets.remove(dataSock)
                                    }
                                }
                            }
                        }
                    }
                    MITM_ADDR_MAGIC -> {
                        input.readFully(addrSkip)
                    }
                    else -> {
                        Timber.w("MultiplayerNetplay: Unknown MITM control magic 0x%08X", magic)
                        break
                    }
                }
            }
        } catch (e: Exception) {
            Timber.w(e, "Public MITM relay host ended")
            if (!closed.get()) {
                emitStatusNotice("Relay público indisponível. Verifique o aviso de disponibilidade da Rede Local.")
            }
        } finally {
            announceJob?.cancel()
            runCatching { controlSocket?.close() }
            if (relayControlSocket === controlSocket) relayControlSocket = null
        }
    }

    private fun announceToPublicLobby(mitmSessionB64: String) {
        runCatching {
            val crcInt = parseCrc32(config.gameCrcHex)
            val coreName = normalizeRetroArchCoreName(config.coreName, config.consoleId)
            val enc = { s: String -> URLEncoder.encode(s, "UTF-8") }
            val hasPasswordFlag = if (config.roomPassword.isNotBlank()) 1 else 0
            val form =
                buildString {
                    append("username=").append(enc(config.hostDisplayName.take(31)))
                    append("&core_name=").append(enc(coreName))
                    append("&core_version=").append(enc(config.coreVersion.ifBlank { "1.0" }))
                    append("&game_name=").append(enc(config.gameTitle.ifBlank { "Game" }))
                    append("&game_crc=").append(String.format(Locale.US, "%08X", crcInt))
                    append("&port=").append(boundServerPort)
                    append("&mitm_server=").append(enc(config.mitmHandle.ifBlank { "saopaulo" }))
                    append("&has_password=").append(hasPasswordFlag)
                    append("&has_spectate_password=0")
                    append("&force_mitm=1")
                    append("&retroarch_version=1.19.1")
                    append("&frontend=android")
                    append("&subsystem_name=N%2FA")
                    append("&mitm_session=").append(enc(mitmSessionB64))
                    append("&mitm_custom_addr=")
                    append("&mitm_custom_port=0")
                    append("&player_count=").append(currentPlayerCount())
                    append("&spectator_count=").append(currentSpectatorCount())
                }
            val conn =
                (URL("http://lobby.libretro.com/add").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 8000
                    readTimeout = 8000
                    setRequestProperty("User-Agent", "RetroArch/1.19.1")
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                }
            try {
                conn.outputStream.use { it.write(form.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                Timber.i("MultiplayerNetplay: Lobby announce HTTP %d", code)
            } finally {
                conn.disconnect()
            }
        }
    }

    private fun allocateClientNum(): Int =
        synchronized(portAllocationLock) {
            if (reservedClientNums.size >= MAX_HOST_CONNECTIONS) return -1
            for (candidate in 1..31) {
                if (candidate !in reservedClientNums) {
                    reservedClientNums.add(candidate)
                    return candidate
                }
            }
            -1
        }

    private fun releaseClientNum(clientNum: Int) {
        synchronized(portAllocationLock) {
            reservedClientNums.remove(clientNum)
        }
    }

    private fun allocateOpenPlayerPort(): Int? {
        val usedPorts = peers.values.mapNotNull { it.assignedPort }.toSet()
        for (port in 1 until hostMaxPlayers) {
            if (port !in usedPorts) return port
        }
        return null
    }

    private fun computeHostActivePortsMask(): Int {
        var mask = 1 shl 0 // Host on port 0
        for (peer in peers.values) {
            val port = peer.assignedPort
            if (port != null && port in 1..3) {
                mask = mask or (1 shl port)
            }
        }
        return mask
    }

    private fun trackPendingHostSocket(socket: Socket): Boolean {
        pendingHostSockets[socket] = true
        if (closed.get() || !scope.isActive) {
            pendingHostSockets.remove(socket)
            runCatching { socket.close() }
            return false
        }
        return true
    }

    private suspend fun runHostPeerSession(
        socket: Socket,
        isDirectLan: Boolean,
    ) {
        if (closed.get() || !scope.isActive) {
            pendingHostSockets.remove(socket)
            runCatching { socket.close() }
            return
        }
        val assignedClientNum = allocateClientNum()
        if (assignedClientNum < 0) {
            Timber.w("MultiplayerNetplay: Rejecting peer connection (max %d connections reached)", MAX_HOST_CONNECTIONS)
            sendRejectionPreHeader(socket, FULL_MAGIC)
            pendingHostSockets.remove(socket)
            runCatching { socket.close() }
            return
        }

        var peer: PeerConnection? = null
        try {
            socket.tcpNoDelay = true
            socket.keepAlive = true
            applyLowLatencyQos(socket)
            socket.soTimeout = 15000
            val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
            val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))

            // 1. Read client's 24-byte RANP pre-header; state transfer checks actual ABI separately.
            val cHeader = IntArray(6) { input.readInt() }
            if (cHeader[0] != NETPLAY_MAGIC) return
            val peerPlatformMagic = cHeader[1]
            val usesZlib = (cHeader[2] and NETPLAY_COMPRESSION_ZLIB) != 0
            val clientMaxProto = if (cHeader[3] != 0) cHeader[3] else cHeader[4]
            if (clientMaxProto < LOW_PROTOCOL_VERSION || cHeader[4] > HIGH_PROTOCOL_VERSION) return
            val proto = minOf(clientMaxProto, HIGH_PROTOCOL_VERSION)
            val peerImplMagic = cHeader[5]

            val requirePassword = config.roomPassword.isNotBlank()
            val serverSalt =
                if (requirePassword) {
                    var s = 0
                    while (s == 0) {
                        s = secureRandom.nextInt()
                    }
                    s
                } else {
                    0
                }

            // Reply with host's 24-byte RANP pre-header using actual localPlatformMagic
            output.writeInt(NETPLAY_MAGIC)
            output.writeInt(localPlatformMagic)
            output.writeInt(NETPLAY_COMPRESSION_ZLIB)
            output.writeInt(serverSalt)
            output.writeInt(proto)
            output.writeInt(IMPL_MAGIC)
            output.flush()

            // 2. Read client NICK, reply with host NICK
            val nickCmd = input.readInt()
            val nickSize = input.readInt()
            if (nickCmd != CMD_NICK || nickSize != NICK_LEN) return
            val clientNickBytes = ByteArray(NICK_LEN)
            input.readFully(clientNickBytes)
            val clientNick = decodeCString(clientNickBytes).ifBlank { "Jogador ${assignedClientNum + 1}" }

            output.writeInt(CMD_NICK)
            output.writeInt(NICK_LEN)
            output.write(encodeCString(config.hostDisplayName, NICK_LEN))
            output.flush()

            // 2b. Authenticate only after both NICK commands (RetroArch wire order). Require CMD_PASSWORD when roomPassword is configured
            if (requirePassword) {
                val pwdCmd = input.readInt()
                val pwdSize = input.readInt()
                if (pwdCmd != CMD_PASSWORD || pwdSize != PASSWORD_HASH_LEN) {
                    sendRejectionPreHeader(socket, BANNED_MAGIC)
                    return
                }
                val providedBytes = ByteArray(PASSWORD_HASH_LEN)
                input.readFully(providedBytes)
                val providedHash = String(providedBytes, Charsets.US_ASCII).lowercase(Locale.ROOT)
                val expectedHash = computePasswordHashHex(serverSalt, config.roomPassword)
                val valid =
                    MessageDigest.isEqual(
                        providedHash.toByteArray(Charsets.US_ASCII),
                        expectedHash.toByteArray(Charsets.US_ASCII),
                    )
                if (!valid) {
                    Timber.w("MultiplayerNetplay: Peer failed password authentication")
                    sendRejectionPreHeader(socket, BANNED_MAGIC)
                    return
                }
            }

            // 3. Send host INFO, read client INFO
            val crcInt = parseCrc32(config.gameCrcHex)
            val coreName = normalizeRetroArchCoreName(config.coreName, config.consoleId)
            val coreVer = config.coreVersion.ifBlank { "UNKNOWN" }
            output.writeInt(CMD_INFO)
            output.writeInt(4 + NICK_LEN + NICK_LEN)
            output.writeInt(crcInt)
            output.write(encodeCString(coreName, NICK_LEN))
            output.write(encodeCString(coreVer, NICK_LEN))
            output.flush()

            val infoCmd = input.readInt()
            val infoSize = input.readInt()
            if (infoCmd != CMD_INFO || infoSize != 4 + NICK_LEN + NICK_LEN) return
            val infoPayload = ByteArray(infoSize)
            input.readFully(infoPayload)
            val peerCrc = readBeInt(infoPayload, 0)
            val peerCoreName = normalizeRetroArchCoreName(decodeCString(infoPayload.copyOfRange(4, 4 + NICK_LEN)), config.consoleId)
            if (!peerCoreName.equals(coreName, ignoreCase = true) || (crcInt != 0 && peerCrc != 0 && crcInt != peerCrc)) {
                output.writeInt(CMD_NAK)
                output.writeInt(0)
                output.flush()
                emitStatusNotice("Ingresso recusado: núcleo ou ROM do jogador incompatível com a sala.")
                return
            }

            // 4. Register peer & send SYNC reflecting all currently assigned players
            val newPeer =
                PeerConnection(
                    clientNum = assignedClientNum,
                    socket = socket,
                    output = output,
                    peerPlatformMagic = peerPlatformMagic,
                    peerImplMagic = peerImplMagic,
                    isDirectLan = isDirectLan,
                    nick = clientNick,
                    peerUsesZlib = usesZlib,
                    negotiatedProtocol = proto,
                    assignedPort = null,
                )
            peer = newPeer
            peers[assignedClientNum] = newPeer
            if (closed.get() || !scope.isActive) return
            pendingHostSockets.remove(socket)

            val syncPayloadSize = 8 + (MAX_INPUT_DEVICES * 4) + MAX_INPUT_DEVICES + (MAX_INPUT_DEVICES * 4) + NICK_LEN
            val deviceClients = IntArray(MAX_INPUT_DEVICES)
            deviceClients[0] = 1 shl 0 // Host on port 0
            for (existing in peers.values) {
                val p = existing.assignedPort
                if (p != null && p in 1 until MAX_INPUT_DEVICES && existing.clientNum in 1..31) {
                    deviceClients[p] = deviceClients[p] or (1 shl existing.clientNum)
                }
            }
            val syncClientField =
                assignedClientNum or (if (isRemotePaused) SYNC_BIT_PAUSED else 0)
            writePeerPacket(newPeer) {
                writeInt(CMD_SYNC)
                writeInt(syncPayloadSize)
                writeInt(hostFrame.get())
                writeInt(syncClientField)
                for (i in 0 until MAX_INPUT_DEVICES) writeInt(hostConfigDevices[i])
                write(ByteArray(MAX_INPUT_DEVICES))
                for (i in 0 until MAX_INPUT_DEVICES) writeInt(deviceClients[i])
                write(encodeCString(clientNick, NICK_LEN))
            }

            socket.soTimeout = 0
            localPortIndex = 0
            myClientNum = 0
            clientPortMap[0] = 0
            isPeerConnected = peers.isNotEmpty()
            emitStatusNotice("$clientNick entrou na sala!")

            readHostPeerCommandLoop(newPeer, input)
        } catch (e: Exception) {
            Timber.w(e, "Host peer session ended (clientNum=%d)", assignedClientNum)
        } finally {
            pendingHostSockets.remove(socket)
            val removedPeer = peers.remove(assignedClientNum) ?: peer
            releaseClientNum(assignedClientNum)
            val freedPort = removedPeer?.assignedPort
            if (freedPort != null) {
                clientPortMap.remove(assignedClientNum)
                releaseRemoteKeysForPort(freedPort)
            }
            if (removedPeer != null) {
                broadcastModeUpdate(
                    subjectClientNum = removedPeer.clientNum,
                    subjectNick = removedPeer.nick,
                    isPlaying = false,
                    devicesMask = 0,
                )
            }
            val remainingPlayingVgPeers = peers.values.any { it.isPlaying && it.peerImplMagic == IMPL_MAGIC }
            if (isVideoGameLockstepActive) {
                if (remainingPlayingVgPeers) {
                    lockstepEngine.updateActivePortsMask(computeHostActivePortsMask(), lastScheduledLocalFrame)
                } else {
                    deactivateLockstepMode()
                }
            }
            isPeerConnected = peers.isNotEmpty()
            updateHudState()
            if (!closed.get() && removedPeer != null) {
                emitStatusNotice(
                    if (peers.isEmpty()) {
                        "${removedPeer.nick} desconectou. Aguardando outro jogador..."
                    } else {
                        "${removedPeer.nick} desconectou."
                    },
                )
            }
            runCatching { socket.close() }
        }
    }

    private fun readHostPeerCommandLoop(
        peer: PeerConnection,
        input: DataInputStream,
    ) {
        while (!closed.get() && scope.isActive) {
            val cmd = input.readInt()
            val size = input.readInt()
            if (size < 0 || size > MAX_PACKET_BYTES) break
            val payload = if (size > 0) ByteArray(size).also { input.readFully(it) } else ByteArray(0)

            when (cmd) {
                CMD_NAK -> {
                    Timber.w("MultiplayerNetplay: Received CMD_NAK from peer %d", peer.clientNum)
                    break
                }
                CMD_DISCONNECT -> {
                    Timber.i("MultiplayerNetplay: Received CMD_DISCONNECT from peer %d", peer.clientNum)
                    break
                }
                CMD_PING_REQUEST -> {
                    writePeerPacket(peer) {
                        writeInt(CMD_PING_RESPONSE)
                        writeInt(payload.size)
                        if (payload.isNotEmpty()) write(payload)
                    }
                }
                CMD_PING_RESPONSE -> {
                    if (payload.size >= 8) {
                        val sentNanos = readBeLong(payload, 0)
                        val rttMs = ((System.nanoTime() - sentNanos) / 1_000_000L).toInt().coerceIn(0, 9999)
                        peer.pingMs = rttMs
                        updateHudState()
                    }
                }
                CMD_PAUSE -> {
                    isRemotePaused = true
                    for (other in peers.values) {
                        if (other.clientNum != peer.clientNum) {
                            writePeerPacket(other) {
                                writeInt(CMD_PAUSE)
                                writeInt(payload.size)
                                if (payload.isNotEmpty()) write(payload)
                            }
                        }
                    }
                }
                CMD_RESUME -> {
                    isRemotePaused = false
                    for (other in peers.values) {
                        if (other.clientNum != peer.clientNum) {
                            writePeerPacket(other) {
                                writeInt(CMD_RESUME)
                                writeInt(0)
                            }
                        }
                    }
                }
                CMD_STALL -> {
                    if (payload.size >= 4) {
                        val stallFrames = readBeInt(payload, 0).coerceIn(1, 30)
                        onStallRequested(stallFrames)
                    }
                }
                CMD_NOINPUT -> {
                    if (payload.size >= 4) {
                        val f = readBeInt(payload, 0)
                        if (!isVideoGameLockstepActive) {
                            hostFrame.updateWithCas { maxOf(it, f) }
                        }
                    }
                }
                CMD_CRC -> {
                    if (payload.size >= 8) {
                        val frame = readBeInt(payload, 0)
                        val remoteCrc = readBeInt(payload, 4)
                        Timber.d("MultiplayerNetplay: Peer %d CMD_CRC frame=%d crc=0x%08X", peer.clientNum, frame, remoteCrc)
                    }
                }
                CMD_INPUT -> {
                    if (payload.size >= 12) {
                        val frame = readBeInt(payload, 0)
                        val mask = readBeInt(payload, 8)
                        val analogL = if (payload.size >= 16) readBeInt(payload, 12) else 0
                        val analogR = if (payload.size >= 20) readBeInt(payload, 16) else 0
                        val assignedPort = peer.assignedPort
                        if (assignedPort != null && assignedPort in 1..3) {
                            if (isVideoGameLockstepActive) {
                                lockstepEngine.recordInput(assignedPort, frame, FramePortInput(mask, analogL, analogR))
                            } else {
                                val effectiveMask = remoteInputLatch.onRemoteMaskReceived(assignedPort, mask)
                                applyPortJoypadMask(assignedPort, effectiveMask)
                                if (payload.size >= 16) {
                                    applyPortAnalog(assignedPort, GLRetroView.MOTION_SOURCE_ANALOG_LEFT, analogL)
                                }
                                if (payload.size >= 20) {
                                    applyPortAnalog(assignedPort, GLRetroView.MOTION_SOURCE_ANALOG_RIGHT, analogR)
                                }
                            }
                            // Broadcast this playing peer's input to all other connected peers
                            for (other in peers.values) {
                                if (other.clientNum != peer.clientNum) {
                                    writePeerPacket(other) {
                                        writeInt(CMD_INPUT)
                                        writeInt(payload.size)
                                        writeInt(frame)
                                        writeInt(peer.clientNum)
                                        write(payload, 8, payload.size - 8)
                                    }
                                }
                            }
                        }
                    }
                }
                CMD_PLAY -> {
                    val grantedPort: Int? =
                        synchronized(portAllocationLock) {
                            val existing = peer.assignedPort
                            if (existing != null) {
                                existing
                            } else {
                                val open = allocateOpenPlayerPort()
                                if (open != null) {
                                    peer.assignedPort = open
                                    clientPortMap[peer.clientNum] = open
                                }
                                open
                            }
                        }
                    if (grantedPort != null) {
                        broadcastModeUpdate(
                            subjectClientNum = peer.clientNum,
                            subjectNick = peer.nick,
                            isPlaying = true,
                            devicesMask = 1 shl grantedPort,
                        )
                        if (peer.peerImplMagic == IMPL_MAGIC) {
                            activateHostLockstepSession(forceReset = false)
                        } else if (canTransferBinaryState(peer.peerPlatformMagic)) {
                            sendSavestateToPeer(peer)
                        }
                        updateHudState()
                    } else {
                        writePeerPacket(peer) {
                            writeInt(CMD_MODE_REFUSED)
                            writeInt(4)
                            writeInt(0)
                        }
                    }
                }
                CMD_SPECTATE -> {
                    val oldPort: Int? =
                        synchronized(portAllocationLock) {
                            val prev = peer.assignedPort
                            peer.assignedPort = null
                            clientPortMap.remove(peer.clientNum)
                            prev
                        }
                    if (oldPort != null) {
                        releaseRemoteKeysForPort(oldPort)
                    }
                    broadcastModeUpdate(
                        subjectClientNum = peer.clientNum,
                        subjectNick = peer.nick,
                        isPlaying = false,
                        devicesMask = 0,
                    )
                    if (isVideoGameLockstepActive) {
                        val remainingVg = peers.values.any { it.isPlaying && it.peerImplMagic == IMPL_MAGIC }
                        if (remainingVg) {
                            lockstepEngine.updateActivePortsMask(computeHostActivePortsMask(), lastScheduledLocalFrame)
                        } else {
                            deactivateLockstepMode()
                        }
                    }
                    updateHudState()
                }
                CMD_REQUEST_SAVESTATE -> {
                    if (peer.peerImplMagic == IMPL_MAGIC && peer.isPlaying) {
                        activateHostLockstepSession(forceReset = false)
                    } else if (canTransferBinaryState(peer.peerPlatformMagic)) {
                        sendSavestateToPeer(peer)
                    }
                }
                CMD_RESET -> {
                    Timber.d("MultiplayerNetplay: Ignoring CMD_RESET from non-host peer %d", peer.clientNum)
                }
                CMD_PLAYER_CHAT -> {
                    if (payload.isNotEmpty() && payload.size <= CHAT_MAX_BYTES) {
                        val msg = String(payload, Charsets.UTF_8).trimEnd('\u0000').trim()
                        if (msg.isNotEmpty()) {
                            appendChatMessage(sender = peer.nick, text = msg, isSystem = false)
                            val nickBytes = encodeCString(peer.nick, NICK_LEN)
                            val msgBytes = msg.toByteArray(Charsets.UTF_8).let {
                                if (it.size > CHAT_MAX_BYTES) it.copyOf(CHAT_MAX_BYTES) else it
                            }
                            for (target in peers.values) {
                                writePeerPacket(target) {
                                    writeInt(CMD_PLAYER_CHAT)
                                    writeInt(NICK_LEN + msgBytes.size)
                                    write(nickBytes)
                                    write(msgBytes)
                                }
                            }
                        }
                    }
                }
                else -> Unit
            }
        }
    }

    private fun activateHostLockstepSession(forceReset: Boolean) {
        val playingVgPeers = peers.values.filter { it.isPlaying && it.peerImplMagic == IMPL_MAGIC }
        if (playingVgPeers.isEmpty()) {
            deactivateLockstepMode()
            return
        }

        val activePortsMask = computeHostActivePortsMask()
        val maxPeerPingMs = playingVgPeers.mapNotNull { it.pingMs }.maxOrNull()
        val hasDirectLanPeer = playingVgPeers.any { it.isDirectLan }
        val delayFrames = LockstepFrameSyncEngine.computeOptimalDelayFrames(maxPeerPingMs, isLan = hasDirectLanPeer)

        // Only transfer binary savestate between VideoGame peers when ALL playing peers share
        // the exact same ABI/platform magic (e.g. phone arm64 <-> phone arm64).
        // Cross-ABI pairs (e.g. phone arm64 <-> TV arm32) cleanly use Frame-0 reset (doReset = 1).
        val allSameAbiAndSupported =
            !forceReset &&
                config.supportsSavestateSync &&
                playingVgPeers.all { it.peerPlatformMagic == localPlatformMagic }
        val stateBytes =
            if (allSameAbiAndSupported) {
                runCatching { onRequestSerializeState() }
                    .getOrNull()
                    ?.takeIf { it.isNotEmpty() && it.size <= MAX_PACKET_BYTES }
            } else {
                null
            }
        val doReset = if (stateBytes != null) 0 else 1
        val epochId = epochCounter.incrementAndGet()

        // Reset core before switching GL thread to WHEN_DIRTY so LibretroDroid executes the reset cleanly.
        isVideoGameLockstepActive = false
        lockstepPendingSnapshot = null
        releaseAllAppliedPorts()

        if (stateBytes != null) {
            runCatching { onLockstepModeChanged(true) }
            for (vgPeer in playingVgPeers) {
                sendRawSavestateToPeer(vgPeer, stateBytes, frame = 0)
            }
        } else {
            runCatching { onRemoteReset() }
            runCatching { onLockstepModeChanged(true) }
        }

        currentEpochId = epochId
        hostFrame.set(0)
        lockstepEngine.resetToFrameZero(activePortsMask, delayFrames)
        lastScheduledLocalFrame = delayFrames - 1
        lockstepWaitSinceNs = 0L
        lastUdpResendNs = 0L
        isVideoGameLockstepActive = true

        for (vgPeer in peers.values.filter { it.peerImplMagic == IMPL_MAGIC }) {
            writePeerPacket(vgPeer) {
                writeInt(CMD_VG_LOCKSTEP_SYNC)
                writeInt(20)
                writeInt(epochId)
                writeInt(0) // startFrame = 0
                writeInt(activePortsMask)
                writeInt(delayFrames)
                writeInt(doReset)
            }
        }

        startLockstepDriverIfNeeded()
        updateHudState()
    }

    private fun deactivateLockstepMode() {
        val wasActive = isVideoGameLockstepActive
        isVideoGameLockstepActive = false
        lockstepPendingSnapshot = null
        lockstepWaitSinceNs = 0L
        releaseAllAppliedPorts()
        if (wasActive) {
            runCatching { onLockstepModeChanged(false) }
        }
        updateHudState()
    }

    private fun broadcastModeUpdate(
        subjectClientNum: Int,
        subjectNick: String,
        isPlaying: Boolean,
        devicesMask: Int,
    ) {
        val nextFrame = hostFrame.get() + 1
        val nickBytes = encodeCString(subjectNick, NICK_LEN)
        for (target in peers.values) {
            val youBit = if (target.clientNum == subjectClientNum) MODE_BIT_YOU else 0
            val playBit = if (isPlaying) MODE_BIT_PLAYING else 0
            val modeBits = youBit or playBit or (subjectClientNum and 0xFFFF)
            writePeerPacket(target) {
                writeInt(CMD_MODE)
                writeInt(12 + MAX_INPUT_DEVICES + NICK_LEN)
                writeInt(nextFrame)
                writeInt(modeBits)
                writeInt(devicesMask)
                write(ByteArray(MAX_INPUT_DEVICES))
                write(nickBytes)
            }
        }
    }

    private fun advanceHostFrameAndBroadcastInput() {
        if (closed.get() || !config.isHost || peers.isEmpty() || isVideoGameLockstepActive) return
        val f = hostFrame.incrementAndGet()
        val mask = localJoypadMask.get()
        val words = hostInputWords
        val analogL = localAnalogLeft.get()
        val analogR = localAnalogRight.get()
        for (peer in peers.values) {
            writePeerPacket(peer) {
                writeInt(CMD_INPUT)
                writeInt(8 + words * 4)
                writeInt(f)
                writeInt(0) // host client_num = 0
                writeInt(mask)
                if (words >= 2) writeInt(analogL)
                if (words >= 3) writeInt(analogR)
            }
        }
        updateHudState()
    }

    private fun sendSavestateToPeer(peer: PeerConnection) {
        if (!canTransferBinaryState(peer.peerPlatformMagic)) return
        val raw = runCatching { onRequestSerializeState() }.getOrNull() ?: return
        if (raw.isEmpty() || raw.size > MAX_PACKET_BYTES) return
        sendRawSavestateToPeer(peer, raw, frame = hostFrame.get())
    }

    private fun sendRawSavestateToPeer(
        peer: PeerConnection,
        raw: ByteArray,
        frame: Int,
    ) {
        if (!canTransferBinaryState(peer.peerPlatformMagic)) return
        val wrapped = if (peer.negotiatedProtocol >= 7) wrapNetplayStateContainer(raw) else raw
        val payloadBytes = if (peer.peerUsesZlib) deflateZlib(wrapped) ?: return else wrapped
        writePeerPacket(peer) {
            writeInt(CMD_LOAD_SAVESTATE)
            writeInt(8 + payloadBytes.size)
            writeInt(frame)
            writeInt(wrapped.size)
            write(payloadBytes)
        }
    }

    private fun sendRejectionPreHeader(
        socket: Socket,
        magic: Int,
    ) {
        runCatching {
            socket.soTimeout = 1000
            val rejectOut = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
            rejectOut.writeInt(magic)
            rejectOut.writeInt(localPlatformMagic)
            rejectOut.writeInt(0)
            rejectOut.writeInt(0)
            rejectOut.writeInt(HIGH_PROTOCOL_VERSION)
            rejectOut.writeInt(IMPL_MAGIC)
            rejectOut.flush()
        }
    }

    // =========================================================================
    // CLIENT MODE (Public RetroArch MITM Relay or Direct TCP + UDP VGU1)
    // =========================================================================

    private fun startRetroArchClient() {
        isConnecting = true
        updateHudState()
        scope.launch {
            try {
                val useMitm =
                    (config.hostMethod == 3 || config.mitmSession.isNotBlank()) &&
                        config.mitmIp.isNotBlank() &&
                        config.mitmPort > 0
                useMitmClient = useMitm
                val targetHost = if (useMitm) config.mitmIp else config.hostIp
                val targetPort = if (useMitm) config.mitmPort else config.port

                if (targetHost.isBlank()) {
                    emitStatusNotice("Endereço da sala inválido. Jogando localmente.")
                    return@launch
                }
                currentRoomAddress = "$targetHost:$targetPort"

                emitStatusNotice(
                    if (useMitm) {
                        "Conectando à sala pública via relay..."
                    } else {
                        "Conectando à sala $targetHost:$targetPort..."
                    },
                )

                // Report our real ABI. Pretending to be the host can admit incompatible states.
                for (attempt in 0..2) {
                    if (closed.get()) break
                    val transientFailure = runClientAttempt(targetHost, targetPort, useMitm, localPlatformMagic, reportFailure = attempt == 2)
                    if (!transientFailure) break
                    if (attempt < 2) {
                        emitStatusNotice("Conexão temporariamente indisponível. Tentando novamente (${attempt + 2}/3)...")
                        delay(500L * (attempt + 1))
                    }
                }
            } finally {
                isConnecting = false
                updateHudState()
            }
        }
    }

    /**
     * Runs one RetroArch client connection attempt.
     * Only transient connect/read failures before admission permit a bounded fresh attempt.
     * Auth/protocol refusals and established games never silently reconnect into another state.
     */
    private suspend fun runClientAttempt(
        targetHost: String,
        targetPort: Int,
        useMitm: Boolean,
        platformMagic: Int,
        reportFailure: Boolean,
    ): Boolean {
        var fallbackPumpJob: Job? = null
        var pingJob: Job? = null
        var udpRecvJob: Job? = null
        var udpKeepaliveJob: Job? = null
        var hostPlatformMagic = 0
        var serverRequiredPassword = false
        var handshakeStage = "connect"
        val socket = Socket()
        try {
            socket.tcpNoDelay = true
            socket.keepAlive = true
            applyLowLatencyQos(socket)
            val connectStartNs = System.nanoTime()
            clientSocket = socket
            if (closed.get() || !scope.isActive) return false
            socket.connect(InetSocketAddress(targetHost, targetPort), 10000)
            val connectRttMs = ((System.nanoTime() - connectStartNs) / 1_000_000L).toInt().coerceIn(1, 9999)
            socket.soTimeout = 15000
            clientSocket = socket
            val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
            val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
            clientOutputStream = output

            // 0. If MITM relay room, send 16-byte RATS session header first
            if (useMitm) {
                handshakeStage = "mitm"
                val sessionRaw = decodeMitmSession(config.mitmSession)
                if (sessionRaw == null || sessionRaw.size != 12) {
                    emitStatusNotice("Sessão MITM inválida. Jogando localmente.")
                    return false
                }
                output.writeInt(MITM_SESSION_MAGIC)
                output.write(sessionRaw)
                output.flush()
            }

            // 1. Send client's 24-byte RANP pre-header
            handshakeStage = "preheader"
            writeClientPacket(output) {
                writeInt(NETPLAY_MAGIC)
                writeInt(platformMagic)
                writeInt(NETPLAY_COMPRESSION_ZLIB)
                writeInt(HIGH_PROTOCOL_VERSION)
                writeInt(LOW_PROTOCOL_VERSION)
                writeInt(IMPL_MAGIC)
            }

            // Read host's 24-byte pre-header
            val sHeader = IntArray(6) { input.readInt() }
            when (sHeader[0]) {
                FULL_MAGIC -> {
                    emitStatusNotice("A sala está cheia! Jogando localmente.")
                    return false
                }
                BANNED_MAGIC -> {
                    emitStatusNotice("Acesso recusado pela sala. Jogando localmente.")
                    return false
                }
                NETPLAY_MAGIC -> Unit
                else -> {
                    emitStatusNotice("Resposta inesperada do servidor. Jogando localmente.")
                    return false
                }
            }
            hostPlatformMagic = sHeader[1]
            val serverSalt = sHeader[3]
            val hostImplMagic = sHeader[5]
            connectedHostPlatformMagic = hostPlatformMagic
            connectedHostImplMagic = hostImplMagic

            val hostProto = sHeader[4]
            if (hostProto < LOW_PROTOCOL_VERSION || hostProto > HIGH_PROTOCOL_VERSION) {
                emitStatusNotice("Protocolo da sala incompatível (v$hostProto). Jogando localmente.")
                return false
            }
            negotiatedProtocol = hostProto
            peerUsesZlib = (sHeader[2] and NETPLAY_COMPRESSION_ZLIB) != 0

            // 2. Send client NICK, read host NICK
            handshakeStage = "nick"
            writeClientPacket(output) {
                writeInt(CMD_NICK)
                writeInt(NICK_LEN)
                write(encodeCString(config.hostDisplayName, NICK_LEN))
            }
            val hNickCmd = input.readInt()
            if (hNickCmd == BANNED_MAGIC || hNickCmd == CMD_NAK) {
                emitStatusNotice("Senha incorreta ou acesso recusado pela sala. Jogando localmente.")
                return false
            }
            val hNickSize = input.readInt()
            if (hNickCmd != CMD_NICK || hNickSize != NICK_LEN) {
                emitStatusNotice("Falha no handshake de apelido. Jogando localmente.")
                return false
            }
            val hostNickBytes = ByteArray(NICK_LEN)
            input.readFully(hostNickBytes)
            val hostNick = decodeCString(hostNickBytes).ifBlank { "Host" }

            if (serverSalt != 0) {
                if (config.roomPassword.isBlank()) {
                    emitStatusNotice("Esta sala exige senha. Volte e informe a senha.")
                    return false
                }
                serverRequiredPassword = true
                handshakeStage = "password"
                val hashHex = computePasswordHashHex(serverSalt, config.roomPassword)
                writeClientPacket(output) {
                    writeInt(CMD_PASSWORD)
                    writeInt(PASSWORD_HASH_LEN)
                    write(hashHex.toByteArray(Charsets.US_ASCII))
                }
            }
            // 3. Read host INFO, validate core mismatch cleanly, and send compatible CMD_INFO
            handshakeStage = "info"
            val hInfoCmd = input.readInt()
            val hInfoSize = input.readInt()
            if (hInfoCmd == CMD_NAK || hInfoCmd == BANNED_MAGIC) {
                emitStatusNotice("Senha incorreta ou acesso recusado pela sala.")
                return false
            }
            if (hInfoCmd == CMD_INFO && hInfoSize == 0) {
                emitStatusNotice("O host ainda não carregou o jogo na sala. Jogando localmente.")
                return false
            }
            if (hInfoCmd != CMD_INFO || hInfoSize != 4 + NICK_LEN + NICK_LEN) {
                emitStatusNotice("Falha ao receber dados da sala. Jogando localmente.")
                return false
            }
            val hostInfoPayload = ByteArray(hInfoSize)
            input.readFully(hostInfoPayload)
            val hostCrc = readBeInt(hostInfoPayload, 0)
            val hostCoreName = decodeCString(hostInfoPayload.copyOfRange(4, 4 + NICK_LEN))
            val hostCoreVersion = decodeCString(hostInfoPayload.copyOfRange(4 + NICK_LEN, 4 + NICK_LEN * 2))
            val localCoreNormalized =
                normalizeRetroArchCoreName(
                    config.localCoreName.ifBlank { config.coreName },
                    config.consoleId,
                )
            val hostCoreNormalized = normalizeRetroArchCoreName(hostCoreName, config.consoleId)
            val coresMatch =
                hostCoreName.isNotBlank() &&
                    localCoreNormalized.isNotBlank() &&
                    hostCoreNormalized.equals(localCoreNormalized, ignoreCase = true)
            if (hostCoreName.isNotBlank() &&
                localCoreNormalized.isNotBlank() &&
                !coresMatch
            ) {
                Timber.w(
                    "MultiplayerNetplay: Core mismatch (host='%s' -> '%s', local='%s')",
                    hostCoreName,
                    hostCoreNormalized,
                    localCoreNormalized,
                )
                emitStatusNotice("Núcleo incompatível: a sala usa $hostCoreName e o jogo local usa $localCoreNormalized.")
                return false
            }

            val localCrc32 = parseCrc32(config.gameCrcHex)
            if (localCrc32 != 0 && hostCrc != 0 && localCrc32 != hostCrc) {
                emitStatusNotice("ROM incompatível com a sala (CRC diferente). Use a mesma versão do jogo.")
                return false
            }
            if (config.coreVersion.isNotBlank() && !hostCoreVersion.equals(config.coreVersion, ignoreCase = true)) {
                emitStatusNotice("A versão do núcleo difere da sala; a sincronização pode ser incompatível.")
            }
            val localCoreVer = config.coreVersion.ifBlank { "UNKNOWN" }
            val replyCrc = localCrc32
            val replyCoreName = if (coresMatch) hostCoreName else localCoreNormalized
            val replyCoreVer = localCoreVer
            writeClientPacket(output) {
                writeInt(CMD_INFO)
                writeInt(4 + NICK_LEN + NICK_LEN)
                writeInt(replyCrc)
                write(encodeCString(replyCoreName, NICK_LEN))
                write(encodeCString(replyCoreVer, NICK_LEN))
            }

            // 4. Read host SYNC (parse frame, client_num, paused flag, config_devices[16], and device_clients[16])
            handshakeStage = "sync"
            val syncCmd = input.readInt()
            val syncSize = input.readInt()
            if (syncCmd != CMD_SYNC || syncSize < 8 || syncSize > MAX_PACKET_BYTES) {
                emitStatusNotice("Sala recusou sincronização (núcleo ou ROM diferente).")
                return false
            }
            val syncPayload = ByteArray(syncSize)
            input.readFully(syncPayload)
            val syncDis = DataInputStream(syncPayload.inputStream())
            val startFrame = syncDis.readInt()
            val rawClientNum = syncDis.readInt()
            isRemotePaused = (rawClientNum and SYNC_BIT_PAUSED) != 0
            val assignedClientNum = rawClientNum and 0x7FFFFFFF
            val configDevices = IntArray(MAX_INPUT_DEVICES)
            clientPortMap.clear()
            clientPortMap[0] = 0
            if (syncSize >= 8 + MAX_INPUT_DEVICES * 4) {
                for (i in 0 until MAX_INPUT_DEVICES) {
                    configDevices[i] = syncDis.readInt()
                }
            }
            val deviceClientsOffset = 8 + MAX_INPUT_DEVICES * 4 + MAX_INPUT_DEVICES
            if (syncSize >= deviceClientsOffset + MAX_INPUT_DEVICES * 4) {
                syncDis.skipBytes(MAX_INPUT_DEVICES)
                for (port in 0 until MAX_INPUT_DEVICES) {
                    val clientsMask = syncDis.readInt()
                    if (port < 4 && clientsMask != 0) {
                        for (c in 0 until 32) {
                            if ((clientsMask and (1 shl c)) != 0) {
                                clientPortMap[c] = port
                            }
                        }
                    }
                }
            }
            hostFrame.set(startFrame)
            clientSendFrame.set(startFrame + 1)
            lastClientSentFrame.set(Int.MIN_VALUE)
            myClientNum = assignedClientNum

            // 5. Request to play on first available open player slot (0 = auto-assign)
            handshakeStage = "play"
            writeClientPacket(output) {
                writeInt(CMD_PLAY)
                writeInt(4)
                writeInt(0)
            }

            socket.soTimeout = 0
            localPortIndex = 1
            clientInputWords = inputWordsForDevice(configDevices.getOrElse(1) { RETRO_DEVICE_JOYPAD })
            clientIsPlaying = false
            clientPingMs = if (hostImplMagic != IMPL_MAGIC) connectRttMs else null
            isConnecting = false
            isPeerConnected = true
            Timber.i(
                "MultiplayerNetplay: Connected to %s (proto=%d, frame=%d, clientNum=%d, impl=0x%08X)",
                hostNick,
                hostProto,
                startFrame,
                assignedClientNum,
                hostImplMagic,
            )
            emitStatusNotice("Conectado à sala de $hostNick! Sincronizando partida...")

            // Direct LAN/IP VideoGame<->VideoGame UDP fast channel (`VGU1`)
            if (!useMitm && hostImplMagic == IMPL_MAGIC) {
                val udp =
                    runCatching {
                        DatagramSocket().also { applyLowLatencyQos(it) }
                    }.getOrNull()
                if (udp != null) {
                    udpFastSocket = udp
                    if (closed.get() || !scope.isActive) return false
                    val targetAddr = InetSocketAddress(targetHost, targetPort)
                    udp.connect(targetAddr)
                    udpClientTargetAddress = targetAddr
                    udpRecvJob =
                        scope.launch {
                            val buf = ByteArray(512)
                            while (!closed.get() && isPeerConnected && scope.isActive) {
                                val packet = DatagramPacket(buf, buf.size)
                                try {
                                    udp.receive(packet)
                                    handleClientUdpPacket(packet)
                                } catch (_: Exception) {
                                    if (closed.get() || !isPeerConnected) break
                                }
                            }
                        }
                    udpKeepaliveJob =
                        scope.launch {
                            while (!closed.get() && isPeerConnected && scope.isActive) {
                                val hello =
                                    buildVgu1Packet(
                                        epochId = currentEpochId,
                                        senderClientNum = myClientNum,
                                        hasAnalogs = isAnalogSystem(config.consoleId),
                                        history = emptyList(),
                                    )
                                runCatching { udp.send(DatagramPacket(hello, hello.size, targetAddr)) }
                                delay(1000L)
                            }
                        }
                }
            }

            // Gentle fallback ticker for non-lockstep Client (external RetroArch hosts)
            fallbackPumpJob =
                scope.launch {
                    while (!closed.get() && isPeerConnected && scope.isActive) {
                        delay(17L)
                        if (!isVideoGameLockstepActive && clientIsPlaying && !isRemotePaused) {
                            val elapsed = System.currentTimeMillis() - lastEmulatorFrameMs.get()
                            if (elapsed > FALLBACK_FRAME_IDLE_MS) {
                                submitTx { pumpClientFrameInput() }
                            }
                        }
                    }
                }

            // Active RTT ping loop ONLY for VideoGame<->VideoGame sessions.
            // Real RetroArch hosts disconnect clients that send unsolicited 8-byte CMD_PING_REQUEST.
            if (hostImplMagic == IMPL_MAGIC) {
                pingJob =
                    scope.launch {
                        while (!closed.get() && isPeerConnected && scope.isActive) {
                            delay(PING_INTERVAL_MS)
                            val nowNanos = System.nanoTime()
                            writeClientPacket(output) {
                                writeInt(CMD_PING_REQUEST)
                                writeInt(8)
                                writeLong(nowNanos)
                            }
                        }
                    }
            }

            val disconnectReason =
                readClientCommandLoop(input, output, remoteNick = hostNick, configDevices = configDevices)
            if (!closed.get() && disconnectReason != null) {
                emitStatusNotice(disconnectReason)
            }
            return false
        } catch (e: EOFException) {
            Timber.w(e, "RetroArch client EOF at stage=%s (hostPlatform=0x%08X)", handshakeStage, hostPlatformMagic)
            if (!closed.get()) {
                emitStatusNotice(
                    when {
                        isPeerConnected ->
                            "Conexão com a sala encerrada. Continuando localmente."
                        handshakeStage == "info" && serverRequiredPassword ->
                            "Senha incorreta ou recusada pela sala. Jogando localmente."
                        handshakeStage == "sync" ->
                            "Sala encerrou antes da sincronização (núcleo/versão ou ping acima do limite). Jogando localmente."
                        else ->
                            "Sala encerrou a conexão ($handshakeStage). Jogando localmente."
                    },
                )
            }
            return false
        } catch (e: Exception) {
            Timber.w(e, "RetroArch client connection failed at stage=%s", handshakeStage)
            val transientFailure = !isPeerConnected && (e is ConnectException || e is SocketTimeoutException)
            if (!closed.get() && (!transientFailure || reportFailure)) {
                val reason = e.message?.take(44).orEmpty()
                emitStatusNotice(
                    if (isPeerConnected && e is IllegalStateException) {
                        "Falha de sincronização: ${e.message.orEmpty()}"
                    } else if (isPeerConnected) {
                        "Conexão com a sala encerrada. Continuando localmente."
                    } else if (reason.isNotBlank()) {
                        "Falha ao conectar ($reason). Jogando localmente."
                    } else {
                        "Não foi possível conectar à sala ($handshakeStage). Jogando localmente."
                    },
                )
            }
            return transientFailure && !closed.get()
        } finally {
            fallbackPumpJob?.cancel()
            pingJob?.cancel()
            udpRecvJob?.cancel()
            udpKeepaliveJob?.cancel()
            runCatching { udpFastSocket?.close() }
            udpFastSocket = null
            udpClientTargetAddress = null
            clientUdpActive = false
            clientIsPlaying = false
            isRemotePaused = false
            isPeerConnected = false
            clientPingMs = null
            clientOutputStream = null
            clientPortMap.clear()
            deactivateLockstepMode()
            runCatching { socket.close() }
            if (clientSocket === socket) clientSocket = null
            updateHudState()
        }
    }

    private fun handleClientUdpPacket(packet: DatagramPacket) {
        val len = packet.length
        if (len < VGU1_HEADER_BYTES) return
        val bb = ByteBuffer.wrap(packet.data, 0, len)
        val magic = bb.int
        if (magic != VGU1_MAGIC) return
        val epochId = bb.int
        val senderClientNum = bb.get().toInt() and 0xFF
        val hasAnalogs = (bb.get().toInt() and 0xFF) != 0
        val count = (bb.get().toInt() and 0xFF).coerceIn(0, VGU1_MAX_HISTORY)

        if (!clientUdpActive) {
            clientUdpActive = true
            updateHudState()
        }
        if (count == 0 || epochId != currentEpochId) return
        val entrySize = if (hasAnalogs) 16 else 8
        if (len < VGU1_HEADER_BYTES + count * entrySize) return

        val targetPort = clientPortMap[senderClientNum] ?: senderClientNum.coerceIn(0, 3)
        for (i in 0 until count) {
            val frame = bb.int
            val mask = bb.int
            val analogL = if (hasAnalogs) bb.int else 0
            val analogR = if (hasAnalogs) bb.int else 0
            lockstepEngine.recordInput(targetPort, frame, FramePortInput(mask, analogL, analogR))
        }
    }

    private fun readClientCommandLoop(
        input: DataInputStream,
        output: DataOutputStream,
        remoteNick: String,
        configDevices: IntArray,
    ): String? {
        var lastDisconnectReason: String? = null
        while (!closed.get() && scope.isActive) {
            val cmd = input.readInt()
            val size = input.readInt()
            if (size < 0 || size > MAX_PACKET_BYTES) {
                lastDisconnectReason = "Pacote inválido recebido da sala."
                break
            }
            val payload = if (size > 0) ByteArray(size).also { input.readFully(it) } else ByteArray(0)

            when (cmd) {
                CMD_NAK -> {
                    Timber.w("MultiplayerNetplay: Received CMD_NAK from host")
                    lastDisconnectReason = "Sala encerrou (CMD_NAK — verifique núcleo/ROM)."
                    break
                }
                CMD_DISCONNECT -> {
                    Timber.i("MultiplayerNetplay: Received CMD_DISCONNECT from host")
                    lastDisconnectReason = "Conexão encerrada pelo host."
                    break
                }
                CMD_PING_REQUEST -> {
                    writeClientPacket(output) {
                        writeInt(CMD_PING_RESPONSE)
                        writeInt(payload.size)
                        if (payload.isNotEmpty()) write(payload)
                    }
                }
                CMD_PING_RESPONSE -> {
                    if (payload.size >= 8) {
                        val sentNanos = readBeLong(payload, 0)
                        clientPingMs = ((System.nanoTime() - sentNanos) / 1_000_000L).toInt().coerceIn(0, 9999)
                        updateHudState()
                    }
                }
                CMD_VG_LOCKSTEP_SYNC -> {
                    if (payload.size >= 20) {
                        val epochId = readBeInt(payload, 0)
                        val startFrame = readBeInt(payload, 4)
                        val activePortsMask = readBeInt(payload, 8)
                        val delayFrames = readBeInt(payload, 12).coerceIn(1, 6)
                        val doReset = readBeInt(payload, 16)

                        isVideoGameLockstepActive = false
                        lockstepPendingSnapshot = null
                        val shouldLockstep = clientIsPlaying
                        releaseAllAppliedPorts()
                        if (doReset == 1) {
                            runCatching { onRemoteReset() }
                        }
                        runCatching { onLockstepModeChanged(shouldLockstep) }
                        currentEpochId = epochId
                        hostFrame.set(startFrame)
                        clientSendFrame.set(startFrame + delayFrames)
                        lastClientSentFrame.set(startFrame + delayFrames - 1)
                        lockstepEngine.resetToFrameZero(activePortsMask, delayFrames)
                        lastScheduledLocalFrame = delayFrames - 1
                        lockstepWaitSinceNs = 0L
                        lastUdpResendNs = 0L
                        isVideoGameLockstepActive = shouldLockstep
                        if (shouldLockstep) {
                            startLockstepDriverIfNeeded()
                            emitStatusNotice("Sincronia Lockstep ativa (${delayFrames}f)!")
                        } else {
                            updateHudState()
                        }
                    }
                }
                CMD_PAUSE -> {
                    isRemotePaused = true
                }
                CMD_RESUME -> {
                    isRemotePaused = false
                }
                CMD_RESET -> {
                    releaseAllAppliedPorts()
                    runCatching { onRemoteReset() }
                    emitStatusNotice("Host reiniciou o jogo.")
                }
                CMD_STALL -> {
                    if (payload.size >= 4) {
                        val stallFrames = readBeInt(payload, 0).coerceIn(1, 30)
                        onStallRequested(stallFrames)
                    }
                }
                CMD_NOINPUT -> {
                    if (payload.size >= 4) {
                        val f = readBeInt(payload, 0)
                        if (!isVideoGameLockstepActive && f > hostFrame.get()) {
                            hostFrame.set(f)
                            updateHudState()
                        }
                    }
                }
                CMD_CRC -> {
                    if (payload.size >= 8) {
                        val frame = readBeInt(payload, 0)
                        val remoteCrc = readBeInt(payload, 4)
                        Timber.d("MultiplayerNetplay: Host CMD_CRC frame=%d crc=0x%08X", frame, remoteCrc)
                    }
                }
                CMD_INPUT -> {
                    if (payload.size >= 12) {
                        val frame = readBeInt(payload, 0)
                        val clientNum = readBeInt(payload, 4)
                        val mask = readBeInt(payload, 8)
                        val analogL = if (payload.size >= 16) readBeInt(payload, 12) else 0
                        val analogR = if (payload.size >= 20) readBeInt(payload, 16) else 0
                        val targetPort = clientPortMap[clientNum] ?: clientNum.coerceIn(0, 3)

                        if (isVideoGameLockstepActive) {
                            lockstepEngine.recordInput(targetPort, frame, FramePortInput(mask, analogL, analogR))
                        } else {
                            if (frame > hostFrame.get()) {
                                hostFrame.set(frame)
                                updateHudState()
                            }
                            if ((!clientIsPlaying || targetPort != localPortIndex) && targetPort in appliedJoypadMasks.indices) {
                                val effectiveMask = remoteInputLatch.onRemoteMaskReceived(targetPort, mask)
                                applyPortJoypadMask(targetPort, effectiveMask)
                                if (payload.size >= 16) {
                                    applyPortAnalog(targetPort, GLRetroView.MOTION_SOURCE_ANALOG_LEFT, analogL)
                                }
                                if (payload.size >= 20) {
                                    applyPortAnalog(targetPort, GLRetroView.MOTION_SOURCE_ANALOG_RIGHT, analogR)
                                }
                            }
                        }
                    }
                }
                CMD_MODE -> {
                    if (payload.size >= 12) {
                        val modeFrame = readBeInt(payload, 0)
                        val modeBits = readBeInt(payload, 4)
                        val devices = readBeInt(payload, 8)
                        val isYou = (modeBits and MODE_BIT_YOU) != 0
                        val isPlaying = (modeBits and MODE_BIT_PLAYING) != 0
                        val modeClientNum = modeBits and 0xFFFF
                        if (isPlaying) {
                            val assignedPort = firstSetBit(devices).coerceIn(0, 3)
                            clientPortMap[modeClientNum] = assignedPort
                            if (isYou) {
                                localPortIndex = assignedPort
                                clientInputWords = sumInputWordsForDevices(devices, configDevices)
                                clientSendFrame.set(modeFrame)
                                lastClientSentFrame.set(modeFrame - 1)
                                hostFrame.updateWithCas { maxOf(it, modeFrame) }
                                clientIsPlaying = true
                                if (!isVideoGameLockstepActive) {
                                    submitTx { pumpClientFrameInput() }
                                }
                                Timber.i(
                                    "MultiplayerNetplay: Assigned Player %d (startFrame=%d, words=%d)",
                                    assignedPort + 1,
                                    modeFrame,
                                    clientInputWords,
                                )
                                emitStatusNotice("Você entrou como Jogador ${assignedPort + 1}!")
                            } else {
                                updateHudState()
                            }
                        } else {
                            val removedPort = clientPortMap.remove(modeClientNum)
                            if (removedPort != null && (!clientIsPlaying || removedPort != localPortIndex)) {
                                releaseRemoteKeysForPort(removedPort)
                            }
                            if (isYou) {
                                clientIsPlaying = false
                                deactivateLockstepMode()
                                emitStatusNotice("Conectado como espectador na sala de $remoteNick.")
                            } else {
                                updateHudState()
                            }
                        }
                    }
                }
                CMD_MODE_REFUSED -> {
                    clientIsPlaying = false
                    deactivateLockstepMode()
                    emitStatusNotice("Sala sem vagas de jogador — assistindo como espectador.")
                }
                CMD_LOAD_SAVESTATE -> {
                    if (payload.size > 8) {
                        if (!canTransferBinaryState(connectedHostPlatformMagic)) {
                            lastDisconnectReason = "Estado da sala incompatível com este núcleo ou arquitetura. Use equipamentos e núcleos compatíveis."
                            break
                        } else {
                            val frame = readBeInt(payload, 0)
                            val expectedRawSize = readBeInt(payload, 4)
                            hostFrame.updateWithCas { maxOf(it, frame) }
                            // Official RetroArch hosts enforce strict sequential client INPUT frames
                            // (read_frame_count[client_num]) and immediately NAK any gap. Never jump
                            // clientSendFrame forward once we are already playing.
                            if (!clientIsPlaying) {
                                clientSendFrame.updateWithCas { maxOf(it, frame) }
                            }
                            val stateData = payload.copyOfRange(8, payload.size)
                            val inflated: ByteArray? =
                                if (peerUsesZlib) {
                                    if (expectedRawSize > MAX_DECOMPRESSED_STATE_BYTES) {
                                        Timber.w(
                                            "MultiplayerNetplay: Rejecting oversized savestate (%d bytes)",
                                            expectedRawSize,
                                        )
                                        null
                                    } else {
                                        inflateZlib(stateData, expectedRawSize)
                                    }
                                } else {
                                    stateData.takeIf { expectedRawSize == it.size && expectedRawSize > 0 }
                                }
                            if (inflated == null) {
                                lastDisconnectReason = "Estado de sincronização inválido recebido da sala."
                                break
                            } else {
                                val coreState = unwrapNetplayState(inflated)
                                if (coreState == null) {
                                    lastDisconnectReason = "Contêiner de sincronização inválido recebido da sala."
                                    break
                                }
                                if (coreState.isNotEmpty()) {
                                    Timber.i(
                                        "MultiplayerNetplay: Applying remote savestate (%d bytes, frame=%d)",
                                        coreState.size,
                                        frame,
                                    )
                                    onApplyRemoteState(coreState)
                                }
                            }
                            updateHudState()
                        }
                    }
                }
                CMD_PLAYER_CHAT -> {
                    if (payload.size > NICK_LEN) {
                        val sender = decodeCString(payload.copyOfRange(0, NICK_LEN)).ifBlank { remoteNick }
                        val msg = String(payload, NICK_LEN, payload.size - NICK_LEN, Charsets.UTF_8).trimEnd('\u0000').trim()
                        if (msg.isNotEmpty()) {
                            appendChatMessage(sender = sender, text = msg, isSystem = false)
                        }
                    }
                }
                CMD_SETTING_ALLOW_PAUSING -> {
                    if (payload.size >= 4) {
                        Timber.d("MultiplayerNetplay: Host allow_pausing=%d", readBeInt(payload, 0))
                    }
                }
                CMD_SETTING_INPUT_LATENCY_FRAMES -> {
                    if (payload.size >= 8) {
                        Timber.d(
                            "MultiplayerNetplay: Host input_latency_frames=%d..%d",
                            readBeInt(payload, 0),
                            readBeInt(payload, 4),
                        )
                    }
                }
                else -> Unit
            }
        }
        return lastDisconnectReason
    }

    // =========================================================================
    // DETERMINISTIC 60 Hz LOCKSTEP DRIVER + REDUNDANT UDP `VGU1` TX
    // =========================================================================

    private fun startLockstepDriverIfNeeded() {
        if (!lockstepDriverStarted.compareAndSet(false, true)) return
        val thread =
            Thread(
                {
                    var nextTickNs = System.nanoTime()
                    while (!closed.get()) {
                        if (!isVideoGameLockstepActive || isRemotePaused) {
                            LockSupport.parkNanos(5_000_000L)
                            nextTickNs = System.nanoTime()
                            continue
                        }

                        var snap = lockstepPendingSnapshot
                        if (snap == null) {
                            snap = lockstepEngine.pollReadyFrame()
                            lockstepPendingSnapshot = snap
                        }

                        if (snap != null) {
                            lockstepWaitSinceNs = 0L
                            val currentSnap = snap
                            val stepped =
                                onStepLockstepFrame?.invoke { applySnapshotAllPorts(currentSnap) }
                                    ?: run {
                                        applySnapshotAllPorts(currentSnap)
                                        true
                                    }
                            if (stepped) {
                                lockstepPendingSnapshot = null
                                hostFrame.set(currentSnap.frame)
                                val nextTargetFrame = currentSnap.frame + lockstepEngine.currentDelayFrames()
                                val localIn =
                                    FramePortInput(
                                        joypadMask = localJoypadMask.get(),
                                        analogLeftPacked = localAnalogLeft.get(),
                                        analogRightPacked = localAnalogRight.get(),
                                    )
                                lockstepEngine.recordInput(localPortIndex, nextTargetFrame, localIn)
                                lastScheduledLocalFrame = nextTargetFrame
                                sendLockstepFrameInput(nextTargetFrame, localIn)
                                updateHudState()

                                nextTickNs += LOCKSTEP_FRAME_NS
                                val nowNs = System.nanoTime()
                                if (nowNs - nextTickNs > 50_000_000L) {
                                    nextTickNs = nowNs
                                }
                                val waitNs = nextTickNs - nowNs
                                if (waitNs > 250_000L) {
                                    LockSupport.parkNanos(waitNs)
                                }
                            } else {
                                // GL thread still finishing previous frame
                                LockSupport.parkNanos(1_500_000L)
                            }
                        } else {
                            // Waiting for remote peer's input due to Wi-Fi jitter: resend redundant VGU1 history
                            val nowNs = System.nanoTime()
                            if (lockstepWaitSinceNs == 0L) {
                                lockstepWaitSinceNs = nowNs
                            } else if (
                                nowNs - lockstepWaitSinceNs >= LOCKSTEP_RESEND_THRESHOLD_NS &&
                                nowNs - lastUdpResendNs >= LOCKSTEP_RESEND_INTERVAL_NS
                            ) {
                                lastUdpResendNs = nowNs
                                resendRedundantLockstepUdp()
                            }
                            LockSupport.parkNanos(1_500_000L)
                        }
                    }
                },
                "netplay-lockstep-driver",
            ).apply {
                isDaemon = true
                priority = Thread.MAX_PRIORITY
                start()
            }
        lockstepDriverThread = thread
    }

    private fun applySnapshotAllPorts(snap: LockstepFrameSnapshot) {
        val analog = isAnalogSystem(config.consoleId)
        for (port in 0..3) {
            if (snap.isPortActive(port)) {
                val inp = snap.ports[port]
                applyPortJoypadMask(port, inp.joypadMask)
                if (analog) {
                    applyPortAnalog(port, GLRetroView.MOTION_SOURCE_ANALOG_LEFT, inp.analogLeftPacked)
                    applyPortAnalog(port, GLRetroView.MOTION_SOURCE_ANALOG_RIGHT, inp.analogRightPacked)
                }
            }
        }
    }

    private fun sendLockstepFrameInput(
        targetFrame: Int,
        localIn: FramePortInput,
    ) {
        val epoch = currentEpochId
        val hasAnalogs = isAnalogSystem(config.consoleId)
        val history = lockstepEngine.getRecentHistory(localPortIndex, targetFrame, VGU1_MAX_HISTORY)
        val senderNum = myClientNum
        submitTx {
            // 1. Fast redundant UDP VGU1 packet (if UDP socket active)
            val vgu1Bytes = buildVgu1Packet(epoch, senderNum, hasAnalogs, history)
            val udp = udpFastSocket
            if (udp != null) {
                if (config.isHost) {
                    for (peer in peers.values) {
                        val addr = peer.udpAddress ?: continue
                        runCatching { udp.send(DatagramPacket(vgu1Bytes, vgu1Bytes.size, addr)) }
                    }
                } else {
                    val addr = udpClientTargetAddress
                    if (addr != null) {
                        runCatching { udp.send(DatagramPacket(vgu1Bytes, vgu1Bytes.size, addr)) }
                    }
                }
            }

            // 2. Reliable TCP CMD_INPUT (ensures MITM relay & TCP-only loopback always advance)
            val words = if (config.isHost) hostInputWords else clientInputWords.coerceIn(1, 16)
            if (config.isHost) {
                for (peer in peers.values) {
                    writePeerPacket(peer) {
                        writeInt(CMD_INPUT)
                        writeInt(8 + words * 4)
                        writeInt(targetFrame)
                        writeInt(0)
                        writeInt(localIn.joypadMask)
                        if (words >= 2) writeInt(localIn.analogLeftPacked)
                        if (words >= 3) writeInt(localIn.analogRightPacked)
                    }
                }
            } else {
                val out = clientOutputStream ?: return@submitTx
                writeClientPacket(out) {
                    writeInt(CMD_INPUT)
                    writeInt(8 + words * 4)
                    writeInt(targetFrame)
                    writeInt(senderNum)
                    writeInt(localIn.joypadMask)
                    if (words >= 2) writeInt(localIn.analogLeftPacked)
                    if (words >= 3) writeInt(localIn.analogRightPacked)
                    for (i in 3 until words) {
                        writeInt(0)
                    }
                }
            }
        }
    }

    private fun resendRedundantLockstepUdp() {
        val epoch = currentEpochId
        val hasAnalogs = isAnalogSystem(config.consoleId)
        val history = lockstepEngine.getRecentHistory(localPortIndex, lastScheduledLocalFrame, VGU1_MAX_HISTORY)
        if (history.isEmpty()) return
        val udp = udpFastSocket
        val vgu1Bytes = if (udp != null) buildVgu1Packet(epoch, myClientNum, hasAnalogs, history) else null
        val waitedNs = System.nanoTime() - lockstepWaitSinceNs
        val shouldResendTcpFallback = waitedNs >= 120_000_000L
        val latestEntry = history.firstOrNull()
        val words = if (config.isHost) hostInputWords else clientInputWords.coerceIn(1, 16)
        val senderNum = myClientNum
        submitTx {
            if (udp != null && vgu1Bytes != null) {
                if (config.isHost) {
                    for (peer in peers.values) {
                        val addr = peer.udpAddress ?: continue
                        runCatching { udp.send(DatagramPacket(vgu1Bytes, vgu1Bytes.size, addr)) }
                    }
                } else {
                    val addr = udpClientTargetAddress
                    if (addr != null) {
                        runCatching { udp.send(DatagramPacket(vgu1Bytes, vgu1Bytes.size, addr)) }
                    }
                }
            }
            // Safety net when UDP is blocked by router AP isolation: re-send latest frame over TCP
            if (shouldResendTcpFallback && latestEntry != null) {
                val (frame, inp) = latestEntry
                if (config.isHost) {
                    for (peer in peers.values) {
                        writePeerPacket(peer) {
                            writeInt(CMD_INPUT)
                            writeInt(8 + words * 4)
                            writeInt(frame)
                            writeInt(0)
                            writeInt(inp.joypadMask)
                            if (words >= 2) writeInt(inp.analogLeftPacked)
                            if (words >= 3) writeInt(inp.analogRightPacked)
                        }
                    }
                } else {
                    val out = clientOutputStream
                    if (out != null) {
                        writeClientPacket(out) {
                            writeInt(CMD_INPUT)
                            writeInt(8 + words * 4)
                            writeInt(frame)
                            writeInt(senderNum)
                            writeInt(inp.joypadMask)
                            if (words >= 2) writeInt(inp.analogLeftPacked)
                            if (words >= 3) writeInt(inp.analogRightPacked)
                            for (i in 3 until words) writeInt(0)
                        }
                    }
                }
            }
        }
    }

    private fun buildVgu1Packet(
        epochId: Int,
        senderClientNum: Int,
        hasAnalogs: Boolean,
        history: List<Pair<Int, FramePortInput>>,
    ): ByteArray {
        val count = history.size.coerceIn(0, VGU1_MAX_HISTORY)
        val entryBytes = if (hasAnalogs) 16 else 8
        val bb = ByteBuffer.allocate(VGU1_HEADER_BYTES + count * entryBytes)
        bb.putInt(VGU1_MAGIC)
        bb.putInt(epochId)
        bb.put((senderClientNum and 0xFF).toByte())
        bb.put(if (hasAnalogs) 1.toByte() else 0.toByte())
        bb.put(count.toByte())
        for (i in 0 until count) {
            val (frame, inp) = history[i]
            bb.putInt(frame)
            bb.putInt(inp.joypadMask)
            if (hasAnalogs) {
                bb.putInt(inp.analogLeftPacked)
                bb.putInt(inp.analogRightPacked)
            }
        }
        return bb.array()
    }

    // =========================================================================
    // FRAME PROGRESSION, ACTIONS & LOCAL INPUT -> RETROPAD BITMASK
    // =========================================================================

    override fun onEmulatorFrameRendered() {
        lastEmulatorFrameMs.set(System.currentTimeMillis())
        if (closed.get() || !isPeerConnected) return
        if (isVideoGameLockstepActive) {
            // In Lockstep mode, the 60 Hz lockstep driver drives frame steps & inputs deterministically.
            return
        }
        // Flush any sub-frame latched button releases for external RetroArch rooms
        remoteInputLatch.onFrameRendered { port, newEffectiveMask ->
            applyPortJoypadMask(port, newEffectiveMask)
        }
        if (config.isHost) {
            if (!isRemotePaused && peers.isNotEmpty()) {
                submitTx { advanceHostFrameAndBroadcastInput() }
            }
        } else if (clientIsPlaying && !isRemotePaused) {
            submitTx { pumpClientFrameInput() }
        }
    }

    private fun pumpClientFrameInput() {
        if (closed.get() || !isPeerConnected || !clientIsPlaying || isRemotePaused || isVideoGameLockstepActive) return
        val out = clientOutputStream ?: return
        val currentHost = hostFrame.get()
        // RetroArch NAKs gaps in INPUT frame numbers (netplay_frontend.c:6263).
        // Pace 1 frame per rendered frame (bursting up to 4 consecutive frames when catching up)
        // with up to +12 frames of rollback headroom, well below RetroArch's 60-frame stall limit.
        val targetMax = currentHost + 12
        val behind = (currentHost - clientSendFrame.get()).coerceAtLeast(0)
        val burst = if (behind > 0) (behind + 1).coerceAtMost(4) else 1
        repeat(burst) {
            if (clientSendFrame.get() > targetMax) return
            sendSequentialClientInput(out)
        }
    }

    private fun sendSequentialClientInput(output: DataOutputStream) {
        val frame = clientSendFrame.getAndIncrement()
        val prevSent = lastClientSentFrame.get()
        if (frame <= prevSent) {
            clientSendFrame.updateWithCas { maxOf(it, prevSent + 1) }
            return
        }
        lastClientSentFrame.set(frame)
        val cNum = myClientNum
        val mask = localJoypadMask.get()
        val words = clientInputWords.coerceIn(1, 16)
        writeClientPacket(output) {
            writeInt(CMD_INPUT)
            writeInt(8 + words * 4)
            writeInt(frame)
            writeInt(cNum)
            writeInt(mask)
            if (words >= 2) writeInt(localAnalogLeft.get())
            if (words >= 3) writeInt(localAnalogRight.get())
            for (i in 3 until words) {
                writeInt(0)
            }
        }
    }

    override fun sendPause(paused: Boolean) {
        if (!config.isHost || closed.get() || peers.isEmpty()) return
        isRemotePaused = paused
        submitTx {
            val nickBytes = encodeCString(config.hostDisplayName, NICK_LEN)
            for (peer in peers.values) {
                writePeerPacket(peer) {
                    if (paused) {
                        writeInt(CMD_PAUSE)
                        writeInt(NICK_LEN)
                        write(nickBytes)
                    } else {
                        writeInt(CMD_RESUME)
                        writeInt(0)
                    }
                }
            }
        }
    }

    override fun sendReset() {
        if (!config.isHost || closed.get() || peers.isEmpty()) return
        val hasPlayingVgPeer = peers.values.any { it.isPlaying && it.peerImplMagic == IMPL_MAGIC }
        if (hasPlayingVgPeer) {
            scope.launch { activateHostLockstepSession(forceReset = true) }
        }
        submitTx {
            val resetFrame = hostFrame.get()
            for (peer in peers.values) {
                if (!hasPlayingVgPeer || peer.peerImplMagic != IMPL_MAGIC) {
                    writePeerPacket(peer) {
                        writeInt(CMD_RESET)
                        writeInt(4)
                        writeInt(resetFrame)
                    }
                }
            }
        }
    }

    override fun requestResync() {
        if (closed.get() || !isPeerConnected) return
        if (config.isHost) {
            val hasPlayingVgPeer = peers.values.any { it.isPlaying && it.peerImplMagic == IMPL_MAGIC }
            if (hasPlayingVgPeer) {
                scope.launch { activateHostLockstepSession(forceReset = false) }
            } else {
                scope.launch {
                    for (peer in peers.values) {
                        if (canTransferBinaryState(peer.peerPlatformMagic)) {
                            sendSavestateToPeer(peer)
                        }
                    }
                }
            }
        } else {
            val out = clientOutputStream ?: return
            submitTx {
                writeClientPacket(out) {
                    writeInt(CMD_REQUEST_SAVESTATE)
                    writeInt(0)
                }
            }
        }
    }

    override fun requestToggleSpectatorOrPlay() {
        if (config.isHost || closed.get() || !isPeerConnected) return
        val out = clientOutputStream ?: return
        val currentlyPlaying = clientIsPlaying
        submitTx {
            writeClientPacket(out) {
                if (currentlyPlaying) {
                    writeInt(CMD_SPECTATE)
                    writeInt(0)
                } else {
                    writeInt(CMD_PLAY)
                    writeInt(4)
                    writeInt(0)
                }
            }
        }
    }

    override fun sendChatMessage(text: String) {
        if (closed.get() || !isPeerConnected) return
        val clean = text.trim()
        if (clean.isEmpty()) return
        val msgBytes =
            clean.toByteArray(Charsets.UTF_8).let { raw ->
                if (raw.size > CHAT_MAX_BYTES) raw.copyOf(CHAT_MAX_BYTES) else raw
            }
        if (config.isHost) {
            appendChatMessage(sender = config.hostDisplayName, text = clean, isSystem = false, notifyUi = false)
            val nickBytes = encodeCString(config.hostDisplayName, NICK_LEN)
            submitTx {
                for (peer in peers.values) {
                    writePeerPacket(peer) {
                        writeInt(CMD_PLAYER_CHAT)
                        writeInt(NICK_LEN + msgBytes.size)
                        write(nickBytes)
                        write(msgBytes)
                    }
                }
            }
        } else {
            val out = clientOutputStream ?: return
            submitTx {
                writeClientPacket(out) {
                    writeInt(CMD_PLAYER_CHAT)
                    writeInt(msgBytes.size)
                    write(msgBytes)
                }
            }
        }
    }

    override fun isGameplayKey(keyCode: Int): Boolean = androidKeyToRetroPadBit(keyCode) >= 0

    override fun sendLocalKey(
        action: Int,
        keyCode: Int,
    ) {
        val bit = androidKeyToRetroPadBit(keyCode)
        if (bit < 0) return
        if (action == KeyEvent.ACTION_DOWN) {
            localJoypadMask.updateWithCas { it or (1 shl bit) }
        } else {
            localJoypadMask.updateWithCas { it and (1 shl bit).inv() }
        }
    }

    override fun sendLocalAnalog(
        source: Int,
        xAxis: Float,
        yAxis: Float,
    ) {
        val packed = packAnalogAxes(xAxis, yAxis)
        when (source) {
            GLRetroView.MOTION_SOURCE_ANALOG_LEFT -> localAnalogLeft.set(packed)
            GLRetroView.MOTION_SOURCE_ANALOG_RIGHT -> localAnalogRight.set(packed)
        }
    }

    private fun packAnalogAxes(
        x: Float,
        y: Float,
    ): Int {
        val ix = (x.coerceIn(-1f, 1f) * 32767f).toInt().coerceIn(-32767, 32767)
        val iy = (y.coerceIn(-1f, 1f) * 32767f).toInt().coerceIn(-32767, 32767)
        return (ix and 0xFFFF) or ((iy and 0xFFFF) shl 16)
    }

    private fun applyPortAnalog(
        port: Int,
        source: Int,
        packed: Int,
    ) {
        if (port !in appliedAnalogLeft.indices) return
        val cache =
            when (source) {
                GLRetroView.MOTION_SOURCE_ANALOG_LEFT -> appliedAnalogLeft
                GLRetroView.MOTION_SOURCE_ANALOG_RIGHT -> appliedAnalogRight
                else -> return
            }
        if (cache[port] == packed) return
        cache[port] = packed
        val ix = (packed and 0xFFFF).toShort().toInt()
        val iy = ((packed ushr 16) and 0xFFFF).toShort().toInt()
        val fx = (ix / 32767f).coerceIn(-1f, 1f)
        val fy = (iy / 32767f).coerceIn(-1f, 1f)
        onRemoteMotionEvent(source, fx, fy, port)
    }

    private fun applyPortJoypadMask(
        port: Int,
        newMask: Int,
    ) {
        if (port !in appliedJoypadMasks.indices) return
        val prevMask = appliedJoypadMasks[port]
        if (prevMask == newMask) return
        appliedJoypadMasks[port] = newMask
        val changed = prevMask xor newMask
        for (bit in 0 until 16) {
            if ((changed and (1 shl bit)) != 0) {
                val keyCode = retroPadBitToAndroidKey(bit)
                if (keyCode != 0) {
                    val isDown = (newMask and (1 shl bit)) != 0
                    onRemoteKeyEvent(
                        if (isDown) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP,
                        keyCode,
                        port,
                    )
                }
            }
        }
        if ((changed and NetplayDpadHelper.DPAD_BITS_MASK) != 0) {
            val (dx, dy) = NetplayDpadHelper.joypadMaskToDpadAxes(newMask)
            onRemoteMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, dx, dy, port)
        }
    }

    private fun releaseRemoteKeysForPort(port: Int) {
        if (port !in appliedJoypadMasks.indices) return
        remoteInputLatch.resetPort(port)
        val hadDpad = (appliedJoypadMasks[port] and NetplayDpadHelper.DPAD_BITS_MASK) != 0
        if (appliedJoypadMasks[port] != 0) {
            applyPortJoypadMask(port, 0)
        } else if (hadDpad) {
            onRemoteMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, 0f, 0f, port)
        }
        if (appliedAnalogLeft[port] != 0) {
            applyPortAnalog(port, GLRetroView.MOTION_SOURCE_ANALOG_LEFT, 0)
        }
        if (appliedAnalogRight[port] != 0) {
            applyPortAnalog(port, GLRetroView.MOTION_SOURCE_ANALOG_RIGHT, 0)
        }
    }

    private fun releaseAllAppliedPorts() {
        remoteInputLatch.reset()
        for (port in appliedJoypadMasks.indices) {
            releaseRemoteKeysForPort(port)
        }
    }

    // =========================================================================
    // PROTOCOL v7/v8 SAVESTATE CONTAINER ("NETPLAY\x01" + "MEM ")
    // =========================================================================

    private fun wrapNetplayStateContainer(coreState: ByteArray): ByteArray {
        val alignedLen = (coreState.size + 7) and 7.inv()
        val bos = ByteArrayOutputStream(8 + 8 + alignedLen + 8)
        bos.write(
            byteArrayOf(
                'N'.code.toByte(),
                'E'.code.toByte(),
                'T'.code.toByte(),
                'P'.code.toByte(),
                'L'.code.toByte(),
                'A'.code.toByte(),
                'Y'.code.toByte(),
                1,
            ),
        )
        bos.write(byteArrayOf('M'.code.toByte(), 'E'.code.toByte(), 'M'.code.toByte(), ' '.code.toByte()))
        writeLeInt(bos, coreState.size)
        bos.write(coreState)
        repeat(alignedLen - coreState.size) { bos.write(0) }
        bos.write(byteArrayOf('E'.code.toByte(), 'N'.code.toByte(), 'D'.code.toByte(), ' '.code.toByte()))
        writeLeInt(bos, 0)
        return bos.toByteArray()
    }

    // =========================================================================
    // LAN UDP RESPONDER + TOKEN-AUTHENTICATED ROM SHARE
    // =========================================================================

    private fun startLanDiscoveryResponder(boundPort: Int) {
        scope.launch {
            var multicastLock: WifiManager.MulticastLock? = null
            try {
                if (appContext != null) {
                    runCatching {
                        val wifi = appContext.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                        multicastLock =
                            wifi?.createMulticastLock("LemuroidLanResponder")?.apply {
                                setReferenceCounted(false)
                                acquire()
                            }
                    }
                }
                runCatching {
                    DatagramSocket(MultiplayerSessionConfig.LAN_DISCOVERY_PORT).use { udp ->
                        udp.broadcast = true
                        lanBeaconSocket = udp
                        val buf = ByteArray(512)
                        while (!closed.get() && scope.isActive) {
                            val packet = DatagramPacket(buf, buf.size)
                            try {
                                udp.receive(packet)
                                val msg = String(packet.data, 0, packet.length).trim()
                                if (msg == "LEMUROID_HUB_DISCOVER") {
                                    val crcHex =
                                        String.format(Locale.US, "%08X", parseCrc32(config.gameCrcHex))
                                    val payload =
                                        JSONObject()
                                            .put("id", "lan_${config.gameTitle.hashCode()}_$boundPort")
                                            .put("host", config.hostDisplayName)
                                            .put("game", config.gameTitle)
                                            .put("version", config.romFileName.ifBlank { config.gameTitle })
                                            .put("crc", crcHex)
                                            .put("core", normalizeRetroArchCoreName(config.coreName, config.consoleId))
                                            .put("consoleId", config.consoleId)
                                            .put("port", boundPort)
                                            .put("romPort", boundRomSharePort)
                                            .put("romToken", activeRomShareToken)
                                            .put("hasPassword", config.roomPassword.isNotBlank())
                                            .toString()
                                            .toByteArray(Charsets.UTF_8)
                                    val reply = DatagramPacket(payload, payload.size, packet.address, packet.port)
                                    udp.send(reply)
                                }
                            } catch (_: Exception) {
                                if (closed.get()) break
                            }
                        }
                    }
                }
            } finally {
                runCatching {
                    if (multicastLock?.isHeld == true) {
                        multicastLock?.release()
                    }
                }
            }
        }
    }

    private fun startLanRomShareServer() {
        val ctx = appContext ?: return
        val uriStr = config.romFileUri.trim()
        if (uriStr.isBlank()) return
        val romServer = runCatching { ServerSocket(0) }.getOrNull() ?: return
        romShareServerSocket = romServer
        if (closed.get() || !scope.isActive) {
            romServer.close()
            return
        }
        boundRomSharePort = romServer.localPort
        scope.launch {
            runCatching {
                while (!closed.get() && scope.isActive) {
                    val client =
                        try {
                            romServer.accept()
                        } catch (_: Exception) {
                            break
                        }
                    if (trackPendingHostSocket(client)) {
                        launch {
                            try {
                                LanDiscoveryHelper.serveRomTcpConnection(
                                    context = ctx,
                                    romUriStr = uriStr,
                                    expectedToken = activeRomShareToken,
                                    socket = client,
                                    isClosed = { closed.get() },
                                )
                            } finally {
                                pendingHostSockets.remove(client)
                                runCatching { client.close() }
                            }
                        }
                    }
                }
            }
        }
    }

    private inline fun submitTx(crossinline block: () -> Unit) {
        if (closed.get() || txExecutor.isShutdown) return
        runCatching {
            txExecutor.execute {
                if (!closed.get()) {
                    block()
                }
            }
        }
    }

    private inline fun writePeerPacket(
        peer: PeerConnection,
        block: DataOutputStream.() -> Unit,
    ) {
        synchronized(peer.writeLock) {
            runCatching {
                peer.output.block()
                peer.output.flush()
            }.onFailure { error ->
                Timber.w(error, "Netplay peer write failed; closing transport")
                runCatching { peer.socket.close() }
            }
        }
    }

    private inline fun writeClientPacket(
        out: DataOutputStream,
        block: DataOutputStream.() -> Unit,
    ) {
        synchronized(clientWriteLock) {
            runCatching {
                out.block()
                out.flush()
            }.onFailure { error ->
                Timber.w(error, "Netplay client write failed; closing transport")
                if (clientOutputStream === out) runCatching { clientSocket?.close() }
            }
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        val pendingSockets: Map<Socket, Boolean> = pendingHostSockets
        for (socket in ArrayList(pendingSockets.keys)) runCatching { socket.close() }
        pendingHostSockets.clear()
        val activePeers = ArrayList(peers.values)
        peers.clear()
        val cOut = clientOutputStream
        val cSock = clientSocket
        val wasConnected = isPeerConnected
        val wasLockstep = isVideoGameLockstepActive
        isVideoGameLockstepActive = false
        lockstepPendingSnapshot = null
        isPeerConnected = false
        isConnecting = false
        clientIsPlaying = false
        clientPingMs = null
        clientUdpActive = false
        clientOutputStream = null
        clientSocket = null
        clientPortMap.clear()
        synchronized(portAllocationLock) {
            reservedClientNums.clear()
        }
        releaseAllAppliedPorts()
        if (wasLockstep) {
            runCatching { onLockstepModeChanged(false) }
        }
        updateHudState()

        if (activePeers.isNotEmpty() || (cOut != null && cSock != null && wasConnected)) {
            val sockets = activePeers.map { it.socket } + listOfNotNull(cSock)
            closeConnectionsWithDeadline(sockets) {
                for (peer in activePeers) {
                    runCatching {
                        synchronized(peer.writeLock) {
                            peer.output.writeInt(CMD_DISCONNECT)
                            peer.output.writeInt(0)
                            peer.output.flush()
                        }
                    }
                    runCatching { peer.socket.close() }
                }
                if (cOut != null && cSock != null && wasConnected) {
                    runCatching {
                        synchronized(clientWriteLock) {
                            cOut.writeInt(CMD_DISCONNECT)
                            cOut.writeInt(0)
                            cOut.flush()
                        }
                    }
                    runCatching { cSock.close() }
                }
            }
        } else {
            runCatching { cSock?.close() }
        }

        runCatching { lockstepDriverThread?.interrupt() }
        lockstepDriverThread = null
        runCatching { udpFastSocket?.close() }
        udpFastSocket = null
        runCatching { nsdRegistration?.close() }
        nsdRegistration = null
        runCatching { relayControlSocket?.close() }
        runCatching { serverSocket?.close() }
        runCatching { romShareServerSocket?.close() }
        runCatching { lanBeaconSocket?.close() }
        txExecutor.shutdownNow()
        scope.cancel()
    }

    private fun detectLocalPlatformMagic(): Int {
        val is64 =
            runCatching { android.os.Process.is64Bit() }.getOrNull()
                ?: run {
                    val arch = System.getProperty("os.arch").orEmpty().lowercase(Locale.ROOT)
                    "64" in arch || "aarch64" in arch || "x86_64" in arch || "amd64" in arch
                }
        return if (is64) PLATFORM_MAGIC_LP64 else PLATFORM_MAGIC_32
    }

    private fun applyLowLatencyQos(socket: Socket) {
        runCatching { socket.trafficClass = 0xB8 }
            .onFailure { runCatching { socket.trafficClass = 0x10 } }
    }

    private fun applyLowLatencyQos(socket: DatagramSocket) {
        runCatching { socket.trafficClass = 0xB8 }
            .onFailure { runCatching { socket.trafficClass = 0x10 } }
        runCatching { socket.receiveBufferSize = 65536 }
        runCatching { socket.sendBufferSize = 65536 }
    }

    private fun computePasswordHashHex(
        serverSalt: Int,
        password: String,
    ): String {
        val salted = String.format(Locale.US, "%08X", serverSalt) + password.take(127)
        val digest =
            MessageDigest.getInstance("SHA-256")
                .digest(salted.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(Locale.US, it) }
    }

    private fun encodeBase64NoWrap(bytes: ByteArray): String = encodeNetplayBase64(bytes)

    private fun decodeMitmSession(raw: String): ByteArray? =
        runCatching {
            val normalized = raw.trim().replace('-', '+').replace('_', '/')
            val padded =
                when (normalized.length % 4) {
                    2 -> "$normalized=="
                    3 -> "$normalized="
                    else -> normalized
                }
            decodeNetplayBase64(padded)
        }.getOrNull()

    private fun sumInputWordsForDevices(
        devicesMask: Int,
        configDevices: IntArray,
    ): Int {
        var total = 0
        for (d in 0 until MAX_INPUT_DEVICES) {
            if ((devicesMask and (1 shl d)) != 0) {
                total += inputWordsForDevice(configDevices.getOrElse(d) { RETRO_DEVICE_JOYPAD })
            }
        }
        return total.coerceAtLeast(1)
    }

    private fun inputWordsForDevice(deviceType: Int): Int {
        val base = deviceType and 0xFF
        val hasAnalogFlag = (deviceType and NETPLAY_DEVICE_ANALOG_JOYPAD_FLAG) != 0
        return when {
            base == 0 -> 0
            base == RETRO_DEVICE_ANALOG || hasAnalogFlag -> 3
            base == RETRO_DEVICE_MOUSE || base == RETRO_DEVICE_LIGHTGUN -> 2
            base == RETRO_DEVICE_KEYBOARD -> 5
            base == RETRO_DEVICE_JOYPAD -> 1
            else -> 0
        }
    }

    private fun encodeCString(
        text: String,
        fixedLen: Int,
    ): ByteArray {
        val out = ByteArray(fixedLen)
        val raw = text.toByteArray(Charsets.UTF_8)
        System.arraycopy(raw, 0, out, 0, raw.size.coerceAtMost(fixedLen - 1))
        return out
    }

    private fun decodeCString(bytes: ByteArray): String {
        val zeroIdx = bytes.indexOf(0.toByte())
        val len = if (zeroIdx >= 0) zeroIdx else bytes.size
        return String(bytes, 0, len, Charsets.UTF_8).trim()
    }

    private fun readBeInt(
        b: ByteArray,
        offset: Int,
    ): Int =
        ((b[offset].toInt() and 0xFF) shl 24) or
            ((b[offset + 1].toInt() and 0xFF) shl 16) or
            ((b[offset + 2].toInt() and 0xFF) shl 8) or
            (b[offset + 3].toInt() and 0xFF)

    private fun readBeLong(
        b: ByteArray,
        offset: Int,
    ): Long =
        ((readBeInt(b, offset).toLong() and 0xFFFFFFFFL) shl 32) or
            (readBeInt(b, offset + 4).toLong() and 0xFFFFFFFFL)

    private fun writeLeInt(
        bos: ByteArrayOutputStream,
        v: Int,
    ) {
        bos.write(v and 0xFF)
        bos.write((v ushr 8) and 0xFF)
        bos.write((v ushr 16) and 0xFF)
        bos.write((v ushr 24) and 0xFF)
    }

    private fun firstSetBit(mask: Int): Int {
        for (i in 0 until 16) {
            if ((mask and (1 shl i)) != 0) return i
        }
        return 1
    }

    private fun parseCrc32(hex: String): Int =
        runCatching { hex.trim().removePrefix("0x").toLong(16).toInt() }.getOrDefault(0)

    private fun deflateZlib(data: ByteArray): ByteArray? {
        val deflater = Deflater(Deflater.BEST_SPEED)
        return try {
            deflater.setInput(data)
            deflater.finish()
            val bos = ByteArrayOutputStream(data.size / 2 + 64)
            val buf = ByteArray(8192)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                if (n > 0) bos.write(buf, 0, n) else break
            }
            bos.toByteArray()
        } catch (_: Exception) {
            null
        } finally {
            deflater.end()
        }
    }

    private fun inflateZlib(compressed: ByteArray, expectedSize: Int): ByteArray? =
        inflateNetplayState(compressed, expectedSize, MAX_DECOMPRESSED_STATE_BYTES)

    private fun isAnalogSystem(consoleId: String): Boolean =
        when (consoleId.lowercase(Locale.ROOT)) {
            "n64", "psx", "psp", "dc", "saturn", "n3ds" -> true
            else -> false
        }

    private fun normalizeRetroArchCoreName(
        coreName: String,
        consoleId: String,
    ): String {
        val raw = coreName.trim()
        val lower = raw.lowercase(Locale.ROOT)
        val byCore =
            when {
                lower.isEmpty() || lower == consoleId.lowercase(Locale.ROOT) -> null
                "snes9x 2002" in lower || "snes9x2002" in lower -> "Snes9x 2002"
                "snes9x 2005" in lower || "snes9x2005" in lower -> "Snes9x 2005"
                "snes9x 2010" in lower || "snes9x2010" in lower -> "Snes9x 2010"
                "snes9x" in lower -> "Snes9x"
                "bsnes" in lower -> "bsnes"
                "mesen-s" in lower || "mesen_s" in lower -> "Mesen-S"
                "mesen" in lower -> "Mesen"
                "fceumm" in lower -> "FCEUmm"
                "nestopia" in lower -> "Nestopia"
                "quicknes" in lower -> "QuickNES"
                "genesis_plus_gx" in lower || "genesis plus gx" in lower -> "Genesis Plus GX"
                "picodrive" in lower -> "PicoDrive"
                "mgba" in lower -> "mGBA"
                "vba" in lower -> "VBA-M"
                "gpsp" in lower -> "gpSP"
                "gambatte" in lower -> "Gambatte"
                "sameboy" in lower -> "SameBoy"
                "pcsx_rearmed" in lower || "pcsx-rearmed" in lower || "pcsxrearmed" in lower -> "PCSX-ReARMed"
                "swanstation" in lower -> "SwanStation"
                "duckstation" in lower -> "DuckStation"
                "mednafen_psx_hw" in lower -> "Beetle PSX HW"
                "mednafen_psx" in lower -> "Beetle PSX"
                "mupen64plus_legacy" in lower -> "Mupen64Plus GLES3"
                "mupen64" in lower -> "Mupen64Plus-Next"
                "ppsspp" in lower -> "PPSSPP"
                "fbneo" in lower || "finalburn neo" in lower -> "FinalBurn Neo"
                "fbalpha2012" in lower || "fba2012" in lower -> "FB Alpha 2012"
                "mame2003_plus" in lower || "mame2003plus" in lower || "mame 2003-plus" in lower -> "MAME 2003-Plus"
                "mame2003" in lower -> "MAME 2003"
                "desmume2015" in lower -> "DeSmuME 2015"
                "desmume" in lower -> "DeSmuME"
                "melonds" in lower -> "melonDS"
                "noods" in lower -> "NooDS"
                "dsperate" in lower -> "DSperate"
                "stella" in lower -> "Stella"
                "dosbox" in lower -> "DOSBox-pure"
                "mednafen_pce" in lower || "pce_fast" in lower -> "Beetle PCE Fast"
                else -> raw
            }
        if (byCore != null) return byCore
        return when (consoleId.lowercase(Locale.ROOT)) {
            "snes" -> "Snes9x"
            "nes" -> "FCEUmm"
            "md", "genesis" -> "Genesis Plus GX"
            "gba" -> "mGBA"
            "gb", "gbc" -> "Gambatte"
            "psx" -> "PCSX-ReARMed"
            "n64" -> "Mupen64Plus-Next"
            "fbneo" -> "FinalBurn Neo"
            "mame2003plus" -> "MAME 2003-Plus"
            "mame", "arcade" -> "FinalBurn Neo"
            else -> raw.ifBlank { "Libretro" }
        }
    }

    private fun androidKeyToRetroPadBit(keyCode: Int): Int =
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
            else -> -1
        }

    private fun retroPadBitToAndroidKey(bit: Int): Int =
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
            else -> 0
        }

    companion object {
        private const val NETPLAY_MAGIC = 0x52414E50 // RANP
        private const val FULL_MAGIC = 0x46554C4C // FULL
        private const val BANNED_MAGIC = 0x44454E59 // DENY

        private const val MITM_SESSION_MAGIC = 0x52415453 // RATS
        private const val MITM_LINK_MAGIC = 0x5241544C // RATL
        private const val MITM_ADDR_MAGIC = 0x52415441 // RATA
        private const val MITM_PING_MAGIC = 0x52415450 // RATP

        private const val VGU1_MAGIC = 0x56475531 // VGU1
        private const val VGU1_HEADER_BYTES = 11
        private const val VGU1_MAX_HISTORY = 8

        private const val LOW_PROTOCOL_VERSION = 5
        private const val HIGH_PROTOCOL_VERSION = 8
        private const val NETPLAY_COMPRESSION_ZLIB = 1
        private const val PLATFORM_MAGIC_32 = (4 shl 15) or 4
        private const val PLATFORM_MAGIC_WIN64 = (8 shl 15) or 4
        private const val PLATFORM_MAGIC_LP64 = (8 shl 15) or 8
        private const val IMPL_MAGIC = 0x00001918

        private const val NICK_LEN = 32
        private const val PASSWORD_HASH_LEN = 64
        private const val MAX_INPUT_DEVICES = 16
        private const val MAX_HOST_CONNECTIONS = 8
        private const val RETRO_DEVICE_JOYPAD = 1
        private const val RETRO_DEVICE_MOUSE = 2
        private const val RETRO_DEVICE_KEYBOARD = 3
        private const val RETRO_DEVICE_LIGHTGUN = 4
        private const val RETRO_DEVICE_ANALOG = 5
        private const val NETPLAY_DEVICE_ANALOG_JOYPAD_FLAG = 1 shl 30

        private const val CMD_NAK = 0x0001
        private const val CMD_DISCONNECT = 0x0002
        private const val CMD_INPUT = 0x0003
        private const val CMD_NOINPUT = 0x0004
        private const val CMD_NICK = 0x0020
        private const val CMD_PASSWORD = 0x0021
        private const val CMD_INFO = 0x0022
        private const val CMD_SYNC = 0x0023
        private const val CMD_SPECTATE = 0x0024
        private const val CMD_PLAY = 0x0025
        private const val CMD_MODE = 0x0026
        private const val CMD_MODE_REFUSED = 0x0027
        private const val CMD_CRC = 0x0040
        private const val CMD_REQUEST_SAVESTATE = 0x0041
        private const val CMD_LOAD_SAVESTATE = 0x0042
        private const val CMD_PAUSE = 0x0043
        private const val CMD_RESUME = 0x0044
        private const val CMD_STALL = 0x0045
        private const val CMD_RESET = 0x0046
        private const val CMD_PLAYER_CHAT = 0x1000
        private const val CHAT_MAX_BYTES = 95
        private const val CMD_PING_REQUEST = 0x1100
        private const val CMD_PING_RESPONSE = 0x1101
        private const val CMD_VG_LOCKSTEP_SYNC = 0x1102
        private const val CMD_SETTING_ALLOW_PAUSING = 0x2000
        private const val CMD_SETTING_INPUT_LATENCY_FRAMES = 0x2001

        private const val SYNC_BIT_PAUSED = 1 shl 31
        private const val MODE_BIT_YOU = 1 shl 31
        private const val MODE_BIT_PLAYING = 1 shl 30

        private const val FALLBACK_FRAME_IDLE_MS = 150L
        private const val PING_INTERVAL_MS = 2000L
        private const val LOCKSTEP_FRAME_NS = 16_666_667L
        private const val LOCKSTEP_RESEND_THRESHOLD_NS = 6_000_000L
        private const val LOCKSTEP_RESEND_INTERVAL_NS = 8_000_000L

        private const val MAX_PACKET_BYTES = 16 * 1024 * 1024
        private const val MAX_DECOMPRESSED_STATE_BYTES = 32 * 1024 * 1024
    }
}
