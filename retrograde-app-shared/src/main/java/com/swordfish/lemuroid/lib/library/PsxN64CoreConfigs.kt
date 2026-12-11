package com.swordfish.lemuroid.lib.library

import com.swordfish.lemuroid.lib.R
import com.swordfish.lemuroid.lib.core.CoreVariable
import com.swordfish.lemuroid.lib.preferences.PerformanceProfile

/** Independent options and controller IDs: never inherit PCSX/Mupen-Next-specific settings. */
object PsxN64CoreConfigs {
    fun forSystem(system: GameSystem): List<SystemCoreConfig> {
        val baseline = system.systemCoreConfigs.first()
        val cores = when (system.id) {
            SystemID.PSX -> listOf(CoreID.BEETLE_PSX, CoreID.BEETLE_PSX_HW, CoreID.DUCKSTATION)
            SystemID.N64 -> listOf(CoreID.MUPEN64_PLUS_LEGACY)
            else -> return emptyList()
        }
        return cores.map { core ->
            val duck = core == CoreID.DUCKSTATION
            val psx = system.id == SystemID.PSX
            SystemCoreConfig(
                coreID = core,
                controllerConfigs = if (psx) {
                    HashMap(baseline.controllerConfigs.mapValues { (_, controllers) ->
                        ArrayList(controllers.map { controller ->
                            val analog = controller.name == "dualshock"
                            controller.copy(
                                libretroId = if (duck) { if (analog) 261 else 1 } else { if (analog) 517 else 257 },
                                libretroDescriptor = if (analog) "DualShock" else "Digital Controller",
                            )
                        })
                    })
                } else baseline.controllerConfigs,
                statesVersion = 1,
                rumbleSupported = true,
                skipDuplicateFrames = false,
                // DuckStation reads physical cached files. Beetle uses the frontend VFS for discs.
                supportsLibretroVFS = psx && !duck,
                regionalBIOSFiles = if (psx && !duck) mapOf(
                    "Japan" to "scph5500.bin", "USA" to "scph5501.bin", "Europe" to "scph5502.bin",
                ) else emptyMap(),
                requiredBIOSFiles = if (duck) listOf("scph5501.bin") else emptyList(),
                defaultSettings = if (duck) listOf(
                    CoreVariable("duckstation_GPU.WidescreenHack", "true"),
                    CoreVariable("duckstation_Display.AspectRatio", "16:9"),
                ) else emptyList(),
                exposedSettings = if (duck) listOf(
                    ExposedSetting(
                        "duckstation_GPU.WidescreenHack", R.string.setting_psx_widescreen_hack,
                        arrayListOf(
                            ExposedSetting.Value("true", R.string.value_psx_widescreen_enabled),
                            ExposedSetting.Value("false", R.string.value_psx_widescreen_disabled),
                        ),
                    ),
                    ExposedSetting("duckstation_Display.AspectRatio", R.string.setting_psx_aspect_ratio),
                ) else emptyList(),
            )
        }
    }

    fun profileOptions(profile: PerformanceProfile, core: CoreID): List<CoreVariable>? = when (core) {
        CoreID.PS1_ARM32_EXPERIMENTAL -> Ps1Arm32CoreConfig.profileOptions(profile)
        CoreID.N64_ARM32_EXPERIMENTAL -> N64Arm32CoreConfig.profileOptions(profile)
        CoreID.DUCKSTATION -> listOf(
            CoreVariable("duckstation_CPU.ExecutionMode", "Recompiler"),
            CoreVariable("duckstation_GPU.Renderer", "Software"),
            CoreVariable("duckstation_GPU.ResolutionScale", "1"),
            CoreVariable("duckstation_GPU.UseThread", "true"),
            CoreVariable("duckstation_GPU.PGXPEnable", "false"),
        )
        CoreID.BEETLE_PSX, CoreID.BEETLE_PSX_HW -> {
            val prefix = if (core == CoreID.BEETLE_PSX_HW) "beetle_psx_hw_" else "beetle_psx_"
            val resolution = if (core == CoreID.BEETLE_PSX_HW) when (profile) {
                PerformanceProfile.MAX_QUALITY -> "4x"
                PerformanceProfile.QUALITY -> "2x"
                else -> "1x(native)"
            } else "1x(native)"
            listOf(CoreVariable(prefix + "internal_resolution", resolution)) +
                if (core == CoreID.BEETLE_PSX_HW) listOf(CoreVariable(prefix + "renderer", "hardware_gl")) else emptyList()
        }
        CoreID.MUPEN64_PLUS_LEGACY -> listOf(
            CoreVariable("mupen64plus-43screensize", when (profile) {
                PerformanceProfile.MAX_QUALITY -> "960x720"
                PerformanceProfile.QUALITY -> "640x480"
                else -> "320x240"
            }),
            CoreVariable("mupen64plus-aspect", "4:3"),
            CoreVariable("mupen64plus-rspmode", "HLE"),
            CoreVariable("mupen64plus-MultiSampling", "0"),
            CoreVariable("mupen64plus-EnableFBEmulation", "True"),
            CoreVariable("mupen64plus-EnableCopyColorToRDRAM", "Async"),
            CoreVariable("mupen64plus-EnableCopyDepthToRDRAM", "Software"),
        )
        else -> null
    }
}
