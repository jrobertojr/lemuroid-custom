package com.swordfish.lemuroid.app.tv.main

import android.view.KeyEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp

/** Touch target; TV controllers open options with Start/Menu without leaving the collection. */
@Composable
internal fun TVLibraryOptionsButton(
    accentColor: Color,
    focusRequester: FocusRequester,
    onFocusedChange: (Boolean) -> Unit,
    onReturnToLibrary: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        modifier = modifier
            .heightIn(min = 48.dp)
            .focusProperties { canFocus = false }
            .focusRequester(focusRequester)
            .onFocusChanged {
                focused = it.isFocused
                onFocusedChange(it.isFocused)
            }
            .onPreviewKeyEvent { event ->
                when (event.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (event.type == KeyEventType.KeyUp && !event.nativeKeyEvent.isCanceled) onReturnToLibrary()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A,
                    KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_MENU -> {
                        if (event.type == KeyEventType.KeyUp && !event.nativeKeyEvent.isCanceled) onOpenSettings()
                        true
                    }
                    else -> false
                }
            }
            .clickable(onClick = onOpenSettings),
        color = if (focused) accentColor else Color(0xE010141B),
        contentColor = if (focused) Color.Black else Color.White,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(if (focused) 2.dp else 1.dp, if (focused) Color.White else accentColor),
    ) {
        Text("Opções", modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
    }
}
