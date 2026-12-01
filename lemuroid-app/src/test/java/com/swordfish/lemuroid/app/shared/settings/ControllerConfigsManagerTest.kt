package com.swordfish.lemuroid.app.shared.settings

import android.content.SharedPreferences
import com.swordfish.lemuroid.lib.library.ControllerConfigs
import com.swordfish.lemuroid.lib.library.CoreID
import com.swordfish.lemuroid.lib.library.GameSystem
import com.swordfish.lemuroid.lib.library.SystemID
import com.swordfish.lemuroid.lib.library.db.entity.Game
import dagger.Lazy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy

class ControllerConfigsManagerTest {
    private val fbneoSystem = GameSystem.findById(SystemID.FBNEO.dbname)
    private val fbneoCore = fbneoSystem.systemCoreConfigs.first { it.coreID == CoreID.FBNEO }
    private val mameSystem = GameSystem.findById(SystemID.MAME2003PLUS.dbname)
    private val mameCore = mameSystem.systemCoreConfigs.first { it.coreID == CoreID.MAME2003PLUS }
    private val psxSystem = GameSystem.findById(SystemID.PSX.dbname)
    private val psxCore = psxSystem.systemCoreConfigs.first { it.coreID == CoreID.PCSX_REARMED }

    private val metalSlug =
        Game(1, "mslug.zip", "content://roms/fbneo/mslug.zip", "Metal Slug", "fbneo", null, null, 0L)
    private val streetFighter =
        Game(2, "sf2ce.zip", "content://roms/fbneo/sf2ce.zip", "Street Fighter II", "fbneo", null, null, 0L)
    private val outRun =
        Game(3, "outrun.zip", "content://roms/fbneo/outrun.zip", "Out Run", "fbneo", null, null, 0L)
    private val crusnUsa =
        Game(4, "crusnusa.zip", "content://roms/mame/crusnusa.zip", "Cruis'n USA", "mame2003plus", null, null, 0L)
    private val unknownArcade =
        Game(5, "mystery.zip", "content://roms/mame/mystery.zip", "Mystery Arcade", "mame2003plus", null, null, 0L)
    private val psxGame =
        Game(6, "crash.chd", "content://roms/psx/crash.chd", "Crash Bandicoot", "psx", null, null, 0L)

    @Test
    fun nonRacingArcadeDefaultsToUniversalLemuroidPadEvenWhenLegacyGlobalPrefIsRacing() =
        runBlocking {
            val prefsMap =
                mutableMapOf(
                    ControllerConfigsManager.getLegacySharedPreferencesId("fbneo", CoreID.FBNEO, 0) to "racing",
                    ControllerConfigsManager.getLegacySharedPreferencesId("mame2003plus", CoreID.MAME2003PLUS, 0) to "racing",
                )
            val manager = ControllerConfigsManager(Lazy { fakePreferences(prefsMap) })

            val fbneoResolved = manager.getControllerConfigs(SystemID.FBNEO, fbneoCore, metalSlug)
            assertEquals(ControllerConfigs.FB_NEO_4, fbneoResolved[0])

            val mameResolved = manager.getControllerConfigs(SystemID.MAME2003PLUS, mameCore, unknownArcade)
            assertEquals(ControllerConfigs.MAME_2003_4, mameResolved[0])
        }

    @Test
    fun onlyVerifiedCoreAndRomMappingsAutoSelectRacingLayout() =
        runBlocking {
            val prefsMap = mutableMapOf<String, String>()
            val manager = ControllerConfigsManager(Lazy { fakePreferences(prefsMap) })

            assertEquals(
                ControllerConfigs.FB_NEO_RACING,
                manager.getControllerConfigs(SystemID.FBNEO, fbneoCore,
                    outRun.copy(fileName = "shangon.zip", fileUri = "content://roms/fbneo/shangon.zip", title = "Super Hang-On"))[0],
            )
            assertEquals(
                ControllerConfigs.MAME_2003_4,
                manager.getControllerConfigs(SystemID.MAME2003PLUS, mameCore, crusnUsa)[0],
            )
        }

