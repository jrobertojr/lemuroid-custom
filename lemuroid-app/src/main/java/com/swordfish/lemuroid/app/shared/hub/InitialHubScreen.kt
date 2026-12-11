package com.swordfish.lemuroid.app.shared.hub

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.Image
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.layout.ContentScale
import com.swordfish.lemuroid.R
import android.view.KeyEvent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.imageLoader
import coil.request.ImageRequest
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.FrontendTheme
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.GamepadButtonIcon
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.GamepadGlyph
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.GamepadHintBar
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.GeneratedThemeBackdrop
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.artworkResource
import com.swordfish.lemuroid.app.shared.ui.FrontendSoundEngine

enum class HubModule {
    PLAY,
    LOCADORA,
    MULTIPLAYER,
}

private var videoGameSplashShownInProcess = false

private enum class HubOverlayState {
    NONE,
    SETTINGS_MENU,
    THEME_PICKER,
    UPDATE_PROMPT,
}

private data class HubCardSpec(
    val module: HubModule,
    val title: String,
    val subtitle: String,
    val badge: String,
    val icon: ImageVector,
)

@Composable
fun InitialHubScreen(
    activeTheme: FrontendTheme,
    totalGames: Int,
    totalSystems: Int,
    folderDisplayPath: String,
    onSelectTheme: (FrontendTheme) -> Unit,
    onPickGlobalFolder: () -> Unit,
    onSyncLibrary: () -> Unit = {},
    isSyncingLibrary: Boolean = false,
    initialOpenSettings: Boolean = false,
    onConsumedInitialOpenSettings: () -> Unit = {},
    onOpenSettings: () -> Unit,
    onOpenPlay: () -> Unit,
    onOpenLocadora: () -> Unit,
    onOpenMultiplayer: () -> Unit,
    onRequestExit: (() -> Unit)? = null,
    isTvMode: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val romFolderGate = remember(context) { RomFolderGate(context) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val visuals = remember(activeTheme) { HubConfigManager.visualsFor(activeTheme) }
    val activeServer = remember(context) { HubConfigManager.getSelectedMultiplayerServer(context) }

    var showSplash by rememberSaveable { mutableStateOf(!videoGameSplashShownInProcess) }
    LaunchedEffect(showSplash) {
        if (videoGameSplashShownInProcess && showSplash) {
            showSplash = false
        } else if (showSplash) {
            kotlinx.coroutines.delay(1450L)
            videoGameSplashShownInProcess = true
            showSplash = false
        }
    }
    LaunchedEffect(activeTheme, showSplash) {
        if (showSplash) {
            val request =
                ImageRequest.Builder(context)
                    .data(activeTheme.artworkResource())
                    .allowHardware(true)
                    .build()
            context.imageLoader.enqueue(request)
        }
    }

    val appEntryId by AppEntrySessionTracker.entryId.collectAsState()
    var availableRelease by remember { mutableStateOf(GitHubReleaseUpdater.cachedRelease) }
    var updatePromptRelease by remember { mutableStateOf<GitHubReleaseInfo?>(null) }
    var updatePromptButtonIndex by rememberSaveable { mutableIntStateOf(0) } // 0 = Sim, 1 = Não
    val actionKeyTracker = remember { BackKeyPressTracker() }
    var isUpdatingApp by remember { mutableStateOf(false) }
    var updateProgressPct by remember { mutableIntStateOf(0) }
    var updateProgressText by remember { mutableStateOf<String?>(null) }

    var selectedCardIndex by rememberSaveable { mutableIntStateOf(0) }
    var cardsAreVertical by remember { mutableStateOf(false) }
    var themePickerColumns by remember { mutableIntStateOf(3) }
    var focusedRow by rememberSaveable { mutableIntStateOf(1) } // 0 = top bar, 1 = cards
    var topBarFocusIndex by rememberSaveable { mutableIntStateOf(0) } // 0 = Configurações, 1 = Sair
    var overlayState by rememberSaveable { mutableStateOf(HubOverlayState.NONE) }
    var settingsMenuIndex by rememberSaveable { mutableIntStateOf(0) }
    var themePickerIndex by rememberSaveable(activeTheme) {
        mutableIntStateOf(FrontendTheme.entries.indexOf(activeTheme).coerceAtLeast(0))
    }
    var localSyncTriggered by remember { mutableStateOf(false) }
    var sawSyncRunning by remember { mutableStateOf(false) }
    var syncCompletedNotice by remember { mutableStateOf<String?>(null) }

    // Observe lifecycle explicitly: the Central can be composed from an Activity onResume.
    var isResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val lifecycle = lifecycleOwner.lifecycle
        val observer = LifecycleEventObserver { _, _ ->
            isResumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (!isResumed) actionKeyTracker.reset()
        }
        lifecycle.addObserver(observer)
        isResumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // Leaving RESUMED cancels polling. Failures retain the last successful result and back off.
    LaunchedEffect(lifecycleOwner, isResumed, appEntryId) {
        if (isResumed) {
            while (true) {
                val currentCached = GitHubReleaseUpdater.cachedRelease
                if (currentCached != null && availableRelease != currentCached) {
                    availableRelease = currentCached
                }
                var retryDelay = GitHubReleaseUpdater.nextRefreshDelayMs()
                val needsRefresh =
                    AppEntrySessionTracker.shouldRefreshForEntry(
                        entryId = appEntryId,
                        cachedRelease = currentCached,
                        cacheExpired = GitHubReleaseUpdater.shouldRefreshRelease(),
                        nowElapsedMs = android.os.SystemClock.elapsedRealtime(),
                        lastCheckedAtMs = GitHubReleaseUpdater.lastCheckedElapsedMs(),
                    )
                if (needsRefresh) {
                    val result = GitHubReleaseUpdater.checkLatestRelease(context)
                    result.onSuccess { info ->
                        availableRelease = info
                        AppEntrySessionTracker.recordEntryChecked(appEntryId)
                    }
                    retryDelay = if (result.isSuccess) GitHubReleaseUpdater.nextRefreshDelayMs() else RELEASE_CACHE_TTL_MS
                } else {
                    AppEntrySessionTracker.recordEntryChecked(appEntryId)
                }
                delay(retryDelay.coerceAtLeast(1000L))
            }
        }
    }

    LaunchedEffect(appEntryId, availableRelease, showSplash, overlayState, isUpdatingApp) {
        val release = availableRelease
        if (
            AppEntrySessionTracker.shouldShowPrompt(
                entryId = appEntryId,
                release = release,
                showSplash = showSplash,
                hasActiveOverlay = overlayState != HubOverlayState.NONE,
                isUpdatingApp = isUpdatingApp,
            )
        ) {
            updatePromptRelease = release
            updatePromptButtonIndex = 0
            actionKeyTracker.reset()
            overlayState = HubOverlayState.UPDATE_PROMPT
        } else if (overlayState == HubOverlayState.UPDATE_PROMPT && (updatePromptRelease ?: availableRelease)?.canDownload != true) {
            updatePromptRelease = null
            overlayState = HubOverlayState.NONE
        }
    }

    fun handleCheckOrInstallUpdate() {
        if (isUpdatingApp) return
        val cached = availableRelease
        if (cached != null && cached.canDownload && !GitHubReleaseUpdater.shouldRefreshRelease()) {
            AppEntrySessionTracker.markPromptHandled(appEntryId, cached.tagName)
            isUpdatingApp = true
            updateProgressPct = 0
            updateProgressText = "Preparando atualização ${cached.tagName}..."
            scope.launch {
                val res =
                    GitHubReleaseUpdater.downloadAndLaunchInstaller(context, cached) { pct, msg ->
                        updateProgressPct = pct
                        updateProgressText = msg
                    }
                isUpdatingApp = false
                updateProgressText = null
                res.onFailure { err ->
                    syncCompletedNotice = "Erro ao atualizar: ${err.message ?: "tente novamente"}"
                }
            }
            return
        }
        isUpdatingApp = true
        updateProgressPct = 0
        updateProgressText = "Verificando atualizações no GitHub..."
        scope.launch {
            val res = GitHubReleaseUpdater.checkLatestRelease(context)
            isUpdatingApp = false
            updateProgressText = null
            res.onSuccess { info ->
                availableRelease = info
                AppEntrySessionTracker.recordEntryChecked(appEntryId)
                if (info.canDownload) {
                    AppEntrySessionTracker.markPromptHandled(appEntryId, info.tagName)
                    syncCompletedNotice = "Nova versão ${info.tagName} encontrada! Iniciando download..."
                    handleCheckOrInstallUpdate()
                } else if (info.hasMissingApk) {
                    syncCompletedNotice =
                        "A versão ${info.tagName} foi publicada, mas o APK ainda não está disponível. Tente novamente mais tarde."
                } else if (info.hasIncompatibleAssets) {
                    syncCompletedNotice =
                        "Nenhum APK compatível encontrado para a arquitetura deste dispositivo."
                } else {
                    syncCompletedNotice =
                        "Você já está na versão mais recente (v${GitHubReleaseUpdater.currentInstalledVersion()})."
                }
            }.onFailure { err ->
                syncCompletedNotice = "Não foi possível verificar atualizações (${err.message ?: "sem rede"})."
            }
        }
    }

    fun dismissUpdatePrompt() {
        val tag = (updatePromptRelease ?: availableRelease)?.tagName
        if (tag != null) {
            AppEntrySessionTracker.markPromptHandled(appEntryId, tag)
        }
        updatePromptRelease = null
        actionKeyTracker.reset()
        if (overlayState == HubOverlayState.UPDATE_PROMPT) {
            overlayState = HubOverlayState.NONE
        }
    }

    fun confirmUpdatePrompt() {
        val release = updatePromptRelease ?: availableRelease
        if (release != null) {
            AppEntrySessionTracker.markPromptHandled(appEntryId, release.tagName)
        }
        updatePromptRelease = null
        actionKeyTracker.reset()
        overlayState = HubOverlayState.NONE
        handleCheckOrInstallUpdate()
    }

    LaunchedEffect(isSyncingLibrary, localSyncTriggered) {
        if (isSyncingLibrary) {
            sawSyncRunning = true
            localSyncTriggered = true
            syncCompletedNotice = null
        } else if (localSyncTriggered) {
            if (!sawSyncRunning) {
                kotlinx.coroutines.delay(1600L)
            }
            if (!isSyncingLibrary) {
                val wasRunning = sawSyncRunning
                localSyncTriggered = false
                sawSyncRunning = false
                syncCompletedNotice = if (wasRunning) {
                    "Biblioteca atualizada • $totalGames jogos em $totalSystems sistemas."
                } else {
                    "Sincronização solicitada. A biblioteca será atualizada em segundo plano."
                }
            }
        }
    }

    LaunchedEffect(syncCompletedNotice) {
        val current = syncCompletedNotice
        if (current != null) {
            kotlinx.coroutines.delay(if (current.length > 65) 5500L else 3200L)
            syncCompletedNotice = null
        }
    }

    BackHandler(enabled = overlayState != HubOverlayState.NONE) {
        when (overlayState) {
            HubOverlayState.THEME_PICKER -> overlayState = HubOverlayState.SETTINGS_MENU
            HubOverlayState.SETTINGS_MENU -> overlayState = HubOverlayState.NONE
            HubOverlayState.UPDATE_PROMPT -> dismissUpdatePrompt()
            HubOverlayState.NONE -> Unit
        }
    }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(initialOpenSettings) {
        if (initialOpenSettings) {
            overlayState = HubOverlayState.SETTINGS_MENU
            onConsumedInitialOpenSettings()
        }
    }
    LaunchedEffect(overlayState, showSplash, isResumed) {
        actionKeyTracker.reset()
        if (isResumed && !showSplash) runCatching { focusRequester.requestFocus() }
    }

    val cards =
        remember(totalGames, totalSystems, activeServer) {
            listOf(
                HubCardSpec(
                    module = HubModule.PLAY,
                    title = "JOGAR",
                    subtitle = "Sua biblioteca de consoles, saves e emuladores",
                    badge =
                        if (totalGames > 0) {
                            "$totalGames jogos • $totalSystems consoles"
                        } else {
                            "Biblioteca local"
                        },
                    icon = Icons.Default.SportsEsports,
                ),
                HubCardSpec(
                    module = HubModule.LOCADORA,
                    title = "LOCADORA",
                    subtitle = "Catálogo completo, capas e downloads diretos",
                    badge = "Catálogo & Downloads",
                    icon = Icons.Default.CloudDownload,
                ),
                HubCardSpec(
                    module = HubModule.MULTIPLAYER,
                    title = "MULTIPLAYER",
                    subtitle = "Salas públicas e jogos da sua coleção",
                    badge = "Comunidade",
                    icon = Icons.Default.Groups,
                ),
            )
        }

    fun openModule(module: HubModule) {
        FrontendSoundEngine.playConfirm(context, activeTheme)
        romFolderGate.enter(onReady = {
            when (module) {
                HubModule.PLAY -> onOpenPlay()
                HubModule.LOCADORA -> onOpenLocadora()
                HubModule.MULTIPLAYER -> onOpenMultiplayer()
            }
        })
    }

    fun executeSettingsMenuAction(index: Int) {
        FrontendSoundEngine.playConfirm(context, activeTheme)
        when (index) {
            0 -> {
                themePickerIndex = FrontendTheme.entries.indexOf(activeTheme).coerceAtLeast(0)
                overlayState = HubOverlayState.THEME_PICKER
            }
            1 -> {
                overlayState = HubOverlayState.NONE
                onPickGlobalFolder()
            }
            2 -> {
                overlayState = HubOverlayState.NONE
                localSyncTriggered = true
                syncCompletedNotice = null
                onSyncLibrary()
            }
            3 -> {
                overlayState = HubOverlayState.NONE
                onOpenSettings()
            }
            4 -> {
                overlayState = HubOverlayState.NONE
                handleCheckOrInstallUpdate()
            }
        }
    }

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .focusRequester(focusRequester)
                .focusable()
                .onPreviewKeyEvent { keyEvent ->
                    if (showSplash) return@onPreviewKeyEvent true
                    val actionKey = keyEvent.nativeKeyEvent.keyCode in setOf(
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
                        KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_BUTTON_B,
                        KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_BUTTON_SELECT,
                    )
                    if (actionKey) {
                        if (keyEvent.type == KeyEventType.KeyDown) {
                            if (keyEvent.nativeKeyEvent.isCanceled) actionKeyTracker.reset()
                            else actionKeyTracker.down(
                                keyEvent.nativeKeyEvent.keyCode,
                                keyEvent.nativeKeyEvent.repeatCount,
                                keyEvent.nativeKeyEvent.downTime,
                            )
                            return@onPreviewKeyEvent true
                        }
                        if (keyEvent.type != KeyEventType.KeyUp ||
                            !actionKeyTracker.up(
                                keyEvent.nativeKeyEvent.keyCode,
                                keyEvent.nativeKeyEvent.isCanceled,
                                keyEvent.nativeKeyEvent.downTime,
                            )
                        ) {
                            return@onPreviewKeyEvent true
                        }
                    } else if (keyEvent.type != KeyEventType.KeyDown) {
                        return@onPreviewKeyEvent false
                    }
                    val code = keyEvent.nativeKeyEvent.keyCode

                    when (overlayState) {
                        HubOverlayState.UPDATE_PROMPT -> {
                            when (code) {
                                KeyEvent.KEYCODE_DPAD_LEFT,
                                KeyEvent.KEYCODE_DPAD_RIGHT,
                                -> {
                                    val next = if (code == KeyEvent.KEYCODE_DPAD_LEFT) 0 else 1
                                    if (next != updatePromptButtonIndex) {
                                        updatePromptButtonIndex = next
                                        FrontendSoundEngine.playNavigate(context, activeTheme)
                                    }
                                    true
                                }
                                KeyEvent.KEYCODE_DPAD_UP,
                                KeyEvent.KEYCODE_DPAD_DOWN,
                                -> true
                                KeyEvent.KEYCODE_DPAD_CENTER,
                                KeyEvent.KEYCODE_ENTER,
                                KeyEvent.KEYCODE_NUMPAD_ENTER,
                                KeyEvent.KEYCODE_BUTTON_A,
                                -> {
                                    FrontendSoundEngine.playConfirm(context, activeTheme)
                                    if (updatePromptButtonIndex == 0) {
                                        confirmUpdatePrompt()
                                    } else {
                                        dismissUpdatePrompt()
                                    }
                                    true
                                }
                                KeyEvent.KEYCODE_BACK,
                                KeyEvent.KEYCODE_BUTTON_B,
                                -> {
                                    dismissUpdatePrompt()
                                    true
                                }
                                KeyEvent.KEYCODE_BUTTON_START,
                                KeyEvent.KEYCODE_MENU,
                                KeyEvent.KEYCODE_BUTTON_SELECT,
                                -> true
                                else -> false
                            }
                        }

                        HubOverlayState.THEME_PICKER -> {
                            val themes = FrontendTheme.entries
                            when (code) {
                                KeyEvent.KEYCODE_DPAD_LEFT,
                                KeyEvent.KEYCODE_DPAD_RIGHT,
                                KeyEvent.KEYCODE_DPAD_UP,
                                KeyEvent.KEYCODE_DPAD_DOWN,
                                -> {
                                    val direction = when (code) {
                                        KeyEvent.KEYCODE_DPAD_LEFT -> HubDirectionalNavigation.Direction.LEFT
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> HubDirectionalNavigation.Direction.RIGHT
                                        KeyEvent.KEYCODE_DPAD_UP -> HubDirectionalNavigation.Direction.UP
                                        else -> HubDirectionalNavigation.Direction.DOWN
                                    }
                                    val next = HubDirectionalNavigation.move(themePickerIndex, themes.size, themePickerColumns, direction)
                                    if (next != themePickerIndex) {
                                        themePickerIndex = next
                                        FrontendSoundEngine.playNavigate(context, activeTheme)
                                    }
                                    true
                                }
                                KeyEvent.KEYCODE_DPAD_CENTER,
                                KeyEvent.KEYCODE_ENTER,
                                KeyEvent.KEYCODE_NUMPAD_ENTER,
                                KeyEvent.KEYCODE_BUTTON_A,
                                -> {
                                    val chosen = themes[themePickerIndex.coerceIn(0, themes.lastIndex)]
                                    onSelectTheme(chosen)
                                    FrontendSoundEngine.playConfirm(context, chosen)
                                    overlayState = HubOverlayState.SETTINGS_MENU
                                    true
                                }
                                KeyEvent.KEYCODE_BACK,
                                KeyEvent.KEYCODE_BUTTON_B,
                                -> {
                                    overlayState = HubOverlayState.SETTINGS_MENU
                                    true
                                }
                                else -> false
                            }
                        }

                        HubOverlayState.SETTINGS_MENU -> {
                            when (code) {
                                KeyEvent.KEYCODE_DPAD_UP -> {
                                    settingsMenuIndex = (settingsMenuIndex - 1).coerceAtLeast(0)
                                    FrontendSoundEngine.playNavigate(context, activeTheme)
                                    true
                                }
                                KeyEvent.KEYCODE_DPAD_DOWN -> {
                                    settingsMenuIndex = (settingsMenuIndex + 1).coerceAtMost(4)
                                    FrontendSoundEngine.playNavigate(context, activeTheme)
                                    true
                                }
                                KeyEvent.KEYCODE_DPAD_CENTER,
                                KeyEvent.KEYCODE_ENTER,
                                KeyEvent.KEYCODE_NUMPAD_ENTER,
                                KeyEvent.KEYCODE_BUTTON_A,
                                -> {
                                    executeSettingsMenuAction(settingsMenuIndex)
                                    true
                                }
                                KeyEvent.KEYCODE_BACK,
                                KeyEvent.KEYCODE_BUTTON_B,
                                KeyEvent.KEYCODE_BUTTON_START,
                                -> {
                                    overlayState = HubOverlayState.NONE
                                    true
                                }
                                else -> false
                            }
                        }

                        HubOverlayState.NONE -> {
                            val topBarItemCount = if (onRequestExit != null) 2 else 1
                            when (code) {
                                KeyEvent.KEYCODE_DPAD_UP -> {
                                    if (focusedRow == 1) {
                                        if (cardsAreVertical && selectedCardIndex > 0) {
                                            selectedCardIndex -= 1
                                        } else {
                                            focusedRow = 0
                                            topBarFocusIndex = topBarFocusIndex.coerceIn(0, topBarItemCount - 1)
                                        }
                                        FrontendSoundEngine.playNavigate(context, activeTheme)
                                    }
                                    true
                                }
                                KeyEvent.KEYCODE_DPAD_DOWN -> {
                                    if (focusedRow == 0) {
                                        focusedRow = 1
                                        FrontendSoundEngine.playNavigate(context, activeTheme)
                                    } else if (cardsAreVertical && selectedCardIndex < cards.lastIndex) {
                                        selectedCardIndex += 1
                                        FrontendSoundEngine.playNavigate(context, activeTheme)
                                    }
                                    true
                                }
                                KeyEvent.KEYCODE_DPAD_LEFT -> {
                                    if (focusedRow == 0) {
                                        topBarFocusIndex = (topBarFocusIndex - 1).coerceAtLeast(0)
                                    } else if (!cardsAreVertical) {
                                        selectedCardIndex = (selectedCardIndex - 1).coerceAtLeast(0)
                                    }
                                    FrontendSoundEngine.playNavigate(context, activeTheme)
                                    true
                                }
                                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                    if (focusedRow == 0) {
                                        topBarFocusIndex = (topBarFocusIndex + 1).coerceAtMost(topBarItemCount - 1)
                                    } else if (!cardsAreVertical) {
                                        selectedCardIndex = (selectedCardIndex + 1).coerceAtMost(cards.lastIndex)
                                    }
                                    FrontendSoundEngine.playNavigate(context, activeTheme)
                                    true
                                }
                                KeyEvent.KEYCODE_DPAD_CENTER,
                                KeyEvent.KEYCODE_ENTER,
                                KeyEvent.KEYCODE_NUMPAD_ENTER,
                                KeyEvent.KEYCODE_BUTTON_A,
                                -> {
                                    if (focusedRow == 0) {
                                        if (topBarFocusIndex == 0 || onRequestExit == null) {
                                            settingsMenuIndex = 0
                                            overlayState = HubOverlayState.SETTINGS_MENU
                                            FrontendSoundEngine.playConfirm(context, activeTheme)
                                        } else {
                                            FrontendSoundEngine.playConfirm(context, activeTheme)
                                            onRequestExit()
                                        }
                                    } else {
                                        openModule(cards[selectedCardIndex].module)
                                    }
                                    true
                                }
                                KeyEvent.KEYCODE_BUTTON_SELECT -> {
                                    FrontendSoundEngine.playConfirm(context, activeTheme)
                                    onSyncLibrary()
                                    true
                                }
                                KeyEvent.KEYCODE_BUTTON_START,
                                KeyEvent.KEYCODE_MENU,
                                -> {
                                    settingsMenuIndex = 0
                                    overlayState = HubOverlayState.SETTINGS_MENU
                                    FrontendSoundEngine.playConfirm(context, activeTheme)
                                    true
                                }
                                KeyEvent.KEYCODE_BACK,
                                KeyEvent.KEYCODE_BUTTON_B,
                                -> {
                                    // Same safe confirmation used by the visible Sair action.
                                    onRequestExit?.invoke()
                                    true
                                }
                                else -> false
                            }
                        }
                    }
                },
    ) {
        if (showSplash) {
            // Pixel-art splash, once per process and skippable on tap.
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(Color(0xFF05070E))
                        .clickable {
                            videoGameSplashShownInProcess = true
                            showSplash = false
                        },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    bitmap = ImageBitmap.imageResource(R.drawable.splash_videogame),
                    contentDescription = "VideoGame",
                    // Portrait artwork is supplied by drawable-port-nodpi; center crop
                    // fills mobile and TV viewports without stretching the pixel art.
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.None,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        } else {
        // Theme-specific generated artwork backdrop (clipped cleanly)
        GeneratedThemeBackdrop(
            theme = activeTheme,
            modifier = Modifier.fillMaxSize(),
        )

        // Cinematic themed scrim
        val hubScrimBrush =
            remember(visuals) {
                Brush.verticalGradient(
                    colors = listOf(visuals.scrimTop, Color(0x88090C12), visuals.scrimBottom),
                )
            }
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(hubScrimBrush),
        )

        BoxWithConstraints(
            modifier =
                Modifier
                    .fillMaxSize()
                    .displayCutoutPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = if (isTvMode) 24.dp else 18.dp, vertical = if (isTvMode) 18.dp else 16.dp),
        ) {
            val isLandscape = maxWidth >= maxHeight
            SideEffect { cardsAreVertical = !isLandscape }

            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                // CLEAN CONSOLE-OS TOP BAR: Brand on left, single Configurações button on right
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    HubDashboardHeader(
                        visuals = visuals,
                        title = "Sua central de jogos",
                        subtitle = "$totalGames jogos • $totalSystems sistemas • ${visuals.displayName}",
                        activeModule = null,
                        modifier = Modifier.weight(1f),
                    )

                    // Top-right actions: Configurações (Temas & Pastas inside) + Sair
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val cfgShape = RoundedCornerShape(10.dp)
                        val isCfgFocused =
                            overlayState == HubOverlayState.NONE && focusedRow == 0 && topBarFocusIndex == 0
                        Row(
                            modifier =
                                Modifier
                                    .graphicsLayer {
                                        val s = if (isCfgFocused) 1.06f else 1f
                                        scaleX = s
                                        scaleY = s
                                    }
                                    .clip(cfgShape)
                                    .background(
                                        if (isCfgFocused) visuals.accent.copy(alpha = 0.28f) else Color(0xCC101520),
                                    )
                                    .border(
                                        width = if (isCfgFocused) 2.4.dp else 1.2.dp,
                                        color = if (isCfgFocused) Color.White else visuals.accent.copy(alpha = 0.55f),
                                        shape = cfgShape,
                                    )
                                    .clickable {
                                        focusedRow = 0
                                        topBarFocusIndex = 0
                                        settingsMenuIndex = 0
                                        overlayState = HubOverlayState.SETTINGS_MENU
                                    }
                                    .padding(horizontal = 13.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(contentAlignment = Alignment.TopEnd) {
                                Icon(
                                    imageVector = Icons.Default.Settings,
                                    contentDescription = "Configurações",
                                    tint = if (isCfgFocused) Color.White else visuals.accent,
                                    modifier = Modifier.size(17.dp),
                                )
                                if (availableRelease?.canDownload == true) {
                                    Box(
                                        modifier =
                                            Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(visuals.accent)
                                                .border(1.dp, Color(0xFF101520), CircleShape),
                                    )
                                }
                            }
                            if (isLandscape) {
                                Text(
                                    text = "Configurações",
                                    color = Color.White,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                            }
                        }

                        if (onRequestExit != null) {
                            val isExitFocused =
                                overlayState == HubOverlayState.NONE && focusedRow == 0 && topBarFocusIndex == 1
                            Row(
                                modifier =
                                    Modifier
                                        .graphicsLayer {
                                            val s = if (isExitFocused) 1.06f else 1f
                                            scaleX = s
                                            scaleY = s
                                        }
                                        .clip(cfgShape)
                                        .background(
                                            if (isExitFocused) Color(0xE65C1920) else Color(0xCC241014),
                                        )
                                        .border(
                                            width = if (isExitFocused) 2.4.dp else 1.2.dp,
                                            color = if (isExitFocused) Color.White else Color(0x99FF5252),
                                            shape = cfgShape,
                                        )
                                        .clickable {
                                            focusedRow = 0
                                            topBarFocusIndex = 1
                                            onRequestExit()
                                        }
                                        .padding(horizontal = 13.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                                    contentDescription = "Sair",
                                    tint = if (isExitFocused) Color.White else Color(0xFFFF6B6B),
                                    modifier = Modifier.size(17.dp),
                                )
                                Text(
                                    text = "Sair",
                                    color = Color.White,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                // CENTER: 3 HERO CONSOLE CARDS (JOGAR · LOCADORA · MULTIPLAYER)
                if (isLandscape) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(vertical = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        cards.forEachIndexed { idx, spec ->
                            HubSystemCard(
                                spec = spec,
                                visuals = visuals,
                                isSelected = overlayState == HubOverlayState.NONE && focusedRow == 1 && idx == selectedCardIndex,
                                onClick = {
                                    focusedRow = 1
                                    selectedCardIndex = idx
                                    openModule(spec.module)
                                },
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .fillMaxHeight(0.84f),
                            )
                        }
                    }
                } else {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
                    ) {
                        cards.forEachIndexed { idx, spec ->
                            HubSystemCard(
                                spec = spec,
                                visuals = visuals,
                                isSelected = overlayState == HubOverlayState.NONE && focusedRow == 1 && idx == selectedCardIndex,
                                onClick = {
                                    focusedRow = 1
                                    selectedCardIndex = idx
                                    openModule(spec.module)
                                },
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .weight(1f),
                            )
                        }
                    }
                }

                // BOTTOM CONSOLE BAR
                if (isTvMode || isLandscape) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        GamepadHintBar(
                            hints =
                                listOf(
                                    GamepadGlyph.DPAD_LR to "Navegar",
                                    GamepadGlyph.A to "Entrar",
                                    GamepadGlyph.SELECT to "Sincronizar",
                                    GamepadGlyph.START to "Configurações",
                                ),
                            containerColor = visuals.cardSurface,
                            borderColor = visuals.cardBorder,
                        )
                    }
                }
            }
        }

        // FLOATING NOTIFICATION OVERLAY FOR LIBRARY SYNC & SYSTEM UPDATES (Zero layout shift!)
        val activeFloatingProgress = isSyncingLibrary || localSyncTriggered || isUpdatingApp
        val floatingMessage =
            updateProgressText
                ?: syncCompletedNotice
                ?: "Sincronizando biblioteca (Jogar, Locadora e Multiplayer)..."
        if (activeFloatingProgress || syncCompletedNotice != null) {
            val toastShape = RoundedCornerShape(14.dp)
            Column(
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .displayCutoutPadding()
                        .padding(top = 14.dp, start = 20.dp, end = 20.dp)
                        .fillMaxWidth(if (isTvMode) 0.56f else 0.90f)
                        .clip(toastShape)
                        .background(Color(0xEB0D1320))
                        .border(1.4.dp, visuals.accent.copy(alpha = 0.85f), toastShape)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (activeFloatingProgress) {
                        CircularProgressIndicator(
                            color = visuals.accent,
                            strokeWidth = 2.2.dp,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Text(
                        text = floatingMessage,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (activeFloatingProgress) {
                    if (isUpdatingApp && updateProgressPct > 0) {
                        LinearProgressIndicator(
                            progress = { updateProgressPct / 100f },
                            color = visuals.accent,
                            trackColor = Color.White.copy(alpha = 0.16f),
                            modifier = Modifier.fillMaxWidth().height(3.5.dp).clip(RoundedCornerShape(4.dp)),
                        )
                    } else {
                        LinearProgressIndicator(
                            color = visuals.accent,
                            trackColor = Color.White.copy(alpha = 0.16f),
                            modifier = Modifier.fillMaxWidth().height(3.5.dp).clip(RoundedCornerShape(4.dp)),
                        )
                    }
                }
            }
        }

        // HUB SETTINGS OVERLAY (Temas, Pastas Globais, Sincronização, Emulador, Atualização)
        if (overlayState == HubOverlayState.SETTINGS_MENU) {
            HubSettingsMenuOverlay(
                visuals = visuals,
                folderDisplayPath = folderDisplayPath,
                availableRelease = availableRelease,
                focusedIndex = settingsMenuIndex,
                onSelectOption = { idx ->
                    settingsMenuIndex = idx
                    executeSettingsMenuAction(idx)
                },
                onDismiss = { overlayState = HubOverlayState.NONE },
            )
        }

        // LIVE 9-THEME PICKER OVERLAY
        if (overlayState == HubOverlayState.THEME_PICKER) {
            HubThemePickerOverlay(
                activeTheme = activeTheme,
                focusedIndex = themePickerIndex,
                onColumnsChanged = { themePickerColumns = it },
                onSelect = { theme ->
                    onSelectTheme(theme)
                    overlayState = HubOverlayState.SETTINGS_MENU
                },
                onDismiss = { overlayState = HubOverlayState.SETTINGS_MENU },
            )
        }

        // UPDATE AVAILABLE YES/NO PROMPT OVERLAY
        if (overlayState == HubOverlayState.UPDATE_PROMPT) {
            val promptRelease = updatePromptRelease ?: availableRelease
            if (promptRelease != null && promptRelease.canDownload) {
                HubUpdatePromptOverlay(
                    visuals = visuals,
                    release = promptRelease,
                    installedVersion = GitHubReleaseUpdater.currentInstalledVersion(),
                    focusedButtonIndex = updatePromptButtonIndex,
                    isTvMode = isTvMode,
                    onConfirmUpdate = {
                        updatePromptButtonIndex = 0
                        FrontendSoundEngine.playConfirm(context, activeTheme)
                        confirmUpdatePrompt()
                    },
                    onDeclineUpdate = {
                        updatePromptButtonIndex = 1
                        FrontendSoundEngine.playConfirm(context, activeTheme)
                        dismissUpdatePrompt()
                    },
                )
            }
        }
        }
    }
}

