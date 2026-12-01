package com.swordfish.lemuroid.app.shared.hub

import android.view.KeyEvent
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class KailleraProtocolTest {
    private fun awaitUntil(
        timeoutMs: Long = 5_000L,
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
    fun kailleraWireEncodeDecodeRoundtripWithFiveMessageSlidingWindow() {
        val messages =
            listOf(
                KailleraMsg(seq = 10, id = 0x03, body = byteArrayOf(1, 2, 3)),
                KailleraMsg(seq = 11, id = 0x06, body = byteArrayOf(0, 1, 2, 3, 4)),
                KailleraMsg(seq = 12, id = 0x0A, body = "StreetFighter\u0000".toByteArray(Charsets.ISO_8859_1)),
                KailleraMsg(seq = 13, id = 0x12, body = byteArrayOf(0, 2, 0, 0x10, 0x01)),
                KailleraMsg(seq = 14, id = 0x13, body = byteArrayOf(0, 42)),
            )
        val encoded = KailleraWire.encodeBundle(messages)
        val decoded = KailleraWire.decodeBundle(encoded, encoded.size)

        assertEquals(5, decoded.size)
        for (i in messages.indices) {
            assertEquals(messages[i].seq, decoded[i].seq)
            assertEquals(messages[i].id, decoded[i].id)
            assertArrayEquals(messages[i].body, decoded[i].body)
        }
    }

    @Test
    fun kailleraDataCacheUsesFifoLogicalIndicesAfter256Entries() {
        val cache = KailleraDataCache(256)
        assertEquals(256, cache.capacity)
        assertEquals(-1, cache.indexOf(byteArrayOf(0x01, 0x02)))
        assertNull(cache.get(0))

        // Fill all 256 slots
        for (i in 0 until 256) {
            val payload = byteArrayOf((i and 0xFF).toByte(), ((i xor 0x5A) and 0xFF).toByte())
            val idx = cache.put(payload)
            assertEquals(i, idx)
            assertEquals(i, cache.indexOf(payload))
            assertArrayEquals(payload, cache.get(i))
        }

        // Slot 0 before wraparound
        val originalSlot0 = byteArrayOf(0x00, 0x5A)
        assertEquals(0, cache.indexOf(originalSlot0))

        // 257th insert evicts oldest and shifts all logical indices, as EmuLinker does.
        val wrappedPayload = byteArrayOf(0x7F, 0x7E)
        val wrappedIdx = cache.put(wrappedPayload)
        assertEquals(255, wrappedIdx)
        assertEquals(255, cache.indexOf(wrappedPayload))
        assertArrayEquals(wrappedPayload, cache.get(255))
        assertEquals(-1, cache.indexOf(originalSlot0))

        // Previous slot 1 becomes logical slot 0.
        val slot1Payload = byteArrayOf(0x01, (1 xor 0x5A).toByte())
        assertEquals(0, cache.indexOf(slot1Payload))
        assertArrayEquals(slot1Payload, cache.get(0))

        // Out-of-range get returns null
        assertNull(cache.get(-1))
        assertNull(cache.get(256))
    }

    @Test
    fun receiveWindowRecoversNewestFirstBundlesAndLateMissingPayloadBeforeCacheReference() {
        val window = KailleraReceiveWindow()
        val data = KailleraMsg(0, 0x12, byteArrayOf(0, 2, 0, 1, 2))
        val cached = KailleraMsg(1, 0x13, byteArrayOf(0, 0))
        assertTrue(window.accept(listOf(cached)).isEmpty())
        assertEquals(listOf(0, 1), window.accept(listOf(cached, data)).map { it.seq })
        assertTrue(window.accept(listOf(cached, data)).isEmpty())
        assertEquals(listOf(2, 3), window.accept(listOf(KailleraMsg(3, 9, byteArrayOf(0)), KailleraMsg(2, 9, byteArrayOf(0)))).map { it.seq })
    }

    @Test
    fun receiveWindowAcceptsNewMessagesAfterSequenceWrapWithoutReplayingOldOnes() {
        val window = KailleraReceiveWindow()
        for (sequence in 0..0xFFFF) {
            assertEquals(sequence, window.accept(listOf(KailleraMsg(sequence, 9, byteArrayOf(0)))).single().seq)
        }
        assertEquals(0, window.accept(listOf(KailleraMsg(0, 9, byteArrayOf(0)), KailleraMsg(0xFFFF, 9, byteArrayOf(0)))).single().seq)
        assertTrue(window.accept(listOf(KailleraMsg(0xFFFF, 9, byteArrayOf(0)))).isEmpty())
    }

    @Test
    fun dataCacheReturnsLatestDuplicateAndProtectsStoredBytes() {
        val cache = KailleraDataCache(3)
        val first = byteArrayOf(1)
        cache.put(first)
        first[0] = 9
        cache.put(byteArrayOf(2))
        cache.put(byteArrayOf(1))
        assertEquals(2, cache.indexOf(byteArrayOf(1)))
        cache.get(0)!![0] = 8
        assertArrayEquals(byteArrayOf(1), cache.get(0))
        cache.put(byteArrayOf(3))
        assertEquals(1, cache.indexOf(byteArrayOf(1)))
        assertArrayEquals(byteArrayOf(2), cache.get(0))
        cache.clear()
        assertNull(cache.get(0))
        assertEquals(0, cache.put(byteArrayOf(4)))
    }

    @Test
    fun wireIgnoresTruncatedOrOversizedDatagramBounds() {
        assertTrue(KailleraWire.decodeBundle(byteArrayOf(1), 99).isEmpty())
        assertTrue(KailleraWire.decodeBundle(byteArrayOf(1, 0, 0, 4, 0, 0x12), 6).isEmpty())
    }

    @Test
    fun remotePulseBetweenFramesIsHeldUntilTheEmulatorSamplesIt() {
        val events = mutableListOf<Triple<Int, Int, Int>>()
        val session = KailleraNetplaySession(
            config = MultiplayerSessionConfig(
                isHost = true,
                protocol = MultiplayerProtocol.KAILLERA,
                hostIp = "127.0.0.1",
                port = 27888,
                hostDisplayName = "HostPlayer",
                gameTitle = "Street Fighter II",
            ),
            onStatusNotice = {},
            onRemoteKeyEvent = { action, keyCode, port -> events += Triple(action, keyCode, port) },
        )
        try {
            val down = Triple(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A, 1)
            val up = Triple(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_A, 1)
            session.applyGameDataPayload(byteArrayOf(0, 0, 0, 1))
            session.applyGameDataPayload(byteArrayOf(0, 0, 0, 0))
            assertEquals("A short network pulse must reach an emulator frame", listOf(down), events)

            session.onEmulatorFrameRendered()
            assertEquals("The sampled pulse must release at the frame boundary", listOf(down, up), events)

            session.onEmulatorFrameRendered()
            assertEquals("Later frames must not duplicate the release", listOf(down, up), events)
        } finally {
            session.close()
        }
    }

    @Test
    fun silentLoopbackHandshakeTimesOutAndNeverReportsActiveSession() {
        DatagramSocket(0, InetAddress.getByName("127.0.0.1")).use { silentServer ->
            val statuses = CopyOnWriteArrayList<String>()
            val session = KailleraNetplaySession(
                config = MultiplayerSessionConfig(
                    isHost = false,
                    protocol = MultiplayerProtocol.KAILLERA,
                    hostIp = "127.0.0.1",
                    port = silentServer.localPort,
                    hostDisplayName = "Client",
                ),
                onStatusNotice = { statuses += it },
                onRemoteKeyEvent = { _, _, _ -> },
            )
            try {
                session.start()
                assertTrue(awaitUntil { statuses.any { "Handshake Kaillera sem resposta" in it } })
                assertFalse(session.isConnecting)
                assertFalse(session.isPeerConnected)
                assertFalse(session.isPlayingLocally)
            } finally {
                session.close()
            }
        }
    }

    @Test
    fun loopbackRetriesLostHelloAndLoginWithoutAllocatingNewSequencesThenClosesRejectedSession() {
        val server = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
        server.soTimeout = 200
        val stopped = AtomicBoolean(false)
        val helloCount = AtomicInteger(0)
        val loginSequences = CopyOnWriteArrayList<Int>()
        val statuses = CopyOnWriteArrayList<String>()
        val events = CopyOnWriteArrayList<Triple<Int, Int, Int>>()
        val worker = Thread {
            val buffer = ByteArray(4096)
            while (!stopped.get()) {
                try {
                    val packet = DatagramPacket(buffer, buffer.size)
                    server.receive(packet)
                    val text = String(packet.data, 0, packet.length, Charsets.ISO_8859_1)
                    if (text.startsWith("HELLO0.83")) {
                        if (helloCount.incrementAndGet() == 1) continue // deliberately lost response
                        val reply = "HELLOD00D${server.localPort}\u0000".toByteArray(Charsets.ISO_8859_1)
                        server.send(DatagramPacket(reply, reply.size, packet.address, packet.port))
                        continue
                    }
                    for (message in KailleraWire.decodeBundle(packet.data, packet.length)) {
                        if (message.id == 0x03) {
                            loginSequences += message.seq
                            if (loginSequences.size == 1) continue // deliberately lost first login
                            val body = "Client\u0000".toByteArray(Charsets.ISO_8859_1) +
                                byteArrayOf(0, 0) + "Servidor de teste recusou login\u0000".toByteArray(Charsets.ISO_8859_1)
                            val reply = KailleraWire.encodeBundle(listOf(KailleraMsg(0, 0x16, body)))
                            server.send(DatagramPacket(reply, reply.size, packet.address, packet.port))
                        }
                    }
                } catch (_: SocketTimeoutException) {
                    continue
                } catch (_: Exception) {
                    break
                }
            }
        }.apply { isDaemon = true; start() }
        val session = KailleraNetplaySession(
            config = MultiplayerSessionConfig(
                isHost = false,
                protocol = MultiplayerProtocol.KAILLERA,
                hostIp = "127.0.0.1",
                port = server.localPort,
                hostDisplayName = "Client",
                gameTitle = "Test",
            ),
            onStatusNotice = { statuses += it },
            onRemoteKeyEvent = { action, keyCode, port -> events += Triple(action, keyCode, port) },
        )
        try {
            // Simulate a held remote key to ensure a transport failure releases frontend input.
            session.applyGameDataPayload(byteArrayOf(1, 0, 0, 0))
            session.start()
            session.start() // must not allocate a second concurrent connection
            assertTrue("Lost UDP packets should be retried and the rejection surfaced", awaitUntil {
                statuses.any { "Servidor de teste recusou login" in it }
            })
            assertEquals(2, helloCount.get())
            assertTrue(loginSequences.size >= 2)
            assertTrue("Login retry must reuse the same sequence", loginSequences.all { it == 0 })
            assertFalse(session.isConnecting)
            assertFalse(session.isPeerConnected)
            assertFalse(session.isPlayingLocally)
            assertTrue(events.any { it.first == KeyEvent.ACTION_UP && it.second == KeyEvent.KEYCODE_BUTTON_B && it.third == 0 })
        } finally {
            session.close()
            stopped.set(true)
            server.close()
            worker.join(1_000)
        }
    }

    @Test
    fun kailleraUdpLoopbackHandshakeSelfJoinIgnoredStartGameCacheAndDropReleasesKeys() {
        val helloSock = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
        val gameSock = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
        helloSock.soTimeout = 300
        gameSock.soTimeout = 300

        val stopServer = AtomicBoolean(false)
        val startGameRequestsFromHost = AtomicInteger(0)
        val clientReadyReceived = AtomicBoolean(false)
        val serverSeq = AtomicInteger(0)
        val remoteKeyEvents = CopyOnWriteArrayList<Triple<Int, Int, Int>>()

        fun sendFromServer(
            addr: InetAddress,
            port: Int,
            msgId: Int,
            body: ByteArray,
        ) {
            val bundle = KailleraWire.encodeBundle(listOf(KailleraMsg(serverSeq.getAndIncrement(), msgId, body)))
            gameSock.send(DatagramPacket(bundle, bundle.size, addr, port))
        }

        fun buildPlayerJoinedBody(username: String): ByteArray =
            ByteArrayOutputStream().apply {
                write(0)
                write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(1).array())
                write("$username\u0000".toByteArray(Charsets.ISO_8859_1))
            }.toByteArray()

        val helloThread =
            Thread {
                val buf = ByteArray(1024)
                while (!stopServer.get()) {
                    val pkt = DatagramPacket(buf, buf.size)
                    try {
                        helloSock.receive(pkt)
                        val text = String(pkt.data, 0, pkt.length, Charsets.ISO_8859_1)
                        if (text.startsWith("HELLO0.83")) {
                            val reply = "HELLOD00D${gameSock.localPort}\u0000".toByteArray(Charsets.ISO_8859_1)
                            helloSock.send(DatagramPacket(reply, reply.size, pkt.address, pkt.port))
                        }
                    } catch (_: SocketTimeoutException) {
                        continue
                    } catch (_: Exception) {
                        break
                    }
                }
            }.apply {
                isDaemon = true
                start()
            }

        val clientAddr = AtomicReference<InetAddress?>(null)
        val clientPort = AtomicInteger(0)
        val createdGameReceived = AtomicBoolean(false)
        val seenClientSeqs = HashSet<Int>()

        val gameThread =
            Thread {
                val buf = ByteArray(4096)
                while (!stopServer.get()) {
                    val pkt = DatagramPacket(buf, buf.size)
                    try {
                        gameSock.receive(pkt)
                        clientAddr.set(pkt.address)
                        clientPort.set(pkt.port)
                        val msgs = KailleraWire.decodeBundle(pkt.data, pkt.length)
                        for (m in msgs) {
                            if (!seenClientSeqs.add(m.seq)) continue
                            when (m.id) {
                                0x03 -> {
                                    // USER_INFORMATION -> reply 0x05 SERVER_ACK
                                    val ackBody =
                                        ByteBuffer.allocate(17).order(ByteOrder.LITTLE_ENDIAN)
                                            .put(0.toByte()).putInt(0).putInt(1).putInt(2).putInt(3).array()
                                    sendFromServer(pkt.address, pkt.port, 0x05, ackBody)
                                }
                                0x06 -> {
                                    // CLIENT_ACK -> reply 0x04 SERVER_STATUS (0 users, 0 games)
                                    val statusBody =
                                        ByteBuffer.allocate(9).order(ByteOrder.LITTLE_ENDIAN)
                                            .put(0.toByte()).putInt(0).putInt(0).array()
                                    sendFromServer(pkt.address, pkt.port, 0x04, statusBody)
                                }
                                0x0A -> {
                                    // CREATE_GAME received from Host
                                    createdGameReceived.set(true)
                                }
                                0x11 -> {
                                    // Host requested START_GAME -> record & echo START_GAME (playerNum=1, totalPlayers=2)
                                    startGameRequestsFromHost.incrementAndGet()
                                    val startBody = byteArrayOf(0, 2, 0, 1, 2)
                                    sendFromServer(pkt.address, pkt.port, 0x11, startBody)
                                }
                                0x15 -> {
                                    // READY_TO_PLAY
                                    clientReadyReceived.set(true)
                                }
                            }
                        }
                    } catch (_: SocketTimeoutException) {
                        continue
                    } catch (_: Exception) {
                        break
                    }
                }
            }.apply {
                isDaemon = true
                start()
            }

        val session =
            KailleraNetplaySession(
                config =
                    MultiplayerSessionConfig(
                        isHost = true,
                        protocol = MultiplayerProtocol.KAILLERA,
                        hostIp = "127.0.0.1",
                        port = helloSock.localPort,
                        hostDisplayName = "HostPlayer",
                        gameTitle = "Street Fighter II",
                    ),
                onStatusNotice = {},
                onRemoteKeyEvent = { action, keyCode, port ->
                    remoteKeyEvents += Triple(action, keyCode, port)
                },
            )

        try {
            session.start()
            assertTrue("Host did not complete Kaillera login and CREATE_GAME", awaitUntil { createdGameReceived.get() })
            val addr = clientAddr.get()
            val cPort = clientPort.get()
            assertNotNull(addr)
            assertTrue(cPort > 0)

            // 1. Send 0x0C self-join echo -> MUST be ignored (no 0x11 START_GAME, connectedPlayers stays 1)
            sendFromServer(addr!!, cPort, 0x0C, buildPlayerJoinedBody("HostPlayer"))
            Thread.sleep(150L)
            assertEquals("Self-join echo must not trigger START_GAME", 0, startGameRequestsFromHost.get())
            assertEquals(1, session.hudState.value.connectedPlayers)
            assertFalse(session.isPeerConnected)

            // 2. Send 0x0C for 2nd distinct player -> Host triggers 0x11 START_GAME -> server confirms -> READY_TO_PLAY
            sendFromServer(addr, cPort, 0x0C, buildPlayerJoinedBody("Player2"))
            assertTrue("Host should send 0x11 START_GAME on 2nd player join", awaitUntil { startGameRequestsFromHost.get() == 1 })
            assertTrue("Session should enter connected state after START_GAME", awaitUntil { session.isPeerConnected && clientReadyReceived.get() })
            assertEquals(0, session.localPortIndex)
            assertEquals(2, session.hudState.value.connectedPlayers)

            // 3. Send 0x12 GAME_DATA (slot 0 in incomingCache): P0=0, P1=BUTTON_A (bit 8 -> 0x0100)
            val dataSlot0 = byteArrayOf(0, 4, 0, 0x00, 0x00, 0x00, 0x01)
            sendFromServer(addr, cPort, 0x12, dataSlot0)
            assertTrue(
                "0x12 GAME_DATA should press BUTTON_A on port 1",
                awaitUntil {
                    remoteKeyEvents.any { it.first == KeyEvent.ACTION_DOWN && it.second == KeyEvent.KEYCODE_BUTTON_A && it.third == 1 }
                },
            )
            // The emulator must sample the press before network releases may clear
            // its pulse latch. A UDP-only test otherwise leaves A latched forever.
            session.onEmulatorFrameRendered()

            // 4. Send 0x12 GAME_DATA (slot 1 in incomingCache): P0=0, P1=BUTTON_B (bit 0 -> 0x0001)
            val dataSlot1 = byteArrayOf(0, 4, 0, 0x00, 0x00, 0x01, 0x00)
            sendFromServer(addr, cPort, 0x12, dataSlot1)
            assertTrue(
                "Second 0x12 should release BUTTON_A and press BUTTON_B on port 1",
                awaitUntil {
                    remoteKeyEvents.any { it.first == KeyEvent.ACTION_UP && it.second == KeyEvent.KEYCODE_BUTTON_A && it.third == 1 } &&
                        remoteKeyEvents.any { it.first == KeyEvent.ACTION_DOWN && it.second == KeyEvent.KEYCODE_BUTTON_B && it.third == 1 }
                },
            )
            session.onEmulatorFrameRendered()

            // 5. Send 0x13 GAME_CACHE_DATA pointing to cache index 0 -> replays BUTTON_A down, BUTTON_B up!
            remoteKeyEvents.clear()
            sendFromServer(addr, cPort, 0x13, byteArrayOf(0, 0))
            assertTrue(
                "0x13 GAME_CACHE_DATA(0) should replay BUTTON_A down and BUTTON_B up",
                awaitUntil {
                    remoteKeyEvents.any { it.first == KeyEvent.ACTION_DOWN && it.second == KeyEvent.KEYCODE_BUTTON_A && it.third == 1 } &&
                        remoteKeyEvents.any { it.first == KeyEvent.ACTION_UP && it.second == KeyEvent.KEYCODE_BUTTON_B && it.third == 1 }
                },
            )
            session.onEmulatorFrameRendered()

            // 6. Send 0x14 PLAYER_DROPPED -> releases held BUTTON_A on port 1
            remoteKeyEvents.clear()
            val dropBody = byteArrayOf(0) + "Player2\u0000".toByteArray(Charsets.ISO_8859_1)
            sendFromServer(addr, cPort, 0x14, dropBody)
            assertTrue(
                "0x14 PLAYER_DROPPED should release held BUTTON_A on port 1",
                awaitUntil {
                    remoteKeyEvents.any { it.first == KeyEvent.ACTION_UP && it.second == KeyEvent.KEYCODE_BUTTON_A && it.third == 1 }
                },
            )
            assertTrue("isPeerConnected should become false after last peer drops", awaitUntil { !session.isPeerConnected })

            // 7. Re-press a remote key via 0x13(1) and verify close() releases held remote keys
            remoteKeyEvents.clear()
            sendFromServer(addr, cPort, 0x13, byteArrayOf(0, 1))
            assertTrue(
                "0x13(1) should press BUTTON_B on port 1",
                awaitUntil {
                    remoteKeyEvents.any { it.first == KeyEvent.ACTION_DOWN && it.second == KeyEvent.KEYCODE_BUTTON_B && it.third == 1 }
                },
            )
            remoteKeyEvents.clear()
            session.close()
            assertTrue(
                "close() must release held remote keys",
                remoteKeyEvents.any { it.first == KeyEvent.ACTION_UP && it.second == KeyEvent.KEYCODE_BUTTON_B && it.third == 1 },
            )
        } finally {
            session.close()
            stopServer.set(true)
            runCatching { helloSock.close() }
            runCatching { gameSock.close() }
            helloThread.join(1_000L)
            gameThread.join(1_000L)
        }
    }
}