    @Test
    fun perGameArcadeChoiceDoesNotLeakToOtherArcadeGamesAndCanOverrideAutoRacing() =
        runBlocking {
            val prefsMap =
                mutableMapOf(
                    ControllerConfigsManager.getSharedPreferencesId("fbneo", CoreID.FBNEO, 0, streetFighter) to "default_6",
                    ControllerConfigsManager.getSharedPreferencesId("fbneo", CoreID.FBNEO, 0, outRun) to "default_4",
                    ControllerConfigsManager.getSharedPreferencesId("mame2003plus", CoreID.MAME2003PLUS, 0, unknownArcade) to "racing",
                )
            val manager = ControllerConfigsManager(Lazy { fakePreferences(prefsMap) })

            // Street Fighter keeps its 6-button choice.
            assertEquals(
                ControllerConfigs.FB_NEO_6,
                manager.getControllerConfigs(SystemID.FBNEO, fbneoCore, streetFighter)[0],
            )
            // Metal Slug stays on Lemuroid's standard universal 4-button Arcade default.
            assertEquals(
                ControllerConfigs.FB_NEO_4,
                manager.getControllerConfigs(SystemID.FBNEO, fbneoCore, metalSlug)[0],
            )
            // Player can explicitly override an auto-detected racing game back to standard Arcade pad.
            assertEquals(
                ControllerConfigs.FB_NEO_4,
                manager.getControllerConfigs(SystemID.FBNEO, fbneoCore, outRun)[0],
            )
            // Player can explicitly enable racing on an unrecognized Arcade game without affecting others.
            assertEquals(
                ControllerConfigs.MAME_2003_RACING,
                manager.getControllerConfigs(SystemID.MAME2003PLUS, mameCore, unknownArcade)[0],
            )
        }

    @Test
    fun digitalRacingGenresStayStandardWhileExplicitGameLayoutsStillWin() = runBlocking {
        for (rom in listOf("neodrift", "trally", "overtop", "roadf", "unknown")) {
            val game = outRun.copy(fileName = "$rom.zip", fileUri = "content://roms/fbneo/$rom.zip", title = "Racing $rom")
            val prefs = mutableMapOf<String, String>()
            val manager = ControllerConfigsManager(Lazy { fakePreferences(prefs) })
            assertEquals(ControllerConfigs.FB_NEO_4, manager.getControllerConfigs(SystemID.FBNEO, fbneoCore, game)[0])
            prefs[ControllerConfigsManager.getSharedPreferencesId("fbneo", CoreID.FBNEO, 0, game)] = "racing"
            assertEquals(ControllerConfigs.FB_NEO_RACING, manager.getControllerConfigs(SystemID.FBNEO, fbneoCore, game)[0])
        }
        val manager = ControllerConfigsManager(Lazy { fakePreferences(mutableMapOf()) })
        // Out Run has pedals but its required Gear Shift is absent from this touch layout.
        assertEquals(ControllerConfigs.FB_NEO_4, manager.getControllerConfigs(SystemID.FBNEO, fbneoCore, outRun)[0])
    }

    @Test
    fun verifiedWheelAutoDefaultDoesNotOverrideLegacyOrGameManualChoice() = runBlocking {
        val game = outRun.copy(fileName = "shangon.zip", fileUri = "content://roms/fbneo/shangon.zip")
        val prefs = mutableMapOf(ControllerConfigsManager.getLegacySharedPreferencesId("fbneo", CoreID.FBNEO, 0) to "default_6")
        val manager = ControllerConfigsManager(Lazy { fakePreferences(prefs) })
        assertEquals(ControllerConfigs.FB_NEO_6, manager.getControllerConfigs(SystemID.FBNEO, fbneoCore, game)[0])
        prefs[ControllerConfigsManager.getSharedPreferencesId("fbneo", CoreID.FBNEO, 0, game)] = "default_4"
        assertEquals(ControllerConfigs.FB_NEO_4, manager.getControllerConfigs(SystemID.FBNEO, fbneoCore, game)[0])
        prefs.remove(ControllerConfigsManager.getSharedPreferencesId("fbneo", CoreID.FBNEO, 0, game))
        prefs[ControllerConfigsManager.getLegacySharedPreferencesId("fbneo", CoreID.FBNEO, 0)] = "racing"
        assertEquals(ControllerConfigs.FB_NEO_RACING, manager.getControllerConfigs(SystemID.FBNEO, fbneoCore, game)[0])
    }

    @Test
    fun nonArcadeSystemsKeepGlobalControllerPreference() =
        runBlocking {
            val psxKey = ControllerConfigsManager.getSharedPreferencesId("psx", CoreID.PCSX_REARMED, 0, psxGame)
            assertEquals(
                ControllerConfigsManager.getLegacySharedPreferencesId("psx", CoreID.PCSX_REARMED, 0),
                psxKey,
            )
            val prefsMap = mutableMapOf(psxKey to "dualshock")
            val manager = ControllerConfigsManager(Lazy { fakePreferences(prefsMap) })

            assertEquals(
                ControllerConfigs.PSX_DUALSHOCK,
                manager.getControllerConfigs(SystemID.PSX, psxCore, psxGame)[0],
            )
        }

    private fun fakePreferences(values: MutableMap<String, String>): SharedPreferences {
        return Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getString" -> values[args!![0] as String] ?: args[1]
                else -> throw UnsupportedOperationException(method.name)
            }
        } as SharedPreferences
    }
}
