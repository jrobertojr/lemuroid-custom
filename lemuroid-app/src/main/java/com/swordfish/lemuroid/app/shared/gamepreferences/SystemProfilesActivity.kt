package com.swordfish.lemuroid.app.shared.gamepreferences

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ScrollView
import androidx.compose.ui.graphics.toArgb
import com.swordfish.lemuroid.app.shared.hub.HubConfigManager
import com.swordfish.lemuroid.app.shared.hub.HubThemeVisuals
import com.swordfish.lemuroid.lib.library.GameSystem
import com.swordfish.lemuroid.lib.preferences.GamePreferencesManager
import com.swordfish.lemuroid.lib.preferences.PerformanceProfile
import com.swordfish.lemuroid.lib.preferences.SharedPreferencesHelper

class SystemProfilesActivity : Activity() {
    private val controllerBack = com.swordfish.lemuroid.app.shared.hub.BackKeyPressTracker()

    private fun buildButtonBackground(visuals: HubThemeVisuals, isAccent: Boolean = false): StateListDrawable {
        val density = resources.displayMetrics.density
        val radius = visuals.cornerRadiusDp.coerceAtMost(20) * density
        val normal = GradientDrawable().apply {
            cornerRadius = radius
            setColor(if (isAccent) visuals.accent.toArgb() else visuals.cardSurface.toArgb())
            setStroke(
                (1.5f * density).toInt().coerceAtLeast(1),
                if (isAccent) visuals.accent.toArgb() else visuals.cardBorder.toArgb(),
            )
        }
        val focused = GradientDrawable().apply {
            cornerRadius = radius
            setColor(if (isAccent) visuals.secondaryAccent.toArgb() else visuals.accent.toArgb())
            setStroke((2.5f * density).toInt().coerceAtLeast(2), visuals.accent.toArgb())
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(android.R.attr.state_pressed), focused)
            addState(intArrayOf(), normal)
        }
    }

    private fun buildButtonTextColors(visuals: HubThemeVisuals, isAccent: Boolean = false): ColorStateList {
        val focusedColor = visuals.accentContrast.toArgb()
        val normalColor = if (isAccent) visuals.accentContrast.toArgb() else visuals.textPrimary.toArgb()
        return ColorStateList(
            arrayOf(
                intArrayOf(android.R.attr.state_focused),
                intArrayOf(android.R.attr.state_pressed),
                intArrayOf(),
            ),
            intArrayOf(focusedColor, focusedColor, normalColor),
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val visuals = HubConfigManager.visualsFor(HubConfigManager.getActiveTheme(this))
        val density = resources.displayMetrics.density
        val dialogTheme =
            if (visuals.isLight) {
                android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
            } else {
                android.R.style.Theme_DeviceDefault_Dialog_Alert
            }
        window.decorView.setBackgroundColor(visuals.surfaceBg.toArgb())

        val preferences = GamePreferencesManager(SharedPreferencesHelper.getSharedPreferences(this))
        val names = (listOf(getString(com.swordfish.lemuroid.R.string.performance_profile_inherit_global)) +
            PerformanceProfile.displayOrder.map { PerformanceProfileUi.name(this, it) }).toTypedArray()
        val profiles = listOf(null) + PerformanceProfile.displayOrder
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (24 * density).toInt()
            setPadding(padding, padding, padding, padding)
            setBackgroundColor(visuals.surfaceBg.toArgb())
        }
        val hPad = (16 * density).toInt()
        val vPad = (13 * density).toInt()
        column.addView(TextView(this).apply {
            text = getString(com.swordfish.lemuroid.R.string.performance_profile_system_help,
                getString(com.swordfish.lemuroid.R.string.settings_description_system_performance_profiles),
                getString(com.swordfish.lemuroid.R.string.performance_profile_next_launch))
            textSize = 16f
            setTextColor(visuals.textSecondary.toArgb())
            setPadding(8, 8, 8, 16)
        })
        column.addView(Button(this).apply {
            text = getString(com.swordfish.lemuroid.R.string.settings_title_profile_rendering)
            isAllCaps = false
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(hPad, vPad, hPad, vPad)
            minHeight = (48 * density).toInt()
            background = buildButtonBackground(visuals, isAccent = true)
            setTextColor(buildButtonTextColors(visuals, isAccent = true))
            setTypeface(typeface, Typeface.BOLD)
            setOnClickListener { PerformanceProfileUi.showHelp(this@SystemProfilesActivity) }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (6 * density).toInt() })
        GameSystem.all().forEach { system ->
            column.addView(Button(this).apply {
                isAllCaps = false
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setPadding(hPad, vPad, hPad, vPad)
                minHeight = (48 * density).toInt()
                background = buildButtonBackground(visuals)
                setTextColor(buildButtonTextColors(visuals))
                fun refresh() { text = "${getString(system.titleResId)}: ${names[profiles.indexOf(preferences.getSystemProfileOverride(system.id))]}" }
                refresh()
                setOnClickListener {
                    val dialog = AlertDialog.Builder(this@SystemProfilesActivity, dialogTheme).setTitle(getString(system.titleResId))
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
                    dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(visuals.accent.toArgb())
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (8 * density).toInt() })
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(visuals.surfaceBg.toArgb())
            addView(column)
        })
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
