package com.swordfish.lemuroid.app.shared.hub

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import android.system.Os
import java.io.File
import java.io.FileDescriptor
import java.io.IOException
import java.util.Locale
import java.io.OutputStream

/** Local volume statistics only: a remote provider's fd may describe its cache or a pipe. */
object SafDownloadStorage {
    data class VolumeSpace(
        val totalBytes: Long? = null,
        val availableBytes: Long? = null,
        val usedBytes: Long? = null,
        val label: String,
        val volumeKey: String? = null,
        val known: Boolean = false,
        val reason: String? = null,
    )
    data class StorageInfo(val device: VolumeSpace, val destination: VolumeSpace)

    /** Decimal units match the MB/GB users see on storage devices; no Android Formatter dependency. */
    fun formatBytes(bytes: Long?): String {
        if (bytes == null || bytes < 0) return "desconhecido"
        if (bytes < 1_000) return "$bytes B"
        val divisor: Double
        val unit: String
        when {
            bytes >= 1_000_000_000_000L -> { divisor = 1_000_000_000_000.0; unit = "TB" }
            bytes >= 1_000_000_000L -> { divisor = 1_000_000_000.0; unit = "GB" }
            bytes >= 1_000_000L -> { divisor = 1_000_000.0; unit = "MB" }
            else -> { divisor = 1_000.0; unit = "kB" }
        }
        return String.format(Locale.forLanguageTag("pt-BR"), "%.1f", bytes / divisor).removeSuffix(",0") + " $unit"
    }

    /** Shared by every download/Activity; callers release tickets in finally. */
    val reservations = StorageReservationManager()

    fun getStorageInfo(context: Context, destinationUri: Uri?): StorageInfo = StorageInfo(
        device = inspectPath(context.filesDir, "Armazenamento do dispositivo"),
        destination = destinationUri?.let { inspect(context, it) }
            ?: VolumeSpace(label = "Destino não configurado", reason = "Nenhuma pasta selecionada."),
    )

    fun inspect(context: Context, destinationUri: Uri, descriptor: FileDescriptor? = null): VolumeSpace {
        val path: File
        val label: String
        when {
            destinationUri.scheme == "file" -> {
                path = destinationUri.path?.let(::File)
                    ?: return VolumeSpace(label = "Destino local", reason = "Caminho indisponível.")
                label = "Volume do destino"
            }
            destinationUri.authority == "com.android.externalstorage.documents" -> {
                val documentId = runCatching {
                    if (destinationUri.pathSegments.firstOrNull() == "tree") DocumentsContract.getTreeDocumentId(destinationUri)
                    else DocumentsContract.getDocumentId(destinationUri)
                }.getOrNull()
                val volume = externalVolumeId(destinationUri.authority, documentId)
                    ?: return VolumeSpace(label = "Destino SAF", reason = "Volume local não identificado.")
                if (volume == "primary") {
                    path = Environment.getExternalStorageDirectory()
                    label = "Armazenamento compartilhado do dispositivo"
                } else {
                    // ExternalStorageProvider document IDs name the mounted volume, not an app cache.
                    path = File("/storage", volume)
                    label = "Volume $volume"
                }
            }
            else -> return VolumeSpace(
                label = destinationUri.authority ?: "Provedor SAF",
                reason = "O provedor não informa o espaço do volume de destino com segurança.",
            )
        }
        // Do not open documents or create folders to query space. API 21 fd calls are optional.
        if (descriptor != null) {
            runCatching {
                val stats = Os.fstatvfs(descriptor)
                val device = Os.fstat(descriptor).st_dev
                return fromBlocks(stats.f_blocks, stats.f_bfree, stats.f_bavail, stats.f_frsize, label, "local:$device")
            }
        }
        return inspectPath(path, label)
    }

    internal fun externalVolumeId(authority: String?, documentId: String?): String? {
        if (authority != "com.android.externalstorage.documents" || documentId == null || ':' !in documentId) return null
        val volume = documentId.substringBefore(':')
        if (volume.equals("primary", ignoreCase = true)) return "primary"
        return volume.takeIf { it.length in 1..64 && it.matches(Regex("[A-Za-z0-9]+(?:-[A-Za-z0-9]+)+")) }
    }

    private fun inspectPath(file: File, label: String): VolumeSpace = runCatching {
        // Walking to a parent can silently report internal storage for an unmounted USB path.
        if (!file.exists()) return VolumeSpace(label = label, reason = "Volume indisponível.")
        val stats = StatFs(file.absolutePath)
        val total = stats.totalBytes
        val available = stats.availableBytes
        val free = stats.freeBytes
        if (total <= 0 || free !in 0..total || available !in 0..free) return VolumeSpace(label = label, reason = "Estatísticas inválidas.")
        VolumeSpace(total, available, total - free, label, "local:${Os.stat(file.absolutePath).st_dev}", true)
    }.getOrElse { VolumeSpace(label = label, reason = "Espaço do volume indisponível.") }

    internal fun fromBlocks(blocks: Long, free: Long, available: Long, blockSize: Long, label: String, volumeKey: String): VolumeSpace {
        if (blocks <= 0 || free !in 0..blocks || available !in 0..free || blockSize <= 0 || blocks > Long.MAX_VALUE / blockSize) {
            return VolumeSpace(label = label, reason = "Estatísticas inválidas ou fora dos limites.")
        }
        return VolumeSpace(blocks * blockSize, available * blockSize, (blocks - free) * blockSize, label, volumeKey, true)
    }
}

