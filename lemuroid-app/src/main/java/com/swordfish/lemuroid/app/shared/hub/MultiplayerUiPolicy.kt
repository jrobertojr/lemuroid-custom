package com.swordfish.lemuroid.app.shared.hub

/** UI decisions shared by the dashboard and its regression tests. */
internal object MultiplayerUiPolicy {
    fun directPort(text: String): Int? = text.toIntOrNull()?.takeIf { it in 1..65535 }

    fun sessionPort(direct: Boolean, kaillera: Boolean, customPort: Int, presetPort: Int): Int =
        when {
            direct -> customPort
            kaillera -> 27888
            else -> presetPort
        }

    fun restoredSelection(ids: List<String>, selectedId: String?, previousIndex: Int): Int =
        ids.indexOf(selectedId).takeIf { it >= 0 }
            ?: previousIndex.coerceIn(0, (ids.size - 1).coerceAtLeast(0))

    // Silence is uncertainty, not proof that an otherwise idle UDP server disconnected.
    fun confirmationOverdue(loggedIn: Boolean, lastMessageNs: Long, nowNs: Long): Boolean =
        loggedIn && nowNs - lastMessageNs >= 45_000_000_000L
}
