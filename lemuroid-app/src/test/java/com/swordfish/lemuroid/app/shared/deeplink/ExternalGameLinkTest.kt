package com.swordfish.lemuroid.app.shared.deeplink

import org.junit.Assert.*
import org.junit.Test

class ExternalGameLinkTest {
    private val host = "com.swordfish.lemuroid.debug"
    @Test fun generatedShortcutRetainsGameIdentity() {
        assertEquals(42, externalGameId("lemuroid://$host/play-game/id/42", host))
    }
    @Test fun malformedExportedIntentsFailWithoutThrowing() {
        for (input in listOf(null, "", "%not-a-uri", "lemuroid://$host", "lemuroid://$host/play-game/id/nope", "lemuroid://$host/play-game/id/9999999999999999999999")) {
            assertNull(input, externalGameId(input, host))
        }
    }
    @Test fun unrelatedRoutesAndHostsCannotLaunchGames() {
        for (input in listOf("https://$host/play-game/id/42", "lemuroid://other/play-game/id/42", "lemuroid://$host/open-leanback/42", "lemuroid://$host/play-game/id/-1", "lemuroid://$host/play-game/id/42/extra")) {
            assertNull(input, externalGameId(input, host))
        }
    }
}
