package com.swordfish.lemuroid.app.shared.metadata

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.swordfish.lemuroid.app.shared.hub.HubConfigManager
import com.swordfish.lemuroid.app.shared.hub.SafDownloadStorage
import timber.log.Timber
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Disk-backed LRU + TTL cover image cache stored inside a `cash` subfolder alongside
 * the user's ROM folders (global SAF folder), falling back to `cacheDir/cash` when no
 * writable ROM folder is configured.
 *
 * - Keeps zero image bytes in RAM (only lightweight file metadata for LRU/TTL eviction).
 * - Periodically deletes expired cached images ([MAX_ENTRY_AGE_MS]) every [PERIODIC_SWEEP_INTERVAL_MS].
 * - Automatically evicts oldest cached images when size ([MAX_CACHE_BYTES]), file count
 *   ([MAX_CACHE_FILES]), or destination volume free space ([MIN_VOLUME_FREE_BYTES]) limits are reached.
 */
object CoverDiskCache {
    const val CACHE_FOLDER_NAME = "cash"
    private const val MAX_CACHE_BYTES = 48L * 1024L * 1024L
    private const val MAX_CACHE_FILES = 400
    private const val MIN_VOLUME_FREE_BYTES = 128L * 1024L * 1024L
    internal val MAX_ENTRY_AGE_MS = TimeUnit.DAYS.toMillis(3)
    private val PERIODIC_SWEEP_INTERVAL_MS = TimeUnit.HOURS.toMillis(6)
    private const val SPACE_CHECK_INTERVAL = 8
    private const val STREAM_BUFFER_BYTES = 16 * 1024
    private val MANAGED_FILE_NAME = Regex("([0-9a-f]{24})(?: \\([1-9][0-9]*\\))?\\.(?:png|jpg|webp|gif)")
    internal fun managedKey(name: String): String? = MANAGED_FILE_NAME.matchEntire(name)?.groupValues?.get(1)
    internal fun isManagedFileName(name: String): Boolean = managedKey(name) != null

    data class CachedStream(
        val mimeType: String,
        val stream: InputStream,
    )

    private sealed class Backend {
        data class Saf(
            val rootTreeUri: String,
            val cashDirUri: Uri,
        ) : Backend()

        data class Local(
            val dir: File,
        ) : Backend()
    }

    private data class CacheEntry(
        val fileName: String,
        val safUri: Uri?,
        val localFile: File?,
        val sizeBytes: Long,
        val mimeType: String,
        val lastModifiedMs: Long,
    )

    private val lock = Any()
    private var activeBackend: Backend? = null
    private var activeRootKey: String? = null
    private val lru = LinkedHashMap<String, CacheEntry>(128, 0.75f, true)
    private var totalBytes: Long = 0L
    private var writesSinceSpaceCheck: Int = 0
    private var lastKnownFreeBytes: Long = Long.MAX_VALUE
    private var lastSweepMs: Long = 0L

    fun cacheKey(vararg parts: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        for (p in parts) {
            md.update(p.toByteArray(Charsets.UTF_8))
            md.update(0)
        }
        return md.digest().take(12).joinToString("") { "%02x".format(it) }
    }

    /**
     * Resolves the `cash` directory and runs periodic TTL + cap cleanup off the UI/WebView IO path.
     */
    fun warmUpAndPrune(
        context: Context,
        forceSweep: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ): Int {
        val appContext = context.applicationContext
        val toDelete = mutableListOf<CacheEntry>()
        synchronized(lock) {
            ensureBackendLocked(appContext)
            if (forceSweep || nowMs - lastSweepMs >= PERIODIC_SWEEP_INTERVAL_MS) {
                lastSweepMs = nowMs
                lastKnownFreeBytes = probeFreeBytes(appContext, activeBackend)
                collectExpiredLocked(nowMs, toDelete)
                collectOverLimitLocked(0L, toDelete)
            }
        }
        toDelete.forEach { deleteEntryQuietly(appContext, it) }
        if (toDelete.isNotEmpty()) {
            Timber.i("CoverDiskCache pruned %d old/excess files from %s/", toDelete.size, CACHE_FOLDER_NAME)
        }
        return toDelete.size
    }

