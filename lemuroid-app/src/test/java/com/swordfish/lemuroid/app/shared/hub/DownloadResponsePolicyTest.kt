package com.swordfish.lemuroid.app.shared.hub

import java.io.IOException
import org.junit.Assert.fail
import org.junit.Test

class DownloadResponsePolicyTest {
    private fun rejects(block: () -> Unit) {
        try { block(); fail("Expected an incomplete or invalid download to be rejected") } catch (_: IOException) { }
    }

    @Test fun fullBinaryDownloadsAllowMissingOrGenericMimeType() {
        requireCompleteDownloadResponse(200, null, null)
        requireCompleteDownloadResponse(200, null, "application/octet-stream")
        requireCompleteDownloadResponse(200, null, "application/zip")
    }

    @Test fun unsolicitedRangeCannotBePublishedAsAWholeRom() {
        rejects { requireCompleteDownloadResponse(206, "bytes 0-1023/2000000", "application/octet-stream") }
        rejects { requireCompleteDownloadResponse(206, null, null) }
        rejects { requireCompleteDownloadResponse(200, "bytes 100-1023/2000000", null) }
    }

    @Test fun successfulLoginAndErrorPagesAreRejectedBeforeCreatingFile() {
        rejects { requireCompleteDownloadResponse(200, null, "text/html; charset=UTF-8") }
        rejects { requireCompleteDownloadResponse(200, null, "APPLICATION/XHTML+XML") }
        rejects { requireCompleteDownloadResponse(401, null, "application/octet-stream") }
    }

    @Test fun filenamesCannotEscapeOrBeReinterpretedAsProviderPaths() {
        listOf("", " ", ".", "..", "../game.chd", "PSP/game.cso", "PSP\\game.cso", "game\u0000.chd", "game\n.chd")
            .forEach { name -> rejects { requireDownloadFilename(name) } }
        requireDownloadFilename("Final Fantasy VII (USA) (Disc 1).chd")
        requireDownloadFilename("Pokémon - Edição Ouro.zip")
    }
}
