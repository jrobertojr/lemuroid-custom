package com.swordfish.lemuroid.app.shared.hub

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clipToBounds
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.FrontendTheme
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.GamepadButtonIcon
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.GamepadGlyph
import com.swordfish.lemuroid.app.shared.ui.FrontendSoundEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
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
 * - D-Pad navigates real focus targets, including quick phrases and footer actions.
 * - A / OK: Activate the focused action.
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
    CompositionLocalProvider(LocalMultiplayerConsole provides isTvMode) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val focusManager = LocalFocusManager.current
    var reconnectNonce by remember { mutableIntStateOf(0) }
    var chatSessionActive by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }

    val chatClient =
        remember(target.host, target.port, playerDisplayName, reconnectNonce) {
            KailleraLobbyChatClient(
                host = target.host,
                port = target.port,
                username = playerDisplayName,
                serverLabel = target.serverLabel,
            )
        }

    val currentChatClient by rememberUpdatedState(chatClient)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    chatSessionActive = false
                    currentChatClient.close()
                }
                // close() is terminal. Every foreground session uses a fresh client.
                Lifecycle.Event.ON_START -> if (!chatSessionActive) {
                    reconnectNonce++
                    chatSessionActive = true
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(chatClient, chatSessionActive) {
        if (chatSessionActive) chatClient.start()
        onDispose { chatClient.close() }
    }

    val messages by chatClient.messages.collectAsState()
    val isConnected by chatClient.isConnected.collectAsState()
    val rawStatusText by chatClient.statusText.collectAsState()
    val connectionUnconfirmed by chatClient.connectionUnconfirmed.collectAsState()
    val statusText = if (connectionUnconfirmed) "Sem confirmação recente do servidor. Saia e reconecte se não houver resposta." else rawStatusText
    val onlineUsersCount by chatClient.onlineUsersCount.collectAsState()

    var selectedPhraseIndex by remember { mutableIntStateOf(0) }
    var showComposeModal by remember { mutableStateOf(false) }
    var mobileDraft by remember { mutableStateOf("") }

    val chatListState = rememberLazyListState()
    val phraseListState = rememberLazyListState()
    val rootFocusRequester = remember { FocusRequester() }
    val phraseFocusRequester = remember { FocusRequester() }
    var rootFocused by remember { mutableStateOf(false) }
    var followLatest by remember { mutableStateOf(true) }
    val actionPress = remember { BackKeyPressTracker() }
    val draggingHistory by chatListState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(draggingHistory) { if (draggingHistory) followLatest = false }
    LaunchedEffect(chatSessionActive) { actionPress.reset() }
    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    LaunchedEffect(chatListState) {
        // Manual drag/D-pad explicitly pauses following. Resume only when reading reaches the end;
        // cancelled automatic animations must not be mistaken for user input during message bursts.
        snapshotFlow { !chatListState.isScrollInProgress && !chatListState.canScrollForward }.collect { atEnd ->
            if (atEnd) followLatest = true
        }
    }
    LaunchedEffect(messages.lastOrNull()?.id) {
        if (messages.isNotEmpty() && followLatest) chatListState.animateScrollToItem(messages.lastIndex)
    }
    LaunchedEffect(selectedPhraseIndex) {
        phraseListState.animateScrollToItem(selectedPhraseIndex.coerceIn(0, CONSOLE_QUICK_PHRASES.lastIndex))
    }
    LaunchedEffect(showComposeModal) {
        actionPress.reset()
        if (!showComposeModal) {
            androidx.compose.runtime.withFrameNanos { }
            if (runCatching { phraseFocusRequester.requestFocus() }.isFailure) {
                runCatching { rootFocusRequester.requestFocus() }
            }
        }
    }
    BackHandler(enabled = !showComposeModal) { chatClient.close(); onBack() }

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

    val panelShape = RoundedCornerShape(visuals.cornerRadiusDp.coerceIn(6, 20).dp)
    val itemShape = RoundedCornerShape(visuals.cornerRadiusDp.coerceIn(4, 14).dp)
    val subtleBorder = visuals.textPrimary.copy(alpha = 0.14f)
    val focusOutline = if (visuals.isLight) visuals.accent else Color.White
    val bgBrush =
        remember(visuals) {
            Brush.verticalGradient(
                listOf(visuals.surfaceBg, visuals.scrimTop, visuals.scrimBottom),
            )
        }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(bgBrush)
                .focusRequester(rootFocusRequester)
                .onFocusChanged { rootFocused = it.isFocused }
                .focusable()
                .onPreviewKeyEvent { ev ->
                    if (showComposeModal) return@onPreviewKeyEvent false
                    val code = ev.nativeKeyEvent.keyCode
                    val direction = when (code) {
                        KeyEvent.KEYCODE_DPAD_UP -> FocusDirection.Up
                        KeyEvent.KEYCODE_DPAD_DOWN -> FocusDirection.Down
                        KeyEvent.KEYCODE_DPAD_LEFT -> FocusDirection.Left
                        KeyEvent.KEYCODE_DPAD_RIGHT -> FocusDirection.Right
                        else -> null
                    }
                    if (direction != null) {
                        return@onPreviewKeyEvent if (rootFocused && ev.type == KeyEventType.KeyDown) {
                            focusManager.moveFocus(direction)
                        } else false
                    }
                    // Fields and buttons own their activation; never send a background phrase.
                    if (code in setOf(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER,
                            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)) return@onPreviewKeyEvent false
                    val isReleaseAction =
                        code in setOf(
                            KeyEvent.KEYCODE_BUTTON_A,
                            KeyEvent.KEYCODE_DPAD_CENTER,
                            KeyEvent.KEYCODE_ENTER,
                            KeyEvent.KEYCODE_BUTTON_B,
                            KeyEvent.KEYCODE_BACK,
                            KeyEvent.KEYCODE_ESCAPE,
                            KeyEvent.KEYCODE_BUTTON_X,
                            KeyEvent.KEYCODE_BUTTON_Y,
                            KeyEvent.KEYCODE_BUTTON_START,
                        )
                    if (isReleaseAction) {
                        if (ev.type == KeyEventType.KeyDown) {
                            actionPress.down(code, ev.nativeKeyEvent.repeatCount)
                            return@onPreviewKeyEvent true
                        }
                        if (ev.type != KeyEventType.KeyUp || !actionPress.up(code, ev.nativeKeyEvent.isCanceled)) return@onPreviewKeyEvent true
                    } else if (ev.type != KeyEventType.KeyDown) {
                        return@onPreviewKeyEvent false
                    }

                    when (code) {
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
                        KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> {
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
                    .then(if (isTvMode) Modifier else Modifier.imePadding()),
        ) {
            val useConsoleLayout = isTvMode || maxWidth >= maxHeight
            val statusColor =
                when {
                    connectionUnconfirmed -> Color(0xFFFBBF24)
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
                                color = visuals.cardSurface,
                                shape = CircleShape,
                                border = BorderStroke(1.dp, visuals.cardBorder),
                                modifier = Modifier.size(36.dp).chatAction(focusColor = focusOutline) { chatClient.close(); onBack() },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.ArrowBack,
                                        contentDescription = "Voltar",
                                        tint = visuals.textPrimary,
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
                                color = visuals.textPrimary,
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
                                    color = visuals.textSecondary,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    if (connectionUnconfirmed || statusText.startsWith("Chat offline")) {
                        ModalActionButton("Reconectar", false, accent = visuals.accent, visuals = visuals, onClick = { reconnectNonce++ })
                    }

                    if (target.roomToJoin != null && onProceedToGame != null) {
                        Surface(
                            color = visuals.accent,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.chatAction(focusColor = focusOutline) { launchRoomFromChat() },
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
                                        tint = visuals.accentContrast,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                Text(
                                    text = "ENTRAR PARA JOGAR",
                                    color = visuals.accentContrast,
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
                            color = visuals.cardSurface,
                            shape = panelShape,
                            border = BorderStroke(1.dp, subtleBorder),
                            modifier = Modifier.weight(0.68f).fillMaxHeight(),
                        ) {
                            ChatMessageFeed(
                                messages = messages,
                                listState = chatListState,
                                visuals = visuals,
                                timeFormatter = timeFormatter,
                                actionsFocusRequester = phraseFocusRequester,
                                onFollowLatestChange = { followLatest = it },
                                modifier = Modifier.fillMaxSize().padding(14.dp),
                            )
                        }

                        // Right: Quick Console Phrases (32% — D-Pad Up/Down + A to send)
                        Surface(
                            color = visuals.cardSurface,
                            shape = panelShape,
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
                                    itemsIndexed(CONSOLE_QUICK_PHRASES, key = { idx, _ -> "quick_phrase_$idx" }) { idx, phrase ->
                                        val selected = idx == selectedPhraseIndex
                                        Surface(
                                            color =
                                                if (selected) {
                                                    visuals.accent.copy(alpha = if (visuals.isLight) 0.16f else 0.24f)
                                                } else {
                                                    visuals.surfaceBg.copy(alpha = 0.85f)
                                                },
                                            shape = itemShape,
                                            border =
                                                BorderStroke(
                                                    width = if (selected) 1.5.dp else 1.dp,
                                                    color = if (selected) visuals.accent else subtleBorder,
                                                ),
                                            modifier =
                                                Modifier
                                                    .fillMaxWidth()
                                                    .then(if (selected) Modifier.focusRequester(phraseFocusRequester) else Modifier)
                                                    .onFocusChanged { if (it.isFocused) selectedPhraseIndex = idx }
                                                    .chatAction(focusColor = focusOutline) {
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
                                                    color = if (selected) visuals.textPrimary else visuals.textSecondary,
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
                        color = visuals.cardSurface,
                        shape = panelShape,
                        border = BorderStroke(1.dp, subtleBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                GamepadButtonIcon(glyph = GamepadGlyph.A, size = 18.dp)
                                Text("Selecionar", color = visuals.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            ChatShortcutHint(GamepadGlyph.X, "Digitar", visuals.textPrimary) { showComposeModal = true }
                            ChatShortcutHint(GamepadGlyph.Y, "Reconectar", visuals.textPrimary) { reconnectNonce++ }
                            if (target.roomToJoin != null && onProceedToGame != null) {
                                ChatShortcutHint(GamepadGlyph.START, "Jogar", visuals.textPrimary) { launchRoomFromChat() }
                            }
                            Spacer(Modifier.weight(1f))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                GamepadButtonIcon(glyph = GamepadGlyph.B, size = 14.dp)
                                Text("Voltar", color = visuals.textPrimary, fontSize = 11.sp)
                            }
                        }
                    }
                } else {
                    // MOBILE TOUCH LAYOUT
                    Surface(
                        color = visuals.cardSurface,
                        shape = panelShape,
                        border = BorderStroke(1.dp, subtleBorder),
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) {
                        ChatMessageFeed(
                            messages = messages,
                            listState = chatListState,
                            visuals = visuals,
                            timeFormatter = timeFormatter,
                            actionsFocusRequester = phraseFocusRequester,
                            onFollowLatestChange = { followLatest = it },
                            modifier = Modifier.fillMaxSize().padding(12.dp),
                        )
                    }

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 2.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        itemsIndexed(CONSOLE_QUICK_PHRASES, key = { idx, _ -> "quick_phrase_mobile_$idx" }) { idx, phrase ->
                            Surface(
                                color = visuals.cardSurface,
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, visuals.accent.copy(alpha = 0.4f)),
                                modifier = Modifier
                                    .then(if (idx == selectedPhraseIndex) Modifier.focusRequester(phraseFocusRequester) else Modifier)
                                    .onFocusChanged { if (it.isFocused) selectedPhraseIndex = idx }
                                    .chatAction(focusColor = focusOutline) { sendQuickPhrase(idx) },
                            ) {
                                Text(
                                    text = phrase,
                                    color = visuals.textPrimary,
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
                            placeholder = { Text("Digite sua mensagem...", color = visuals.textMuted, fontSize = 13.sp) },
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
                                    focusedTextColor = visuals.textPrimary,
                                    unfocusedTextColor = visuals.textPrimary,
                                    focusedBorderColor = visuals.accent,
                                    unfocusedBorderColor = visuals.textPrimary.copy(alpha = 0.25f),
                                ),
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            color = visuals.accent,
                            shape = itemShape,
                            modifier =
                                Modifier
                                    .size(48.dp)
                                    .chatAction(enabled = mobileDraft.isNotBlank(), focusColor = focusOutline) {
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
                                    tint = visuals.accentContrast,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        Surface(
                            color = visuals.cardSurface,
                            shape = itemShape,
                            border = BorderStroke(1.dp, visuals.cardBorder),
                            modifier = Modifier.size(48.dp).chatAction(focusColor = focusOutline) { reconnectNonce++ },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Reconectar",
                                    tint = visuals.textPrimary,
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
}

@Composable
private fun ChatMessageFeed(
    messages: List<MultiplayerChatMessage>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    visuals: HubThemeVisuals,
    timeFormatter: SimpleDateFormat,
    actionsFocusRequester: FocusRequester,
    onFollowLatestChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (messages.isEmpty()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(
                text = "Aguardando mensagens do servidor...",
                color = visuals.textMuted,
                fontSize = 13.sp,
            )
        }
        return
    }
    val scope = rememberCoroutineScope()
    var focused by remember { mutableStateOf(false) }
    var scrollJob by remember { mutableStateOf<Job?>(null) }
    val step = with(LocalDensity.current) { 96.dp.toPx() }
    val focusOutline = if (visuals.isLight) visuals.accent else Color.White
    val systemMsgColor = if (visuals.isLight) Color(0xFFB45309) else Color(0xFFFBBF24)
    Column(
        modifier = modifier
            .onFocusChanged {
                focused = it.isFocused
                if (!it.isFocused) scrollJob?.cancel()
            }
            .border(if (focused) 2.dp else 0.dp, if (focused) focusOutline else Color.Transparent, RoundedCornerShape(10.dp))
            .padding(6.dp)
            .focusProperties { left = actionsFocusRequester; right = actionsFocusRequester }
            .onPreviewKeyEvent { event ->
                val code = event.nativeKeyEvent.keyCode
                if (!focused || code !in setOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN)) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyDown) {
                    onFollowLatestChange(false)
                    scrollJob?.cancel()
                    scrollJob = scope.launch {
                        listState.scrollBy(if (code == KeyEvent.KEYCODE_DPAD_UP) -step else step)
                        onFollowLatestChange(!listState.canScrollForward)
                    }
                }
                true
            }.focusable(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("HISTÓRICO · ↑/↓ rolar · ←/→ ações", color = if (focused) visuals.textPrimary else visuals.textMuted, fontSize = 11.sp)
        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().weight(1f).clipToBounds(),
        ) {
            items(messages, key = { it.id }) { msg ->
                val timeStr = remember(msg.timestampMs) { timeFormatter.format(Date(msg.timestampMs)) }
                if (msg.isSystem) {
                    Text(
                        text = "[$timeStr] ${msg.text}",
                        color = systemMsgColor,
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
                            color = visuals.textMuted,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        Text(
                            text = "${msg.sender}:",
                            color = if (msg.isSelf) visuals.accent else visuals.secondaryAccent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Black,
                        )
                        Text(
                            text = msg.text,
                            color = visuals.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Normal,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatShortcutHint(
    glyph: GamepadGlyph,
    label: String,
    textColor: Color = Color(0xFFE2E8F0),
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
            color = textColor,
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
    val dismissPress = remember { BackKeyPressTracker() }
    val fieldFocus = remember { FocusRequester() }
    val focusOutline = if (visuals.isLight) visuals.accent else Color.White
    val dialogShape = RoundedCornerShape(visuals.cornerRadiusDp.coerceIn(6, 20).dp)
    LaunchedEffect(Unit) {
        runCatching { fieldFocus.requestFocus() }
    }
    BackHandler(onBack = onDismiss)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .imePadding()
                    .padding(20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                color = if (visuals.isLight) visuals.surfaceBg else Color(0xF50F172A),
                shape = dialogShape,
                border = BorderStroke(1.5.dp, visuals.accent.copy(alpha = 0.7f)),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp)
                        .onPreviewKeyEvent { event ->
                            if (event.nativeKeyEvent.keyCode !in setOf(KeyEvent.KEYCODE_BUTTON_B,
                                    KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE)) return@onPreviewKeyEvent false
                            val code = event.nativeKeyEvent.keyCode
                            if (event.type == KeyEventType.KeyDown) dismissPress.down(code, event.nativeKeyEvent.repeatCount)
                            if (event.type == KeyEventType.KeyUp && dismissPress.up(code, event.nativeKeyEvent.isCanceled)) onDismiss()
                            true
                        },
            ) {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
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
                    placeholder = { Text("Escreva sua mensagem...", color = visuals.textMuted) },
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
                            focusedTextColor = visuals.textPrimary,
                            unfocusedTextColor = visuals.textPrimary,
                            focusedBorderColor = visuals.accent,
                            unfocusedBorderColor = visuals.textPrimary.copy(alpha = 0.3f),
                        ),
                    modifier = Modifier.fillMaxWidth().focusRequester(fieldFocus),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ModalActionButton("CANCELAR", false, accent = visuals.accent, visuals = visuals, onClick = onDismiss)
                    Spacer(Modifier.width(10.dp))
                    Surface(
                        color = visuals.accent,
                        shape = RoundedCornerShape(visuals.cornerRadiusDp.coerceIn(4, 12).dp),
                        modifier =
                            Modifier.chatAction(enabled = draft.isNotBlank(), focusColor = focusOutline) {
                                if (draft.isNotBlank()) onSend(draft)
                            },
                    ) {
                        Text(
                            text = "ENVIAR",
                            color = visuals.accentContrast,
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
}


/** Native focus, touch and gamepad all activate the same visible action. */
@Composable
private fun Modifier.chatAction(
    enabled: Boolean = true,
    focusColor: Color = Color.White,
    onClick: () -> Unit,
): Modifier {
    var focused by remember { mutableStateOf(false) }
    val press = remember { BackKeyPressTracker() }
    return onFocusChanged {
        focused = it.isFocused
        if (!it.isFocused) press.reset()
    }.border(if (focused) 2.dp else 0.dp, if (focused) focusColor else Color.Transparent, RoundedCornerShape(10.dp))
        .onPreviewKeyEvent { event ->
            val code = event.nativeKeyEvent.keyCode
            if (!enabled || code !in setOf(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)) return@onPreviewKeyEvent false
            if (event.type == KeyEventType.KeyDown) press.down(code, event.nativeKeyEvent.repeatCount)
            if (event.type == KeyEventType.KeyUp && press.up(code, event.nativeKeyEvent.isCanceled)) onClick()
            true
        }.clickable(enabled = enabled, onClick = onClick)
}
