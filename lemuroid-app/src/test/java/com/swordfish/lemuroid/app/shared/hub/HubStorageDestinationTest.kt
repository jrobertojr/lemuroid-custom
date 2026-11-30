package com.swordfish.lemuroid.app.shared.hub

import androidx.documentfile.provider.FakeDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class HubStorageDestinationTest {
    private val tree = "content://example/tree/volume%3ARoms"

    @Test fun recoversOnlyOneAccessibleLibraryTreeWithoutChangingIt() {
        val actual = recoverReadableRomTree(sequenceOf("$tree/document/a", "$tree/document/b")) { it == tree }
        assertEquals(tree, actual)
    }

    @Test fun inaccessibleOrAmbiguousLibraryCannotBecomeDownloadRoot() {
        assertNull(recoverReadableRomTree(sequenceOf("$tree/document/a")) { false })
        var checked = false
        assertNull(recoverReadableRomTree(sequenceOf("$tree/document/a", "content://example/tree/other/document/b")) {
            checked = true
            true
        })
        assertFalse(checked)
    }

    @Test fun legacyFilesAndPlainDocumentsCannotBecomeSafRoot() {
        assertNull(recoverReadableRomTree(sequenceOf("file:///tree/root/document/a", "content://example/document/a")) { true })
    }

    @Test fun failedCreationDoesNotReturnRoot() {
        val root = FakeDocument("Roms")
        val error = failure { requireWritableConsoleSubdirectory(root, "SNES") }
        assertTrue(error.message.orEmpty().contains("SNES"))
        assertEquals(1, root.createAttempts)
    }

    @Test fun returnsExistingCaseInsensitiveWritableDirectoryWithoutCreatingAnother() {
        val child = FakeDocument("sNeS")
        val root = FakeDocument("Roms", children = listOf(child))
        assertSame(child, requireWritableConsoleSubdirectory(root, "SNES"))
        assertEquals(0, root.createAttempts)
    }

    @Test fun collidingFileAndReadOnlyDirectoryNeverFallBackOrCreateDuplicate() {
        listOf(FakeDocument("SNES", directory = false), FakeDocument("SNES", writable = false)).forEach { child ->
            val root = FakeDocument("Roms", children = listOf(child))
            failure { requireWritableConsoleSubdirectory(root, "SNES") }
            assertEquals(0, root.createAttempts)
        }
    }

    @Test fun successfulCreationReturnsChildAndInvalidNamesDoNotTouchProvider() {
        val child = FakeDocument("SNES")
        val root = FakeDocument("Roms", created = child)
        assertSame(child, requireWritableConsoleSubdirectory(root, "SNES"))
        listOf("", ".", "..", "../SNES", "SNES/ROM", "SNES\\ROM").forEach { invalid ->
            failure { requireWritableConsoleSubdirectory(root, invalid) }
        }
        assertEquals(1, root.createAttempts)
    }

    @Test fun revokedPermissionProducesActionableDestinationError() {
        val root = FakeDocument("Roms", creationDenied = true)
        val error = failure { requireWritableConsoleSubdirectory(root, "SNES") }
        assertTrue(error.message.orEmpty().contains("SNES"))
        assertTrue(error.cause is SecurityException)
    }

    private fun failure(action: () -> Unit): IOException {
        try {
            action()
            fail("Expected an IOException")
        } catch (error: IOException) {
            return error
        }
        throw AssertionError("Unreachable")
    }

}
