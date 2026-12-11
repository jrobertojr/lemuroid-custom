package com.swordfish.lemuroid.app.shared.covers

import java.io.ByteArrayInputStream
import org.junit.Assert.*
import org.junit.Test

class BundledArtworkIndexTest {
    @Test fun compactNamesKeepAccentsAndRejectPaths() {
        val bytes = "Pokémon (USA).png\n../../outside.png\nfolder/game.png\nfile.txt\nZelda.png\n".toByteArray(Charsets.UTF_8)
        assertEquals(listOf("Pokémon (USA).png", "Zelda.png"),
            CoverFallbackInterceptor.readBundledArtworkIndex(ByteArrayInputStream(bytes)))
    }

    @Test fun oversizedSnapshotIsRejectedInsteadOfUsingPartialIndex() {
        val bytes = ("x".repeat(1024) + "\n").repeat(2100).toByteArray()
        assertTrue(CoverFallbackInterceptor.readBundledArtworkIndex(ByteArrayInputStream(bytes)).isEmpty())
    }

    @Test fun indexMatchingDoesNotBorrowDifferentSequel() {
        assertNull(CoverFallbackInterceptor.findBestMatchingFilename(
            listOf("Mega Man (USA).png", "Mega Man 10 (USA).png"), listOf("Mega Man X")))
        assertEquals("Pokémon Red (USA).png", CoverFallbackInterceptor.findBestMatchingFilename(
            listOf("Pokémon Red (USA).png"), listOf("Pokemon Red")))
    }
}
