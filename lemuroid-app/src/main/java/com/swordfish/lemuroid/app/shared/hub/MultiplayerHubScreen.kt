package com.swordfish.lemuroid.app.shared.hub

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.GamepadHintBar
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.GeneratedThemeBackdrop
import com.swordfish.lemuroid.app.shared.ui.FrontendSoundEngine
import com.swordfish.lemuroid.lib.library.db.entity.Game
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private enum class MultiplayerTab(val label: String, val icon: ImageVector) {
    ROOMS("Salas", Icons.Default.Groups),
    CREATE("Criar Sala", Icons.Default.AddCircle),
    SERVER_SETTINGS("Servidores", Icons.Default.Dns),
}

private enum class RoomQuickFilter(val label: String) {
    ALL("Todas"),
    READY("ROM local"),
    NO_PASSWORD("Sem Senha"),
}

private data class BadgeSpec(
    val text: String,
    val bgColor: Color,
    val textColor: Color,
)

private val NO_SAVESTATE_SYSTEMS = setOf("mame2003plus", "dos", "n3ds")

private fun isNoSavestateSystem(systemId: String): Boolean =
    systemId.lowercase(Locale.ROOT) in NO_SAVESTATE_SYSTEMS

private fun MultiplayerServerPreset.isKailleraPreset(): Boolean =
    when (this) {
        MultiplayerServerPreset.KAILLERA_SOUTH_AMERICA,
        MultiplayerServerPreset.KAILLERA_PUBLIC,
        MultiplayerServerPreset.KAILLERA_EUROPE,
        MultiplayerServerPreset.KAILLERA_ASIA,
        MultiplayerServerPreset.KAILLERA_ALL,
        -> true
        else -> false
    }

private fun MultiplayerServerPreset.isPpssppPreset(): Boolean =
    when (this) {
        MultiplayerServerPreset.PPSSPP_EAHUB,
        MultiplayerServerPreset.PPSSPP_MGN,
        MultiplayerServerPreset.PPSSPP_BRASIL,
        MultiplayerServerPreset.PPSSPP_SPRAWL_BRASIL,
        MultiplayerServerPreset.PPSSPP_NT_ARENA_BRASIL,
        MultiplayerServerPreset.PPSSPP_SOCOM,
        MultiplayerServerPreset.PPSSPP_PSI_HATE,
        MultiplayerServerPreset.PPSSPP_ARENA_ANYWHERE,
        MultiplayerServerPreset.PPSSPP_GAMES_NEXUS,
        -> true
        else -> false
    }

private fun Modifier.nonFocusable(): Modifier = focusProperties { canFocus = false }

private fun formatPingBadge(
    pingMs: Int?,
    isMeasuring: Boolean,
): Pair<String, Color> =
    when {
        pingMs != null && pingMs < 60 -> "$pingMs ms" to Color(0xFF34D399)
        pingMs != null && pingMs <= 140 -> "$pingMs ms" to Color(0xFFFBBF24)
        pingMs != null -> "$pingMs ms" to Color(0xFFF87171)
        isMeasuring -> "..." to Color(0xFF94A3B8)
        else -> "--" to Color(0xFF94A3B8)
    }

