package com.swordfish.lemuroid.app.shared.game

import com.swordfish.lemuroid.app.shared.hub.MultiplayerSessionConfig

/** Room metadata describes the host, never the ROM/core actually loaded on this device. */
internal object LocalNetplayIdentity {
    fun apply(
        config: MultiplayerSessionConfig,
        localCrcHex: String,
        localCoreVersion: String? = null,
    ): MultiplayerSessionConfig = config.copy(
        gameCrcHex = localCrcHex.trim(),
        // LibretroDroid 0.14.0 does not expose retro_get_system_info. Unknown stays unknown.
        coreVersion = localCoreVersion?.trim().orEmpty(),
    )
}
