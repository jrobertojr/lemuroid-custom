package com.swordfish.lemuroid.lib.library

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistReferencesTest {
    @Test
    fun extendedM3uIgnoresCommentsBlankLinesAndUtf8Bom() {
        assertEquals(
            listOf("Disc 1.cue", "Disc 2.cue"),
            PlaylistReferences.m3u(listOf("\uFEFF#EXTM3U", "", "  #EXTINF:0,Disc 1", " Disc 1.cue ", "Disc 2.cue", " ")),
        )
    }

    @Test
    fun cueSupportsWhitespaceCaseAndUnquotedFilesWithoutMatchingComments() {
        assertEquals(
            listOf("Game (Track 1).bin", "track02.bin"),
            PlaylistReferences.cue(listOf(
                "\uFEFFfile \"Game (Track 1).bin\" BINARY",
                "  FILE track02.bin BINARY",
                "REM FILE \"unrelated.bin\" BINARY",
                "FILE track02.bin BINARY",
            )),
        )
    }
}