@Composable
fun MultiplayerHubScreen(
    activeTheme: FrontendTheme,
    localGames: List<Game>,
    onLaunchGame: (Game, String?) -> Unit,
    onBackToHub: () -> Unit,
    isTvMode: Boolean = true,
    modifier: Modifier = Modifier,
) {
    CompositionLocalProvider(LocalMultiplayerConsole provides isTvMode) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val visuals = remember(activeTheme) { HubConfigManager.visualsFor(activeTheme) }
    val processAbis = remember {
        (if (android.os.Process.is64Bit()) android.os.Build.SUPPORTED_64_BIT_ABIS else android.os.Build.SUPPORTED_32_BIT_ABIS).toSet()
    }

    var activeTab by rememberSaveable { mutableStateOf(MultiplayerTab.ROOMS) }
    var activeServer by remember { mutableStateOf(HubConfigManager.getSelectedMultiplayerServer(context)) }
    var playerDisplayName by remember {
        mutableStateOf(HubConfigManager.getPlayerDisplayName(context, isTvMode))
    }
    var directHost by remember { mutableStateOf(HubConfigManager.getCustomDirectHost(context)) }
    var directPort by remember { mutableIntStateOf(HubConfigManager.getCustomDirectPort(context)) }

    var rooms by remember { mutableStateOf<List<MultiplayerRoom>>(emptyList()) }
    var roomsServer by remember { mutableStateOf<MultiplayerServerPreset?>(null) }
    var matchingRoomIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var recentlyDownloadedRoomIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var downloadSyncRevision by remember { mutableIntStateOf(0) }
    LaunchedEffect(localGames, rooms, downloadSyncRevision) {
        matchingRoomIds =
            withContext(Dispatchers.Default) {
                MultiplayerRomSyncManager.matchingRoomIds(localGames, rooms)
            }
    }
    var isLoadingRooms by remember { mutableStateOf(true) }
    var roomError by remember { mutableStateOf<String?>(null) }
    var selectedRowIndex by rememberSaveable { mutableIntStateOf(0) }

    // Live ping probing state
    var roomPings by remember { mutableStateOf<Map<String, Int?>>(emptyMap()) }
    var isMeasuringRoomPings by remember { mutableStateOf(false) }
    var presetPings by remember { mutableStateOf<Map<String, Int?>>(emptyMap()) }
    var isMeasuringPresetPings by remember { mutableStateOf(false) }
    var sortByLowestPing by rememberSaveable { mutableStateOf(true) }

    // Filters & search
    var roomQuickFilter by rememberSaveable { mutableStateOf(RoomQuickFilter.ALL) }
    var roomConsoleFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var roomSearchQuery by rememberSaveable { mutableStateOf("") }
    var createConsoleFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var createSearchQuery by rememberSaveable { mutableStateOf("") }

    // Room creation options
    var createRoomPassword by remember { mutableStateOf("") }
    var createMaxPlayers by rememberSaveable { mutableIntStateOf(4) }
    var createPpssppBuiltinServer by rememberSaveable { mutableStateOf(false) }

    // Modals & async jobs
    var pendingDownloadRoom by remember { mutableStateOf<MultiplayerRoom?>(null) }
    var pendingCatalogMatch by remember { mutableStateOf<CatalogRomMatch?>(null) }
    var pendingLocalMismatchNotice by remember { mutableStateOf<String?>(null) }
    var pendingLocalMismatchGame by remember { mutableStateOf<Game?>(null) }
    var pendingJoinIntent by remember { mutableStateOf<Any?>(null) }
    var pendingJoinServer by remember { mutableStateOf<MultiplayerServerPreset?>(null) }
    var isSearchingCatalog by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf<RomDownloadProgress?>(null) }
    var recentlyDownloadedRoom by remember { mutableStateOf<MultiplayerRoom?>(null) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var pendingPasswordRoom by remember { mutableStateOf<MultiplayerRoom?>(null) }
    var showDirectIpModal by remember { mutableStateOf(false) }
    var showNicknameModal by remember { mutableStateOf(false) }
    var showCreateOptionsModal by remember { mutableStateOf(false) }
    var showNavigationMenu by remember { mutableStateOf(false) }
    var showSearchModal by remember { mutableStateOf(false) }
    var showDetailsModal by remember { mutableStateOf(false) }
    var activePreGameChatTarget by remember { mutableStateOf<PreGameChatTarget?>(null) }
    var activeKailleraRoomLobby by remember { mutableStateOf<Pair<Game, MultiplayerSessionConfig>?>(null) }

    val availableRoomConsoles =
        remember(rooms) {
            rooms.map { it.consoleId.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotBlank() }
                .distinct()
                .sorted()
        }
    LaunchedEffect(availableRoomConsoles) {
        if (roomConsoleFilter != null && roomConsoleFilter !in availableRoomConsoles) {
            roomConsoleFilter = null
        }
    }

    val effectiveMatchingRoomIds =
        remember(matchingRoomIds, recentlyDownloadedRoomIds) {
            matchingRoomIds + recentlyDownloadedRoomIds
        }

    // Read the current state for async ping completion, rather than a captured list from refresh.
    fun visibleRooms(pings: Map<String, Int?>): List<MultiplayerRoom> {
        val query = roomSearchQuery.trim().lowercase(Locale.ROOT)
        val readyRoomIds = matchingRoomIds + recentlyDownloadedRoomIds
        val base =
            rooms.filter { room ->
                val matchesQuick =
                    when (roomQuickFilter) {
                        RoomQuickFilter.ALL -> true
                        RoomQuickFilter.READY -> room.id in readyRoomIds
                        RoomQuickFilter.NO_PASSWORD -> !room.hasPassword
                    }
                val matchesConsole =
                    roomConsoleFilter == null ||
                        room.consoleId.equals(roomConsoleFilter, ignoreCase = true)
                val matchesQuery =
                    query.isEmpty() ||
                        room.gameName.lowercase(Locale.ROOT).contains(query) ||
                        room.hostName.lowercase(Locale.ROOT).contains(query) ||
                        room.coreName.lowercase(Locale.ROOT).contains(query) ||
                        room.consoleId.lowercase(Locale.ROOT).contains(query)
                matchesQuick && matchesConsole && matchesQuery
            }
        return if (sortByLowestPing) {
            base.sortedBy { pings[it.id] ?: it.pingMs ?: Int.MAX_VALUE }
        } else {
            base
        }
    }

    val filteredRooms =
        remember(rooms, effectiveMatchingRoomIds, roomQuickFilter, roomConsoleFilter, roomSearchQuery, roomPings, sortByLowestPing) {
            visibleRooms(roomPings)
        }

    fun applyMeasuredRoomPings(pings: Map<String, Int?>) {
        if (activeTab == MultiplayerTab.ROOMS && sortByLowestPing) {
            val selectedId = visibleRooms(roomPings).getOrNull(selectedRowIndex)?.id
            val nextIndex = visibleRooms(pings).indexOfFirst { it.id == selectedId }
            if (nextIndex >= 0) selectedRowIndex = nextIndex
        }
        roomPings = pings
    }

    val availableCreateConsoles =
        remember(localGames) {
            localGames.map { it.systemId.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotBlank() }
                .distinct()
                .sorted()
        }
    LaunchedEffect(availableCreateConsoles) {
        if (createConsoleFilter != null && createConsoleFilter !in availableCreateConsoles) {
            createConsoleFilter = null
        }
    }

    val filteredLocalGames =
        remember(localGames, createConsoleFilter, createSearchQuery) {
            val query = createSearchQuery.trim().lowercase(Locale.ROOT)
            localGames.filter { game ->
                val matchesConsole =
                    createConsoleFilter == null ||
                        game.systemId.equals(createConsoleFilter, ignoreCase = true)
                val matchesQuery =
                    query.isEmpty() ||
                        game.title.lowercase(Locale.ROOT).contains(query) ||
                        game.fileName.lowercase(Locale.ROOT).contains(query) ||
                        game.systemId.lowercase(Locale.ROOT).contains(query)
                matchesConsole && matchesQuery
            }
        }

    // Post-download auto-ready detection (verifies compatible core + CRC before declaring ready)
    LaunchedEffect(localGames, recentlyDownloadedRoom, filteredRooms) {
        val targetRoom = recentlyDownloadedRoom ?: return@LaunchedEffect
        val compatible =
            localGames.filter { MultiplayerRomSyncManager.supportsRoomCoreForGame(targetRoom, it, processAbis) }
        val resolution =
            MultiplayerRomSyncManager.resolveVerifiedLocalGameForRoom(
                context = context,
                localGames = compatible,
                room = targetRoom,
            )
        if (resolution.match != null) {
            matchingRoomIds = matchingRoomIds + targetRoom.id
            statusBanner = "ROM pronta na biblioteca! Pressione A para entrar na sala."
            val idx = filteredRooms.indexOfFirst { it.id == targetRoom.id }
            if (idx >= 0 && activeTab == MultiplayerTab.ROOMS) {
                selectedRowIndex = idx
            }
            recentlyDownloadedRoom = null
        } else if (resolution.mismatchedLocalGame != null) {
            matchingRoomIds = matchingRoomIds + targetRoom.id
            statusBanner =
                "ROM baixada («${resolution.mismatchedLocalGame.fileName}»), mas o CRC " +
                    "(${resolution.mismatchedLocalCrcHex}) difere da sala (${resolution.expectedRoomCrcHex})."
            recentlyDownloadedRoom = null
        }
    }

    LaunchedEffect(statusBanner) {
        if (statusBanner != null) {
            val notice = statusBanner.orEmpty()
            val needsAcknowledgement = listOf("falha", "incompat", "não foi", "sem endereço", "cancelado").any { notice.contains(it, ignoreCase = true) }
            if (!needsAcknowledgement) {
                kotlinx.coroutines.delay(8000L)
                statusBanner = null
            }
        }
    }

    val anyModalOpen =
        pendingPasswordRoom != null ||
            pendingDownloadRoom != null ||
            showDirectIpModal ||
            showNicknameModal ||
            showCreateOptionsModal ||
            showNavigationMenu || showSearchModal || showDetailsModal ||
            activePreGameChatTarget != null ||
            activeKailleraRoomLobby != null

    val currentAnyModalOpen by rememberUpdatedState(anyModalOpen)
    val focusRequester = remember { FocusRequester() }
    val selectedListFocusRequester = remember { FocusRequester() }
    val headerFocusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    var rootHasFocus by remember { mutableStateOf(false) }
    var listHasFocus by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val lifecycleOwner = LocalLifecycleOwner.current
    var screenActive by remember { mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    var resumeRevision by remember { mutableIntStateOf(0) }
    var roomsGeneration by remember { mutableIntStateOf(0) }
    var selectionContext by rememberSaveable { mutableStateOf("${activeServer.id}:${activeTab.name}") }
    var roomsJob by remember { mutableStateOf<Job?>(null) }
    var pingJob by remember { mutableStateOf<Job?>(null) }
    var presetPingJob by remember { mutableStateOf<Job?>(null) }
    var catalogJob by remember { mutableStateOf<Job?>(null) }
    var downloadJob by remember { mutableStateOf<Job?>(null) }
    var chatLookupJob by remember { mutableStateOf<Job?>(null) }
    var pendingChatLookup by remember { mutableStateOf<Any?>(null) }
    var listFocusRequest by remember { mutableIntStateOf(0) }
    val actionPress = remember { BackKeyPressTracker() }

    fun cancelChatLookup() {
        if (pendingChatLookup != null && statusBanner == "Consultando chat do servidor Kaillera...") statusBanner = null
        pendingChatLookup = null
        chatLookupJob?.cancel()
        chatLookupJob = null
    }

    LaunchedEffect(anyModalOpen, activeTab, activeServer, selectedRowIndex) {
        cancelChatLookup()
        actionPress.reset()
    }

    LaunchedEffect(anyModalOpen, activeTab, activeServer) {
        if (pendingJoinIntent != null && (anyModalOpen || activeTab != MultiplayerTab.ROOMS || activeServer != pendingJoinServer)) {
            pendingJoinIntent = null
            catalogJob?.cancel()
        }
    }

    LaunchedEffect(anyModalOpen, activeTab, activeServer, listFocusRequest) {
        if (!anyModalOpen && isTvMode) {
            withFrameNanos { }
            if (currentAnyModalOpen) return@LaunchedEffect
            if (runCatching { selectedListFocusRequester.requestFocus() }.isFailure) {
                runCatching { focusRequester.requestFocus() }
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_START) {
                    if (!screenActive) { screenActive = true; resumeRevision++ }
                } else if (event == Lifecycle.Event.ON_STOP) {
                    screenActive = false
                    roomsGeneration++
                    pendingJoinIntent = null
                    val wasDownloading = downloadJob?.isActive == true
                    roomsJob?.cancel()
                    pingJob?.cancel()
                    presetPingJob?.cancel()
                    catalogJob?.cancel()
                    downloadJob?.cancel()
                    cancelChatLookup()
                    actionPress.reset()
                    isLoadingRooms = false
                    isMeasuringRoomPings = false
                    isMeasuringPresetPings = false
                    isSearchingCatalog = false
                    downloadProgress = null
                    pendingDownloadRoom = null
                    pendingCatalogMatch = null
                    if (wasDownloading) {
                        statusBanner = "Download da ROM cancelado ao sair da tela."
                    }
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            roomsJob?.cancel()
            pingJob?.cancel()
            presetPingJob?.cancel()
            catalogJob?.cancel()
            downloadJob?.cancel()
            cancelChatLookup()
        }
    }

    fun refreshPresetPings() {
        presetPingJob?.cancel()
        isMeasuringPresetPings = true
        presetPingJob =
            scope.launch {
                val measured = MultiplayerRomSyncManager.measurePresetPings(MultiplayerServerPreset.entries)
                presetPings = measured
                isMeasuringPresetPings = false
            }
    }

    fun refreshRooms() {
        val restoreListFocusAfterRefresh = rootHasFocus || listHasFocus
        val previousIndex = selectedRowIndex
        val previousId = if (roomsServer == activeServer) filteredRooms.getOrNull(previousIndex)?.id else null
        val generation = ++roomsGeneration
        roomsJob?.cancel()
        pingJob?.cancel()
        val requestedServer = activeServer
        if (roomsServer != requestedServer) {
            rooms = emptyList()
            roomPings = emptyMap()
        }
        roomsServer = requestedServer
        isMeasuringRoomPings = false
        roomsJob =
            scope.launch {
                isLoadingRooms = true
                roomError = null
                val res = MultiplayerRomSyncManager.fetchRooms(requestedServer, context)
                coroutineContext.ensureActive()
                if (!screenActive || generation != roomsGeneration || activeServer != requestedServer || activeTab != MultiplayerTab.ROOMS) return@launch
                res.onSuccess { list ->
                    val distinctRooms = list.distinctBy { it.id }
                    rooms = distinctRooms
                    selectedRowIndex = MultiplayerUiPolicy.restoredSelection(visibleRooms(roomPings).map { it.id }, previousId, previousIndex)
                    if (isTvMode && restoreListFocusAfterRefresh && !currentAnyModalOpen &&
                        activeTab == MultiplayerTab.ROOMS && (rootHasFocus || listHasFocus)
                    ) listFocusRequest++
                    val preSeeded =
                        distinctRooms.mapNotNull { r -> r.pingMs?.let { r.id to it } }.toMap()
                    roomPings = preSeeded
                    if (distinctRooms.isNotEmpty()) {
                        isMeasuringRoomPings = true
                        pingJob =
                            scope.launch {
                                val measured = MultiplayerRomSyncManager.measureRoomPings(distinctRooms)
                                if (screenActive && generation == roomsGeneration && activeServer == requestedServer) {
                                    applyMeasuredRoomPings(preSeeded + measured)
                                    isMeasuringRoomPings = false
                                }
                            }
                    }
                }.onFailure { err ->
                    roomError = err.message ?: "Não foi possível carregar as salas."
                    rooms = emptyList()
                    roomPings = emptyMap()
                }
                isLoadingRooms = false
            }
    }

    LaunchedEffect(activeServer, activeTab, screenActive, resumeRevision) {
        if (!screenActive) return@LaunchedEffect
        if (activeTab == MultiplayerTab.ROOMS) {
            presetPingJob?.cancel()
            isMeasuringPresetPings = false
            refreshRooms()
        } else if (activeTab == MultiplayerTab.SERVER_SETTINGS) {
            roomsJob?.cancel()
            pingJob?.cancel()
            isLoadingRooms = false
            isMeasuringRoomPings = false
            refreshPresetPings()
        } else {
            roomsJob?.cancel()
            pingJob?.cancel()
            presetPingJob?.cancel()
            isLoadingRooms = false
            isMeasuringRoomPings = false
            isMeasuringPresetPings = false
        }
        val nextContext = "${activeServer.id}:${activeTab.name}"
        if (selectionContext != nextContext) {
            selectionContext = nextContext
            selectedRowIndex = 0
            listState.scrollToItem(0)
        }
    }

    val currentItemCount =
        when (activeTab) {
            MultiplayerTab.ROOMS -> filteredRooms.size
            MultiplayerTab.CREATE -> filteredLocalGames.size
            MultiplayerTab.SERVER_SETTINGS -> MultiplayerServerPreset.entries.size
        }

    LaunchedEffect(currentItemCount) {
        if (currentItemCount == 0) {
            selectedRowIndex = 0
        } else if (selectedRowIndex >= currentItemCount) {
            selectedRowIndex = currentItemCount - 1
        }
    }

    LaunchedEffect(selectedRowIndex, activeTab, currentItemCount) {
        if (currentItemCount <= 0) return@LaunchedEffect
        val target = selectedRowIndex.coerceIn(0, currentItemCount - 1)
        val layoutInfo = listState.layoutInfo
        val visible = layoutInfo.visibleItemsInfo
        if (visible.isEmpty()) {
            listState.scrollToItem(target)
            return@LaunchedEffect
        }
        val viewportStart = layoutInfo.viewportStartOffset
        val viewportEnd = layoutInfo.viewportEndOffset
        val targetItem = visible.firstOrNull { it.index == target }
        val fullyVisible =
            targetItem != null &&
                targetItem.offset >= viewportStart &&
                targetItem.offset + targetItem.size <= viewportEnd
        if (!fullyVisible) {
            val firstVisibleIdx = visible.first().index
            if (target < firstVisibleIdx) {
                listState.scrollToItem(target)
            } else {
                val visibleCount = (visible.size - 1).coerceAtLeast(1)
                listState.scrollToItem((target - visibleCount + 1).coerceAtLeast(0))
            }
        }
    }

    fun handleSelectRoom(
        room: MultiplayerRoom,
        providedPassword: String? = null,
    ) {
        if (pendingJoinIntent != null) { pendingJoinIntent = null; catalogJob?.cancel() }
        if (room.protocol == MultiplayerProtocol.RETROARCH && MultiplayerRomSyncManager.connectionTargetForRoom(room) == null) {
            statusBanner = "Sala sem endereço de conexão válido. Atualize a lista ou peça ao anfitrião para revisar a rede/relay."
            return
        }
        if (room.hasPassword && providedPassword == null) {
            pendingPasswordRoom = room
            return
        }
        if (activeServer == MultiplayerServerPreset.DIRECT_IP && room.id.startsWith("direct_")) {
            activeTab = MultiplayerTab.CREATE
            statusBanner = "Escolha o jogo local para conectar direto em ${room.ip}:${room.port}."
            return
        }
        if (room.protocol == MultiplayerProtocol.PPSSPP_ADHOC && room.id.startsWith("psp_relay_")) {
            PpssppAdhocDirectoryClient.configurePpssppAdhocServer(context, room.ip)
            activeTab = MultiplayerTab.CREATE
            statusBanner = "Servidor PSP Ad-Hoc configurado (${room.ip}). Escolha um jogo de PSP em Criar!"
            return
        }
        if (!MultiplayerRomSyncManager.hasSupportedRoomCore(room)) {
            statusBanner = "Núcleo incompatível: ${room.coreName} não está disponível neste aplicativo."
            return
        }
        if (!MultiplayerRomSyncManager.hasSupportedRoomCore(room, processAbis)) {
            statusBanner = "Núcleo incompatível com a arquitetura deste aplicativo: ${room.coreName}."
            return
        }
        fun launchMatchedLocalGame(localMatch: Game) {
            val sessionConfig =
                MultiplayerSessionConfig(
                    isHost = false,
                    protocol = room.protocol,
                    kailleraGameId = room.kailleraGameId,
                    hostIp = room.ip,
                    port = room.port,
                    mitmIp = room.mitmIp,
                    mitmPort = room.mitmPort,
                    mitmSession = room.mitmSession,
                    hostMethod = room.hostMethod,
                    hostFrontend = room.frontend,
                    mitmHandle = activeServer.mitmHandle,
                    relayHost = activeServer.relayHost,
                    relayPort = activeServer.relayPort,
                    hostDisplayName = playerDisplayName,
                    gameTitle = room.gameName,
                    romFileName = room.romVersionName,
                    gameCrcHex = "",
                    consoleId = room.consoleId,
                    coreName = room.coreName,
                    coreVersion = "",
                    roomPassword = providedPassword.orEmpty(),
                )
            if (room.protocol == MultiplayerProtocol.KAILLERA) {
                activeKailleraRoomLobby = localMatch to sessionConfig
                return
            }
            val token =
                com.swordfish.lemuroid.app.shared.game.GameLauncher.stageMultiplayerSession(
                    gameId = localMatch.id,
                    config = sessionConfig,
                )
            statusBanner = "Conectando à sala de ${room.hostName}..."
            onLaunchGame(localMatch, token)
        }

        fun openCatalogLookupForRoom(
            localMismatchNotice: String? = null,
            localMismatchGame: Game? = null,
            localMismatchCrcHex: String = "",
        ) {
            pendingDownloadRoom = room
            pendingCatalogMatch = null
            pendingLocalMismatchNotice = localMismatchNotice
            pendingLocalMismatchGame = localMismatchGame
            isSearchingCatalog = true
            catalogJob?.cancel()
            val excludedNames =
                if (localMismatchGame != null) {
                    buildSet {
                        add(localMismatchGame.fileName)
                        val decodedUriName =
                            runCatching {
                                android.net.Uri.parse(localMismatchGame.fileUri).lastPathSegment
                                    ?.substringAfterLast('/')
                                    .orEmpty()
                            }.getOrDefault("")
                        if (decodedUriName.isNotBlank()) add(decodedUriName)
                    }
                } else {
                    emptySet()
                }
            catalogJob =
                scope.launch {
                    val match =
                        MultiplayerRomSyncManager.findCatalogMatch(
                            context = context,
                            room = room,
                            alreadyPresentMismatchedFilenames = excludedNames,
                            alreadyPresentMismatchCrcHex = localMismatchCrcHex,
                        )
                    if (pendingDownloadRoom?.id == room.id) {
                        pendingCatalogMatch = match
                        isSearchingCatalog = false
                    }
                }
        }

        val compatibleGames = localGames.filter { MultiplayerRomSyncManager.supportsRoomCoreForGame(room, it, processAbis) }
        val localMatch = MultiplayerRomSyncManager.findMatchingLocalGame(compatibleGames, room)
        if (localMatch == null && MultiplayerRomSyncManager.findMatchingLocalGame(localGames, room) != null) {
            statusBanner = "Núcleo incompatível: ${room.coreName} não está disponível para o sistema da ROM local."
            return
        }
        if (localMatch != null) {
            val hasValidRoomCrc = MultiplayerRomSyncManager.normalizeValidCrc(room.gameCrc) != null
            if (!hasValidRoomCrc || room.protocol != MultiplayerProtocol.RETROARCH) {
                launchMatchedLocalGame(localMatch)
                return
            }
            statusBanner = "Verificando versão exata (CRC) da ROM local..."
            catalogJob?.cancel()
            val intent = Any()
            pendingJoinServer = activeServer
            pendingJoinIntent = intent
            val requestedServer = activeServer
            val requestedTab = activeTab
            val requestedSelection = selectedRowIndex
            val requestedSearch = roomSearchQuery
            val requestedQuickFilter = roomQuickFilter
            val requestedConsoleFilter = roomConsoleFilter
            val requestedSort = sortByLowestPing
            catalogJob =
                scope.launch {
                    val resolution =
                        MultiplayerRomSyncManager.resolveVerifiedLocalGameForRoom(
                            context = context,
                            localGames = compatibleGames,
                            room = room,
                        )
                    // Reading a large ROM must not commit an abandoned selection or launch beneath a modal.
                    val modalNow = pendingPasswordRoom != null || pendingDownloadRoom != null || showDirectIpModal ||
                        showNicknameModal || showCreateOptionsModal || showNavigationMenu || showSearchModal || showDetailsModal ||
                        activePreGameChatTarget != null || activeKailleraRoomLobby != null
                    if (pendingJoinIntent !== intent || activeServer != requestedServer || activeTab != requestedTab ||
                        activeTab != MultiplayerTab.ROOMS || selectedRowIndex != requestedSelection ||
                        roomSearchQuery != requestedSearch || roomQuickFilter != requestedQuickFilter ||
                        roomConsoleFilter != requestedConsoleFilter || sortByLowestPing != requestedSort ||
                        modalNow || rooms.none { it == room }
                    ) return@launch
                    pendingJoinIntent = null
                    if (resolution.match != null) {
                        launchMatchedLocalGame(resolution.match.game)
                    } else if (resolution.mismatchedLocalGame != null) {
                        val mismatch = resolution.mismatchedLocalGame
                        openCatalogLookupForRoom(
                            localMismatchNotice =
                                "Sua ROM local («${mismatch.fileName}», CRC ${resolution.mismatchedLocalCrcHex}) " +
                                    "é de outra versão. A sala exige CRC ${resolution.expectedRoomCrcHex}.",
                            localMismatchGame = mismatch,
                            localMismatchCrcHex = resolution.mismatchedLocalCrcHex,
                        )
                    } else {
                        openCatalogLookupForRoom()
                    }
                }
            return
        }
        if (room.id in recentlyDownloadedRoomIds) {
            com.swordfish.lemuroid.app.shared.library.LibraryIndexScheduler.scheduleLibrarySync(context.applicationContext)
            downloadSyncRevision++
            statusBanner = "Finalizando indexação da ROM baixada... aguarde um instante e tente novamente."
            return
        }
        openCatalogLookupForRoom()
    }

    fun handleCreateRoom(game: Game) {
        if (pendingJoinIntent != null) { pendingJoinIntent = null; catalogJob?.cancel() }
        val isKaillera = activeServer.isKailleraPreset()
        val isPpssppAdhoc = activeServer.isPpssppPreset()
        val isDirectIp = activeServer == MultiplayerServerPreset.DIRECT_IP
        val resolvedDirectHost = if (isDirectIp) HubConfigManager.getCustomDirectHost(context) else ""
        val resolvedDirectPort =
            if (isDirectIp) HubConfigManager.getCustomDirectPort(context) else activeServer.relayPort
        val joinDirectAsClient = isDirectIp && resolvedDirectHost.isNotBlank()
        if (isPpssppAdhoc) {
            PpssppAdhocDirectoryClient.configurePpssppAdhocServer(
                context,
                activeServer.relayHost,
                enableBuiltinServer = createPpssppBuiltinServer,
            )
        }
        val createConfig =
            MultiplayerSessionConfig(
                isHost = !joinDirectAsClient,
                protocol =
                    when {
                        isKaillera -> MultiplayerProtocol.KAILLERA
                        isPpssppAdhoc -> MultiplayerProtocol.PPSSPP_ADHOC
                        else -> MultiplayerProtocol.RETROARCH
                    },
                hostIp =
                    when {
                        joinDirectAsClient -> resolvedDirectHost
                        isPpssppAdhoc -> activeServer.relayHost
                        else -> ""
                    },
                port = MultiplayerUiPolicy.sessionPort(isDirectIp, isKaillera, resolvedDirectPort, activeServer.relayPort),
                mitmHandle = activeServer.mitmHandle,
                relayHost =
                    if (activeServer.isLan || isKaillera || isDirectIp || isPpssppAdhoc) {
                        ""
                    } else {
                        activeServer.relayHost
                    },
                relayPort = activeServer.relayPort,
                hostDisplayName = playerDisplayName,
                gameTitle = game.title,
                romFileName = game.fileName,
                consoleId = game.systemId,
                coreName = game.systemId.uppercase(Locale.ROOT),
                roomPassword = createRoomPassword.trim(),
                maxPlayers = createMaxPlayers.coerceIn(2, 4),
                enablePpssppBuiltinServer = isPpssppAdhoc && createPpssppBuiltinServer,
            )
        if (isKaillera) {
            activeKailleraRoomLobby = game to createConfig
            return
        }
        val token =
            com.swordfish.lemuroid.app.shared.game.GameLauncher.stageMultiplayerSession(
                gameId = game.id,
                config = createConfig,
            )
        statusBanner =
            when {
                joinDirectAsClient -> "Conectando direto em $resolvedDirectHost:$resolvedDirectPort com ${game.title}..."
                isPpssppAdhoc -> "PPSSPP Ad-Hoc ativo (${activeServer.relayHost})! Abra o Multiplayer dentro do jogo."
                isKaillera -> "Criando sala pública Kaillera de ${game.title}..."
                activeServer.isLan || isDirectIp -> "Criando sala direta/LAN de ${game.title} (Host P1)..."
                else -> "Criando sala pública (${activeServer.mitmHandle}) de ${game.title}..."
            }
        onLaunchGame(game, token)
    }

    fun startRomVersionDownload(
        room: MultiplayerRoom,
        match: CatalogRomMatch,
    ) {
        if (downloadJob?.isActive == true) return
        pendingDownloadRoom = null
        pendingCatalogMatch = null
        pendingLocalMismatchNotice = null
        pendingLocalMismatchGame = null
        downloadJob =
            scope.launch {
                downloadProgress = RomDownloadProgress(match.filename, 0L, 0L, "Preparando download...")
                val result =
                    MultiplayerRomSyncManager.downloadRomToGlobalFolder(context, match) { progress ->
                        downloadProgress = progress
                    }
                result.onSuccess { savedFile ->
                    MultiplayerRomSyncManager.recordDownloadedRomForRoom(room, savedFile, match.title, context)
                    recentlyDownloadedRoom = room
                    recentlyDownloadedRoomIds = recentlyDownloadedRoomIds + room.id
                    downloadSyncRevision++
                    statusBanner = "ROM '$savedFile' baixada! Atualizando biblioteca..."
                    downloadProgress = null
                    scope.launch {
                        kotlinx.coroutines.delay(1800L)
                        downloadSyncRevision++
                    }
                }.onFailure { err ->
                    statusBanner = "Falha ao baixar ROM: ${err.message}"
                    downloadProgress = null
                }
            }
    }

    fun activateServer(preset: MultiplayerServerPreset) {
        HubConfigManager.setSelectedMultiplayerServer(context, preset)
        activeServer = preset
        activeTab = MultiplayerTab.ROOMS
        statusBanner = "Servidor ativo: ${preset.displayName}"
    }

    fun chooseServer(preset: MultiplayerServerPreset) {
        if (preset == MultiplayerServerPreset.DIRECT_IP) showDirectIpModal = true else activateServer(preset)
    }

    fun restoreDefaultServer() {
        HubConfigManager.resetMultiplayerDefaults(context)
        activeServer = MultiplayerServerPreset.DEFAULT
        statusBanner = "Configurações restauradas para o servidor padrão."
        if (activeTab == MultiplayerTab.SERVER_SETTINGS) {
            refreshPresetPings()
        }
    }

    fun cycleRoomQuickFilter() {
        val entries = RoomQuickFilter.entries
        roomQuickFilter = entries[(entries.indexOf(roomQuickFilter) + 1) % entries.size]
        selectedRowIndex = 0
        FrontendSoundEngine.playNavigate(context, activeTheme)
    }

    fun cycleRoomConsoleFilter() {
        val options = listOf<String?>(null) + availableRoomConsoles
        val idx = options.indexOf(roomConsoleFilter)
        roomConsoleFilter = options[(idx + 1) % options.size]
        selectedRowIndex = 0
        FrontendSoundEngine.playNavigate(context, activeTheme)
    }

    fun cycleCreateConsoleFilter() {
        val options = listOf<String?>(null) + availableCreateConsoles
        val idx = options.indexOf(createConsoleFilter)
        createConsoleFilter = options[(idx + 1) % options.size]
        selectedRowIndex = 0
        FrontendSoundEngine.playNavigate(context, activeTheme)
    }

    fun toggleSortByLowestPing() {
        sortByLowestPing = !sortByLowestPing
        selectedRowIndex = 0
        FrontendSoundEngine.playNavigate(context, activeTheme)
    }

    fun selectCreateProtocol(protocol: MultiplayerProtocol) {
        val target =
            when (protocol) {
                MultiplayerProtocol.RETROARCH -> MultiplayerServerPreset.DEFAULT_SAO_PAULO
                MultiplayerProtocol.KAILLERA -> MultiplayerServerPreset.KAILLERA_SOUTH_AMERICA
                MultiplayerProtocol.PPSSPP_ADHOC -> MultiplayerServerPreset.PPSSPP_BRASIL
            }
        HubConfigManager.setSelectedMultiplayerServer(context, target)
        activeServer = target
        activeTab = MultiplayerTab.CREATE
        val label =
            when (protocol) {
                MultiplayerProtocol.RETROARCH -> "RetroArch"
                MultiplayerProtocol.KAILLERA -> "Kaillera"
                MultiplayerProtocol.PPSSPP_ADHOC -> "PSP (PPSSPP)"
            }
        statusBanner = "Rede da sala alterada para $label."
        FrontendSoundEngine.playNavigate(context, activeTheme)
    }

    fun cycleCreateProtocol() {
        val next =
            when {
                activeServer.isKailleraPreset() -> MultiplayerProtocol.PPSSPP_ADHOC
                activeServer.isPpssppPreset() -> MultiplayerProtocol.RETROARCH
                else -> MultiplayerProtocol.KAILLERA
            }
        selectCreateProtocol(next)
    }

    fun navigateBack() {
        if (pendingChatLookup != null) {
            cancelChatLookup()
        } else if (pendingJoinIntent != null) {
            pendingJoinIntent = null
            catalogJob?.cancel()
        } else if (activeTab == MultiplayerTab.ROOMS) onBackToHub()
        else activeTab = MultiplayerTab.ROOMS
    }

    BackHandler(enabled = !anyModalOpen) { navigateBack() }

    fun openPreGameServerChat() {
        if (chatLookupJob?.isActive == true || anyModalOpen) return
        val selectedRoom = if (activeTab == MultiplayerTab.ROOMS && roomsServer == activeServer) {
            filteredRooms.getOrNull(selectedRowIndex)?.takeIf { it.protocol == MultiplayerProtocol.KAILLERA }
        } else null
        val kailleraRoom = selectedRoom ?: if (roomsServer == activeServer) {
            filteredRooms.firstOrNull { it.protocol == MultiplayerProtocol.KAILLERA }
                ?: rooms.firstOrNull { it.protocol == MultiplayerProtocol.KAILLERA }
        } else null
        if (kailleraRoom != null) {
            val srvLabel = kailleraRoom.hostName.substringAfter("•", "").trim().ifBlank { kailleraRoom.ip }
            activePreGameChatTarget = PreGameChatTarget(
                host = kailleraRoom.ip, port = kailleraRoom.port, serverLabel = srvLabel,
                // CREATE/SERVERS indexes belong to different lists and must never select a background room.
                roomToJoin = selectedRoom,
            )
            FrontendSoundEngine.playConfirm(context, activeTheme)
            return
        }
        if (activeServer.isKailleraPreset()) {
            val intent = Any()
            val requestedServer = activeServer
            val requestedTab = activeTab
            val requestedIndex = selectedRowIndex
            pendingChatLookup = intent
            statusBanner = "Consultando chat do servidor Kaillera..."
            chatLookupJob = scope.launch {
                fun canPublish(): Boolean = pendingChatLookup === intent && activeServer == requestedServer &&
                    activeTab == requestedTab && selectedRowIndex == requestedIndex && !currentAnyModalOpen &&
                    lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                try {
                    val servers = KailleraDirectoryClient.fetchPublicServers()
                    coroutineContext.ensureActive()
                    val regionalServers = servers.filter { server ->
                        when (requestedServer) {
                            MultiplayerServerPreset.KAILLERA_SOUTH_AMERICA -> KailleraDirectoryClient.isSouthAmericaServer(server)
                            MultiplayerServerPreset.KAILLERA_EUROPE -> KailleraDirectoryClient.isEuropeServer(server)
                            MultiplayerServerPreset.KAILLERA_ASIA -> KailleraDirectoryClient.isAsiaServer(server)
                            MultiplayerServerPreset.KAILLERA_PUBLIC -> !KailleraDirectoryClient.isAsiaServer(server)
                            else -> true
                        }
                    }
                    val best = KailleraDirectoryClient.pickBestHostServer(regionalServers)
                    if (!canPublish()) return@launch
                    statusBanner = if (best == null) "Nenhum servidor Kaillera disponível para chat nesta região." else null
                    if (best != null) activePreGameChatTarget = PreGameChatTarget(
                        host = best.host, port = best.port, serverLabel = best.name, roomToJoin = null,
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (canPublish()) statusBanner = "Não foi possível consultar o chat. Tente novamente."
                } finally {
                    if (pendingChatLookup === intent) {
                        pendingChatLookup = null
                        chatLookupJob = null
                    }
                }
            }
            return
        }
        statusBanner = "Chat pré-jogo disponível nos servidores Kaillera. No RetroArch o chat funciona dentro da partida."
    }

    var isConsoleSplitMode by remember { mutableStateOf(isTvMode) }

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .focusRequester(focusRequester)
                .onFocusChanged { rootHasFocus = it.isFocused }
                .focusable()
                .onPreviewKeyEvent { ev ->
                    if (anyModalOpen) return@onPreviewKeyEvent false

                    val code = ev.nativeKeyEvent.keyCode
                    if (pendingChatLookup != null && ev.type == KeyEventType.KeyDown && code in setOf(
                            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP,
                            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1,
                            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_BUTTON_START,
                        )) cancelChatLookup()
                    if (pendingJoinIntent != null && ev.type == KeyEventType.KeyDown && code in setOf(
                            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP,
                            KeyEvent.KEYCODE_DPAD_DOWN,
                            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_MENU,
                            KeyEvent.KEYCODE_BUTTON_START,
                        )) {
                        pendingJoinIntent = null
                        catalogJob?.cancel()
                    }
                    // Console dashboard rule: Left Analog & D-Pad ONLY select items in lists.
                    // Everything else (tabs, filters, chat, nickname, IP, refresh) is triggered by button shortcuts.
                    if (isConsoleSplitMode) {
                        val activeListSize =
                            when (activeTab) {
                                MultiplayerTab.ROOMS -> filteredRooms.size
                                MultiplayerTab.CREATE -> filteredLocalGames.size
                                MultiplayerTab.SERVER_SETTINGS -> MultiplayerServerPreset.entries.size
                            }
                        when (code) {
                            KeyEvent.KEYCODE_DPAD_UP -> {
                                if (ev.type == KeyEventType.KeyDown) {
                                    if (activeListSize > 0 && selectedRowIndex > 0) {
                                        selectedRowIndex -= 1
                                        FrontendSoundEngine.playNavigate(context, activeTheme)
                                    }
                                }
                                return@onPreviewKeyEvent true
                            }
                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                if (ev.type == KeyEventType.KeyDown) {
                                    if (activeListSize > 0 && selectedRowIndex < activeListSize - 1) {
                                        selectedRowIndex += 1
                                        FrontendSoundEngine.playNavigate(context, activeTheme)
                                    }
                                }
                                return@onPreviewKeyEvent true
                            }
                            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                return@onPreviewKeyEvent true
                            }
                        }
                    } else {
                        val focusDirection = when (code) {
                            KeyEvent.KEYCODE_DPAD_LEFT -> FocusDirection.Left
                            KeyEvent.KEYCODE_DPAD_RIGHT -> FocusDirection.Right
                            KeyEvent.KEYCODE_DPAD_UP -> FocusDirection.Up
                            KeyEvent.KEYCODE_DPAD_DOWN -> FocusDirection.Down
                            else -> null
                        }
                        if (focusDirection != null) {
                            // Empty/loading lists have no row to focus. Escape the root into real controls.
                            return@onPreviewKeyEvent if (rootHasFocus && ev.type == KeyEventType.KeyDown) {
                                focusManager.moveFocus(focusDirection)
                            } else {
                                false
                            }
                        }
                        // Focusable controls own navigation and activation, including search fields.
                        if (!rootHasFocus && code in setOf(
                                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A,
                            )) return@onPreviewKeyEvent false
                    }
                    if (isConsoleSplitMode && code == KeyEvent.KEYCODE_DPAD_CENTER &&
                        ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount == 1) {
                        actionPress.reset()
                        showNavigationMenu = true
                        return@onPreviewKeyEvent true
                    }
                    val releaseAction =
                        when (code) {
                            KeyEvent.KEYCODE_DPAD_CENTER,
                            KeyEvent.KEYCODE_ENTER,
                            KeyEvent.KEYCODE_NUMPAD_ENTER,
                            KeyEvent.KEYCODE_BUTTON_A,
                            KeyEvent.KEYCODE_BUTTON_B,
                            KeyEvent.KEYCODE_BACK,
                            KeyEvent.KEYCODE_BUTTON_Y,
                            KeyEvent.KEYCODE_BUTTON_X,
                            KeyEvent.KEYCODE_BUTTON_L2,
                            KeyEvent.KEYCODE_BUTTON_R2,
                            KeyEvent.KEYCODE_BUTTON_THUMBR,
                            KeyEvent.KEYCODE_BUTTON_START,
                            KeyEvent.KEYCODE_BUTTON_SELECT,
                            KeyEvent.KEYCODE_BUTTON_L1,
                            KeyEvent.KEYCODE_BUTTON_R1,
                            KeyEvent.KEYCODE_ESCAPE,
                            KeyEvent.KEYCODE_MENU,
                            -> true
                            else -> false
                        }
                    if (releaseAction) {
                        // Keep both halves of the key here; changing screen on DOWN leaks UP to its parent.
                        if (ev.type == KeyEventType.KeyDown) {
                            actionPress.down(code, ev.nativeKeyEvent.repeatCount, ev.nativeKeyEvent.downTime)
                            return@onPreviewKeyEvent true
                        }
                        if (ev.type != KeyEventType.KeyUp || !actionPress.up(code, ev.nativeKeyEvent.isCanceled, ev.nativeKeyEvent.downTime)) return@onPreviewKeyEvent true
                    } else if (ev.type != KeyEventType.KeyDown) {
                        return@onPreviewKeyEvent false
                    }

                    when (code) {
                        KeyEvent.KEYCODE_BUTTON_L1 -> {
                            val tabs = MultiplayerTab.entries
                            activeTab = tabs[(tabs.indexOf(activeTab) - 1 + tabs.size) % tabs.size]
                            FrontendSoundEngine.playNavigate(context, activeTheme)
                            true
                        }
                        KeyEvent.KEYCODE_BUTTON_R1 -> {
                            val tabs = MultiplayerTab.entries
                            activeTab = tabs[(tabs.indexOf(activeTab) + 1) % tabs.size]
                            FrontendSoundEngine.playNavigate(context, activeTheme)
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER,
                        KeyEvent.KEYCODE_ENTER,
                        KeyEvent.KEYCODE_NUMPAD_ENTER,
                        KeyEvent.KEYCODE_BUTTON_A,
                        -> {
                            when (activeTab) {
                                MultiplayerTab.ROOMS ->
                                    filteredRooms.getOrNull(selectedRowIndex)?.let { handleSelectRoom(it) }
                                MultiplayerTab.CREATE ->
                                    filteredLocalGames.getOrNull(selectedRowIndex)?.let { handleCreateRoom(it) }
                                MultiplayerTab.SERVER_SETTINGS -> {
                                    val preset =
                                        MultiplayerServerPreset.entries[
                                            selectedRowIndex.coerceIn(0, MultiplayerServerPreset.entries.lastIndex),
                                        ]
                                    chooseServer(preset)
                                }
                            }
                            FrontendSoundEngine.playConfirm(context, activeTheme)
                            true
                        }
                        KeyEvent.KEYCODE_BUTTON_X -> {
                            when (activeTab) {
                                MultiplayerTab.ROOMS -> cycleRoomQuickFilter()
                                MultiplayerTab.CREATE -> showCreateOptionsModal = true
                                MultiplayerTab.SERVER_SETTINGS -> showDirectIpModal = true
                            }
                            true
                        }
                        KeyEvent.KEYCODE_BUTTON_Y -> {
                            when (activeTab) {
                                MultiplayerTab.ROOMS -> refreshRooms()
                                MultiplayerTab.CREATE -> cycleCreateConsoleFilter()
                                MultiplayerTab.SERVER_SETTINGS -> restoreDefaultServer()
                            }
                            true
                        }
                        KeyEvent.KEYCODE_BUTTON_L2 -> {
                            when (activeTab) {
                                MultiplayerTab.ROOMS -> cycleRoomConsoleFilter()
                                MultiplayerTab.SERVER_SETTINGS -> {
                                    refreshPresetPings()
                                    statusBanner = "Medindo latência dos servidores..."
                                }
                                MultiplayerTab.CREATE -> cycleCreateProtocol()
                            }
                            true
                        }
                        KeyEvent.KEYCODE_BUTTON_R2 -> {
                            if (activeTab == MultiplayerTab.ROOMS) {
                                toggleSortByLowestPing()
                            }
                            true
                        }
                        KeyEvent.KEYCODE_BUTTON_START -> {
                            showNicknameModal = true
                            true
                        }
                        KeyEvent.KEYCODE_BUTTON_SELECT -> {
                            openPreGameServerChat()
                            true
                        }
                        KeyEvent.KEYCODE_BUTTON_THUMBR -> {
                            showDetailsModal = true
                            true
                        }
                        KeyEvent.KEYCODE_MENU -> {
                            showNavigationMenu = true
                            true
                        }
                        KeyEvent.KEYCODE_BACK,
                        KeyEvent.KEYCODE_BUTTON_B,
                        KeyEvent.KEYCODE_ESCAPE,
                        -> {
                            navigateBack()
                            true
                        }
                        else -> false
                    }
                },
    ) {
        val scrimBrush =
            remember(visuals) {
                Brush.verticalGradient(
                    listOf(
                        visuals.scrimTop,
                        visuals.surfaceBg.copy(alpha = if (visuals.isLight) 0.80f else 0.76f),
                        visuals.scrimBottom,
                    ),
                )
            }
        GeneratedThemeBackdrop(theme = activeTheme, modifier = Modifier.fillMaxSize())
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(scrimBrush),
        )

        BoxWithConstraints(
            modifier =
                Modifier
                    .fillMaxSize()
                    .displayCutoutPadding()
                    .navigationBarsPadding(),
        ) {
            val useTvConsoleMode = isTvMode || (maxWidth >= 960.dp && maxHeight >= 500.dp)
            LaunchedEffect(useTvConsoleMode) { isConsoleSplitMode = useTvConsoleMode }

            if (useTvConsoleMode) {
                MultiplayerTvConsoleLayout(
                    visuals = visuals,
                    activeTab = activeTab,
                    activeServer = activeServer,
                    playerDisplayName = playerDisplayName,
                    directHost = directHost,
                    directPort = directPort,
                    rooms = filteredRooms,
                    totalRoomsCount = rooms.size,
                    matchingRoomIds = effectiveMatchingRoomIds,
                    roomPings = roomPings,
                    isMeasuringRoomPings = isMeasuringRoomPings,
                    presetPings = presetPings,
                    isMeasuringPresetPings = isMeasuringPresetPings,
                    sortByLowestPing = sortByLowestPing,
                    roomQuickFilter = roomQuickFilter,
                    roomConsoleFilter = roomConsoleFilter,
                    localGames = filteredLocalGames,
                    totalLocalGamesCount = localGames.size,
                    createConsoleFilter = createConsoleFilter,
                    createRoomPassword = createRoomPassword,
                    createMaxPlayers = createMaxPlayers,
                    createPpssppBuiltinServer = createPpssppBuiltinServer,
                    isLoadingRooms = isLoadingRooms,
                    roomError = roomError,
                    selectedRowIndex = selectedRowIndex,
                    listState = listState,
                    selectedListFocusRequester = selectedListFocusRequester,
                    headerFocusRequester = headerFocusRequester,
                    onListFocusChanged = { listHasFocus = it },
                    onChangeTab = { activeTab = it },
                    onOpenActions = { showNavigationMenu = true },
                    onSelectRow = { selectedRowIndex = it },
                    onCycleRoomQuickFilter = { cycleRoomQuickFilter() },
                    onCycleRoomConsoleFilter = { cycleRoomConsoleFilter() },
                    onToggleSortByLowestPing = { toggleSortByLowestPing() },
                    onCycleCreateConsoleFilter = { cycleCreateConsoleFilter() },
                    onConfirmRoom = { handleSelectRoom(it) },
                    onConfirmCreate = { handleCreateRoom(it) },
                    onOpenCreateOptions = { showCreateOptionsModal = true },
                    onActivateServer = { chooseServer(it) },
                    onOpenDirectIpModal = { showDirectIpModal = true },
                    onOpenNicknameModal = { showNicknameModal = true },
                    onMeasurePresetPings = {
                        refreshPresetPings()
                        statusBanner = "Medindo latência dos servidores..."
                    },
                    onRestoreDefaults = { restoreDefaultServer() },
                    onRefreshRooms = { refreshRooms() },
                    onOpenServerChat = { openPreGameServerChat() },
                    onCycleCreateProtocol = { cycleCreateProtocol() },
                )
            } else {
                MultiplayerMobileTouchLayout(
                    visuals = visuals,
                    activeTab = activeTab,
                    activeServer = activeServer,
                    playerDisplayName = playerDisplayName,
                    rooms = filteredRooms,
                    totalRoomsCount = rooms.size,
                    matchingRoomIds = effectiveMatchingRoomIds,
                    roomPings = roomPings,
                    isMeasuringRoomPings = isMeasuringRoomPings,
                    presetPings = presetPings,
                    isMeasuringPresetPings = isMeasuringPresetPings,
                    sortByLowestPing = sortByLowestPing,
                    availableRoomConsoles = availableRoomConsoles,
                    roomQuickFilter = roomQuickFilter,
                    roomConsoleFilter = roomConsoleFilter,
                    roomSearchQuery = roomSearchQuery,
                    localGames = filteredLocalGames,
                    totalLocalGamesCount = localGames.size,
                    availableCreateConsoles = availableCreateConsoles,
                    createConsoleFilter = createConsoleFilter,
                    createSearchQuery = createSearchQuery,
                    createRoomPassword = createRoomPassword,
                    createMaxPlayers = createMaxPlayers,
                    createPpssppBuiltinServer = createPpssppBuiltinServer,
                    isLoadingRooms = isLoadingRooms,
                    roomError = roomError,
                    listState = listState,
                    onBack = { navigateBack() },
                    onOpenDirectIpModal = { showDirectIpModal = true },
                    onChangeTab = { activeTab = it },
                    onOpenActions = { showNavigationMenu = true },
                    onToggleSortByLowestPing = { sortByLowestPing = !sortByLowestPing },
                    onChangeRoomQuickFilter = { roomQuickFilter = it },
                    onChangeRoomConsoleFilter = { roomConsoleFilter = it },
                    onChangeRoomSearchQuery = { roomSearchQuery = it },
                    onChangeCreateConsoleFilter = { createConsoleFilter = it },
                    onChangeCreateSearchQuery = { createSearchQuery = it },
                    onOpenCreateOptions = { showCreateOptionsModal = true },
                    onOpenNicknameModal = { showNicknameModal = true },
                    onInspectRoom = { if (pendingJoinIntent != null) { pendingJoinIntent = null; catalogJob?.cancel() } },
                    onConfirmRoom = { handleSelectRoom(it) },
                    onConfirmCreate = { handleCreateRoom(it) },
                    onActivateServer = { chooseServer(it) },
                    onRestoreDefaults = { restoreDefaultServer() },
                    onRefreshRooms = { refreshRooms() },
                    onOpenServerChat = { openPreGameServerChat() },
                    onSelectCreateProtocol = { selectCreateProtocol(it) },
                )
            }
        }

        // FLOATING AUTO-DISMISS NOTIFICATION & DOWNLOAD PROGRESS (Zero layout deformation!)
        if (!statusBanner.isNullOrBlank() || downloadProgress != null) {
            Column(
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .displayCutoutPadding()
                        .padding(bottom = 64.dp, start = 20.dp, end = 20.dp)
                        .fillMaxWidth(if (isTvMode) 0.58f else 0.92f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MultiplayerStatusAndProgress(statusBanner, downloadProgress, visuals, onDismissNotice = { statusBanner = null })
            }
        }

        // PASSWORD ENTRY MODAL FOR PROTECTED ROOMS
        pendingPasswordRoom?.let { room ->
            MultiplayerPasswordModal(
                room = room,
                visuals = visuals,
                onConfirmPassword = { password ->
                    pendingPasswordRoom = null
                    handleSelectRoom(room, providedPassword = password)
                },
                onDismiss = { pendingPasswordRoom = null },
            )
        }

        // FULL-SCREEN PRE-GAME CONSOLE CHAT (Kaillera / EmuLinker-K 0x07 Lobby Chat)
        activePreGameChatTarget?.let { target ->
            MultiplayerChatScreen(
                target = target,
                playerDisplayName = playerDisplayName,
                activeTheme = activeTheme,
                visuals = visuals,
                isTvMode = isTvMode,
                onBack = { activePreGameChatTarget = null },
                onProceedToGame = { room ->
                    activePreGameChatTarget = null
                    handleSelectRoom(room)
                },
            )
        }

        // PRE-GAME KAILLERA WAITING ROOM (Host creates & waits for players; Guest joins & waits for Host)
        activeKailleraRoomLobby?.let { (lobbyGame, lobbyConfig) ->
            KailleraRoomLobbyScreen(
                game = lobbyGame,
                sessionConfig = lobbyConfig,
                activeTheme = activeTheme,
                visuals = visuals,
                isTvMode = isTvMode,
                onBack = { activeKailleraRoomLobby = null },
                onStartMatch = { readyGame, readyConfig ->
                    activeKailleraRoomLobby = null
                    val token =
                        com.swordfish.lemuroid.app.shared.game.GameLauncher.stageMultiplayerSession(
                            gameId = readyGame.id,
                            config = readyConfig,
                        )
                    statusBanner = "Iniciando partida Kaillera (${readyGame.title})..."
                    onLaunchGame(readyGame, token)
                },
            )
        }

        // DIRECT IP MODAL (TV / D-Pad friendly)
        if (showDirectIpModal) {
            MultiplayerDirectIpModal(
                initialHost = directHost,
                initialPort = directPort,
                visuals = visuals,
                onSave = { newHost, newPort ->
                    HubConfigManager.setCustomDirectHost(context, newHost)
                    HubConfigManager.setCustomDirectPort(context, newPort)
                    directHost = HubConfigManager.getCustomDirectHost(context)
                    directPort = HubConfigManager.getCustomDirectPort(context)
                    showDirectIpModal = false
                    activateServer(MultiplayerServerPreset.DIRECT_IP)
                    activeTab = MultiplayerTab.CREATE
                    statusBanner =
                        if (directHost.isBlank()) {
                            "Modo Host direto ativado (porta $directPort)."
                        } else {
                            "Escolha a ROM local para conectar a $directHost:$directPort."
                        }
                },
                onDismiss = { showDirectIpModal = false },
            )
        }

        if (showNavigationMenu) {
            MultiplayerNavigationMenu(
                visuals,
                onRooms = { showNavigationMenu = false; activeTab = MultiplayerTab.ROOMS },
                onCreate = { showNavigationMenu = false; activeTab = MultiplayerTab.CREATE },
                onServers = { showNavigationMenu = false; activeTab = MultiplayerTab.SERVER_SETTINGS },
                onDirect = { showNavigationMenu = false; showDirectIpModal = true },
                onNickname = { showNavigationMenu = false; showNicknameModal = true },
                extraActions = buildList {
                    if (activeTab != MultiplayerTab.SERVER_SETTINGS) {
                        add("Pesquisar" to { showNavigationMenu = false; showSearchModal = true })
                    }
                    add("Detalhes da seleção" to { showNavigationMenu = false; showDetailsModal = true })
                    if (activeTab == MultiplayerTab.ROOMS) {
                        add("Filtro: ${roomQuickFilter.label}" to { cycleRoomQuickFilter() })
                        add("Console: ${roomConsoleFilter ?: "Todos"}" to { cycleRoomConsoleFilter() })
                        add("Alterar ordenação" to { toggleSortByLowestPing() })
                        add("Atualizar salas" to { refreshRooms() })
                    }
                    if (activeTab == MultiplayerTab.CREATE) {
                        add("Filtrar console" to { cycleCreateConsoleFilter() })
                        add("Trocar rede da sala" to { cycleCreateProtocol() })
                        add("Opções da sala" to { showNavigationMenu = false; showCreateOptionsModal = true })
                    }
                    if (activeServer.isKailleraPreset()) add("Chat do servidor" to { showNavigationMenu = false; scope.launch { withFrameNanos { }; openPreGameServerChat() } })
                    if (activeTab == MultiplayerTab.SERVER_SETTINGS) {
                        add("Medir acesso aos servidores" to { refreshPresetPings() })
                        add("Restaurar servidor padrão" to { restoreDefaultServer() })
                    }
                    if (statusBanner != null) add("Limpar aviso" to { statusBanner = null })
                },
                onDismiss = { showNavigationMenu = false },
            )
        }

        if (showSearchModal) {
            val creating = activeTab == MultiplayerTab.CREATE
            MultiplayerTextDialog(
                title = if (creating) "Pesquisar jogos locais" else "Pesquisar salas",
                body = null,
                query = if (creating) createSearchQuery else roomSearchQuery,
                onQuery = { if (creating) createSearchQuery = it else roomSearchQuery = it; selectedRowIndex = 0 },
                visuals = visuals,
                onDismiss = { showSearchModal = false },
            )
        }
        if (showDetailsModal) {
            val room = filteredRooms.getOrNull(selectedRowIndex)
            val game = filteredLocalGames.getOrNull(selectedRowIndex)
            val details = when (activeTab) {
                MultiplayerTab.ROOMS -> room?.let {
                    "${it.gameName}\n\nAnfitrião: ${it.hostName}\nNúcleo: ${it.coreName}\nSistema: ${it.consoleId}\n" +
                        "Arquivo: ${it.romVersionName}\nCRC exigido: ${it.gameCrc.ifBlank { "Não informado" }}\n" +
                        "Endereço: ${it.ip}:${it.port}\n\nROM local é uma candidata; compatibilidade e versão são verificadas ao entrar."
                }
                MultiplayerTab.CREATE -> game?.let { "${it.title}\n\nSistema: ${it.systemId}\nArquivo: ${it.fileName}\nRede: ${activeServer.displayName}\n\nO suporte depende do núcleo, da ROM e da configuração dos participantes." }
                MultiplayerTab.SERVER_SETTINGS -> MultiplayerServerPreset.entries.getOrNull(selectedRowIndex)?.let { "${it.displayName}\n\n${it.subtitle}\n\nA estimativa TCP não comprova conexão ou estabilidade de uma partida." }
            }
            MultiplayerTextDialog("Detalhes", details ?: "Nenhum item selecionado.", visuals = visuals, onDismiss = { showDetailsModal = false })
        }

        // PLAYER NICKNAME MODAL (TV & Mobile)
        if (showNicknameModal) {
            MultiplayerNicknameModal(
                initialNickname = playerDisplayName,
                visuals = visuals,
                onSave = { newName ->
                    HubConfigManager.setPlayerDisplayName(context, newName)
                    playerDisplayName = HubConfigManager.getPlayerDisplayName(context, isTvMode)
                    showNicknameModal = false
                    statusBanner = "Apelido atualizado: $playerDisplayName"
                },
                onDismiss = { showNicknameModal = false },
            )
        }

        // ROOM CREATION OPTIONS MODAL (Password, Max Players, PPSSPP Built-in Server)
        if (showCreateOptionsModal) {
            val isPpssppServer = activeServer.isPpssppPreset()
            val isRetroArchOrLan = !isPpssppServer && !activeServer.isKailleraPreset()
            MultiplayerCreateOptionsModal(
                initialPassword = createRoomPassword,
                initialMaxPlayers = createMaxPlayers,
                initialPpssppBuiltinServer = createPpssppBuiltinServer,
                showMaxPlayersSelector = isRetroArchOrLan,
                showPpssppBuiltinToggle = isPpssppServer,
                visuals = visuals,
                onSave = { password, maxPlayers, ppssppBuiltin ->
                    createRoomPassword = password.trim()
                    createMaxPlayers = maxPlayers.coerceIn(2, 4)
                    createPpssppBuiltinServer = ppssppBuiltin
                    showCreateOptionsModal = false
                    statusBanner = "Opções da sala atualizadas."
                },
                onDismiss = { showCreateOptionsModal = false },
            )
        }

        // VERSION MISMATCH / AUTO-DOWNLOAD CONFIRMATION MODAL (works in both TV & Mobile)
        pendingDownloadRoom?.let { room ->
            MultiplayerVersionConfirmModal(
                room = room,
                visuals = visuals,
                isSearchingCatalog = isSearchingCatalog,
                catalogMatch = pendingCatalogMatch,
                localMismatchNotice = pendingLocalMismatchNotice,
                onConfirmDownload = { match -> startRomVersionDownload(room, match) },
                onDismiss = {
                    catalogJob?.cancel()
                    pendingDownloadRoom = null
                    pendingCatalogMatch = null
                    pendingLocalMismatchNotice = null
                    pendingLocalMismatchGame = null
                },
            )
        }
    }
    }
}

