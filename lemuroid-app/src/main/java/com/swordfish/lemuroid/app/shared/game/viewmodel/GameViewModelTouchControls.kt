package com.swordfish.lemuroid.app.shared.game.viewmodel

import android.view.KeyEvent
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.unit.Density
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.swordfish.lemuroid.app.mobile.feature.settings.SettingsManager
import com.swordfish.lemuroid.app.shared.settings.HapticFeedbackMode
import com.swordfish.lemuroid.common.coroutines.launchOnState
import com.swordfish.lemuroid.common.coroutines.safeCollect
import com.swordfish.lemuroid.lib.controller.ControllerConfig
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.GLRetroView.Companion.MOTION_SOURCE_ANALOG_LEFT
import com.swordfish.libretrodroid.GLRetroView.Companion.MOTION_SOURCE_ANALOG_RIGHT
import com.swordfish.libretrodroid.GLRetroView.Companion.MOTION_SOURCE_DPAD
import com.swordfish.touchinput.radial.layouts.shared.ComposeTouchLayouts
import com.swordfish.touchinput.radial.settings.TouchControllerID
import com.swordfish.touchinput.radial.settings.TouchControllerSettingsManager
import gg.padkit.inputevents.InputEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class GameViewModelTouchControls(
    private val settingsManager: SettingsManager,
    private val touchControllerSettingsManager: TouchControllerSettingsManager,
    private val retroGameView: GameViewModelRetroGameView,
    private val inputs: GameViewModelInput,
    private val tilt: GameViewModelTilt,
    private val sideEffects: GameViewModelSideEffects,
    private val scope: CoroutineScope,
) : DefaultLifecycleObserver {
    private val touchControlId = MutableStateFlow(TouchControllerID.GB)
    private val screenOrientation = MutableStateFlow(TouchControllerSettingsManager.Orientation.PORTRAIT)
    private val menuPressed = MutableStateFlow(false)
    private val showEditControls = MutableStateFlow(false)
    private val hapticFeedbackMode = MutableStateFlow(HapticFeedbackMode.NONE)

    private var loadingMenuJob: Job? = null
    private var lastMpSessionRef: com.swordfish.lemuroid.app.shared.hub.NetplaySessionHandle? = null
    private var mpTouchUp = false
    private var mpTouchDown = false
    private var mpTouchLeft = false
    private var mpTouchRight = false

    private fun activeNetplay(): com.swordfish.lemuroid.app.shared.hub.NetplaySessionHandle? {
        val mp = activeMultiplayerSession?.takeIf { it.isPeerConnected || it.isConnecting }
        if (lastMpSessionRef !== mp) {
            lastMpSessionRef = mp
            mpTouchUp = false
            mpTouchDown = false
            mpTouchLeft = false
            mpTouchRight = false
        }
        return mp
    }

    override fun onCreate(owner: LifecycleOwner) {
        owner.launchOnState(Lifecycle.State.CREATED) {
            getTouchControllerConfig().safeCollect {
                touchControlId.value = it.touchControllerID
            }
        }
        owner.launchOnState(Lifecycle.State.CREATED) {
            withContext(Dispatchers.IO) {
                hapticFeedbackMode.value = HapticFeedbackMode.parse(settingsManager.hapticFeedbackMode())
            }
        }
    }

    fun getTouchControlsSettings(
        density: Density,
        insets: WindowInsets,
    ): Flow<TouchControllerSettingsManager.Settings?> {
        return combine(
            touchControlId,
            screenOrientation,
        ) { touchControlId, orientation -> touchControlId to orientation }
            .flatMapLatest { (touchControlId, orientation) ->
                touchControllerSettingsManager.observeSettings(touchControlId, orientation, density, insets)
            }
    }

    fun getTouchHapticFeedbackMode(): Flow<HapticFeedbackMode> {
        return hapticFeedbackMode
    }

    fun updateTouchControllerSettings(touchControllerSettings: TouchControllerSettingsManager.Settings) {
        scope.launch {
            touchControllerSettingsManager.storeSettings(
                touchControlId.value,
                screenOrientation.value,
                touchControllerSettings,
            )
        }
    }

    fun resetTouchControls() {
        scope.launch {
            touchControllerSettingsManager.resetSettings(
                touchControlId.value,
                screenOrientation.value,
            )
        }
    }

    fun updateScreenOrientation(orientation: TouchControllerSettingsManager.Orientation) {
        screenOrientation.value = orientation
    }

    fun isTouchControllerVisible(): Flow<Boolean> {
        return inputs.getEnabledInputDevices()
            .map { it.isEmpty() }
    }

    fun getTouchControllerConfig(): Flow<ControllerConfig> {
        return inputs.getControllerConfigState()
            .map { it[0] }
            .filterNotNull()
            .distinctUntilChanged()
    }

    fun handleVirtualInputEvent(events: List<InputEvent>) {
        val menuEvent = events.firstOrNull { it is InputEvent.Button && it.id == KeyEvent.KEYCODE_BUTTON_MODE }
        if (menuEvent != null) {
            onMenuPressed((menuEvent as InputEvent.Button).pressed)
        }

        events.forEach { event ->
            when (event) {
                is InputEvent.Button -> {
                    handleVirtualInputButton(event)
                }

                is InputEvent.DiscreteDirection -> {
                    handleVirtualInputDirection(event.id, event.direction.x, -event.direction.y)
                }

                is InputEvent.ContinuousDirection -> {
                    handleVirtualInputDirection(event.id, event.direction.x, -event.direction.y)
                }
            }
        }
    }

    private fun onMenuPressed(pressed: Boolean) {
        menuPressed.value = pressed

        if (pressed) {
            loadingMenuJob?.cancel()
            loadingMenuJob =
                scope.launch {
                    delay(MENU_LOADING_ANIMATION_MILLIS.toLong())
                    sideEffects.showMenu(tilt, inputs)
                }
        } else {
            loadingMenuJob?.cancel()
            loadingMenuJob = null
        }
    }

    fun isMenuPressed(): Flow<Boolean> {
        return menuPressed
    }

    fun isEditControlsShown(): Flow<Boolean> {
        return showEditControls
    }

    fun showEditControls(show: Boolean) {
        showEditControls.value = show
    }

    private fun handleVirtualInputButton(event: InputEvent.Button) {
        if (event.id == KeyEvent.KEYCODE_BUTTON_R2 && retroGameView.isMelonDsCore()) {
            if (event.pressed) {
                retroGameView.toggleNdsScreenLayout()
            }
            return
        }
        val action = if (event.pressed) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP
        val mp = activeNetplay()
        if (mp != null && mp.isGameplayKey(event.id)) {
            if (!mp.isPlayingLocally) {
                return
            }
            mp.sendLocalKey(action, event.id)
            if (!mp.handlesLocalInputInjection) {
                retroGameView.retroGameView?.sendKeyEvent(action, event.id, mp.localPortIndex)
            }
            return
        }
        if (mp != null) {
            if (mp.isPlayingLocally && !mp.handlesLocalInputInjection) {
                retroGameView.retroGameView?.sendKeyEvent(action, event.id, mp.localPortIndex)
            }
            return
        }
        retroGameView.retroGameView?.sendKeyEvent(action, event.id)
    }

    private fun syncTouchDigitalDirection(
        mp: com.swordfish.lemuroid.app.shared.hub.NetplaySessionHandle,
        xAxis: Float,
        yAxis: Float,
    ) {
        val upNow = yAxis < -TOUCH_DIGITAL_DIRECTION_THRESHOLD
        val downNow = yAxis > TOUCH_DIGITAL_DIRECTION_THRESHOLD
        val leftNow = xAxis < -TOUCH_DIGITAL_DIRECTION_THRESHOLD
        val rightNow = xAxis > TOUCH_DIGITAL_DIRECTION_THRESHOLD

        fun sync(was: Boolean, now: Boolean, keyCode: Int): Boolean {
            if (was != now) {
                val act = if (now) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP
                mp.sendLocalKey(act, keyCode)
                if (mp.localPortIndex > 0 && !mp.handlesLocalInputInjection) {
                    retroGameView.retroGameView?.sendKeyEvent(act, keyCode, mp.localPortIndex)
                }
            }
            return now
        }

        mpTouchUp = sync(mpTouchUp, upNow, KeyEvent.KEYCODE_DPAD_UP)
        mpTouchDown = sync(mpTouchDown, downNow, KeyEvent.KEYCODE_DPAD_DOWN)
        mpTouchLeft = sync(mpTouchLeft, leftNow, KeyEvent.KEYCODE_DPAD_LEFT)
        mpTouchRight = sync(mpTouchRight, rightNow, KeyEvent.KEYCODE_DPAD_RIGHT)
    }

    private fun handleVirtualInputDirection(
        id: Int,
        xAxis: Float,
        yAxis: Float,
    ) {
        val mp = activeNetplay()
        val mpActive = mp != null
        if (mpActive && !mp!!.isPlayingLocally) {
            return
        }
        val port = if (mpActive) mp!!.localPortIndex else 0
        val injectLocally = mp?.handlesLocalInputInjection != true

        when (id) {
            ComposeTouchLayouts.MOTION_SOURCE_DPAD -> {
                if (mpActive) {
                    syncTouchDigitalDirection(mp!!, xAxis, yAxis)
                }
                if (injectLocally) {
                    retroGameView.retroGameView?.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, xAxis, yAxis, port)
                }
            }

            ComposeTouchLayouts.MOTION_SOURCE_LEFT_STICK -> {
                if (mpActive) {
                    syncTouchDigitalDirection(mp!!, xAxis, yAxis)
                    mp.sendLocalAnalog(MOTION_SOURCE_ANALOG_LEFT, xAxis, yAxis)
                }
                if (injectLocally) {
                    retroGameView.retroGameView?.sendMotionEvent(
                        MOTION_SOURCE_ANALOG_LEFT,
                        xAxis,
                        yAxis,
                        port,
                    )
                }
            }

            ComposeTouchLayouts.MOTION_SOURCE_RIGHT_STICK -> {
                if (mpActive) {
                    mp!!.sendLocalAnalog(MOTION_SOURCE_ANALOG_RIGHT, xAxis, yAxis)
                }
                if (injectLocally) {
                    retroGameView.retroGameView?.sendMotionEvent(
                        MOTION_SOURCE_ANALOG_RIGHT,
                        xAxis,
                        yAxis,
                        port,
                    )
                }
            }

            ComposeTouchLayouts.MOTION_SOURCE_DPAD_AND_LEFT_STICK -> {
                if (mpActive) {
                    syncTouchDigitalDirection(mp!!, xAxis, yAxis)
                    mp.sendLocalAnalog(MOTION_SOURCE_ANALOG_LEFT, xAxis, yAxis)
                }
                if (injectLocally) {
                    retroGameView.retroGameView?.sendMotionEvent(
                        MOTION_SOURCE_ANALOG_LEFT,
                        xAxis,
                        yAxis,
                        port,
                    )
                    retroGameView.retroGameView?.sendMotionEvent(MOTION_SOURCE_DPAD, xAxis, yAxis, port)
                }
            }

            ComposeTouchLayouts.MOTION_SOURCE_RIGHT_DPAD -> {
                if (mpActive) {
                    mp!!.sendLocalAnalog(MOTION_SOURCE_ANALOG_RIGHT, xAxis, yAxis)
                }
                if (injectLocally) {
                    retroGameView.retroGameView?.sendMotionEvent(
                        MOTION_SOURCE_ANALOG_RIGHT,
                        xAxis,
                        yAxis,
                        port,
                    )
                }
            }
        }
    }

    companion object {
        const val MENU_LOADING_ANIMATION_MILLIS = 500
        private const val TOUCH_DIGITAL_DIRECTION_THRESHOLD = 0.38f

        @Volatile
        var activeMultiplayerSession: com.swordfish.lemuroid.app.shared.hub.NetplaySessionHandle? = null
    }
}
