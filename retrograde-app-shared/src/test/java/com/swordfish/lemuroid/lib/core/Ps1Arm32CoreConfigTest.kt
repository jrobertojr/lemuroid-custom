package com.swordfish.lemuroid.lib.core

import com.swordfish.lemuroid.lib.library.*
import com.swordfish.lemuroid.lib.preferences.PerformanceProfile
import com.swordfish.lemuroid.lib.preferences.PerformanceProfileManager
import org.junit.Assert.*
import org.junit.Test

class Ps1Arm32CoreConfigTest {
    private val core = CoreID.PS1_ARM32_EXPERIMENTAL
    private val config = GameSystem.findById("psx").systemCoreConfigs.single { it.coreID == core }

    @Test fun appendsIdentityAndPreservesDefaultAndOldSelections() {
        assertEquals(CoreID.MUPEN64_PLUS_LEGACY.ordinal + 1, core.ordinal)
        assertEquals(CoreID.N64_ARM32_EXPERIMENTAL.ordinal - 1, core.ordinal)
        assertEquals(CoreID.PCSX_REARMED, GameSystem.findById("psx").systemCoreConfigs.first().coreID)
        assertEquals("ps1_arm32_experimental", core.coreName)
        assertEquals("libps1_arm32_experimental_libretro_android.so", core.libretroFileName)
        assertEquals(1, config.statesVersion)
        assertEquals("ps1_arm32_experimental", core.saveNamespace())
        assertNull(CoreID.SWANSTATION.saveNamespace())
        assertNull(CoreID.DUCKSTATION.saveNamespace())
    }

    @Test fun rejects64BitProcessEvenOnArm32CapableDevice() {
        assertTrue(CoreCompatibility.supports(config, setOf("armeabi-v7a")))
        assertFalse(CoreCompatibility.supports(config, setOf("arm64-v8a")))
        assertFalse(CoreCompatibility.supports(config, setOf("x86")))
        assertFalse(CoreCompatibility.supports(config, emptySet()))
    }

    @Test fun allFiveBudgetsUseRealOptionsAndManualRendererWins() {
        PerformanceProfile.entries.forEach { profile ->
            val options = PerformanceProfileManager.getCoreOverridesForProfile(profile, SystemID.PSX, core)
            val resolved = options.associate { it.key to it.value }
            assertEquals("Recompiler", resolved["swanstation_CPU_ExecutionMode"])
            assertEquals("OpenGL", resolved["swanstation_GPU_Renderer"])
            assertEquals("4:3", resolved["swanstation_Display_AspectRatio"])
            assertEquals("false", resolved["swanstation_GPU_WidescreenHack"])
            val expected = when (profile) {
                PerformanceProfile.MAX_QUALITY -> "3"
                PerformanceProfile.QUALITY -> "2"
                else -> "1"
            }
            assertEquals(expected, resolved["swanstation_GPU_ResolutionScale"])
            val manual = CoreVariablesManager.mergeCoreOptions(config.defaultSettings, options, listOf(CoreVariable("swanstation_GPU_Renderer", "Software")))
            assertEquals("Software", manual.single { it.key == "swanstation_GPU_Renderer" }.value)
        }
    }

    @Test fun existingSwanOverridesNeverLeakIntoExperimentalNamespace() {
        val key = "swanstation_GPU_Renderer"
        val legacy = CoreVariablesManager.computeSharedPreferenceKey(key, "psx")
        val other = CoreVariablesManager.computeSharedPreferenceKey(CoreVariablesManager.additionalStorageName(CoreID.SWANSTATION.name, key), "psx")
        val own = CoreVariablesManager.computeSharedPreferenceKey(CoreVariablesManager.additionalStorageName(core.name, key), "psx")
        val values = linkedMapOf(legacy to "Software", other to "Vulkan")
        val before = values.toMap()
        assertTrue(CoreVariablesManager.readManualOptions(values, "psx", core.name, listOf(key)).isEmpty())
        assertEquals(before, values)
        values[own] = "OpenGL"
        assertEquals(listOf(CoreVariable(key, "OpenGL")), CoreVariablesManager.readManualOptions(values, "psx", core.name, listOf(key)))
    }

    @Test fun digitalAndAnalogControllersUseSwanDeviceIds() {
        config.controllerConfigs.values.forEach { controllers ->
            assertEquals(1, controllers.single { it.name == "standard" }.libretroId)
            assertEquals(261, controllers.single { it.name == "dualshock" }.libretroId)
        }
    }
}