/** Reservations cover remaining bytes only: current filesystem free space already excludes writes. */
class StorageReservationManager {
    private val tickets = LinkedHashSet<Ticket>()

    @Synchronized
    fun reserve(
        expectedBytes: Long?,
        authoritativeLength: Boolean = true,
        probe: () -> SafDownloadStorage.VolumeSpace,
    ): Ticket {
        require(expectedBytes == null || expectedBytes >= 0) { "Tamanho inválido." }
        val initial = probe()
        val ticket = Ticket(initial.volumeKey, expectedBytes, authoritativeLength, initial, probe)
        ensureFits(ticket, expectedBytes ?: 0, initial)
        tickets.add(ticket)
        return ticket
    }

    private fun ensureFits(ticket: Ticket, required: Long, space: SafDownloadStorage.VolumeSpace) {
        if (!space.known || space.availableBytes == null || space.volumeKey == null) return
        if (ticket.volumeKey != null && ticket.volumeKey != space.volumeKey) throw IOException("O volume do destino mudou durante o download.")
        if (ticket.volumeKey == null) ticket.volumeKey = space.volumeKey
        var remaining = space.availableBytes
        for (other in tickets) {
            if (other === ticket || other.volumeKey != space.volumeKey) continue
            val reserved = other.remainingReservation()
            if (reserved > remaining) throw IOException("Sem espaço em ${space.label}; outros downloads reservaram o volume (livres: ${SafDownloadStorage.formatBytes(space.availableBytes)}).")
            remaining -= reserved
        }
        if (required > remaining) throw IOException("Sem espaço em ${space.label}: necessário ${SafDownloadStorage.formatBytes(required)}, disponível ${SafDownloadStorage.formatBytes(remaining)} após reservas.")
    }

    inner class Ticket internal constructor(
        internal var volumeKey: String?,
        private val expectedBytes: Long?,
        val authoritativeLength: Boolean,
        initialSpace: SafDownloadStorage.VolumeSpace,
        private val probe: () -> SafDownloadStorage.VolumeSpace,
    ) : AutoCloseable {
        private var writtenBytes = 0L
        private var inFlight = 0L
        private var released = false
        private var lastSpace: SafDownloadStorage.VolumeSpace = initialSpace
        private var bytesSinceLastProbe = 0L

        internal fun remainingReservation(): Long = maxOf((expectedBytes ?: 0L) - writtenBytes, inFlight, 0L)

        private fun shouldProbe(count: Long): Boolean {
            if (!lastSpace.known) return bytesSinceLastProbe + count >= PROBE_INTERVAL_BYTES
            val avail = lastSpace.availableBytes ?: return true
            val estimatedAvail = (avail - bytesSinceLastProbe).coerceAtLeast(0L)
            return estimatedAvail < LOW_SPACE_PROBE_THRESHOLD_BYTES ||
                bytesSinceLastProbe + count >= PROBE_INTERVAL_BYTES
        }

        /** Reserve a chunk. Prefer [write] to keep accounting atomic with concurrent physical writes. */
        fun beforeWrite(bytes: Int) = synchronized(this@StorageReservationManager) {
            check(!released && inFlight == 0L) { "Reserva encerrada ou escrita anterior não confirmada." }
            require(bytes > 0)
            val count = bytes.toLong()
            if (count > Long.MAX_VALUE - writtenBytes) throw IOException("Tamanho do download fora dos limites.")
            if (authoritativeLength && expectedBytes != null && count > expectedBytes - writtenBytes) {
                throw IOException("Servidor enviou mais bytes que o Content-Length final.")
            }
            val spaceToCheck =
                if (shouldProbe(count)) {
                    val fresh = probe()
                    lastSpace = fresh
                    bytesSinceLastProbe = 0L
                    fresh
                } else {
                    val adjustedAvailable = lastSpace.availableBytes?.let { (it - bytesSinceLastProbe).coerceAtLeast(0L) }
                    lastSpace.copy(availableBytes = adjustedAvailable)
                }
            ensureFits(this, maxOf(remainingReservation(), count), spaceToCheck)
            inFlight = count
        }

        /** Call only after output.write succeeds; actual filesystem space now includes these bytes. */
        fun written(bytes: Int) = synchronized(this@StorageReservationManager) {
            check(!released && bytes.toLong() == inFlight && inFlight > 0L) { "Escrita sem reserva correspondente." }
            writtenBytes += inFlight
            bytesSinceLastProbe += inFlight
            inFlight = 0
        }

        /** Hold the accounting lock across probed writes; release it during non-probed blocking I/O. */
        fun write(output: OutputStream, buffer: ByteArray, offset: Int, count: Int) {
            val holdLockDuringWrite = synchronized(this@StorageReservationManager) {
                shouldProbe(count.toLong())
            }
            if (holdLockDuringWrite) {
                synchronized(this@StorageReservationManager) {
                    beforeWrite(count)
                    output.write(buffer, offset, count)
                    written(count)
                }
            } else {
                beforeWrite(count)
                output.write(buffer, offset, count)
                written(count)
            }
        }

        override fun close() = synchronized(this@StorageReservationManager) {
            if (!released) { released = true; tickets.remove(this) }
            Unit
        }
    }

    companion object {
        private const val PROBE_INTERVAL_BYTES = 4L * 1024L * 1024L
        private const val LOW_SPACE_PROBE_THRESHOLD_BYTES = 64L * 1024L * 1024L
    }
}
