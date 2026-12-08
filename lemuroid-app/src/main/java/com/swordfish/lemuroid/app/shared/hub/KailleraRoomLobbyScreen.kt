package com.swordfish.lemuroid.app.shared.hub

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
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
import com.swordfish.lemuroid.lib.library.db.entity.Game
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val ROOM_LOBBY_QUICK_PHRASES =
    listOf(
        "Olá! Bem-vindo!",
        "Estou pronto!",
        "Pode começar!",
        "Espera 1 minuto",
        "Mais alguém vai entrar?",
        "Vamos começar!",
        "Qual controle está usando?",
        "Boa partida!",
    )

private val LOBBY_BG_TOP = Color(0xF5080C16)
private val LOBBY_BG_MID = Color(0xF80B1120)
private val LOBBY_BG_BOTTOM = Color(0xFA060911)
private val LOBBY_SURFACE = Color(0xCC0F172A)
private val LOBBY_SURFACE_ELEVATED = Color(0xE6162033)
private val LOBBY_BORDER = Color(0x33FFFFFF)
private val LOBBY_TEXT_PRIMARY = Color(0xFFF8FAFC)
private val LOBBY_TEXT_SECONDARY = Color(0xFF94A3B8)

/**
 * Console-first Pre-Game Waiting Room for Kaillera (Host & Guest).
 *
 * Keeps the live Kaillera UDP session open while players join and chat (`0x08`),
 * then hands off the connected socket directly to `BaseGameActivity` via
 * [KailleraSessionHandoff] when `0x11 START_GAME` is triggered so every emulator
 * boots together at Frame 0 before sending `0x15 READY_TO_PLAY`.
 *
 * TV / Console ergonomics:
 * - Left Analog / D-Pad ONLY navigates the Quick Phrases list.
 * - A: Send selected quick phrase to room chat.
 * - START (Host): Start match (`0x11 START_GAME`).
 * - X: Open console-safe free-text keyboard dialog.
 * - B / Back: Leave room and return to Multiplayer Hub.
 */
