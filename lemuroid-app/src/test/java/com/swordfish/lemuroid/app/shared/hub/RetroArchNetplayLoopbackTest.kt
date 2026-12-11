package com.swordfish.lemuroid.app.shared.hub

import android.view.KeyEvent
import com.swordfish.libretrodroid.GLRetroView
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

class RetroArchNetplayLoopbackTest {
    private fun awaitUntil(
        timeoutMs: Long = 6_000L,
        pollMs: Long = 15L,
        predicate: () -> Boolean,
    ): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return true
            Thread.sleep(pollMs)
        }
        return predicate()
    }

    @Test
    fun occupiedDirectPortReportsFailureInsteadOfSilentlyHostingElsewhere() {
        ServerSocket(0).use { occupied ->
            val notices = CopyOnWriteArrayList<String>()
            val host = MultiplayerNetplaySession(
                config = hostConfig().copy(port = occupied.localPort),
                onStatusNotice = { notices += it },
                onRemoteKeyEvent = { _, _, _ -> },
                onRemoteMotionEvent = { _, _, _, _ -> },
                onRequestSerializeState = { null },
                onApplyRemoteState = {},
            )
            try {
                host.start()
                assertTrue(awaitUntil { notices.any { it.contains("Não foi possível hospedar na porta ${occupied.localPort}") } })
                assertFalse(host.isPeerConnected)
                assertFalse(host.isConnecting)
            } finally { host.close() }
        }
    }

    @Test
    fun closingHostClosesPeersThatHaveNotCompletedTheHandshake() {
        val host = MultiplayerNetplaySession(
            config = hostConfig(supportsSavestateSync = false),
            onStatusNotice = {}, onRemoteKeyEvent = { _, _, _ -> }, onRemoteMotionEvent = { _, _, _, _ -> },
            onRequestSerializeState = { null }, onApplyRemoteState = {},
        )
        try {
            host.start()
            assertTrue("Host must listen", awaitUntil { host.boundPort > 0 })
            java.net.Socket("127.0.0.1", host.boundPort).use { peer ->
                peer.soTimeout = 2_000
                val output = DataOutputStream(peer.getOutputStream())
                val input = DataInputStream(peer.getInputStream())
                // Read the host pre-header to prove accept() and its coroutine ran, then
                // withhold NICK. The socket has not entered the admitted peers[] map.
                intArrayOf(0x52414E50, (4 shl 15) or 4, 0, 8, 5, 1).forEach { output.writeInt(it) }
                output.flush()
                assertEquals(0x52414E50, input.readInt())
                repeat(5) { input.readInt() }
                host.close()
                try {
                    assertEquals("Unadmitted transport must close with the session", -1, peer.getInputStream().read())
                } catch (_: java.net.SocketException) {
                    // TCP reset is also a valid transport closure.
                }
            }
            assertFalse(host.isPeerConnected)
        } finally {
            host.close()
        }
    }

    private fun hostConfig(
        consoleId: String = "snes",
        coreName: String = "Snes9x",
        roomPassword: String = "",
        maxPlayers: Int = 4,
        supportsSavestateSync: Boolean = true,
    ): MultiplayerSessionConfig =
        MultiplayerSessionConfig(
            isHost = true,
            protocol = MultiplayerProtocol.RETROARCH,
            hostIp = "127.0.0.1",
            port = 0,
            relayHost = "",
            hostDisplayName = "HostP1",
            gameTitle = "Super Test Bros",
            romFileName = "Super Test Bros (USA).sfc",
            gameCrcHex = "DEADBEEF",
            consoleId = consoleId,
            coreName = coreName,
            localCoreName = coreName,
            roomPassword = roomPassword,
            maxPlayers = maxPlayers,
            supportsSavestateSync = supportsSavestateSync,
        )

    private fun clientConfig(
        port: Int,
        displayName: String = "ClientP2",
        consoleId: String = "snes",
        coreName: String = "Snes9x",
        roomPassword: String = "",
    ): MultiplayerSessionConfig =
        MultiplayerSessionConfig(
            isHost = false,
            protocol = MultiplayerProtocol.RETROARCH,
            hostIp = "127.0.0.1",
            port = port,
            relayHost = "",
            hostDisplayName = displayName,
            gameTitle = "Super Test Bros",
            romFileName = "Super Test Bros (USA).sfc",
            gameCrcHex = "DEADBEEF",
            consoleId = consoleId,
            coreName = coreName,
            localCoreName = coreName,
            roomPassword = roomPassword,
        )

    @Test
    fun handshakeV8TransfersZlibNetplaySavestateToClient() {
        val expectedState = ByteArray(4096) { idx -> ((idx * 31 + 7) and 0xFF).toByte() }
        val receivedState = AtomicReference<ByteArray?>(null)
        val stateAppliedLatch = CountDownLatch(1)

        val host =
            MultiplayerNetplaySession(
                config = hostConfig(supportsSavestateSync = true),
                onStatusNotice = {},
                onRemoteKeyEvent = { _, _, _ -> },
                onRemoteMotionEvent = { _, _, _, _ -> },
                onRequestSerializeState = { expectedState },
                onApplyRemoteState = {},
            )
        var client: MultiplayerNetplaySession? = null
        try {
            host.start()
            assertTrue("Host failed to bind ephemeral TCP port", awaitUntil { host.boundPort > 0 })

            client =
                MultiplayerNetplaySession(
                    config = clientConfig(port = host.boundPort),
                    onStatusNotice = {},
                    onRemoteKeyEvent = { _, _, _ -> },
                    onRemoteMotionEvent = { _, _, _, _ -> },
                    onRequestSerializeState = { null },
                    onApplyRemoteState = { bytes ->
                        receivedState.set(bytes)
                        stateAppliedLatch.countDown()
                    },
                )
            client.start()

            assertTrue("Client did not connect and enter playing state", awaitUntil { client.isPeerConnected && client.isPlayingLocally })
            assertTrue("Host did not report connected peer", awaitUntil { host.isPeerConnected && host.hudState.value.connectedPlayers == 2 })
            assertTrue("Client did not receive initial zlib+NETPLAY savestate", stateAppliedLatch.await(5, TimeUnit.SECONDS))
            assertArrayEquals(expectedState, receivedState.get())
            assertEquals(0, host.localPortIndex)
            assertEquals(1, client.localPortIndex)
        } finally {
            client?.close()
            host.close()
        }
    }

    @Test
    fun roomPasswordAcceptsValidPasswordAndRejectsWrongPassword() {
        val host =
            MultiplayerNetplaySession(
                config = hostConfig(roomPassword = "secret-123", supportsSavestateSync = false),
                onStatusNotice = {},
                onRemoteKeyEvent = { _, _, _ -> },
                onRemoteMotionEvent = { _, _, _, _ -> },
                onRequestSerializeState = { null },
                onApplyRemoteState = {},
            )
        var wrongClient: MultiplayerNetplaySession? = null
        var validClient: MultiplayerNetplaySession? = null
        try {
            host.start()
            assertTrue("Host failed to bind port", awaitUntil { host.boundPort > 0 })

            wrongClient =
                MultiplayerNetplaySession(
                    config = clientConfig(port = host.boundPort, displayName = "Intruder", roomPassword = "wrong-password"),
                    onStatusNotice = {},
                    onRemoteKeyEvent = { _, _, _ -> },
                    onRemoteMotionEvent = { _, _, _, _ -> },
                    onRequestSerializeState = { null },
                    onApplyRemoteState = {},
                )
            wrongClient.start()
            assertTrue("Wrong-password client did not finish connecting attempt", awaitUntil { !wrongClient.isConnecting })
            assertFalse("Wrong password must be rejected", wrongClient.isPeerConnected)
            assertFalse("Wrong password must not enter playing state", wrongClient.isPlayingLocally)
            assertFalse("Host should not report connected peer after rejected attempt", host.isPeerConnected)

            validClient =
                MultiplayerNetplaySession(
                    config = clientConfig(port = host.boundPort, displayName = "Friend", roomPassword = "secret-123"),
                    onStatusNotice = {},
                    onRemoteKeyEvent = { _, _, _ -> },
                    onRemoteMotionEvent = { _, _, _, _ -> },
                    onRequestSerializeState = { null },
                    onApplyRemoteState = {},
                )
            validClient.start()
            assertTrue("Valid-password client should connect and play", awaitUntil { validClient.isPeerConnected && validClient.isPlayingLocally })
            assertTrue("Host should see valid client", awaitUntil { host.isPeerConnected && host.hudState.value.connectedPlayers == 2 })
        } finally {
            wrongClient?.close()
            validClient?.close()
            host.close()
        }
    }

    @Test
    fun multiPeerHostThreePlayersAndSpectatorToggleUpdatesHudState() {
        val host =
            MultiplayerNetplaySession(
                config = hostConfig(maxPlayers = 3, supportsSavestateSync = false),
                onStatusNotice = {},
                onRemoteKeyEvent = { _, _, _ -> },
                onRemoteMotionEvent = { _, _, _, _ -> },
                onRequestSerializeState = { null },
                onApplyRemoteState = {},
            )
        var clientP2: MultiplayerNetplaySession? = null
        var clientP3: MultiplayerNetplaySession? = null
        try {
            host.start()
            assertTrue("Host failed to bind port", awaitUntil { host.boundPort > 0 })

            clientP2 =
                MultiplayerNetplaySession(
                    config = clientConfig(port = host.boundPort, displayName = "PlayerTwo"),
                    onStatusNotice = {},
                    onRemoteKeyEvent = { _, _, _ -> },
                    onRemoteMotionEvent = { _, _, _, _ -> },
                    onRequestSerializeState = { null },
                    onApplyRemoteState = {},
                )
            clientP2.start()
            assertTrue("P2 did not join as playing", awaitUntil { clientP2.isPeerConnected && clientP2.isPlayingLocally })

            clientP3 =
                MultiplayerNetplaySession(
                    config = clientConfig(port = host.boundPort, displayName = "PlayerThree"),
                    onStatusNotice = {},
                    onRemoteKeyEvent = { _, _, _ -> },
                    onRemoteMotionEvent = { _, _, _, _ -> },
                    onRequestSerializeState = { null },
                    onApplyRemoteState = {},
                )
            clientP3.start()
            assertTrue("P3 did not join as playing", awaitUntil { clientP3.isPeerConnected && clientP3.isPlayingLocally })

            assertTrue(
                "Host HUD should show 3 players and 0 spectators",
                awaitUntil {
                    val hud = host.hudState.value
                    hud.connectedPlayers == 3 && hud.spectatorCount == 0
                },
            )
            assertEquals(setOf(1, 2), setOf(clientP2.localPortIndex, clientP3.localPortIndex))

            // Toggle P3 from Player -> Spectator (CMD_SPECTATE)
            clientP3.requestToggleSpectatorOrPlay()
            assertTrue("P3 did not switch to spectator", awaitUntil { !clientP3.isPlayingLocally && clientP3.hudState.value.role == NetplayRole.SPECTATOR })
            assertTrue(
                "Host HUD should show 2 players and 1 spectator",
                awaitUntil {
                    val hud = host.hudState.value
                    hud.connectedPlayers == 2 && hud.spectatorCount == 1
                },
            )

            // Toggle P3 back from Spectator -> Player (CMD_PLAY)
            clientP3.requestToggleSpectatorOrPlay()
            assertTrue("P3 did not return to playing", awaitUntil { clientP3.isPlayingLocally && clientP3.hudState.value.role == NetplayRole.PLAYER })
            assertTrue(
                "Host HUD should show 3 players and 0 spectators again",
                awaitUntil {
                    val hud = host.hudState.value
                    hud.connectedPlayers == 3 && hud.spectatorCount == 0
                },
            )
        } finally {
            clientP3?.close()
            clientP2?.close()
            host.close()
        }
    }

    @Test
    fun frameDrivenInputAndAnalogPackingDeliveryBetweenHostAndClient() {
        val hostReceivedKeys = CopyOnWriteArrayList<Triple<Int, Int, Int>>()
        val hostReceivedMotions = CopyOnWriteArrayList<Pair<Int, Pair<Float, Float>>>()
        val clientReceivedKeys = CopyOnWriteArrayList<Triple<Int, Int, Int>>()
        val clientReceivedMotions = CopyOnWriteArrayList<Pair<Int, Pair<Float, Float>>>()

        // Use "psx" so isAnalogSystem() == true and hostInputWords == 3 (joypad + left/right analog)
        val host =
            MultiplayerNetplaySession(
                config = hostConfig(consoleId = "psx", coreName = "PCSX-ReARMed", supportsSavestateSync = false),
                onStatusNotice = {},
                onRemoteKeyEvent = { action, keyCode, port -> hostReceivedKeys += Triple(action, keyCode, port) },
                onRemoteMotionEvent = { source, x, y, _ -> hostReceivedMotions += source to (x to y) },
                onRequestSerializeState = { null },
                onApplyRemoteState = {},
            )
        var client: MultiplayerNetplaySession? = null
        try {
            host.start()
            assertTrue("Host failed to bind port", awaitUntil { host.boundPort > 0 })

            client =
                MultiplayerNetplaySession(
                    config = clientConfig(port = host.boundPort, consoleId = "psx", coreName = "PCSX-ReARMed"),
                    onStatusNotice = {},
                    onRemoteKeyEvent = { action, keyCode, port -> clientReceivedKeys += Triple(action, keyCode, port) },
                    onRemoteMotionEvent = { source, x, y, _ -> clientReceivedMotions += source to (x to y) },
                    onRequestSerializeState = { null },
                    onApplyRemoteState = {},
                )
            client.start()
            assertTrue("Client did not enter playing state", awaitUntil { client.isPeerConnected && client.isPlayingLocally })

            // Host presses BUTTON_A + tilts left analog
            host.sendLocalKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A)
            host.sendLocalAnalog(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, 0.75f, -0.5f)
            // Client presses BUTTON_B + tilts right analog
            client.sendLocalKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_B)
            client.sendLocalAnalog(GLRetroView.MOTION_SOURCE_ANALOG_RIGHT, -0.25f, 0.8f)

            // Drive frames explicitly via onEmulatorFrameRendered()
            repeat(5) {
                host.onEmulatorFrameRendered()
                client.onEmulatorFrameRendered()
                Thread.sleep(20L)
            }

            assertTrue(
                "Client should receive Host's BUTTON_A down on port 0",
                awaitUntil {
                    clientReceivedKeys.any { it.first == KeyEvent.ACTION_DOWN && it.second == KeyEvent.KEYCODE_BUTTON_A && it.third == 0 }
                },
            )
            assertTrue(
                "Client should receive Host's left analog unpacked accurately",
                awaitUntil {
                    clientReceivedMotions.any { (src, xy) ->
                        src == GLRetroView.MOTION_SOURCE_ANALOG_LEFT &&
                            abs(xy.first - 0.75f) < 0.01f &&
                            abs(xy.second - (-0.5f)) < 0.01f
                    }
                },
            )
            assertTrue(
                "Host should receive Client's BUTTON_B down on port 1",
                awaitUntil {
                    hostReceivedKeys.any { it.first == KeyEvent.ACTION_DOWN && it.second == KeyEvent.KEYCODE_BUTTON_B && it.third == 1 }
                },
            )
            assertTrue(
                "Host should receive Client's right analog unpacked accurately",
                awaitUntil {
                    hostReceivedMotions.any { (src, xy) ->
                        src == GLRetroView.MOTION_SOURCE_ANALOG_RIGHT &&
                            abs(xy.first - (-0.25f)) < 0.01f &&
                            abs(xy.second - 0.8f) < 0.01f
                    }
                },
            )
        } finally {
            client?.close()
            host.close()
        }
    }

    @Test
    fun pingRttPopulatesHudStateAndHostSendResetTriggersOnRemoteReset() {
        val resetCount = AtomicInteger(0)
        val host =
            MultiplayerNetplaySession(
                config = hostConfig(supportsSavestateSync = false),
                onStatusNotice = {},
                onRemoteKeyEvent = { _, _, _ -> },
                onRemoteMotionEvent = { _, _, _, _ -> },
                onRequestSerializeState = { null },
                onApplyRemoteState = {},
            )
        var client: MultiplayerNetplaySession? = null
        try {
            host.start()
            assertTrue("Host failed to bind port", awaitUntil { host.boundPort > 0 })

            client =
                MultiplayerNetplaySession(
                    config = clientConfig(port = host.boundPort),
                    onStatusNotice = {},
                    onRemoteKeyEvent = { _, _, _ -> },
                    onRemoteMotionEvent = { _, _, _, _ -> },
                    onRequestSerializeState = { null },
                    onApplyRemoteState = {},
                    onRemoteReset = { resetCount.incrementAndGet() },
                )
            client.start()
            assertTrue("Client did not connect", awaitUntil { client.isPeerConnected && client.isPlayingLocally })

            // A VideoGame peer without savestate sync first resets into the lockstep epoch.
            // The handler publishes local injection only after that initial reset callback.
            assertTrue("Client did not enter its initial lockstep epoch", awaitUntil { client.handlesLocalInputInjection })
            val resetsBeforeRequest = resetCount.get()

            // The explicit reset must deliver exactly one additional callback.
            host.sendReset()
            assertTrue("Client onRemoteReset was not triggered", awaitUntil { resetCount.get() == resetsBeforeRequest + 1 })

            // CMD_PING_REQUEST / CMD_PING_RESPONSE runs every 2000ms -> verify hudState.pingMs is populated
            assertTrue(
                "Host HUD pingMs should be populated after RTT exchange",
                awaitUntil(timeoutMs = 5_000L) { host.hudState.value.pingMs != null },
            )
            assertTrue(
                "Client HUD pingMs should be populated after RTT exchange",
                awaitUntil(timeoutMs = 5_000L) { client.hudState.value.pingMs != null },
            )
            assertNotNull(host.hudState.value.pingMs)
            assertNotNull(client.hudState.value.pingMs)
            assertTrue(host.hudState.value.pingMs!! in 0..2000)
            assertTrue(client.hudState.value.pingMs!! in 0..2000)
        } finally {
            client?.close()
            host.close()
        }
    }

    @Test
    fun lanRomTcpTransferValidTokenTransfersExactBytesAndInvalidTokenThrowsSecurityException() {
        val tempFile = File.createTempFile("lemuroid_rom_sync_test_", ".sfc")
        val romBytes = ByteArray(12_345) { i -> ((i * 17 + 3) and 0xFF).toByte() }
        tempFile.writeBytes(romBytes)
        val validToken = LanDiscoveryHelper.generateSessionToken()
        val server = ServerSocket(0)
        val serverClosed = AtomicBoolean(false)
        val serverThread =
            Thread {
                while (!serverClosed.get()) {
                    val sock =
                        try {
                            server.accept()
                        } catch (_: Exception) {
                            break
                        }
                    LanDiscoveryHelper.serveFileTcpConnection(
                        file = tempFile,
                        expectedToken = validToken,
                        socket = sock,
                        isClosed = { serverClosed.get() },
                    )
                }
            }.apply {
                isDaemon = true
                start()
            }

        try {
            // 1. Valid token -> exact bytes transferred
            val out = ByteArrayOutputStream()
            var lastProgress = 0L
            val downloaded =
                LanDiscoveryHelper.downloadRomOverTcp(
                    host = "127.0.0.1",
                    port = server.localPort,
                    token = validToken,
                    output = out,
                    onProgress = { bytes, _ -> lastProgress = bytes },
                    isActiveCheck = {},
                )
            assertEquals(romBytes.size.toLong(), downloaded)
            assertEquals(romBytes.size.toLong(), lastProgress)
            assertArrayEquals(romBytes, out.toByteArray())

            // 2. Invalid token -> SecurityException
            try {
                LanDiscoveryHelper.downloadRomOverTcp(
                    host = "127.0.0.1",
                    port = server.localPort,
                    token = "invalid-token-0000",
                    output = ByteArrayOutputStream(),
                    onProgress = { _, _ -> },
                    isActiveCheck = {},
                )
                fail("Expected SecurityException for invalid ROM transfer token")
            } catch (_: SecurityException) {
                // expected
            }
        } finally {
            serverClosed.set(true)
            runCatching { server.close() }
            serverThread.join(1_000L)
            tempFile.delete()
        }
    }

    @Test
    fun transientConnectRefusalRetriesAndConnectsWhenHostBecomesAvailable() {
        val port = ServerSocket(0).use { it.localPort }
        val retryNotice = CountDownLatch(1)
        val host = MultiplayerNetplaySession(
            config = hostConfig(supportsSavestateSync = false).copy(port = port),
            onStatusNotice = {}, onRemoteKeyEvent = { _, _, _ -> }, onRemoteMotionEvent = { _, _, _, _ -> },
            onRequestSerializeState = { null }, onApplyRemoteState = {},
        )
        val client = MultiplayerNetplaySession(
            config = clientConfig(port),
            onStatusNotice = { if (it.contains("Tentando novamente")) retryNotice.countDown() },
            onRemoteKeyEvent = { _, _, _ -> }, onRemoteMotionEvent = { _, _, _, _ -> },
            onRequestSerializeState = { null }, onApplyRemoteState = {},
        )
        try {
            client.start()
            assertTrue("Refused connection should be retried", retryNotice.await(3, TimeUnit.SECONDS))
            host.start()
            assertTrue("Client should recover from a transient initial refusal", awaitUntil { client.isPeerConnected && client.isPlayingLocally })
            assertEquals(port, host.boundPort)
        } finally {
            client.close()
            host.close()
        }
    }

    @Test
    fun knownDifferentRomIsRejectedBeforeJoiningInsteadOfReportedAsConnectionLoss() {
        val notices = CopyOnWriteArrayList<String>()
        val host = MultiplayerNetplaySession(
            config = hostConfig(supportsSavestateSync = false),
            onStatusNotice = {}, onRemoteKeyEvent = { _, _, _ -> }, onRemoteMotionEvent = { _, _, _, _ -> },
            onRequestSerializeState = { null }, onApplyRemoteState = {},
        )
        var client: MultiplayerNetplaySession? = null
        try {
            host.start()
            assertTrue(awaitUntil { host.boundPort > 0 })
            client = MultiplayerNetplaySession(
                config = clientConfig(host.boundPort).copy(gameCrcHex = "12345678"),
                onStatusNotice = { notices += it }, onRemoteKeyEvent = { _, _, _ -> }, onRemoteMotionEvent = { _, _, _, _ -> },
                onRequestSerializeState = { null }, onApplyRemoteState = {},
            )
            client.start()
            assertTrue(awaitUntil { !client.isConnecting })
            assertFalse(client.isPeerConnected)
            assertTrue(notices.any { it.contains("CRC diferente") })
        } finally {
            client?.close()
            host.close()
        }
    }

    @Test
    fun failedStateApplicationCannotContinueAsASynchronizedSession() {
        val notices = CopyOnWriteArrayList<String>()
        val host = MultiplayerNetplaySession(
            config = hostConfig(),
            onStatusNotice = {}, onRemoteKeyEvent = { _, _, _ -> }, onRemoteMotionEvent = { _, _, _, _ -> },
            onRequestSerializeState = { byteArrayOf(1, 2, 3, 4) }, onApplyRemoteState = {},
        )
        var client: MultiplayerNetplaySession? = null
        try {
            host.start()
            assertTrue(awaitUntil { host.boundPort > 0 })
            client = MultiplayerNetplaySession(
                config = clientConfig(host.boundPort),
                onStatusNotice = { notices += it }, onRemoteKeyEvent = { _, _, _ -> }, onRemoteMotionEvent = { _, _, _, _ -> },
                onRequestSerializeState = { null }, onApplyRemoteState = { error("estado rejeitado") },
            )
            client.start()
            assertTrue(awaitUntil { notices.any { it.contains("Falha de sincronização") } })
            assertTrue(awaitUntil { !client.isPeerConnected && !client.isPlayingLocally })
        } finally {
            client?.close()
            host.close()
        }
    }

    @Test
    fun externalHostReceivesHonestLocalInfoWithoutUnsolicitedPing() = externalHostScenario()

    @Test
    fun externalPasswordHostRequiresNickBeforePassword() = externalHostScenario(roomPassword = "correct-password")

    @Test
    fun externalHostAheadPacketsDoNotCauseInputFrameGaps() = externalHostScenario(advanceHost = true)

    @Test
    fun externalRelayReceivesRatsSessionBeforeNetplayHeader() = externalHostScenario(useRelay = true)

    private fun externalHostScenario(roomPassword: String = "", advanceHost: Boolean = false, useRelay: Boolean = false) {
        val externalImplMagic = 0x00000001 // Non-VideoGame RetroArch host
        val hostCrc = 0xCAFEBABE.toInt()
        val hostCoreName = "Snes9x"
        val hostCoreVersion = "1.62.3"

        val observedClientCrc = AtomicInteger(0)
        val observedClientCore = AtomicReference("")
        val observedClientVersion = AtomicReference("")
        val unsolicitedPingCount = AtomicInteger(0)
        val stopServer = AtomicBoolean(false)
        val receivedFrames = CopyOnWriteArrayList<Int>()
        val serverFailure = AtomicReference<Throwable?>(null)
        val salt = if (roomPassword.isNotEmpty()) 0x12345678 else 0

        fun encodeFixedCString(
            text: String,
            len: Int,
        ): ByteArray {
            val out = ByteArray(len)
            val bytes = text.toByteArray(Charsets.UTF_8)
            System.arraycopy(bytes, 0, out, 0, bytes.size.coerceAtMost(len - 1))
            return out
        }

        fun decodeCString(bytes: ByteArray): String {
            val zero = bytes.indexOf(0.toByte())
            return String(bytes, 0, if (zero >= 0) zero else bytes.size, Charsets.UTF_8).trim()
        }

        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val serverThread =
            Thread {
                val sock =
                    try {
                        server.accept()
                    } catch (_: Exception) {
                        return@Thread
                    }
                try {
                    sock.tcpNoDelay = true
                    sock.soTimeout = 4_000
                    val input = DataInputStream(BufferedInputStream(sock.getInputStream()))
                    val output = DataOutputStream(BufferedOutputStream(sock.getOutputStream()))

                    // 1. Read client 24-byte RANP pre-header & reply as external RetroArch v8 host
                    if (useRelay) {
                        assertEquals(0x52415453, input.readInt()) // RATS session routing header
                        val session = ByteArray(12).also { input.readFully(it) }
                        assertArrayEquals(ByteArray(12) { it.toByte() }, session)
                    }
                    val cHeader = IntArray(6) { input.readInt() }
                    assertEquals(0x52414E50, cHeader[0])
                    output.writeInt(0x52414E50) // RANP
                    output.writeInt(cHeader[1]) // matching platform magic
                    output.writeInt(1) // ZLIB
                    output.writeInt(salt) // password salt follows official NICK -> PASSWORD order
                    output.writeInt(8) // protocol v8
                    output.writeInt(externalImplMagic)
                    output.flush()

                    // 2. Read client NICK, reply host NICK
                    assertEquals(0x0020, input.readInt())
                    val cNickLen = input.readInt()
                    input.readFully(ByteArray(cNickLen))
                    output.writeInt(0x0020)
                    output.writeInt(32)
                    output.write(encodeFixedCString("RetroArchHost", 32))
                    output.flush()

                    if (roomPassword.isNotEmpty()) {
                        assertEquals("Password must follow the NICK exchange", 0x0021, input.readInt())
                        assertEquals(64, input.readInt())
                        val passwordHash = ByteArray(64).also { input.readFully(it) }
                        val expected = java.security.MessageDigest.getInstance("SHA-256")
                            .digest((String.format(java.util.Locale.US, "%08X", salt) + roomPassword).toByteArray(Charsets.UTF_8))
                            .joinToString("") { "%02x".format(it) }
                        assertEquals(expected, String(passwordHash, Charsets.US_ASCII))
                    }

                    // 3. Send host INFO, read client INFO
                    output.writeInt(0x0022)
                    output.writeInt(4 + 32 + 32)
                    output.writeInt(hostCrc)
                    output.write(encodeFixedCString(hostCoreName, 32))
                    output.write(encodeFixedCString(hostCoreVersion, 32))
                    output.flush()

                    assertEquals(0x0022, input.readInt())
                    val cInfoLen = input.readInt()
                    val cInfo = ByteArray(cInfoLen)
                    input.readFully(cInfo)
                    val cInfoDis = DataInputStream(cInfo.inputStream())
                    observedClientCrc.set(cInfoDis.readInt())
                    val coreBytes = ByteArray(32).also { cInfoDis.readFully(it) }
                    val verBytes = ByteArray(32).also { cInfoDis.readFully(it) }
                    observedClientCore.set(decodeCString(coreBytes))
                    observedClientVersion.set(decodeCString(verBytes))

                    // 4. Send CMD_SYNC (clientNum = 1)
                    val syncPayloadSize = 8 + (16 * 4) + 16 + (16 * 4) + 32
                    output.writeInt(0x0023)
                    output.writeInt(syncPayloadSize)
                    output.writeInt(10) // startFrame
                    output.writeInt(1) // clientNum = 1
                    for (i in 0 until 16) output.writeInt(if (i < 2) 1 else 0)
                    output.write(ByteArray(16))
                    for (i in 0 until 16) output.writeInt(if (i == 0) 1 else 0)
                    output.write(encodeFixedCString("ClientP2", 32))
                    output.flush()

                    // 5. Read client commands, grant CMD_PLAY with CMD_MODE, and watch for unsolicited CMD_PING_REQUEST
                    while (!stopServer.get()) {
                        val cmd =
                            try {
                                input.readInt()
                            } catch (_: Exception) {
                                break
                            }
                        val size = input.readInt()
                        val payload = ByteArray(size).also { if (size > 0) input.readFully(it) }
                        when (cmd) {
                            0x0025 -> { // CMD_PLAY -> grant port 1
                                val modeBits = (1 shl 31) or (1 shl 30) or 1
                                output.writeInt(0x0026) // CMD_MODE
                                output.writeInt(12 + 16 + 32)
                                output.writeInt(11) // modeFrame
                                output.writeInt(modeBits)
                                output.writeInt(1 shl 1) // port 1
                                output.write(ByteArray(16))
                                output.write(encodeFixedCString("ClientP2", 32))
                                output.flush()
                            }
                            0x0003 -> { // INPUT: official hosts reject any gap in frame numbers.
                                assertEquals(12, size)
                                val frame = DataInputStream(payload.inputStream()).readInt()
                                assertEquals("RetroArch would NAK a skipped frame", 11 + receivedFrames.size, frame)
                                receivedFrames += frame
                                if (advanceHost && receivedFrames.size == 4) {
                                    output.writeInt(0x0004) // NOINPUT: host is ahead of this client's send counter.
                                    output.writeInt(4)
                                    output.writeInt(frame + 40)
                                    output.flush()
                                }
                            }
                            0x1100 -> { // CMD_PING_REQUEST — must NOT be sent to external RetroArch host
                                unsolicitedPingCount.incrementAndGet()
                            }
                            0x0002 -> break // CMD_DISCONNECT
                        }
                    }
                } catch (error: Throwable) {
                    if (!stopServer.get()) serverFailure.set(error)
                } finally {
                    runCatching { sock.close() }
                }
            }.apply {
                isDaemon = true
                start()
            }

        val client =
            MultiplayerNetplaySession(
                config =
                    clientConfig(
                        port = server.localPort,
                        displayName = "ClientP2",
                        consoleId = "snes",
                        coreName = "snes9x",
                    ).copy(
                        gameCrcHex = "", // Unknown is not proof that our ROM matches the host.
                        coreVersion = "local-core-version",
                        roomPassword = roomPassword,
                        hostMethod = if (useRelay) 3 else 0,
                        mitmIp = if (useRelay) "127.0.0.1" else "",
                        mitmPort = if (useRelay) server.localPort else 0,
                        mitmSession = if (useRelay) "AAECAwQFBgcICQoL" else "",
                    ),
                onStatusNotice = {},
                onRemoteKeyEvent = { _, _, _ -> },
                onRemoteMotionEvent = { _, _, _, _ -> },
                onRequestSerializeState = { null },
                onApplyRemoteState = {},
            )

        try {
            client.start()
            assertTrue("Client did not connect and enter playing state", awaitUntil { client.isPeerConnected && client.isPlayingLocally })

            // Never disguise local identity using the host's CRC/version.
            assertEquals("Unknown local CRC must remain unknown", 0, observedClientCrc.get())
            assertEquals("Client should echo compatible host core name", hostCoreName, observedClientCore.get())
            assertEquals("Report our version rather than impersonating the host", "local-core-version", observedClientVersion.get())
            assertNotNull("External host connect RTT should populate pingMs immediately", client.hudState.value.pingMs)

            // Wait > 2.3s past PING_INTERVAL_MS (2000ms) and confirm client stays connected with zero unsolicited pings
            Thread.sleep(2_300L)
            assertTrue("Client should remain connected to external RetroArch host", client.isPeerConnected && client.isPlayingLocally)
            assertEquals("Client must NOT send unsolicited CMD_PING_REQUEST to external RetroArch host", 0, unsolicitedPingCount.get())
            assertTrue("Frames must continue reaching the strict host", receivedFrames.size >= 13)
            serverFailure.get()?.let { throw AssertionError("Strict external RetroArch host rejected client", it) }
        } finally {
            stopServer.set(true)
            client.close()
            runCatching { server.close() }
            serverThread.join(1_000L)
        }
    }

    @Test
    fun externalCompatibleHostSavestatePreservesSequentialInputFrames() {
        val expectedState = ByteArray(2048) { idx -> ((idx * 13 + 5) and 0xFF).toByte() }
        val receivedState = AtomicReference<ByteArray?>(null)
        val stateAppliedLatch = CountDownLatch(1)
        val receivedFrames = CopyOnWriteArrayList<Int>()
        val serverFailure = AtomicReference<Throwable?>(null)
        val stopServer = AtomicBoolean(false)

        fun buildNetplayContainer(raw: ByteArray): ByteArray {
            val aligned = (raw.size + 7) and 7.inv()
            val bos = ByteArrayOutputStream(24 + aligned)
            bos.write(byteArrayOf('N'.code.toByte(), 'E'.code.toByte(), 'T'.code.toByte(), 'P'.code.toByte(), 'L'.code.toByte(), 'A'.code.toByte(), 'Y'.code.toByte(), 1))
            bos.write(byteArrayOf('M'.code.toByte(), 'E'.code.toByte(), 'M'.code.toByte(), ' '.code.toByte()))
            bos.write(raw.size and 0xFF)
            bos.write((raw.size ushr 8) and 0xFF)
            bos.write((raw.size ushr 16) and 0xFF)
            bos.write((raw.size ushr 24) and 0xFF)
            bos.write(raw)
            repeat(aligned - raw.size) { bos.write(0) }
            bos.write(byteArrayOf('E'.code.toByte(), 'N'.code.toByte(), 'D'.code.toByte(), ' '.code.toByte(), 0, 0, 0, 0))
            return bos.toByteArray()
        }

        fun deflateZlib(data: ByteArray): ByteArray {
            val deflater = java.util.zip.Deflater()
            deflater.setInput(data)
            deflater.finish()
            val bos = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                if (n > 0) bos.write(buf, 0, n) else break
            }
            deflater.end()
            return bos.toByteArray()
        }

        fun encodeFixedCString(text: String, len: Int): ByteArray {
            val out = ByteArray(len)
            val bytes = text.toByteArray(Charsets.UTF_8)
            System.arraycopy(bytes, 0, out, 0, bytes.size.coerceAtMost(len - 1))
            return out
        }

        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val serverThread =
            Thread {
                val sock = try { server.accept() } catch (_: Exception) { return@Thread }
                try {
                    sock.tcpNoDelay = true
                    sock.soTimeout = 4_000
                    val input = DataInputStream(BufferedInputStream(sock.getInputStream()))
                    val output = DataOutputStream(BufferedOutputStream(sock.getOutputStream()))

                    val cHeader = IntArray(6) { input.readInt() }
                    assertEquals(0x52414E50, cHeader[0])
                    // The fake host advertises the actual client platform; this is a protocol test, not a core portability claim.
                    val hostPlatformMagic = cHeader[1]
                    output.writeInt(0x52414E50)
                    output.writeInt(hostPlatformMagic)
                    output.writeInt(1) // ZLIB
                    output.writeInt(0) // no password
                    output.writeInt(8) // protocol v8
                    output.writeInt(0x00000001) // Official RetroArch impl magic
                    output.flush()

                    // NICK
                    assertEquals(0x0020, input.readInt())
                    input.readFully(ByteArray(input.readInt()))
                    output.writeInt(0x0020)
                    output.writeInt(32)
                    output.write(encodeFixedCString("CompatibleHost", 32))
                    output.flush()

                    // INFO
                    output.writeInt(0x0022)
                    output.writeInt(4 + 32 + 32)
                    output.writeInt(0xDEADBEEF.toInt())
                    output.write(encodeFixedCString("Snes9x", 32))
                    output.write(encodeFixedCString("1.63", 32))
                    output.flush()
                    assertEquals(0x0022, input.readInt())
                    input.readFully(ByteArray(input.readInt()))

                    // SYNC + protocol v6+ settings
                    val syncPayloadSize = 8 + (16 * 4) + 16 + (16 * 4) + 32
                    output.writeInt(0x0023)
                    output.writeInt(syncPayloadSize)
                    output.writeInt(100)
                    output.writeInt(1)
                    for (i in 0 until 16) output.writeInt(if (i < 2) 1 else 0)
                    output.write(ByteArray(16))
                    for (i in 0 until 16) output.writeInt(if (i == 0) 1 else 0)
                    output.write(encodeFixedCString("ClientP2", 32))
                    output.writeInt(0x2000) // CMD_SETTING_ALLOW_PAUSING
                    output.writeInt(4)
                    output.writeInt(1)
                    output.writeInt(0x2001) // CMD_SETTING_INPUT_LATENCY_FRAMES
                    output.writeInt(8)
                    output.writeInt(1)
                    output.writeInt(3)
                    output.flush()

                    var sentSavestate = false
                    while (!stopServer.get()) {
                        val cmd = try { input.readInt() } catch (_: Exception) { break }
                        val size = input.readInt()
                        val payload = ByteArray(size).also { if (size > 0) input.readFully(it) }
                        when (cmd) {
                            0x0025 -> { // CMD_PLAY -> grant port 1 at frame 100
                                val modeBits = (1 shl 31) or (1 shl 30) or 1
                                output.writeInt(0x0026)
                                output.writeInt(12 + 16 + 32)
                                output.writeInt(100)
                                output.writeInt(modeBits)
                                output.writeInt(1 shl 1)
                                output.write(ByteArray(16))
                                output.write(encodeFixedCString("ClientP2", 32))
                                output.flush()
                            }
                            0x0003 -> { // CMD_INPUT: strictly consecutive starting at 100
                                val frame = DataInputStream(payload.inputStream()).readInt()
                                assertEquals("Savestate frame must NOT cause a gap in client CMD_INPUT", 100 + receivedFrames.size, frame)
                                receivedFrames += frame
                                if (!sentSavestate && receivedFrames.size == 2) {
                                    sentSavestate = true
                                    val container = buildNetplayContainer(expectedState)
                                    val compressed = deflateZlib(container)
                                    output.writeInt(0x0042) // CMD_LOAD_SAVESTATE at frame 120 (ahead of client!)
                                    output.writeInt(8 + compressed.size)
                                    output.writeInt(120)
                                    output.writeInt(container.size)
                                    output.write(compressed)
                                    output.flush()
                                }
                            }
                            0x0002 -> break
                        }
                    }
                } catch (t: Throwable) {
                    if (!stopServer.get()) serverFailure.set(t)
                } finally {
                    runCatching { sock.close() }
                }
            }.apply {
                isDaemon = true
                start()
            }

        val client =
            MultiplayerNetplaySession(
                config = clientConfig(port = server.localPort, consoleId = "snes", coreName = "Snes9x"),
                onStatusNotice = {},
                onRemoteKeyEvent = { _, _, _ -> },
                onRemoteMotionEvent = { _, _, _, _ -> },
                onRequestSerializeState = { null },
                onApplyRemoteState = { bytes ->
                    receivedState.set(bytes)
                    stateAppliedLatch.countDown()
                },
            )

        try {
            client.start()
            assertTrue("Client should connect to compatible RetroArch host", awaitUntil { client.isPeerConnected && client.isPlayingLocally })
            repeat(12) {
                client.onEmulatorFrameRendered()
                Thread.sleep(20L)
            }
            assertTrue("Compatible-platform savestate must be applied", stateAppliedLatch.await(4, TimeUnit.SECONDS))
            assertArrayEquals(expectedState, receivedState.get())
            assertTrue("Client must stay connected after compatible savestate", client.isPeerConnected && client.isPlayingLocally)
            assertTrue("Client must continue sending sequential INPUT frames after savestate", awaitUntil { receivedFrames.size >= 8 })
            serverFailure.get()?.let { throw AssertionError("Strict compatible RetroArch host rejected client", it) }
        } finally {
            stopServer.set(true)
            client.close()
            runCatching { server.close() }
            serverThread.join(1_000L)
        }
    }

    @Test
    fun externalHostRejectsSavestateWhenPlatformSizesMismatch() {
        val applied = AtomicBoolean(false)
        val notices = CopyOnWriteArrayList<String>()
        val stopServer = AtomicBoolean(false)

        fun encodeFixedCString(text: String, len: Int): ByteArray {
            val out = ByteArray(len)
            val bytes = text.toByteArray(Charsets.UTF_8)
            System.arraycopy(bytes, 0, out, 0, bytes.size.coerceAtMost(len - 1))
            return out
        }

        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val serverThread =
            Thread {
                val sock = try { server.accept() } catch (_: Exception) { return@Thread }
                try {
                    sock.tcpNoDelay = true
                    sock.soTimeout = 4_000
                    val input = DataInputStream(BufferedInputStream(sock.getInputStream()))
                    val output = DataOutputStream(BufferedOutputStream(sock.getOutputStream()))

                    val clientHeader = IntArray(6) { input.readInt() }
                    // Preserve byte order but change sizeof(long): same endian is not enough.
                    val localLongSize = clientHeader[1] and 0x7FFF
                    val otherLongSize = if (localLongSize == 8) 4 else 8
                    val incompatiblePlatformMagic = (clientHeader[1] and 0x7FFF.inv()) or otherLongSize
                    output.writeInt(0x52414E50)
                    output.writeInt(incompatiblePlatformMagic)
                    output.writeInt(0) // uncompressed
                    output.writeInt(0)
                    output.writeInt(8)
                    output.writeInt(0x00000001)
                    output.flush()

                    input.readInt(); input.readFully(ByteArray(input.readInt()))
                    output.writeInt(0x0020); output.writeInt(32); output.write(encodeFixedCString("IncompatibleHost", 32)); output.flush()

                    output.writeInt(0x0022); output.writeInt(68); output.writeInt(0xDEADBEEF.toInt())
                    output.write(encodeFixedCString("Snes9x", 32)); output.write(encodeFixedCString("1.63", 32)); output.flush()
                    input.readInt(); input.readFully(ByteArray(input.readInt()))

                    val syncPayloadSize = 8 + (16 * 4) + 16 + (16 * 4) + 32
                    output.writeInt(0x0023); output.writeInt(syncPayloadSize)
                    output.writeInt(1); output.writeInt(1)
                    for (i in 0 until 16) output.writeInt(if (i < 2) 1 else 0)
                    output.write(ByteArray(16))
                    for (i in 0 until 16) output.writeInt(if (i == 0) 1 else 0)
                    output.write(encodeFixedCString("ClientP2", 32))
                    // Immediately send uncompressed savestate from incompatible-platform host
                    output.writeInt(0x0042)
                    output.writeInt(8 + 16)
                    output.writeInt(1)
                    output.writeInt(16)
                    output.write(ByteArray(16) { 0x55 })
                    output.flush()
                    Thread.sleep(500L)
                } catch (_: Throwable) {
                } finally {
                    runCatching { sock.close() }
                }
            }.apply {
                isDaemon = true
                start()
            }

        val client =
            MultiplayerNetplaySession(
                config = clientConfig(port = server.localPort, consoleId = "snes", coreName = "Snes9x"),
                onStatusNotice = { notices += it },
                onRemoteKeyEvent = { _, _, _ -> },
                onRemoteMotionEvent = { _, _, _, _ -> },
                onRequestSerializeState = { null },
                onApplyRemoteState = { applied.set(true) },
            )

        try {
            client.start()
            assertTrue("Incompatible-platform savestate must trigger disconnect", awaitUntil { notices.any { it.contains("incompatível") } })
            assertTrue("Client must disconnect after platform size mismatch", awaitUntil { !client.isPeerConnected })
            assertFalse("Incompatible-platform savestate must never be applied", applied.get())
        } finally {
            stopServer.set(true)
            client.close()
            runCatching { server.close() }
            serverThread.join(1_000L)
        }
    }

    @Test
    fun retroArchPlayerChat0x1000RelaysMessagesBetweenHostAndClient() {
        val hostNotices = CopyOnWriteArrayList<String>()
        val clientNotices = CopyOnWriteArrayList<String>()
        val host =
            MultiplayerNetplaySession(
                config = hostConfig(supportsSavestateSync = false),
                onStatusNotice = { hostNotices += it },
                onRemoteKeyEvent = { _, _, _ -> },
                onRemoteMotionEvent = { _, _, _, _ -> },
                onRequestSerializeState = { null },
                onApplyRemoteState = {},
            )
        var client: MultiplayerNetplaySession? = null
        try {
            host.start()
            assertTrue("Host failed to bind port", awaitUntil { host.boundPort > 0 })
            client =
                MultiplayerNetplaySession(
                    config = clientConfig(port = host.boundPort, displayName = "ClientP2"),
                    onStatusNotice = { clientNotices += it },
                    onRemoteKeyEvent = { _, _, _ -> },
                    onRemoteMotionEvent = { _, _, _, _ -> },
                    onRequestSerializeState = { null },
                    onApplyRemoteState = {},
                )
            client.start()
            assertTrue("Client did not connect", awaitUntil { client.isPeerConnected && client.isPlayingLocally })

            host.sendChatMessage("Bem-vindo!")
            assertTrue(
                "Client must receive host CMD_PLAYER_CHAT",
                awaitUntil { client.chatMessages.value.any { it.sender == "HostP1" && it.text == "Bem-vindo!" } },
            )
            assertTrue("Client notice must surface incoming chat", awaitUntil { clientNotices.any { "Bem-vindo!" in it } })

            client.sendChatMessage("Bora jogar!")
            assertTrue(
                "Host must receive client CMD_PLAYER_CHAT",
                awaitUntil { host.chatMessages.value.any { it.sender == "ClientP2" && it.text == "Bora jogar!" } },
            )
            assertTrue("Host notice must surface incoming chat", awaitUntil { hostNotices.any { "Bora jogar!" in it } })
        } finally {
            client?.close()
            host.close()
        }
    }
}