// =================================================================================================
// 1. MODO TV / CONSOLE (10-FOOT WIDESCREEN SPLIT-PANEL DASHBOARD)
// =================================================================================================

@Composable
private fun MultiplayerTvConsoleLayout(
    visuals: HubThemeVisuals,
    activeTab: MultiplayerTab,
    activeServer: MultiplayerServerPreset,
    playerDisplayName: String,
    directHost: String,
    directPort: Int,
    rooms: List<MultiplayerRoom>,
    totalRoomsCount: Int,
    matchingRoomIds: Set<String>,
    roomPings: Map<String, Int?>,
    isMeasuringRoomPings: Boolean,
    presetPings: Map<String, Int?>,
    isMeasuringPresetPings: Boolean,
    sortByLowestPing: Boolean,
    roomQuickFilter: RoomQuickFilter,
    roomConsoleFilter: String?,
    localGames: List<Game>,
    totalLocalGamesCount: Int,
    createConsoleFilter: String?,
    createRoomPassword: String,
    createMaxPlayers: Int,
    createPpssppBuiltinServer: Boolean,
    isLoadingRooms: Boolean,
    roomError: String?,
    selectedRowIndex: Int,
    listState: LazyListState,
    selectedListFocusRequester: FocusRequester,
    headerFocusRequester: FocusRequester,
    onListFocusChanged: (Boolean) -> Unit,
    onChangeTab: (MultiplayerTab) -> Unit,
    onOpenActions: () -> Unit,
    onSelectRow: (Int) -> Unit,
    onCycleRoomQuickFilter: () -> Unit,
    onCycleRoomConsoleFilter: () -> Unit,
    onToggleSortByLowestPing: () -> Unit,
    onCycleCreateConsoleFilter: () -> Unit,
    onConfirmRoom: (MultiplayerRoom) -> Unit,
    onConfirmCreate: (Game) -> Unit,
    onOpenCreateOptions: () -> Unit,
    onActivateServer: (MultiplayerServerPreset) -> Unit,
    onOpenDirectIpModal: () -> Unit,
    onOpenNicknameModal: () -> Unit,
    onMeasurePresetPings: () -> Unit,
    onRestoreDefaults: () -> Unit,
    onRefreshRooms: () -> Unit,
    onOpenServerChat: () -> Unit,
    onCycleCreateProtocol: () -> Unit,
) {
    val inspectorScroll = rememberScrollState()
    LaunchedEffect(activeTab, selectedRowIndex) { inspectorScroll.scrollTo(0) }
    val selectedPreset =
        MultiplayerServerPreset.entries[
            selectedRowIndex.coerceIn(0, MultiplayerServerPreset.entries.lastIndex),
        ]

    Column(
        modifier =
            Modifier
                .fillMaxSize()

                .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Console Dashboard Header (touch clickable, non-focusable by D-Pad / Left Analog)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = "MULTIPLAYER",
                    color = visuals.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.6.sp,
                )
                Surface(
                    color = visuals.accent.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, visuals.accent.copy(alpha = 0.6f)),
                    modifier = Modifier.focusProperties { canFocus = false }.clickable { onChangeTab(MultiplayerTab.SERVER_SETTINGS) },
                ) {
                    Text(
                        text = activeServer.displayName,
                        color = visuals.accent,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            // Player Identity Pill (controlled via START shortcut or touch; never steals D-Pad focus)
            Surface(
                color = visuals.cardSurface,
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, visuals.accent.copy(alpha = 0.65f)),
                modifier = Modifier.focusProperties { canFocus = false }.clickable(onClick = onOpenNicknameModal),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    GamepadButtonIcon(glyph = GamepadGlyph.START, size = 16.dp)
                    Icon(
                        imageVector = Icons.Default.Person,
                        contentDescription = null,
                        tint = visuals.accent,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = playerDisplayName,
                        color = visuals.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Text("Ações · Menu ou segure OK", color = visuals.accent, fontSize = 12.sp,
            modifier = Modifier.focusProperties { canFocus = false }.clickable(onClick = onOpenActions).padding(vertical = 4.dp))

        // Console Tab Bar (L1 / R1 shortcuts only — non-focusable by D-Pad / Left Analog)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                color = visuals.cardSurface,
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, visuals.cardBorder),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    GamepadButtonIcon(glyph = GamepadGlyph.L1, size = 16.dp)
                    MultiplayerTab.entries.forEach { tab ->
                        val selected = tab == activeTab
                        Surface(
                            color = if (selected) visuals.accent else Color.Transparent,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.focusProperties { canFocus = false }.clickable { onChangeTab(tab) },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = null,
                                    tint = if (selected) visuals.accentContrast else visuals.textSecondary,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = tab.label.uppercase(Locale.ROOT),
                                    color = if (selected) visuals.accentContrast else visuals.textPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 0.8.sp,
                                )
                            }
                        }
                    }
                    GamepadButtonIcon(glyph = GamepadGlyph.R1, size = 16.dp)
                }
            }
        }
        // Filters have their own line; they remain reachable with a standard TV remote.
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Filters use the same callbacks as gamepad shortcuts.
            Row(
                modifier = Modifier,
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (activeTab) {
                    MultiplayerTab.ROOMS -> {
                        ConsoleShortcutChip(
                            glyph = GamepadGlyph.X,
                            label = "Filtro: ${roomQuickFilter.label}",
                            highlighted = roomQuickFilter != RoomQuickFilter.ALL,
                            visuals = visuals,
                            onClick = onCycleRoomQuickFilter,
                        )
                        ConsoleShortcutChip(
                            glyph = GamepadGlyph.L2,
                            label = "Console: ${roomConsoleFilter?.uppercase(Locale.ROOT) ?: "Todos"}",
                            highlighted = roomConsoleFilter != null,
                            visuals = visuals,
                            onClick = onCycleRoomConsoleFilter,
                        )
                        ConsoleShortcutChip(
                            glyph = GamepadGlyph.R2,
                            label = "Ordem: ${if (sortByLowestPing) "Menor Ping" else "Padrão"}",
                            highlighted = sortByLowestPing,
                            visuals = visuals,
                            onClick = onToggleSortByLowestPing,
                        )
                        ConsoleShortcutChip(
                            glyph = GamepadGlyph.Y,
                            label = "Atualizar",
                            highlighted = false,
                            visuals = visuals,
                            onClick = onRefreshRooms,
                        )
                        if (activeServer.isKailleraPreset()) {
                            ConsoleShortcutChip(
                                glyph = GamepadGlyph.SELECT,
                                label = "Chat do Servidor",
                                highlighted = true,
                                visuals = visuals,
                                onClick = onOpenServerChat,
                            )
                        }
                    }

                    MultiplayerTab.CREATE -> {
                        val createNetworkLabel =
                            when {
                                activeServer.isKailleraPreset() -> "Kaillera"
                                activeServer.isPpssppPreset() -> "PSP"
                                else -> "RetroArch"
                            }
                        ConsoleShortcutChip(
                            glyph = GamepadGlyph.L2,
                            label = "Rede: $createNetworkLabel",
                            highlighted = true,
                            visuals = visuals,
                            onClick = onCycleCreateProtocol,
                        )
                        ConsoleShortcutChip(
                            glyph = GamepadGlyph.Y,
                            label = "Console: ${createConsoleFilter?.uppercase(Locale.ROOT) ?: "Todos"}",
                            highlighted = createConsoleFilter != null,
                            visuals = visuals,
                            onClick = onCycleCreateConsoleFilter,
                        )
                        val hasCustomOpts =
                            createRoomPassword.isNotBlank() ||
                                createMaxPlayers != 4 ||
                                (activeServer.isPpssppPreset() && createPpssppBuiltinServer)
                        ConsoleShortcutChip(
                            glyph = GamepadGlyph.X,
                            label = if (hasCustomOpts) "Opções da Sala*" else "Opções da Sala",
                            highlighted = hasCustomOpts,
                            visuals = visuals,
                            onClick = onOpenCreateOptions,
                        )
                    }

                    MultiplayerTab.SERVER_SETTINGS -> {
                        ConsoleShortcutChip(
                            glyph = GamepadGlyph.X,
                            label = "IP : Porta",
                            highlighted = directHost.isNotBlank(),
                            visuals = visuals,
                            onClick = onOpenDirectIpModal,
                        )
                        ConsoleShortcutChip(
                            glyph = GamepadGlyph.L2,
                            label = "Medir Pings",
                            highlighted = isMeasuringPresetPings,
                            visuals = visuals,
                            onClick = onMeasurePresetPings,
                        )
                        ConsoleShortcutChip(
                            glyph = GamepadGlyph.Y,
                            label = "Padrão",
                            highlighted = false,
                            visuals = visuals,
                            onClick = onRestoreDefaults,
                        )
                    }
                }
            }
        }

        // 4. 2-COLUMN CONSOLE SPLIT-SCREEN (Left 58% List | Right 42% Hero Inspector Card)
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    ,
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // Native focus moves through the list and into the adjacent detail action.
            Box(
                modifier =
                    Modifier
                        .weight(0.58f)
                        .fillMaxHeight()
                        ,
            ) {
                when (activeTab) {
                    MultiplayerTab.ROOMS -> {
                        if (isLoadingRooms && rooms.isEmpty()) {
                            com.swordfish.lemuroid.app.shared.ui.PixelLoadingScreen("Buscando salas online…")
                        } else if (rooms.isEmpty()) {
                            EmptyRoomsNotice(
                                roomError =
                                    if (totalRoomsCount > 0) {
                                        "Nenhuma sala corresponde aos filtros selecionados."
                                    } else {
                                        roomError
                                    },
                                activeServer = activeServer,
                                visuals = visuals,
                                onRefresh = onRefreshRooms,
                                focusableButton = false,
                            )
                        } else {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize().onFocusChanged { onListFocusChanged(it.hasFocus) }.focusGroup(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                itemsIndexed(rooms, key = { _, r -> r.id }) { idx, room ->
                                    val isSel = idx == selectedRowIndex
                                    val hasExact = room.id in matchingRoomIds
                                    val effectivePing = roomPings[room.id] ?: room.pingMs
                                    val (pingText, pingColor) =
                                        formatPingBadge(effectivePing, isMeasuringRoomPings && room.id !in roomPings)
                                    val badges = remember(room, hasExact, visuals) { roomBadgesFor(room, hasExact, visuals) }
                                    ConsoleListRow(
                                        title = room.gameName,
                                        subtitle = "Host: ${room.hostName} • ${room.coreName}",
                                        badges = badges,
                                        pingText = pingText,
                                        pingColor = pingColor,
                                        isSelected = isSel,
                                        visuals = visuals,
                                        modifier = if (isSel) Modifier.focusRequester(selectedListFocusRequester) else Modifier,
                                        onFocused = { onSelectRow(idx) },
                                        onClick = {
                                            onSelectRow(idx)
                                            onConfirmRoom(room)
                                        },
                                    )
                                }
                            }
                        }
                    }

                    MultiplayerTab.CREATE -> {
                        if (localGames.isEmpty()) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    text =
                                        if (totalLocalGamesCount > 0) {
                                            "Nenhum jogo encontrado para o filtro selecionado."
                                        } else {
                                            "Nenhum jogo local encontrado. Baixe jogos na Locadora."
                                        },
                                    color = visuals.textSecondary,
                                    fontSize = 14.sp,
                                )
                            }
                        } else {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize().onFocusChanged { onListFocusChanged(it.hasFocus) }.focusGroup(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                itemsIndexed(localGames, key = { _, g -> g.id }) { idx, game ->
                                    val isSel = idx == selectedRowIndex
                                    val badges = remember(game.systemId) { listOf(createCompatibilityBadge(game.systemId)) }
                                    ConsoleListRow(
                                        title = game.title,
                                        subtitle = "${game.systemId.uppercase(Locale.ROOT)} • ${game.fileName}",
                                        badges = badges,
                                        isSelected = isSel,
                                        visuals = visuals,
                                        modifier = if (isSel) Modifier.focusRequester(selectedListFocusRequester) else Modifier,
                                        onFocused = { onSelectRow(idx) },
                                        onClick = {
                                            onSelectRow(idx)
                                            onConfirmCreate(game)
                                        },
                                    )
                                }
                            }
                        }
                    }

                    MultiplayerTab.SERVER_SETTINGS -> {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().onFocusChanged { onListFocusChanged(it.hasFocus) }.focusGroup(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            itemsIndexed(MultiplayerServerPreset.entries, key = {
                                    _,
                                    preset,
                                ->
                                preset.id
                            }) { idx, preset ->
                                val isSel = idx == selectedRowIndex
                                val isActive = preset == activeServer
                                val groupTitle = serverGroupTitle(preset)
                                val prevGroup =
                                    if (idx > 0) serverGroupTitle(MultiplayerServerPreset.entries[idx - 1]) else null
                                val badge =
                                    when {
                                        isActive ->
                                            listOf(BadgeSpec("ATIVO", Color(0xFF065F46), Color(0xFFA7F3D0)))
                                        preset == MultiplayerServerPreset.DEFAULT ->
                                            listOf(
                                                BadgeSpec(
                                                    "PADRÃO",
                                                    visuals.secondaryAccent.copy(alpha = 0.22f),
                                                    visuals.secondaryAccent,
                                                ),
                                            )
                                        else -> emptyList()
                                    }
                                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    if (groupTitle != prevGroup) {
                                        Text(
                                            text = groupTitle,
                                            color = visuals.accent.copy(alpha = 0.92f),
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Black,
                                            letterSpacing = 0.8.sp,
                                            modifier =
                                                Modifier.padding(
                                                    top = if (idx == 0) 0.dp else 6.dp,
                                                    start = 4.dp,
                                                ),
                                        )
                                    }
                                    val hasProbeHost = preset.relayHost.isNotBlank()
                                    val (presetPingText, presetPingColor) =
                                        if (hasProbeHost) {
                                            formatPingBadge(
                                                presetPings[preset.id],
                                                isMeasuringPresetPings && preset.id !in presetPings,
                                            )
                                        } else {
                                            null to Color(0xFF94A3B8)
                                        }
                                    ConsoleListRow(
                                        title = preset.displayName,
                                        subtitle = preset.subtitle,
                                        badges = badge,
                                        pingText = presetPingText,
                                        pingColor = presetPingColor,
                                        isSelected = isSel,
                                        visuals = visuals,
                                        modifier = if (isSel) Modifier.focusRequester(selectedListFocusRequester) else Modifier,
                                        onFocused = { onSelectRow(idx) },
                                        onClick = {
                                            onSelectRow(idx)
                                            onActivateServer(preset)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // RIGHT COLUMN: Hero Inspector Card (100% non-focusable)
            val inspectorShape = RoundedCornerShape(visuals.cornerRadiusDp.coerceIn(4, 22).dp)
            Column(
                modifier =
                    Modifier
                        .weight(0.42f)
                        .fillMaxHeight()
                        .clip(inspectorShape)
                        .background(visuals.cardSurface)
                        .border(1.5.dp, visuals.cardBorder, inspectorShape)
                        .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (activeTab) {
                    MultiplayerTab.ROOMS -> {
                        val room = rooms.getOrNull(selectedRowIndex)
                        if (room == null) {
                            InspectorEmptyContent(
                                "Selecione uma sala",
                                "Use o D-Pad para navegar ou pressione Y para atualizar as salas ativas.",
                                visuals,
                            )
                        } else {
                            val hasExact = room.id in matchingRoomIds
                            val effectivePing = roomPings[room.id] ?: room.pingMs
                            val (pingText, pingColor) =
                                formatPingBadge(effectivePing, isMeasuringRoomPings && room.id !in roomPings)
                            Column(
                                modifier = Modifier.weight(1f).verticalScroll(inspectorScroll),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    "SALA SELECIONADA",
                                    color = visuals.accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 1.2.sp,
                                )
                                Text(
                                    room.gameName,
                                    color = visuals.textPrimary,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                InspectorKeyValueRow("Anfitrião", room.hostName, visuals = visuals)
                                InspectorKeyValueRow("Núcleo", room.coreName.ifBlank { "Auto" }, visuals = visuals)
                                InspectorKeyValueRow("Região", room.country.uppercase(Locale.ROOT), visuals = visuals)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Acesso estimado",
                                        color = visuals.textMuted,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = pingText,
                                        color = pingColor,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Black,
                                    )
                                }
                                InspectorKeyValueRow(
                                    label = "Estado da ROM",
                                    value = if (hasExact) "Candidata na biblioteca (CRC não verificado)" else "Precisa baixar",
                                    visuals = visuals,
                                    valueColor = if (hasExact) (if (visuals.isLight) Color(0xFF15803D) else Color(0xFF34D399)) else visuals.secondaryAccent,
                                )
                                if (effectivePing != null && effectivePing > 150) {
                                    Surface(
                                        color = if (visuals.isLight) Color(0xFFFEE2E2) else Color(0x337F1D1D),
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.65f)),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            text = "Acesso estimado alto. Este valor não mede jitter nem a latência completa entre jogadores.",
                                            color = if (visuals.isLight) Color(0xFF991B1B) else Color(0xFFFCA5A5),
                                            fontSize = 11.5.sp,
                                            lineHeight = 16.sp,
                                            modifier = Modifier.padding(10.dp),
                                        )
                                    }
                                }
                                Text(
                                    text =
                                        if (hasExact) {
                                            if (room.isLan) {
                                                "Sala encontrada na sua rede local (${room.ip}:${room.port}). Pressione A para entrar como Jogador 2."
                                            } else {
                                                "ROM localizada na sua biblioteca. Pressione A para conectar à sala."
                                            }
                                        } else {
                                            "Você ainda não possui esta ROM. Pressione A para baixar do catálogo para a pasta global."
                                        },
                                    color = visuals.textSecondary,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                )
                            }
                            ConsolePrimaryActionButton(
                                label = if (hasExact) "ENTRAR NA SALA" else "BAIXAR VERSÃO",
                                visuals = visuals,
                                onClick = { onConfirmRoom(room) },
                            )
                        }
                    }

                    MultiplayerTab.CREATE -> {
                        val game = localGames.getOrNull(selectedRowIndex)
                        if (game == null) {
                            InspectorEmptyContent(
                                "Jogos locais",
                                "Escolha um jogo da biblioteca para hospedar uma partida.",
                                visuals,
                            )
                        } else {
                            val isPpsspp = activeServer.isPpssppPreset()
                            val noSavestate = isNoSavestateSystem(game.systemId)
                            val optionsSummary =
                                buildList {
                                    if (!isPpsspp) add("Máx ${createMaxPlayers}J")
                                    if (createRoomPassword.isNotBlank()) add("Com senha")
                                    if (isPpsspp && createPpssppBuiltinServer) add("Servidor Ad-Hoc interno")
                                }.joinToString(" • ").ifBlank { "Padrão" }
                            Column(
                                modifier = Modifier.weight(1f).verticalScroll(inspectorScroll),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    "JOGO DA BIBLIOTECA",
                                    color = visuals.accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 1.2.sp,
                                )
                                Text(
                                    game.title,
                                    color = visuals.textPrimary,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                InspectorKeyValueRow("Console", game.systemId.uppercase(Locale.ROOT), visuals = visuals)
                                InspectorKeyValueRow("Arquivo", game.fileName, visuals = visuals)
                                InspectorKeyValueRow("Servidor", activeServer.displayName, visuals = visuals, valueColor = visuals.secondaryAccent)
                                InspectorKeyValueRow("Opções", optionsSummary, visuals = visuals)
                                InspectorKeyValueRow(
                                    label = "Netplay",
                                    value = if (noSavestate) "SEM SAVESTATE" else "SUPORTE A VERIFICAR",
                                    visuals = visuals,
                                    valueColor = if (noSavestate) (if (visuals.isLight) Color(0xFFB45309) else Color(0xFFFBBF24)) else (if (visuals.isLight) Color(0xFF15803D) else Color(0xFF34D399)),
                                )
                                if (noSavestate) {
                                    Text(
                                        text = "Este sistema não sincroniza savestate em Netplay.",
                                        color = if (visuals.isLight) Color(0xFFB45309) else Color(0xFFFCD34D),
                                        fontSize = 11.5.sp,
                                        lineHeight = 16.sp,
                                    )
                                }
                            }
                            ConsolePrimaryActionButton(
                                label = if (activeServer == MultiplayerServerPreset.DIRECT_IP && directHost.isNotBlank()) "CONECTAR COM ESTA ROM" else "CRIAR SALA (HOST P1)",
                                visuals = visuals,
                                onClick = { onConfirmCreate(game) },
                            )
                        }
                    }

                    MultiplayerTab.SERVER_SETTINGS -> {
                        val preset = selectedPreset
                        Column(
                            modifier = Modifier.weight(1f).verticalScroll(inspectorScroll),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                "SERVIDOR DE PARTIDAS",
                                color = visuals.accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 1.2.sp,
                            )
                            Text(
                                preset.displayName,
                                color = visuals.textPrimary,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Black,
                            )
                            Text(preset.subtitle, color = visuals.textSecondary, fontSize = 12.5.sp, lineHeight = 18.sp)
                            if (preset.relayHost.isNotBlank()) {
                                val (presetPingText, presetPingColor) =
                                    formatPingBadge(
                                        presetPings[preset.id],
                                        isMeasuringPresetPings && preset.id !in presetPings,
                                    )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Acesso TCP estimado",
                                        color = visuals.textMuted,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = presetPingText,
                                        color = presetPingColor,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Black,
                                    )
                                }
                            }
                            if (preset == MultiplayerServerPreset.DIRECT_IP) {
                                val savedAddr =
                                    if (directHost.isNotBlank()) {
                                        "$directHost:$directPort"
                                    } else {
                                        "Vazio (hospedar na porta $directPort)"
                                    }
                                Surface(
                                    color = visuals.surfaceBg.copy(alpha = 0.85f),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, visuals.accent.copy(alpha = 0.55f)),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Text(
                                            text = "ENDEREÇO SALVO (PRESSIONE X PARA EDITAR)",
                                            color = visuals.accent,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Black,
                                        )
                                        Text(
                                            text = savedAddr,
                                            color = visuals.textPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    text =
                                        if (preset == MultiplayerServerPreset.DEFAULT) {
                                            "Servidor padrão ativo. Salas da rede local (LAN) também aparecem automaticamente."
                                        } else {
                                            "Pressione Y a qualquer momento para restaurar o servidor padrão."
                                        },
                                    color = visuals.textMuted,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                )
                            }
                        }
                        ConsolePrimaryActionButton(
                            label = if (preset == activeServer) "SERVIDOR ATIVO" else "USAR ESTE SERVIDOR",
                            visuals = visuals,
                            onClick = { onActivateServer(preset) },
                        )
                    }
                }
            }
        }

        // Console Dashboard Footer Hint Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
        ) {
            val hints = listOf(
                GamepadGlyph.L1_R1 to "Abas",
                GamepadGlyph.DPAD_UD to "Lista",
                GamepadGlyph.A to "Confirmar · Segure OK: ações",
                GamepadGlyph.START to "Apelido",
                GamepadGlyph.B to "Voltar",
            )
            GamepadHintBar(
                hints = hints,
                textColor = visuals.textPrimary,
                containerColor = visuals.cardSurface,
                borderColor = visuals.cardBorder,
            )
        }
    }
}

