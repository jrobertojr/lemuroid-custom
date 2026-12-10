package com.swordfish.lemuroid.lib.core

import org.junit.Assert.*
import org.junit.Test

class CoreOptionsPersistenceTest {
    private fun key(core: String, variable: String, system: String = "psx") =
        CoreVariablesManager.computeSharedPreferenceKey(CoreVariablesManager.additionalStorageName(core, variable), system)

    @Test fun scopedOptionsOverrideLegacyDeterministically() {
        val saved = linkedMapOf<String, Any>(key("duck", "renderer") to "OpenGL", "cv_psx_renderer" to "Software")
        val read = CoreVariablesManager.readManualOptions(saved, "psx", "duck", listOf("renderer"))
        assertEquals(listOf(CoreVariable("renderer", "OpenGL")), read)
    }

    @Test fun anotherCoreOrSystemCannotLeakIntoTheSelection() {
        val saved = mapOf(key("duck", "renderer") to "OpenGL", key("swan", "renderer") to "Software", key("duck", "renderer", "other") to "wrong")
        assertEquals(listOf(CoreVariable("renderer", "OpenGL")), CoreVariablesManager.readManualOptions(saved, "psx", "duck", emptyList()))
        assertEquals(listOf(CoreVariable("renderer", "Software")), CoreVariablesManager.readManualOptions(saved, "psx", "swan", emptyList()))
    }

    @Test fun resetIgnoresLegacyOnlyForThatCoreAndRetainsNewChoices() {
        val saved = mapOf<String, Any>("cv_psx_renderer" to "legacy", CoreVariablesManager.computeLegacyResetKey("psx", "duck") to true, key("duck", "filter") to "sharp")
        assertEquals(listOf(CoreVariable("filter", "sharp")), CoreVariablesManager.readManualOptions(saved, "psx", "duck", listOf("renderer")))
        assertEquals(listOf(CoreVariable("renderer", "legacy")), CoreVariablesManager.readManualOptions(saved, "psx", "swan", listOf("renderer")))
    }

    @Test fun invalidStoredTypesAreIgnoredAndBooleanValuesKeepLegacyEncoding() {
        val saved = mapOf<String, Any>(key("duck", "thread") to true, key("duck", "invalid") to 42, key("duck", "") to "empty")
        assertEquals(listOf(CoreVariable("thread", "enabled")), CoreVariablesManager.readManualOptions(saved, "psx", "duck", emptyList()))
    }

    @Test fun manualGraphicsChoiceWinsOverAllProfileAndAppDefaults() {
        val saved = mapOf(key("duck", "renderer") to "OpenGL")
        val manual = CoreVariablesManager.readManualOptions(saved, "psx", "duck", emptyList())
        val merged = CoreVariablesManager.mergeCoreOptions(listOf(CoreVariable("renderer", "Auto")), listOf(CoreVariable("renderer", "Software")), manual)
        assertEquals(listOf(CoreVariable("renderer", "OpenGL")), merged)
    }
}
