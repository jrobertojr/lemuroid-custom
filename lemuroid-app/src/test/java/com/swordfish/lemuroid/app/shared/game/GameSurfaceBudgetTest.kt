package com.swordfish.lemuroid.app.shared.game

import com.swordfish.lemuroid.lib.library.CoreID
import com.swordfish.lemuroid.lib.preferences.PerformanceProfile
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class GameSurfaceBudgetTest {
    @Test fun keepsHardwareCoresAndDsLayoutsOutsideTheSurfaceExperiment() {
        listOf(CoreID.PPSSPP, CoreID.MUPEN64_PLUS_NEXT, CoreID.PARALLEL_N64,
            CoreID.CITRA, CoreID.SWANSTATION, CoreID.NOODS, CoreID.DSPERATE,
            CoreID.DESMUME, CoreID.DESMUME_2015, CoreID.MELONDS).forEach {
            assertFalse(GameSurfaceBudget.supports(PerformanceProfile.MAX_PERFORMANCE, it))
        }
        PerformanceProfile.entries.filter { it != PerformanceProfile.MAX_PERFORMANCE }.forEach {
            assertFalse(GameSurfaceBudget.supports(it, CoreID.SNES9X))
        }
        assertTrue(GameSurfaceBudget.supports(PerformanceProfile.MAX_PERFORMANCE, CoreID.SNES9X))
    }

    @Test fun limits4kAndPortraitFillWithoutUpscalingOrChangingAspectBeyondPixelRounding() {
        assertEquals(1280 to 720, GameSurfaceBudget.bufferSize(3840, 2160))
        assertEquals(576 to 1280, GameSurfaceBudget.bufferSize(1080, 2400))
        assertEquals(320 to 240, GameSurfaceBudget.bufferSize(320, 240))
        listOf(1920 to 1080, 2400 to 1080, 1080 to 2127, 1280 to 720, 503 to 937).forEach { (w,h) ->
            val (bw,bh) = GameSurfaceBudget.bufferSize(w,h)
            assertTrue(bw <= w && bh <= h)
            assertTrue(bw.toLong() * bh <= 1280L * 720)
            assertTrue(abs(bw.toDouble() / bh - w.toDouble() / h) <= 1.0 / bh)
        }
    }
}
