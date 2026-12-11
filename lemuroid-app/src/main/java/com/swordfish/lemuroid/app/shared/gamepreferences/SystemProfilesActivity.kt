package com.swordfish.lemuroid.app.shared.gamepreferences

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.KeyEvent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ScrollView
import com.swordfish.lemuroid.lib.library.GameSystem
import com.swordfish.lemuroid.lib.preferences.GamePreferencesManager
import com.swordfish.lemuroid.lib.preferences.PerformanceProfile
import com.swordfish.lemuroid.lib.preferences.SharedPreferencesHelper

class SystemProfilesActivity : Activity() {
    private val controllerBack = com.swordfish.lemuroid.app.shared.hub.BackKeyPressTracker()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val preferences = GamePreferencesManager(SharedPreferencesHelper.getSharedPreferences(this))
        val names = (listOf(getString(com.swordfish.lemuroid.R.string.performance_profile_inherit_global)) +
            PerformanceProfile.displayOrder.map { PerformanceProfileUi.name(this, it) }).toTypedArray()
        val profiles = listOf(null) + PerformanceProfile.displayOrder
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (24 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
        }
        column.addView(TextView(this).apply {
            text = getString(com.swordfish.lemuroid.R.string.performance_profile_system_help,
                getString(com.swordfish.lemuroid.R.string.settings_description_system_performance_profiles),
                getString(com.swordfish.lemuroid.R.string.performance_profile_next_launch))
            textSize = 16f
            setPadding(8, 8, 8, 16)
        })
        column.addView(Button(this).apply {
            text = getString(com.swordfish.lemuroid.R.string.settings_title_profile_rendering)
            isAllCaps = false
            setOnClickListener { PerformanceProfileUi.showHelp(this@SystemProfilesActivity) }
        }, LinearLayout.LayoutParams(-1, -2))
        GameSystem.all().forEach { system ->
            column.addView(Button(this).apply {
                isAllCaps = false
                fun refresh() { text = "${getString(system.titleResId)}: ${names[profiles.indexOf(preferences.getSystemProfileOverride(system.id))]}" }
                refresh()
                setOnClickListener {
                    val dialog = AlertDialog.Builder(this@SystemProfilesActivity).setTitle(getString(system.titleResId))
                        .setSingleChoiceItems(names, profiles.indexOf(preferences.getSystemProfileOverride(system.id))) { dialog, which ->
                            if (preferences.setSystemProfileOverride(system.id, profiles[which])) { refresh(); dialog.dismiss() }
                        }.setNegativeButton("Cancelar", null).create()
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
                    controllerBack.reset()
                    dialog.setOnDismissListener { controllerBack.reset(); dialogBack.reset() }
                    dialog.show()
                }
            }, LinearLayout.LayoutParams(-1, -2))
        }
        setContentView(ScrollView(this).apply { addView(column) })
        column.getChildAt(1)?.requestFocus()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode != KeyEvent.KEYCODE_BUTTON_B || event == null) return super.onKeyDown(keyCode, event)
        if (event.isCanceled) controllerBack.reset()
        else controllerBack.down(keyCode, event.repeatCount, event.downTime)
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode != KeyEvent.KEYCODE_BUTTON_B || event == null) return super.onKeyUp(keyCode, event)
        if (controllerBack.up(keyCode, event.isCanceled, event.downTime)) finish()
        return true
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        if (!hasFocus) controllerBack.reset()
        super.onWindowFocusChanged(hasFocus)
    }

    override fun onPause() {
        controllerBack.reset()
        super.onPause()
    }
}
