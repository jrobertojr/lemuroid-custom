package com.swordfish.lemuroid.app.shared.settings

import android.content.SharedPreferences
import com.swordfish.lemuroid.lib.controller.ArcadeRacingDetector
import com.swordfish.lemuroid.lib.controller.ControllerConfig
import com.swordfish.lemuroid.lib.library.CoreID
import com.swordfish.lemuroid.lib.library.SystemCoreConfig
import com.swordfish.lemuroid.lib.library.SystemID
import com.swordfish.lemuroid.lib.library.db.entity.Game
import com.swordfish.lemuroid.lib.preferences.GamePreferencePolicy
import dagger.Lazy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ControllerConfigsManager(private val sharedPreferences: Lazy<SharedPreferences>) {
    suspend fun getControllerConfigs(
        systemId: SystemID,
        systemCoreConfig: SystemCoreConfig,
        game: Game? = null,
    ): Map<Int, ControllerConfig> =
        withContext(Dispatchers.IO) {
            val prefs = sharedPreferences.get()
            systemCoreConfig.controllerConfigs.entries
                .associate { (port, controllers) ->
                    val currentController =
                        resolveControllerConfig(
                            preferences = prefs,
                            systemId = systemId.dbname,
                            coreID = systemCoreConfig.coreID,
                            port = port,
                            controllers = controllers,
                            game = game,
                        )
                    port to currentController
                }
        }

    companion object {
        const val RACING_CONTROLLER_NAME = "racing"

        fun getSharedPreferencesId(
            systemId: String,
            coreID: CoreID,
            port: Int,
            game: Game? = null,
        ): String {
            val baseKey = getLegacySharedPreferencesId(systemId, coreID, port)
            if (game != null && ArcadeRacingDetector.isArcadeSystem(systemId)) {
                return "${baseKey}_game_${GamePreferencePolicy.gameKey(game.systemId, game.fileUri)}"
            }
            return baseKey
        }

        fun getLegacySharedPreferencesId(
            systemId: String,
            coreID: CoreID,
            port: Int,
        ) = "pref_key_controller_type_${systemId}_${coreID.coreName}_$port"

        fun resolveControllerConfig(
            preferences: SharedPreferences,
            systemId: String,
            coreID: CoreID,
            port: Int,
            controllers: List<ControllerConfig>,
            game: Game? = null,
        ): ControllerConfig {
            val effectiveKey = getSharedPreferencesId(systemId, coreID, port, game)
            val savedName = preferences.getString(effectiveKey, null)
            val explicitMatch =
                savedName?.let { name ->
                    if (ArcadeRacingDetector.isArcadeSystem(systemId) && game == null && name == RACING_CONTROLLER_NAME) {
                        null
                    } else {
                        controllers.firstOrNull { it.name == name }
                    }
                }
            if (explicitMatch != null) {
                return explicitMatch
            }
            return resolveDefaultControllerConfig(
                preferences = preferences,
                systemId = systemId,
                coreID = coreID,
                port = port,
                controllers = controllers,
                game = game,
            )
        }

        fun resolveDefaultControllerConfig(
            preferences: SharedPreferences,
            systemId: String,
            coreID: CoreID,
            port: Int,
            controllers: List<ControllerConfig>,
            game: Game? = null,
        ): ControllerConfig {
            if (!ArcadeRacingDetector.isArcadeSystem(systemId)) {
                return controllers.first()
            }

            // Preserve valid system-wide manual layouts while ignoring the old global wheel leak.
            val legacyName =
                preferences.getString(getLegacySharedPreferencesId(systemId, coreID, port), null)
            if (legacyName != null && legacyName != RACING_CONTROLLER_NAME) {
                controllers.firstOrNull { it.name == legacyName }?.let { return it }
            }

            // Genre is not an input scheme: only verified core + ROM mappings may auto-select a wheel.
            if (game != null && ArcadeRacingDetector.supportsSteeringWheelLayout(game, coreID)) {
                controllers.firstOrNull { it.name == RACING_CONTROLLER_NAME }?.let { return it }
            }

            // Fall back to Lemuroid's standard universal Arcade controller (default_4).
            return controllers.first()
        }

        fun getDefaultControllerName(
            preferences: SharedPreferences,
            systemId: String,
            coreID: CoreID,
            port: Int,
            controllers: List<ControllerConfig>,
            game: Game? = null,
        ): String =
            resolveDefaultControllerConfig(
                preferences = preferences,
                systemId = systemId,
                coreID = coreID,
                port = port,
                controllers = controllers,
                game = game,
            ).name
    }
}
