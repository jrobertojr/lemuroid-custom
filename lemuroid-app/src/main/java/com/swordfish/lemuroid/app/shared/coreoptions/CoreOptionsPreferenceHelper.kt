package com.swordfish.lemuroid.app.shared.coreoptions

import android.content.Context
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreference
import com.swordfish.lemuroid.R
import com.swordfish.lemuroid.app.shared.settings.ControllerConfigsManager
import com.swordfish.lemuroid.lib.controller.ControllerConfig
import com.swordfish.lemuroid.lib.core.CoreVariablesManager
import com.swordfish.lemuroid.lib.library.CoreID
import com.swordfish.lemuroid.lib.library.db.entity.Game
import com.swordfish.lemuroid.lib.preferences.SharedPreferencesHelper

object CoreOptionsPreferenceHelper {
    val BOOLEAN_SET = setOf("enabled", "disabled")

    fun addPreferences(
        preferenceScreen: PreferenceScreen,
        systemID: String,
        baseOptions: List<LemuroidCoreOption>,
        advancedOptions: List<LemuroidCoreOption>,
    ) {
        val context = preferenceScreen.context

        val title = context.getString(R.string.core_settings_category_preferences)
        val preferencesCategory = createCategory(preferenceScreen.context, preferenceScreen, title).apply { order = 0 }

        val allOptions = (baseOptions + advancedOptions).distinctBy { it.getKey() }
        val notice = Preference(context).apply {
            this.title = context.getString(R.string.core_options_scope)
            summary = context.getString(if (allOptions.isEmpty()) R.string.core_options_empty else R.string.core_options_restart_notice)
            isSelectable = false
            isIconSpaceReserved = false
        }
        preferencesCategory.addPreference(notice)
        val reset = Preference(context).apply {
            this.title = context.getString(R.string.core_options_reset)
            isEnabled = allOptions.isNotEmpty()
            isIconSpaceReserved = false
            setOnPreferenceClickListener {
                android.app.AlertDialog.Builder(context)
                    .setTitle(R.string.core_options_reset)
                    .setMessage(R.string.core_options_reset_message)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.core_options_reset) { _, _ ->
                        if (resetOptions(context, systemID, allOptions)) {
                            preferencesCategory.removeAll()
                            addPreferences(preferenceScreen, systemID,
                                baseOptions.map { it.resetSnapshot() }, advancedOptions.map { it.resetSnapshot() })
                            preferenceScreen.removePreference(preferencesCategory)
                        } else android.widget.Toast.makeText(context, R.string.core_options_save_failed, android.widget.Toast.LENGTH_LONG).show()
                    }.create().apply {
                        val dialogBack = com.swordfish.lemuroid.app.shared.hub.BackKeyPressTracker()
                        setOnKeyListener { _, keyCode, event ->
                            if (keyCode == android.view.KeyEvent.KEYCODE_BUTTON_B) {
                                when (event.action) {
                                    android.view.KeyEvent.ACTION_DOWN -> if (event.isCanceled) dialogBack.reset()
                                        else dialogBack.down(keyCode, event.repeatCount, event.downTime)
                                    android.view.KeyEvent.ACTION_UP -> if (dialogBack.up(keyCode, event.isCanceled, event.downTime)) dismiss()
                                }
                                true
                            } else false
                        }
                        show()
                        getButton(android.app.AlertDialog.BUTTON_NEGATIVE).requestFocus()
                    }
                true
            }
        }
        preferencesCategory.addPreference(reset)
        addPreferences(context, preferencesCategory, baseOptions, systemID)
        if (advancedOptions.isNotEmpty()) {
            val advanced = Preference(context).apply {
                this.title = context.getString(R.string.core_options_advanced)
                isSelectable = false
                isIconSpaceReserved = false
            }
            preferencesCategory.addPreference(advanced)
            addPreferences(context, preferencesCategory, advancedOptions, systemID)
        }
    }

    fun resetOptions(context: Context, systemID: String, options: List<LemuroidCoreOption>): Boolean {
        val coreName = options.firstOrNull()?.coreName ?: return true
        return resetCore(context, systemID, coreName)
    }

    fun resetCore(context: Context, systemID: String, coreName: String): Boolean {
        val prefs = SharedPreferencesHelper.getSharedPreferences(context)
        val editor = prefs.edit()
        val prefix = CoreVariablesManager.computeSharedPreferenceKey(CoreVariablesManager.additionalStorageName(coreName, ""), systemID)
        prefs.all.keys.filter { it.startsWith(prefix) }.forEach { editor.remove(it) }
        // Retain old preferences for other cores sharing a legacy key.
        editor.putBoolean(CoreVariablesManager.computeLegacyResetKey(systemID, coreName), true)
        return editor.commit()
    }

    fun addControllers(
        preferenceScreen: PreferenceScreen,
        systemID: String,
        coreID: CoreID,
        connectedGamePads: Int,
        controllers: Map<Int, List<ControllerConfig>>,
        game: Game? = null,
    ) {
        val visibleControllers =
            (0 until connectedGamePads)
                .map { it to controllers[it] }
                .filter { (_, controllers) -> controllers != null && controllers.size >= 2 }

        if (visibleControllers.isEmpty()) {
            return
        }

        val context = preferenceScreen.context
        val title = context.getString(R.string.core_settings_category_controllers)
        val category = createCategory(context, preferenceScreen, title)

        visibleControllers
            .forEach { (port, controllers) ->
                val preference = buildControllerPreference(context, systemID, coreID, port, controllers!!, game)
                category.addPreference(preference)
            }
    }

    private fun addPreferences(
        context: Context,
        preferenceGroup: PreferenceGroup,
        options: List<LemuroidCoreOption>,
        systemID: String,
    ) {
        options
            .map { convertToPreference(context, it, systemID) }
            .forEach { preferenceGroup.addPreference(it) }
    }

    private fun convertToPreference(
        context: Context,
        it: LemuroidCoreOption,
        systemID: String,
    ): Preference {
        return if (it.getEntriesValues().toSet() == BOOLEAN_SET) {
            buildSwitchPreference(context, it, systemID)
        } else {
            buildListPreference(context, it, systemID)
        }
    }

    private fun buildListPreference(
        context: Context,
        it: LemuroidCoreOption,
        systemID: String,
    ): ListPreference {
        val preference = ListPreference(context)
        preference.key = CoreVariablesManager.computeSharedPreferenceKey(it.getStorageName(), systemID)
        preference.title = it.getDisplayName(context)
        preference.entries = it.getEntries(context).toTypedArray()
        preference.entryValues = it.getEntriesValues().toTypedArray()
        preference.isPersistent = false
        val saved = SharedPreferencesHelper.getSharedPreferences(context).all[preference.key]
        preference.value = when (saved) {
            is String -> saved
            is Boolean -> if (saved) "enabled" else "disabled"
            else -> it.getFallbackValue(SharedPreferencesHelper.getSharedPreferences(context), systemID)
        }
        // PreferenceDataStore initializes even non-persistent preferences on attach.
        // Supply a fallback so attachment cannot clear the selected value.
        preference.setDefaultValue(preference.value)
        preference.setOnPreferenceChangeListener { _, value ->
            val ok = SharedPreferencesHelper.getSharedPreferences(context).edit().putString(preference.key, value as String).commit()
            if (!ok) android.widget.Toast.makeText(context, R.string.core_options_save_failed, android.widget.Toast.LENGTH_LONG).show()
            ok
        }
        preference.summaryProvider = ListPreference.SimpleSummaryProvider.getInstance()
        preference.isIconSpaceReserved = false
        return preference
    }

    private fun buildSwitchPreference(
        context: Context,
        it: LemuroidCoreOption,
        systemID: String,
    ): SwitchPreference {
        val preference = SwitchPreference(context)
        preference.key = CoreVariablesManager.computeSharedPreferenceKey(it.getStorageName(), systemID)
        preference.title = it.getDisplayName(context)
        preference.isPersistent = false
        val saved = SharedPreferencesHelper.getSharedPreferences(context).all[preference.key]
        preference.isChecked = when (saved) {
            is Boolean -> saved
            is String -> saved == "enabled"
            else -> it.getFallbackValue(SharedPreferencesHelper.getSharedPreferences(context), systemID) == "enabled"
        }
        preference.setDefaultValue(preference.isChecked)
        preference.setOnPreferenceChangeListener { _, value ->
            val ok = SharedPreferencesHelper.getSharedPreferences(context).edit().putBoolean(preference.key, value as Boolean).commit()
            if (!ok) android.widget.Toast.makeText(context, R.string.core_options_save_failed, android.widget.Toast.LENGTH_LONG).show()
            ok
        }
        preference.isIconSpaceReserved = false
        return preference
    }

    private fun buildControllerPreference(
        context: Context,
        systemID: String,
        coreID: CoreID,
        port: Int,
        controllerConfigs: List<ControllerConfig>,
        game: Game? = null,
    ): Preference {
        val preference = ListPreference(context)
        val preferences = SharedPreferencesHelper.getSharedPreferences(context)
        val defaultName =
            ControllerConfigsManager.getDefaultControllerName(
                preferences = preferences,
                systemId = systemID,
                coreID = coreID,
                port = port,
                controllers = controllerConfigs,
                game = game,
            )
        preference.key = ControllerConfigsManager.getSharedPreferencesId(systemID, coreID, port, game)
        preference.title = context.getString(R.string.core_settings_controller, (port + 1).toString())
        preference.entries = controllerConfigs.map { context.getString(it.displayName) }.toTypedArray()
        preference.entryValues = controllerConfigs.map { it.name }.toTypedArray()
        preference.summaryProvider = ListPreference.SimpleSummaryProvider.getInstance()
        preference.isIconSpaceReserved = false
        preference.setDefaultValue(defaultName)
        return preference
    }

    private fun createCategory(
        context: Context,
        preferenceScreen: PreferenceScreen,
        title: String,
    ): PreferenceCategory {
        val category = PreferenceCategory(context)
        preferenceScreen.addPreference(category)
        category.title = title
        category.isIconSpaceReserved = false
        return category
    }
}
