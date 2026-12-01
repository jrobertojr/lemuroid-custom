package com.swordfish.lemuroid.app.shared.game

import com.swordfish.lemuroid.lib.library.CoreID
import com.swordfish.lemuroid.lib.preferences.PerformanceProfile
import com.swordfish.libretrodroid.GLRetroView
import timber.log.Timber
import kotlin.math.min
import kotlin.math.roundToInt

/** Reduces final GPU fill only; never changes emulated video modes, clocks or input coordinates. */
internal object GameSurfaceBudget {
    // Software-only cores. Hardware framebuffers and DS touch/layouts need separate device validation.
    private val softwareCores = setOf(
        CoreID.FCEUMM, CoreID.QUICKNES, CoreID.NESTOPIA, CoreID.MESEN,
        CoreID.SNES9X, CoreID.SNES9X_2005_PLUS, CoreID.SNES9X_2010, CoreID.MESEN_S,
        CoreID.GENESIS_PLUS_GX, CoreID.PICODRIVE, CoreID.GEARSYSTEM,
        CoreID.GAMBATTE, CoreID.SAMEBOY, CoreID.MGBA, CoreID.GPSP, CoreID.VBA_NEXT,
    )

    fun supports(profile: PerformanceProfile, core: CoreID): Boolean =
        profile == PerformanceProfile.MAX_PERFORMANCE && core in softwareCores

    /** The layout, Compose controls and bezels keep their full display resolution. */
    fun attach(view: GLRetroView, profile: PerformanceProfile, core: CoreID) {
        if (!supports(profile, core)) return
        var previous: Pair<Int, Int>? = null
        fun update() {
            if (view.width <= 0 || view.height <= 0) return
            val size = bufferSize(view.width, view.height)
            if (size == previous) return
            previous = size
            if (size.first == view.width && size.second == view.height) {
                view.holder.setSizeFromLayout()
            } else {
                view.holder.setFixedSize(size.first, size.second)
            }
            Timber.i("Game output budget: core=%s profile=%s view=%dx%d buffer=%dx%d",
                core.coreName, profile.prefValue, view.width, view.height, size.first, size.second)
        }
        view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> update() }
        update()
    }

    /** Preserve aspect ratio to pixel rounding, and never enlarge a smaller surface. */
    fun bufferSize(width: Int, height: Int): Pair<Int, Int> {
        require(width > 0 && height > 0)
        val maxWidth = if (width >= height) 1280 else 720
        val maxHeight = if (width >= height) 720 else 1280
        val scale = min(1.0, min(maxWidth.toDouble() / width, maxHeight.toDouble() / height))
        return (width * scale).roundToInt().coerceAtLeast(1) to
            (height * scale).roundToInt().coerceAtLeast(1)
    }
}
