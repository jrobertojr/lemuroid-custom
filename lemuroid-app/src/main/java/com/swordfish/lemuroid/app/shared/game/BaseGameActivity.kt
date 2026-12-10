package com.swordfish.lemuroid.app.shared.game

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.swordfish.lemuroid.app.mobile.feature.game.GameActivity
import com.swordfish.lemuroid.app.mobile.feature.game.GameService
import com.swordfish.lemuroid.app.mobile.feature.settings.SettingsManager
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.AppTheme
import com.swordfish.lemuroid.app.shared.GameMenuContract
import com.swordfish.lemuroid.app.shared.ImmersiveActivity
import com.swordfish.lemuroid.app.shared.coreoptions.CoreOption
import com.swordfish.lemuroid.app.shared.coreoptions.LemuroidCoreOption
import com.swordfish.lemuroid.app.shared.game.viewmodel.GameViewModelSideEffects
import com.swordfish.lemuroid.app.shared.game.viewmodel.GameViewModelTouchControls
import com.swordfish.lemuroid.app.shared.hub.HubConfigManager
import com.swordfish.lemuroid.app.shared.hub.KailleraNetplaySession
import com.swordfish.lemuroid.app.shared.hub.KailleraSessionHandoff
import com.swordfish.lemuroid.app.shared.hub.LanDiscoveryHelper
import com.swordfish.lemuroid.app.shared.hub.MultiplayerNetplaySession
import com.swordfish.lemuroid.app.shared.hub.MultiplayerProtocol
import com.swordfish.lemuroid.app.shared.hub.MultiplayerSessionConfig
import com.swordfish.lemuroid.app.shared.hub.NetplayFramePacer
import com.swordfish.lemuroid.app.shared.hub.NetplayHudState
import com.swordfish.lemuroid.app.shared.hub.NetplayRole
import com.swordfish.lemuroid.app.shared.hub.NetplaySessionHandle
import com.swordfish.lemuroid.app.shared.hub.PpssppAdhocDirectoryClient
import com.swordfish.lemuroid.app.shared.hub.StateSyncCoordinator
import com.swordfish.lemuroid.app.shared.input.InputDeviceManager
import com.swordfish.lemuroid.app.shared.rumble.RumbleManager
import com.swordfish.lemuroid.app.shared.settings.ControllerConfigsManager
import com.swordfish.lemuroid.app.tv.game.TVGameActivity
import com.swordfish.lemuroid.common.coroutines.launchOnState
import com.swordfish.lemuroid.common.displayToast
import com.swordfish.lemuroid.common.dump
import com.swordfish.lemuroid.common.kotlin.serializable
import com.swordfish.lemuroid.lib.core.CoreVariable
import com.swordfish.lemuroid.lib.core.CoreVariablesManager
import com.swordfish.lemuroid.lib.game.GameLoader
import com.swordfish.lemuroid.lib.library.CoreID
import com.swordfish.lemuroid.lib.library.ExposedSetting
import com.swordfish.lemuroid.lib.library.GameSystem
import com.swordfish.lemuroid.lib.library.SystemCoreConfig
import com.swordfish.lemuroid.lib.library.SystemID
import com.swordfish.lemuroid.lib.library.db.entity.Game
import com.swordfish.lemuroid.lib.saves.SavesManager
import com.swordfish.lemuroid.lib.saves.StatesManager
import com.swordfish.lemuroid.lib.saves.StatesPreviewManager
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.Variable
import com.swordfish.touchinput.radial.sensors.TiltConfiguration
import dagger.Lazy
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject

@OptIn(DelicateCoroutinesApi::class)
abstract class BaseGameActivity : ImmersiveActivity() {
    protected lateinit var game: Game
    private lateinit var system: GameSystem
    protected lateinit var systemCoreConfig: SystemCoreConfig

    @Inject
    lateinit var settingsManager: SettingsManager

    @Inject
    lateinit var statesManager: StatesManager

    @Inject
    lateinit var savesManager: SavesManager

    @Inject
    lateinit var statesPreviewManager: StatesPreviewManager

    @Inject
    lateinit var coreVariablesManager: CoreVariablesManager

    @Inject
    lateinit var inputDeviceManager: InputDeviceManager

    @Inject
    lateinit var gameLoader: GameLoader

    @Inject
    lateinit var controllerConfigsManager: ControllerConfigsManager

    @Inject
    lateinit var rumbleManager: RumbleManager

    @Inject
    lateinit var sharedPreferences: Lazy<SharedPreferences>

    private lateinit var baseGameScreenViewModel: BaseGameScreenViewModel

    private val startGameTime = System.currentTimeMillis()
    private var finishTriggered = false

    private var isNdsScreenPeekActive = false
    private var ndsPeekVariableKey: String? = null
    private var ndsPrimaryScreenLayout: String? = null
    private var isNdsPeekHeldByKey = false
    private var isNdsPeekHeldByAxis = false

    private var multiplayerSession: NetplaySessionHandle? = null
    private val activeMultiplayerSessionState = mutableStateOf<NetplaySessionHandle?>(null)
    private val floatingNoticeState = mutableStateOf<String?>(null)
    private var stateSyncCoordinator: StateSyncCoordinator? = null
    private var netplayFramePacer: NetplayFramePacer? = null
    private var netplayFrameObserverJob: Job? = null