@Composable
private fun ConsoleShortcutChip(
    glyph: GamepadGlyph,
    label: String,
    highlighted: Boolean,
    visuals: HubThemeVisuals,
    onClick: () -> Unit,
) {
    // Pure console shortcut indicator (clickable on touch, never steals D-Pad / Left Analog focus)
    Surface(
        color = if (highlighted) visuals.accent.copy(alpha = if (visuals.isLight) 0.16f else 0.22f) else visuals.cardSurface,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, if (highlighted) visuals.accent else visuals.cardBorder),
        modifier = Modifier.focusProperties { canFocus = false }.clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            GamepadButtonIcon(glyph = glyph, size = 13.dp)
            Text(
                text = label,
                color = if (highlighted) visuals.accent else visuals.textPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun InspectorKeyValueRow(
    label: String,
    value: String,
    visuals: HubThemeVisuals,
    valueColor: Color = visuals.textPrimary,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = visuals.textMuted,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = value,
            color = valueColor,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// =================================================================================================
// 2. MODO MOBILE (PORTRAIT TOUCH-FIRST LAYOUT WITH BOTTOM NAV BAR)
// =================================================================================================

@Composable
private fun MultiplayerMobileTouchLayout(
    visuals: HubThemeVisuals,
    activeTab: MultiplayerTab,
    activeServer: MultiplayerServerPreset,
    playerDisplayName: String,
    rooms: List<MultiplayerRoom>,
    totalRoomsCount: Int,
    matchingRoomIds: Set<String>,
    roomPings: Map<String, Int?>,
    isMeasuringRoomPings: Boolean,
    presetPings: Map<String, Int?>,
    isMeasuringPresetPings: Boolean,
    sortByLowestPing: Boolean,
    availableRoomConsoles: List<String>,
    roomQuickFilter: RoomQuickFilter,
    roomConsoleFilter: String?,
    roomSearchQuery: String,
    localGames: List<Game>,
    totalLocalGamesCount: Int,
    availableCreateConsoles: List<String>,
    createConsoleFilter: String?,
    createSearchQuery: String,
    createRoomPassword: String,
    createMaxPlayers: Int,
    createPpssppBuiltinServer: Boolean,
    isLoadingRooms: Boolean,
    roomError: String?,
    listState: LazyListState,
    onBack: () -> Unit,
    onChangeTab: (MultiplayerTab) -> Unit,
    onOpenActions: () -> Unit,
    onToggleSortByLowestPing: () -> Unit,
    onChangeRoomQuickFilter: (RoomQuickFilter) -> Unit,
    onChangeRoomConsoleFilter: (String?) -> Unit,
    onChangeRoomSearchQuery: (String) -> Unit,
    onChangeCreateConsoleFilter: (String?) -> Unit,
    onChangeCreateSearchQuery: (String) -> Unit,
    onOpenCreateOptions: () -> Unit,
    onOpenNicknameModal: () -> Unit,
    onInspectRoom: () -> Unit,
    onConfirmRoom: (MultiplayerRoom) -> Unit,
    onConfirmCreate: (Game) -> Unit,
    onActivateServer: (MultiplayerServerPreset) -> Unit,
    onOpenDirectIpModal: () -> Unit,
    onRestoreDefaults: () -> Unit,
    onRefreshRooms: () -> Unit,
    onOpenServerChat: () -> Unit,
    onSelectCreateProtocol: (MultiplayerProtocol) -> Unit,
) {
    var expandedRoomId by rememberSaveable(activeServer) { mutableStateOf<String?>(null) }
    var showFilters by rememberSaveable { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HubDashboardHeader(
                visuals = visuals,
                title = "Multiplayer",
                subtitle = "Salas online e rede local (LAN)",
                activeModule = HubModule.MULTIPLAYER,
                onBack = onBack,
                compact = true,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = activeServer.displayName,
                    color = visuals.accent,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                NicknamePill(
                    nickname = playerDisplayName,
                    visuals = visuals,
                    onClick = onOpenNicknameModal,
                )
            }
        }

        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModalActionButton("Ações", false, accent = visuals.accent, visuals = visuals, onClick = onOpenActions)
        }

        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                when (activeTab) {
                    MultiplayerTab.ROOMS -> "1. Escolha uma sala · 2. Confira os detalhes · 3. Entre"
                    MultiplayerTab.CREATE -> if (activeServer == MultiplayerServerPreset.DIRECT_IP) "Escolha a ROM local para a conexão por IP" else "Escolha um jogo local para hospedar uma sala"
                    MultiplayerTab.SERVER_SETTINGS -> "Escolha o diretório de salas ou conecte por IP"
                }, color = visuals.textSecondary, fontSize = 11.sp,
            )
            when (activeTab) {
                MultiplayerTab.ROOMS -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CompactSearchField(
                            value = roomSearchQuery,
                            placeholder = "Buscar sala ou jogo...",
                            visuals = visuals,
                            onValueChange = onChangeRoomSearchQuery,
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            color = visuals.cardSurface,
                            shape = RoundedCornerShape(visuals.cornerRadiusDp.coerceIn(6, 14).dp),
                            border = BorderStroke(1.dp, visuals.secondaryAccent.copy(alpha = 0.7f)),
                            modifier = Modifier.multiplayerGamepadActivation { if (!isLoadingRooms) onRefreshRooms() }.clickable(enabled = !isLoadingRooms, onClick = onRefreshRooms),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Atualizar",
                                    tint = visuals.accent,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = "Atualizar",
                                    color = visuals.textPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }

                    if (totalRoomsCount > 0) {
                        FilterChipPill(
                            label = if (showFilters) "Ocultar filtros" else "Filtros · ${roomQuickFilter.label} · ${roomConsoleFilter?.uppercase(Locale.ROOT) ?: "Todos os consoles"}",
                            selected = showFilters || roomQuickFilter != RoomQuickFilter.ALL || roomConsoleFilter != null,
                            visuals = visuals, onClick = { showFilters = !showFilters },
                        )
                        if (showFilters) {
                        RoomFilterChipsRow(
                            quickFilter = roomQuickFilter,
                            sortByLowestPing = sortByLowestPing,
                            consoleFilter = roomConsoleFilter,
                            availableConsoles = availableRoomConsoles,
                            visuals = visuals,
                            onSelectQuickFilter = onChangeRoomQuickFilter,
                            onToggleSortByLowestPing = onToggleSortByLowestPing,
                            onSelectConsoleFilter = onChangeRoomConsoleFilter,
                        )
                        }
                    }

                    if (isLoadingRooms && rooms.isEmpty()) {
                        com.swordfish.lemuroid.app.shared.ui.PixelLoadingScreen("Buscando salas online…")
                    } else if (rooms.isEmpty()) {
                        EmptyRoomsNotice(
                            roomError =
                                if (totalRoomsCount > 0) {
                                    "Nenhuma sala corresponde aos filtros atuais."
                                } else {
                                    roomError
                                },
                            activeServer = activeServer,
                            visuals = visuals,
                            onRefresh = onRefreshRooms,
                        )
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 12.dp),
                        ) {
                            itemsIndexed(rooms, key = { _, r -> r.id }) { _, room ->
                                val hasExact = room.id in matchingRoomIds
                                val effectivePing = roomPings[room.id] ?: room.pingMs
                                val (pingText, pingColor) =
                                    formatPingBadge(effectivePing, isMeasuringRoomPings && room.id !in roomPings)
                                val badges = remember(room, hasExact, visuals) { roomBadgesFor(room, hasExact, visuals) }
                                MobileTouchCard(
                                    icon = if (hasExact) Icons.Default.CheckCircle else Icons.Default.CloudDownload,
                                    iconTint = if (hasExact) (if (visuals.isLight) Color(0xFF15803D) else Color(0xFF34D399)) else visuals.secondaryAccent,
                                    title = room.gameName,
                                    subtitle = "Host: ${room.hostName} • ${room.coreName}",
                                    badges = badges,
                                    pingText = pingText,
                                    pingColor = pingColor,
                                    actionLabel = if (expandedRoomId == room.id) "Ocultar" else "Detalhes",
                                    accent = if (hasExact) visuals.accent else visuals.secondaryAccent,
                                    surface = visuals.cardSurface,
                                    visuals = visuals,
                                    onClick = { onInspectRoom(); expandedRoomId = if (expandedRoomId == room.id) null else room.id },
                                )
                                if (expandedRoomId == room.id) {
                                    Surface(color = visuals.cardSurface, shape = RoundedCornerShape(visuals.cornerRadiusDp.coerceIn(6, 16).dp), border = BorderStroke(1.dp, visuals.accent)) {
                                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(room.gameName, color = visuals.textPrimary, fontWeight = FontWeight.Bold)
                                            Text("Anfitrião: ${room.hostName}\nNúcleo: ${room.coreName} ${room.coreVersion}\n${if (hasExact) "ROM candidata na biblioteca; compatibilidade conferida ao conectar." else "A ROM da sala precisa estar na biblioteca."}", color = visuals.textSecondary, fontSize = 12.sp)
                                            ModalActionButton(if (hasExact) "Entrar nesta sala" else "Ver ROM para baixar", true, accent = visuals.accent, visuals = visuals, onClick = { onConfirmRoom(room) })
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                MultiplayerTab.CREATE -> {
                    val activeCreateProto =
                        when {
                            activeServer.isKailleraPreset() -> MultiplayerProtocol.KAILLERA
                            activeServer.isPpssppPreset() -> MultiplayerProtocol.PPSSPP_ADHOC
                            else -> MultiplayerProtocol.RETROARCH
                        }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            MultiplayerProtocol.RETROARCH to "RetroArch",
                            MultiplayerProtocol.KAILLERA to "Kaillera",
                            MultiplayerProtocol.PPSSPP_ADHOC to "PSP",
                        ).forEach { (proto, label) ->
                            val selected = proto == activeCreateProto
                            Surface(
                                color = if (selected) visuals.accent else visuals.cardSurface,
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, if (selected) visuals.accent else visuals.cardBorder),
                                modifier = Modifier.weight(1f).clickable { onSelectCreateProtocol(proto) },
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(vertical = 7.dp),
                                ) {
                                    Text(
                                        text = label,
                                        color = if (selected) visuals.accentContrast else visuals.textPrimary,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Black,
                                    )
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CompactSearchField(
                            value = createSearchQuery,
                            placeholder = "Buscar jogo local...",
                            visuals = visuals,
                            onValueChange = onChangeCreateSearchQuery,
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            color = visuals.cardSurface,
                            shape = RoundedCornerShape(visuals.cornerRadiusDp.coerceIn(6, 14).dp),
                            border = BorderStroke(1.dp, visuals.accent.copy(alpha = 0.7f)),
                            modifier = Modifier.multiplayerGamepadActivation(onOpenCreateOptions).clickable(onClick = onOpenCreateOptions),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = "Opções da sala",
                                    tint = visuals.accent,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text =
                                        if (createRoomPassword.isNotBlank() || createPpssppBuiltinServer || createMaxPlayers != 4) {
                                            "Opções*"
                                        } else {
                                            "Opções"
                                        },
                                    color = visuals.textPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }

                    if (totalLocalGamesCount > 0) {
                        ConsoleFilterChipsRow(
                            consoleFilter = createConsoleFilter,
                            availableConsoles = availableCreateConsoles,
                            visuals = visuals,
                            onSelectConsoleFilter = onChangeCreateConsoleFilter,
                        )
                    }

                    if (localGames.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text =
                                    if (totalLocalGamesCount > 0) {
                                        "Nenhum jogo encontrado para o filtro."
                                    } else {
                                        "Nenhum jogo na pasta global. Baixe jogos na Locadora."
                                    },
                                color = visuals.textSecondary,
                                fontSize = 13.sp,
                            )
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 12.dp),
                        ) {
                            itemsIndexed(localGames, key = { _, g -> g.id }) { _, game ->
                                val badges = remember(game.systemId) { listOf(createCompatibilityBadge(game.systemId)) }
                                MobileTouchCard(
                                    icon = Icons.Default.SportsEsports,
                                    iconTint = visuals.accent,
                                    title = game.title,
                                    subtitle = "${game.systemId.uppercase(Locale.ROOT)} • ${game.fileName}",
                                    badges = badges,
                                    actionLabel = if (activeServer == MultiplayerServerPreset.DIRECT_IP) "Selecionar ROM" else "Criar sala",
                                    accent = visuals.accent,
                                    surface = visuals.cardSurface,
                                    visuals = visuals,
                                    onClick = { onConfirmCreate(game) },
                                )
                            }
                        }
                    }
                }

                MultiplayerTab.SERVER_SETTINGS -> {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        MultiplayerServerPreset.entries.forEachIndexed { idx, preset ->
                            val isSelected = preset == activeServer
                            val groupTitle = serverGroupTitle(preset)
                            val prevGroup =
                                if (idx > 0) serverGroupTitle(MultiplayerServerPreset.entries[idx - 1]) else null
                            if (groupTitle != prevGroup) {
                                Text(
                                    text = groupTitle,
                                    color = visuals.accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 0.8.sp,
                                    modifier =
                                        Modifier.padding(
                                            top = if (idx == 0) 2.dp else 10.dp,
                                            start = 2.dp,
                                        ),
                                )
                            }
                            val (presetPingText, presetPingColor) =
                                if (preset.relayHost.isNotBlank()) {
                                    formatPingBadge(
                                        presetPings[preset.id],
                                        isMeasuringPresetPings && preset.id !in presetPings,
                                    )
                                } else {
                                    null to visuals.textMuted
                                }
                            MobileTouchCard(
                                icon = Icons.Default.Dns,
                                iconTint = if (isSelected) visuals.accent else visuals.textMuted,
                                title = preset.displayName,
                                subtitle = preset.subtitle,
                                badges = emptyList(),
                                pingText = presetPingText,
                                pingColor = presetPingColor,
                                actionLabel = if (isSelected) "Ativo" else "Usar",
                                accent = visuals.accent,
                                surface =
                                    if (isSelected) {
                                        visuals.accent.copy(alpha = if (visuals.isLight) 0.14f else 0.22f)
                                    } else {
                                        visuals.cardSurface
                                    },
                                visuals = visuals,
                                onClick = { onActivateServer(preset) },
                            )
                        }

                        Surface(
                            color = visuals.secondaryAccent.copy(alpha = if (visuals.isLight) 0.14f else 0.22f),
                            shape = RoundedCornerShape(visuals.cornerRadiusDp.coerceIn(6, 16).dp),
                            border = BorderStroke(1.2.dp, visuals.secondaryAccent),
                            modifier =
                                Modifier.fillMaxWidth().padding(
                                    bottom = 6.dp,
                                ).multiplayerGamepadActivation(onRestoreDefaults).clickable(onClick = onRestoreDefaults),
                        ) {
                            Row(
                                modifier = Modifier.padding(vertical = 13.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Default.Restore,
                                    null,
                                    tint = visuals.secondaryAccent,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    "Restaurar Servidor Padrão",
                                    color = visuals.textPrimary,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.sp,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Mobile Bottom Navigation Bar (Touch-Native)
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(if (visuals.isLight) visuals.cardSurface else Color(0xEE0A0E16))
                    .border(width = 0.5.dp, color = visuals.cardBorder)
                    .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            MultiplayerTab.entries.forEach { tab ->
                val selected = tab == activeTab
                Column(
                    modifier =
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) visuals.accent.copy(alpha = 0.18f) else Color.Transparent)
                            .multiplayerGamepadActivation { onChangeTab(tab) }.clickable { onChangeTab(tab) }
                            .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = if (selected) visuals.accent else visuals.textMuted,
                        modifier = Modifier.size(21.dp),
                    )
                    Text(
                        text = tab.label,
                        color = if (selected) visuals.accent else visuals.textMuted,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                    )
                }
            }
        }
    }
}

// =================================================================================================
// SHARED BUILDING BLOCKS
// =================================================================================================

private fun roomBadgesFor(
    room: MultiplayerRoom,
    hasExact: Boolean,
    visuals: HubThemeVisuals,
): List<BadgeSpec> =
    buildList {
        if (room.isLan) {
            add(BadgeSpec("REDE LOCAL", Color(0xFF1E3A8A), Color(0xFFBFDBFE)))
        }
        if (room.hasPassword) {
            add(BadgeSpec("SENHA", Color(0xFF78350F), Color(0xFFFDE68A)))
        }
        if (hasExact) {
            add(BadgeSpec("ROM LOCAL", Color(0xFF065F46), Color(0xFFA7F3D0)))
        } else {
            add(BadgeSpec("BAIXAR", visuals.secondaryAccent.copy(alpha = 0.22f), visuals.secondaryAccent))
        }
    }

private fun createCompatibilityBadge(systemId: String): BadgeSpec =
    if (isNoSavestateSystem(systemId)) {
        BadgeSpec("SEM SAVESTATE", Color(0xFF78350F), Color(0xFFFDE68A))
    } else {
        BadgeSpec("SUPORTE A VERIFICAR", Color(0xFF065F46), Color(0xFFA7F3D0))
    }

@Composable
private fun NicknamePill(
    nickname: String,
    visuals: HubThemeVisuals,
    onClick: () -> Unit,
) {
    Surface(
        color = visuals.cardSurface,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, visuals.accent.copy(alpha = 0.65f)),
        modifier = Modifier.multiplayerGamepadActivation(onClick).clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Person,
                contentDescription = "Alterar apelido",
                tint = visuals.accent,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = nickname,
                color = visuals.textPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RoomFilterChipsRow(
    quickFilter: RoomQuickFilter,
    sortByLowestPing: Boolean,
    consoleFilter: String?,
    availableConsoles: List<String>,
    visuals: HubThemeVisuals,
    onSelectQuickFilter: (RoomQuickFilter) -> Unit,
    onToggleSortByLowestPing: () -> Unit,
    onSelectConsoleFilter: (String?) -> Unit,
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(RoomQuickFilter.entries, key = { it.name }) { filter ->
            val selected = quickFilter == filter && consoleFilter == null
            FilterChipPill(
                label = filter.label,
                selected = selected || (quickFilter == filter && filter != RoomQuickFilter.ALL),
                visuals = visuals,
                onClick = {
                    onSelectQuickFilter(filter)
                    if (filter == RoomQuickFilter.ALL) {
                        onSelectConsoleFilter(null)
                    }
                },
            )
        }
        item(key = "sort_lowest_ping") {
            FilterChipPill(
                label = "Menor Ping",
                selected = sortByLowestPing,
                visuals = visuals,
                onClick = onToggleSortByLowestPing,
            )
        }
        items(availableConsoles, key = { "room_console_$it" }) { consoleId ->
            val selected = consoleFilter.equals(consoleId, ignoreCase = true)
            FilterChipPill(
                label = consoleId.uppercase(Locale.ROOT),
                selected = selected,
                visuals = visuals,
                onClick = {
                    onSelectConsoleFilter(if (selected) null else consoleId)
                },
            )
        }
    }
}

@Composable
private fun ConsoleFilterChipsRow(
    consoleFilter: String?,
    availableConsoles: List<String>,
    visuals: HubThemeVisuals,
    onSelectConsoleFilter: (String?) -> Unit,
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item(key = "create_console_all") {
            FilterChipPill(
                label = "Todos",
                selected = consoleFilter == null,
                visuals = visuals,
                onClick = { onSelectConsoleFilter(null) },
            )
        }
        items(availableConsoles, key = { "create_console_$it" }) { consoleId ->
            val selected = consoleFilter.equals(consoleId, ignoreCase = true)
            FilterChipPill(
                label = consoleId.uppercase(Locale.ROOT),
                selected = selected,
                visuals = visuals,
                onClick = {
                    onSelectConsoleFilter(if (selected) null else consoleId)
                },
            )
        }
    }
}

