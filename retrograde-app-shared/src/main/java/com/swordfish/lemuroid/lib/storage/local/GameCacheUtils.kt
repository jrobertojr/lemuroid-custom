package com.swordfish.lemuroid.lib.storage.local

import android.content.Context
import com.swordfish.lemuroid.lib.library.db.entity.DataFile
import com.swordfish.lemuroid.lib.library.db.entity.Game
import com.swordfish.lemuroid.lib.preferences.GamePreferencePolicy
import java.io.File

object GameCacheUtils {
    fun getDataFileForGame(
        folderName: String,
        context: Context,
        game: Game,
        dataFile: DataFile,
    ): File {
        val gamesCacheDir = getCacheDirForGame(folderName, game, context)
        return resolveCacheFile(gamesCacheDir, dataFile.fileName)
    }

    fun getCacheFileForGame(
        folderName: String,
        context: Context,
        game: Game,
    ): File {
        val gamesCacheDir = getCacheDirForGame(folderName, game, context)
        return resolveCacheFile(gamesCacheDir, game.fileName)
    }

    private fun getCacheDirForGame(
        folderName: String,
        game: Game,
        context: Context,
    ): File {
        // Names are not identities: two folders can both contain game.iso/track01.bin.
        // Do not import the former shared cache, whose source cannot be verified.
        val gamesCachePath = cachePath(folderName, game.systemId, game.fileUri)
        val cacheRoot = CacheMigrationManager.getActiveCacheRoot(context)
        val gamesCacheDir = File(cacheRoot, gamesCachePath)
        gamesCacheDir.mkdirs()
        return gamesCacheDir
    }

    internal fun cachePath(folderName: String, systemId: String, fileUri: String): String =
        listOf(folderName, systemId, GamePreferencePolicy.gameKey(systemId, fileUri))
            .joinToString(separator = File.separator)

    internal fun resolveCacheFile(directory: File, name: String): File {
        val target = File(directory, name)
        require(target.canonicalPath.startsWith(directory.canonicalPath + File.separator)) {
            "ROM cache entry escapes its game directory"
        }
        return target
    }
}
