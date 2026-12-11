package com.swordfish.lemuroid.lib.library

import android.os.Build
import android.os.Process

/** Device ABI lists include both bitnesses; native libraries must match the running process. */
object CoreCompatibility {
    fun processAbis(): Set<String> =
        (if (Process.is64Bit()) Build.SUPPORTED_64_BIT_ABIS else Build.SUPPORTED_32_BIT_ABIS).toSet()

    fun supports(config: SystemCoreConfig, processAbis: Set<String> = processAbis()): Boolean =
        config.supportedOnlyArchitectures?.any { it in processAbis } ?: true

    fun selectionLabel(config: SystemCoreConfig): String = config.coreID.coreDisplayName +
        if (supports(config)) "" else if (config.coreID.isIsolatedArm32Experimental()) {
            " (indisponível neste processo; requer ARM32)"
        } else " (indisponível neste processo)"
}

/** Keep experimental SRAM/native cards away from the player's existing shared save. No implicit import. */
fun CoreID.saveNamespace(): String? =
    if (isIsolatedArm32Experimental()) coreName else null

fun CoreID.isIsolatedArm32Experimental(): Boolean =
    this == CoreID.PS1_ARM32_EXPERIMENTAL || this == CoreID.N64_ARM32_EXPERIMENTAL