@Composable
private fun FilterChipPill(
    label: String,
    selected: Boolean,
    visuals: HubThemeVisuals,
    onClick: () -> Unit,
) {
    Surface(
        color = if (selected) visuals.accent else visuals.cardSurface,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, if (selected) (if (visuals.isLight) visuals.accent else Color.White) else visuals.cardBorder),
        modifier = Modifier.multiplayerGamepadActivation(onClick).clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            color = if (selected) visuals.accentContrast else visuals.textPrimary,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun CompactSearchField(
    value: String,
    placeholder: String,
    visuals: HubThemeVisuals,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text(placeholder, fontSize = 12.sp, color = visuals.textMuted) },
        leadingIcon = {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = visuals.accent,
                modifier = Modifier.size(16.dp),
            )
        },
        singleLine = true,
        colors = multiplayerTextFieldColors(visuals),
        modifier = modifier,
    )
}

@Composable
private fun multiplayerTextFieldColors(visuals: HubThemeVisuals) =
    OutlinedTextFieldDefaults.colors(
        focusedTextColor = visuals.textPrimary,
        unfocusedTextColor = visuals.textPrimary,
        focusedBorderColor = visuals.accent,
        unfocusedBorderColor = visuals.cardBorder,
        focusedLabelColor = visuals.accent,
        unfocusedLabelColor = visuals.textMuted,
    )