    fun openIfPresent(
        context: Context,
        key: String,
        nowMs: Long = System.currentTimeMillis(),
    ): CachedStream? {
        val appContext = context.applicationContext
        var expiredEntry: CacheEntry? = null
        val entry =
            synchronized(lock) {
                ensureBackendLocked(appContext)
                val found = lru[key]
                if (found != null && found.lastModifiedMs > 0L && nowMs - found.lastModifiedMs > MAX_ENTRY_AGE_MS) {
                    lru.remove(key)
                    totalBytes = (totalBytes - found.sizeBytes).coerceAtLeast(0L)
                    expiredEntry = found
                    null
                } else {
                    found
                }
            }
        if (expiredEntry != null) {
            deleteEntryQuietly(appContext, expiredEntry!!)
            return null
        }
        if (entry == null) return null

        val stream =
            runCatching {
                when {
                    entry.safUri != null ->
                        appContext.contentResolver.openInputStream(entry.safUri)
                            ?.let { BufferedInputStream(it, STREAM_BUFFER_BYTES) }
                    entry.localFile != null && entry.localFile.isFile ->
                        BufferedInputStream(FileInputStream(entry.localFile), STREAM_BUFFER_BYTES)
                    else -> null
                }
            }.getOrNull()

        if (stream == null) {
            synchronized(lock) {
                lru.remove(key)?.let { totalBytes = (totalBytes - it.sizeBytes).coerceAtLeast(0L) }
            }
            return null
        }

        return CachedStream(entry.mimeType, stream)
    }

    fun put(
        context: Context,
        key: String,
        bytes: ByteArray,
        mimeType: String,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (bytes.isEmpty()) return
        val appContext = context.applicationContext
        val ext = extensionForMime(mimeType)
        val fileName = "$key.$ext"
        val toDelete = mutableListOf<CacheEntry>()

        val backend =
            synchronized(lock) {
                ensureBackendLocked(appContext)
                if (nowMs - lastSweepMs >= PERIODIC_SWEEP_INTERVAL_MS) {
                    lastSweepMs = nowMs
                    collectExpiredLocked(nowMs, toDelete)
                }
                if (writesSinceSpaceCheck++ >= SPACE_CHECK_INTERVAL || lastKnownFreeBytes < MIN_VOLUME_FREE_BYTES) {
                    writesSinceSpaceCheck = 0
                    lastKnownFreeBytes = probeFreeBytes(appContext, activeBackend)
                }
                collectOverLimitLocked(bytes.size.toLong(), toDelete)
                if (lastKnownFreeBytes in 0L until MIN_VOLUME_FREE_BYTES && lru.isEmpty()) {
                    null
                } else {
                    activeBackend
                }
            }

        toDelete.forEach { deleteEntryQuietly(appContext, it) }
        if (backend == null) return

        val writtenEntry =
            when (backend) {
                is Backend.Saf -> writeSafEntry(appContext, backend, fileName, mimeType, bytes, nowMs)
                is Backend.Local -> writeLocalEntry(backend, fileName, mimeType, bytes, nowMs)
            } ?: return

        var replacedOld: CacheEntry? = null
        synchronized(lock) {
            if (activeBackend != backend) return
            lru.remove(key)?.let { old ->
                totalBytes = (totalBytes - old.sizeBytes).coerceAtLeast(0L)
                if (old.fileName != writtenEntry.fileName || old.safUri != writtenEntry.safUri) {
                    replacedOld = old
                }
            }
            lru[key] = writtenEntry
            totalBytes += writtenEntry.sizeBytes
            if (lastKnownFreeBytes != Long.MAX_VALUE) {
                lastKnownFreeBytes = (lastKnownFreeBytes - writtenEntry.sizeBytes).coerceAtLeast(0L)
            }
        }
        replacedOld?.let { deleteEntryQuietly(appContext, it) }
    }

    fun clearMemoryIndex() {
        synchronized(lock) {
            lru.clear()
            totalBytes = 0L
            activeBackend = null
            activeRootKey = null
            lastKnownFreeBytes = Long.MAX_VALUE
            lastSweepMs = 0L
        }
    }