    @Volatile
    private var isMultiplayerClientSession = false

    @Volatile
    private var isEmulationReady = false

    @Volatile
    private var isActivityResumed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setUpExceptionsHandler()
        GameService.startService(applicationContext, intent)
        game = intent.getSerializableExtra(EXTRA_GAME) as Game
        systemCoreConfig = intent.getSerializableExtra(EXTRA_SYSTEM_CORE_CONFIG) as SystemCoreConfig
        system = GameSystem.findById(game.systemId)

        val viewModel by viewModels<BaseGameScreenViewModel> {
            BaseGameScreenViewModel.Factory(
                applicationContext,
                game,
                settingsManager,
                inputDeviceManager,
                controllerConfigsManager,
                system,
                systemCoreConfig,
                sharedPreferences.get(),
                savesManager,
                statesManager,
                statesPreviewManager,
                coreVariablesManager,
                rumbleManager,
            )
        }

        baseGameScreenViewModel = viewModel

        lifecycle.addObserver(baseGameScreenViewModel)

        setContent {
            AppTheme {
                Box(
                    modifier = Modifier.fillMaxSize(),
                ) {
                    BaseGameScreen(viewModel = baseGameScreenViewModel) {
                        GameScreen(viewModel)
                    }
                    val activeHudSession = activeMultiplayerSessionState.value
                    if (activeHudSession != null && HubConfigManager.getShowMultiplayerHud(this@BaseGameActivity)) {
                        val hud by activeHudSession.hudState.collectAsState()
                        MultiplayerHudPill(
                            hud = hud,
                            modifier =
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .statusBarsPadding()
                                    .displayCutoutPadding()
                                    .padding(top = 12.dp, end = 16.dp),
                        )
                    }
                    val notice = floatingNoticeState.value
                    LaunchedEffect(notice) {
                        if (notice != null) {
                            delay(3800L)
                            if (floatingNoticeState.value == notice) {
                                floatingNoticeState.value = null
                            }
                        }
                    }
                    if (notice != null) {
                        Surface(
                            color = Color(0xE80D1320),
                            shape = RoundedCornerShape(14.dp),
                            border =
                                BorderStroke(
                                    1.3.dp,
                                    Color(0xFF38BDF8),
                                ),
                            modifier =
                                Modifier
                                    .align(Alignment.TopCenter)
                                    .statusBarsPadding()
                                    .displayCutoutPadding()
                                    .padding(top = 18.dp, start = 24.dp, end = 24.dp),
                        ) {
                            Text(
                                text = notice,
                                color = Color.White,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier =
                                    Modifier.padding(
                                        horizontal = 16.dp,
                                        vertical = 9.dp,
                                    ),
                            )
                        }
                    }
                }
            }
        }

