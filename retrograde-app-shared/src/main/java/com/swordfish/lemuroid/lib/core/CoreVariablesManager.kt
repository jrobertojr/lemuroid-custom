package com.swordfish.lemuroid.lib.core

import android.content.SharedPreferences
import com.swordfish.lemuroid.lib.library.SystemCoreConfig
import com.swordfish.lemuroid.lib.library.CoreID
import com.swordfish.lemuroid.lib.library.isIsolatedArm32Experimental
import com.swordfish.lemuroid.lib.library.SystemID
import com.swordfish.lemuroid.lib.preferences.PerformanceProfile
import com.swordfish.lemuroid.lib.preferences.PerformanceProfileManager
import dagger.Lazy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class CoreVariablesManager(private val sharedPreferences: Lazy<SharedPreferences>) {
    suspend fun getOptionsForCore(
        systemID: SystemID,
        systemCoreConfig: SystemCoreConfig,
        performanceProfile: PerformanceProfile? = null,
    ): List<CoreVariable> {
        val profile = performanceProfile ?: PerformanceProfileManager.getProfileFromPreferences(sharedPreferences.get())
        val profileOverrides =
            PerformanceProfileManager.getCoreOverridesForProfile(
                profile,
                systemID,
                systemCoreConfig.coreID,
            )
        val coreVariables = retrieveCustomCoreVariables(systemID, systemCoreConfig)
        return mergeCoreOptions(systemCoreConfig.defaultSettings, profileOverrides, coreVariables)
    }

    private suspend fun retrieveCustomCoreVariables(
        systemID: SystemID,
        systemCoreConfig: SystemCoreConfig,
    ): List<CoreVariable> =
        withContext(Dispatchers.IO) {
            readManualOptions(
                sharedPreferences.get().all,
                systemID.dbname,
                systemCoreConfig.coreID.name,
                (systemCoreConfig.exposedSettings + systemCoreConfig.exposedAdvancedSettings).map { it.key },
            )
        }

    companion object {
        private const val RETRO_OPTION_PREFIX = "cv"

        fun readManualOptions(
            values: Map<String, *>, systemID: String, coreName: String, legacyKeys: List<String>,
        ): List<CoreVariable> {
            fun optionValue(value: Any?): String? = when (value) {
                is Boolean -> if (value) "enabled" else "disabled"
                is String -> value
                else -> null
            }
            val result = linkedMapOf<String, String>()
            if (CoreID.entries.none { it.name == coreName && it.isIsolatedArm32Experimental() } && values[computeLegacyResetKey(systemID, coreName)] != true) {
                legacyKeys.forEach { key -> optionValue(values[computeSharedPreferenceKey(key, systemID)])?.let { result[key] = it } }
            }
            val prefix = computeSharedPreferenceKey(additionalStorageName(coreName, ""), systemID)
            values.forEach { (key, value) ->
                if (key.startsWith(prefix) && key.length > prefix.length) {
                    optionValue(value)?.let { result[key.removePrefix(prefix)] = it }
                }
            }
            return result.map { (key, value) -> CoreVariable(key, value) }
        }

        fun computeLegacyResetKey(systemID: String, coreName: String): String = "core_options_reset_${systemID}_$coreName"

        // Extra options are isolated even when two cores advertise an identical variable name.
        fun additionalStorageName(coreName: String, variable: String): String = "extra_${coreName}__$variable"

        /** Later lists win: explicit player preferences always override profile budgets. */
        fun mergeCoreOptions(
            defaults: List<CoreVariable>,
            profile: List<CoreVariable>,
            manual: List<CoreVariable>,
        ): List<CoreVariable> =
            (defaults + profile + manual).associate { it.key to it.value }
                .map { (key, value) -> CoreVariable(key, value) }

        fun computeSharedPreferenceKey(
            retroVariableName: String,
            systemID: String,
        ): String {
            return "${computeSharedPreferencesPrefix(systemID)}$retroVariableName"
        }

        fun computeOriginalKey(
            sharedPreferencesKey: String,
            systemID: String,
        ): String {
            return sharedPreferencesKey.replace(computeSharedPreferencesPrefix(systemID), "")
        }

        private fun computeSharedPreferencesPrefix(systemID: String): String {
            return "${RETRO_OPTION_PREFIX}_${systemID}_"
        }
    }
}