    private fun ensureBackendLocked(appContext: Context) {
        val globalUri = runCatching { HubConfigManager.getGlobalRomFolderUri(appContext) }.getOrNull().orEmpty()
        val desiredKey = globalUri.ifBlank { "__local__" }
        if (activeBackend != null && activeRootKey == desiredKey) return

        lru.clear()
        totalBytes = 0L
        writesSinceSpaceCheck = 0
        lastKnownFreeBytes = Long.MAX_VALUE
        lastSweepMs = 0L
        activeRootKey = desiredKey

        if (globalUri.isNotBlank()) {
            val safBackend = resolveSafCashDir(appContext, globalUri)
            if (safBackend != null) {
                activeBackend = safBackend
                indexSafDirectoryLocked(appContext, safBackend)
                return
            }
        }

        val localDir = File(appContext.cacheDir, CACHE_FOLDER_NAME).apply { mkdirs() }
        ensureLocalNoMedia(localDir)
        val localBackend = Backend.Local(localDir)
        activeBackend = localBackend
        indexLocalDirectoryLocked(localBackend)
    }

    private fun resolveSafCashDir(
        appContext: Context,
        globalUriStr: String,
    ): Backend.Saf? =
        runCatching {
            val treeUri = Uri.parse(globalUriStr)
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootDocId)
            val projection =
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                )
            var existingCashUri: Uri? = null
            appContext.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val docId = cursor.getString(0) ?: continue
                    val name = cursor.getString(1) ?: continue
                    val mime = cursor.getString(2).orEmpty()
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR && name.equals(CACHE_FOLDER_NAME, ignoreCase = true)) {
                        existingCashUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        break
                    }
                }
            }
            val cashDirUri =
                existingCashUri ?: run {
                    val root = DocumentFile.fromTreeUri(appContext, treeUri) ?: return@runCatching null
                    if (!root.isDirectory || !root.canWrite()) return@runCatching null
                    val created = root.createDirectory(CACHE_FOLDER_NAME) ?: return@runCatching null
                    runCatching { created.createFile("application/octet-stream", ".nomedia") }
                    created.uri
                }
            Backend.Saf(globalUriStr, cashDirUri)
        }.onFailure { Timber.w(it, "Failed to resolve SAF cash folder; falling back to local cacheDir/cash") }
            .getOrNull()

    private fun indexSafDirectoryLocked(
        appContext: Context,
        backend: Backend.Saf,
    ) {
        val rows = mutableListOf<Pair<Long, CacheEntry>>()
        runCatching {
            val treeUri = Uri.parse(backend.rootTreeUri)
            val parentDocId = DocumentsContract.getDocumentId(backend.cashDirUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            val projection =
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                )
            appContext.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val docId = cursor.getString(0) ?: continue
                    val name = cursor.getString(1) ?: continue
                    val size = cursor.getLong(2).coerceAtLeast(0L)
                    val lastMod = cursor.getLong(3)
                    val mime = cursor.getString(4).orEmpty()
                    if (!isManagedFileName(name) || mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    rows.add(lastMod to CacheEntry(name, docUri, null, size, mimeForFileName(name), lastMod))
                }
            }
        }
        rows.sortBy { it.first }
        for ((_, entry) in rows) {
            indexManagedEntryLocked(appContext, entry)
        }
    }

    private fun indexLocalDirectoryLocked(backend: Backend.Local) {
        val files = backend.dir.listFiles()?.filter { it.isFile && isManagedFileName(it.name) } ?: return
        files.sortedBy { it.lastModified() }.forEach { file ->
            val size = file.length().coerceAtLeast(0L)
            val lastMod = file.lastModified()
            indexManagedEntryLocked(null, CacheEntry(file.name, null, file, size, mimeForFileName(file.name), lastMod))
        }
    }

    /** Providers may rename duplicate createDocument names to "hash (1).png". */
    private fun indexManagedEntryLocked(appContext: Context?, entry: CacheEntry) {
        val key = managedKey(entry.fileName) ?: return
        lru.put(key, entry)?.let { previous ->
            totalBytes = (totalBytes - previous.sizeBytes).coerceAtLeast(0L)
            // Keep the newest managed duplicate and avoid leaking older provider copies.
            if (appContext != null) deleteEntryQuietly(appContext, previous)
            else runCatching { previous.localFile?.delete() }
        }
        totalBytes += entry.sizeBytes
    }

    private fun collectExpiredLocked(
        nowMs: Long,
        out: MutableList<CacheEntry>,
    ) {
        val iterator = lru.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next().value
            if (entry.lastModifiedMs > 0L && nowMs - entry.lastModifiedMs > MAX_ENTRY_AGE_MS) {
                iterator.remove()
                totalBytes = (totalBytes - entry.sizeBytes).coerceAtLeast(0L)
                if (lastKnownFreeBytes != Long.MAX_VALUE) {
                    lastKnownFreeBytes += entry.sizeBytes
                }
                out.add(entry)
            }
        }
    }

    private fun collectOverLimitLocked(
        incomingBytes: Long,
        out: MutableList<CacheEntry>,
    ) {
        val iterator = lru.entries.iterator()
        while (
            iterator.hasNext() &&
            (
                totalBytes + incomingBytes > MAX_CACHE_BYTES ||
                    lru.size >= MAX_CACHE_FILES ||
                    (lastKnownFreeBytes in 0L until MIN_VOLUME_FREE_BYTES)
            )
        ) {
            val oldest = iterator.next().value
            iterator.remove()
            totalBytes = (totalBytes - oldest.sizeBytes).coerceAtLeast(0L)
            if (lastKnownFreeBytes != Long.MAX_VALUE) {
                lastKnownFreeBytes += oldest.sizeBytes
            }
            out.add(oldest)
        }
    }

    private fun writeSafEntry(
        appContext: Context,
        backend: Backend.Saf,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        nowMs: Long,
    ): CacheEntry? =
        runCatching {
            val resolver = appContext.contentResolver
            val docUri = DocumentsContract.createDocument(resolver, backend.cashDirUri, mimeType, fileName)
                ?: return@runCatching null
            resolver.openOutputStream(docUri, "wt")?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: run {
                runCatching { DocumentsContract.deleteDocument(resolver, docUri) }
                return@runCatching null
            }
            CacheEntry(fileName, docUri, null, bytes.size.toLong(), mimeType, nowMs)
        }.onFailure {
            synchronized(lock) { lastKnownFreeBytes = 0L }
            Timber.d(it, "SAF cover cache write failed for %s", fileName)
        }.getOrNull()

    private fun writeLocalEntry(
        backend: Backend.Local,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        nowMs: Long,
    ): CacheEntry? =
        runCatching {
            val file = File(backend.dir, fileName)
            FileOutputStream(file).use { out ->
                out.write(bytes)
                out.flush()
            }
            CacheEntry(fileName, null, file, bytes.size.toLong(), mimeType, nowMs)
        }.onFailure {
            synchronized(lock) { lastKnownFreeBytes = 0L }
            Timber.d(it, "Local cover cache write failed for %s", fileName)
        }.getOrNull()

    private fun deleteEntryQuietly(
        appContext: Context,
        entry: CacheEntry,
    ) {
        runCatching {
            when {
                entry.safUri != null -> DocumentsContract.deleteDocument(appContext.contentResolver, entry.safUri)
                entry.localFile != null -> entry.localFile.delete()
            }
        }
    }

    private fun probeFreeBytes(
        appContext: Context,
        backend: Backend?,
    ): Long =
        when (backend) {
            is Backend.Saf ->
                runCatching {
                    val space = SafDownloadStorage.inspect(appContext, backend.cashDirUri)
                    if (space.known) (space.availableBytes ?: Long.MAX_VALUE) else Long.MAX_VALUE
                }.getOrDefault(Long.MAX_VALUE)
            is Backend.Local ->
                runCatching { backend.dir.usableSpace }.getOrDefault(Long.MAX_VALUE)
            null -> Long.MAX_VALUE
        }

    private fun ensureLocalNoMedia(dir: File) {
        runCatching {
            val nomedia = File(dir, ".nomedia")
            if (!nomedia.exists()) nomedia.createNewFile()
        }
    }

    private fun extensionForMime(mime: String): String =
        when (mime.lowercase()) {
            "image/webp" -> "webp"
            "image/jpeg", "image/jpg" -> "jpg"
            "image/gif" -> "gif"
            else -> "png"
        }

    private fun mimeForFileName(name: String): String =
        when {
            name.endsWith(".webp", true) -> "image/webp"
            name.endsWith(".jpg", true) || name.endsWith(".jpeg", true) -> "image/jpeg"
            name.endsWith(".gif", true) -> "image/gif"
            else -> "image/png"
        }
}
