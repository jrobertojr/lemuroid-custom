package androidx.documentfile.provider

import android.net.Uri

/** Same-package test double for DocumentFile's package-private constructor. */
internal class FakeDocument(
    private val label: String,
    private val directory: Boolean = true,
    private val writable: Boolean = true,
    private val children: List<DocumentFile> = emptyList(),
    private val created: DocumentFile? = null,
    private val creationDenied: Boolean = false,
) : DocumentFile(null) {
    var createAttempts = 0
    override fun createDirectory(displayName: String): DocumentFile? {
        createAttempts++
        if (creationDenied) throw SecurityException("Revoked grant")
        return created
    }
    override fun listFiles(): Array<DocumentFile> = children.toTypedArray()
    override fun getName(): String = label
    override fun isDirectory(): Boolean = directory
    override fun canWrite(): Boolean = writable
    override fun canRead(): Boolean = true
    override fun exists(): Boolean = true
    override fun isFile(): Boolean = !directory
    override fun isVirtual(): Boolean = false
    override fun lastModified(): Long = 0
    override fun length(): Long = 0
    override fun getType(): String? = null
    override fun getUri(): Uri = throw UnsupportedOperationException()
    override fun createFile(mimeType: String, displayName: String): DocumentFile? = null
    override fun delete(): Boolean = false
    override fun renameTo(displayName: String): Boolean = false
}