@Composable
private fun HubSystemCard(
    spec: HubCardSpec,
    visuals: HubThemeVisuals,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val borderColor = if (isSelected) visuals.accent else Color.White.copy(alpha = 0.14f)
    val shape = remember { RoundedCornerShape(12.dp) }
    val bgBrush =
        remember(visuals, isSelected) {
            Brush.verticalGradient(
                colors =
                    if (isSelected) {
                        listOf(
                            visuals.accent.copy(alpha = 0.26f),
                            visuals.cardSurface,
                            Color(0xEE0B0E14),
                        )
                    } else {
                        listOf(visuals.cardSurface.copy(alpha = 0.78f), Color(0xDD0B0E14))
                    },
            )
        }
    val overlayScrim =
        remember {
            Brush.verticalGradient(
                0f to Color(0x22090D16),
                0.45f to Color.Transparent,
                0.68f to Color(0xDF0B101B),
                1f to Color(0xFF0B101B),
            )
        }

    Box(
        modifier =
            modifier
                .clip(shape)
                .background(bgBrush)
                .border(width = if (isSelected) 2.5.dp else 1.dp, color = borderColor, shape = shape)
                .clickable(onClick = onClick),
    ) {
        val artwork = when (spec.module) {
            HubModule.PLAY -> R.drawable.dashboard_module_play
            HubModule.LOCADORA -> R.drawable.dashboard_module_locadora
            HubModule.MULTIPLAYER -> R.drawable.dashboard_module_multiplayer
        }
        Image(
            bitmap = ImageBitmap.imageResource(artwork),
            contentDescription = null,
            contentScale = ContentScale.FillWidth,
            filterQuality = FilterQuality.None,
            alignment = Alignment.TopCenter,
            modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter),
        )
        Box(
            Modifier.matchParentSize().background(overlayScrim),
        )
        Column(
            modifier = Modifier.fillMaxSize().padding(18.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (isSelected) visuals.accent else visuals.accent.copy(alpha = 0.18f),
                            ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = spec.icon,
                        contentDescription = spec.title,
                        tint = if (isSelected) Color(0xFF0A0D12) else visuals.accent,
                        modifier = Modifier.size(22.dp),
                    )
                }

                Surface(
                    color = Color.White.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, borderColor.copy(alpha = 0.45f)),
                ) {
                    Text(
                        text = spec.badge,
                        color = if (isSelected) visuals.accent else Color(0xFFC5D0E0),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = spec.title,
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.2.sp,
                    maxLines = 1,
                )
                Text(
                    text = spec.subtitle,
                    color = Color(0xFFCBD5E1),
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isSelected) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        GamepadButtonIcon(glyph = GamepadGlyph.A, size = 18.dp)
                        Text(
                            text = "ENTRAR",
                            color = visuals.accent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 1.sp,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HubSettingsMenuOverlay(
    visuals: HubThemeVisuals,
    folderDisplayPath: String,
    availableRelease: GitHubReleaseInfo?,
    focusedIndex: Int,
    onSelectOption: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val updateSubtitle =
        when {
            availableRelease?.canDownload == true ->
                "Nova versão ${availableRelease.tagName} disponível! Pressione A para baixar e atualizar"
            availableRelease?.hasMissingApk == true ->
                "Versão ${availableRelease.tagName} publicada • APK ainda não disponível"
            availableRelease?.hasIncompatibleAssets == true ->
                "Versão ${availableRelease.tagName} publicada • sem APK compatível com este dispositivo"
            else ->
                "Versão instalada v${GitHubReleaseUpdater.currentInstalledVersion()} • Verificar no GitHub"
        }
    val items =
        listOf(
            Triple(Icons.Default.Palette, "Temas do Sistema", "Tema ativo: ${visuals.displayName} (aplica nos 3 sistemas)"),
            Triple(Icons.Default.FolderOpen, "Pastas Globais de Jogos", "Pasta atual: $folderDisplayPath"),
            Triple(Icons.Default.Refresh, "Sincronizar Biblioteca", "Reescaneia jogos para Jogar, Locadora e Multiplayer"),
            Triple(Icons.Default.Tune, "Emulação, Núcleos e Controles", "Perfis de desempenho, molduras, cores Libretro e gamepad"),
            Triple(Icons.Default.CloudDownload, "Atualização do Sistema", updateSubtitle),
        )

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color(0xD905070C))
                .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth(0.74f)
                    .padding(vertical = 12.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xF5111622))
                    .border(1.5.dp, visuals.accent.copy(alpha = 0.65f), RoundedCornerShape(20.dp))
                    .clickable(enabled = false, onClick = {})
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "CONFIGURAÇÕES",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.2.sp,
                )
                Text(
                    text = "FECHAR",
                    color = visuals.accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }

            items.forEachIndexed { idx, (icon, title, subtitle) ->
                val isFocused = idx == focusedIndex
                val bringIntoView = remember { BringIntoViewRequester() }
                LaunchedEffect(isFocused) {
                    if (isFocused) bringIntoView.bringIntoView()
                }
                val shape = RoundedCornerShape(14.dp)
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .bringIntoViewRequester(bringIntoView)
                            .clip(shape)
                            .background(if (isFocused) visuals.accent.copy(alpha = 0.22f) else Color(0xFF1A2232))
                            .border(
                                width = if (isFocused) 2.dp else 1.dp,
                                color = if (isFocused) visuals.accent else Color.White.copy(alpha = 0.12f),
                                shape = shape,
                            )
                            .clickable { onSelectOption(idx) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = if (isFocused) visuals.accent else Color(0xFFCBD5E1),
                        modifier = Modifier.size(24.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            color = Color.White,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        Text(
                            text = subtitle,
                            color = Color(0xFF94A3B8),
                            fontSize = 11.5.sp,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = if (isFocused) visuals.accent else Color(0xFF64748B),
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun HubThemePickerOverlay(
    activeTheme: FrontendTheme,
    focusedIndex: Int,
    onColumnsChanged: (Int) -> Unit,
    onSelect: (FrontendTheme) -> Unit,
    onDismiss: () -> Unit,
) {
    val themes = FrontendTheme.entries
    val gridState = rememberLazyGridState()
    val currentVisuals = HubConfigManager.visualsFor(activeTheme)

    BoxWithConstraints(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color(0xD905070C))
                .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        val columns = if (maxWidth < 520.dp) 1 else 3
        val gridMaxHeight = maxHeight * 0.58f
        SideEffect { onColumnsChanged(columns) }
        LaunchedEffect(focusedIndex, columns) {
            val index = focusedIndex.coerceIn(0, themes.lastIndex)
            val layout = gridState.layoutInfo
            val visibleItem = layout.visibleItemsInfo.firstOrNull { it.index == index }
            if (visibleItem == null || visibleItem.offset.y < layout.viewportStartOffset ||
                visibleItem.offset.y + visibleItem.size.height > layout.viewportEndOffset
            ) {
                gridState.animateScrollToItem(index)
            }
        }
        Column(
            modifier =
                Modifier
                    .fillMaxWidth(0.86f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xF5111622))
                    .border(1.5.dp, currentVisuals.accent.copy(alpha = 0.65f), RoundedCornerShape(20.dp))
                    .clickable(enabled = false, onClick = {})
                    .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "TEMA DO SISTEMA (3-EM-1)",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.sp,
                    )
                    Text(
                        text = "Aplica automaticamente na Tela Inicial, Jogar, Locadora e Multiplayer",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.5.sp,
                    )
                }
                Text(
                    text = "VOLTAR",
                    color = currentVisuals.accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = gridState,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = gridMaxHeight),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(2.dp),
            ) {
                itemsIndexed(themes, key = { _, theme -> theme.key }) { idx, theme ->
                    val tv = HubConfigManager.visualsFor(theme)
                    val isFocused = idx == focusedIndex
                    val isCurrent = theme == activeTheme
                    val tileShape = RoundedCornerShape(12.dp)
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(tileShape)
                                .background(
                                    if (isFocused) tv.accent.copy(alpha = 0.22f)
                                    else Color(0xFF1A2232),
                                )
                                .border(
                                    width = if (isFocused) 2.dp else 1.dp,
                                    color =
                                        when {
                                            isFocused -> tv.accent
                                            isCurrent -> Color.White.copy(alpha = 0.55f)
                                            else -> Color.White.copy(alpha = 0.12f)
                                        },
                                    shape = tileShape,
                                )
                                .clickable { onSelect(theme) }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(tv.accent)
                                    .border(2.dp, tv.secondaryAccent, CircleShape),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = tv.displayName,
                                color = Color.White,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (isCurrent) "Ativo" else tv.subtitle,
                                color = if (isCurrent) tv.accent else Color(0xFF94A3B8),
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HubUpdatePromptOverlay(
    visuals: HubThemeVisuals,
    release: GitHubReleaseInfo,
    installedVersion: String,
    focusedButtonIndex: Int,
    isTvMode: Boolean,
    onConfirmUpdate: () -> Unit,
    onDeclineUpdate: () -> Unit,
) {
    val dialogShape = RoundedCornerShape(20.dp)
    val buttonShape = RoundedCornerShape(14.dp)
    val sizeLabel = remember(release.assetSizeBytes) { formatUpdateApkSize(release.assetSizeBytes) }
    val versionLine =
        buildString {
            append("Instalada: v$installedVersion  •  Nova: ${release.tagName}")
            if (sizeLabel != null) {
                append("  •  $sizeLabel")
            }
        }

    val backdropInteraction = remember { MutableInteractionSource() }
    val focusedConfirmTextColor =
        if (visuals.accent.luminance() >= 0.42f) Color(0xFF090D14) else Color.White

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color(0xDD05070C))
                .clickable(
                    interactionSource = backdropInteraction,
                    indication = null,
                    onClick = {},
                ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth(if (isTvMode) 0.62f else 0.90f)
                    .widthIn(max = 560.dp)
                    .padding(vertical = 16.dp)
                    .clip(dialogShape)
                    .background(Color(0xF7111622))
                    .border(1.6.dp, visuals.accent.copy(alpha = 0.78f), dialogShape)
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(visuals.accent.copy(alpha = 0.22f))
                            .border(1.dp, visuals.accent.copy(alpha = 0.6f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.CloudDownload,
                        contentDescription = null,
                        tint = visuals.accent,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "ATUALIZAÇÃO DO VIDEOGAME",
                        color = visuals.accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.2.sp,
                    )
                    Text(
                        text = "Nova atualização disponível",
                        color = Color.White,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Surface(
                color = Color(0xFF1A2232),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, visuals.accent.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = versionLine,
                    color = Color(0xFFE2E8F0),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }

            Text(
                text = "Há uma nova atualização disponível para o VideoGame. Deseja atualizar agora?",
                color = Color(0xFFF1F5F9),
                fontSize = 14.5.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
            )

            if (release.notes.isNotBlank()) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF0C111C))
                            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Novidades da versão",
                        color = visuals.accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = release.notes,
                        color = Color(0xFFCBD5E1),
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val yesFocused = focusedButtonIndex == 0
                Row(
                    modifier =
                        Modifier
                            .weight(1f)
                            .graphicsLayer {
                                val s = if (yesFocused) 1.03f else 1f
                                scaleX = s
                                scaleY = s
                            }
                            .clip(buttonShape)
                            .background(
                                if (yesFocused) visuals.accent else visuals.accent.copy(alpha = 0.24f),
                            )
                            .border(
                                width = if (yesFocused) 2.2.dp else 1.2.dp,
                                color = if (yesFocused) Color.White else visuals.accent.copy(alpha = 0.7f),
                                shape = buttonShape,
                            )
                            .clickable(onClick = onConfirmUpdate)
                            .padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = "Sim, atualizar",
                        color = if (yesFocused) focusedConfirmTextColor else Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                    )
                }

                val noFocused = focusedButtonIndex == 1
                Row(
                    modifier =
                        Modifier
                            .weight(1f)
                            .graphicsLayer {
                                val s = if (noFocused) 1.03f else 1f
                                scaleX = s
                                scaleY = s
                            }
                            .clip(buttonShape)
                            .background(
                                if (noFocused) Color(0xFF283449) else Color(0xFF1A2232),
                            )
                            .border(
                                width = if (noFocused) 2.2.dp else 1.2.dp,
                                color = if (noFocused) Color.White else Color.White.copy(alpha = 0.18f),
                                shape = buttonShape,
                            )
                            .clickable(onClick = onDeclineUpdate)
                            .padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = "Não",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                    )
                }
            }

            if (isTvMode) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    GamepadHintBar(
                        hints =
                            listOf(
                                GamepadGlyph.DPAD_LR to "Escolher",
                                GamepadGlyph.A to "Confirmar",
                                GamepadGlyph.B to "Não",
                            ),
                        containerColor = Color(0xFF161E2E),
                        borderColor = visuals.cardBorder,
                    )
                }
            }
        }
    }
}
