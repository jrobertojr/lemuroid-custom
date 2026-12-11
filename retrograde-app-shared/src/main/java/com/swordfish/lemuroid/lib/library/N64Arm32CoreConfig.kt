package com.swordfish.lemuroid.lib.library

import com.swordfish.lemuroid.lib.core.CoreVariable
import com.swordfish.lemuroid.lib.preferences.PerformanceProfile

/** Pinned Next/GLideN64 derivative; optional and never promoted by automatic selection. */
object N64Arm32CoreConfig {
    fun forSystem(system: GameSystem): List<SystemCoreConfig> {
        if (system.id != SystemID.N64) return emptyList()
        val baseline = system.systemCoreConfigs.first()
        return listOf(SystemCoreConfig(
            coreID = CoreID.N64_ARM32_EXPERIMENTAL,
            controllerConfigs = baseline.controllerConfigs,
            exposedSettings = baseline.exposedSettings,
            statesVersion = 1,
            rumbleSupported = true,
            skipDuplicateFrames = false,
            supportedOnlyArchitectures = setOf("armeabi-v7a"),
        ))
    }

    // The three native presets deliberately share fidelity settings until a safe difference
    // has been measured. Upscaling is a presentation option, not a fidelity/performance claim.
    fun profileOptions(profile: PerformanceProfile): List<CoreVariable> = listOf(
        CoreVariable("mupen64plus-cpucore", "dynamic_recompiler"),
        CoreVariable("mupen64plus-rdp-plugin", "gliden64"),
        CoreVariable("mupen64plus-rsp-plugin", "hle"),
        CoreVariable("mupen64plus-43screensize", when (profile) {
            PerformanceProfile.MAX_QUALITY -> "960x720"
            PerformanceProfile.QUALITY -> "640x480"
            else -> "320x240"
        }),
        CoreVariable("mupen64plus-aspect", "4:3"),
        CoreVariable("mupen64plus-EnableFBEmulation", "True"),
        CoreVariable("mupen64plus-EnableCopyColorToRDRAM", "Async"),
        CoreVariable("mupen64plus-EnableCopyDepthToRDRAM", "Software"),
        CoreVariable("mupen64plus-EnableLODEmulation", "True"),
        CoreVariable("mupen64plus-BilinearMode", "3point"),
        CoreVariable("mupen64plus-HybridFilter", "False"),
        CoreVariable("mupen64plus-MultiSampling", "0"),
        CoreVariable("mupen64plus-ThreadedRenderer", "False"),
        CoreVariable("mupen64plus-txFilterMode", "None"),
        CoreVariable("mupen64plus-txEnhancementMode", "None"),
    )
}
