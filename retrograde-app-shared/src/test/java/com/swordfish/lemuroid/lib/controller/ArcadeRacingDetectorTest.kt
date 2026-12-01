package com.swordfish.lemuroid.lib.controller

import com.swordfish.lemuroid.lib.library.db.entity.Game
import com.swordfish.lemuroid.lib.library.CoreID
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArcadeRacingDetectorTest {
    private fun arcadeGame(
        fileName: String,
        title: String,
        systemId: String = "fbneo",
    ) = Game(
        id = 1,
        fileName = fileName,
        fileUri = "content://roms/$systemId/$fileName",
        title = title,
        systemId = systemId,
        developer = null,
        coverFrontUrl = null,
        lastIndexedAt = 0L,
    )

    @Test
    fun recognizesKnownArcadeRacingGamesByTitleOrRom() {
        val racingGames =
            listOf(
                arcadeGame("outrun.zip", "Out Run (sitdown/upright, Rev B)"),
                arcadeGame("toutrun.zip", "Turbo Out Run"),
                arcadeGame("shangon.zip", "Super Hang-On"),
                arcadeGame("chasehq.zip", "Chase H.Q. (World)"),
                arcadeGame("sci.zip", "Special Criminal Investigation", "mame2003plus"),
                arcadeGame("neodrift.zip", "Neo Drift Out - New Technology"),
                arcadeGame("trally.zip", "Thrash Rally"),
                arcadeGame("overtop.zip", "Over Top"),
                arcadeGame("wrally.zip", "World Rally"),
                arcadeGame("pdrift.zip", "Power Drift"),
                arcadeGame("smgp.zip", "Super Monaco GP"),
                arcadeGame("crusnusa.zip", "Cruis'n USA", "mame2003plus"),
                arcadeGame("polepos.zip", "Pole Position", "mame2003plus"),
                arcadeGame("offroad.zip", "Ironman Stewart's Super Off-Road", "mame2003plus"),
                arcadeGame("wecleman.zip", "WEC Le Mans 24"),
                arcadeGame("roadf.zip", "Road Fighter (set 1)"),
                arcadeGame("gtmr.zip", "1000 Miglia: Great 1000 Miles Rally"),
                // Even if metadata title was not resolved, known ROM shortname still matches.
                arcadeGame("outrun.zip", "outrun"),
                arcadeGame("daytona.zip", "daytona", "mame2003plus"),
            )

        racingGames.forEach { game ->
            assertTrue("Expected racing game: ${game.fileName} / ${game.title}", ArcadeRacingDetector.isRacingGame(game))
        }
    }

    @Test
    fun neverMisclassifiesNonRacingArcadeGamesAsRacing() {
        val nonRacingGames =
            listOf(
                arcadeGame("mslug.zip", "Metal Slug - Super Vehicle-001"),
                arcadeGame("sf2turbo.zip", "Street Fighter II' Turbo: Hyper Fighting"),
                arcadeGame("dino.zip", "Cadillacs and Dinosaurs (World 930201)"),
                arcadeGame("ssriders.zip", "Sunset Riders (4 Players ver EAC)"),
                arcadeGame("turfmast.zip", "Neo Turf Masters / Big Tournament Golf"),
                arcadeGame("aburner2.zip", "After Burner II"),
                arcadeGame("outzone.zip", "Out Zone"),
                arcadeGame("quizf1.zip", "Quiz F1 1-2 Finish (Japan)"),
                arcadeGame("jockeygp.zip", "Jockey Grand Prix (set 1)"),
                arcadeGame("arlingtn.zip", "Arlington Horse Racing (v1.21-D)", "mame2003plus"),
                arcadeGame("rallyx.zip", "Rally X"),
                arcadeGame("nrallyx.zip", "New Rally X"),
                arcadeGame("rchase.zip", "Rail Chase (World)"),
                arcadeGame("lnc.zip", "Lock'n'Chase"),
                arcadeGame("spec2kh.zip", "Spectrum 2000 (horizontal, buggy) (Europe)"),
                arcadeGame("scudhamm.zip", "Scud Hammer"),
                arcadeGame("radrad.zip", "Radical Radial"),
                arcadeGame("kof98.zip", "The King of Fighters '98"),
                arcadeGame("ddragon2.zip", "Double Dragon II: The Revenge"),
                arcadeGame("ffight.zip", "Final Fight (World)"),
                arcadeGame("1943.zip", "1943: The Battle of Midway"),
                arcadeGame("unknownrom.zip", "Unknown Mystery Arcade Game"),
            )

        nonRacingGames.forEach { game ->
            assertFalse("False positive racing game: ${game.fileName} / ${game.title}", ArcadeRacingDetector.isRacingGame(game))
        }
    }

    @Test
    fun wheelCompatibilityRequiresVerifiedCoreAndExactRomRatherThanGenreOrTitle() {
        assertTrue(ArcadeRacingDetector.supportsSteeringWheelLayout(arcadeGame("shangon.zip", "Unresolved metadata"), CoreID.FBNEO))
        assertTrue(ArcadeRacingDetector.supportsSteeringWheelLayout(arcadeGame("/roms/SHANGON3D.ZIP", "Super Hang-On"), CoreID.FBNEO))
        for (rom in listOf("neodrift", "trally", "overtop", "roadf", "outrun", "shangon_unknown", "unknown")) {
            assertFalse(rom, ArcadeRacingDetector.supportsSteeringWheelLayout(arcadeGame("$rom.zip", "Super Hang-On Racing"), CoreID.FBNEO))
        }
        assertFalse(ArcadeRacingDetector.supportsSteeringWheelLayout(arcadeGame("shangon.zip", "Super Hang-On"), CoreID.FBALPHA_2012))
        assertFalse(ArcadeRacingDetector.supportsSteeringWheelLayout(arcadeGame("shangon.zip", "Super Hang-On", "mame2003plus"), CoreID.MAME2003PLUS))
        // These remain correctly classified as racing genres, without implying wheel compatibility.
        assertTrue(ArcadeRacingDetector.isRacingGame(arcadeGame("neodrift.zip", "Neo Drift Out")))
    }

    @Test
    fun ignoresNonArcadeSystems() {
        assertFalse(ArcadeRacingDetector.isRacingGame(arcadeGame("smk.sfc", "Super Mario Kart", systemId = "snes")))
        assertFalse(ArcadeRacingDetector.isRacingGame(arcadeGame("gt.chd", "Gran Turismo", systemId = "psx")))
        assertFalse(ArcadeRacingDetector.isRacingGame(arcadeGame("mk64.z64", "Mario Kart 64", systemId = "n64")))
    }
}
