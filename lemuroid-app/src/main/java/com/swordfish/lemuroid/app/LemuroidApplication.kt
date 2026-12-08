package com.swordfish.lemuroid.app

import android.annotation.SuppressLint
import android.content.ComponentCallbacks2
import android.content.Context
import android.os.Build
import android.webkit.WebView
import androidx.startup.AppInitializer
import androidx.work.WorkManagerInitializer
import androidx.work.ListenableWorker
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.google.android.material.color.DynamicColors
import com.swordfish.lemuroid.app.shared.covers.CoverFallbackInterceptor
import com.swordfish.lemuroid.app.shared.covers.CoverUtils
import com.swordfish.lemuroid.app.shared.hub.AppEntrySessionTracker
import com.swordfish.lemuroid.app.shared.hub.HubConfigManager
import com.swordfish.lemuroid.app.shared.startup.DebugInitializer
import com.swordfish.lemuroid.app.shared.startup.GameProcessInitializer
import com.swordfish.lemuroid.app.shared.startup.MainProcessInitializer
import com.swordfish.lemuroid.app.utils.android.isLocadoraProcess
import com.swordfish.lemuroid.app.utils.android.isMainProcess
import com.swordfish.lemuroid.ext.feature.context.ContextHandler
import com.swordfish.lemuroid.lib.injection.HasWorkerInjector
import com.swordfish.lemuroid.lib.preferences.PerformanceProfileManager
import dagger.android.AndroidInjector
import dagger.android.DispatchingAndroidInjector
import dagger.android.support.DaggerApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

class LemuroidApplication : DaggerApplication(), HasWorkerInjector, ImageLoaderFactory {
    @Inject
    lateinit var workerInjector: DispatchingAndroidInjector<ListenableWorker>

    @Inject
    lateinit var gameMetadataProvider: dagger.Lazy<com.swordfish.lemuroid.lib.library.metadata.GameMetadataProvider>

    @Inject
    lateinit var retrogradeDatabase: dagger.Lazy<com.swordfish.lemuroid.lib.library.db.RetrogradeDatabase>

    private val appStartupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @SuppressLint("CheckResult")
    override fun onCreate() {
        if (isLocadoraProcess() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { WebView.setDataDirectorySuffix("locadora") }
        }
        super.onCreate()

        val mainProcess = isMainProcess()
        val locadoraProcess = isLocadoraProcess()
        if (mainProcess) {
            // Activities observe WorkManager immediately; its provider is disabled in the manifest.
            // Keep essential initialization and the debug thread policy on the main thread.
            AppInitializer.getInstance(this).initializeComponent(WorkManagerInitializer::class.java)
            AppInitializer.getInstance(this).initializeComponent(DebugInitializer::class.java)
            AppEntrySessionTracker.install(this)
            appStartupScope.launch {
                delay(1500L)
                runCatching {
                    AppInitializer.getInstance(this@LemuroidApplication)
                        .initializeComponent(MainProcessInitializer::class.java)
                }
            }
        } else if (locadoraProcess) {
            AppInitializer.getInstance(this).initializeComponent(DebugInitializer::class.java)
            appStartupScope.launch {
                runCatching { HubConfigManager.bindDatabase(retrogradeDatabase.get()) }
            }
        } else {
            AppInitializer.getInstance(this).initializeComponent(GameProcessInitializer::class.java)
        }

        runCatching { PerformanceProfileManager.ensureInitialized(this) }

        DynamicColors.applyToActivitiesIfAvailable(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE) {
            runCatching { CoverFallbackInterceptor.clearCaches() }
            runCatching { com.swordfish.lemuroid.app.shared.metadata.GamePresentationRepository.clearTransientCaches() }
        }
        if (
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
        ) {
            releaseHeavyUiCaches()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        runCatching { CoverFallbackInterceptor.clearCaches() }
        runCatching { com.swordfish.lemuroid.app.shared.metadata.GamePresentationRepository.clearTransientCaches() }
        releaseHeavyUiCaches()
    }

    private fun releaseHeavyUiCaches() {
        runCatching { coil.Coil.imageLoader(this).memoryCache?.clear() }
        runCatching { com.swordfish.lemuroid.app.mobile.shared.compose.ui.Hardware3DRenderer.clearMeshCache() }
        runCatching { com.swordfish.lemuroid.app.mobile.shared.compose.ui.clearConsole3DMeshCache() }
    }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        ContextHandler.attachBaseContext(base)
    }

    override fun applicationInjector(): AndroidInjector<out DaggerApplication> {
        return DaggerLemuroidApplicationComponent.builder().create(this)
    }

    override fun workerInjector(): AndroidInjector<ListenableWorker> = workerInjector

    override fun newImageLoader(): ImageLoader {
        return CoverUtils.buildImageLoader(applicationContext)
    }
}