@Composable
private fun ConsoleListRow(
    title: String,
    subtitle: String,
    badges: List<BadgeSpec>,
    pingText: String? = null,
    pingColor: Color = Color(0xFF94A3B8),
    isSelected: Boolean,
    visuals: HubThemeVisuals,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(visuals.cornerRadiusDp.coerceIn(4, 14).dp)
    val focusOutline = if (visuals.isLight) visuals.accent else Color.White
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .onFocusChanged { if (it.isFocused) onFocused() }
                .multiplayerFocusOutline(focusOutline)
                .clip(shape)
                .background(
                    if (isSelected) visuals.accent.copy(alpha = if (visuals.isLight) 0.16f else 0.24f) else visuals.cardSurface,
                )
                .border(
                    width = if (isSelected) 2.dp else 1.dp,
                    color = if (isSelected) visuals.accent else visuals.cardBorder,
                    shape = shape,
                )
                .multiplayerGamepadActivation(onClick).clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .width(4.dp)
                    .height(28.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (isSelected) visuals.accent else Color.Transparent),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                color = visuals.textPrimary,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                color = visuals.textSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (pingText != null || badges.isNotEmpty()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (pingText != null) {
                    Surface(
                        color = pingColor.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(0.75.dp, pingColor.copy(alpha = 0.6f)),
                    ) {
                        Text(
                            text = pingText,
                            color = pingColor,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Black,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        )
                    }
                }
                badges.forEach { badge ->
                    Surface(
                        color = badge.bgColor,
                        shape = RoundedCornerShape(50),
                    ) {
                        Text(
                            text = badge.text,
                            color = badge.textColor,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Black,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MobileTouchCard(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    badges: List<BadgeSpec>,
    pingText: String? = null,
    pingColor: Color = Color(0xFF94A3B8),
    actionLabel: String,
    accent: Color,
    surface: Color,
    visuals: HubThemeVisuals,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(visuals.cornerRadiusDp.coerceIn(4, 18).dp)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(surface)
                .border(1.dp, visuals.cardBorder, shape)
                .multiplayerGamepadActivation(onClick).clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, tint = iconTint, modifier = Modifier.size(24.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                title,
                color = visuals.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                color = visuals.textSecondary,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (pingText != null || badges.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (pingText != null) {
                        Surface(
                            color = pingColor.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(0.75.dp, pingColor.copy(alpha = 0.6f)),
                        ) {
                            Text(
                                text = pingText,
                                color = pingColor,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Black,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    badges.forEach { badge ->
                        Surface(
                            color = badge.bgColor,
                            shape = RoundedCornerShape(50),
                        ) {
                            Text(
                                text = badge.text,
                                color = badge.textColor,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Black,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }
        Surface(
            color = accent.copy(alpha = if (visuals.isLight) 0.16f else 0.22f),
            shape = RoundedCornerShape(visuals.cornerRadiusDp.coerceIn(4, 12).dp),
            border = BorderStroke(1.dp, accent),
        ) {
            Text(
                text = actionLabel,
                color = if (visuals.isLight) visuals.textPrimary else Color.White,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
            )
        }
    }
}

@Composable
private fun ConsolePrimaryActionButton(
    label: String,
    visuals: HubThemeVisuals,
    onClick: () -> Unit,
) {
    // Triggered by pressing A on the selected list item (or touch); never steals D-Pad / Left Analog focus
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = if (LocalMultiplayerConsole.current) 32.dp else 48.dp)
                .focusProperties { canFocus = false }
                .clip(RoundedCornerShape(visuals.cornerRadiusDp.coerceIn(4, 14).dp))
                .background(visuals.accent)
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GamepadButtonIcon(glyph = GamepadGlyph.A, size = 19.dp)
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            label,
            color = visuals.accentContrast,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.8.sp,
        )
    }
}

@Composable
private fun InspectorEmptyContent(
    title: String,
    body: String,
    visuals: HubThemeVisuals,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title.uppercase(Locale.ROOT), color = visuals.accent, fontSize = 12.sp, fontWeight = FontWeight.Black)
        Text(body, color = visuals.textSecondary, fontSize = 13.sp, lineHeight = 18.sp)
    }
}

@Composable
private fun EmptyRoomsNotice(
    roomError: String?,
    activeServer: MultiplayerServerPreset,
    visuals: HubThemeVisuals,
    onRefresh: () -> Unit,
    focusableButton: Boolean = true,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = roomError ?: "Nenhuma sala ativa encontrada em ${activeServer.displayName}.",
            color = visuals.textSecondary,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Surface(
            color = visuals.accent.copy(alpha = if (visuals.isLight) 0.16f else 0.22f),
            shape = RoundedCornerShape(visuals.cornerRadiusDp.coerceIn(6, 14).dp),
            border = BorderStroke(1.dp, visuals.accent),
            modifier =
                if (focusableButton) {
                    Modifier.multiplayerFocusOutline(visuals.accent).multiplayerGamepadActivation(onRefresh).clickable(onClick = onRefresh)
                } else {
                    Modifier.nonFocusable().clickable(onClick = onRefresh)
                },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Default.Refresh, null, tint = visuals.accent, modifier = Modifier.size(16.dp))
                Text("Atualizar Salas", color = visuals.textPrimary, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
            }
        }
    }
}

@Composable
private fun MultiplayerStatusAndProgress(
    statusBanner: String?,
    downloadProgress: RomDownloadProgress?,
    visuals: HubThemeVisuals,
    onDismissNotice: () -> Unit,
) {
    val bannerBg = if (visuals.isLight) visuals.cardSurface else Color(0xEB0D1320)
    val bannerShape = RoundedCornerShape(visuals.cornerRadiusDp.coerceIn(6, 16).dp)
    if (!statusBanner.isNullOrBlank()) {
        Surface(
            color = bannerBg,
            shape = bannerShape,
            border = BorderStroke(1.3.dp, visuals.accent.copy(alpha = 0.85f)),
            modifier = Modifier.fillMaxWidth().clickable(onClick = onDismissNotice),
        ) {
            Text(
                text = "$statusBanner  ·  Toque para fechar / Menu → Limpar aviso",
                color = visuals.textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }

    downloadProgress?.let { prog ->
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(bannerShape)
                    .background(bannerBg)
                    .border(1.5.dp, visuals.accent, bannerShape)
                    .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = "${prog.status} ${prog.filename}",
                    color = visuals.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = if (prog.totalBytes > 0L) "${prog.percent}%" else "...",
                    color = visuals.accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Black,
                )
            }
            if (prog.totalBytes > 0L) {
                LinearProgressIndicator(
                    progress = { prog.percent / 100f },
                    color = visuals.accent,
                    trackColor = visuals.textPrimary.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)),
                )
            } else {
                LinearProgressIndicator(
                    color = visuals.accent,
                    trackColor = visuals.textPrimary.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)),
                )
            }
        }
    }
}

