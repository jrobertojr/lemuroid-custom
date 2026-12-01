package com.swordfish.lemuroid.app.shared.game

import com.swordfish.lemuroid.app.shared.hub.MultiplayerSessionConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class LocalNetplayIdentityTest {
    @Test
    fun clientUsesMeasuredLocalRomInsteadOfAdvertisedHostIdentity() {
        val advertised = MultiplayerSessionConfig(
            isHost = false,
            hostIp = "127.0.0.1",
            gameCrcHex = "12345678",
            coreVersion = "host-version",
            roomPassword = "private-password",
        )
        val local = LocalNetplayIdentity.apply(advertised, "AABBCCDD")

        assertEquals("AABBCCDD", local.gameCrcHex)
        assertEquals("", local.coreVersion)
        assertEquals("12345678", advertised.gameCrcHex)
        assertEquals(advertised.copy(gameCrcHex = "AABBCCDD", coreVersion = ""), local)
    }

    @Test
    fun unknownLocalIdentityDoesNotFallBackToHostCrcOrVersion() {
        val advertised = MultiplayerSessionConfig(isHost = false, gameCrcHex = "DEADBEEF", coreVersion = "1.62")

        val local = LocalNetplayIdentity.apply(advertised, "")

        assertEquals("", local.gameCrcHex)
        assertEquals("", local.coreVersion)
    }

    @Test
    fun hostUsesTheSameLocalIdentityPolicyAndOnlyExplicitLocalVersion() {
        val config = MultiplayerSessionConfig(isHost = true, gameCrcHex = "00000001", coreVersion = "stale")

        val local = LocalNetplayIdentity.apply(config, " 1234ABCD ", "actual-core-version")

        assertEquals("1234ABCD", local.gameCrcHex)
        assertEquals("actual-core-version", local.coreVersion)
    }
}
