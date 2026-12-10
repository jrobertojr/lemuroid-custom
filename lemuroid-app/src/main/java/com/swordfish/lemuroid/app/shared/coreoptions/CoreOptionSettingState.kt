package com.swordfish.lemuroid.app.shared.coreoptions

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.alorma.compose.settings.storage.base.SettingValueState
import com.swordfish.lemuroid.R
import com.swordfish.lemuroid.lib.core.CoreVariablesManager
import com.swordfish.lemuroid.lib.preferences.SharedPreferencesHelper

/** Reading/opening a settings page must never create a manual override. */
class CoreOptionSettingState(private val context: Context, systemID: String, private val option: LemuroidCoreOption) : SettingValueState<Int> {
    private val preferences = SharedPreferencesHelper.getSharedPreferences(context)
    private val key = CoreVariablesManager.computeSharedPreferenceKey(option.getStorageName(), systemID)
    private val values = option.getEntriesValues()
    private val fallback = option.getFallbackValue(preferences, systemID)
    private var selected by mutableStateOf(when (val saved = preferences.all[key]) {
        is String -> saved
        is Boolean -> if (saved) "enabled" else "disabled"
        else -> fallback
    })
    override var value: Int
        get() = values.indexOf(selected).takeIf { it >= 0 } ?: values.indexOf(fallback).coerceAtLeast(0)
        set(index) {
            val next = values.getOrNull(index) ?: return
            if (preferences.edit().putString(key, next).commit()) selected = next
            else Toast.makeText(context, R.string.core_options_save_failed, Toast.LENGTH_LONG).show()
        }
    override fun reset() { value = values.indexOf(option.getResetValue()).coerceAtLeast(0) }
}
