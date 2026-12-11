package com.swordfish.lemuroid.app.shared.gamepreferences

import android.content.Context
import android.app.AlertDialog
import android.view.KeyEvent
import android.widget.ScrollView
import android.widget.TextView
import com.swordfish.lemuroid.R
import com.swordfish.lemuroid.lib.preferences.PerformanceProfile

/** Display order is independent from enum ordinals and the values stored in preferences. */
object PerformanceProfileUi {
    fun name(context: Context, profile: PerformanceProfile): String =
        context.resources.getStringArray(R.array.pref_key_performance_profile_names)[index(profile)]

    fun description(context: Context, profile: PerformanceProfile): String =
        context.resources.getStringArray(R.array.pref_key_performance_profile_descriptions)[index(profile)]

    fun overview(context: Context): String = PerformanceProfile.displayOrder.joinToString("\n\n") {
        "${name(context, it)}: ${description(context, it)}"
    }

    fun showHelp(context: Context) {
        val padding = (24 * context.resources.displayMetrics.density).toInt()
        val content = TextView(context).apply {
            text = context.getString(R.string.performance_profile_help_body,
                overview(context), context.getString(R.string.settings_description_profile_rendering),
                context.getString(R.string.performance_profile_next_launch))
            textSize = 16f
            setPadding(padding, padding, padding, padding)
        }
        val scroll = ScrollView(context).apply { addView(content); isFocusable = true }
        val dialog = AlertDialog.Builder(context)
            .setTitle(R.string.settings_title_profile_rendering)
            .setView(scroll)
            .setPositiveButton(R.string.ok, null)
            .create()
        val dialogBack = com.swordfish.lemuroid.app.shared.hub.BackKeyPressTracker()
        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BUTTON_B) {
                when (event.action) {
                    KeyEvent.ACTION_DOWN -> if (event.isCanceled) dialogBack.reset()
                        else dialogBack.down(keyCode, event.repeatCount, event.downTime)
                    KeyEvent.ACTION_UP -> if (dialogBack.up(keyCode, event.isCanceled, event.downTime)) dialog.dismiss()
                }
                true
            } else false
        }
        dialog.show()
        scroll.requestFocus()
    }

    private fun index(profile: PerformanceProfile) = PerformanceProfile.displayOrder.indexOf(profile)
}
