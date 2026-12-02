package com.swordfish.lemuroid.app.shared.hub

import android.view.KeyEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.FrontendTheme
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.GamepadButtonIcon
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.GamepadGlyph
import com.swordfish.lemuroid.app.shared.ui.FrontendSoundEngine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PreGameChatTarget(
    val host: String,
    val port: Int,
    val serverLabel: String,
    val roomToJoin: MultiplayerRoom? = null,
)

private val CONSOLE_QUICK_PHRASES =
    listOf(
        "Olá pessoal!",
        "Bora jogar?",
        "Estou pronto!",
        "Entrando na sala!",
        "Espera 1 minuto",
        "Qual jogo vamos?",
        "GG! Boa partida!",
        "Mais uma?",
    )

/**
 * Full-screen console-style pre-game Lobby Chat (Kaillera / EmuLinker-K `0x07`).
 *
 * TV / Gamepad ergonomics:
 * - D-Pad Up/Down strictly navigates Quick Phrases (zero awkward focus wandering).
 * - A: Send selected quick phrase immediately.
 * - X: Open focused free-text keyboard dialog.
 * - Y: Reconnect / refresh lobby chat.
 * - START: Disconnect chat cleanly and launch the selected room to play.
 * - B / Back: Return to rooms list.
 */
@Composable
fun MultiplayerChatScreen(
    target: PreGameChatTarget,
    playerDisplayName: String,
    activeTheme: FrontendTheme,
    visuals: HubThemeVisuals,
    isTvMode: Boolean,
    onBack: () -> Unit,
    onProceedToGame: ((MultiplayerRoom) -> Unit)? = null,
) {
    val context = LocalContext.current
    var reconnectNonce by remember { mutableIntStateOf(0) }

    val chatClient =
        remember(target.host, target.port, playerDisplayName, reconnectNonce) {
            KailleraLobbyChatClient(
                host = target.host,
                port = target.port,
                username = playerDisplayName,
                serverLabel = target.serverLabel,
            )
        }

    DisposableEffect(chatClient) {
        chatClient.start()
        onDispose { chatClient.close() }
    }

    val messages by chatClient.messages.collectAsState()
    val isConnected by chatClient.isConnected.collectAsState()
    val statusText by chatClient.statusText.collectAsState()
    val onlineUsersCount by chatClient.onlineUsersCount.collectAsState()

    var selectedPhraseIndex by remember { mutableIntStateOf(0) }
    var showComposeModal by remember { mutableStateOf(false) }
    var mobileDraft by remember { mutableStateOf("") }

    val chatListState = rememberLazyListState()
    val phraseListState = rememberLazyListState()
    val rootFocusRequester = remember { FocusRequester() }
    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            chatListState.animateScrollToItem(messages.lastIndex)
        }
    }
    LaunchedEffect(selectedPhraseIndex) {
        phraseListState.animateScrollToItem(selectedPhraseIndex.coerceIn(0, CONSOLE_QUICK_PHRASES.lastIndex))
    }
    LaunchedEffect(showComposeModal) {
        if (!showComposeModal) {
            runCatching { rootFocusRequester.requestFocus() }
        }
    }

    fun sendQuickPhrase(index: Int) {
        val phrase = CONSOLE_QUICK_PHRASES.getOrNull(index) ?: return
        chatClient.sendGlobalChat(phrase)
        FrontendSoundEngine.playConfirm(context, activeTheme)
    }

    fun launchRoomFromChat() {
        val room = target.roomToJoin ?: return
        if (onProceedToGame == null) return
        chatClient.close()
        FrontendSoundEngine.playConfirm(context, activeTheme)
        onProceedToGame(room)
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xF0080C16), Color(0xF50B1120), Color(0xF8060911)),
                    ),
                )
                .focusRequester(rootFocusRequester)
                .focusable()
                .onPreviewKeyEvent { ev ->
                    if (showComposeModal) return@onPreviewKeyEvent false
                    val code = ev.nativeKeyEvent.keyCode
                    val isReleaseAction =
                        code in setOf(
                            KeyEvent.KEYCODE_BUTTON_A,
                            KeyEvent.KEYCODE_DPAD_CENTER,
                            KeyEvent.KEYCODE_ENTER,
                            KeyEvent.KEYCODE_BUTTON_B,
                            KeyEvent.KEYCODE_BACK,
                            KeyEvent.KEYCODE_BUTTON_X,
                            KeyEvent.KEYCODE_BUTTON_Y,
                            KeyEvent.KEYCODE_BUTTON_START,
                        )
                    if (isReleaseAction) {
                        if (ev.type == KeyEventType.KeyDown) return@onPreviewKeyEvent true
                        if (ev.type != KeyEventType.KeyUp || ev.nativeKeyEvent.isCanceled) return@onPreviewKeyEvent true
                    } else if (ev.type != KeyEventType.KeyDown) {
                        return@onPreviewKeyEvent false
                    }

                    when (code) {
                        KeyEvent.KEYCODE_DPAD_UP -> {
                            selectedPhraseIndex =
                                (selectedPhraseIndex - 1 + CONSOLE_QUICK_PHRASES.size) % CONSOLE_QUICK_PHRASES.size
                            FrontendSoundEngine.playNavigate(context, activeTheme)
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            selectedPhraseIndex = (selectedPhraseIndex + 1) % CONSOLE_QUICK_PHRASES.size
                            FrontendSoundEngine.playNavigate(context, activeTheme)
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true // Keep focus locked cleanly
                        KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                            sendQuickPhrase(selectedPhraseIndex)
                            true
                        }
                        KeyEvent.KEYCODE_BUTTON_X -> {
                            showComposeModal = true
                            FrontendSoundEngine.playConfirm(context, activeTheme)
                            true
                        }
                        KeyEvent.KEYCODE_BUTTON_Y -> {
                            reconnectNonce++
                            FrontendSoundEngine.playNavigate(context, activeTheme)
                            true
                        }
                        KeyEvent.KEYCODE_BUTTON_START -> {
                            if (target.roomToJoin != null && onProceedToGame != null) {
                                launchRoomFromChat()
                                true
                            } else {
                                false
                            }
                        }
                        KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                            chatClient.close()
                            onBack()
                            true
                        }
                        else -> false
                    }
                },
    ) {
        BoxWithConstraints(
            modifier =
                Modifier
                    .fillMaxSize()
                    .displayCutoutPadding()
                    .navigationBarsPadding()
                    .imePadding(),
        ) {
            val useConsoleLayout = isTvMode || maxWidth >= maxHeight
            val statusColor =
                when {
                    isConnected -> Color(0xFF34D399)
                    statusText.startsWith("Chat offline") -> Color(0xFFF87171)
                    else -> Color(0xFFFBBF24)
                }

            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = if (useConsoleLayout) 24.dp else 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // HEADER
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        if (!useConsoleLayout) {
                            Surface(
                                color = Color(0xCC1E293B),
                                shape = CircleShape,
                                modifier = Modifier.size(36.dp).clickable { chatClient.close(); onBack() },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.ArrowBack,
                                        contentDescription = "Voltar",
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                        Icon(
                            imageVector = Icons.Default.Chat,
                            contentDescription = null,
                            tint = visuals.accent,
                            modifier = Modifier.size(22.dp),
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "CHAT DO SERVIDOR · ${target.serverLabel.ifBlank { target.host }}",
                                color = Color.White,
                                fontSize = if (useConsoleLayout) 18.sp else 15.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(statusColor),
                                )
                                Text(
                                    text =
                                        if (isConnected && onlineUsersCount > 0) {
                                            "$statusText · $onlineUsersCount online"
                                        } else {
                                            statusText
                                        },
                                    color = Color(0xFFCBD5E1),
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    if (target.roomToJoin != null && onProceedToGame != null) {
                        Surface(
                            color = visuals.accent,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.clickable { launchRoomFromChat() },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (useConsoleLayout) {
                                    GamepadButtonIcon(glyph = GamepadGlyph.START, size = 16.dp)
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = null,
                                        tint = Color(0xFF0A0D12),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                Text(
                                    text = "ENTRAR PARA JOGAR",
                                    color = Color(0xFF0A0D12),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Black,
                                )
                            }
                        }
                    }
                }

                // MAIN BODY
                if (useConsoleLayout) {
                    Row(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        // Left: Live Chat Feed (68%)
                        Surface(
                            color = Color(0xCC0D1424),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                            modifier = Modifier.weight(0.68f).fillMaxHeight(),
                        ) {
                            ChatMessageFeed(
                                messages = messages,
                                listState = chatListState,
                                visuals = visuals,
                                timeFormatter = timeFormatter,
                                modifier = Modifier.fillMaxSize().padding(14.dp),
                            )
                        }

                        // Right: Quick Console Phrases (32% — D-Pad Up/Down + A to send)
                        Surface(
                            color = Color(0xCC0F172A),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, visuals.accent.copy(alpha = 0.45f)),
                            modifier = Modifier.weight(0.32f).fillMaxHeight(),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    GamepadButtonIcon(glyph = GamepadGlyph.DPAD_UD, size = 18.dp)
                                    Text(
                                        text = "FRASES RÁPIDAS",
                                        color = visuals.accent,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Black,
                                        letterSpacing = 1.sp,
                                    )
                                }
                                LazyColumn(
                                    state = phraseListState,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    itemsIndexed(CONSOLE_QUICK_PHRASES) { idx, phrase ->
                                        val selected = idx == selectedPhraseIndex
                                        Surface(
                                            color =
                                                if (selected) {
                                                    visuals.accent.copy(alpha = 0.24f)
                                                } else {
                                                    Color(0x991E293B)
                                                },
                                            shape = RoundedCornerShape(10.dp),
                                            border =
                                                BorderStroke(
                                                    width = if (selected) 1.5.dp else 1.dp,
                                                    color = if (selected) visuals.accent else Color.White.copy(alpha = 0.1f),
                                                ),
                                            modifier =
                                                Modifier
                                                    .fillMaxWidth()
                                                    .clickable {
                                                        selectedPhraseIndex = idx
                                                        sendQuickPhrase(idx)
                                                    },
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                            ) {
                                                Text(
                                                    text = phrase,
                                                    color = if (selected) Color.White else Color(0xFFCBD5E1),
                                                    fontSize = 13.sp,
                                                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                if (selected) {
                                                    Spacer(Modifier.width(6.dp))
                                                    GamepadButtonIcon(glyph = GamepadGlyph.A, size = 16.dp)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // FOOTER: Console Shortcut Bar
                    Surface(
                        color = Color(0xD90B111E),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ChatShortcutHint(GamepadGlyph.A, "Enviar Frase") { sendQuickPhrase(selectedPhraseIndex) }
                            ChatShortcutHint(GamepadGlyph.X, "Digitar") { showComposeModal = true }
                            ChatShortcutHint(GamepadGlyph.Y, "Reconectar") { reconnectNonce++ }
                            if (target.roomToJoin != null && onProceedToGame != null) {
                                ChatShortcutHint(GamepadGlyph.START, "Jogar") { launchRoomFromChat() }
                            }
                            Spacer(Modifier.weight(1f))
                            ChatShortcutHint(GamepadGlyph.B, "Voltar") { chatClient.close(); onBack() }
                        }
                    }
                } else {
                    // MOBILE TOUCH LAYOUT
                    Surface(
                        color = Color(0xCC0D1424),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) {
                        ChatMessageFeed(
                            messages = messages,
                            listState = chatListState,
                            visuals = visuals,
                            timeFormatter = timeFormatter,
                            modifier = Modifier.fillMaxSize().padding(12.dp),
                        )
                    }

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 2.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        items(CONSOLE_QUICK_PHRASES) { phrase ->
                            Surface(
                                color = Color(0xCC1E293B),
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, visuals.accent.copy(alpha = 0.4f)),
                                modifier = Modifier.clickable { chatClient.sendGlobalChat(phrase) },
                            ) {
                                Text(
                                    text = phrase,
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = mobileDraft,
                            onValueChange = { mobileDraft = it.take(120) },
                            placeholder = { Text("Digite sua mensagem...", color = Color(0xFF94A3B8), fontSize = 13.sp) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions =
                                KeyboardActions(
                                    onSend = {
                                        if (mobileDraft.isNotBlank()) {
                                            chatClient.sendGlobalChat(mobileDraft)
                                            mobileDraft = ""
                                        }
                                    },
                                ),
                            colors =
                                OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedBorderColor = visuals.accent,
                                    unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                                ),
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            color = visuals.accent,
                            shape = RoundedCornerShape(12.dp),
                            modifier =
                                Modifier
                                    .size(48.dp)
                                    .clickable {
                                        if (mobileDraft.isNotBlank()) {
                                            chatClient.sendGlobalChat(mobileDraft)
                                            mobileDraft = ""
                                        }
                                    },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Send,
                                    contentDescription = "Enviar",
                                    tint = Color(0xFF0A0D12),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        Surface(
                            color = Color(0xCC1E293B),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.size(48.dp).clickable { reconnectNonce++ },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Reconectar",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showComposeModal) {
        ChatComposeDialog(
            visuals = visuals,
            onSend = { text ->
                chatClient.sendGlobalChat(text)
                showComposeModal = false
            },
            onDismiss = { showComposeModal = false },
        )
    }
}

@Composable
private fun ChatMessageFeed(
    messages: List<MultiplayerChatMessage>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    visuals: HubThemeVisuals,
    timeFormatter: SimpleDateFormat,
    modifier: Modifier = Modifier,
) {
    if (messages.isEmpty()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(
                text = "Aguardando mensagens do servidor...",
                color = Color(0xFF94A3B8),
                fontSize = 13.sp,
            )
        }
        return
    }
    LazyColumn(
        state = listState,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier,
    ) {
        items(messages, key = { it.id }) { msg ->
            val timeStr = remember(msg.timestampMs) { timeFormatter.format(Date(msg.timestampMs)) }
            if (msg.isSystem) {
                Text(
                    text = "[$timeStr] ${msg.text}",
                    color = Color(0xFFFBBF24),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        text = timeStr,
                        color = Color(0xFF64748B),
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    Text(
                        text = "${msg.sender}:",
                        color = if (msg.isSelf) visuals.accent else Color(0xFF38BDF8),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Black,
                    )
                    Text(
                        text = msg.text,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Normal,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatShortcutHint(
    glyph: GamepadGlyph,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        GamepadButtonIcon(glyph = glyph, size = 18.dp)
        Text(
            text = label,
            color = Color(0xFFE2E8F0),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun ChatComposeDialog(
    visuals: HubThemeVisuals,
    onSend: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember { mutableStateOf("") }
    val fieldFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { fieldFocus.requestFocus() }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = Color(0xF50F172A),
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.5.dp, visuals.accent.copy(alpha = 0.7f)),
            modifier =
                Modifier
                    .fillMaxWidth(0.75f)
                    .padding(16.dp),
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = "ENVIAR MENSAGEM NO CHAT",
                    color = visuals.accent,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.sp,
                )
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it.take(120) },
                    placeholder = { Text("Escreva sua mensagem...", color = Color(0xFF94A3B8)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions =
                        KeyboardActions(
                            onSend = {
                                if (draft.isNotBlank()) onSend(draft)
                            },
                        ),
                    colors =
                        OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = visuals.accent,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.3f),
                        ),
                    modifier = Modifier.fillMaxWidth().focusRequester(fieldFocus),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        color = Color(0xCC1E293B),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.clickable(onClick = onDismiss),
                    ) {
                        Text(
                            text = "CANCELAR",
                            color = Color(0xFFCBD5E1),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Surface(
                        color = visuals.accent,
                        shape = RoundedCornerShape(10.dp),
                        modifier =
                            Modifier.clickable {
                                if (draft.isNotBlank()) onSend(draft)
                            },
                    ) {
                        Text(
                            text = "ENVIAR",
                            color = Color(0xFF0A0D12),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Black,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                        )
                    }
                }
            }
        }
    }
}