@Composable
fun KailleraRoomLobbyScreen(
    game: Game,
    sessionConfig: MultiplayerSessionConfig,
    activeTheme: FrontendTheme,
    visuals: HubThemeVisuals,
    isTvMode: Boolean,
    onBack: () -> Unit,
    onStartMatch: (Game, MultiplayerSessionConfig) -> Unit,
) {
    val context = LocalContext.current
    var statusText by remember {
        mutableStateOf(
            if (sessionConfig.isHost) {
                "Criando sala no servidor Kaillera..."
            } else {
                "Entrando na sala #${sessionConfig.kailleraGameId}..."
            },
        )
    }
    var handedOff by remember { mutableStateOf(false) }
    var startingMatch by remember { mutableStateOf(false) }

    val session =
        remember(sessionConfig) {
            KailleraNetplaySession(
                config = sessionConfig,
                onStatusNotice = { notice -> statusText = notice },
                onRemoteKeyEvent = { _, _, _ -> },
                onRemoteMotionEvent = { _, _, _, _ -> },
                manualStartLobby = true,
            )
        }

    LaunchedEffect(session) {
        session.start()
    }

    DisposableEffect(session) {
        onDispose {
            if (!handedOff) {
                session.close()
            }
        }
    }

    val roomPlayers by session.roomPlayers.collectAsState()
    val chatMessages by session.chatMessages.collectAsState()
    val roomReady by session.roomReady.collectAsState()
    val gameStarted by session.gameStarted.collectAsState()
    val failureReason by session.failureReason.collectAsState()

    // Automatic handoff to BaseGameActivity as soon as server broadcasts 0x11 START_GAME
    LaunchedEffect(gameStarted) {
        if (gameStarted && !handedOff) {
            handedOff = true
            val handoffToken = KailleraSessionHandoff.store(session)
            onStartMatch(game, sessionConfig.copy(kailleraHandoffToken = handoffToken))
        }
    }

    var selectedPhraseIndex by remember { mutableIntStateOf(0) }
    var draftMessage by remember { mutableStateOf("") }
    var showComposeDialog by remember { mutableStateOf(false) }
    val rootFocusRequester = remember { FocusRequester() }
    val chatListState = rememberLazyListState()
    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    LaunchedEffect(chatMessages.size) {
        if (chatMessages.isNotEmpty()) {
            chatListState.animateScrollToItem(chatMessages.lastIndex)
        }
    }

    LaunchedEffect(showComposeDialog) {
        if (!showComposeDialog) {
            runCatching { rootFocusRequester.requestFocus() }
        }
    }

    fun triggerHostStart() {
        if (!sessionConfig.isHost || !roomReady || startingMatch || failureReason != null) return
        startingMatch = true
        FrontendSoundEngine.playConfirm(context, activeTheme)
        session.requestHostStartGame()
    }

    fun sendQuickPhrase(index: Int) {
        val phrase = ROOM_LOBBY_QUICK_PHRASES.getOrNull(index) ?: return
        if (!roomReady || failureReason != null) return
        FrontendSoundEngine.playConfirm(context, activeTheme)
        session.sendChatMessage(phrase)
    }

    fun leaveRoom() {
        if (!handedOff) {
            session.close()
        }
        onBack()
    }

    BackHandler {
        if (showComposeDialog) {
            showComposeDialog = false
        } else {
            leaveRoom()
        }
    }

    val hostLabel =
        remember(sessionConfig) {
            val h = sessionConfig.hostIp.ifBlank { "Melhor servidor Kaillera" }
            if (sessionConfig.hostIp.isNotBlank()) "$h:${sessionConfig.port}" else h
        }

    BoxWithConstraints(
        modifier =
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(LOBBY_BG_TOP, LOBBY_BG_MID, LOBBY_BG_BOTTOM),
                    ),
                )
                .displayCutoutPadding()
                .navigationBarsPadding()
                .focusRequester(rootFocusRequester)
                .focusable()
                .onPreviewKeyEvent { ev ->
                    if (showComposeDialog) return@onPreviewKeyEvent false
                    val code = ev.nativeKeyEvent.keyCode
                    if (ev.type == KeyEventType.KeyDown) {
                        when (code) {
                            KeyEvent.KEYCODE_DPAD_UP -> {
                                if (selectedPhraseIndex > 0) {
                                    selectedPhraseIndex -= 1
                                    FrontendSoundEngine.playNavigate(context, activeTheme)
                                }
                                return@onPreviewKeyEvent true
                            }
                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                if (selectedPhraseIndex < ROOM_LOBBY_QUICK_PHRASES.lastIndex) {
                                    selectedPhraseIndex += 1
                                    FrontendSoundEngine.playNavigate(context, activeTheme)
                                }
                                return@onPreviewKeyEvent true
                            }
                            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                // Console rule: Left Analog / D-Pad stays strictly in the list
                                return@onPreviewKeyEvent true
                            }
                            KeyEvent.KEYCODE_BUTTON_A,
                            KeyEvent.KEYCODE_DPAD_CENTER,
                            KeyEvent.KEYCODE_ENTER,
                            KeyEvent.KEYCODE_NUMPAD_ENTER,
                            -> {
                                sendQuickPhrase(selectedPhraseIndex)
                                return@onPreviewKeyEvent true
                            }
                            KeyEvent.KEYCODE_BUTTON_X -> {
                                if (roomReady && failureReason == null) {
                                    showComposeDialog = true
                                }
                                return@onPreviewKeyEvent true
                            }
                            KeyEvent.KEYCODE_BUTTON_START -> {
                                triggerHostStart()
                                return@onPreviewKeyEvent true
                            }
                            KeyEvent.KEYCODE_BUTTON_B,
                            KeyEvent.KEYCODE_BACK,
                            KeyEvent.KEYCODE_ESCAPE,
                            -> {
                                leaveRoom()
                                return@onPreviewKeyEvent true
                            }
                        }
                    }
                    false
                },
    ) {
        val useConsoleLayout = isTvMode || maxWidth >= 760.dp

        if (useConsoleLayout) {
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Header
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = LOBBY_SURFACE_ELEVATED,
                    border = BorderStroke(1.dp, LOBBY_BORDER),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = visuals.accent.copy(alpha = 0.22f),
                                    border = BorderStroke(1.dp, visuals.accent.copy(alpha = 0.55f)),
                                ) {
                                    Text(
                                        text = if (sessionConfig.isHost) "SALA CRIADA • HOST" else "SALA KAILLERA • CONVIDADO",
                                        color = visuals.accent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Black,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                                Text(
                                    text = game.title,
                                    color = LOBBY_TEXT_PRIMARY,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "$hostLabel  •  $statusText",
                                color = if (failureReason != null) Color(0xFFFF6B6B) else LOBBY_TEXT_SECONDARY,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        // Status / Start pill
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color =
                                when {
                                    failureReason != null -> Color(0xFF4A1818)
                                    sessionConfig.isHost && roomReady && roomPlayers.size >= 2 -> Color(0xFF174E2B)
                                    sessionConfig.isHost && roomReady -> visuals.accent.copy(alpha = 0.24f)
                                    else -> LOBBY_SURFACE
                                },
                            border =
                                BorderStroke(
                                    1.2.dp,
                                    when {
                                        failureReason != null -> Color(0xFFFF6B6B)
                                        sessionConfig.isHost && roomReady && roomPlayers.size >= 2 -> Color(0xFF4ADE80)
                                        else -> visuals.accent.copy(alpha = 0.5f)
                                    },
                                ),
                            modifier =
                                if (sessionConfig.isHost && roomReady && failureReason == null) {
                                    Modifier.clickable { triggerHostStart() }
                                } else {
                                    Modifier
                                },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (sessionConfig.isHost) {
                                    GamepadButtonIcon(glyph = GamepadGlyph.START, size = 20.dp)
                                    Text(
                                        text =
                                            when {
                                                failureReason != null -> "FALHA NA SALA"
                                                startingMatch -> "INICIANDO..."
                                                roomPlayers.size >= 2 -> "INICIAR PARTIDA (${roomPlayers.size})"
                                                roomReady -> "INICIAR AGORA (${roomPlayers.size})"
                                                else -> "CONECTANDO..."
                                            },
                                        color = LOBBY_TEXT_PRIMARY,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Black,
                                    )
                                } else {
                                    Text(
                                        text =
                                            when {
                                                failureReason != null -> "ERRO AO ENTRAR"
                                                roomReady -> "AGUARDANDO HOST INICIAR (${roomPlayers.size})"
                                                else -> "CONECTANDO..."
                                            },
                                        color = LOBBY_TEXT_PRIMARY,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }
                }

                // 3-Column Console Body: Players | Room Chat | Quick Phrases
                Row(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Column 1: Players in room
                    Surface(
                        modifier = Modifier.weight(0.30f).fillMaxHeight(),
                        shape = RoundedCornerShape(16.dp),
                        color = LOBBY_SURFACE,
                        border = BorderStroke(1.dp, LOBBY_BORDER),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Person,
                                    contentDescription = null,
                                    tint = visuals.accent,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "JOGADORES (${roomPlayers.size})",
                                    color = LOBBY_TEXT_PRIMARY,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Black,
                                )
                            }
                            if (roomPlayers.isEmpty()) {
                                Text(
                                    text = "Conectando ao servidor...",
                                    color = LOBBY_TEXT_SECONDARY,
                                    fontSize = 12.sp,
                                )
                            } else {
                                LazyColumn(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    itemsIndexed(roomPlayers) { idx, player ->
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color =
                                                if (player.isSelf) {
                                                    visuals.accent.copy(alpha = 0.18f)
                                                } else {
                                                    LOBBY_SURFACE_ELEVATED
                                                },
                                            border =
                                                BorderStroke(
                                                    1.dp,
                                                    if (player.isSelf) visuals.accent.copy(alpha = 0.55f) else LOBBY_BORDER,
                                                ),
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = player.username + if (player.isSelf) " (Você)" else "",
                                                        color = LOBBY_TEXT_PRIMARY,
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    Text(
                                                        text = "Jogador ${idx + 1}",
                                                        color = LOBBY_TEXT_SECONDARY,
                                                        fontSize = 11.sp,
                                                    )
                                                }
                                                Text(
                                                    text = if (player.pingMs > 0) "${player.pingMs} ms" else "Online",
                                                    color = Color(0xFF4ADE80),
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            Text(
                                text =
                                    if (sessionConfig.isHost) {
                                        "Quando os jogadores entrarem, aperte START para iniciar o jogo juntos do Frame 0."
                                    } else {
                                        "O jogo abrirá automaticamente assim que o anfitrião apertar Iniciar."
                                    },
                                color = LOBBY_TEXT_SECONDARY,
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                            )
                        }
                    }

                    // Column 2: Live Room Chat (0x08)
                    Surface(
                        modifier = Modifier.weight(0.42f).fillMaxHeight(),
                        shape = RoundedCornerShape(16.dp),
                        color = LOBBY_SURFACE,
                        border = BorderStroke(1.dp, LOBBY_BORDER),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Chat,
                                    contentDescription = null,
                                    tint = visuals.accent,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "CHAT DA SALA",
                                    color = LOBBY_TEXT_PRIMARY,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Black,
                                )
                            }
                            LazyColumn(
                                state = chatListState,
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                items(chatMessages) { msg ->
                                    RoomLobbyChatRow(msg = msg, timeFormatter = timeFormatter, accent = visuals.accent)
                                }
                            }
                        }
                    }

                    // Column 3: Quick Phrases (ONLY list controlled by Left Analog / D-Pad)
                    Surface(
                        modifier = Modifier.weight(0.28f).fillMaxHeight(),
                        shape = RoundedCornerShape(16.dp),
                        color = LOBBY_SURFACE,
                        border = BorderStroke(1.dp, visuals.accent.copy(alpha = 0.45f)),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "FRASES RÁPIDAS (↑/↓ + A)",
                                color = visuals.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Black,
                            )
                            LazyColumn(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                itemsIndexed(ROOM_LOBBY_QUICK_PHRASES) { idx, phrase ->
                                    val selected = idx == selectedPhraseIndex
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color =
                                            if (selected) {
                                                visuals.accent.copy(alpha = 0.28f)
                                            } else {
                                                LOBBY_SURFACE_ELEVATED
                                            },
                                        border =
                                            BorderStroke(
                                                width = if (selected) 1.5.dp else 1.dp,
                                                color = if (selected) visuals.accent else LOBBY_BORDER,
                                            ),
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    selectedPhraseIndex = idx
                                                    sendQuickPhrase(idx)
                                                },
                                    ) {
                                        Text(
                                            text = phrase,
                                            color = if (selected) LOBBY_TEXT_PRIMARY else LOBBY_TEXT_SECONDARY,
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Footer Shortcuts Bar
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = LOBBY_SURFACE_ELEVATED,
                    border = BorderStroke(1.dp, LOBBY_BORDER),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        if (sessionConfig.isHost) {
                            RoomLobbyShortcutHint(GamepadGlyph.START, "Iniciar Partida")
                        }
                        RoomLobbyShortcutHint(GamepadGlyph.A, "Enviar Frase")
                        RoomLobbyShortcutHint(GamepadGlyph.X, "Digitar Mensagem")
                        RoomLobbyShortcutHint(GamepadGlyph.B, "Sair da Sala")
                    }
                }
            }
        } else {
            // Mobile Touch Layout
            Column(
                modifier = Modifier.fillMaxSize().imePadding().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Mobile Top Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = LOBBY_SURFACE_ELEVATED,
                        border = BorderStroke(1.dp, LOBBY_BORDER),
                        modifier = Modifier.size(40.dp).clickable { leaveRoom() },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.ArrowBack,
                                contentDescription = "Sair da sala",
                                tint = LOBBY_TEXT_PRIMARY,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = game.title,
                            color = LOBBY_TEXT_PRIMARY,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = statusText,
                            color = if (failureReason != null) Color(0xFFFF6B6B) else LOBBY_TEXT_SECONDARY,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Players Strip
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp),
                ) {
                    itemsIndexed(roomPlayers) { idx, player ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (player.isSelf) visuals.accent.copy(alpha = 0.22f) else LOBBY_SURFACE_ELEVATED,
                            border = BorderStroke(1.dp, if (player.isSelf) visuals.accent else LOBBY_BORDER),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "P${idx + 1}",
                                    color = visuals.accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Black,
                                )
                                Text(
                                    text = player.username,
                                    color = LOBBY_TEXT_PRIMARY,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }

                // Room Chat Feed
                Surface(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = LOBBY_SURFACE,
                    border = BorderStroke(1.dp, LOBBY_BORDER),
                ) {
                    LazyColumn(
                        state = chatListState,
                        modifier = Modifier.fillMaxSize().padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(chatMessages) { msg ->
                            RoomLobbyChatRow(msg = msg, timeFormatter = timeFormatter, accent = visuals.accent)
                        }
                    }
                }

                // Quick Phrases Row
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(ROOM_LOBBY_QUICK_PHRASES) { idx, phrase ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = LOBBY_SURFACE_ELEVATED,
                            border = BorderStroke(1.dp, LOBBY_BORDER),
                            modifier = Modifier.clickable { sendQuickPhrase(idx) },
                        ) {
                            Text(
                                text = phrase,
                                color = LOBBY_TEXT_PRIMARY,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                // Inline Chat Input
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = draftMessage,
                        onValueChange = { draftMessage = it.take(120) },
                        placeholder = { Text("Mensagem na sala...", color = LOBBY_TEXT_SECONDARY, fontSize = 13.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions =
                            KeyboardActions(
                                onSend = {
                                    val clean = draftMessage.trim()
                                    if (clean.isNotEmpty() && roomReady) {
                                        session.sendChatMessage(clean)
                                        draftMessage = ""
                                    }
                                },
                            ),
                        colors =
                            OutlinedTextFieldDefaults.colors(
                                focusedTextColor = LOBBY_TEXT_PRIMARY,
                                unfocusedTextColor = LOBBY_TEXT_PRIMARY,
                                focusedBorderColor = visuals.accent,
                                unfocusedBorderColor = LOBBY_BORDER,
                            ),
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = visuals.accent,
                        modifier =
                            Modifier
                                .size(48.dp)
                                .clickable {
                                    val clean = draftMessage.trim()
                                    if (clean.isNotEmpty() && roomReady) {
                                        session.sendChatMessage(clean)
                                        draftMessage = ""
                                    }
                                },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Send,
                                contentDescription = "Enviar",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                // Primary Start Button (Host) or Waiting Indicator (Guest)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color =
                        when {
                            failureReason != null -> Color(0xFF4A1818)
                            sessionConfig.isHost && roomReady -> Color(0xFF16A34A)
                            else -> LOBBY_SURFACE_ELEVATED
                        },
                    border = BorderStroke(1.dp, if (sessionConfig.isHost && roomReady) Color(0xFF4ADE80) else LOBBY_BORDER),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .let { mod ->
                                if (sessionConfig.isHost && roomReady && failureReason == null) {
                                    mod.clickable { triggerHostStart() }
                                } else {
                                    mod
                                }
                            },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp, horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        if (sessionConfig.isHost) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text =
                                    when {
                                        failureReason != null -> "ERRO NA SALA — VOLTAR"
                                        startingMatch -> "INICIANDO PARTIDA..."
                                        roomPlayers.size >= 2 -> "INICIAR PARTIDA (${roomPlayers.size} JOGADORES)"
                                        roomReady -> "INICIAR PARTIDA (${roomPlayers.size} NA SALA)"
                                        else -> "CONECTANDO AO SERVIDOR..."
                                    },
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Black,
                            )
                        } else {
                            Text(
                                text =
                                    if (failureReason != null) {
                                        "Não foi possível permanecer na sala"
                                    } else {
                                        "Aguardando o anfitrião iniciar (${roomPlayers.size} na sala)..."
                                    },
                                color = LOBBY_TEXT_PRIMARY,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showComposeDialog) {
        KailleraRoomChatComposeDialog(
            accent = visuals.accent,
            onSend = { text ->
                session.sendChatMessage(text)
                showComposeDialog = false
            },
            onDismiss = { showComposeDialog = false },
        )
    }
}

@Composable
private fun RoomLobbyChatRow(
    msg: MultiplayerChatMessage,
    timeFormatter: SimpleDateFormat,
    accent: Color,
) {
    val time = remember(msg.timestampMs) { timeFormatter.format(Date(msg.timestampMs)) }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(
                    if (msg.isSystem) accent.copy(alpha = 0.14f) else LOBBY_SURFACE_ELEVATED.copy(alpha = 0.65f),
                )
                .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = time,
            color = LOBBY_TEXT_SECONDARY,
            fontSize = 11.sp,
        )
        Text(
            text = if (msg.isSystem) msg.text else "${msg.sender}: ${msg.text}",
            color = if (msg.isSystem) accent else LOBBY_TEXT_PRIMARY,
            fontSize = 12.sp,
            fontWeight = if (msg.isSystem) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun RoomLobbyShortcutHint(
    glyph: GamepadGlyph,
    label: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        GamepadButtonIcon(glyph = glyph, size = 18.dp)
        Text(
            text = label,
            color = LOBBY_TEXT_PRIMARY,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun KailleraRoomChatComposeDialog(
    accent: Color,
    onSend: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf("") }
    val fieldFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { fieldFocus.requestFocus() } }

    fun submit() {
        val clean = text.trim()
        if (clean.isNotEmpty()) {
            onSend(clean)
        } else {
            onDismiss()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            modifier = Modifier.fillMaxSize().imePadding().padding(horizontal = 24.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth().widthIn(max = 520.dp),
                shape = RoundedCornerShape(18.dp),
                color = LOBBY_SURFACE_ELEVATED,
                border = BorderStroke(1.5.dp, accent.copy(alpha = 0.65f)),
            ) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(20.dp)
                            .onPreviewKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyDown) {
                                    when (ev.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_BUTTON_START -> {
                                            submit()
                                            return@onPreviewKeyEvent true
                                        }
                                        KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_ESCAPE -> {
                                            onDismiss()
                                            return@onPreviewKeyEvent true
                                        }
                                    }
                                }
                                false
                            },
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        text = "Enviar mensagem na sala",
                        color = LOBBY_TEXT_PRIMARY,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Black,
                    )
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it.take(120) },
                        singleLine = true,
                        placeholder = { Text("Digite sua mensagem...", color = LOBBY_TEXT_SECONDARY) },
                        modifier = Modifier.fillMaxWidth().focusRequester(fieldFocus),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { submit() }),
                        colors =
                            OutlinedTextFieldDefaults.colors(
                                focusedTextColor = LOBBY_TEXT_PRIMARY,
                                unfocusedTextColor = LOBBY_TEXT_PRIMARY,
                                focusedBorderColor = accent,
                                unfocusedBorderColor = LOBBY_BORDER,
                            ),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = LOBBY_SURFACE,
                            border = BorderStroke(1.dp, LOBBY_BORDER),
                            modifier = Modifier.clickable { onDismiss() },
                        ) {
                            Text(
                                text = "Cancelar (B)",
                                color = LOBBY_TEXT_SECONDARY,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = accent,
                            modifier = Modifier.clickable { submit() },
                        ) {
                            Text(
                                text = "Enviar (START)",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Black,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
