package com.swordfish.lemuroid.lib.storage.local

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipInputStream

/** Only fully copied ROMs become visible to the existing cache.exists() fast path. */
internal fun InputStream.writeRomCacheAtomically(destination: File) = use { input ->
    publishRomCache(destination) { output -> input.copyTo(output, 64 * 1024) }
}

internal fun ZipInputStream.extractRomEntryAtomically(entryName: String, destination: File) = use { input ->
    while (true) {
        val entry = input.nextEntry ?: throw IOException("ROM entry not found in ZIP: $entryName")
        if (!entry.isDirectory && entry.name == entryName) break
    }
    publishRomCache(destination) { output -> input.copyTo(output, 64 * 1024) }
}

private fun publishRomCache(destination: File, write: (OutputStream) -> Unit) {
    val parent = destination.absoluteFile.parentFile ?: throw IOException("ROM cache directory is unavailable.")
    if (!parent.isDirectory && !parent.mkdirs()) throw IOException("Could not create ROM cache directory.")
    val temporary = File.createTempFile(".rom-cache-", ".part", parent)
    try {
        temporary.outputStream().use { output -> write(output) }
        // Same-directory rename publishes the complete file only after the stream closes.
        if (!temporary.renameTo(destination)) throw IOException("Could not publish ROM cache: ${destination.name}")
    } finally {
        temporary.delete()
    }
}

/** Walking into a destination nested inside its own source can recurse forever. */
internal fun requireDisjointCacheDirectories(source: File, destination: File) {
    val from = source.canonicalPath
    val to = destination.canonicalPath
    if (from == to || from.startsWith(to + File.separator) || to.startsWith(from + File.separator)) {
        throw IOException("Source and destination ROM cache directories overlap.")
    }
}
