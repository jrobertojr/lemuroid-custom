package com.swordfish.lemuroid.app.tv.gamemenu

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
import com.swordfish.lemuroid.app.shared.GameMenuContract
import com.swordfish.lemuroid.app.shared.coreoptions.LemuroidCoreOption
import com.swordfish.lemuroid.app.shared.hub.HubConfigManager
import com.swordfish.lemuroid.app.shared.hub.HubThemeVisuals
import com.swordfish.lemuroid.app.shared.input.InputDeviceManager
import com.swordfish.lemuroid.app.tv.shared.TVBaseSettingsActivity
import com.swordfish.lemuroid.lib.library.SystemCoreConfig
import com.swordfish.lemuroid.lib.library.db.entity.Game
import com.swordfish.lemuroid.lib.saves.StatesManager
import com.swordfish.lemuroid.lib.saves.StatesPreviewManager
import java.security.InvalidParameterException
import javax.inject.Inject

class TVGameMenuActivity : TVBaseSettingsActivity() {
    @Inject
    lateinit var statesManager: StatesManager

    @Inject
    lateinit var statesPreviewManager: StatesPreviewManager

    @Inject
    lateinit var inputDeviceManager: InputDeviceManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            val game =
                intent.extras?.getSerializable(GameMenuContract.EXTRA_GAME) as Game?
                    ?: throw InvalidParameterException("Missing EXTRA_GAME")

            val core =
                intent.extras?.getSerializable(
                    GameMenuContract.EXTRA_SYSTEM_CORE_CONFIG,
                ) as SystemCoreConfig?
                    ?: throw InvalidParameterException("Missing EXTRA_SYSTEM_CORE_CONFIG")

            val options =
                intent.extras?.getSerializable(
                    GameMenuContract.EXTRA_CORE_OPTIONS,
                ) as Array<LemuroidCoreOption>?
                    ?: throw InvalidParameterException("Missing EXTRA_CORE_OPTIONS")

            val advancedOptions =
                intent.extras?.getSerializable(
                    GameMenuContract.EXTRA_ADVANCED_CORE_OPTIONS,
                ) as Array<LemuroidCoreOption>?
                    ?: throw InvalidParameterException("Missing EXTRA_ADVANCED_CORE_OPTIONS")

            val numDisks =
                intent.extras?.getInt(GameMenuContract.EXTRA_DISKS)
                    ?: throw InvalidParameterException("Missing EXTRA_DISKS")

            val currentDisk =
                intent.extras?.getInt(GameMenuContract.EXTRA_CURRENT_DISK)
                    ?: throw InvalidParameterException("Missing EXTRA_CURRENT_DISK")

            val audioEnabled =
                intent.extras?.getBoolean(GameMenuContract.EXTRA_AUDIO_ENABLED)
                    ?: throw InvalidParameterException("Missing EXTRA_AUDIO_ENABLED")

            val fastForwardEnabled =
                intent.extras?.getBoolean(GameMenuContract.EXTRA_FAST_FORWARD)
                    ?: throw InvalidParameterException("Missing EXTRA_FAST_FORWARD")

            val fastForwardSupported =
                intent.extras?.getBoolean(GameMenuContract.EXTRA_FAST_FORWARD_SUPPORTED)
                    ?: throw InvalidParameterException("Missing EXTRA_FAST_FORWARD_SUPPORTED")

            val multiplayerActive =
                intent.extras?.getBoolean(GameMenuContract.EXTRA_MULTIPLAYER_ACTIVE, false) ?: false

            val multiplayerIsHost =
                intent.extras?.getBoolean(GameMenuContract.EXTRA_MULTIPLAYER_IS_HOST, false) ?: false

            val multiplayerIsPlaying =
                intent.extras?.getBoolean(GameMenuContract.EXTRA_MULTIPLAYER_IS_PLAYING, true) ?: true

            val multiplayerStatus =
                intent.extras?.getString(GameMenuContract.EXTRA_MULTIPLAYER_STATUS).orEmpty()

            val multiplayerAddress =
                intent.extras?.getString(GameMenuContract.EXTRA_MULTIPLAYER_ADDRESS).orEmpty()

            val multiplayerPingMs =
                intent.extras?.getInt(GameMenuContract.EXTRA_MULTIPLAYER_PING_MS, -1) ?: -1

            val multiplayerCanResync =
                intent.extras?.getBoolean(GameMenuContract.EXTRA_MULTIPLAYER_CAN_RESYNC, false) ?: false

            val fragment =
                TVGameMenuFragmentWrapper(
                    statesManager,
                    statesPreviewManager,
                    inputDeviceManager,
                    game,
                    core,
                    options,
                    advancedOptions,
                    numDisks,
                    currentDisk,
                    audioEnabled,
                    fastForwardEnabled,
                    fastForwardSupported,
                    multiplayerActive,
                    multiplayerIsHost,
                    multiplayerIsPlaying,
                    multiplayerStatus,
                    multiplayerAddress,
                    multiplayerPingMs,
                    multiplayerCanResync,
                )
            supportFragmentManager.beginTransaction().replace(android.R.id.content, fragment)
                .commit()
        }
    }

    private var suppressExitTransition = false

    fun markQuitting() {
        suppressExitTransition = true
    }

    override fun finish() {
        super.finish()
        if (suppressExitTransition) {
            overridePendingTransition(0, 0)
        } else {
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        }
    }

    class TVGameMenuFragmentWrapper(
        private val statesManager: StatesManager,
        private val statesPreviewManager: StatesPreviewManager,
        private val inputDeviceManager: InputDeviceManager,
        private val game: Game,
        private val systemCoreConfig: SystemCoreConfig,
        private val coreOptions: Array<LemuroidCoreOption>,
        private val advancedCoreOptions: Array<LemuroidCoreOption>,
        private val numDisks: Int,
        private val currentDisk: Int,
        private val audioEnabled: Boolean,
        private val fastForwardEnabled: Boolean,
        private val fastForwardSupported: Boolean,
        private val multiplayerActive: Boolean = false,
        private val multiplayerIsHost: Boolean = false,
        private val multiplayerIsPlaying: Boolean = true,
        private val multiplayerStatus: String = "",
        private val multiplayerAddress: String = "",
        private val multiplayerPingMs: Int = -1,
        private val multiplayerCanResync: Boolean = false,
    ) : BaseSettingsFragmentWrapper() {
        private var lifecycleCallbacks: FragmentManager.FragmentLifecycleCallbacks? = null

        override fun createFragment(): Fragment {
            return TVGameMenuFragment(
                statesManager,
                statesPreviewManager,
                inputDeviceManager,
                game,
                systemCoreConfig,
                coreOptions,
                advancedCoreOptions,
                numDisks,
                currentDisk,
                audioEnabled,
                fastForwardEnabled,
                fastForwardSupported,
                multiplayerActive,
                multiplayerIsHost,
                multiplayerIsPlaying,
                multiplayerStatus,
                multiplayerAddress,
                multiplayerPingMs,
                multiplayerCanResync,
            )
        }

        override fun onViewCreated(
            view: View,
            savedInstanceState: Bundle?,
        ) {
            super.onViewCreated(view, savedInstanceState)
            val visuals = HubConfigManager.visualsFor(HubConfigManager.getActiveTheme(requireContext()))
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
}
