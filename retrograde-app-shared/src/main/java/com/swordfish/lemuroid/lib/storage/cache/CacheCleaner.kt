package com.swordfish.lemuroid.lib.storage.cache

import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.system.Os
import android.text.format.Formatter
import com.swordfish.lemuroid.common.kotlin.gigaBytes
import com.swordfish.lemuroid.common.kotlin.megaBytes
import com.swordfish.lemuroid.lib.storage.local.LocalStorageProvider
import com.swordfish.lemuroid.lib.storage.local.CacheMigrationManager
import com.swordfish.lemuroid.lib.storage.local.StorageAccessFrameworkProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToLong

object CacheCleaner {
    private val MIN_CACHE_LIMIT = 64L.megaBytes()
    private val MAX_CACHE_LIMIT = 10L.gigaBytes()

    fun getSupportedCacheLimits(): List<Long> {
        return generateSequence(MIN_CACHE_LIMIT) { it * 2L }
            .takeWhile { it <= MAX_CACHE_LIMIT }
            .toList()
    }

    fun getDefaultCacheLimit(): Long {
        val defaultCacheSize = (getInternalMemorySize() * 0.01f).roundToLong()
        return getClosestCacheLimit(defaultCacheSize)
    }

    private fun getClosestCacheLimit(size: Long): Long {
        return getSupportedCacheLimits()
            .minByOrNull { abs(it - size) } ?: 0
    }

    private fun getInternalMemorySize(): Long {
        val path: File = Environment.getDataDirectory()
        val stat = StatFs(path.absolutePath)
        return stat.blockSizeLong * stat.blockCountLong
    }

    suspend fun cleanAll(appContext: Context): Unit =
        withContext(Dispatchers.IO) {
            Timber.i("Running cache cleanup everything task")
            appContext.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
            val activeRoot = CacheMigrationManager.getActiveCacheRoot(appContext)
            if (activeRoot.canonicalFile != appContext.cacheDir.canonicalFile) {
                // A user-selected directory may also hold unrelated user files.
                managedFolders(activeRoot).forEach { it.deleteRecursively() }
            }
        }

    suspend fun clean(
        appContext: Context,
        requestedLimit: Long,
    ): Unit =
        withContext(Dispatchers.IO) {
            Timber.i("Running cache cleanup lru task")
            val cacheLimit = getClosestCacheLimit(requestedLimit)

            val roots = listOf(appContext.cacheDir, CacheMigrationManager.getActiveCacheRoot(appContext))
                .distinctBy { it.canonicalPath }
            val cacheFoldersSequence = roots.asSequence().flatMap { root ->
                managedFolders(root).asSequence().map { it.walkBottomUp() }
            }

            val cacheFiles =
                cacheFoldersSequence.flatten()
                    .filter { it.isFile }
                    .sortedBy { retrieveLastAccess(it) }
                    .toMutableList()

            val cacheSize =
                cacheFiles
                    .map { it.length() }
                    .sum()

            Timber.i("Space used by cache: ${printSize(appContext, cacheSize)} / ${printSize(appContext, cacheLimit)}")

            var spaceToBeDeleted = maxOf(cacheSize - cacheLimit, 0)

            Timber.i("Freeing cache space: ${printSize(appContext, spaceToBeDeleted)}")

            while (spaceToBeDeleted > 0 && cacheFiles.isNotEmpty()) {
                val deletedFile = cacheFiles.removeAt(0)
                val size = deletedFile.length()

                if (deletedFile.delete()) {
                    spaceToBeDeleted -= size
                    Timber.i("Cache file deleted ${deletedFile.name}, size: ${printSize(appContext, size)}")
                }
            }
            if (spaceToBeDeleted > 0) Timber.w("Cache cleanup could not free %s bytes", spaceToBeDeleted)
        }

    private fun managedFolders(root: File): List<File> = listOf(
        File(root, StorageAccessFrameworkProvider.SAF_CACHE_SUBFOLDER),
        File(root, LocalStorageProvider.LOCAL_STORAGE_CACHE_SUBFOLDER),
    )

    private fun printSize(
        appContext: Context,
        size: Long,
    ): String {
        return Formatter.formatFileSize(appContext, size)
    }

    private fun retrieveLastAccess(file: File) = runCatching { Os.lstat(file.absolutePath).st_atime }
        .getOrElse { file.lastModified() / 1000 }
}
