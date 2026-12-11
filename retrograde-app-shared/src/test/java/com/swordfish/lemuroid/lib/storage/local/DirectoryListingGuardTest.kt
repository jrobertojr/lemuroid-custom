package com.swordfish.lemuroid.lib.storage.local

import java.io.IOException
import org.junit.Test

class DirectoryListingGuardTest {
    @Test fun completeEmptyDirectoryIsAllowed() {
        requireCompleteDirectoryListing(false, null)
        requireCompleteDirectoryListing(false, "")
    }

    @Test(expected = IOException::class) fun loadingCursorCannotTriggerLibraryCleanup() {
        requireCompleteDirectoryListing(true, null)
    }

    @Test(expected = IOException::class) fun providerErrorCannotBeTreatedAsAnEmptyDirectory() {
        requireCompleteDirectoryListing(false, "Authentication expired")
    }
}
