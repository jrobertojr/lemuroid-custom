package com.swordfish.lemuroid.app.shared.coreoptions

import android.app.AlertDialog
import android.content.Context
import android.view.KeyEvent
import android.widget.ArrayAdapter
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import com.swordfish.lemuroid.lib.core.CoreVariable
import com.swordfish.lemuroid.R
import com.swordfish.lemuroid.lib.core.CoreVariablesManager
import com.swordfish.lemuroid.lib.library.GameSystem
import com.swordfish.lemuroid.lib.library.SystemCoreConfig
import com.swordfish.lemuroid.lib.preferences.PerformanceProfile
import com.swordfish.lemuroid.lib.preferences.PerformanceProfileManager
import com.swordfish.lemuroid.lib.preferences.SharedPreferencesHelper

/** Last actual option definitions, so a bad setting can be recovered before loading a ROM. */
object CoreOptionsCatalog {
    private fun catalogKey(system: String, core: String) = "core_options_catalog_${system}_$core"

    fun remember(context: Context, system: String, core: String, options: List<CoreOption>) {
        val prefs = SharedPreferencesHelper.getSharedPreferences(context)
        val json = JSONArray().apply {
            options.forEach { option -> put(JSONObject().put("key", option.variable.key).put("name", option.name)
                .put("values", JSONArray(option.optionValues))) }
        }.toString()
        val key = catalogKey(system, core)
        if (prefs.getString(key, null) != json) prefs.edit().putString(key, json).apply()
    }

    fun show(context: Context, system: GameSystem, config: SystemCoreConfig, profile: PerformanceProfile) {
        val prefs = SharedPreferencesHelper.getSharedPreferences(context)
        val options: List<CoreOption> = runCatching {
            val json = JSONArray(prefs.getString(catalogKey(system.id.dbname, config.coreID.name), "[]"))
            (0 until json.length()).mapNotNull { index ->
                runCatching {
                    val row = json.getJSONObject(index)
                    val entries = row.getJSONArray("values")
                    val values = (0 until entries.length()).map { entries.getString(it) }.filter { it.isNotBlank() }.distinct()
                    val key = row.getString("key")
                    require(key.isNotBlank() && values.isNotEmpty())
                    CoreOption(CoreVariable(key, values.first()), row.getString("name"), values).forSupportedFrontend()
                }.getOrNull()
            }
        }.getOrDefault(emptyList())
        val defaults = CoreVariablesManager.mergeCoreOptions(config.defaultSettings,
            PerformanceProfileManager.getCoreOverridesForProfile(profile, system.id, config.coreID), emptyList()).associate { it.key to it.value }
        val curated = (config.exposedSettings + config.exposedAdvancedSettings).associateBy { it.key }
        fun readManual() = CoreVariablesManager.readManualOptions(prefs.all, system.id.dbname, config.coreID.name, curated.keys.toList()).associate { it.key to it.value }
        var manual = readManual()
        fun current(option: CoreOption): String = manual[option.variable.key]
            ?: defaults[option.variable.key] ?: option.optionValues.first()
        val labels = { options.map { "${it.name}: ${current(it)}" } }
        val adapter = ArrayAdapter(context, android.R.layout.simple_list_item_1, labels().toMutableList())
        val builder = AlertDialog.Builder(context).setTitle("${config.coreID.coreDisplayName} — ${context.getString(R.string.game_menu_settings)}")
            .setNeutralButton(R.string.core_options_reset, null)
            .setNegativeButton(android.R.string.cancel, null)
        if (options.isEmpty()) builder.setMessage(R.string.core_options_catalog_empty)
        else {
            builder.setAdapter(adapter, null)
            builder.setCustomTitle(android.widget.TextView(context).apply {
                text = context.getString(R.string.core_options_dialog_title, config.coreID.coreDisplayName,
                    context.getString(R.string.core_options_scope), context.getString(R.string.core_options_restart_notice))
                textSize = 16f
                val padding = (20 * context.resources.displayMetrics.density).toInt()
                setPadding(padding, padding, padding, padding)
            })
        }
        val dialog = builder.create()
        fun refresh() { manual = readManual(); adapter.clear(); adapter.addAll(labels()); adapter.notifyDataSetChanged() }
        showForController(dialog)
        dialog.listView?.setOnItemClickListener { _, _, index, _ ->
            val option = options[index]
            val choice = AlertDialog.Builder(context).setTitle(option.name)
                .setSingleChoiceItems(option.optionValues.toTypedArray(), option.optionValues.indexOf(current(option))) { selectedDialog, which ->
                    val key = CoreVariablesManager.computeSharedPreferenceKey(
                        CoreVariablesManager.additionalStorageName(config.coreID.name, option.variable.key), system.id.dbname)
                    if (prefs.edit().putString(key, option.optionValues[which]).commit()) {
                        selectedDialog.dismiss()
                        refresh()
                    } else Toast.makeText(context, R.string.core_options_save_failed, Toast.LENGTH_LONG).show()
                }.setNegativeButton(android.R.string.cancel, null).create()
            showForController(choice)
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            val confirm = AlertDialog.Builder(context).setTitle(R.string.core_options_reset).setMessage(R.string.core_options_reset_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.core_options_reset) { _, _ ->
                    if (CoreOptionsPreferenceHelper.resetCore(context, system.id.dbname, config.coreID.name)) refresh()
                    else Toast.makeText(context, R.string.core_options_save_failed, Toast.LENGTH_LONG).show()
                }.create()
            showForController(confirm)
        }
    }

    private fun showForController(dialog: AlertDialog) {
        val dialogBack = com.swordfish.lemuroid.app.shared.hub.BackKeyPressTracker()
        dialog.setOnKeyListener { _, code, event ->
            if (code == KeyEvent.KEYCODE_BUTTON_B) {
                when (event.action) {
                    KeyEvent.ACTION_DOWN -> if (event.isCanceled) dialogBack.reset()
                        else dialogBack.down(code, event.repeatCount, event.downTime)
                    KeyEvent.ACTION_UP -> if (dialogBack.up(code, event.isCanceled, event.downTime)) dialog.dismiss()
                }
                true
            } else false
        }
        dialog.show()
        // Reset dialogs keep Cancel as the initial action.
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.requestFocus()
    }
}
