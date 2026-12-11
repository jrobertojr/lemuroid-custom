package com.swordfish.lemuroid.app.shared.hub

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch

internal val LocalMultiplayerConsole = compositionLocalOf { false }

/** Confirm only a matched press/release; modal opening cannot consume a leftover release. */
@Composable
internal fun Modifier.multiplayerConfirmKeys(
    vararg keys: Int,
    enabled: Boolean = true,
    onConfirm: () -> Unit,
): Modifier {
    val press = remember { BackKeyPressTracker() }
    val currentConfirm by rememberUpdatedState(onConfirm)
    return onPreviewKeyEvent { event ->
        val native = event.nativeKeyEvent
        if (native.keyCode !in keys) return@onPreviewKeyEvent false
        if (event.type == KeyEventType.KeyDown) press.down(native.keyCode, native.repeatCount, native.downTime)
        if (event.type == KeyEventType.KeyUp && press.up(native.keyCode, native.isCanceled, native.downTime) && enabled) currentConfirm()
        true
    }
}

/** A separate focus scope gives TV details a scroll target and keeps search editing independent. */
@Composable
internal fun MultiplayerTextDialog(
    title: String,
    body: String?,
    visuals: HubThemeVisuals,
    query: String? = null,
    onQuery: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val first = remember { FocusRequester() }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { first.requestFocus() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxSize().imePadding().padding(20.dp), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 680.dp).fillMaxWidth().heightIn(max = maxHeight)
                    .background(Color(0xFF101827)).padding(20.dp)
                    .multiplayerConfirmKeys(KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE, onConfirm = onDismiss),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(title, color = Color.White, fontSize = 20.sp)
                if (query != null && onQuery != null) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = onQuery,
                        label = { Text("Pesquisar") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().focusRequester(first),
                    )
                    ModalActionButton("Limpar pesquisa", false, accent = visuals.accent, onClick = { onQuery("") })
                } else {
                    Text(
                        body.orEmpty(), color = Color.White, fontSize = 15.sp,
                        modifier = Modifier.weight(1f, fill = false).fillMaxWidth().focusRequester(first)
                            .focusable().onPreviewKeyEvent { event ->
                                val delta = when (event.nativeKeyEvent.keyCode) {
                                    KeyEvent.KEYCODE_DPAD_UP -> -100f
                                    KeyEvent.KEYCODE_DPAD_DOWN -> 100f
                                    else -> return@onPreviewKeyEvent false
                                }
                                if (event.type == KeyEventType.KeyDown) scope.launch { scroll.scrollTo((scroll.value + delta.toInt()).coerceIn(0, scroll.maxValue)) }
                                true
                            }.verticalScroll(scroll),
                    )
                    Text("↑ ↓ Rolar · B/Voltar Fechar", color = visuals.accent, fontSize = 12.sp)
                }
                ModalActionButton("Fechar", true, accent = visuals.accent, onClick = onDismiss)
            }
        }
    }
}
