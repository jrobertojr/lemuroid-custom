package com.swordfish.lemuroid.app.shared.hub

import com.swordfish.lemuroid.lib.library.db.entity.Game
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket

class MultiplayerRoomSelectionTest {
    private fun room() = MultiplayerRoom(
        id = "selection", hostName = "Host", gameName = "Shared Game", romVersionName = "Shared Game.sfc",
        gameCrc = "1234ABCD", coreName = "Snes9x", consoleId = "snes", country = "BR",
        ip = "127.0.0.1", port = 55435, hasPassword = false,
    )

    private fun game(id: Int = 1, system: String = "snes", filename: String = "Shared Game.sfc") = Game(
        id = id, fileName = filename, fileUri = "file:///roms/$id/$filename", title = "Shared Game",
        systemId = system, developer = null, coverFrontUrl = null, lastIndexedAt = 0L,
    )

    @Test fun directEndpointIgnoresUnusedRelayMetadataAndValidatesBothPortBounds() {
        val direct = room().copy(mitmIp = "unused.relay.invalid", mitmPort = 55435)
        assertEquals(MultiplayerRoomConnectionTarget("127.0.0.1", 55435, false), MultiplayerRomSyncManager.connectionTargetForRoom(direct))
        assertNull(MultiplayerRomSyncManager.connectionTargetForRoom(direct.copy(port = 0)))
        assertNull(MultiplayerRomSyncManager.connectionTargetForRoom(direct.copy(port = 65536)))
        assertNull(MultiplayerRomSyncManager.connectionTargetForRoom(direct.copy(connectable = false)))
    }

    @Test fun relayRequiresSessionAndAdvertisedDestinationAndNeverGuessesRegionalRelay() {
        val relay = room().copy(hostMethod = 3, connectable = false, mitmIp = "relay.example", mitmPort = 55436, mitmSession = "session")
        assertEquals(MultiplayerRoomConnectionTarget("relay.example", 55436, true), MultiplayerRomSyncManager.connectionTargetForRoom(relay))
        assertNull(MultiplayerRomSyncManager.connectionTargetForRoom(relay.copy(mitmIp = "")))
        assertNull(MultiplayerRomSyncManager.connectionTargetForRoom(relay.copy(mitmSession = "")))
        assertNull(MultiplayerRomSyncManager.connectionTargetForRoom(relay.copy(mitmPort = -1)))
        assertNull(MultiplayerRomSyncManager.connectionTargetForRoom(relay.copy(mitmPort = 65536)))
    }

