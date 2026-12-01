package com.swordfish.lemuroid.app.shared.hub

import com.swordfish.lemuroid.lib.library.db.entity.Game

/** Process cache of authoritative DB emissions, with a deletion journal against older scans. */
internal class IndexedLibrarySnapshotCache {
    private var games: List<Game> = emptyList()
    private val deletedUris = HashMap<String, Long>()
    @Volatile var loaded: Boolean = false
        private set

    @Synchronized fun snapshot(): List<Game> = games

    @Synchronized fun replace(incoming: List<Game>): List<Game> {
        games = incoming.filter { game ->
            val deletedAt = deletedUris[game.fileUri]
            when {
                deletedAt == null -> true
                game.lastIndexedAt > deletedAt -> { deletedUris.remove(game.fileUri); true }
                else -> false
            }
        }.toList()
        loaded = true
        return games
    }

    @Synchronized fun markDeleted(fileUri: String, deletedAtMs: Long) {
        if (fileUri.isBlank()) return
        deletedUris[fileUri] = maxOf(deletedUris[fileUri] ?: Long.MIN_VALUE, deletedAtMs)
        games = games.filterNot { it.fileUri == fileUri }
    }
}
