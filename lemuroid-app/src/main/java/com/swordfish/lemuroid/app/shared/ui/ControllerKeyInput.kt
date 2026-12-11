package com.swordfish.lemuroid.app.shared.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.swordfish.lemuroid.app.shared.hub.BackKeyPressTracker

/** A release only belongs to the control that received its matching physical press. */
@Composable
internal fun rememberControllerPressTracker(): BackKeyPressTracker {
    val tracker = remember { BackKeyPressTracker() }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, tracker) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) tracker.reset()
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            tracker.reset()
            owner.lifecycle.removeObserver(observer)
        }
    }
    return tracker
}

internal fun Modifier.controllerKeyAction(
    vararg keyCodes: Int,
    enabled: Boolean = true,
    preview: Boolean = true,
    onAction: () -> Unit,
): Modifier = composed {
    val tracker = rememberControllerPressTracker()
    val currentAction = rememberUpdatedState(onAction)
    val handler: (androidx.compose.ui.input.key.KeyEvent) -> Boolean = { event ->
        val native = event.nativeKeyEvent
        if (!enabled) {
            tracker.reset()
            false
        } else if (native.keyCode !in keyCodes) {
            false
        } else {
            when (event.type) {
                KeyEventType.KeyDown -> {
                    if (native.isCanceled) tracker.reset()
                    else tracker.down(native.keyCode, native.repeatCount, native.downTime)
                }
                KeyEventType.KeyUp -> if (tracker.up(native.keyCode, native.isCanceled, native.downTime)) currentAction.value()
            }
            true
        }
    }
    val scoped = this.onFocusChanged { if (!it.hasFocus) tracker.reset() }
    if (preview) scoped.onPreviewKeyEvent(handler) else scoped.onKeyEvent(handler)
}