    @Test fun roomPingUsesSelectedDirectEndpointInsteadOfUnusableRelayMetadata() = runBlocking {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val direct = room().copy(port = server.localPort, mitmIp = "127.0.0.1", mitmPort = 1)
            assertNotNull(MultiplayerRomSyncManager.measureRoomPings(listOf(direct), 250)[direct.id])
        }
    }

    @Test fun knownCrcMismatchCannotFallBackToAnIdenticalTitle() {
        val candidate = game()
        assertNull(MultiplayerRomSyncManager.findMatchingLocalGameWithConfidence(listOf(candidate), room(), mapOf(candidate.fileUri to "FFFFFFFF")))
        assertNotNull(MultiplayerRomSyncManager.findMatchingLocalGameWithConfidence(listOf(candidate), room()))
    }

    @Test fun exactCrcBeatsNamesAndUnknownCrcIsNotProofOfEquality() {
        val named = game()
        val exact = game(id = 2, filename = "Other dump.sfc")
        val match = MultiplayerRomSyncManager.findMatchingLocalGameWithConfidence(listOf(named, exact), room(), mapOf(named.fileUri to "FFFFFFFF", exact.fileUri to "1234abcd"))
        assertEquals(2, match?.game?.id)
        assertEquals(LocalMatchConfidence.EXACT_CRC, match?.confidence)
        val unknown = MultiplayerRomSyncManager.findMatchingLocalGameWithConfidence(listOf(named), room().copy(gameCrc = "00000000"), mapOf(named.fileUri to "00000000"))
        assertEquals(LocalMatchConfidence.NAME_REGION, unknown?.confidence)
    }

    @Test fun publicMultiSystemCoreCanMatchMasterSystemWithoutPretendingItIsMegaDrive() {
        val sms = game(system = "sms", filename = "Shared Game.sms")
        val genesisRoom = room().copy(consoleId = "md", coreName = "Genesis Plus GX", romVersionName = "Shared Game.sms")
        assertEquals(sms.id, MultiplayerRomSyncManager.findMatchingLocalGame(listOf(sms), genesisRoom)?.id)
        assertTrue(genesisRoom.id in MultiplayerRomSyncManager.matchingRoomIds(listOf(sms), listOf(genesisRoom)))
    }

    @Test fun arcadeAlternativesRemainAvailableWhenSystemConfigExplicitlySupportsTheCore() {
        val fbneoGame = game(system = "fbneo", filename = "shared.zip")
        val mameGame = game(id = 2, system = "mame2003plus", filename = "shared.zip")
        val arcadeRoom = room().copy(consoleId = "mame", coreName = "MAME 2003-Plus", romVersionName = "shared.zip")
        assertTrue(MultiplayerRomSyncManager.supportsRoomCoreForGame(arcadeRoom, fbneoGame))
        assertTrue(MultiplayerRomSyncManager.supportsRoomCoreForGame(arcadeRoom, mameGame))
        assertFalse(MultiplayerRomSyncManager.supportsRoomCoreForGame(room(), fbneoGame))
        assertNull(MultiplayerRomSyncManager.findMatchingLocalGame(listOf(fbneoGame, mameGame), room()))
    }

    @Test fun arm64OnlyCoreCannotBeSelectedInArm32ProcessEvenOnAnArm64Device() {
        val citraRoom = room().copy(coreName = "Citra", consoleId = "3ds")
        val citraGame = game(system = "3ds", filename = "Shared Game.3ds")
        assertFalse(MultiplayerRomSyncManager.hasSupportedRoomCore(citraRoom, setOf("armeabi-v7a")))
        assertFalse(MultiplayerRomSyncManager.supportsRoomCoreForGame(citraRoom, citraGame, setOf("armeabi-v7a")))
        assertTrue(MultiplayerRomSyncManager.hasSupportedRoomCore(citraRoom, setOf("arm64-v8a")))
        assertTrue(MultiplayerRomSyncManager.supportsRoomCoreForGame(citraRoom, citraGame, setOf("arm64-v8a")))
    }

    @Test fun unrestrictedCoreRemainsAvailableInBothProcessArchitectures() {
        assertTrue(MultiplayerRomSyncManager.supportsRoomCoreForGame(room(), game(), setOf("armeabi-v7a")))
        assertTrue(MultiplayerRomSyncManager.supportsRoomCoreForGame(room(), game(), setOf("arm64-v8a")))
        assertEquals("Snes9x", room().coreName)
    }

    @Test fun knownAdditionalCoreNamesInferSystemsWithoutMatchingUnrelatedTitles() {
        assertEquals("sms", MultiplayerRomSyncManager.inferConsoleIdFromCore("Gearsystem"))
        assertEquals("lynx", MultiplayerRomSyncManager.inferConsoleIdFromCore("Handy"))
        assertEquals("atari7800", MultiplayerRomSyncManager.inferConsoleIdFromCore("ProSystem"))
        assertEquals("ws", MultiplayerRomSyncManager.inferConsoleIdFromCore("Beetle Cygne"))
        assertEquals("3ds", MultiplayerRomSyncManager.inferConsoleIdFromCore("Citra"))
        val unsupported = room().copy(coreName = "Uninstalled Emulator", consoleId = "")
        assertFalse(MultiplayerRomSyncManager.hasSupportedRoomCore(unsupported))
        assertNull(MultiplayerRomSyncManager.findMatchingLocalGame(listOf(game()), unsupported))
    }
}
