package com.swordfish.lemuroid.app.tv.main

import com.swordfish.lemuroid.app.mobile.shared.compose.ui.DescriptionScrollHost
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.DescriptionScrollInput
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.flowWithLifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.fragment.NavHostFragment
import coil.imageLoader
import com.swordfish.lemuroid.R
import com.swordfish.lemuroid.app.mobile.feature.shortcuts.ShortcutsGenerator
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.AppTheme
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.FrontendTheme
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.LocalFrontendTheme
import com.swordfish.lemuroid.app.shared.GameInteractor
import com.swordfish.lemuroid.app.shared.game.BaseGameActivity
import com.swordfish.lemuroid.app.shared.game.GameLauncher
import com.swordfish.lemuroid.app.shared.hub.HubConfigManager
import com.swordfish.lemuroid.app.shared.hub.InitialHubScreen
import com.swordfish.lemuroid.app.shared.hub.LocadoraWebActivity
import com.swordfish.lemuroid.app.shared.hub.MultiplayerHubScreen
import com.swordfish.lemuroid.app.shared.library.LibraryIndexScheduler
import com.swordfish.lemuroid.app.shared.main.BusyActivity
import com.swordfish.lemuroid.app.shared.main.GameLaunchTaskHandler
import com.swordfish.lemuroid.app.shared.settings.StorageFrameworkPickerLauncher
import com.swordfish.lemuroid.app.tv.channel.ChannelUpdateWork
import com.swordfish.lemuroid.app.tv.favorites.TVFavoritesFragment
import com.swordfish.lemuroid.app.tv.folderpicker.TVFolderPickerLauncher
import com.swordfish.lemuroid.app.tv.games.TVGamesFragment
import com.swordfish.lemuroid.app.tv.home.TVHomeFragment
import com.swordfish.lemuroid.app.tv.search.TVSearchFragment
import com.swordfish.lemuroid.app.tv.settings.TVSettingsActivity
import com.swordfish.lemuroid.app.tv.shared.BaseTVActivity
import com.swordfish.lemuroid.app.tv.shared.TVHelper
import com.swordfish.lemuroid.common.coroutines.launchOnState
import com.swordfish.lemuroid.common.coroutines.safeCollect
import com.swordfish.lemuroid.common.coroutines.safeLaunch
import com.swordfish.lemuroid.lib.injection.PerActivity
import com.swordfish.lemuroid.lib.injection.PerFragment
import com.swordfish.lemuroid.lib.library.SystemID
import com.swordfish.lemuroid.lib.library.covers.CustomCoverManager
import com.swordfish.lemuroid.lib.library.db.RetrogradeDatabase
import com.swordfish.lemuroid.lib.library.db.entity.Game
import com.swordfish.lemuroid.lib.preferences.PerformanceProfileManager
import com.swordfish.lemuroid.lib.preferences.SharedPreferencesHelper
import dagger.Provides
import dagger.android.ContributesAndroidInjector
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject

@OptIn(DelicateCoroutinesApi::class)
class MainTVActivity : BaseTVActivity(), BusyActivity, DescriptionScrollHost {
    override val descriptionScroll = DescriptionScrollInput()

    override fun dispatchGenericMotionEvent(event: android.view.MotionEvent): Boolean {
        val handledDescription =
            activeHubSection.value == TVHubSection.PLAY &&
                activeFrontendTheme.value != FrontendTheme.DEFAULT &&
                hasWindowFocus() &&
                descriptionScroll.dispatch(event)
        // One joystick event can carry both sticks. Always deliver navigation axes as well.
        val handledNavigation = super.dispatchGenericMotionEvent(event)
        return handledDescription || handledNavigation
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        if (!hasFocus) {
            descriptionScroll.stop()
            resetUnhandledControllerBack()
        }
        super.onWindowFocusChanged(hasFocus)
    }

    override fun onPause() {
        descriptionScroll.stop()
        resetUnhandledControllerBack()
        super.onPause()
    }

    @Inject
    lateinit var gameLaunchTaskHandler: GameLaunchTaskHandler

    @Inject
    lateinit var retrogradeDb: RetrogradeDatabase

    @Inject
    lateinit var gameInteractor: GameInteractor

    private enum class TVHubSection { HUB, PLAY, MULTIPLAYER }

