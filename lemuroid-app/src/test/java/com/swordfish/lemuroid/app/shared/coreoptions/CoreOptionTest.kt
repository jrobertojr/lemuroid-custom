package com.swordfish.lemuroid.app.shared.coreoptions

import com.swordfish.lemuroid.lib.core.CoreVariable
import com.swordfish.lemuroid.lib.library.ExposedSetting
import org.junit.Assert.*
import org.junit.Test

class CoreOptionTest {
    @Test fun onlyFrontendGraphicsApisAreOffered() {
        val raw = CoreOption(CoreVariable("duckstation_GPU.Renderer", "Software"), "Renderer", listOf("Auto", "Vulkan", "OpenGL", "Software", "D3D11"))
        assertEquals(listOf("Auto", "OpenGL", "Software"), raw.forSupportedFrontend()!!.optionValues)
        assertEquals(raw.optionValues.size, 5)
    }

    @Test fun otherCoreOptionsKeepTheirOriginalValues() {
        val raw = CoreOption(CoreVariable("resolution", "1"), "Resolution", listOf("1", "2", "4"))
        assertEquals(raw, raw.forSupportedFrontend())
    }

    @Test fun resetSnapshotUsesTheEffectiveProfileDefaultInsteadOfCurrentManualValue() {
        val raw = CoreOption(CoreVariable("scale", "4"), "Scale", listOf("1", "2", "4"))
        val option = LemuroidCoreOption(ExposedSetting("scale", 0), raw, "CORE", "extra_CORE__scale", "2")
        assertEquals("4", option.getCurrentValue())
        assertEquals("2", option.resetSnapshot().getCurrentValue())
        assertEquals("extra_CORE__scale", option.resetSnapshot().getStorageName())
    }
    @Test fun translationsCannotHideNewNativeOptionValues() {
        val raw = CoreOption(CoreVariable("scale", "2"), "Scale", listOf("1", "2", "4"))
        val option = LemuroidCoreOption(ExposedSetting("scale", 0, arrayListOf(ExposedSetting.Value("1", 0))), raw)
        assertEquals(listOf("1", "2", "4"), option.getEntriesValues())
        assertEquals(1, option.getCurrentIndex())
    }
}
