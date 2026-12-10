package com.swordfish.lemuroid.lib.preferences

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

class RomFolderSelectionTest {
    @Test fun migratesTheLastNativeSelectionOverAStaleHarmonyCopyOnce() {
        val canonical = mutableMapOf<String, Any>("external_folder" to "old")
        val legacy = mutableMapOf<String, Any>("external_folder" to "selected")
        assertEquals("selected", selection(canonical, legacy).get())
        legacy["external_folder"] = "stale-process"
        assertEquals("selected", selection(canonical, legacy).get())
    }

    @Test fun sharedSelectionSurvivesRecreationAndLegacyChanges() {
        val canonical = mutableMapOf<String, Any>()
        val legacy = mutableMapOf<String, Any>()
        selection(canonical, legacy).save("content://usb/tree/games")
        legacy.clear()
        assertEquals("content://usb/tree/games", selection(canonical, legacy).get())
    }

    @Test fun noSelectionStaysAbsentEvenIfLegacyLaterResurfaces() {
        val canonical = mutableMapOf<String, Any>()
        val legacy = mutableMapOf<String, Any>()
        assertNull(selection(canonical, legacy).get())
        legacy["external_folder"] = "stale"
        assertNull(selection(canonical, legacy).get())
    }

    @Test fun retainsExistingSharedSelectionWhenLegacyIsEmpty() {
        assertEquals("shared", selection(mutableMapOf("external_folder" to "shared"), mutableMapOf()).get())
    }

    @Test fun failedDurableWriteDoesNotUpdateCompatibilityCopy() {
        val canonical = mutableMapOf<String, Any>()
        val legacy = mutableMapOf<String, Any>("external_folder" to "old")
        try {
            RomFolderSelection(prefs(canonical, false), prefs(legacy), "external_folder").save("new")
            fail("Expected failed commit")
        } catch (_: IllegalStateException) { }
        assertEquals("old", legacy["external_folder"])
    }

    @Test fun repeatedSameFolderSaveRemainsSelected() {
        val canonical = mutableMapOf<String, Any>()
        val legacy = mutableMapOf<String, Any>()
        repeat(2) { selection(canonical, legacy).save("same") }
        assertEquals("same", selection(canonical, legacy).get())
        assertTrue(legacy.isEmpty()) // Never rewrite a process-local compatibility map.
    }

    @Test fun resetMarkerDoesNotResurrectStaleLegacyDirectory() {
        val canonical = mutableMapOf<String, Any>(RomFolderPreferences.CANONICAL_MARKER to true)
        assertNull(selection(canonical, mutableMapOf("external_folder" to "old")).get())
    }

    @Test fun failedMigrationKeepsExistingDurableSelectionReadable() {
        val canonical = mutableMapOf<String, Any>()
        val legacy = mutableMapOf<String, Any>("external_folder" to "selected")
        assertEquals("selected", RomFolderSelection(prefs(canonical, false), prefs(legacy), "external_folder").get())
        assertTrue(canonical.isEmpty())
    }

    private fun selection(a: MutableMap<String, Any>, b: MutableMap<String, Any>) =
        RomFolderSelection(prefs(a), prefs(b), "external_folder")

    private fun prefs(values: MutableMap<String, Any>, commit: Boolean = true): SharedPreferences {
        val pending = mutableMapOf<String, Any?>()
        lateinit var editor: SharedPreferences.Editor
        editor = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences.Editor::class.java)) { _, method, args ->
            when (method.name) {
                "putString", "putBoolean" -> { pending[args!![0] as String] = args[1]; editor }
                "commit" -> {
                    if (commit) pending.forEach { (k, v) -> if (v == null) values.remove(k) else values[k] = v }
                    commit
                }
                else -> error(method.name)
            }
        } as SharedPreferences.Editor
        return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences::class.java)) { _, method, args ->
            when (method.name) {
                "getString", "getBoolean" -> values[args!![0]] ?: args[1]
                "edit" -> editor
                else -> error(method.name)
            }
        } as SharedPreferences
    }
}
