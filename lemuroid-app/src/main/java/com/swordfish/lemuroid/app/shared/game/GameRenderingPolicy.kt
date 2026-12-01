package com.swordfish.lemuroid.app.shared.game

import com.swordfish.lemuroid.app.shared.settings.HDModeQuality
import com.swordfish.lemuroid.lib.preferences.PerformanceProfile

/** Presentation only: never changes emulation speed, aspect ratio, borders or core choice. */
data class GameRenderingPolicy(
    val hdMode: Boolean,
    val hdQuality: HDModeQuality,
    val screenFilter: String,
) {
    companion object {
        fun forProfile(profile: PerformanceProfile): GameRenderingPolicy = when (profile) {
            PerformanceProfile.MAX_PERFORMANCE,
            PerformanceProfile.PERFORMANCE -> GameRenderingPolicy(false, HDModeQuality.LOW, "smooth")
            PerformanceProfile.BALANCED -> GameRenderingPolicy(false, HDModeQuality.LOW, "sharp")
            PerformanceProfile.QUALITY -> GameRenderingPolicy(true, HDModeQuality.MEDIUM, "sharp")
            PerformanceProfile.MAX_QUALITY -> GameRenderingPolicy(true, HDModeQuality.HIGH, "sharp")
        }
    }
}
