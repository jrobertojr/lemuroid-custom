package com.swordfish.lemuroid.lib.library

import com.swordfish.lemuroid.lib.core.CoreVariable
import com.swordfish.lemuroid.lib.preferences.PerformanceProfile

/** Experimental SwanStation derivative. Never promoted automatically or matched to official netplay. */
object Ps1Arm32CoreConfig {
    fun forSystem(system: GameSystem): List<SystemCoreConfig> {
        if (system.id != SystemID.PSX) return emptyList()
        val baseline = system.systemCoreConfigs.first()
        return listOf(SystemCoreConfig(
            coreID = CoreID.PS1_ARM32_EXPERIMENTAL,
            controllerConfigs = HashMap(baseline.controllerConfigs.mapValues { (_, controllers) ->
                ArrayList(controllers.map { controller ->
                    val analog = controller.name == "dualshock"
                    controller.copy(libretroId = if (analog) 261 else 1,
                        libretroDescriptor = if (analog) "Analog Controller (DualShock)" else "Digital Controller (Gamepad)")
                })
            }),
            statesVersion = 1,
            rumbleSupported = true,
            skipDuplicateFrames = false,
            supportsLibretroVFS = true,
            requiredBIOSFiles = listOf("scph5501.bin"),
            supportedOnlyArchitectures = setOf("armeabi-v7a"),
        ))
    }

    fun profileOptions(profile: PerformanceProfile): List<CoreVariable> = listOf(
        CoreVariable("swanstation_CPU_ExecutionMode", "Recompiler"),
        CoreVariable("swanstation_GPU_Renderer", "OpenGL"),
        CoreVariable("swanstation_GPU_ResolutionScale", when (profile) {
            PerformanceProfile.MAX_QUALITY -> "3"
            PerformanceProfile.QUALITY -> "2"
            else -> "1"
        }),
        CoreVariable("swanstation_GPU_PGXPEnable", "false"),
        CoreVariable("swanstation_GPU_WidescreenHack", "false"),
        CoreVariable("swanstation_Display_AspectRatio", "4:3"),
        CoreVariable("swanstation_CPU_Overclock", "100"),
    )
}