private fun serverGroupTitle(preset: MultiplayerServerPreset): String =
    when (preset) {
        MultiplayerServerPreset.DEFAULT_SAO_PAULO,
        MultiplayerServerPreset.RETROARCH_SOUTH_AMERICA_ALL,
        MultiplayerServerPreset.SECONDARY_USA,
        MultiplayerServerPreset.SECONDARY_EUROPE,
        MultiplayerServerPreset.SECONDARY_ASIA,
        MultiplayerServerPreset.GLOBAL_ALL,
        -> "REDE RETROARCH (NETPLAY PÚBLICO)"

        MultiplayerServerPreset.KAILLERA_SOUTH_AMERICA,
        MultiplayerServerPreset.KAILLERA_PUBLIC,
        MultiplayerServerPreset.KAILLERA_EUROPE,
        MultiplayerServerPreset.KAILLERA_ASIA,
        MultiplayerServerPreset.KAILLERA_ALL,
        -> "REDE KAILLERA / EMULINKER (UDP PÚBLICO)"

        MultiplayerServerPreset.PPSSPP_EAHUB,
        MultiplayerServerPreset.PPSSPP_MGN,
        MultiplayerServerPreset.PPSSPP_BRASIL,
        MultiplayerServerPreset.PPSSPP_SPRAWL_BRASIL,
        MultiplayerServerPreset.PPSSPP_NT_ARENA_BRASIL,
        MultiplayerServerPreset.PPSSPP_SOCOM,
        MultiplayerServerPreset.PPSSPP_PSI_HATE,
        MultiplayerServerPreset.PPSSPP_ARENA_ANYWHERE,
        MultiplayerServerPreset.PPSSPP_GAMES_NEXUS,
        -> "REDE PSP AD-HOC (PPSSPP PÚBLICO)"

        MultiplayerServerPreset.DIRECT_IP,
        MultiplayerServerPreset.LOCAL_LAN,
        -> "REDE PRIVADA & LOCAL"
    }

// =================================================================================================
// D-PAD / TV & MOBILE MODALS
// =================================================================================================

@Composable
private fun Modifier.multiplayerGamepadActivation(onClick: () -> Unit): Modifier {
    val press = remember { BackKeyPressTracker() }
    return onFocusChanged { if (!it.isFocused) press.reset() }.onPreviewKeyEvent { event ->
        val code = event.nativeKeyEvent.keyCode
        if (code !in setOf(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)) return@onPreviewKeyEvent false
        if (event.type == KeyEventType.KeyDown) press.down(code, event.nativeKeyEvent.repeatCount, event.nativeKeyEvent.downTime)
        if (event.type == KeyEventType.KeyUp && press.up(code, event.nativeKeyEvent.isCanceled, event.nativeKeyEvent.downTime)) onClick()
        true
    }
}

@Composable
private fun Modifier.multiplayerFocusOutline(color: Color): Modifier {
    var focused by remember { mutableStateOf(false) }
    return onFocusChanged { focused = it.isFocused }
        .border(if (focused) 2.dp else 0.dp, if (focused) color else Color.Transparent, RoundedCornerShape(10.dp))
}

@Composable
private fun MultiplayerNavigationMenu(
    visuals: HubThemeVisuals,
    onRooms: () -> Unit,
    onCreate: () -> Unit,
    onServers: () -> Unit,
    onDirect: () -> Unit,
    onNickname: () -> Unit,
    extraActions: List<Pair<String, () -> Unit>>,
    onDismiss: () -> Unit,
) {
    val first = remember { FocusRequester() }
    val dialogShape = RoundedCornerShape(visuals.cornerRadiusDp.coerceIn(6, 20).dp)
    LaunchedEffect(Unit) { first.requestFocus() }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = if (visuals.isLight) visuals.surfaceBg else Color(0xFF101827),
            shape = dialogShape,
            border = BorderStroke(1.2.dp, visuals.cardBorder),
        ) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp).modalDismissKeyHandler(onDismiss), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Multiplayer · Navegar", color = visuals.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                ModalActionButton("Ver salas", true, accent = visuals.accent, visuals = visuals, focusRequester = first, onClick = onRooms)
                ModalActionButton("Criar uma sala", false, accent = visuals.accent, visuals = visuals, onClick = onCreate)
                ModalActionButton("Trocar servidor", false, accent = visuals.accent, visuals = visuals, onClick = onServers)
                ModalActionButton("Conectar por IP", false, accent = visuals.accent, visuals = visuals, onClick = onDirect)
                ModalActionButton("Alterar apelido", false, accent = visuals.accent, visuals = visuals, onClick = onNickname)
                extraActions.forEach { (label, action) ->
                    ModalActionButton(label, false, accent = visuals.accent, visuals = visuals, onClick = action)
                }
                ModalActionButton("Fechar", false, accent = visuals.accent, visuals = visuals, onClick = onDismiss)
            }
        }
    }
}

@Composable
internal fun ModalActionButton(
    label: String,
    primary: Boolean,
    enabled: Boolean = true,
    accent: Color,
    visuals: HubThemeVisuals? = null,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    val compact = LocalMultiplayerConsole.current
    val isLight = visuals?.isLight == true
    val secondaryText = visuals?.textSecondary ?: Color(0xFFCBD5E1)
    if (compact && listOf("FECHAR", "CANCELAR").any { label.equals(it, ignoreCase = true) }) {
        Text("B  Voltar", color = secondaryText, fontSize = 11.sp,
            modifier = Modifier.then(if (focusRequester != null) Modifier.focusRequester(focusRequester).focusable() else Modifier).padding(4.dp))
        return
    }
    var focused by remember { mutableStateOf(false) }
    val press = remember { BackKeyPressTracker() }
    val btnShape = RoundedCornerShape((visuals?.cornerRadiusDp?.coerceIn(4, 12) ?: 10).dp)
    val bgColor =
        when {
            !enabled -> if (isLight) Color(0xFFE7E5E4) else Color(0xFF334155)
            primary -> accent
            focused -> if (isLight) accent.copy(alpha = 0.16f) else Color(0xFF334155)
            else -> if (isLight) visuals?.cardSurface ?: Color.White else Color(0xFF1E293B)
        }
    val textColor =
        when {
            !enabled -> visuals?.textMuted ?: Color(0xFF94A3B8)
            primary -> visuals?.accentContrast ?: Color(0xFF0A0D12)
            else -> visuals?.textPrimary ?: Color.White
        }
    val borderColor =
        when {
            focused -> if (isLight) accent else Color.White
            primary && enabled -> accent
            else -> visuals?.cardBorder ?: Color.White.copy(alpha = 0.25f)
        }
    var mod = Modifier.heightIn(min = if (compact) 30.dp else 48.dp).clip(btnShape)
    if (focusRequester != null) {
        mod = mod.focusRequester(focusRequester)
    }
    Surface(
        color = bgColor,
        shape = btnShape,
        border = BorderStroke(if (focused) 2.dp else 1.dp, borderColor),
        modifier =
            mod
                .onFocusChanged { focused = it.isFocused; if (!it.isFocused) press.reset() }
                .focusable(enabled = enabled)
                .onPreviewKeyEvent { ev ->
                    if (!enabled) return@onPreviewKeyEvent false
                    when (ev.key) {
                        Key.ButtonA,
                        Key.DirectionCenter,
                        Key.Enter,
                        Key.NumPadEnter,
                        -> {
                            val code = ev.nativeKeyEvent.keyCode
                            if (ev.type == KeyEventType.KeyDown) press.down(code, ev.nativeKeyEvent.repeatCount, ev.nativeKeyEvent.downTime)
                            if (ev.type == KeyEventType.KeyUp && press.up(code, ev.nativeKeyEvent.isCanceled, ev.nativeKeyEvent.downTime)) onClick()
                            true
                        }
                        else -> false
                    }
                }
                .clickable(enabled = enabled, onClick = onClick),
    ) {
        Text(
            text = label,
            color = textColor,
            fontWeight = if (primary) FontWeight.Black else FontWeight.Bold,
            fontSize = if (compact) 11.sp else 12.sp,
            modifier = Modifier.padding(horizontal = if (compact) 12.dp else 16.dp, vertical = if (compact) 5.dp else 9.dp),
        )
    }
}

@Composable
private fun Modifier.modalDismissKeyHandler(onDismiss: () -> Unit): Modifier {
    val press = remember { BackKeyPressTracker() }
    return onPreviewKeyEvent { event ->
        if (event.key !in setOf(Key.Back, Key.Escape, Key.ButtonB)) return@onPreviewKeyEvent false
        val code = event.nativeKeyEvent.keyCode
        if (event.type == KeyEventType.KeyDown) press.down(code, event.nativeKeyEvent.repeatCount, event.nativeKeyEvent.downTime)
        if (event.type == KeyEventType.KeyUp && press.up(code, event.nativeKeyEvent.isCanceled, event.nativeKeyEvent.downTime)) onDismiss()
        true
    }
}

