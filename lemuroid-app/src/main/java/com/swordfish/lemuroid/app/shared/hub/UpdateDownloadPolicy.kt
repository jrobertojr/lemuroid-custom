package com.swordfish.lemuroid.app.shared.hub

import kotlinx.coroutines.sync.Mutex

internal class UpdateDownloadCoordinator {
    private val mutex = Mutex()
    suspend fun <T> runExclusive(block: suspend () -> T): T {
        check(mutex.tryLock()) { "Uma atualização já está sendo preparada. Aguarde sua conclusão." }
        try { return block() } finally { mutex.unlock() }
    }
}

internal const val MAX_UPDATE_APK_BYTES = 1024L * 1024L * 1024L
private const val UPDATE_HEADROOM_BYTES = 4L * 1024L * 1024L
internal const val UPDATE_CACHE_RETENTION_MS = 24L * 60L * 60L * 1000L

internal fun requireUpdateDownloadSpace(expectedBytes: Long, availableBytes: Long) {
    check(expectedBytes <= MAX_UPDATE_APK_BYTES) { "O APK informado excede o limite de tamanho da atualização." }
    check(availableBytes >= UPDATE_HEADROOM_BYTES && expectedBytes.coerceAtLeast(0) <= availableBytes - UPDATE_HEADROOM_BYTES) {
        "Espaço insuficiente para baixar a atualização. Libere armazenamento e tente novamente."
    }
}

internal fun staleUpdateFile(name: String, modified: Long, now: Long): Boolean =
    (name.endsWith(".apk", true) || name.endsWith(".part", true)) &&
        modified > 0L && now >= modified && now - modified >= UPDATE_CACHE_RETENTION_MS
