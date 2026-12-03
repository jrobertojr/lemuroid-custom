package com.swordfish.lemuroid.app.shared.metadata

import org.junit.Assert.*
import org.junit.Test

class GameMetadataEnricherTest {
    @Test fun steamSelectionSkipsWrongFirstResultAndPreservesSequelNumber() {
        assertEquals(22, GameMetadataEnricher.selectSteamId("Mega Man 2", listOf(11 to "Mega Man", 22 to "Mega Man II", 33 to "Mega Man 3")))
        assertNull(GameMetadataEnricher.selectSteamId("Mario Kart 64", listOf(11 to "Mario Kart", 12 to "Mario Kart 8")))
    }

    @Test fun steamSelectionRejectsAmbiguousRemakesButNotDuplicateRows() {
        assertNull(GameMetadataEnricher.selectSteamId("Doom", listOf(1 to "Doom", 2 to "Doom")))
        assertEquals(1, GameMetadataEnricher.selectSteamId("Doom", listOf(1 to "Doom", 1 to "Doom")))
        assertNull(GameMetadataEnricher.selectSteamId("Doom", listOf(0 to "Doom")))
    }

    @Test fun mediaNeverExportsAccountSecretsOrUnsafeSchemes() {
        assertNull(GameMetadataEnricher.safeImageUrl("https://user:password@example.org/cover.png"))
        assertNull(GameMetadataEnricher.safeImageUrl("https://example.org/media.php?sspassword=private"))
        assertNull(GameMetadataEnricher.safeImageUrl("https://example.org/media.php?devpassword=private"))
        assertNull(GameMetadataEnricher.safeImageUrl("http://example.org/cover.png"))
        assertNull(GameMetadataEnricher.safeImageUrl("javascript:alert(1)"))
        assertEquals("https://cdn.example.org/cover.png", GameMetadataEnricher.safeImageUrl("https://cdn.example.org/cover.png"))
    }

}