        val rawMpConfig =
            intent.serializable<MultiplayerSessionConfig>(
                EXTRA_MULTIPLAYER_SESSION,
            )
        val mpToken = intent.getStringExtra(EXTRA_MULTIPLAYER_SESSION_TOKEN)
        val mpConfig =
            if (rawMpConfig != null && (mpToken == null || consumedSessionTokens.add(mpToken))) {
                rawMpConfig
            } else {
                null
            }
        isMultiplayerClientSession = mpConfig != null && !mpConfig.isHost
        if (mpConfig != null && mpConfig.protocol != MultiplayerProtocol.PPSSPP_ADHOC) {
            stateSyncCoordinator =
                StateSyncCoordinator(
                    serializeBlock = {
                        val view = baseGameScreenViewModel.retroGameView.retroGameView
                        if (view == null || !isEmulationReady || !isActivityResumed || finishTriggered || isFinishing || isDestroyed || baseGameScreenViewModel.loadingState.value) {
                            null
                        } else {
                            runCatching { view.serializeState() }.getOrNull()
                        }
                    },
                    unserializeBlock = { bytes ->
                        val view = baseGameScreenViewModel.retroGameView.retroGameView
                        if (view == null || !isEmulationReady || !isActivityResumed || finishTriggered || isFinishing || isDestroyed || baseGameScreenViewModel.loadingState.value) {
                            false
                        } else {
                            runCatching { view.unserializeState(bytes) }.getOrDefault(false)
                        }
                    },
                )
            netplayFramePacer =
                NetplayFramePacer(
                    onSetRenderMode = { mode ->
                        runOnUiThread {
                            baseGameScreenViewModel.retroGameView.retroGameView?.renderMode = mode
                        }
                    },
                    onRequestRender = {
                        baseGameScreenViewModel.retroGameView.retroGameView?.requestRender()
                    },
                    onQueueGlEvent = { block ->
                        baseGameScreenViewModel.retroGameView.retroGameView?.queueEvent(block)
                    },
                )

            val actualCoreName = systemCoreConfig.coreID.coreName
            val initialConfig =
                mpConfig.copy(
                    coreName =
                        if (mpConfig.isHost && (mpConfig.coreName.isBlank() || mpConfig.coreName.equals(game.systemId, ignoreCase = true))) {
                            actualCoreName
                        } else {
                            mpConfig.coreName
                        },
                    localCoreName = actualCoreName,
                    romFileUri = if (mpConfig.isHost) game.fileUri else mpConfig.romFileUri,
                )
            lifecycleScope.launch {
                val resolvedConfig =
                    if (initialConfig.protocol == MultiplayerProtocol.RETROARCH) {
                        // The selected local file can differ from the lobby entry (same title/version).
                        // Always identify our bytes, including clients and hosts with an old announcement.
                        val localCrcHex =
                            withContext(Dispatchers.IO) {
                                LanDiscoveryHelper.computeRomCrc32Hex(
                                    applicationContext,
                                    game.fileUri,
                                    isArcade = system.id == SystemID.FBNEO || system.id == SystemID.MAME2003PLUS,
                                )
                            }
                        if (localCrcHex.isBlank()) {
                            Timber.w("Netplay: could not determine local ROM CRC; compatibility remains unverified")
                        }
                        LocalNetplayIdentity.apply(initialConfig, localCrcHex)
                    } else {
                        initialConfig
                    }
                var reclaimedKailleraSession: KailleraNetplaySession? = null
                val session: NetplaySessionHandle =
                    if (resolvedConfig.protocol == MultiplayerProtocol.KAILLERA) {
                        val onStatus: (String) -> Unit = { msg -> runOnUiThread { floatingNoticeState.value = msg } }
                        val onRemoteKey: (Int, Int, Int) -> Unit = { action, keyCode, port ->
                            if (isEmulationReady && !finishTriggered) {
                                baseGameScreenViewModel.retroGameView.retroGameView?.sendKeyEvent(action, keyCode, port)
                            }
                        }
                        val onRemoteMotion: (Int, Float, Float, Int) -> Unit = { source, x, y, port ->
                            if (isEmulationReady && !finishTriggered) {
                                baseGameScreenViewModel.retroGameView.retroGameView?.sendMotionEvent(source, x, y, port)
                            }
                        }
                        val handedOff = KailleraSessionHandoff.take(resolvedConfig.kailleraHandoffToken)
                        if (handedOff != null) {
                            handedOff.attachGameCallbacks(
                                onStatusNotice = onStatus,
                                onRemoteKeyEvent = onRemoteKey,
                                onRemoteMotionEvent = onRemoteMotion,
                            )
                            reclaimedKailleraSession = handedOff
                            handedOff
                        } else {
                            KailleraNetplaySession(
                                config = resolvedConfig,
                                onStatusNotice = onStatus,
                                onRemoteKeyEvent = onRemoteKey,
                                onRemoteMotionEvent = onRemoteMotion,
                            )
                        }
                    } else {
                        MultiplayerNetplaySession(
                            config = resolvedConfig,
                            onStatusNotice = { msg -> runOnUiThread { floatingNoticeState.value = msg } },
                            onRemoteKeyEvent = { action, keyCode, port ->
                                if (isEmulationReady && !finishTriggered) {
                                    baseGameScreenViewModel.retroGameView.retroGameView?.sendKeyEvent(action, keyCode, port)
                                }
                            },
                            onRemoteMotionEvent = { source, x, y, port ->
                                if (isEmulationReady && !finishTriggered) {
                                    baseGameScreenViewModel.retroGameView.retroGameView?.sendMotionEvent(source, x, y, port)
                                }
                            },
                            onRequestSerializeState = {
                                stateSyncCoordinator?.serializeSafely()
                            },
                            onApplyRemoteState = { stateBytes ->
                                check(stateSyncCoordinator?.unserializeSafely(stateBytes) == true) {
                                    "Não foi possível restaurar o estado da sala. Reabra a conexão com o jogo ativo."
                                }
                            },
                            appContext = applicationContext,
                            onStallRequested = { frames -> netplayFramePacer?.requestStall(frames) },
                            onRemoteReset = {
                                val view = baseGameScreenViewModel.retroGameView.retroGameView
                                if (view != null && isEmulationReady && isActivityResumed && !finishTriggered && !isFinishing && !isDestroyed) {
                                    runCatching { view.reset() }
                                }
                            },
                            onLockstepModeChanged = { enabled ->
                                netplayFramePacer?.setLockstepMode(enabled)
                            },
                            onStepLockstepFrame = { applyInputsBlock ->
                                if (!isEmulationReady || !isActivityResumed || finishTriggered || isFinishing || isDestroyed) {
                                    false
                                } else {
                                    netplayFramePacer?.stepLockstepFrame(applyInputsBlock) ?: false
                                }
                            },
                        )
                    }
                if (finishTriggered || isFinishing || isDestroyed) {
                    session.close()
                    return@launch
                }
                multiplayerSession = session
                activeMultiplayerSessionState.value = session
                GameViewModelTouchControls.activeMultiplayerSession = session
                baseGameScreenViewModel.retroGameView.waitGLEvent<GLRetroView.GLRetroEvents.FrameRendered>()
                isEmulationReady = true
                if (isActivityResumed && !finishTriggered) {
                    stateSyncCoordinator?.setActive(true)
                }
                if (!finishTriggered && !isFinishing && !isDestroyed) {
                    if (reclaimedKailleraSession != null) {
                        reclaimedKailleraSession.notifyEmulatorReady()
                    } else {
                        session.start()
                    }
                    netplayFrameObserverJob?.cancel()
                    netplayFrameObserverJob =
                        lifecycleScope.launch {
                            baseGameScreenViewModel.retroGameView
                                .retroGameViewFlow()
                                .getGLRetroEvents()
                                .filterIsInstance<GLRetroView.GLRetroEvents.FrameRendered>()
                                .collect {
                                    netplayFramePacer?.onGlFrameStepped()
                                    multiplayerSession?.onEmulatorFrameRendered()
                                }
                        }
                }
            }
        }

