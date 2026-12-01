package com.swordfish.lemuroid.app.shared.game.viewmodel

import android.content.Context
import android.graphics.PointF
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.swordfish.lemuroid.R
import com.swordfish.lemuroid.app.shared.hub.NetplaySessionHandle
import com.swordfish.lemuroid.app.shared.input.InputDeviceManager
import com.swordfish.lemuroid.app.shared.input.InputKey
import com.swordfish.lemuroid.app.shared.input.inputclass.getInputClass
import com.swordfish.lemuroid.app.shared.settings.ControllerConfigsManager
import com.swordfish.lemuroid.app.shared.settings.GameShortcutType
import com.swordfish.lemuroid.common.coroutines.launchOnState
import com.swordfish.lemuroid.common.coroutines.safeCollect
import com.swordfish.lemuroid.common.kotlin.NTuple2
import com.swordfish.lemuroid.common.kotlin.NTuple4
import com.swordfish.lemuroid.common.kotlin.toIndexedMap
import com.swordfish.lemuroid.lib.controller.ControllerConfig
import com.swordfish.lemuroid.lib.library.GameSystem
import com.swordfish.lemuroid.lib.library.SystemCoreConfig
import com.swordfish.lemuroid.lib.library.db.entity.Game
import com.swordfish.libretrodroid.Controller
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.GLRetroView.Companion.MOTION_SOURCE_ANALOG_LEFT
import com.swordfish.libretrodroid.GLRetroView.Companion.MOTION_SOURCE_ANALOG_RIGHT
import com.swordfish.libretrodroid.GLRetroView.Companion.MOTION_SOURCE_DPAD
import com.swordfish.touchinput.radial.sensors.TiltConfiguration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.launch
import timber.log.Timber
import kotlin.math.abs

object MultiplayerInputRouter {
    sealed interface KeyRouteDecision {
        data object Drop : KeyRouteDecision

        data class LocalOnly(val port: Int) : KeyRouteDecision

        data class LocalAndNetplay(val port: Int) : KeyRouteDecision
    }

    fun shouldAllowShortcut(
        shortcutType: GameShortcutType,
        isNetplayActive: Boolean,
    ): Boolean {
        if (!isNetplayActive) return true
        return shortcutType != GameShortcutType.QUICK_LOAD &&
            shortcutType != GameShortcutType.TOGGLE_FAST_FORWARD
    }

    fun routeKeyEvent(
        devicePort: Int?,
        isNetplayActive: Boolean,
        isPlayingLocally: Boolean,
        localNetplayPort: Int,
        isGameplayKey: Boolean,
    ): KeyRouteDecision {
        if (!isNetplayActive) {
            return if (devicePort != null) KeyRouteDecision.LocalOnly(devicePort) else KeyRouteDecision.Drop
        }
        if (devicePort != 0) {
            return KeyRouteDecision.Drop
        }
        if (!isPlayingLocally && isGameplayKey) {
            return KeyRouteDecision.Drop
        }
        return if (isGameplayKey) {
            KeyRouteDecision.LocalAndNetplay(localNetplayPort)
        } else {
            KeyRouteDecision.LocalOnly(localNetplayPort)
        }
    }

    fun routeAxisButtonEvent(
        devicePort: Int,
        isNetplayActive: Boolean,
        isPlayingLocally: Boolean,
        localNetplayPort: Int,
    ): KeyRouteDecision {
        if (!isNetplayActive) {
            return KeyRouteDecision.LocalOnly(devicePort)
        }
        if (devicePort != 0 || !isPlayingLocally) {
            return KeyRouteDecision.Drop
        }
        return KeyRouteDecision.LocalAndNetplay(localNetplayPort)
    }

    fun resolveMotionTargetPort(
        devicePort: Int,
        isNetplayActive: Boolean,
        isPlayingLocally: Boolean,
        localNetplayPort: Int,
    ): Int? {
        if (!isNetplayActive) {
            return devicePort.takeIf { it >= 0 }
        }
        if (devicePort != 0 || !isPlayingLocally) {
            return null
        }
        return localNetplayPort
    }
}