    var mainViewModel: MainTVViewModel? = null
    private var exitDialog: android.app.AlertDialog? = null
    private var themedComposeInitialized = false
    private val activeFrontendTheme = mutableStateOf(FrontendTheme.DEFAULT)
    private val activeHubSection = mutableStateOf(TVHubSection.HUB)
    private val romFolderGate by lazy { com.swordfish.lemuroid.app.shared.hub.RomFolderGate(this) }
    private val folderResumeRevision = mutableStateOf(0)
    private val isForegroundVisible = mutableStateOf(true)

    override fun activity(): Activity = this

    override fun isBusy(): Boolean = mainViewModel?.inProgress?.value ?: false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Register before the NavHost so its inner navigation has first refusal.
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (activeHubSection.value != TVHubSection.HUB) {
                    activeHubSection.value = TVHubSection.HUB
                    applyFrontendThemeMode()
                }
                // On the main Hub screen, Back/B must not exit the app; exit is only via the Sair button.
            }
        })
        savedInstanceState?.getString("dashboard-section")?.let { saved ->
            activeHubSection.value = TVHubSection.entries.firstOrNull { it.name == saved } ?: TVHubSection.HUB
        }
        setContentView(R.layout.activity_tv_main)
        window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener(nativeGridFocusListener)

        val factory = MainTVViewModel.Factory(applicationContext)
        mainViewModel = ViewModelProvider(this, factory).get(MainTVViewModel::class.java)

        HubConfigManager.bindDatabase(retrogradeDb)
        launchOnState(Lifecycle.State.CREATED) {
            HubConfigManager.ensureIndexedGamesLoaded(retrogradeDb)
        }

        launchOnState(Lifecycle.State.CREATED) {
            mainViewModel?.inProgress?.safeCollect {
                findViewById<View>(R.id.tv_loading).isVisible = it
            }
        }

        applyFrontendThemeMode()
        ensureLegacyStoragePermissionsIfNeeded()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("dashboard-section", activeHubSection.value.name)
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()
        isForegroundVisible.value = true
    }

    override fun onResume() {
        super.onResume()
        GameLauncher.pendingLaunchProfile = null
        isForegroundVisible.value = true
        folderResumeRevision.value++
        if (activeHubSection.value != TVHubSection.HUB) {
            romFolderGate.enter(onReady = {}, onBlocked = {
                activeHubSection.value = TVHubSection.HUB
                applyFrontendThemeMode()
            })
        }
        applyFrontendThemeMode()
    }

    override fun onStop() {
        super.onStop()
        runCatching { imageLoader.memoryCache?.clear() }
        runCatching { com.swordfish.lemuroid.app.shared.covers.CoverFallbackInterceptor.clearCaches() }
        runCatching { com.swordfish.lemuroid.app.shared.metadata.GamePresentationRepository.clearTransientCaches() }
        if (!(GameLauncher.pendingLaunchProfile ?: PerformanceProfileManager.getActiveProfile(this)).isQuality) {
            isForegroundVisible.value = false
        }
    }

    private fun confirmExit() {
        if (exitDialog?.isShowing == true || isFinishing) return
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Sair do VideoGame?")
            .setMessage("Deseja voltar à tela principal da TV?")
            .setNegativeButton("Continuar no aplicativo", null)
            .setPositiveButton("Sair") { _, _ -> finish() }
            .create()
        exitDialog = dialog
        dialog.setOnDismissListener { exitDialog = null }
        val dialogBack = com.swordfish.lemuroid.app.shared.hub.BackKeyPressTracker()
        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BUTTON_B) {
                when (event.action) {
                    KeyEvent.ACTION_DOWN -> if (event.isCanceled) dialogBack.reset()
                        else dialogBack.down(keyCode, event.repeatCount, event.downTime)
                    KeyEvent.ACTION_UP -> if (dialogBack.up(keyCode, event.isCanceled, event.downTime)) dialog.dismiss()
                }
                true
            } else false
        }
        dialog.show()
        dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).apply {
            isFocusableInTouchMode = true
            requestFocus()
        }
    }

    private val unhandledControllerBack = com.swordfish.lemuroid.app.shared.hub.BackKeyPressTracker()
    private var unhandledControllerBackDownTime: Long? = null

    private val nativeLibraryShortcutPresses = mutableMapOf<Int, Long>()

    private fun nativeLibraryPage(): androidx.fragment.app.Fragment? {
        if (activeHubSection.value != TVHubSection.PLAY || activeFrontendTheme.value != FrontendTheme.DEFAULT || !window.decorView.hasWindowFocus()) return null
        val host = supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as? NavHostFragment
        val page = host?.childFragmentManager?.primaryNavigationFragment
        return page?.takeIf { it is com.swordfish.lemuroid.app.tv.home.TVHomeFragment || it is com.swordfish.lemuroid.app.tv.games.TVGamesFragment || it is com.swordfish.lemuroid.app.tv.favorites.TVFavoritesFragment }
    }

    private var restoringNativeGridFocus = false
    private val nativeGridFocusListener = android.view.ViewTreeObserver.OnGlobalFocusChangeListener { previous, current ->
        val page = nativeLibraryPage()
        val home = page as? com.swordfish.lemuroid.app.tv.home.TVHomeFragment
        val gridRoot = home?.rowsSupportFragment?.view ?: page?.view
        if (!restoringNativeGridFocus && current != null && gridRoot != null) {
            restoringNativeGridFocus = true
            try { com.swordfish.lemuroid.app.tv.shared.TVGridFocusGuard.restoreIfOutside(gridRoot, previous, current) }
            finally { restoringNativeGridFocus = false }
        }
    }

    private fun handleNativeLibraryShortcut(event: KeyEvent): Boolean {
        val page = nativeLibraryPage() ?: return false
        val home = page as? com.swordfish.lemuroid.app.tv.home.TVHomeFragment
        if (event.keyCode !in setOf(KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_BUTTON_SELECT,
                KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1)) return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && !event.isCanceled) nativeLibraryShortcutPresses[event.keyCode] = event.downTime
        if (event.action == KeyEvent.ACTION_UP && nativeLibraryShortcutPresses.remove(event.keyCode) == event.downTime && !event.isCanceled) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_MENU -> if (home != null) home.openControllerOptions() else
                    startActivity(Intent(this, com.swordfish.lemuroid.app.tv.settings.TVSettingsActivity::class.java))
                KeyEvent.KEYCODE_BUTTON_SELECT -> LibraryIndexScheduler.scheduleLibrarySync(applicationContext)
                KeyEvent.KEYCODE_BUTTON_L1 -> home?.let { it.setSelectedPosition((it.selectedPosition - 1).coerceAtLeast(0)) }
                KeyEvent.KEYCODE_BUTTON_R1 -> home?.let { it.setSelectedPosition((it.selectedPosition + 1).coerceAtMost(((it.adapter?.size() ?: 0) - 1).coerceAtLeast(0))) }
            }
        }
        return true
    }

    // Activity key callbacks are reached only after focused Views/Compose decline the event.
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (handleNativeLibraryShortcut(event)) return true
        if (keyCode != KeyEvent.KEYCODE_BUTTON_B) return super.onKeyDown(keyCode, event)
        if (event.repeatCount == 0) {
            resetUnhandledControllerBack()
            if (!event.isCanceled) {
                unhandledControllerBack.down(keyCode, event.repeatCount)
                unhandledControllerBackDownTime = event.downTime
            }
        }
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (handleNativeLibraryShortcut(event)) return true
        if (keyCode != KeyEvent.KEYCODE_BUTTON_B) return super.onKeyUp(keyCode, event)
        // A prior release can have been consumed by a View. Match this physical press, too.
        val samePress = unhandledControllerBackDownTime == event.downTime
        val navigateBack = unhandledControllerBack.up(keyCode, event.isCanceled || !samePress)
        unhandledControllerBackDownTime = null
        if (navigateBack) onBackPressedDispatcher.onBackPressed()
        return true
    }

    private fun resetUnhandledControllerBack() {
        nativeLibraryShortcutPresses.clear()
        unhandledControllerBack.reset()
        unhandledControllerBackDownTime = null
    }

    override fun onDestroy() {
        window.decorView.viewTreeObserver.removeOnGlobalFocusChangeListener(nativeGridFocusListener)
        exitDialog?.dismiss()
        super.onDestroy()
    }

    private fun ensureNavHostAttached() {
        if (supportFragmentManager.findFragmentById(R.id.nav_host_fragment) != null) return
        val navHost = NavHostFragment.create(R.navigation.tv_navigation)
        val transaction =
            supportFragmentManager.beginTransaction()
                .replace(R.id.nav_host_fragment, navHost)
                .setPrimaryNavigationFragment(navHost)
        if (supportFragmentManager.isStateSaved) {
            transaction.commitAllowingStateLoss()
        } else {
            transaction.commitNow()
        }
    }

    private fun applyFrontendThemeMode() {
        val prefs = SharedPreferencesHelper.getSharedPreferences(this)
        val themeKey = prefs.getString(getString(R.string.pref_key_frontend_theme), null)
        val theme = FrontendTheme.fromKey(themeKey)
        activeFrontendTheme.value = theme

        val navHostView = findViewById<View>(R.id.nav_host_fragment)
        val themedComposeView = findViewById<ComposeView>(R.id.tv_themed_compose)

        val showNativeDefaultPlay =
            activeHubSection.value == TVHubSection.PLAY && theme == FrontendTheme.DEFAULT

        if (showNativeDefaultPlay) {
            ensureNavHostAttached()
            val wasNavHostHidden = navHostView.visibility != View.VISIBLE
            if (themedComposeView.hasFocus()) {
                themedComposeView.clearFocus()
            }
            themedComposeView.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            themedComposeView.isFocusable = false
            themedComposeView.isFocusableInTouchMode = false
            themedComposeView.visibility = View.GONE

            (navHostView as? ViewGroup)?.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            navHostView.visibility = View.VISIBLE
            if (wasNavHostHidden && !navHostView.hasFocus()) {
                navHostView.requestFocus()
            }
        } else {
            if (navHostView.hasFocus()) {
                navHostView.clearFocus()
            }
            (navHostView as? ViewGroup)?.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            navHostView.visibility = View.GONE

            themedComposeView.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            themedComposeView.isFocusable = true
            themedComposeView.isFocusableInTouchMode = true
            themedComposeView.visibility = View.VISIBLE

            if (!themedComposeInitialized) {
                themedComposeInitialized = true
                themedComposeView.setViewCompositionStrategy(
                    ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed,
                )
                themedComposeView.setContent {
                    val browserState = rememberSaveableStateHolder()
                    val allSystemIds = remember { SystemID.entries.map { it.dbname } }
                    val needsHubCounts = activeHubSection.value == TVHubSection.HUB
                    val needsFullLibrary = activeHubSection.value == TVHubSection.MULTIPLAYER
                    val systemCounts by remember(needsHubCounts) {
                        if (needsHubCounts) retrogradeDb.gameDao().selectSystemsWithCount()
                            .distinctUntilChanged()
                            .flowWithLifecycle(lifecycle, Lifecycle.State.RESUMED)
                        else kotlinx.coroutines.flow.flowOf(emptyList())
                    }.collectAsState(initial = emptyList())
                    val librarySnapshot by remember(needsFullLibrary) {
                        if (needsFullLibrary) retrogradeDb.gameDao().selectBySystemsList(allSystemIds)
                            .flowWithLifecycle(lifecycle, Lifecycle.State.RESUMED)
                        else kotlinx.coroutines.flow.flowOf<List<Game>?>(null)
                    }.collectAsState(initial = null)
                    val allGames = librarySnapshot.orEmpty()

                    androidx.compose.runtime.LaunchedEffect(librarySnapshot, needsFullLibrary) {
                        val snapshot = librarySnapshot
                        if (needsFullLibrary && snapshot != null) {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                HubConfigManager.updateIndexedGamesSnapshot(snapshot)
                            }
                        }
                    }

                    val tvSyncInProgress by remember {
                        mainViewModel?.inProgress ?: kotlinx.coroutines.flow.flowOf(false)
                    }.collectAsState(initial = false)
                    val hubFolderDisplayPath = remember(tvSyncInProgress, activeHubSection.value, folderResumeRevision.value) {
                        HubConfigManager.getReadableGlobalRomFolder(this@MainTVActivity)
                    }

                    if (isForegroundVisible.value) {
                        AppTheme {
                            CompositionLocalProvider(LocalFrontendTheme provides activeFrontendTheme.value) {
                                when (activeHubSection.value) {
                                    TVHubSection.HUB -> browserState.SaveableStateProvider("hub") {
                                        InitialHubScreen(
                                            activeTheme = activeFrontendTheme.value,
                                            totalGames = systemCounts.sumOf { it.count },
                                            totalSystems = systemCounts.count { it.count > 0 },
                                            folderDisplayPath = hubFolderDisplayPath,
                                            onSelectTheme = { chosen ->
                                                HubConfigManager.setActiveTheme(this@MainTVActivity, chosen)
                                                activeFrontendTheme.value = chosen
                                            },
                                            onPickGlobalFolder = {
                                                if (TVHelper.isSAFSupported(this@MainTVActivity)) {
                                                    StorageFrameworkPickerLauncher.pickFolder(this@MainTVActivity)
                                                } else {
                                                    TVFolderPickerLauncher.pickFolder(this@MainTVActivity)
                                                }
                                            },
                                            onSyncLibrary = {
                                                LibraryIndexScheduler.scheduleLibrarySync(applicationContext)
                                            },
                                            isSyncingLibrary = tvSyncInProgress,
                                            onOpenSettings = {
                                                startActivity(Intent(this@MainTVActivity, TVSettingsActivity::class.java))
                                            },
                                            onOpenPlay = {
                                                activeHubSection.value = TVHubSection.PLAY
                                                applyFrontendThemeMode()
                                            },
                                            onOpenLocadora = {
                                                startActivity(Intent(this@MainTVActivity, LocadoraWebActivity::class.java))
                                            },
                                            onOpenMultiplayer = {
                                                activeHubSection.value = TVHubSection.MULTIPLAYER
                                            },
                                            onRequestExit = { confirmExit() },
                                            isTvMode = true,
                                        )
                                    }

                                    TVHubSection.PLAY -> if (activeFrontendTheme.value != FrontendTheme.DEFAULT) {
                                        browserState.SaveableStateProvider("game-browser") {
                                            TVThemedFrontend(
                                                retrogradeDb = retrogradeDb,
                                                gameInteractor = gameInteractor,
                                                onOpenSettings = {
                                                    startActivity(Intent(this@MainTVActivity, TVSettingsActivity::class.java))
                                                },
                                                onRequestExit = {
                                                    activeHubSection.value = TVHubSection.HUB
                                                    applyFrontendThemeMode()
                                                },
                                                onRescan = {
                                                    LibraryIndexScheduler.scheduleLibrarySync(applicationContext)
                                                },
                                            )
                                        }
                                    }

                                    TVHubSection.MULTIPLAYER -> if (librarySnapshot == null) {
                                        com.swordfish.lemuroid.app.shared.ui.PixelLoadingScreen("Preparando o modo online…")
                                    } else browserState.SaveableStateProvider("multiplayer") {
                                        MultiplayerHubScreen(
                                            activeTheme = activeFrontendTheme.value,
                                            localGames = allGames,
                                            onLaunchGame = { game, token -> gameInteractor.onGamePlay(game, token) },
                                            onBackToHub = { activeHubSection.value = TVHubSection.HUB },
                                            isTvMode = true,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (!themedComposeView.hasFocus()) {
                themedComposeView.requestFocus()
            }
            themedComposeView.post {
                if (themedComposeView.visibility == View.VISIBLE && !themedComposeView.hasFocus()) {
                    themedComposeView.requestFocus()
                }
            }
        }
    }

    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?,
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        when (requestCode) {
            BaseGameActivity.REQUEST_PLAY_GAME -> {
                GlobalScope.safeLaunch {
                    gameLaunchTaskHandler.handleGameFinish(false, this@MainTVActivity, resultCode, data)
                    ChannelUpdateWork.enqueue(applicationContext)
                }
            }
        }
    }

    private fun ensureLegacyStoragePermissionsIfNeeded() {
        if (TVHelper.isSAFSupported(this) || hasLegacyPermissions()) {
            return
        }

        val requestPermission = ActivityResultContracts.RequestPermission()
        val requestPermissionLauncher =
            registerForActivityResult(requestPermission) { isGranted ->
                if (!isGranted) {
                    finish()
                }
            }
        requestPermissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    private fun hasLegacyPermissions(): Boolean {
        val result = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE)
        return result == PackageManager.PERMISSION_GRANTED
    }

    @dagger.Module
    abstract class Module {
        @PerFragment
        @ContributesAndroidInjector(modules = [TVHomeFragment.Module::class])
        abstract fun tvHomeFragment(): TVHomeFragment

        @PerFragment
        @ContributesAndroidInjector(modules = [TVGamesFragment.Module::class])
        abstract fun tvGamesFragment(): TVGamesFragment

        @PerFragment
        @ContributesAndroidInjector(modules = [TVSearchFragment.Module::class])
        abstract fun tvSearchFragment(): TVSearchFragment

        @PerFragment
        @ContributesAndroidInjector(modules = [TVFavoritesFragment.Module::class])
        abstract fun tvFavoritesFragment(): TVFavoritesFragment

        @dagger.Module
        companion object {
            @Provides
            @PerActivity
            @JvmStatic
            fun gameInteractor(
                activity: MainTVActivity,
                retrogradeDb: RetrogradeDatabase,
                shortcutsGenerator: ShortcutsGenerator,
                gameLauncher: GameLauncher,
                customCoverManager: CustomCoverManager,
            ) = GameInteractor(activity, retrogradeDb, true, shortcutsGenerator, gameLauncher, customCoverManager)
        }
    }
}
