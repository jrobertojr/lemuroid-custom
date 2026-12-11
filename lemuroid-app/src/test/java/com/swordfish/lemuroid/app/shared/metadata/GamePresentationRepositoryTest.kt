package com.swordfish.lemuroid.app.shared.metadata

import com.swordfish.lemuroid.app.shared.covers.CoverFallbackInterceptor
import com.swordfish.lemuroid.lib.library.db.entity.Game
import org.junit.Assert.*
import org.junit.Test

class GamePresentationRepositoryTest {
    private fun game(system: String, file: String, uri: String) = Game(
        fileName = file, fileUri = uri, title = file, systemId = system, developer = null,
        coverFrontUrl = "https://example.org/cover.png", customCoverUri = "content://covers/$uri", lastIndexedAt = 1L,
    )

    @Test fun exactLocalCoverIsScopedToPlatformAndNeverBorrowedFromAnotherVariant() {
        val nes = game("nes", "Game (USA).zip", "one")
        val snes = game("snes", "Game (USA).zip", "two")
        assertEquals(nes, GamePresentationRepository.findLocal(listOf(nes, snes), "nes", "Folder/Game (USA).zip"))
        assertNull(GamePresentationRepository.findLocal(listOf(nes, snes), "nes", "Game (Japan).zip"))
        assertNull(GamePresentationRepository.findLocal(listOf(nes), "gba", nes.fileName, nes.fileUri))
        assertNull(GamePresentationRepository.findLocal(listOf(nes), "nes", "Game (Japan).zip", nes.fileUri))
    }

    @Test fun duplicateFilenamesRequireUriBeforeReusingCustomCover() {
        val first = game("fbneo", "1941.zip", "content://games/first")
        val second = game("fbneo", "1941.zip", "content://games/second")
        val otherCore = game("mame2003plus", "1941.zip", "content://games/mame")
        assertNull(GamePresentationRepository.findLocal(listOf(first, second), "fbneo", "1941.zip"))
        assertEquals(second, GamePresentationRepository.findLocal(listOf(first, second), "fbneo", "1941.zip", second.fileUri))
        assertEquals(first, GamePresentationRepository.findLocal(listOf(first, otherCore), "fbneo", "1941.zip"))
        assertNull(GamePresentationRepository.findLocal(listOf(first, otherCore), "mame", "1941.zip"))
    }

    @Test fun explicitUnknownDocumentNeverBorrowsAnotherFilesPersonalizedCover() {
        val indexed = game("nes", "Game.zip", "content://games/old")
        assertNull(GamePresentationRepository.findLocal(listOf(indexed), "nes", "Game.zip", "content://games/new"))
        assertEquals(indexed, GamePresentationRepository.findLocal(listOf(indexed), "nes", "Game.zip"))
        assertEquals(indexed, GamePresentationRepository.findLocal(listOf(indexed), "nes", "", indexed.fileUri))
    }

    @Test fun localAliasesReuseTheSameAuthoritativeRecord() {
        val sega = game("md", "Sonic.zip", "content://games/sonic")
        assertEquals(sega, GamePresentationRepository.findLocal(listOf(sega), "megadrive", "Sonic.zip"))
        assertEquals("scd", GamePresentationRepository.nativeSystem(GameMediaIdentity.canonicalSystem("scd")))
    }

    @Test fun lanHintsRemainAvailableWithoutAcceptingLocalFilesOrSecrets() {
        assertEquals("http://192.168.1.10/covers/game.png", GamePresentationRepository.safeHintUrl("http://192.168.1.10/covers/game.png"))
        for (url in listOf("file:///private/cover.png", "content://covers/game", "https://locadoura.local/__game_media/cover", "https://example.org/image?token=secret", "https://user:pass@example.org/image")) {
            assertNull(GamePresentationRepository.safeHintUrl(url))
        }
    }

    @Test fun mirrorRetainsExactSystemMediaTypeAndEscapedTitle() {
        val source = "https://thumbnails.libretro.com/Sony%20-%20PlayStation/Named_Snaps/Game%20%26%20Demo%20(USA).png"
        assertEquals("https://raw.githubusercontent.com/libretro-thumbnails/Sony_-_PlayStation/master/Named_Snaps/Game%20%26%20Demo%20%28USA%29.png", CoverFallbackInterceptor.mirrorUrl(source))
        assertNull(CoverFallbackInterceptor.mirrorUrl("https://other.example/Named_Boxarts/Game.png"))
        assertNull(CoverFallbackInterceptor.mirrorUrl("https://thumbnails.libretro.com/Other/Not_Artwork/Game.png"))
    }
}
