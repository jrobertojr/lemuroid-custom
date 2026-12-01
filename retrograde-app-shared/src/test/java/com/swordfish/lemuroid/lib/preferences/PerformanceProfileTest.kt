package com.swordfish.lemuroid.lib.preferences

import com.swordfish.lemuroid.lib.core.CoreVariable
import com.swordfish.lemuroid.lib.core.CoreVariablesManager
import com.swordfish.lemuroid.lib.library.CoreID
import com.swordfish.lemuroid.lib.library.SystemID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PerformanceProfileTest {
    @Test
    fun performanceKeepsItsExistingDesmumeSpeedTradeoff() {
        val options = options(PerformanceProfile.PERFORMANCE)

        assertEquals("2", options["desmume_frameskip"])
        assertEquals("256x192", options["desmume_internal_resolution"])
        assertEquals("jit", options["desmume_cpu_mode"])
        assertEquals("12", options["desmume_jit_block_size"])
        assertEquals("2", options["desmume_num_cores"])
        assertEquals("disabled", options["desmume_gfx_edgemark"])
    }

    @Test
    fun balancedUsesNativeResolutionAndFullDesmumeFrames() {
        val options = options(PerformanceProfile.BALANCED)

        assertEquals("0", options["desmume_frameskip"])
        assertEquals("256x192", options["desmume_internal_resolution"])
        assertEquals("jit", options["desmume_cpu_mode"])
        assertTrue("desmume_gfx_edgemark" !in options)
        assertTrue("desmume_advanced_timing" !in options)
    }

    @Test
    fun qualityUsesJitAndSpendsWorkOnActualImageQuality() {
        fun quality(core: CoreID) =
            PerformanceProfileManager.getCoreOverridesForProfile(
                PerformanceProfile.QUALITY,
                SystemID.N64,
                core,
            ).associate { it.key to it.value }

        assertEquals("dynamic_recompiler", quality(CoreID.MUPEN64_PLUS_NEXT)["mupen64plus-cpucore"])
        assertEquals("640x480", quality(CoreID.MUPEN64_PLUS_NEXT)["mupen64plus-43screensize"])
        assertEquals("enabled", quality(CoreID.PCSX_REARMED)["pcsx_rearmed_drc"])
        assertEquals("enabled", quality(CoreID.PCSX_REARMED)["pcsx_rearmed_neon_enhancement_enable"])
        assertEquals("960x544", quality(CoreID.PPSSPP)["ppsspp_internal_resolution"])
    }

    @Test
    fun profilesHaveDistinctCoreWorkBudgetsWithoutArtificialFrameskip() {
        val cores =
            listOf(
                CoreID.PCSX_REARMED,
                CoreID.MUPEN64_PLUS_NEXT,
                CoreID.PPSSPP,
                CoreID.SNES9X,
                CoreID.GENESIS_PLUS_GX,
                CoreID.FBNEO,
                CoreID.MAME2003PLUS,
                CoreID.MAME_2003,
            )
        cores.forEach { core ->
            val settings =
                PerformanceProfile.entries.map {
                    PerformanceProfileManager.getCoreOverridesForProfile(it, SystemID.SNES, core)
                        .associate { option -> option.key to option.value }
                }
            assertTrue("Profiles must change actual core work for $core", settings.toSet().size >= 2)
            assertTrue(settings.all { options -> options.keys.none { it.contains("frameskip") } })
        }
    }

    @Test
    fun arcadeInterpolationUsesExactSupportedValues() {
        fun settings(profile: PerformanceProfile) =
            PerformanceProfileManager.getCoreOverridesForProfile(
                profile,
                SystemID.FBNEO,
                CoreID.FBNEO,
            ).associate { it.key to it.value }
        assertEquals("4-point 3rd order", settings(PerformanceProfile.QUALITY)["fbneo-fm-interpolation"])
        assertEquals("2-point 1st order", settings(PerformanceProfile.BALANCED)["fbneo-sample-interpolation"])
        assertEquals("disabled", settings(PerformanceProfile.PERFORMANCE)["fbneo-fm-interpolation"])
    }

    @Test
    fun mupenUsesExistingHybridOptionAndAvoidsUnknownNoiseOption() {
        PerformanceProfile.entries.forEach { profile ->
            val settings =
                PerformanceProfileManager.getCoreOverridesForProfile(
                    profile,
                    SystemID.N64,
                    CoreID.MUPEN64_PLUS_NEXT,
                ).associate { it.key to it.value }
            assertTrue("mupen64plus-HybridFilter" in settings)
            assertTrue("mupen64plus-EnableHybridFilter" !in settings)
            assertTrue("mupen64plus-EnableNoiseEmulation" !in settings)
        }
    }

    @Test
    fun noodsProfilesKeepFullFrameOutputAndSeparateAccuracyFromSpeed() {
        val profiles =
            PerformanceProfile.entries.associateWith { profile ->
                PerformanceProfileManager.getCoreOverridesForProfile(profile, SystemID.NDS, CoreID.NOODS)
                    .associate { it.key to it.value }
            }
        profiles.values.forEach { options ->
            assertEquals("disabled", options["noods_frameskip"])
            assertEquals("disabled", options["noods_fpsLimiter"])
        }
        assertEquals("enabled", profiles.getValue(PerformanceProfile.QUALITY)["noods_highRes3D"])
        assertEquals("disabled", profiles.getValue(PerformanceProfile.BALANCED)["noods_highRes3D"])
        assertEquals("disabled", profiles.getValue(PerformanceProfile.BALANCED)["noods_arm7Hle"])
        assertEquals("disabled", profiles.getValue(PerformanceProfile.PERFORMANCE)["noods_arm7Hle"])
        assertEquals("disabled", profiles.getValue(PerformanceProfile.PERFORMANCE)["noods_highRes3D"])
    }

    private fun options(profile: PerformanceProfile): Map<String, String> =
        PerformanceProfileManager.getCoreOverridesForProfile(profile, SystemID.NDS, CoreID.DESMUME)
            .associate { it.key to it.value }

    @Test
    fun desmume2015ProfilesDoNotReuseLegacyPreferenceKeys() {
        val profiles =
            PerformanceProfile.entries.associateWith { profile ->
                PerformanceProfileManager.getCoreOverridesForProfile(profile, SystemID.NDS, CoreID.DESMUME_2015)
                    .associate { it.key to it.value }
            }
        profiles.values.forEach { settings ->
            assertTrue(settings.keys.all { it.startsWith("desmume2015_") })
            assertEquals("jit", settings["desmume2015_cpu_mode"])
            assertEquals("256x192", settings["desmume2015_internal_resolution"])
        }
        assertEquals("0", profiles.getValue(PerformanceProfile.QUALITY)["desmume2015_frameskip"])
        assertEquals("0", profiles.getValue(PerformanceProfile.BALANCED)["desmume2015_frameskip"])
        assertEquals("2", profiles.getValue(PerformanceProfile.PERFORMANCE)["desmume2015_frameskip"])
    }

    @Test
    fun dsperateProfilesKeepJitAndFullFrameOutput() {
        PerformanceProfile.entries.forEach { profile ->
            val settings =
                PerformanceProfileManager.getCoreOverridesForProfile(
                    profile,
                    SystemID.NDS,
                    CoreID.DSPERATE,
                ).associate { it.key to it.value }
            assertEquals("enabled", settings["dsperate_jit"])
            assertEquals("disabled", settings["dsperate_frameskip"])
            assertEquals("empty", settings["dsperate_slot2"])
            assertTrue(settings.keys.none { it.contains("bezel") })
        }
    }

    @Test
    fun alternativeProfilesKeepFullFramesAndPortableRenderers() {
        PerformanceProfile.entries.forEach { profile ->
            fun settings(
                core: CoreID,
                system: SystemID,
            ) = PerformanceProfileManager.getCoreOverridesForProfile(profile, system, core)
                .associate { it.key to it.value }

            val gba = settings(CoreID.GPSP, SystemID.GBA)
            assertEquals("enabled", gba["gpsp_drc"])
            assertEquals("disabled", gba["gpsp_frameskip"])
            assertEquals(
                if (profile.isQuality) "enabled" else "disabled",
                gba["gpsp_color_correction"],
            )

            val n64 = settings(CoreID.PARALLEL_N64, SystemID.N64)
            assertEquals("rice", n64["parallel-n64-gfxplugin"])
            assertEquals("dynamic_recompiler", n64["parallel-n64-cpucore"])
            assertEquals(
                when (profile) {
                    PerformanceProfile.MAX_QUALITY -> "960x720"
                    PerformanceProfile.QUALITY -> "640x480"
                    else -> "320x240"
                },
                n64["parallel-n64-screensize"],
            )

            val psx = settings(CoreID.SWANSTATION, SystemID.PSX)
            assertEquals("Recompiler", psx["swanstation_CPU_ExecutionMode"])
            assertEquals("Software", psx["swanstation_GPU_Renderer"])
            assertEquals("1", psx["swanstation_GPU_ResolutionScale"])
            assertEquals("false", psx["swanstation_GPU_PGXPEnable"])

            val dos = settings(CoreID.DOSBOX_PURE, SystemID.DOS)
            assertEquals(mapOf("dosbox_pure_cycles" to "auto"), dos)
        }
    }

    @Test
    fun manualCoreChoiceWinsOverEveryProfileWithoutChangingUnrelatedDefaults() {
        PerformanceProfile.entries.forEach { profile ->
            val defaults = listOf(CoreVariable("pcsx_rearmed_drc", "disabled"), CoreVariable("input", "dualshock"))
            val budget =
                PerformanceProfileManager.getCoreOverridesForProfile(
                    profile,
                    SystemID.PSX,
                    CoreID.PCSX_REARMED,
                )
            val manual = listOf(CoreVariable("pcsx_rearmed_neon_enhancement_enable", "disabled"))
            val merged =
                CoreVariablesManager.mergeCoreOptions(
                    defaults,
                    budget,
                    manual,
                ).associate { it.key to it.value }
            assertEquals("enabled", merged["pcsx_rearmed_drc"])
            assertEquals("disabled", merged["pcsx_rearmed_neon_enhancement_enable"])
            assertEquals("dualshock", merged["input"])
        }
    }

    @Test
    fun fiveProfilesKeepLegacyStorageAndOrdinalContracts() {
        assertEquals(listOf("quality", "balanced", "performance"), PerformanceProfile.entries.take(3).map { it.prefValue })
        assertEquals(listOf(0, 1, 2), listOf(PerformanceProfile.QUALITY.ordinal, PerformanceProfile.BALANCED.ordinal, PerformanceProfile.PERFORMANCE.ordinal))
        assertEquals(listOf("quality_max", "quality", "balanced", "performance", "performance_max"), PerformanceProfile.displayOrder.map { it.prefValue })
        PerformanceProfile.entries.forEach { profile ->
            assertEquals(profile, PerformanceProfile.fromPrefValue(profile.prefValue))
            assertEquals(profile, GamePreferencePolicy.parseProfile(profile.prefValue))
        }
        assertEquals(PerformanceProfile.BALANCED, PerformanceProfile.fromPrefValue("unknown"))
        assertEquals(null, GamePreferencePolicy.parseProfile("unknown"))
        assertTrue(PerformanceProfile.MAX_QUALITY.isQuality)
        assertTrue(PerformanceProfile.MAX_PERFORMANCE.isPerformance)
        assertTrue(!PerformanceProfile.BALANCED.isQuality && !PerformanceProfile.BALANCED.isPerformance)
    }

    @Test
    fun balancedIsNativeAndQualityProfilesSpendReal3dWork() {
        fun get(profile: PerformanceProfile, core: CoreID) =
            PerformanceProfileManager.getCoreOverridesForProfile(profile, SystemID.N64, core)
                .associate { it.key to it.value }
        val order = PerformanceProfile.displayOrder
        assertEquals(listOf("960x720", "640x480", "320x240", "320x240", "320x240"),
            order.map { get(it, CoreID.MUPEN64_PLUS_NEXT)["mupen64plus-43screensize"] })
        assertEquals(listOf("1440x816", "960x544", "480x272", "480x272", "480x272"),
            order.map { get(it, CoreID.PPSSPP)["ppsspp_internal_resolution"] })
        assertEquals("disabled", get(PerformanceProfile.BALANCED, CoreID.PCSX_REARMED)["pcsx_rearmed_neon_enhancement_enable"])
        listOf(PerformanceProfile.MAX_QUALITY, PerformanceProfile.QUALITY).forEach {
            assertEquals("enabled", get(it, CoreID.PCSX_REARMED)["pcsx_rearmed_neon_enhancement_enable"])
        }
        assertEquals("gaussian", get(PerformanceProfile.BALANCED, CoreID.SNES9X)["snes9x_audio_interpolation"])
        assertEquals("gaussian", get(PerformanceProfile.BALANCED, CoreID.PCSX_REARMED)["pcsx_rearmed_spu_interpolation"])
        assertEquals("High", get(PerformanceProfile.BALANCED, CoreID.PPSSPP)["ppsspp_spline_quality"])
        assertEquals("mame (ym2612)", get(PerformanceProfile.BALANCED, CoreID.GENESIS_PLUS_GX)["genesis_plus_gx_ym2612"])
        assertEquals("disabled", get(PerformanceProfile.BALANCED, CoreID.GENESIS_PLUS_GX)["genesis_plus_gx_audio_filter"])
    }

    @Test
    fun nativeAndQualityRestoreN64EffectsOverArm32DefaultsWhileFastProfilesRetainLegacyTradeoff() {
        val arm32Defaults = listOf(
            CoreVariable("mupen64plus-cpucore", "cached_interpreter"),
            CoreVariable("mupen64plus-EnableFBEmulation", "False"),
            CoreVariable("mupen64plus-EnableCopyColorToRDRAM", "Off"),
            CoreVariable("mupen64plus-EnableCopyDepthToRDRAM", "Off"),
        )
        PerformanceProfile.entries.forEach { profile ->
            val budget = PerformanceProfileManager.getCoreOverridesForProfile(profile, SystemID.N64, CoreID.MUPEN64_PLUS_NEXT)
            val merged = CoreVariablesManager.mergeCoreOptions(arm32Defaults, budget, emptyList()).associate { it.key to it.value }
            assertEquals("dynamic_recompiler", merged["mupen64plus-cpucore"])
            assertEquals(if (profile.isPerformance) "False" else "True", merged["mupen64plus-EnableFBEmulation"])
            assertEquals(if (profile.isPerformance) "Off" else "Async", merged["mupen64plus-EnableCopyColorToRDRAM"])
            assertEquals(if (profile.isPerformance) "Off" else "Software", merged["mupen64plus-EnableCopyDepthToRDRAM"])
            val manual = listOf(CoreVariable("mupen64plus-EnableCopyColorToRDRAM", "Sync"))
            val customized = CoreVariablesManager.mergeCoreOptions(arm32Defaults, budget, manual).associate { it.key to it.value }
            assertEquals("Sync", customized["mupen64plus-EnableCopyColorToRDRAM"])
        }
    }

    @Test
    fun extremeProfilesDoNotEnableCompatibilityHacksOrInventDsperateResolution() {
        PerformanceProfile.entries.forEach { profile ->
            fun get(core: CoreID) = PerformanceProfileManager.getCoreOverridesForProfile(profile, SystemID.NDS, core)
                .associate { it.key to it.value }
            val psp = get(CoreID.PPSSPP)
            assertEquals("disabled", psp["ppsspp_lazy_texture_caching"])
            assertTrue(psp.keys.none { it.contains("frameskip") || it.contains("cpu_clock") || it.contains("skip_buffer") || it.contains("gpu_readback") })
            assertEquals("disabled", get(CoreID.PCSX_REARMED)["pcsx_rearmed_neon_enhancement_no_main"])
            assertEquals(setOf("dsperate_jit", "dsperate_frameskip", "dsperate_slot2"), get(CoreID.DSPERATE).keys)
            assertEquals("disabled", get(CoreID.NOODS)["noods_arm7Hle"])
            assertEquals(if (profile.isQuality) "enabled" else "disabled", get(CoreID.NOODS)["noods_highRes3D"])
            assertTrue(get(CoreID.DESMUME_2015).keys.all { it.startsWith("desmume2015_") })
        }
    }

    @Test
    fun profilesNeverOverrideConfigurableBezelForAnyCore() {
        PerformanceProfile.entries.forEach { profile ->
            CoreID.entries.forEach { core ->
                val settings = PerformanceProfileManager.getCoreOverridesForProfile(profile, SystemID.NDS, core)
                assertTrue(settings.none { it.key.contains("bezel", ignoreCase = true) })
                assertEquals(settings.size, settings.map { it.key }.toSet().size)
            }
        }
    }
}
