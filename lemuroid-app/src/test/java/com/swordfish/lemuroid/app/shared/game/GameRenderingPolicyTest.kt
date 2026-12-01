package com.swordfish.lemuroid.app.shared.game

import com.swordfish.lemuroid.app.shared.settings.HDModeQuality
import com.swordfish.lemuroid.lib.preferences.PerformanceProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameRenderingPolicyTest {
    @Test
    fun balancedKeepsNativePixelsWithoutHdOrCrtFallback() {
        val policy = GameRenderingPolicy.forProfile(PerformanceProfile.BALANCED)
        assertFalse(policy.hdMode)
        assertEquals("sharp", policy.screenFilter)
    }

    @Test
    fun fastProfilesKeepSimpleShaderWithoutHd() {
        listOf(PerformanceProfile.PERFORMANCE, PerformanceProfile.MAX_PERFORMANCE).forEach {
            val policy = GameRenderingPolicy.forProfile(it)
            assertFalse(policy.hdMode)
            assertEquals("smooth", policy.screenFilter)
        }
    }

    @Test
    fun qualityProfilesHaveDistinctExistingHdShaderLevels() {
        val quality = GameRenderingPolicy.forProfile(PerformanceProfile.QUALITY)
        val maximum = GameRenderingPolicy.forProfile(PerformanceProfile.MAX_QUALITY)
        assertTrue(quality.hdMode)
        assertTrue(maximum.hdMode)
        assertEquals(HDModeQuality.MEDIUM, quality.hdQuality)
        assertEquals(HDModeQuality.HIGH, maximum.hdQuality)
    }
}
