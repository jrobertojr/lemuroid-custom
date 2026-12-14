package com.swordfish.lemuroid.app.tv.settings

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.core.widget.CompoundButtonCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.recyclerview.widget.RecyclerView
import com.swordfish.lemuroid.app.shared.hub.HubConfigManager
import com.swordfish.lemuroid.app.shared.hub.HubThemeVisuals
import com.swordfish.lemuroid.app.shared.input.InputDeviceManager
import com.swordfish.lemuroid.app.shared.settings.SettingsInteractor
import com.swordfish.lemuroid.app.tv.shared.TVBaseSettingsActivity
import com.swordfish.lemuroid.lib.injection.PerActivity
import com.swordfish.lemuroid.lib.injection.PerFragment
import com.swordfish.lemuroid.lib.storage.DirectoriesManager
import dagger.Provides
import dagger.android.ContributesAndroidInjector

class TVSettingsActivity : TVBaseSettingsActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val visuals = HubConfigManager.visualsFor(HubConfigManager.getActiveTheme(this))
        window.decorView.setBackgroundColor(visuals.surfaceBg.toArgb())
        if (savedInstanceState == null) {
            val fragment = TVSettingsFragmentWrapper()
            supportFragmentManager.beginTransaction().replace(android.R.id.content, fragment).commit()
        }
    }

    class TVSettingsFragmentWrapper : BaseSettingsFragmentWrapper() {
        private var lifecycleCallbacks: FragmentManager.FragmentLifecycleCallbacks? = null

        override fun createFragment(): Fragment {
            return TVSettingsFragment()
        }

        override fun onViewCreated(
            view: View,
            savedInstanceState: Bundle?,
        ) {
            super.onViewCreated(view, savedInstanceState)
            val visuals = HubConfigManager.visualsFor(HubConfigManager.getActiveTheme(requireContext()))
            view.setBackgroundColor(visuals.surfaceBg.toArgb())
            val callbacks =
                object : FragmentManager.FragmentLifecycleCallbacks() {
                    override fun onFragmentViewCreated(
                        fm: FragmentManager,
                        f: Fragment,
                        v: View,
                        savedInstanceState: Bundle?,
                    ) {
                        applyThemeToPreferenceTree(v, visuals)
                    }
                }
            lifecycleCallbacks = callbacks
            childFragmentManager.registerFragmentLifecycleCallbacks(callbacks, true)
        }

        override fun onDestroyView() {
            lifecycleCallbacks?.let { childFragmentManager.unregisterFragmentLifecycleCallbacks(it) }
            lifecycleCallbacks = null
            super.onDestroyView()
        }

        private fun applyThemeToPreferenceTree(
            root: View,
            visuals: HubThemeVisuals,
        ) {
            val surfaceBg = visuals.surfaceBg.toArgb()
            val cardSurface = visuals.cardSurface.toArgb()
            val accent = visuals.accent.toArgb()
            root.setBackgroundColor(surfaceBg)

            val res = root.resources
            val pkg = root.context.packageName
            val titleContainerId = res.getIdentifier("decor_title_container", "id", pkg)
            if (titleContainerId != 0) {
                root.findViewById<View>(titleContainerId)?.setBackgroundColor(cardSurface)
            }
            val titleId = res.getIdentifier("decor_title", "id", pkg)
            if (titleId != 0) {
                root.findViewById<TextView>(titleId)?.setTextColor(accent)
            }
            val mainFrameId = res.getIdentifier("main_frame", "id", pkg)
            if (mainFrameId != 0) {
                root.findViewById<View>(mainFrameId)?.setBackgroundColor(surfaceBg)
            }
            attachRecyclerStyling(root, visuals)
        }

        private fun attachRecyclerStyling(
            view: View,
            visuals: HubThemeVisuals,
        ) {
            if (view is RecyclerView) {
                view.setBackgroundColor(visuals.surfaceBg.toArgb())
                for (i in 0 until view.childCount) {
                    stylePreferenceItem(view.getChildAt(i), visuals)
                }
                view.addOnChildAttachStateChangeListener(
                    object : RecyclerView.OnChildAttachStateChangeListener {
                        override fun onChildViewAttachedToWindow(child: View) {
                            stylePreferenceItem(child, visuals)
                        }

                        override fun onChildViewDetachedFromWindow(child: View) = Unit
                    },
                )
                return
            }
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) {
                    attachRecyclerStyling(view.getChildAt(i), visuals)
                }
            }
        }

        private fun stylePreferenceItem(
            item: View,
            visuals: HubThemeVisuals,
        ) {
            val density = item.resources.displayMetrics.density
            val accent = visuals.accent.toArgb()
            val focusFill =
                ColorUtils.setAlphaComponent(accent, if (visuals.isLight) 34 else 48)
            val radius = visuals.cornerRadiusDp.coerceAtMost(18) * density
            val focusedDrawable =
                GradientDrawable().apply {
                    cornerRadius = radius
                    setColor(focusFill)
                    setStroke((2f * density).toInt().coerceAtLeast(2), accent)
                }
            val normalDrawable =
                GradientDrawable().apply {
                    cornerRadius = radius
                    setColor(Color.TRANSPARENT)
                }
            item.background =
                StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_focused), focusedDrawable)
                    addState(intArrayOf(android.R.attr.state_pressed), focusedDrawable)
                    addState(intArrayOf(), normalDrawable)
                }

            val textPrimary = visuals.textPrimary.toArgb()
            val textSecondary = visuals.textSecondary.toArgb()
            val textMuted = visuals.textMuted.toArgb()
            item.findViewById<TextView>(android.R.id.title)?.setTextColor(textPrimary)
            item.findViewById<TextView>(android.R.id.summary)?.setTextColor(textSecondary)
            item.findViewById<TextView>(android.R.id.text1)?.setTextColor(textPrimary)
            tintCompoundButtons(item, accent, textMuted, textPrimary)
        }

        private fun tintCompoundButtons(
            view: View,
            accent: Int,
            muted: Int,
            textPrimary: Int,
        ) {
            if (view is CompoundButton) {
                val tint =
                    ColorStateList(
                        arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                        intArrayOf(accent, muted),
                    )
                CompoundButtonCompat.setButtonTintList(view, tint)
                view.setTextColor(textPrimary)
            }
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) {
                    tintCompoundButtons(view.getChildAt(i), accent, muted, textPrimary)
                }
            }
        }
    }

    @dagger.Module
    abstract class Module {
        @PerFragment
        @ContributesAndroidInjector(modules = [TVSettingsFragment.Module::class])
        abstract fun tvSettingsFragment(): TVSettingsFragment

        @dagger.Module
        companion object {
            @Provides
            @PerActivity
            @JvmStatic
            fun settingsInteractor(
                activity: TVSettingsActivity,
                directoriesManager: DirectoriesManager,
            ) = SettingsInteractor(activity, directoriesManager)

            @Provides
            @PerActivity
            @JvmStatic
            fun gamePadPreferencesHelper(inputDeviceManager: InputDeviceManager) =
                GamePadPreferencesHelper(inputDeviceManager)
        }
    }
}
