package com.swordfish.lemuroid.lib.saves

import java.io.File

/** The legacy AtomicFile backup is authoritative until a write is committed. */
internal fun atomicSaveSource(file: File): File = File(file.path + ".bak").takeIf { it.exists() } ?: file

internal fun hasAtomicSave(file: File): Boolean = file.exists() || File(file.path + ".bak").exists()

internal fun atomicSaveInfo(file: File): SaveInfo {
    val source = atomicSaveSource(file)
    return SaveInfo(source.exists() && source.length() > 0L, source.lastModified())
}

internal suspend fun readSaveRamFile(
    file: File,
    readCommitted: (File) -> ByteArray,
    previous: suspend () -> ByteArray?,
): ByteArray? {
    if (!hasAtomicSave(file)) return previous()
    // Read errors must abort loading: treating an unreadable save as absent risks overwriting it.
    val bytes = readCommitted(file)
    return bytes.takeIf { it.isNotEmpty() } ?: previous()
}