@Composable
private fun MultiplayerPasswordModal(
    room: MultiplayerRoom,
    visuals: HubThemeVisuals,
    onConfirmPassword: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var password by remember(room.id) { mutableStateOf("") }
    val fieldFocus = remember { FocusRequester() }
    val confirmFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { fieldFocus.requestFocus() } }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .imePadding()
                    .padding(24.dp)
                    .multiplayerConfirmKeys(KeyEvent.KEYCODE_BUTTON_START) { if (password.isNotBlank()) onConfirmPassword(password) }
                    .modalDismissKeyHandler(onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            val modalShape = RoundedCornerShape(visuals.cornerRadiusDp.coerceIn(6, 18).dp)
            val modalBg = if (visuals.isLight) visuals.surfaceBg else Color(0xF5111827)
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp)
                        .clip(modalShape)
                        .background(modalBg)
                        .border(1.5.dp, visuals.accent, modalShape)
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "SALA PROTEGIDA POR SENHA",
                    color = visuals.accent,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black,
                )
                Text(
                    text = "${room.gameName} • Anfitrião: ${room.hostName}",
                    color = visuals.textPrimary,
                    fontSize = 13.sp,
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it.take(127) },
                    label = { Text("Digite a senha da sala", fontSize = 12.sp) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (password.isNotBlank()) onConfirmPassword(password) }),
                    colors = multiplayerTextFieldColors(visuals),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .focusRequester(fieldFocus)
                            .onPreviewKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                                    runCatching { confirmFocus.requestFocus() }
                                    true
                                } else {
                                    false
                                }
                            },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ModalActionButton(
                        label = "CANCELAR",
                        primary = false,
                        accent = visuals.accent,
                        visuals = visuals,
                        onClick = onDismiss,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    ModalActionButton(
                        label = "ENTRAR (START)",
                        primary = true,
                        enabled = password.isNotBlank(),
                        accent = visuals.accent,
                        visuals = visuals,
                        focusRequester = confirmFocus,
                        onClick = { onConfirmPassword(password) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MultiplayerDirectIpModal(
    initialHost: String,
    initialPort: Int,
    visuals: HubThemeVisuals,
    onSave: (String, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var hostText by remember { mutableStateOf(initialHost) }
    var portText by remember { mutableStateOf(initialPort.toString()) }
    val validPort = MultiplayerUiPolicy.directPort(portText)
    val hostFocus = remember { FocusRequester() }
    val saveFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { hostFocus.requestFocus() } }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .imePadding()
                    .padding(24.dp)
                    .multiplayerConfirmKeys(KeyEvent.KEYCODE_BUTTON_START) { validPort?.let { onSave(hostText.trim(), it) } }
                    .modalDismissKeyHandler(onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            val modalShape = RoundedCornerShape(visuals.cornerRadiusDp.coerceIn(6, 18).dp)
            val modalBg = if (visuals.isLight) visuals.surfaceBg else Color(0xF5111827)
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp)
                        .clip(modalShape)
                        .background(modalBg)
                        .border(1.5.dp, visuals.accent, modalShape)
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "CONFIGURAR IP : PORTA",
                    color = visuals.accent,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black,
                )
                Text(
                    text = "Informe o endereço IP/Host do amigo ou deixe vazio para hospedar como Host:",
                    color = visuals.textSecondary,
                    fontSize = 12.5.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = hostText,
                        onValueChange = { hostText = it.take(128) },
                        label = { Text("IP ou Host", fontSize = 11.5.sp) },
                        placeholder = { Text("ex: 192.168.15.78", fontSize = 11.5.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { validPort?.let { onSave(hostText.trim(), it) } }),
                        colors = multiplayerTextFieldColors(visuals),
                        modifier =
                            Modifier
                                .weight(1.7f)
                                .focusRequester(hostFocus)
                                .onPreviewKeyEvent { ev ->
                                    if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                                        runCatching { saveFocus.requestFocus() }
                                        true
                                    } else {
                                        false
                                    }
                                },
                    )
                    OutlinedTextField(
                        value = portText,
                        onValueChange = { portText = it.filter { ch -> ch.isDigit() }.take(5) },
                        label = { Text("Porta", fontSize = 11.5.sp) },
                        isError = validPort == null,
                        supportingText = { if (validPort == null) Text("Use 1 a 65535") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { validPort?.let { onSave(hostText.trim(), it) } }),
                        colors = multiplayerTextFieldColors(visuals),
                        modifier =
                            Modifier
                                .weight(0.9f)
                                .onPreviewKeyEvent { ev ->
                                    if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                                        runCatching { saveFocus.requestFocus() }
                                        true
                                    } else {
                                        false
                                    }
                                },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ModalActionButton(
                        label = "CANCELAR",
                        primary = false,
                        accent = visuals.accent,
                        visuals = visuals,
                        onClick = onDismiss,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    ModalActionButton(
                        label = "SALVAR (START)",
                        enabled = validPort != null,
                        primary = true,
                        accent = visuals.accent,
                        visuals = visuals,
                        focusRequester = saveFocus,
                        onClick = { validPort?.let { onSave(hostText.trim(), it) } },
                    )
                }
            }
        }
    }
}

@Composable
private fun MultiplayerNicknameModal(
    initialNickname: String,
    visuals: HubThemeVisuals,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var nickname by remember { mutableStateOf(initialNickname) }
    val fieldFocus = remember { FocusRequester() }
    val saveFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { fieldFocus.requestFocus() } }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .imePadding()
                    .padding(24.dp)
                    .multiplayerConfirmKeys(KeyEvent.KEYCODE_BUTTON_START) { onSave(nickname.trim()) }
                    .modalDismissKeyHandler(onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            val modalShape = RoundedCornerShape(visuals.cornerRadiusDp.coerceIn(6, 18).dp)
            val modalBg = if (visuals.isLight) visuals.surfaceBg else Color(0xF5111827)
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp)
                        .clip(modalShape)
                        .background(modalBg)
                        .border(1.5.dp, visuals.accent, modalShape)
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "APELIDO DO JOGADOR",
                    color = visuals.accent,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black,
                )
                Text(
                    text = "Nome exibido ao criar ou entrar em salas multiplayer:",
                    color = visuals.textSecondary,
                    fontSize = 12.5.sp,
                )
                OutlinedTextField(
                    value = nickname,
                    onValueChange = { nickname = it.take(32) },
                    label = { Text("Seu apelido", fontSize = 12.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onSave(nickname.trim()) }),
                    colors = multiplayerTextFieldColors(visuals),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .focusRequester(fieldFocus)
                            .onPreviewKeyEvent { ev ->
                                when {
                                    ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> {
                                        runCatching { saveFocus.requestFocus() }
                                        true
                                    }
                                    else -> false
                                }
                            },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ModalActionButton(
                        label = "CANCELAR",
                        primary = false,
                        accent = visuals.accent,
                        visuals = visuals,
                        onClick = onDismiss,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    ModalActionButton(
                        label = "SALVAR (START)",
                        primary = true,
                        accent = visuals.accent,
                        visuals = visuals,
                        focusRequester = saveFocus,
                        onClick = { onSave(nickname.trim()) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MultiplayerCreateOptionsModal(
    initialPassword: String,
    initialMaxPlayers: Int,
    initialPpssppBuiltinServer: Boolean,
    showMaxPlayersSelector: Boolean,
    showPpssppBuiltinToggle: Boolean,
    visuals: HubThemeVisuals,
    onSave: (String, Int, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var password by remember { mutableStateOf(initialPassword) }
    var maxPlayers by remember { mutableIntStateOf(initialMaxPlayers.coerceIn(2, 4)) }
    var ppssppBuiltin by remember { mutableStateOf(initialPpssppBuiltinServer) }
    val primaryFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { primaryFocus.requestFocus() } }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .imePadding()
                    .padding(24.dp)
                    .modalDismissKeyHandler(onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            val modalShape = RoundedCornerShape(visuals.cornerRadiusDp.coerceIn(6, 18).dp)
            val modalBg = if (visuals.isLight) visuals.surfaceBg else Color(0xF5111827)
            val focusOutline = if (visuals.isLight) visuals.accent else Color.White
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp)
                        .clip(modalShape)
                        .background(modalBg)
                        .border(1.5.dp, visuals.accent, modalShape)
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "OPÇÕES DA SALA",
                    color = visuals.accent,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black,
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it.take(127) },
                    label = { Text("Senha da sala (opcional)", fontSize = 12.sp) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    colors = multiplayerTextFieldColors(visuals),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (showMaxPlayersSelector) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "MÁXIMO DE JOGADORES (RETROARCH / LAN)",
                            color = visuals.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(2, 3, 4).forEach { count ->
                                ModalActionButton(
                                    label = "$count JOGADORES",
                                    primary = maxPlayers == count,
                                    accent = visuals.accent,
                                    visuals = visuals,
                                    onClick = { maxPlayers = count },
                                )
                            }
                        }
                    }
                }
                if (showPpssppBuiltinToggle) {
                    var toggleFocused by remember { mutableStateOf(false) }
                    Surface(
                        color = visuals.cardSurface,
                        shape = RoundedCornerShape(10.dp),
                        border =
                            BorderStroke(
                                width = if (toggleFocused) 2.dp else 1.dp,
                                color = if (toggleFocused) focusOutline else visuals.cardBorder,
                            ),
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .onFocusChanged { toggleFocused = it.isFocused }
                                .focusable()
                                .onPreviewKeyEvent { ev ->
                                    when (ev.key) {
                                        Key.ButtonA,
                                        Key.DirectionCenter,
                                        Key.Enter,
                                        -> {
                                            if (ev.type == KeyEventType.KeyUp && !ev.nativeKeyEvent.isCanceled) {
                                                ppssppBuiltin = !ppssppBuiltin
                                            }
                                            true
                                        }
                                        else -> false
                                    }
                                }
                                .clickable { ppssppBuiltin = !ppssppBuiltin },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Servidor PPSSPP interno",
                                    color = visuals.textPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Hospedar servidor PRO Ad-Hoc neste dispositivo",
                                    color = visuals.textMuted,
                                    fontSize = 11.sp,
                                )
                            }
                            Switch(
                                checked = ppssppBuiltin,
                                onCheckedChange = { ppssppBuiltin = it },
                                colors =
                                    SwitchDefaults.colors(
                                        checkedThumbColor = visuals.accentContrast,
                                        checkedTrackColor = visuals.accent,
                                    ),
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ModalActionButton(
                        label = "CANCELAR",
                        primary = false,
                        accent = visuals.accent,
                        visuals = visuals,
                        onClick = onDismiss,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    ModalActionButton(
                        label = "APLICAR",
                        primary = true,
                        accent = visuals.accent,
                        visuals = visuals,
                        focusRequester = primaryFocus,
                        onClick = { onSave(password, maxPlayers, ppssppBuiltin) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MultiplayerVersionConfirmModal(
    room: MultiplayerRoom,
    visuals: HubThemeVisuals,
    isSearchingCatalog: Boolean,
    catalogMatch: CatalogRomMatch?,
    localMismatchNotice: String? = null,
    onConfirmDownload: (CatalogRomMatch) -> Unit,
    onDismiss: () -> Unit,
) {
    val systemLabel = room.consoleId.uppercase(Locale.ROOT)
    val folderName = catalogMatch?.let { HubConfigManager.mapConsoleToFolderName(it.consoleId) }.orEmpty()
    val primaryActionFocus = remember { FocusRequester() }
    val isCrcMismatch = catalogMatch?.crcVerification == CatalogCrcVerification.MISMATCH
    val isCrcExact = catalogMatch?.crcVerification == CatalogCrcVerification.EXACT_MATCH

    LaunchedEffect(isSearchingCatalog, catalogMatch) {
        if (!isSearchingCatalog) {
            runCatching { primaryActionFocus.requestFocus() }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .imePadding()
                    .padding(24.dp)
                    .modalDismissKeyHandler(onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            val modalShape = RoundedCornerShape(visuals.cornerRadiusDp.coerceIn(6, 18).dp)
            val modalBg = if (visuals.isLight) visuals.surfaceBg else Color(0xF5111827)
            val errTitleColor = if (visuals.isLight) Color(0xFFB91C1C) else Color(0xFFFCA5A5)
            val warnBg = if (visuals.isLight) Color(0xFFFEF3C7) else Color(0x4478350F)
            val warnTextColor = if (visuals.isLight) Color(0xFF92400E) else Color(0xFFFDE68A)
            val okBg = if (visuals.isLight) Color(0xFFDCFCE7) else Color(0x33065F46)
            val okTextColor = if (visuals.isLight) Color(0xFF166534) else Color(0xFFA7F3D0)
            val errBoxBg = if (visuals.isLight) Color(0xFFFEE2E2) else Color(0x447F1D1D)
            val errBoxTextColor = if (visuals.isLight) Color(0xFF991B1B) else Color(0xFFFECACA)
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .widthIn(max = 540.dp)
                        .clip(modalShape)
                        .background(modalBg)
                        .border(1.5.dp, if (isCrcMismatch) Color(0xFFEF4444) else visuals.accent, modalShape)
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    when {
                        isCrcMismatch -> "VERSÃO INCOMPATÍVEL COM A SALA"
                        !localMismatchNotice.isNullOrBlank() -> "OUTRA VERSÃO DA ROM NECESSÁRIA"
                        else -> "JOGO NÃO LOCALIZADO NA BIBLIOTECA"
                    },
                    color = if (isCrcMismatch) errTitleColor else visuals.accent,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black,
                )
                Text(
                    text = "O anfitrião (${room.hostName}) anuncia «${room.romVersionName}» ($systemLabel).",
                    color = visuals.textPrimary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                )
                if (!localMismatchNotice.isNullOrBlank()) {
                    Text(
                        text = localMismatchNotice,
                        color = warnTextColor,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    )
                }
                if (isSearchingCatalog) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            color = visuals.accent,
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                        Text(
                            "Verificando versão exata (CRC) no catálogo da Locadora...",
                            color = visuals.textMuted,
                            fontSize = 12.sp,
                        )
                    }
                } else if (catalogMatch != null && isCrcMismatch) {
                    Surface(
                        color = errBoxBg,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Color(0xFFEF4444)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = errTitleColor,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text =
                                    "O catálogo integrado só possui outra versão/revisão («${catalogMatch.filename}», " +
                                        "CRC ${catalogMatch.verifiedCrcHex}), mas esta sala exige CRC ${catalogMatch.expectedRoomCrcHex}. " +
                                        "O download foi bloqueado para evitar baixar um arquivo incompatível.",
                                color = errBoxTextColor,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                            )
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        ModalActionButton(
                            label = "FECHAR",
                            primary = true,
                            accent = visuals.accent,
                            visuals = visuals,
                            focusRequester = primaryActionFocus,
                            onClick = onDismiss,
                        )
                    }
                } else if (catalogMatch != null) {
                    if (isCrcExact) {
                        Surface(
                            color = okBg,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, Color(0xFF10B981)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text =
                                    if (catalogMatch.isDirectFromHost) {
                                        "✓ Cópia exata enviada diretamente pelo anfitrião."
                                    } else {
                                        "✓ Versão exata confirmada (CRC ${catalogMatch.verifiedCrcHex}) — compatível com a sala!"
                                    },
                                color = okTextColor,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    } else if (catalogMatch.expectedRoomCrcHex.isNotBlank()) {
                        Surface(
                            color = warnBg,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, Color(0xFFF59E0B)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text =
                                    "Não foi possível confirmar o CRC (${catalogMatch.expectedRoomCrcHex}) no servidor antes do download. " +
                                        "A versão encontrada pode divergir da sala.",
                                color = warnTextColor,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                    Text(
                        text =
                            if (catalogMatch.isDirectFromHost) {
                                "ROM disponível diretamente do dispositivo de ${room.hostName}: «${catalogMatch.filename}». " +
                                    "Deseja baixar para a pasta global ($folderName)?"
                            } else {
                                "Servidores públicos do RetroArch não enviam o arquivo da ROM. " +
                                    "Versão localizada no catálogo integrado: «${catalogMatch.filename}». " +
                                    "Deseja baixar para a pasta global ($folderName)?"
                            },
                        color = visuals.textSecondary,
                        fontSize = 12.5.sp,
                    )
                    val warning = catalogMatch.romsetWarning
                    if (!warning.isNullOrBlank()) {
                        Surface(
                            color = warnBg,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, Color(0xFFF59E0B)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = if (visuals.isLight) Color(0xFFB45309) else Color(0xFFFBBF24),
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = warning,
                                    color = warnTextColor,
                                    fontSize = 11.5.sp,
                                    lineHeight = 16.sp,
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ModalActionButton(
                            label = "CANCELAR",
                            primary = false,
                            accent = visuals.accent,
                            visuals = visuals,
                            onClick = onDismiss,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        ModalActionButton(
                            label = if (catalogMatch.isDirectFromHost) "BAIXAR DO HOST" else "BAIXAR VERSÃO",
                            primary = true,
                            accent = visuals.accent,
                            visuals = visuals,
                            focusRequester = primaryActionFocus,
                            onClick = { onConfirmDownload(catalogMatch) },
                        )
                    }
                } else {
                    Text(
                        text =
                            "Não foi localizado um arquivo com este nome no catálogo offline. " +
                                "Você pode buscá-lo manualmente na Locadora.",
                        color = errTitleColor,
                        fontSize = 12.sp,
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        ModalActionButton(
                            label = "FECHAR",
                            primary = false,
                            accent = visuals.accent,
                            visuals = visuals,
                            focusRequester = primaryActionFocus,
                            onClick = onDismiss,
                        )
                    }
                }
            }
        }
    }
}
