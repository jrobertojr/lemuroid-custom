package com.swordfish.lemuroid.lib.library

import android.net.Uri
import com.swordfish.lemuroid.common.files.readLines
import com.swordfish.lemuroid.lib.storage.BaseStorageFile
import com.swordfish.lemuroid.lib.storage.GroupedStorageFiles
import com.swordfish.lemuroid.lib.storage.StorageProvider

object StorageFilesMerger {
    /** Merge files which belong to the same game. This includes bin/cue files and m3u playlists.*/
    fun mergeDataFiles(
        storageProvider: StorageProvider,
        files: List<BaseStorageFile>,
    ): List<GroupedStorageFiles> {
        val allFiles =
            files
                .associateWith { listOf<BaseStorageFile>() }
                .toMutableMap()

        mergeBinCueFiles(allFiles, storageProvider)
        mergeM3UPlaylists(allFiles, storageProvider)

        return allFiles.map { GroupedStorageFiles(it.key, it.value) }
    }

    private fun mergeM3UPlaylists(
        allFiles: MutableMap<BaseStorageFile, List<BaseStorageFile>>,
        storageProvider: StorageProvider,
    ) {
        val toBeRemoved = mutableListOf<BaseStorageFile>()

        allFiles.keys
            .asSequence()
            .filter { it.extension.equals("m3u", ignoreCase = true) }
            .forEach { m3uFile ->
                val m3uFiles =
                    runCatching {
                        storageProvider.getInputStream(m3uFile.uri)?.readLines()?.let(PlaylistReferences::m3u)
                    }.getOrNull() ?: listOf()

                val dataFiles = allFiles.filter { it.key != m3uFile && !it.key.extension.equals("m3u", true) && it.key.name in m3uFiles }
                // Validate before consuming any disc: a missing disc/comment used to
                // remove the playlist afterwards, taking its existing discs with it.
                if (m3uFiles.isEmpty() || !dataFiles.keys.map { it.name }.containsAll(m3uFiles)) {
                    toBeRemoved.add(m3uFile)
                    return@forEach
                }

                allFiles[m3uFile] = allFiles[m3uFile]!! +
                    dataFiles.flatMap {
                        listOf(it.key) + it.value
                    }
                toBeRemoved.addAll(dataFiles.keys)
            }

        toBeRemoved.forEach { allFiles.remove(it) }
    }

    private fun mergeBinCueFiles(
        allFiles: MutableMap<BaseStorageFile, List<BaseStorageFile>>,
        storageProvider: StorageProvider,
    ) {
        val toBeRemoved = mutableListOf<BaseStorageFile>()

        allFiles.keys
            .asSequence()
            .filter { it.extension.equals("cue", ignoreCase = true) }
            .forEach { cueFile ->
                val requestedBinFiles = extractBinFiles(storageProvider, cueFile.uri)

                val binFiles =
                    allFiles
                        .filter { it.key != cueFile && it.key.name in requestedBinFiles }

                if (requestedBinFiles.isEmpty() || !binFiles.keys.map { it.name }.containsAll(requestedBinFiles)) {
                    toBeRemoved.add(cueFile)
                    return@forEach
                }

                allFiles[cueFile] = (allFiles[cueFile] ?: listOf()) +
                    binFiles.flatMap {
                        listOf(it.key) + it.value
                    }
                toBeRemoved.addAll(binFiles.keys)
            }

        toBeRemoved.forEach { allFiles.remove(it) }
    }

    private fun extractBinFiles(
        storageProvider: StorageProvider,
        uri: Uri,
    ): List<String> {
        return runCatching {
            storageProvider.getInputStream(uri)?.readLines()
                ?.let(PlaylistReferences::cue)
                ?: listOf()
        }.getOrDefault(listOf())
    }
}

/** Only same-directory references are supported by the current ROM cache layout. */
internal object PlaylistReferences {
    private val cueFile = Regex("^\\s*FILE\\s+(?:\"([^\"]+)\"|(\\S+))\\s+\\S+", RegexOption.IGNORE_CASE)

    fun m3u(lines: List<String>): List<String> = lines.map { it.trim().removePrefix("\uFEFF").trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }

    fun cue(lines: List<String>): List<String> = lines.mapNotNull { line ->
        cueFile.find(line.removePrefix("\uFEFF"))?.let { match ->
            match.groupValues[1].ifEmpty { match.groupValues[2] }
        }
    }.distinct()
}
