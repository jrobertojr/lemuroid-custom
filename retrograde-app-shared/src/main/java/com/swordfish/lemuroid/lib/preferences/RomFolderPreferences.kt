package com.swordfish.lemuroid.lib.preferences

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.swordfish.lemuroid.lib.R

/** The selected ROM tree is shared by the library, catalog and online processes. */
object RomFolderPreferences {
    const val CANONICAL_MARKER = "rom_folder_canonical_v1"
    fun get(context: Context): String? = selection(context).get()

    fun save(context: Context, uri: Uri) {
        selection(context).save(uri.toString())
    }

    private fun selection(context: Context) = RomFolderSelection(
        SharedPreferencesHelper.getSharedPreferences(context),
        SharedPreferencesHelper.getLegacySharedPreferences(context),
        context.getString(R.string.pref_key_extenral_folder),
    )

    /** Renew even when the user picks the same tree. Never revoke unrelated grants. */
    fun retainPermission(context: Context, uri: Uri, resultFlags: Int) {
        val flags = resultFlags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        require(flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0) { "A pasta não concedeu acesso de leitura." }
        context.contentResolver.takePersistableUriPermission(uri, flags)
        check(context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }) {
            "Não foi possível manter o acesso à pasta."
        }
    }

    /** Provider queries must run on IO. Unavailable storage never clears the saved tree. */
    fun isAccessible(context: Context): Boolean = runCatching {
        val raw = get(context) ?: return false
        val uri = Uri.parse(raw)
        context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission } &&
            DocumentFile.fromTreeUri(context, uri)?.let { it.isDirectory && it.canRead() } == true
    }.getOrDefault(false)
}

/** Preference-only policy, independently testable without a document provider. */
internal class RomFolderSelection(
    private val canonical: android.content.SharedPreferences,
    private val legacy: android.content.SharedPreferences,
    private val key: String,
) {
    fun get(): String? = synchronized(lock) {
        if (!canonical.getBoolean(MIGRATED, false)) {
            // Native pickers in previous releases wrote only legacy preferences.
            val selected = legacy.getString(key, null)?.takeIf { it.isNotBlank() }
                ?: canonical.getString(key, null)?.takeIf { it.isNotBlank() }
            if (!canonical.edit().putString(key, selected).putBoolean(MIGRATED, true).commit()) {
                return@synchronized selected // Existing legacy choice is still durable; retry migration later.
            }
        }
        canonical.getString(key, null)?.takeIf { it.isNotBlank() }
    }

    fun save(uri: String) = synchronized(lock) {
        require(uri.isNotBlank())
        check(canonical.edit().putString(key, uri).putBoolean(MIGRATED, true).commit())
        // Do not mirror into process-local preferences: that could overwrite unrelated
        // settings with a stale map from the catalog process.
        Unit
    }

    private companion object {
        const val MIGRATED = RomFolderPreferences.CANONICAL_MARKER
        val lock = Any()
    }
}
