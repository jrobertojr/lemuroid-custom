package com.swordfish.lemuroid.lib.storage

import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ExternalDirectoryPolicyTest {
    @get:Rule val temporary = TemporaryFolder()
    @Test fun unavailableExternalStorageNeverCreatesRelativeSaveFolder() {
        assertThrows(IOException::class.java) { requireExternalAppDirectory(null, "saves") }
    }
    @Test fun occupiedDirectoryPathFailsExplicitly() {
        temporary.newFile("states")
        assertThrows(IOException::class.java) { requireExternalAppDirectory(temporary.root, "states") }
    }
    @Test fun validDirectoryKeepsExistingSaveFiles() {
        val folder = requireExternalAppDirectory(temporary.root, "saves")
        val save = File(folder, "game.srm").apply { writeBytes(byteArrayOf(8)) }
        assertEquals(folder, requireExternalAppDirectory(temporary.root, "saves"))
        assertArrayEquals(byteArrayOf(8), save.readBytes())
    }
}
