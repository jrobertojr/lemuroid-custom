package com.swordfish.lemuroid.app.shared.deeplink

import java.net.URI

internal fun externalGameId(rawUri: String?, packageName: String): Int? {
    val uri = runCatching { URI(rawUri ?: return null) }.getOrNull() ?: return null
    if (!uri.scheme.equals("lemuroid", true) || !uri.host.equals(packageName, true)) return null
    val path = uri.path?.split('/')?.filter { it.isNotEmpty() } ?: return null
    if (path.size != 3 || path[0] != "play-game" || path[1] != "id") return null
    return path[2].toIntOrNull()?.takeIf { it > 0 }
}
