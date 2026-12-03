package com.swordfish.lemuroid.app.shared.metadata

import org.junit.Assert.*
import org.junit.Test

class GameMediaIdentityTest {
    @Test fun removesFileMetadataWithoutRemovingSequelNumbers() {
        assertEquals("Final Fantasy VII", GameMediaIdentity.cleanTitle("Games/Final Fantasy VII (USA) (Disc 2).chd"))
        assertEquals("Mario Kart 64", GameMediaIdentity.cleanTitle("C:\\ROMs\\Mario Kart 64 (USA) [!].z64"))
        assertEquals("Mega Man 2", GameMediaIdentity.cleanTitle("Mega_Man_2 v1.2 Disc 1.zip"))
        assertEquals("1943", GameMediaIdentity.cleanTitle("1943.nes"))
        assertEquals("Pac-Man / Ms. Pac-Man", GameMediaIdentity.cleanTitle("Pac-Man / Ms. Pac-Man"))
    }

    @Test fun aliasesConvergeButArcadeAndDifferentSystemsStayDistinct() {
        assertEquals("megadrive", GameMediaIdentity.canonicalSystem("md"))
        assertEquals("mastersystem", GameMediaIdentity.canonicalSystem("sms"))
        assertEquals("segacd", GameMediaIdentity.canonicalSystem("scd"))
        assertNotEquals(GameMediaIdentity.canonicalSystem("fbneo"), GameMediaIdentity.canonicalSystem("mame2003plus"))
        assertNotEquals(GameMediaIdentity.canonicalSystem("mame"), GameMediaIdentity.canonicalSystem("mame2003plus"))
        assertNotEquals(GameMediaIdentity.canonicalSystem("gb"), GameMediaIdentity.canonicalSystem("gbc"))
    }

    @Test fun acceptsOnlyTitleAndKnownGameQualifierWithEquivalentNumerals() {
        assertTrue(GameMediaIdentity.matchesTitle("Final Fantasy 7 (USA)", "Final Fantasy VII (1997 video game)"))
        assertTrue(GameMediaIdentity.matchesTitle("Legend of Zelda, The (USA)", "The Legend of Zelda (video game)"))
        assertTrue(GameMediaIdentity.matchesTitle("Bio Menace", "Bio Menace (jogo eletrônico)"))
        assertTrue(GameMediaIdentity.matchesTitle("1943", "1943"))
    }

    @Test fun rejectsWrongGameSeriesListsAndSequel() {
        assertFalse(GameMediaIdentity.matchesTitle("Bio Menace", "List of Star Wars video games"))
        assertFalse(GameMediaIdentity.matchesTitle("Mario Kart 64", "Mario Kart"))
        assertFalse(GameMediaIdentity.matchesTitle("Mario Kart 64", "Mario Kart 64 (series)"))
        assertFalse(GameMediaIdentity.matchesTitle("Mega Man 2", "Mega Man 3"))
        assertFalse(GameMediaIdentity.matchesTitle("Final Fantasy VII", "Final Fantasy VIII"))
        assertFalse(GameMediaIdentity.matchesTitle("Bio Menace", "Bio Menace (film)"))
        assertFalse(GameMediaIdentity.matchesTitle("Mega Man X", "Mega Man 10"))
        assertFalse(GameMediaIdentity.matchesTitle("V", "5"))
        assertFalse(GameMediaIdentity.matchesTitle("I", "1"))
        assertFalse(GameMediaIdentity.matchesTitle("Pac-Man / Ms. Pac-Man", "Ms. Pac-Man"))
    }

    @Test fun missesExpireQuicklyAndSuccessHasFiniteTtl() {
        var now = 0L
        val cache = TimedMetadataCache<String>(2, 100, 10) { now }
        cache.put("psx:game", null)
        cache.put("snes:game", "cover")
        assertNotNull(cache.get("psx:game"))
        assertNull(cache.get("psx:game")!!.value)
        now = 10
        assertNull(cache.get("psx:game"))
        assertEquals("cover", cache.get("snes:game")!!.value)
        now = 100
        assertNull(cache.get("snes:game"))
    }

    @Test fun cacheHasFiniteCapacityAndLeastRecentlyUsedEviction() {
        val cache = TimedMetadataCache<String>(2, 100, 10) { 0L }
        cache.put("a", "A")
        cache.put("b", "B")
        cache.get("a")
        cache.put("c", "C")
        assertNull(cache.get("b"))
        assertEquals("A", cache.get("a")!!.value)
        assertEquals("C", cache.get("c")!!.value)
    }
}
