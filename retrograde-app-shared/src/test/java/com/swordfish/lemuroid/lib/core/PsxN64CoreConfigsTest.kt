package com.swordfish.lemuroid.lib.core

import com.swordfish.lemuroid.lib.library.CoreID
import com.swordfish.lemuroid.lib.library.GameSystem
import com.swordfish.lemuroid.lib.library.PsxN64CoreConfigs
import com.swordfish.lemuroid.lib.library.SystemID
import com.swordfish.lemuroid.lib.preferences.PerformanceProfile
import com.swordfish.lemuroid.lib.preferences.PerformanceProfileManager
import org.junit.Assert.*
import org.junit.Test

class PsxN64CoreConfigsTest {
    @Test fun catalogueAddsIndependentCoresWithoutChangingDefaults() {
        val psx = GameSystem.findById("psx").systemCoreConfigs
        val n64 = GameSystem.findById("n64").systemCoreConfigs
        assertEquals(CoreID.PCSX_REARMED, psx.first().coreID)
        assertEquals(CoreID.MUPEN64_PLUS_NEXT, n64.first().coreID)
        assertEquals(setOf(CoreID.PCSX_REARMED, CoreID.SWANSTATION, CoreID.BEETLE_PSX, CoreID.BEETLE_PSX_HW, CoreID.DUCKSTATION, CoreID.PS1_ARM32_EXPERIMENTAL), psx.map { it.coreID }.toSet())
        assertEquals(setOf(CoreID.MUPEN64_PLUS_NEXT, CoreID.PARALLEL_N64, CoreID.MUPEN64_PLUS_LEGACY, CoreID.N64_ARM32_EXPERIMENTAL), n64.map { it.coreID }.toSet())
    }

    @Test fun duckWidescreenDefaultsSurviveProfilesButManualChoiceWins() {
        val config = GameSystem.findById("psx").systemCoreConfigs.single { it.coreID == CoreID.DUCKSTATION }
        assertTrue(config.exposedSettings.any { it.key == "duckstation_GPU.WidescreenHack" })
        PerformanceProfile.entries.forEach { profile ->
            val options = PerformanceProfileManager.getCoreOverridesForProfile(profile, SystemID.PSX, CoreID.DUCKSTATION)
            val defaults = CoreVariablesManager.mergeCoreOptions(config.defaultSettings, options, emptyList()).associate { it.key to it.value }
            assertEquals("true", defaults["duckstation_GPU.WidescreenHack"])
            assertEquals("16:9", defaults["duckstation_Display.AspectRatio"])
            val manual = CoreVariablesManager.mergeCoreOptions(config.defaultSettings, options, listOf(CoreVariable("duckstation_GPU.WidescreenHack", "false")))
            assertEquals("false", manual.single { it.key == "duckstation_GPU.WidescreenHack" }.value)
        }
    }

    @Test fun controllerDeviceIdsMatchEachImplementation() {
        val configs = GameSystem.findById("psx").systemCoreConfigs.associateBy { it.coreID }
        listOf(CoreID.BEETLE_PSX, CoreID.BEETLE_PSX_HW).forEach { core ->
            configs.getValue(core).controllerConfigs.values.forEach { controllers ->
                assertEquals(257, controllers.single { it.name == "standard" }.libretroId)
                assertEquals(517, controllers.single { it.name == "dualshock" }.libretroId)
            }
        }
        configs.getValue(CoreID.DUCKSTATION).controllerConfigs.values.forEach { controllers ->
            assertEquals(1, controllers.single { it.name == "standard" }.libretroId)
            assertEquals(261, controllers.single { it.name == "dualshock" }.libretroId)
        }
    }

    @Test fun qualityUsesGlesUpscalingOnlyOnHardwareCore() {
        val software = PsxN64CoreConfigs.profileOptions(PerformanceProfile.MAX_QUALITY, CoreID.BEETLE_PSX)!!
        assertEquals("1x(native)", software.single { it.key.endsWith("internal_resolution") }.value)
        val hw = PsxN64CoreConfigs.profileOptions(PerformanceProfile.MAX_QUALITY, CoreID.BEETLE_PSX_HW)!!
        assertEquals("4x", hw.single { it.key.endsWith("internal_resolution") }.value)
        assertEquals("hardware_gl", hw.single { it.key.endsWith("renderer") }.value)
        assertFalse(hw.any { it.value.contains("vulkan", ignoreCase = true) })
    }

    @Test fun existingCoreSelectionsRemainResolvable() {
        listOf(SystemID.PSX to CoreID.SWANSTATION, SystemID.N64 to CoreID.PARALLEL_N64).forEach { (system, saved) ->
            val available = GameSystem.findById(system.dbname).systemCoreConfigs.map { it.coreID }
            assertEquals(saved, CoreSelectionDefaults.resolve(saved.coreName, available, CoreSelectionDefaults.coreFor(system)))
        }
    }
}