        lifecycleScope.launch {
            val sessionVars = mutableListOf<CoreVariable>()
            if (mpConfig != null) {
                val mergedMap = LinkedHashMap<String, String>()
                if (mpConfig.protocol == MultiplayerProtocol.PPSSPP_ADHOC) {
                    val adhocHost = mpConfig.hostIp.ifBlank { mpConfig.relayHost }
                    val adhocVars =
                        withContext(Dispatchers.IO) {
                            PpssppAdhocDirectoryClient.configurePpssppAdhocServer(
                                applicationContext,
                                adhocHost,
                                mpConfig.enablePpssppBuiltinServer,
                            )
                            PpssppAdhocDirectoryClient.buildSessionCoreVariables(
                                applicationContext,
                                adhocHost,
                                mpConfig.enablePpssppBuiltinServer,
                            )
                        }
                    mergedMap.putAll(adhocVars)
                    floatingNoticeState.value =
                        "PPSSPP Ad-Hoc ativo ($adhocHost). Entre no modo Ad-Hoc/Multiplayer dentro do jogo."
                }
                mergedMap.putAll(mpConfig.sessionCoreVariables)
                mergedMap.forEach { (key, value) ->
                    sessionVars.add(CoreVariable(key, value))
                }
            }
            val shouldLoadSave =
                intent.getBooleanExtra(EXTRA_LOAD_SAVE, false) && mpConfig == null
            baseGameScreenViewModel.loadGame(
                applicationContext,
                game,
                systemCoreConfig,
                gameLoader,
                shouldLoadSave,
                sessionCoreVariables = sessionVars,
            )
        }

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (isMultiplayerClientSession) {
                        performSuccessfulActivityFinish()
                    } else {
                        baseGameScreenViewModel.requestFinish()
                    }
                }
            },
        )

        initialiseFlows()
    }

    @Composable
    abstract fun GameScreen(viewModel: BaseGameScreenViewModel)

    private fun initialiseFlows() {
        launchOnState(Lifecycle.State.CREATED) {
            initializeViewModelsEffectsFlow()
        }
    }

    private fun setUpExceptionsHandler() {
        Thread.setDefaultUncaughtExceptionHandler { thread, exception ->
            performUnexpectedErrorFinish(exception)
        }
    }

    private fun transformExposedSetting(
        exposedSetting: ExposedSetting,
        coreOptions: List<CoreOption>,
    ): LemuroidCoreOption? {
        return coreOptions
            .firstOrNull { it.variable.key == exposedSetting.key }
            ?.let { LemuroidCoreOption(exposedSetting, it) }
    }

    private fun displayOptionsDialog(
        currentTiltConfiguration: TiltConfiguration,
        tiltConfigurations: List<TiltConfiguration>,
    ) {
        stopNdsScreenPeek()

        if (baseGameScreenViewModel.loadingState.value) {
            return
        }

        val coreOptions = getCoreOptions().mapNotNull { it.forSupportedFrontend() }

        com.swordfish.lemuroid.app.shared.coreoptions.CoreOptionsCatalog.remember(this, game.systemId, systemCoreConfig.coreID.name, coreOptions)
        val defaults = baseGameScreenViewModel.retroGameView.getDefaultCoreOptions().associate { it.key to it.value }
        val curated = (systemCoreConfig.exposedSettings + systemCoreConfig.exposedAdvancedSettings).associateBy { it.key }
        fun wrap(option: CoreOption, setting: ExposedSetting) =
            LemuroidCoreOption(setting, option, systemCoreConfig.coreID.name,
                CoreVariablesManager.additionalStorageName(systemCoreConfig.coreID.name, option.variable.key),
                defaults[option.variable.key]?.takeIf { it in option.optionValues } ?: option.optionValues.first())
        val options = systemCoreConfig.exposedSettings.mapNotNull { setting ->
            coreOptions.firstOrNull { it.variable.key == setting.key }?.let { wrap(it, setting) }
        }
        val advancedOptions = coreOptions.filter { it.optionValues.isNotEmpty() }
            .filterNot { option -> options.any { it.getKey() == option.variable.key } }
            .map { option ->
                val setting = curated[option.variable.key]
                if (setting != null) wrap(option, setting)
                else wrap(option, ExposedSetting(option.variable.key, 0))
            }

        val intent =
            Intent(this, getDialogClass()).apply {
                this.putExtra(GameMenuContract.EXTRA_CORE_OPTIONS, options.toTypedArray())
                this.putExtra(GameMenuContract.EXTRA_ADVANCED_CORE_OPTIONS, advancedOptions.toTypedArray())
                this.putExtra(
                    GameMenuContract.EXTRA_CURRENT_DISK,
                    baseGameScreenViewModel.retroGameView.retroGameView?.getCurrentDisk() ?: 0,
                )
                this.putExtra(
                    GameMenuContract.EXTRA_DISKS,
                    baseGameScreenViewModel.retroGameView.retroGameView?.getAvailableDisks() ?: 0,
                )
                this.putExtra(GameMenuContract.EXTRA_GAME, game)
                this.putExtra(GameMenuContract.EXTRA_SYSTEM_CORE_CONFIG, systemCoreConfig)
                this.putExtra(
                    GameMenuContract.EXTRA_AUDIO_ENABLED,
                    baseGameScreenViewModel.retroGameView.retroGameView?.audioEnabled,
                )
                this.putExtra(GameMenuContract.EXTRA_FAST_FORWARD_SUPPORTED, system.fastForwardSupport)
                this.putExtra(
                    GameMenuContract.EXTRA_FAST_FORWARD,
                    (baseGameScreenViewModel.retroGameView.retroGameView?.frameSpeed ?: 1) > 1,
                )
                this.putExtra(GameMenuContract.EXTRA_CURRENT_TILT_CONFIG, currentTiltConfiguration)
                // TODO PADS... Make sure to avoid passing this if a physical pad is connected.
                this.putExtra(GameMenuContract.EXTRA_TILT_ALL_CONFIGS, tiltConfigurations.toTypedArray())
                val mpSession = multiplayerSession
                val mpHud = mpSession?.hudState?.value
                if (mpSession != null && mpHud != null) {
                    this.putExtra(GameMenuContract.EXTRA_MULTIPLAYER_ACTIVE, true)
                    this.putExtra(GameMenuContract.EXTRA_MULTIPLAYER_IS_HOST, mpSession.isHost)
                    this.putExtra(GameMenuContract.EXTRA_MULTIPLAYER_IS_PLAYING, mpSession.isPlayingLocally)
                    this.putExtra(GameMenuContract.EXTRA_MULTIPLAYER_STATUS, mpHud.statusText)
                    this.putExtra(GameMenuContract.EXTRA_MULTIPLAYER_ADDRESS, mpHud.roomAddress)
                    this.putExtra(GameMenuContract.EXTRA_MULTIPLAYER_PING_MS, mpHud.pingMs ?: -1)
                    this.putExtra(GameMenuContract.EXTRA_MULTIPLAYER_CAN_RESYNC, mpHud.supportsSavestateSync)
                }
            }
        startActivityForResult(intent, DIALOG_REQUEST)
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    protected abstract fun getDialogClass(): Class<out Activity>

    private fun getCoreOptions(): List<CoreOption> {
        return baseGameScreenViewModel.retroGameView.retroGameView?.getVariables()
            ?.mapNotNull {
                val coreOptionResult =
                    runCatching {
                        CoreOption.fromLibretroDroidVariable(it)
                    }
                coreOptionResult.getOrNull()
            } ?: listOf()
    }

    private suspend fun initializeViewModelsEffectsFlow() {
        baseGameScreenViewModel.getSideEffects()
            .collect {
                when (it) {
                    is GameViewModelSideEffects.UiEffect.ShowMenu ->
                        displayOptionsDialog(
                            it.currentTiltConfiguration,
                            it.tiltConfigurations,
                        )
                    is GameViewModelSideEffects.UiEffect.ShowToast -> displayToast(it.message)
                    is GameViewModelSideEffects.UiEffect.SuccessfulFinish -> performSuccessfulActivityFinish()
                    is GameViewModelSideEffects.UiEffect.FailureFinish -> performErrorFinish(it.message)
                    is GameViewModelSideEffects.UiEffect.SaveQuickSave -> performSaveQuickSave()
                    is GameViewModelSideEffects.UiEffect.LoadQuickSave -> performLoadQuickSave()
                    is GameViewModelSideEffects.UiEffect.ToggleFastForward -> performToggleFastForward()
                }
            }
    }

    private fun performSaveQuickSave() {
        baseGameScreenViewModel.saveQuickSave()
    }

    private fun performLoadQuickSave() {
        baseGameScreenViewModel.loadQuickSave()
    }

    private fun performToggleFastForward() {
        baseGameScreenViewModel.toggleFastForward()
    }

    private fun resolveNdsSingleScreenLayout(): Triple<String, String, String>? {
        if (system.id != SystemID.NDS) {
            return null
        }

        val (variableKey, topLayout, bottomLayout) =
            when (systemCoreConfig.coreID) {
                CoreID.DESMUME ->
                    Triple(
                        DESMUME_SCREEN_LAYOUT_KEY,
                        DESMUME_LAYOUT_TOP_ONLY,
                        DESMUME_LAYOUT_BOTTOM_ONLY,
                    )
                CoreID.MELONDS ->
                    Triple(
                        MELONDS_SCREEN_LAYOUT_KEY,
                        MELONDS_LAYOUT_TOP_ONLY,
                        MELONDS_LAYOUT_BOTTOM_ONLY,
                    )
                CoreID.NOODS -> Triple("noods_screenLayout", "top", "bottom")
                CoreID.DSPERATE -> Triple("dsperate_screen_layout", "top", "bottom")
                CoreID.DESMUME_2015 ->
                    Triple("desmume2015_screens_layout", DESMUME_LAYOUT_TOP_ONLY, DESMUME_LAYOUT_BOTTOM_ONLY)
                else -> return null
            }

        val currentLayout =
            baseGameScreenViewModel.retroGameView.retroGameView
                ?.getVariables()
                ?.firstOrNull { it.key == variableKey }
                ?.value
                ?: sharedPreferences.get().getString(
                    CoreVariablesManager.computeSharedPreferenceKey(variableKey, system.id.dbname),
                    null,
                )

        return when (currentLayout) {
            topLayout -> Triple(variableKey, topLayout, bottomLayout)
            bottomLayout -> Triple(variableKey, bottomLayout, topLayout)
            else -> null
        }
    }

    private fun startNdsScreenPeek(): Boolean {
        if (isNdsScreenPeekActive) {
            return true
        }

        val (key, primary, opposite) = resolveNdsSingleScreenLayout() ?: return false
        ndsPeekVariableKey = key
        ndsPrimaryScreenLayout = primary
        isNdsScreenPeekActive = true
        baseGameScreenViewModel.retroGameView.retroGameView?.updateVariables(Variable(key, opposite))
        return true
    }

    private fun stopNdsScreenPeek() {
        if (!isNdsScreenPeekActive) {
            return
        }

        val key = ndsPeekVariableKey
        val primary = ndsPrimaryScreenLayout
        isNdsScreenPeekActive = false
        isNdsPeekHeldByKey = false
        isNdsPeekHeldByAxis = false
        ndsPeekVariableKey = null
        ndsPrimaryScreenLayout = null

        if (key != null && primary != null) {
            baseGameScreenViewModel.retroGameView.retroGameView?.updateVariables(Variable(key, primary))
        }
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (system.id == SystemID.NDS && (event.source and InputDevice.SOURCE_JOYSTICK) != 0) {
            val rTrigger =
                maxOf(
                    event.getAxisValue(MotionEvent.AXIS_RTRIGGER),
                    event.getAxisValue(MotionEvent.AXIS_GAS),
                )
            if (rTrigger >= NDS_PEEK_TRIGGER_PRESS_THRESHOLD) {
                if (!isNdsScreenPeekActive) {
                    if (startNdsScreenPeek()) {
                        isNdsPeekHeldByAxis = true
                    }
                } else {
                    isNdsPeekHeldByAxis = true
                }
            } else if (rTrigger < NDS_PEEK_TRIGGER_RELEASE_THRESHOLD && isNdsPeekHeldByAxis) {
                isNdsPeekHeldByAxis = false
                if (!isNdsPeekHeldByKey) {
                    stopNdsScreenPeek()
                }
            }
        }

        val handled = baseGameScreenViewModel.sendMotionEvent(event)
        if (handled) {
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (system.id == SystemID.NDS && keyCode == KeyEvent.KEYCODE_BUTTON_R2) {
            if (event.repeatCount > 0 && isNdsScreenPeekActive) {
                return true
            }
            if (startNdsScreenPeek()) {
                isNdsPeekHeldByKey = true
                return true
            }
        }

        val handled = baseGameScreenViewModel.sendKeyEvent(keyCode, event)
        if (handled) {
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (system.id == SystemID.NDS && keyCode == KeyEvent.KEYCODE_BUTTON_R2 && isNdsScreenPeekActive) {
            isNdsPeekHeldByKey = false
            if (!isNdsPeekHeldByAxis) {
                stopNdsScreenPeek()
            }
            return true
        }

        val handled = baseGameScreenViewModel.sendKeyEvent(keyCode, event)
        if (handled) {
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    private fun performSuccessfulActivityFinish() {
        val resultIntent =
            Intent().apply {
                putExtra(PLAY_GAME_RESULT_SESSION_DURATION, System.currentTimeMillis() - startGameTime)
                putExtra(PLAY_GAME_RESULT_GAME, intent.getSerializableExtra(EXTRA_GAME))
                putExtra(PLAY_GAME_RESULT_LEANBACK, intent.getBooleanExtra(EXTRA_LEANBACK, false))
            }

        setResult(RESULT_OK, resultIntent)
        finishAndExitProcess()
    }

    private fun performUnexpectedErrorFinish(exception: Throwable) {
        Timber.e(exception, "Handling java exception in BaseGameActivity")
        val resultIntent =
            Intent().apply {
                putExtra(PLAY_GAME_RESULT_ERROR, exception.message)
            }

        setResult(RESULT_UNEXPECTED_ERROR, resultIntent)
        finishAndExitProcess()
    }

    private fun performErrorFinish(message: String) {
        val resultIntent =
            Intent().apply {
                putExtra(PLAY_GAME_RESULT_ERROR, message)
            }

        setResult(RESULT_ERROR, resultIntent)
        finishAndExitProcess()
    }

    private fun finishAndExitProcess() {
        onFinishTriggered()
        finish()
        overridePendingTransition(0, 0)
        GlobalScope.launch {
            delay(TERMINATION_GRACE_MS)
            GameService.requestTermination()
        }
    }

    private fun disconnectMultiplayerSession() {
        netplayFrameObserverJob?.cancel()
        netplayFrameObserverJob = null
        val session = multiplayerSession
        if (GameViewModelTouchControls.activeMultiplayerSession === session) {
            GameViewModelTouchControls.activeMultiplayerSession = null
        }
        session?.close()
        multiplayerSession = null
        activeMultiplayerSessionState.value = null
        netplayFramePacer?.release()
        netplayFramePacer = null
        isMultiplayerClientSession = false
    }

    open fun onFinishTriggered() {
        finishTriggered = true
        stateSyncCoordinator?.close()
        stateSyncCoordinator = null
        disconnectMultiplayerSession()
    }

    override fun onResume() {
        super.onResume()
        if (finishTriggered || baseGameScreenViewModel.isFinishRequested()) {
            return
        }
        isActivityResumed = true
        if (isEmulationReady && !finishTriggered) {
            stateSyncCoordinator?.setActive(true)
        }
        multiplayerSession?.sendPause(false)
    }

    override fun onPause() {
        isActivityResumed = false
        stateSyncCoordinator?.setActive(false)
        multiplayerSession?.sendPause(true)
        stopNdsScreenPeek()
        super.onPause()
    }

    override fun onStop() {
        if (!finishTriggered && !baseGameScreenViewModel.isFinishRequested() && !isFinishing && !isChangingConfigurations && !isMultiplayerClientSession && multiplayerSession == null) {
            baseGameScreenViewModel.requestBackgroundSave()
        }
        super.onStop()
    }

    override fun onDestroy() {
        stateSyncCoordinator?.close()
        stateSyncCoordinator = null
        disconnectMultiplayerSession()
        if (!isChangingConfigurations) {
            GameService.requestTermination()
        }
        super.onDestroy()
    }

    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?,
    ) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == DIALOG_REQUEST) {
            Timber.i("Game menu dialog response: ${data?.extras.dump()}")
            if (data?.getBooleanExtra(GameMenuContract.RESULT_RESET, false) == true) {
                GlobalScope.launch {
                    baseGameScreenViewModel.reset()
                    if (multiplayerSession?.isHost == true) {
                        multiplayerSession?.sendReset()
                    }
                }
            }
            if (data?.hasExtra(GameMenuContract.RESULT_SAVE) == true) {
                GlobalScope.launch {
                    baseGameScreenViewModel.saveSlot(data.getIntExtra(GameMenuContract.RESULT_SAVE, 0))
                }
            }
            if (data?.hasExtra(GameMenuContract.RESULT_LOAD) == true) {
                GlobalScope.launch {
                    baseGameScreenViewModel.loadSlot(data.getIntExtra(GameMenuContract.RESULT_LOAD, 0))
                    if (multiplayerSession?.isHost == true) {
                        multiplayerSession?.requestResync()
                    }
                }
            }
            if (data?.getBooleanExtra(GameMenuContract.RESULT_MP_RESYNC, false) == true) {
                multiplayerSession?.requestResync()
                floatingNoticeState.value = "Ressincronizando partida..."
            }
            if (data?.getBooleanExtra(GameMenuContract.RESULT_MP_TOGGLE_SPECTATOR, false) == true) {
                multiplayerSession?.requestToggleSpectatorOrPlay()
            }
            if (data?.getBooleanExtra(GameMenuContract.RESULT_MP_DISCONNECT, false) == true) {
                disconnectMultiplayerSession()
                floatingNoticeState.value = "Desconectado da sala. Continuando localmente."
            }
            if (data?.getBooleanExtra(GameMenuContract.RESULT_QUIT, false) == true) {
                if (isMultiplayerClientSession) {
                    performSuccessfulActivityFinish()
                } else {
                    baseGameScreenViewModel.requestFinish()
                }
            }
            if (data?.hasExtra(GameMenuContract.RESULT_CHANGE_DISK) == true) {
                val index = data.getIntExtra(GameMenuContract.RESULT_CHANGE_DISK, 0)
                baseGameScreenViewModel.retroGameView.retroGameView?.changeDisk(index)
            }
            if (data?.hasExtra(GameMenuContract.RESULT_ENABLE_AUDIO) == true) {
                baseGameScreenViewModel.retroGameView.retroGameView?.apply {
                    this.audioEnabled =
                        data.getBooleanExtra(
                            GameMenuContract.RESULT_ENABLE_AUDIO,
                            true,
                        )
                }
            }
            if (data?.hasExtra(GameMenuContract.RESULT_ENABLE_FAST_FORWARD) == true) {
                baseGameScreenViewModel.retroGameView.retroGameView?.apply {
                    val fastForwardEnabled =
                        data.getBooleanExtra(
                            GameMenuContract.RESULT_ENABLE_FAST_FORWARD,
                            false,
                        )
                    this.frameSpeed = if (fastForwardEnabled) 2 else 1
                }
            }
            if (data?.getBooleanExtra(GameMenuContract.RESULT_EDIT_TOUCH_CONTROLS, false) == true) {
                baseGameScreenViewModel.showEditControls(true)
            }
            if (data?.hasExtra(GameMenuContract.RESULT_CHANGE_TILT_CONFIG) == true) {
                val tiltConfig = data.serializable<TiltConfiguration>(GameMenuContract.RESULT_CHANGE_TILT_CONFIG)
                baseGameScreenViewModel.changeTiltConfiguration(tiltConfig!!)
            }
        }
    }

    @Composable
    private fun MultiplayerHudPill(
        hud: NetplayHudState,
        modifier: Modifier = Modifier,
    ) {
        val roleBadge =
            when (hud.role) {
                NetplayRole.HOST -> "HOST P1"
                NetplayRole.SPECTATOR -> "ESPECTADOR"
                NetplayRole.PLAYER -> "P${hud.localPortIndex + 1}"
            }
        val accentColor =
            when {
                hud.isPeerConnected -> Color(0xFF34D399)
                hud.isConnecting -> Color(0xFFFBBF24)
                else -> Color(0xFF38BDF8)
            }
        val showWaitingAddress =
            hud.role == NetplayRole.HOST && !hud.isPeerConnected && hud.roomAddress.isNotBlank()

        Surface(
            color = Color(0xCC0B111E),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.7f)),
            modifier = modifier,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = roleBadge,
                        color = accentColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "${hud.connectedPlayers}/${hud.maxPlayers}",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (hud.transportMode.isNotBlank()) {
                        val isLockstep = hud.transportMode.contains("LOCKSTEP", ignoreCase = true)
                        Text(
                            text = hud.transportMode,
                            color = if (isLockstep) Color(0xFF22D3EE) else Color(0xFF93C5FD),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    val telemetryText =
                        buildString {
                            hud.pingMs?.let { append("${it}ms") }
                            if (hud.delayFrames > 0) {
                                if (isNotEmpty()) append(" • ")
                                append("${hud.delayFrames}f")
                            }
                        }
                    if (telemetryText.isNotEmpty()) {
                        Text(
                            text = telemetryText,
                            color = Color(0xFFCBD5E1),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                if (showWaitingAddress) {
                    Text(
                        text = hud.roomAddress,
                        color = Color(0xFF94A3B8),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }

    companion object {
        const val DIALOG_REQUEST = 100

        private const val EXTRA_GAME = "GAME"
        private const val EXTRA_LOAD_SAVE = "LOAD_SAVE"
        private const val EXTRA_LEANBACK = "LEANBACK"
        private const val EXTRA_SYSTEM_CORE_CONFIG = "EXTRA_SYSTEM_CORE_CONFIG"
        private const val EXTRA_MULTIPLAYER_SESSION = "EXTRA_MULTIPLAYER_SESSION"
        private const val EXTRA_MULTIPLAYER_SESSION_TOKEN = "EXTRA_MULTIPLAYER_SESSION_TOKEN"

        private val consumedSessionTokens = java.util.Collections.synchronizedSet(HashSet<String>())

        private const val DESMUME_SCREEN_LAYOUT_KEY = "desmume_screens_layout"
        private const val DESMUME_LAYOUT_TOP_ONLY = "top only"
        private const val DESMUME_LAYOUT_BOTTOM_ONLY = "bottom only"
        private const val MELONDS_SCREEN_LAYOUT_KEY = "melonds_screen_layout1"
        private const val MELONDS_LAYOUT_TOP_ONLY = "top"
        private const val MELONDS_LAYOUT_BOTTOM_ONLY = "bottom"
        private const val NDS_PEEK_TRIGGER_PRESS_THRESHOLD = 0.5f
        private const val NDS_PEEK_TRIGGER_RELEASE_THRESHOLD = 0.35f

        const val REQUEST_PLAY_GAME = 1001
        const val PLAY_GAME_RESULT_SESSION_DURATION = "PLAY_GAME_RESULT_SESSION_DURATION"
        const val PLAY_GAME_RESULT_GAME = "PLAY_GAME_RESULT_GAME"
        const val PLAY_GAME_RESULT_LEANBACK = "PLAY_GAME_RESULT_LEANBACK"
        const val PLAY_GAME_RESULT_ERROR = "PLAY_GAME_RESULT_ERROR"

        const val RESULT_ERROR = Activity.RESULT_FIRST_USER + 2
        const val RESULT_UNEXPECTED_ERROR = Activity.RESULT_FIRST_USER + 3

        private const val TERMINATION_GRACE_MS = 600L

        fun launchGame(
            activity: Activity,
            systemCoreConfig: SystemCoreConfig,
            game: Game,
            loadSave: Boolean,
            useLeanback: Boolean,
            multiplayerSession: com.swordfish.lemuroid.app.shared.hub.MultiplayerSessionConfig? = null,
            multiplayerSessionToken: String? = null,
        ) {
            val gameActivity =
                if (useLeanback) {
                    TVGameActivity::class.java
                } else {
                    GameActivity::class.java
                }
            activity.startActivityForResult(
                Intent(activity, gameActivity).apply {
                    putExtra(EXTRA_GAME, game)
                    putExtra(EXTRA_LOAD_SAVE, loadSave)
                    putExtra(EXTRA_LEANBACK, useLeanback)
                    putExtra(EXTRA_SYSTEM_CORE_CONFIG, systemCoreConfig)
                    if (multiplayerSession != null) {
                        putExtra(EXTRA_MULTIPLAYER_SESSION, multiplayerSession)
                        if (multiplayerSessionToken != null) {
                            putExtra(EXTRA_MULTIPLAYER_SESSION_TOKEN, multiplayerSessionToken)
                        }
                    }
                },
                REQUEST_PLAY_GAME,
            )
            activity.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        }
    }
}
