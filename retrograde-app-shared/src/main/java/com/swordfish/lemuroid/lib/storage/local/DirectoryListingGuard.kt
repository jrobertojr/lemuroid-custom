package com.swordfish.lemuroid.lib.storage.local

import java.io.IOException

/** Partial provider cursors must fail the scan before destructive library cleanup. */
internal fun requireCompleteDirectoryListing(loading: Boolean, error: String?) {
    if (loading) throw IOException("The ROM directory listing is still loading; retry synchronization.")
    if (!error.isNullOrBlank()) throw IOException("The ROM provider could not list the directory: $error")
}