class GameViewModelInput(
    private val appContext: Context,
    private val game: Game,
    private val system: GameSystem,
    private val systemCoreConfig: SystemCoreConfig,
    private val inputDeviceManager: InputDeviceManager,
    private val controllerConfigsManager: ControllerConfigsManager,
    private val retroGameView: GameViewModelRetroGameView,
    private val tilt: GameViewModelTilt,
    private val sideEffects: GameViewModelSideEffects,
    private val scope: CoroutineScope,
) : DefaultLifecycleObserver {
    private data class SingleAxisEvent(val axis: Int, val action: Int, val keyCode: Int, val port: Int)

    private val controllerConfigsState = MutableStateFlow<Map<Int, ControllerConfig>>(mapOf())
    private val keyEventsFlow: MutableSharedFlow<KeyEvent?> = MutableSharedFlow()
    private val motionEventsFlow: MutableSharedFlow<MotionEvent> = MutableSharedFlow()

    private var lastMpSessionRef: NetplaySessionHandle? = null
    private var mpHatUp = false
    private var mpHatDown = false
    private var mpHatLeft = false
    private var mpHatRight = false

    private fun activeNetplay(): NetplaySessionHandle? =
        GameViewModelTouchControls.activeMultiplayerSession?.takeIf { it.isPeerConnected || it.isConnecting }

    private fun syncMpSessionState(mp: NetplaySessionHandle?) {
        if (lastMpSessionRef !== mp) {
            lastMpSessionRef = mp
            mpHatUp = false
            mpHatDown = false
            mpHatLeft = false
            mpHatRight = false
        }
    }

    private fun syncMpDigitalHat(
        mp: NetplaySessionHandle,
        xVal: Float,
        yVal: Float,
    ) {
        val upNow = yVal < -DIGITAL_DIRECTION_THRESHOLD
        val downNow = yVal > DIGITAL_DIRECTION_THRESHOLD
        val leftNow = xVal < -DIGITAL_DIRECTION_THRESHOLD
        val rightNow = xVal > DIGITAL_DIRECTION_THRESHOLD

        fun sync(
            was: Boolean,
            now: Boolean,
            keyCode: Int,
        ): Boolean {
            if (was != now) {
                val act = if (now) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP
                mp.sendLocalKey(act, keyCode)
            }
            return now
        }

        mpHatUp = sync(mpHatUp, upNow, KeyEvent.KEYCODE_DPAD_UP)
        mpHatDown = sync(mpHatDown, downNow, KeyEvent.KEYCODE_DPAD_DOWN)
        mpHatLeft = sync(mpHatLeft, leftNow, KeyEvent.KEYCODE_DPAD_LEFT)
        mpHatRight = sync(mpHatRight, rightNow, KeyEvent.KEYCODE_DPAD_RIGHT)
    }

    fun getAllTiltConfigurations(): List<TiltConfiguration> {
        return controllerConfigsState.value[0]
            ?.tiltConfigurations
            ?: emptyList()
    }

    fun getControllerConfigState(): Flow<Map<Int, ControllerConfig>> {
        return controllerConfigsState
    }

    private fun sendStickMotions(
        event: MotionEvent,
        port: Int,
    ) {
        val mp = activeNetplay()
        syncMpSessionState(mp)
        val targetPort =
            MultiplayerInputRouter.resolveMotionTargetPort(
                devicePort = port,
                isNetplayActive = mp != null,
                isPlayingLocally = mp?.isPlayingLocally ?: true,
                localNetplayPort = mp?.localPortIndex ?: port,
            ) ?: return

        if ((event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK) {
            if (controllerConfigsState.value[targetPort]?.mergeDPADAndLeftStickEvents == true) {
                sendMergedMotionEvents(event, targetPort, mp)
            } else {
                sendSeparateMotionEvents(event, targetPort, mp)
            }
        }
    }

    private fun sendMergedMotionEvents(
        event: MotionEvent,
        port: Int,
        mp: NetplaySessionHandle?,
    ) {
        val events =
            listOf(
                retrieveCoordinates(event, MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_HAT_Y),
                retrieveCoordinates(event, MotionEvent.AXIS_X, MotionEvent.AXIS_Y),
            )

        val xVal = events.maxByOrNull { abs(it.x) }?.x ?: 0f
        val yVal = events.maxByOrNull { abs(it.y) }?.y ?: 0f

        val injectLocally = mp?.handlesLocalInputInjection != true
        if (injectLocally) {
            retroGameView.retroGameView?.sendMotionEvent(MOTION_SOURCE_DPAD, xVal, yVal, port)
            retroGameView.retroGameView?.sendMotionEvent(MOTION_SOURCE_ANALOG_LEFT, xVal, yVal, port)
        }
        if (mp != null) {
            mp.sendLocalAnalog(MOTION_SOURCE_ANALOG_LEFT, xVal, yVal)
            syncMpDigitalHat(mp, xVal, yVal)
        }

        sendStickMotion(
            event,
            MOTION_SOURCE_ANALOG_RIGHT,
            MotionEvent.AXIS_Z,
            MotionEvent.AXIS_RZ,
            port,
            mp,
        )
    }

    private fun sendStickMotion(
        event: MotionEvent,
        source: Int,
        xAxis: Int,
        yAxis: Int,
        port: Int,
        mp: NetplaySessionHandle?,
    ) {
        val coords = retrieveCoordinates(event, xAxis, yAxis)
        mp?.sendLocalAnalog(source, coords.x, coords.y)
        if (mp?.handlesLocalInputInjection != true) {
            retroGameView.retroGameView?.sendMotionEvent(source, coords.x, coords.y, port)
        }
    }

    private fun sendDPADMotion(
        event: MotionEvent,
        source: Int,
        xAxis: Int,
        yAxis: Int,
        port: Int,
        mp: NetplaySessionHandle?,
    ) {
        val xVal = event.getAxisValue(xAxis)
        val yVal = event.getAxisValue(yAxis)
        if (mp != null) {
            syncMpDigitalHat(mp, xVal, yVal)
        }
        if (mp?.handlesLocalInputInjection != true) {
            retroGameView.retroGameView?.sendMotionEvent(
                source,
                xVal,
                yVal,
                port,
            )
        }
    }

    private fun sendSeparateMotionEvents(
        event: MotionEvent,
        port: Int,
        mp: NetplaySessionHandle?,
    ) {
        sendDPADMotion(
            event,
            MOTION_SOURCE_DPAD,
            MotionEvent.AXIS_HAT_X,
            MotionEvent.AXIS_HAT_Y,
            port,
            mp,
        )
        sendStickMotion(
            event,
            MOTION_SOURCE_ANALOG_LEFT,
            MotionEvent.AXIS_X,
            MotionEvent.AXIS_Y,
            port,
            mp,
        )
        sendStickMotion(
            event,
            MOTION_SOURCE_ANALOG_RIGHT,
            MotionEvent.AXIS_Z,
            MotionEvent.AXIS_RZ,
            port,
            mp,
        )
    }

    private fun retrieveCoordinates(
        event: MotionEvent,
        xAxis: Int,
        yAxis: Int,
    ): PointF {
        return PointF(event.getAxisValue(xAxis), event.getAxisValue(yAxis))
    }

    fun sendKeyEvent(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (InputKey(keyCode) in event.device.getInputClass().getInputKeys()) {
            scope.launch {
                keyEventsFlow.emit(event)
            }
            return true
        }
        return false
    }

    fun sendMotionEvent(event: MotionEvent): Boolean {
        scope.launch {
            motionEventsFlow.emit(event)
        }
        return true
    }

    fun getEnabledInputDevices(): Flow<List<InputDevice>> {
        return inputDeviceManager.getEnabledInputsObservable()
    }

    private fun updateControllers(controllers: Map<Int, ControllerConfig>) {
        val view = retroGameView.retroGameView ?: return
        val supportedByPort = view.getControllers().toIndexedMap()
        val port0Config = controllers[0]
        val port0Default = systemCoreConfig.controllerConfigs[0]?.firstOrNull()
        val isPort0Customized = port0Config != null && port0Default != null && port0Config != port0Default

        supportedByPort.forEach { (port, supported) ->
            val explicitConfig = controllers[port]
            val portDefault = systemCoreConfig.controllerConfigs[port]?.firstOrNull()
            val shouldMirrorPort0 =
                port in 1..3 &&
                    port0Config != null &&
                    (explicitConfig == null || (isPort0Customized && explicitConfig == portDefault))

            val mirroredId =
                if (shouldMirrorPort0 && port0Config != null) {
                    findControllerId(supported, port0Config)
                } else {
                    null
                }

            val resolvedId =
                mirroredId
                    ?: explicitConfig?.let { findControllerId(supported, it) }
                    ?: if (port in 1..3 && supported.any { it.id == RETRO_DEVICE_JOYPAD }) {
                        RETRO_DEVICE_JOYPAD
                    } else {
                        null
                    }

            if (resolvedId != null) {
                Timber.i("Controls setting $port to $resolvedId")
                view.setControllerType(port, resolvedId)
            }
        }
    }

    private fun findControllerId(
        supported: Array<Controller>,
        controllerConfig: ControllerConfig,
    ): Int? {
        return supported
            .firstOrNull { controller ->
                sequenceOf(
                    controller.id == controllerConfig.libretroId,
                    controller.description == controllerConfig.libretroDescriptor,
                ).any { it }
            }?.id
    }

    override fun onCreate(owner: LifecycleOwner) {
        super.onCreate(owner)

        owner.launchOnState(Lifecycle.State.CREATED) {
            initializeControllerConfigsFlow()
        }

        owner.launchOnState(Lifecycle.State.CREATED) {
            initializeGamePadShortcutsFlow()
        }

        owner.launchOnState(Lifecycle.State.CREATED) {
            initializeGamePadKeysFlow()
        }

        owner.launchOnState(Lifecycle.State.CREATED) {
            initializeVirtualGamePadMotionsFlow()
        }

        owner.launchOnState(Lifecycle.State.CREATED) {
            initializeGamePadMotionsFlow()
        }

        owner.launchOnState(Lifecycle.State.RESUMED) {
            initializeControllersConfigFlow()
        }
    }

    private suspend fun initializeControllerConfigsFlow() {
        retroGameView.waitGLEvent<GLRetroView.GLRetroEvents.FrameRendered>()
        controllerConfigsState.safeCollect {
            updateControllers(it)
        }
    }

    private suspend fun initializeGamePadShortcutsFlow() {
        inputDeviceManager.getGameShortcutsObservable()
            .distinctUntilChanged()
            .safeCollect { allShortcuts ->
                allShortcuts.values
                    .firstNotNullOfOrNull { shortcuts ->
                        shortcuts.firstOrNull { it.type == GameShortcutType.MENU }
                    }
                    ?.let {
                        val message =
                            appContext.resources.getString(
                                R.string.game_toast_settings_button_using_gamepad,
                                it.name,
                            )
                        sideEffects.showToast(message)
                    }
            }
    }

    private suspend fun initializeGamePadKeysFlow() {
        val pressedKeys = mutableSetOf<Int>()

        val filteredKeyEvents =
            keyEventsFlow
                .filterNotNull()
                .filter { it.repeatCount == 0 }
                .map { Triple(it.device, it.action, it.keyCode) }
                .distinctUntilChanged()

        val combinedObservable =
            combine(
                inputDeviceManager.getGameShortcutsObservable(),
                inputDeviceManager.getGamePadsPortMapperObservable(),
                inputDeviceManager.getInputBindingsObservable(),
                filteredKeyEvents,
                ::NTuple4,
            )

        combinedObservable
            .onStart { pressedKeys.clear() }
            .onCompletion { pressedKeys.clear() }
            .safeCollect { (shortcuts, ports, bindings, event) ->
                val (device, action, keyCode) = event
                val port = ports(device)
                val bindKeyCode = bindings(device)[InputKey(keyCode)]?.keyCode ?: keyCode
                val mp = activeNetplay()
                syncMpSessionState(mp)

                if (port == 0) {
                    if (bindKeyCode == KeyEvent.KEYCODE_BUTTON_MODE && action == KeyEvent.ACTION_DOWN) {
                        sideEffects.showMenu(tilt, this)
                        return@safeCollect
                    }

                    if (action == KeyEvent.ACTION_DOWN) {
                        pressedKeys.add(keyCode)
                    } else if (action == KeyEvent.ACTION_UP) {
                        pressedKeys.remove(keyCode)
                    }

                    shortcuts[device]?.forEach { shortcut ->
                        if (shortcut.keys.isNotEmpty() && pressedKeys.containsAll(shortcut.keys)) {
                            if (MultiplayerInputRouter.shouldAllowShortcut(shortcut.type, mp != null)) {
                                when (shortcut.type) {
                                    GameShortcutType.MENU -> sideEffects.showMenu(tilt, this)
                                    GameShortcutType.QUICK_LOAD -> sideEffects.loadQuickSave()
                                    GameShortcutType.QUICK_SAVE -> sideEffects.saveQuickSave()
                                    GameShortcutType.TOGGLE_FAST_FORWARD -> sideEffects.toggleFastForward()
                                }
                            }
                            return@safeCollect
                        }
                    }
                }

                if (bindKeyCode == KeyEvent.KEYCODE_BUTTON_R2 && retroGameView.isMelonDsCore()) {
                    if (action == KeyEvent.ACTION_DOWN) {
                        retroGameView.toggleNdsScreenLayout()
                    }
                    return@safeCollect
                }

                val decision =
                    MultiplayerInputRouter.routeKeyEvent(
                        devicePort = port,
                        isNetplayActive = mp != null,
                        isPlayingLocally = mp?.isPlayingLocally ?: true,
                        localNetplayPort = mp?.localPortIndex ?: (port ?: 0),
                        isGameplayKey = mp?.isGameplayKey(bindKeyCode) ?: false,
                    )
                when (decision) {
                    MultiplayerInputRouter.KeyRouteDecision.Drop -> Unit
                    is MultiplayerInputRouter.KeyRouteDecision.LocalOnly -> {
                        retroGameView.retroGameView?.sendKeyEvent(action, bindKeyCode, decision.port)
                    }
                    is MultiplayerInputRouter.KeyRouteDecision.LocalAndNetplay -> {
                        mp?.sendLocalKey(action, bindKeyCode)
                        if (mp?.handlesLocalInputInjection != true) {
                            retroGameView.retroGameView?.sendKeyEvent(action, bindKeyCode, decision.port)
                        }
                    }
                }
            }
    }

    private suspend fun initializeVirtualGamePadMotionsFlow() {
        val events =
            combine(
                inputDeviceManager.getGamePadsPortMapperObservable(),
                motionEventsFlow,
                ::NTuple2,
            )

        events
            .mapNotNull { (ports, event) ->
                ports(event.device)?.let { it to event }
            }
            .map { (port, event) ->
                val axes = event.device.getInputClass().getAxesMap().entries

                axes.map { (axis, button) ->
                    val action =
                        if (event.getAxisValue(axis) > 0.5) {
                            KeyEvent.ACTION_DOWN
                        } else {
                            KeyEvent.ACTION_UP
                        }
                    SingleAxisEvent(axis, action, button, port)
                }.toSet()
            }
            .scan(emptySet<SingleAxisEvent>()) { prev, next ->
                next.minus(prev).forEach {
                    val mp = activeNetplay()
                    syncMpSessionState(mp)
                    val decision =
                        MultiplayerInputRouter.routeAxisButtonEvent(
                            devicePort = it.port,
                            isNetplayActive = mp != null,
                            isPlayingLocally = mp?.isPlayingLocally ?: true,
                            localNetplayPort = mp?.localPortIndex ?: it.port,
                        )
                    when (decision) {
                        MultiplayerInputRouter.KeyRouteDecision.Drop -> Unit
                        is MultiplayerInputRouter.KeyRouteDecision.LocalOnly -> {
                            retroGameView.retroGameView?.sendKeyEvent(it.action, it.keyCode, decision.port)
                        }
                        is MultiplayerInputRouter.KeyRouteDecision.LocalAndNetplay -> {
                            mp?.sendLocalKey(it.action, it.keyCode)
                            if (mp?.handlesLocalInputInjection != true) {
                                retroGameView.retroGameView?.sendKeyEvent(it.action, it.keyCode, decision.port)
                            }
                        }
                    }
                }
                next
            }
            .safeCollect { }
    }

    private suspend fun initializeGamePadMotionsFlow() {
        val events =
            combine(
                inputDeviceManager.getGamePadsPortMapperObservable(),
                motionEventsFlow,
                ::NTuple2,
            )

        events
            .safeCollect { (ports, event) ->
                ports(event.device)?.let {
                    sendStickMotions(event, it)
                }
            }
    }

    private suspend fun initializeControllersConfigFlow() {
        try {
            retroGameView.waitRetroGameViewInitialized()
            val controllers = controllerConfigsManager.getControllerConfigs(system.id, systemCoreConfig, game)
            controllerConfigsState.value = controllers
        } catch (e: Exception) {
            Timber.e(e)
        }
    }

    private companion object {
        const val DIGITAL_DIRECTION_THRESHOLD = 0.38f
        const val RETRO_DEVICE_JOYPAD = 1
    }
}
