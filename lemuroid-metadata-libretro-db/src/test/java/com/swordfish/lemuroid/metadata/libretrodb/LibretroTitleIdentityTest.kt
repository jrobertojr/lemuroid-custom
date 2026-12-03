package com.swordfish.lemuroid.metadata.libretrodb

import org.junit.Assert.*
import org.junit.Test

class LibretroTitleIdentityTest {
    @Test fun lettersAndSequelNumbersCannotDisappearBeforePresentationLookup() {
        val tokens = LibretroDBMetadataProvider.tokenizeTitle("Mega Man X")
        assertTrue(tokens.contains("x"))
        assertEquals(Int.MIN_VALUE, LibretroDBMetadataProvider.scoreCandidate(tokens, "Mega Man (USA)"))
        assertEquals(Int.MIN_VALUE, LibretroDBMetadataProvider.scoreCandidate(tokens, "Mega Man 10 (USA)"))
        assertTrue(LibretroDBMetadataProvider.scoreCandidate(tokens, "Mega Man X (USA)") > 0)
        val sequel = LibretroDBMetadataProvider.tokenizeTitle("Super Mario Bros 2")
        assertEquals(Int.MIN_VALUE, LibretroDBMetadataProvider.scoreCandidate(sequel, "Super Mario Bros. (USA)"))
        assertTrue(LibretroDBMetadataProvider.scoreCandidate(sequel, "Super Mario Bros. II (Europe)") > 0)
    }
}
