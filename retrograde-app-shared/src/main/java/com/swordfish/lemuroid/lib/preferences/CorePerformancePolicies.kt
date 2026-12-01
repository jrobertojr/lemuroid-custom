package com.swordfish.lemuroid.lib.preferences

import com.swordfish.lemuroid.lib.core.CoreVariable
import com.swordfish.lemuroid.lib.library.CoreID

/** Core-side work budgets; manual options are merged afterwards by CoreVariablesManager. */
internal object CorePerformancePolicies {
    fun options(
        profile: PerformanceProfile,
        core: CoreID,
    ): List<CoreVariable>? {
        val quality = profile.isQuality
        val performance = profile.isPerformance
        return when (core) {
            CoreID.PCSX_REARMED ->
                listOf(
                    // Interpreter mode costs CPU without improving the rendered image.
                    CoreVariable("pcsx_rearmed_drc", "enabled"),
                    CoreVariable("pcsx_rearmed_neon_enhancement_enable", if (quality) "enabled" else "disabled"),
                    CoreVariable("pcsx_rearmed_neon_enhancement_no_main", "disabled"),
                    CoreVariable("pcsx_rearmed_spu_interpolation", when (profile) {
                        PerformanceProfile.MAX_PERFORMANCE -> "off"
                        PerformanceProfile.PERFORMANCE -> "simple"
                        else -> "gaussian"
                    }),
                    CoreVariable("pcsx_rearmed_spu_reverb", if (performance) "disabled" else "enabled"),
                    CoreVariable("pcsx_rearmed_dithering", if (performance) "disabled" else "enabled"),
                )
            CoreID.MUPEN64_PLUS_NEXT ->
                listOf(
                    CoreVariable("mupen64plus-cpucore", "dynamic_recompiler"),
                    CoreVariable("mupen64plus-43screensize", when (profile) {
                        PerformanceProfile.MAX_QUALITY -> "960x720"
                        PerformanceProfile.QUALITY -> "640x480"
                        else -> "320x240"
                    }),
                    CoreVariable("mupen64plus-EnableShadersStorage", "True"),
                    CoreVariable("mupen64plus-BilinearMode", if (performance) "standard" else "3point"),
                    CoreVariable("mupen64plus-HybridFilter", if (quality) "True" else "False"),
                    CoreVariable("mupen64plus-EnableLODEmulation", if (performance) "False" else "True"),
                    CoreVariable("mupen64plus-MultiSampling", "0"),
                    CoreVariable("mupen64plus-txFilterMode", "None"),
                    CoreVariable("mupen64plus-txEnhancementMode", "None"),
                ) + if (!performance) {
                    // The app's ARM32 defaults disable these effects for speed. Native/fidelity
                    // profiles restore the GLES3 core defaults; fast profiles retain that legacy
                    // tradeoff. Async is supported by this Mupen64Plus-Next GLES3 build.
                    listOf(
                        CoreVariable("mupen64plus-EnableFBEmulation", "True"),
                        CoreVariable("mupen64plus-EnableCopyColorToRDRAM", "Async"),
                        CoreVariable("mupen64plus-EnableCopyDepthToRDRAM", "Software"),
                    )
                } else {
                    emptyList()
                }
            CoreID.PPSSPP ->
                listOf(
                    CoreVariable("ppsspp_cpu_core", "JIT"),
                    CoreVariable("ppsspp_internal_resolution", when (profile) {
                        PerformanceProfile.MAX_QUALITY -> "1440x816"
                        PerformanceProfile.QUALITY -> "960x544"
                        else -> "480x272"
                    }),
                    CoreVariable("ppsspp_gpu_hardware_transform", "enabled"),
                    // Lazy caching may corrupt text; even the fastest preset preserves compatibility.
                    CoreVariable("ppsspp_lazy_texture_caching", "disabled"),
                    CoreVariable("ppsspp_texture_scaling_level", "disabled"),
                    CoreVariable(
                        "ppsspp_spline_quality",
                        when (profile) {
                            PerformanceProfile.MAX_QUALITY, PerformanceProfile.QUALITY, PerformanceProfile.BALANCED -> "High"
                            PerformanceProfile.PERFORMANCE, PerformanceProfile.MAX_PERFORMANCE -> "Low"
                        },
                    ),
                    // Never skip framebuffer effects/readbacks or alter the emulated clock automatically.
                    CoreVariable("ppsspp_io_timing_method", "Fast"),
                )
            CoreID.GENESIS_PLUS_GX ->
                listOf(
                    CoreVariable("genesis_plus_gx_ym2612", if (quality) "nuked (ym2612)" else "mame (ym2612)"),
                    CoreVariable("genesis_plus_gx_ym2413_core", if (quality) "nuked" else "mame"),
                    CoreVariable("genesis_plus_gx_audio_filter", if (quality) "low-pass" else "disabled"),
                    CoreVariable("genesis_plus_gx_blargg_ntsc_filter", "disabled"),
                    CoreVariable("genesis_plus_gx_lcd_filter", "disabled"),
                )
            CoreID.SNES9X ->
                listOf(
                    CoreVariable(
                        "snes9x_audio_interpolation",
                        when (profile) {
                            PerformanceProfile.MAX_QUALITY, PerformanceProfile.QUALITY, PerformanceProfile.BALANCED -> "gaussian"
                            PerformanceProfile.PERFORMANCE, PerformanceProfile.MAX_PERFORMANCE -> "none"
                        },
                    ),
                    // Keep the core's high-resolution output for readable text/transparency.
                    CoreVariable("snes9x_blargg", "disabled"),
                )
            CoreID.FBNEO ->
                listOf(
                    // FM supports disabled/4-point only; the former "2-point" value was ignored.
                    CoreVariable("fbneo-fm-interpolation", if (performance) "disabled" else "4-point 3rd order"),
                    CoreVariable(
                        "fbneo-sample-interpolation",
                        when (profile) {
                            PerformanceProfile.MAX_QUALITY, PerformanceProfile.QUALITY -> "4-point 3rd order"
                            PerformanceProfile.BALANCED -> "2-point 1st order"
                            PerformanceProfile.PERFORMANCE, PerformanceProfile.MAX_PERFORMANCE -> "disabled"
                        },
                    ),
                )
            CoreID.MAME2003PLUS, CoreID.MAME_2003 -> {
                val prefix = if (core == CoreID.MAME2003PLUS) "mame2003-plus" else "mame2003"
                listOf(
                    CoreVariable(
                        "${prefix}_sample_rate",
                        when (profile) {
                            PerformanceProfile.MAX_QUALITY, PerformanceProfile.QUALITY -> "48000"
                            PerformanceProfile.BALANCED -> "44100"
                            PerformanceProfile.PERFORMANCE, PerformanceProfile.MAX_PERFORMANCE -> "22050"
                        },
                    ),
                )
            }
            else -> null
        }
    }
}
