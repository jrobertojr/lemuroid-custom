package com.swordfish.lemuroid.lib.core

import com.swordfish.lemuroid.lib.library.*
import com.swordfish.lemuroid.lib.preferences.PerformanceProfile
import com.swordfish.lemuroid.lib.preferences.PerformanceProfileManager
import com.swordfish.lemuroid.lib.saves.migrators.getSavesMigrator
import org.junit.Assert.*
import org.junit.Test

class N64Arm32CoreConfigTest {
    private val core = CoreID.N64_ARM32_EXPERIMENTAL
    private val system = GameSystem.findById("n64")
    private val config = system.systemCoreConfigs.single { it.coreID == core }

    @Test fun identityDoesNotMoveExistingCoresOrDefault() {
        assertEquals(CoreID.PS1_ARM32_EXPERIMENTAL.ordinal + 1, core.ordinal)
        assertEquals(core, CoreID.entries.last())
        assertEquals(CoreID.MUPEN64_PLUS_NEXT, system.systemCoreConfigs.first().coreID)
        assertEquals(CoreID.MUPEN64_PLUS_NEXT, CoreSelectionDefaults.coreFor(SystemID.N64))
        assertEquals("libn64_arm32_experimental_libretro_android.so", core.libretroFileName)
        assertEquals("n64_arm32_experimental", core.saveNamespace())
        assertNotEquals(CoreID.PS1_ARM32_EXPERIMENTAL.saveNamespace(), core.saveNamespace())
        assertNull(CoreID.MUPEN64_PLUS_NEXT.saveNamespace())
        assertNull(config.getSavesMigrator())
        assertEquals(1, config.statesVersion)
    }

    @Test fun processAbiIsRequiredAndFourPortsRetainExistingMapping() {
        assertTrue(CoreCompatibility.supports(config, setOf("armeabi-v7a")))
        listOf(setOf("arm64-v8a"), setOf("x86"), emptySet()).forEach {
            assertFalse(CoreCompatibility.supports(config, it))
        }
        assertEquals(setOf(0, 1, 2, 3), config.controllerConfigs.keys)
        assertEquals(system.systemCoreConfigs.first().controllerConfigs, config.controllerConfigs)
    }

    @Test fun faithfulEffectsRemainInEveryProfileAndManualCpuWins() {
        PerformanceProfile.entries.forEach { profile ->
            val options = PerformanceProfileManager.getCoreOverridesForProfile(profile, SystemID.N64, core)
            val values = options.associate { it.key to it.value }
            assertEquals("dynamic_recompiler", values["mupen64plus-cpucore"])
            assertEquals("True", values["mupen64plus-EnableFBEmulation"])
            assertEquals("Async", values["mupen64plus-EnableCopyColorToRDRAM"])
            assertEquals("Software", values["mupen64plus-EnableCopyDepthToRDRAM"])
            assertEquals("True", values["mupen64plus-EnableLODEmulation"])
            val expected = when (profile) {
                PerformanceProfile.MAX_QUALITY -> "960x720"
                PerformanceProfile.QUALITY -> "640x480"
                else -> "320x240"
            }
            assertEquals(expected, values["mupen64plus-43screensize"])
            val merged = CoreVariablesManager.mergeCoreOptions(config.defaultSettings, options,
                listOf(CoreVariable("mupen64plus-cpucore", "pure_interpreter")))
            assertEquals("pure_interpreter", merged.single { it.key == "mupen64plus-cpucore" }.value)
        }
    }

    @Test fun nextLegacyAndOtherCoreOptionsCannotLeakOrBeMutatedByReading() {
        val option = "mupen64plus-cpucore"
        val legacy = CoreVariablesManager.computeSharedPreferenceKey(option, "n64")
        fun scoped(id: CoreID) = CoreVariablesManager.computeSharedPreferenceKey(
            CoreVariablesManager.additionalStorageName(id.name, option), "n64")
        val saved = linkedMapOf(legacy to "cached_interpreter", scoped(CoreID.MUPEN64_PLUS_NEXT) to "pure_interpreter")
        val before = saved.toMap()
        assertTrue(CoreVariablesManager.readManualOptions(saved, "n64", core.name, listOf(option)).isEmpty())
        assertEquals(before, saved)
        saved[scoped(core)] = "dynamic_recompiler"
        assertEquals(listOf(CoreVariable(option, "dynamic_recompiler")),
            CoreVariablesManager.readManualOptions(saved, "n64", core.name, listOf(option)))
        assertEquals("pure_interpreter", CoreVariablesManager.readManualOptions(saved, "n64",
            CoreID.MUPEN64_PLUS_NEXT.name, listOf(option)).single().value)
    }
}
