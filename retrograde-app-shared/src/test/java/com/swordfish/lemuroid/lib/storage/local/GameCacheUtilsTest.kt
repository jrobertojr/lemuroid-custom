package com.swordfish.lemuroid.lib.storage.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GameCacheUtilsTest {
    @Test
    fun cacheIdentitySeparatesFilesWithTheSameNameAndSystems() {
        val first = GameCacheUtils.cachePath("cache", "psx", "content://usb/A/game.iso")
        assertNotEquals(first, GameCacheUtils.cachePath("cache", "psx", "content://usb/B/game.iso"))
        assertNotEquals(first, GameCacheUtils.cachePath("cache", "psp", "content://usb/A/game.iso"))
        assertNotEquals(first, GameCacheUtils.cachePath("other-cache", "psx", "content://usb/A/game.iso"))
        assertEquals(first, GameCacheUtils.cachePath("cache", "psx", "content://usb/A/game.iso"))
    }

    @Test
    fun uriCharactersCannotCreateCacheSubdirectories() {
        val path = GameCacheUtils.cachePath("cache", "psx", "content://usb/A/../../game.iso?x=1")
        val identity = java.io.File(path).name
        assertTrue(identity.matches(Regex("psx_[0-9a-f]{64}")))
    }

    @Test(expected = IllegalArgumentException::class)
    fun archiveEntryCannotEscapeTheGameCacheDirectory() {
        GameCacheUtils.resolveCacheFile(File("cache/game"), "../../outside.rom")
    }

    @Test
    fun nestedArchiveEntryRemainsSupported() {
        val directory = File("cache/game")
        assertEquals(File(directory, "folder/game.rom"), GameCacheUtils.resolveCacheFile(directory, "folder/game.rom"))
    }
}
