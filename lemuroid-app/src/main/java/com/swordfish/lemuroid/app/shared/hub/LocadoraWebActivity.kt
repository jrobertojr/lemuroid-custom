package com.swordfish.lemuroid.app.shared.hub

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.DocumentsContract
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AlertDialog
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.documentfile.provider.DocumentFile
import coil.imageLoader
import com.swordfish.lemuroid.app.LemuroidApplication
import com.swordfish.lemuroid.app.shared.covers.CoverFallbackInterceptor
import com.swordfish.lemuroid.app.shared.metadata.CoverDiskCache
import com.swordfish.lemuroid.app.utils.android.isLocadoraProcess
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Embedded Locadora (19 - RomDownloader) Activity inside the single Lemuroid APK.
 *
 * - Serves bundled `assets/locadoura/` via `https://locadoura.local/` (zero CORS issues, zero Capacitor dep).
 * - Bridges `window.Capacitor.Plugins.LocadouraNative` to Lemuroid's shared global SAF folder.
 * - Injects the active [com.swordfish.lemuroid.app.mobile.shared.compose.ui.FrontendTheme] palette so
 *   Locadora visually follows the theme selected on the Initial Hub.
 * - Releases the page on exit before entering emulation on memory-constrained TVs.
 */
class LocadoraWebActivity : AppCompatActivity() {
    private var rootContainer: FrameLayout? = null
    private var webView: WebView? = null
    private var loadingView: View? = null
    private val mediaRequests = kotlinx.coroutines.SupervisorJob()
    private val ioExecutor = Executors.newFixedThreadPool(4)
    private val cancelFlags = ConcurrentHashMap<String, AtomicBoolean>()
    private val activeConnections = ConcurrentHashMap<String, HttpURLConnection>()
    private val pendingPayloads = ConcurrentHashMap<String, ByteArray>()
    private val pendingPayloadOrder = ConcurrentLinkedDeque<String>()
    private val pendingPayloadBytes = AtomicLong(0L)
    private var lastRendererRecoveryMs = 0L
    private var pendingPickCallbackId: String? = null
    private var pendingPickKey: String? = null
    private val romFolderGate by lazy { RomFolderGate(this) }
    private val backKeyPressTracker = BackKeyPressTracker()
    private var backDispatchInFlight = false
    private var lastRightStickY = 0f
    private var exitDialog: AlertDialog? = null
    // Guarded by cancelFlags so closing cannot race a newly queued download.
    private var exitCommitted = false
    private lateinit var repoStore: LocadoraRepoStore
    private lateinit var httpBridge: LocadoraHttpBridge

    private val pickFolderLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val cbId = pendingPickCallbackId
            pendingPickCallbackId = null
            val folderKey = pendingPickKey
            pendingPickKey = null
            val treeUri = result.data?.data
            if (result.resultCode != Activity.RESULT_OK || treeUri == null) {
                cbId?.let { resolveJsPromise(it, JSONObject().put("cancelled", true)) }
                return@registerForActivityResult
            }
            lifecycleScope.launch {
                val saved = runCatching {
                    withContext(Dispatchers.IO) {
                        com.swordfish.lemuroid.lib.preferences.RomFolderPreferences.retainPermission(
                            this@LocadoraWebActivity, treeUri, result.data!!.flags,
                        )
                        check(DocumentFile.fromTreeUri(this@LocadoraWebActivity, treeUri)
                            ?.let { it.isDirectory && it.canRead() } == true)
                        if (folderKey == "games") {
                            com.swordfish.lemuroid.lib.preferences.RomFolderPreferences.save(this@LocadoraWebActivity, treeUri)
                            com.swordfish.lemuroid.app.shared.library.LibraryIndexScheduler.scheduleLibrarySync(applicationContext)
                        }
                    }
                }
                if (isFinishing || isDestroyed) return@launch
                if (saved.isFailure) {
                    cbId?.let { rejectJsPromise(it, "Não foi possível manter o acesso à pasta. Selecione novamente e permita o acesso.") }
                    return@launch
                }
                cbId?.let {
                    resolveJsPromise(it, JSONObject().put("cancelled", false)
                        .put("uri", treeUri.toString()).put("displayPath", readableUriPath(treeUri)))
                }
            }
        }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pending-folder-key", pendingPickKey)
        outState.putString("pending-folder-callback", pendingPickCallbackId)
        super.onSaveInstanceState(outState)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingPickKey = savedInstanceState?.getString("pending-folder-key")
        pendingPickCallbackId = savedInstanceState?.getString("pending-folder-callback")
        applyImmersiveFullScreen()
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() = handleBackNavigation()
            },
        )

        repoStore = LocadoraRepoStore(this)
        httpBridge = LocadoraHttpBridge(this, repoStore)

        trimMemoryForWebView()
        ioExecutor.execute {
            runCatching {
                (application as? LemuroidApplication)?.retrogradeDatabase?.get()?.let { db ->
                    HubConfigManager.bindDatabase(db)
                }
            }
            runCatching { CoverDiskCache.warmUpAndPrune(applicationContext) }
        }

        val activeTheme = HubConfigManager.getActiveTheme(this)
        val visuals = HubConfigManager.visualsFor(activeTheme)
        val globalFolderUri = HubConfigManager.getGlobalRomFolderUri(this).orEmpty()

        val content = FrameLayout(this)
        rootContainer = content
        setContentView(content)
        romFolderGate.enter(
            onReady = { attachFreshWebView(visuals, globalFolderUri, showLoading = true) },
            closeOnDismiss = true,
        )
    }

    private fun trimMemoryForWebView() {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val constrained = isAndroidTvDevice() || (am?.isLowRamDevice == true) || Build.SUPPORTED_64_BIT_ABIS.isEmpty()
        if (constrained) {
            runCatching { applicationContext.imageLoader.memoryCache?.clear() }
            runCatching { CoverFallbackInterceptor.clearCaches() }
            runCatching { com.swordfish.lemuroid.app.mobile.shared.compose.ui.Hardware3DRenderer.clearMeshCache() }
            runCatching { com.swordfish.lemuroid.app.mobile.shared.compose.ui.clearConsole3DMeshCache() }
        }
    }

    private fun stashNativePayload(bytes: ByteArray): String {
        val token = UUID.randomUUID().toString()
        pendingPayloads[token] = bytes
        pendingPayloadOrder.addLast(token)
        var total = pendingPayloadBytes.addAndGet(bytes.size.toLong())
        while (pendingPayloads.size > MAX_PENDING_PAYLOADS || total > MAX_PENDING_PAYLOAD_BYTES) {
            val oldest = pendingPayloadOrder.pollFirst() ?: break
            if (oldest == token) break
            val removed = pendingPayloads.remove(oldest) ?: continue
            total = pendingPayloadBytes.addAndGet(-removed.size.toLong())
        }
        return token
    }

    private fun takeNativePayload(token: String): ByteArray? {
        val bytes = pendingPayloads.remove(token) ?: return null
        pendingPayloadBytes.addAndGet(-bytes.size.toLong())
        return bytes
    }

    private fun clearPendingPayloads() {
        pendingPayloads.clear()
        pendingPayloadOrder.clear()
        pendingPayloadBytes.set(0L)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun attachFreshWebView(
        visuals: HubThemeVisuals,
        globalFolderUri: String,
        showLoading: Boolean,
    ) {
        val content = rootContainer ?: return
        val wv =
            WebView(this).apply {
                layoutParams =
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                setBackgroundColor(android.graphics.Color.parseColor(visuals.webBgHex))
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = false
                    allowFileAccess = false
                    allowContentAccess = true
                    mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                    mediaPlaybackRequiresUserGesture = false
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    if (isAndroidTvDevice() || Build.SUPPORTED_64_BIT_ABIS.isEmpty()) {
                        cacheMode = WebSettings.LOAD_NO_CACHE
                    }
                }
                addJavascriptInterface(NativeBridge(), "LemuroidLocadoraNative")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_BOUND, true)
                }
                webChromeClient = WebChromeClient()
                webViewClient =
                    object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): Boolean {
                            return shouldBlockNavigation(request?.url)
                        }

                        @Suppress("DEPRECATION")
                        override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean =
                            shouldBlockNavigation(url?.let(Uri::parse))

                        private fun shouldBlockNavigation(uri: Uri?): Boolean {
                            // Both API 23 and newer callbacks keep the native bridge on packaged content.
                            return uri == null || uri.scheme != "https" || uri.host != LOCAL_HOST
                        }

                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): WebResourceResponse? {
                            val uri = request?.url ?: return null
                            if (uri.host != LOCAL_HOST) return null
                            if (uri.path?.startsWith("/__native_payload/") == true) {
                                val token = uri.path?.removePrefix("/__native_payload/").orEmpty()
                                val bytes = takeNativePayload(token)
                                return if (bytes != null) {
                                    WebResourceResponse(
                                        "text/plain",
                                        "UTF-8",
                                        200,
                                        "OK",
                                        mapOf(
                                            "Cache-Control" to "no-store",
                                            "Access-Control-Allow-Origin" to "https://$LOCAL_HOST",
                                        ),
                                        ByteArrayInputStream(bytes),
                                    )
                                } else {
                                    WebResourceResponse(
                                        "text/plain",
                                        "UTF-8",
                                        404,
                                        "Not Found",
                                        mapOf("Cache-Control" to "no-store"),
                                        ByteArrayInputStream(ByteArray(0)),
                                    )
                                }
                            }
                            if (uri.path?.startsWith("/__game_media/") == true) {
                                return try {
                                    kotlinx.coroutines.runBlocking(mediaRequests + kotlinx.coroutines.Dispatchers.IO) {
                                        com.swordfish.lemuroid.app.shared.metadata.GamePresentationRepository.webImage(this@LocadoraWebActivity, uri)
                                    }
                                } catch (_: Exception) {
                                    WebResourceResponse("image/png", null, 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                                }
                            }
                            val relPath = uri.path?.trimStart('/')?.ifEmpty { "index.html" } ?: "index.html"
                            return runCatching {
                                val stream = BufferedInputStream(assets.open("locadoura/$relPath"), 64 * 1024)
                                val mime = guessMimeType(relPath)
                                val headers = mapOf(
                                    "Access-Control-Allow-Origin" to "*",
                                    "Cache-Control" to "public, max-age=86400",
                                )
                                WebResourceResponse(mime, "UTF-8", 200, "OK", headers, stream)
                            }.getOrElse {
                                WebResourceResponse(
                                    "text/plain",
                                    "UTF-8",
                                    404,
                                    "Not Found",
                                    emptyMap(),
                                    ByteArrayInputStream(ByteArray(0)),
                                )
                            }
                        }

                        override fun onRenderProcessGone(
                            view: WebView?,
                            detail: RenderProcessGoneDetail?,
                        ): Boolean {
                            val didCrash =
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    detail?.didCrash() == true
                                } else {
                                    false
                                }
                            timber.log.Timber.w("Locadora WebView render process gone (didCrash=%s)", didCrash)
                            mediaRequests.cancelChildren()
                            clearPendingPayloads()
                            runCatching { applicationContext.imageLoader.memoryCache?.clear() }
                            runCatching { CoverFallbackInterceptor.clearCaches() }
                            runCatching {
                                ioExecutor.execute {
                                    runCatching { CoverDiskCache.warmUpAndPrune(applicationContext, forceSweep = true) }
                                }
                            }
                            dismissLoadingView()
                            if (view != null) {
                                (view.parent as? ViewGroup)?.removeView(view)
                                runCatching { view.destroy() }
                            }
                            if (webView === view) {
                                webView = null
                            }
                            if (isFinishing || isDestroyed) return true
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastRendererRecoveryMs > RENDERER_RECOVERY_COOLDOWN_MS) {
                                lastRendererRecoveryMs = now
                                Toast.makeText(
                                    this@LocadoraWebActivity,
                                    "Memória da Locadora liberada — recarregando…",
                                    Toast.LENGTH_SHORT,
                                ).show()
                                attachFreshWebView(visuals, globalFolderUri, showLoading = true)
                            } else {
                                Toast.makeText(
                                    this@LocadoraWebActivity,
                                    "A Locadora ficou sem memória e foi fechada.",
                                    Toast.LENGTH_SHORT,
                                ).show()
                                finish()
                            }
                            return true
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                            super.onPageStarted(view, url, favicon)
                            loadingView?.visibility = View.VISIBLE
                        }

                        override fun onPageCommitVisible(view: WebView?, url: String?) {
                            super.onPageCommitVisible(view, url)
                            dismissLoadingView()
                            view?.requestFocus()
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: android.webkit.WebResourceError?,
                        ) {
                            super.onReceivedError(view, request, error)
                            // Let WebView expose the failure instead of trapping Back behind a spinner.
                            if (request?.isForMainFrame == true) dismissLoadingView()
                        }

                        override fun onReceivedHttpError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            errorResponse: WebResourceResponse?,
                        ) {
                            super.onReceivedHttpError(view, request, errorResponse)
                            if (request?.isForMainFrame == true) dismissLoadingView()
                        }

                        override fun onPageFinished(
                            view: WebView?,
                            url: String?,
                        ) {
                            super.onPageFinished(view, url)
                            if (url?.let { Uri.parse(it).host } == LOCAL_HOST) {
                                injectBridgeAndTheme(view, visuals, globalFolderUri)
                            }
                        }
                    }
            }

        webView = wv
        wv.isFocusable = true
        wv.isFocusableInTouchMode = true
        content.addView(wv)
        if (showLoading) {
            val loading = androidx.compose.ui.platform.ComposeView(this).apply {
                // Do not let touches activate unseen catalog entries while its first frame is pending.
                isClickable = true
                setViewCompositionStrategy(androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                setContent {
                    com.swordfish.lemuroid.app.shared.ui.PixelLoadingScreen("Preparando a Locadora…")
                }
            }
            loadingView = loading
            content.addView(loading, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
            ))
        }
        wv.requestFocus()
        val initialMode = resolveEffectiveUiMode(resources.configuration)
        wv.loadUrl("https://$LOCAL_HOST/index.html?mode=$initialMode")
    }

    private fun isAndroidTvDevice(): Boolean {
        val uiModeManager = getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        val isTvUi = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        val hasLeanback = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        return isTvUi || hasLeanback
    }

    private fun resolveEffectiveUiMode(config: Configuration): String {
        if (isAndroidTvDevice()) return "tv"
        return if (config.orientation == Configuration.ORIENTATION_LANDSCAPE) "tv" else "mobile"
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val nextMode = resolveEffectiveUiMode(newConfig)
        webView?.evaluateJavascript(
            "window.__lemuroidNativeMode = '$nextMode'; window.dispatchEvent(new Event('resize'));",
            null,
        )
    }

    private fun dismissLoadingView() {
        val view = loadingView ?: return
        loadingView = null
        (view.parent as? ViewGroup)?.removeView(view)
    }

    private fun injectBridgeAndTheme(
        view: WebView?,
        visuals: HubThemeVisuals,
        globalFolderUri: String,
    ) {
        val effectiveMode = resolveEffectiveUiMode(resources.configuration)
        runCatching {
            ioExecutor.execute {
                val escapedUri = JSONObject.quote(HubConfigManager.getGlobalRomFolderUri(this@LocadoraWebActivity).orEmpty())
                val escapedRootPath = JSONObject.quote(HubConfigManager.getReadableGlobalRomFolder(this@LocadoraWebActivity))
                val discoveredFolders = HubConfigManager.getDiscoveredConsoleFolders(this@LocadoraWebActivity)
                val discoveredFoldersJson = JSONObject(discoveredFolders).toString()
                val folderPlanJson =
                    JSONObject().apply {
                        HubConfigManager.getConsoleFolderPlan(
                            this@LocadoraWebActivity,
                            discoveredFolders = discoveredFolders,
                        ).forEach { (k, v) ->
                            put(k, JSONObject(v))
                        }
                    }.toString()
                timber.log.Timber.i(
                    "LocadoraFolderPlan: games=%d plan=%s",
                    HubConfigManager.getIndexedGamesSnapshot().size,
                    folderPlanJson,
                )
                val appearance = if (visuals.isLight) "light" else "dark"
                val radiusCard = visuals.cornerRadiusDp
                val radiusBtn = (visuals.cornerRadiusDp - 4).coerceAtLeast(4)
                val elevatedHex = if (visuals.isLight) "#ECE9E2" else visuals.webCardHex
                val artFrameHex = if (visuals.isLight) "rgba(24, 24, 27, 0.06)" else "rgba(0, 0, 0, 0.38)"
                val shadowCard = if (visuals.isLight) "0 6px 18px rgba(24, 24, 27, 0.10)" else "0 6px 18px rgba(0, 0, 0, 0.42)"
                val shadowFocus =
                    if (visuals.isLight) {
                        "0 0 0 2.5px ${visuals.webAccentHex}, 0 8px 20px rgba(24, 24, 27, 0.16)"
                    } else {
                        "0 0 0 2.5px ${visuals.webAccentHex}, 0 8px 24px rgba(0, 0, 0, 0.55)"
                    }
                val heroScrim =
                    if (visuals.isLight) {
                        "linear-gradient(90deg, ${visuals.webBgHex} 14%, rgba(245,243,238,0.88) 58%, rgba(245,243,238,0.42) 100%)"
                    } else {
                        "linear-gradient(90deg, ${visuals.webBgHex} 12%, rgba(8,10,16,0.82) 56%, rgba(8,10,16,0.35) 100%)"
                    }
                val rowBg = if (visuals.isLight) "rgba(24, 24, 27, 0.04)" else "rgba(255, 255, 255, 0.04)"
                val rowFocusBg = if (visuals.isLight) "rgba(91, 153, 8, 0.12)" else "rgba(255, 255, 255, 0.10)"
                val footerHintBg = if (visuals.isLight) "rgba(24, 24, 27, 0.05)" else "rgba(0, 0, 0, 0.28)"
                val js =
                    """
                    (function() {
                      try {
                        window.__lemuroidNativeMode = '$effectiveMode';
                        window.__lemuroidNativeMedia = true;
                        window.__lemuroidHubThemeKey = ${JSONObject.quote(visuals.webThemeKey)};
                        window.__lemuroidHubLayoutKey = ${JSONObject.quote(visuals.webLayoutKey)};
                        window.__lemuroidHubAppearance = '$appearance';
                        document.documentElement.setAttribute('data-mode', '$effectiveMode');
                        document.documentElement.setAttribute('data-theme', ${JSONObject.quote(visuals.webThemeKey)});
                        document.documentElement.setAttribute('data-layout', ${JSONObject.quote(visuals.webLayoutKey)});
                        document.documentElement.setAttribute('data-appearance', '$appearance');
                        var s = document.getElementById('lemuroid-hub-theme-override');
                        if (!s) {
                          s = document.createElement('style');
                          s.id = 'lemuroid-hub-theme-override';
                          document.head.appendChild(s);
                        }
                        s.textContent =
                          ':root, html, html[data-theme] {' +
                          ' --bg-app: ${visuals.webBgHex} !important;' +
                          ' --bg-surface: ${visuals.webSurfaceHex} !important;' +
                          ' --bg-card: ${visuals.webCardHex} !important;' +
                          ' --bg-elevated: $elevatedHex !important;' +
                          ' --bg-overlay: ${visuals.webOverlayHex} !important;' +
                          ' --bg-art-frame: $artFrameHex !important;' +
                          ' --text-primary: ${visuals.webTextPrimaryHex} !important;' +
                          ' --text-secondary: ${visuals.webTextSecondaryHex} !important;' +
                          ' --text-muted: ${visuals.webTextMutedHex} !important;' +
                          ' --accent: ${visuals.webAccentHex} !important;' +
                          ' --accent-contrast: ${visuals.webAccentContrastHex} !important;' +
                          ' --accent-2: ${visuals.webAccent2Hex} !important;' +
                          ' --border-color: ${visuals.webBorderHex} !important;' +
                          ' --focus-ring: ${visuals.webAccentHex} !important;' +
                          ' --radius-card: ${radiusCard}px !important;' +
                          ' --radius-btn: ${radiusBtn}px !important;' +
                          ' --shadow-card: $shadowCard !important;' +
                          ' --shadow-focus: $shadowFocus !important;' +
                          '}' +
                          'html[data-theme] .tv-hero-scrim { background: $heroScrim !important; }' +
                          'html[data-theme] .mobile-game-card { border-top: 1px solid ${visuals.webBorderHex} !important; border-bottom: 1px solid ${visuals.webBorderHex} !important; }' +
                          '#mobile-mode-toggle, #tv-mode-mobile-btn { display: none !important; }' +
                          // TV geometry and type live in dashboard.css, shared with browser validation.
                          'html[data-mode="tv"] *, html[data-mode="tv"] *::before, html[data-mode="tv"] *::after { backdrop-filter: none !important; -webkit-backdrop-filter: none !important; }' +
                          'html[data-mode="tv"] .tv-game-card { transition: none !important; box-shadow: none !important; content-visibility: auto !important; contain-intrinsic-size: 128px 192px !important; contain: layout style paint !important; }' +
                          'html[data-mode="tv"] .tv-console-card, html[data-mode="tv"] .tv-top-btn { transition: none !important; box-shadow: none !important; }' +
                          'html[data-mode="tv"] .sidebar { width: min(500px, 64vw) !important; max-width: 500px !important; display: flex !important; flex-direction: column !important; }' +
                          'html[data-mode="tv"] .sidebar-header { padding: 12px 18px !important; }' +
                          'html[data-mode="tv"] .sidebar-tabs { display: flex !important; align-items: center !important; gap: 6px !important; padding: 8px 14px !important; }' +
                          'html[data-mode="tv"] .sidebar-tab-btn { flex: 1 !important; padding: 7px 10px !important; font-size: 12px !important; font-weight: 800 !important; border-radius: 999px !important; }' +
                          'html[data-mode="tv"] .sidebar-body { flex: 1 !important; overflow-y: auto !important; padding: 12px 16px !important; }' +
                          'html[data-mode="tv"] .sb-console-row { width: 100% !important; text-align: left !important; display: flex !important; flex-direction: column !important; gap: 4px !important; padding: 10px 13px !important; border-radius: ${radiusBtn}px !important; border: 1.5px solid ${visuals.webBorderHex} !important; background: $rowBg !important; color: var(--text-primary) !important; cursor: pointer !important; }' +
                          'html[data-mode="tv"] .sb-console-row:focus, html[data-mode="tv"] .sb-console-row.is-focused, html[data-mode="tv"] .sb-btn:focus, html[data-mode="tv"] .sb-btn-secondary:focus, html[data-mode="tv"] .sb-theme-card:focus { outline: none !important; border-color: ${visuals.webAccentHex} !important; box-shadow: 0 0 0 2px ${visuals.webAccentHex} !important; background: $rowFocusBg !important; }' +
                          'html[data-mode="tv"] .sidebar-footer-hints { display: flex !important; align-items: center !important; justify-content: center !important; gap: 12px !important; padding: 8px 14px !important; border-top: 1px solid ${visuals.webBorderHex} !important; font-size: 11px !important; color: var(--text-secondary) !important; background: $footerHintBg !important; }';
                      } catch (e) {}

                      if (!window.__lemuroidBridgeReady) {
                        window.__lemuroidBridgeReady = true;
                        window.__lemuroidNativeKeyBridge = true;
                        window.__lemuroidCbs = {};
                        window.__lemuroidListeners = {};
                        window.__lemuroidCbSeq = 1;
                        window.__lemuroidResolve = function(id, jsonStr) {
                          var cb = window.__lemuroidCbs[id];
                          if (cb) { delete window.__lemuroidCbs[id]; cb.resolve(JSON.parse(jsonStr)); }
                        };
                        window.__lemuroidReject = function(id, msg) {
                          var cb = window.__lemuroidCbs[id];
                          if (cb) { delete window.__lemuroidCbs[id]; cb.reject(new Error(msg)); }
                        };
                        window.__lemuroidEmit = function(eventName, jsonStr) {
                          var list = window.__lemuroidListeners[eventName] || [];
                          var payload = JSON.parse(jsonStr);
                          list.forEach(function(fn) { try { fn(payload); } catch(e) {} });
                        };
                        function callNative(method, args) {
                          return new Promise(function(resolve, reject) {
                            var id = 'cb_' + (window.__lemuroidCbSeq++);
                            window.__lemuroidCbs[id] = { resolve: resolve, reject: reject };
                            window.LemuroidLocadoraNative.invoke(method, id, JSON.stringify(args || {}));
                          });
                        }
                        window.__lemuroidExit = function() { return callNative('closeLocadora'); };
                        window.Capacitor = window.Capacitor || {};
                        window.Capacitor.isNativePlatform = function() { return true; };
                        window.Capacitor.Plugins = window.Capacitor.Plugins || {};
                        window.Capacitor.Plugins.LocadouraNative = {
                          pickFolder: function(opts) { return callNative('pickFolder', opts); },
                          downloadFile: function(opts) { return callNative('downloadFile', opts); },
                          cancelDownload: function(opts) { return callNative('cancelDownload', opts); },
                          scanFolders: function(opts) { return callNative('scanFolders', opts); },
                          getStorageInfo: function(opts) { return callNative('getStorageInfo', opts); },
                          deleteLocalFile: function(opts) { return callNative('deleteLocalFile', opts); },
                          closeLocadora: function() { return callNative('closeLocadora'); },
                          httpRequest: function(opts) {
                            return callNative('httpRequest', opts).then(function(res) {
                              if (res && res.bodyToken) {
                                var token = res.bodyToken;
                                delete res.bodyToken;
                                return fetch('https://$LOCAL_HOST/__native_payload/' + encodeURIComponent(token))
                                  .then(function(r) {
                                    if (!r.ok) throw new Error('HTTP ' + r.status + ' ao ler resposta nativa');
                                    return r.text();
                                  })
                                  .then(function(txt) {
                                    res.body = txt;
                                    return res;
                                  });
                              }
                              return res;
                            });
                          },
                          getRepoConfig: function(opts) { return callNative('getRepoConfig', opts); },
                          toggleRepoSource: function(opts) { return callNative('toggleRepoSource', opts); },
                          saveCustomSource: function(opts) { return callNative('saveCustomSource', opts); },
                          deleteCustomSource: function(opts) { return callNative('deleteCustomSource', opts); },
                          saveApiCredentials: function(opts) { return callNative('saveApiCredentials', opts); },
                          clearHttpCache: function(opts) { return callNative('clearHttpCache', opts); },
                          fetchWebDavDir: function(opts) { return callNative('fetchWebDavDir', opts); },
                          fetchGamelistXml: function(opts) { return callNative('fetchGamelistXml', opts); },
                          hashLocalFile: function(opts) { return callNative('hashLocalFile', opts); },
                          fetchGameMetadata: function(opts) { return callNative('fetchGameMetadata', opts); },
                          addListener: function(eventName, fn) {
                            window.__lemuroidListeners[eventName] = window.__lemuroidListeners[eventName] || [];
                            window.__lemuroidListeners[eventName].push(fn);
                            return Promise.resolve({ remove: function() {
                              var list = window.__lemuroidListeners[eventName] || [];
                              var index = list.indexOf(fn);
                              if (index >= 0) list.splice(index, 1);
                            } });
                          }
                        };
                        window.__lemuroidGlobalRomUri = $escapedUri;
                        window.__lemuroidGlobalRomPath = $escapedRootPath;
                        window.__lemuroidDiscoveredFolders = $discoveredFoldersJson;
                        window.__lemuroidFolderPlan = $folderPlanJson;
                        window.Capacitor.Plugins.LocadouraNative.setConsoleFolderOverride = function(consoleId, uri) {
                          return callNative('setConsoleFolderOverride', { consoleId: consoleId, uri: uri || '' });
                        };
                        try {
                          var rawCfg = localStorage.getItem('locadoura_settings_v1');
                          var cfg = rawCfg ? JSON.parse(rawCfg) : {};
                          cfg.folderUris = cfg.folderUris || {};
                          if ($escapedUri) cfg.folderUris.games = $escapedUri;
                          else delete cfg.folderUris.games;
                          cfg.consoleFolders = Object.assign({}, cfg.consoleFolders || {}, window.__lemuroidDiscoveredFolders || {});
                          localStorage.setItem('locadoura_settings_v1', JSON.stringify(cfg));
                          if (typeof window.__lemuroidReloadSettings === 'function') {
                            window.__lemuroidReloadSettings();
                          }
                        } catch (e) {}
                        window.dispatchEvent(new Event('lemuroid-native-ready'));
                        if (typeof window.__lemuroidSyncLibrary === 'function') {
                          window.__lemuroidSyncLibrary();
                        } else {
                          setTimeout(function() {
                            if (typeof window.__lemuroidSyncLibrary === 'function') {
                              window.__lemuroidSyncLibrary();
                            }
                          }, 450);
                        }
                      }
                    })();
                    """.trimIndent()
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        (view ?: webView)?.evaluateJavascript(js, null)
                    }
                }
            }
        }
    }

    private inner class NativeBridge {
        @JavascriptInterface
        fun invoke(
            method: String,
            cbId: String,
            argsJson: String,
        ) {
            val args = runCatching { JSONObject(argsJson) }.getOrElse { JSONObject() }
            when (method) {
                "closeLocadora" -> runOnUiThread { requestCloseLocadora() }

                "pickFolder" -> {
                    runOnUiThread {
                        pendingPickCallbackId?.let { prevCb ->
                            resolveJsPromise(prevCb, JSONObject().put("cancelled", true))
                        }
                        pendingPickCallbackId = cbId
                        pendingPickKey = args.optString("key", "")
                        val intent =
                            Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                                addFlags(
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                                        Intent.FLAG_GRANT_PREFIX_URI_PERMISSION,
                                )
                            }
                        try {
                            AppEntrySessionTracker.suppressNextEntry()
                            pickFolderLauncher.launch(intent)
                        } catch (e: Exception) {
                            pendingPickCallbackId = null
                            rejectJsPromise(
                                cbId,
                                "Seletor de pastas indisponível neste dispositivo (${e.javaClass.simpleName}).",
                            )
                        }
                    }
                }

                "setConsoleFolderOverride" -> {
                    val cid = args.optString("consoleId", "").trim()
                    val uri = args.optString("uri", "").trim()
                    if (cid.equals("__ALL__", ignoreCase = true)) {
                        HubConfigManager.getConsoleFolderPlan(this@LocadoraWebActivity).keys.forEach { k ->
                            HubConfigManager.clearConsoleFolderUri(this@LocadoraWebActivity, k)
                        }
                    } else if (cid.isNotEmpty()) {
                        if (uri.isEmpty()) {
                            HubConfigManager.clearConsoleFolderUri(this@LocadoraWebActivity, cid)
                        } else {
                            HubConfigManager.setConsoleFolderUri(this@LocadoraWebActivity, cid, uri)
                        }
                    }
                    val updatedPlan = JSONObject()
                    HubConfigManager.getConsoleFolderPlan(this@LocadoraWebActivity).forEach { (k, v) ->
                        updatedPlan.put(k, JSONObject(v))
                    }
                    resolveJsPromise(cbId, JSONObject().put("folderPlan", updatedPlan))
                }

                "cancelDownload" -> {
                    val id = args.optString("id", "")
                    val connection = synchronized(cancelFlags) {
                        cancelFlags[id]?.set(true)
                        activeConnections.remove(id)
                    }
                    runCatching { connection?.disconnect() }
                    resolveJsPromise(cbId, JSONObject().put("cancelled", true))
                }

                "downloadFile" -> {
                    val id = args.optString("id", System.currentTimeMillis().toString())
                    val urlStr = args.optString("url", "")
                    val rawFilename = args.optString("filename", "")
                    val filename = rawFilename.ifBlank { URLUtil.guessFileName(urlStr, null, null) }
                    val treeUriStr =
                        args.optString("treeUri", "").ifBlank {
                            HubConfigManager.getGlobalRomFolderUri(this@LocadoraWebActivity).orEmpty()
                        }
                    val consoleId = args.optString("consoleId", "arcade")
                    val sourceId = args.optString("sourceId", "").takeIf { it.isNotBlank() }
                    val expectedBytes = args.optLong("expectedBytes", 0L).coerceAtLeast(0L)

                    if (urlStr.isBlank()) {
                        rejectJsPromise(cbId, "URL inválida.")
                        return
                    }
                    if (treeUriStr.isBlank()) {
                        rejectJsPromise(cbId, "Configure a pasta global de jogos na Tela Inicial antes de baixar.")
                        return
                    }

                    val flag = AtomicBoolean(false)
                    synchronized(cancelFlags) {
                        if (exitCommitted) {
                            rejectJsPromise(cbId, "A Locadora está sendo fechada. Abra-a novamente para baixar.")
                            return
                        }
                        if (cancelFlags.putIfAbsent(id, flag) != null) {
                            rejectJsPromise(cbId, "Já existe um download ativo com este identificador.")
                            return
                        }
                    }
                    emitDownloadProgress(id, filename, "queued", 0L, 0L, null)
                    try {
                        ioExecutor.execute {
                            downloadIntoSaf(cbId, id, urlStr, filename, treeUriStr, consoleId, flag, sourceId, expectedBytes)
                        }
                    } catch (_: java.util.concurrent.RejectedExecutionException) {
                        cancelFlags.remove(id, flag)
                        emitDownloadProgress(id, filename, "cancelled", 0L, 0L, null)
                        rejectJsPromise(cbId, "A Locadora foi fechada antes de iniciar o download.")
                    }
                }

                "getStorageInfo" -> {
                    ioExecutor.execute {
                        val consoleId = args.optString("consoleId", "snes")
                        val destination = args.optString("treeUri", "").ifBlank {
                            HubConfigManager.getConsoleFolderUri(this@LocadoraWebActivity, consoleId).orEmpty()
                        }.takeIf { it.isNotBlank() }?.let(Uri::parse)
                        val info = SafDownloadStorage.getStorageInfo(this@LocadoraWebActivity, destination)
                        resolveJsPromise(cbId, JSONObject()
                            .put("configured", destination != null)
                            .put("device", storageJson(info.device))
                            .put("destination", storageJson(info.destination)))
                    }
                }

                "scanFolders" -> {
                    val triggerRescan = args.optBoolean("triggerRescan", false)
                    val knownRevision = args.optLong("knownRevision", -1L)
                    if (triggerRescan) {
                        runCatching { LocadoraLibrarySyncReceiver.requestSync(applicationContext) }
                    }
                    if (!triggerRescan && knownRevision > 0L && knownRevision == HubConfigManager.getLibraryRevision()) {
                        resolveJsPromise(
                            cbId,
                            JSONObject()
                                .put("unchanged", true)
                                .put("revision", knownRevision),
                        )
                        return
                    }
                    ioExecutor.execute {
                        try {
                            val games = runBlocking { HubConfigManager.refreshIndexedGamesSnapshot() }
                            val currentRevision = HubConfigManager.getLibraryRevision()
                            if (!triggerRescan && knownRevision > 0L && knownRevision == currentRevision) {
                                resolveJsPromise(
                                    cbId,
                                    JSONObject()
                                        .put("unchanged", true)
                                        .put("revision", currentRevision),
                                )
                                return@execute
                            }
                            val result = JSONObject()
                            games.forEach { game ->
                                val consoleId = mapLemuroidSystemToLocadora(game.systemId)
                                val files = result.optJSONArray(consoleId) ?: JSONArray().also { result.put(consoleId, it) }
                                files.put(JSONObject()
                                    .put("name", game.fileName)
                                    .put("uri", game.fileUri)
                                    .put("docId", game.fileUri)
                                    .put("title", game.title)
                                    .put("displayName", game.displayName())
                                    .put("gameId", game.id)
                                    .put("coverFrontUrl", game.coverFrontUrl)
                                    .put("customCoverUri", game.customCoverUri))
                            }
                            // One authority for Biblioteca and Jogar. Never label global SAF files
                            // as every requested console, or treat an unreadable tree as empty.
                            resolveJsPromise(cbId, JSONObject()
                                .put("filesByConsole", result).put("defaultFiles", JSONArray())
                                .put("totalScanned", games.size).put("complete", true)
                                .put("revision", currentRevision))
                        } catch (error: Exception) {
                            resolveJsPromise(cbId, JSONObject().put("complete", false)
                                .put("error", "Não foi possível consultar a biblioteca local. Tente sincronizar novamente."))
                        }
                    }
                }

                "deleteLocalFile" -> {
                    val docUriStr =
                        args.optString("docUri", "").ifBlank {
                            args.optString("uri", "").ifBlank {
                                args.optString("docId", "")
                            }
                        }
                    val treeUriStr = args.optString("treeUri", "")
                    val filename = args.optString("filename", "")
                    ioExecutor.execute {
                        var deletedUri: String? = null
                        val deleted = runCatching {
                            val document = when {
                                docUriStr.startsWith("content://") ->
                                    DocumentFile.fromSingleUri(this@LocadoraWebActivity, Uri.parse(docUriStr))
                                treeUriStr.isNotBlank() && docUriStr.isNotBlank() ->
                                    DocumentFile.fromSingleUri(this@LocadoraWebActivity,
                                        DocumentsContract.buildDocumentUriUsingTree(Uri.parse(treeUriStr), docUriStr))
                                treeUriStr.isNotBlank() && filename.isNotBlank() ->
                                    DocumentFile.fromTreeUri(this@LocadoraWebActivity, Uri.parse(treeUriStr))?.findFile(filename)
                                else -> null
                            } ?: return@runCatching false
                            val uri = document.uri.toString()
                            val indexed = runBlocking { HubConfigManager.refreshIndexedGamesSnapshot() }
                            // Never let a stale/malformed web action delete a console directory,
                            // a save, or an unrelated document for which the app has SAF permission.
                            if (document.isDirectory || indexed.none { it.fileUri == uri }) return@runCatching false
                            document.delete().also { if (it) deletedUri = uri }
                        }.getOrDefault(false)
                        if (deleted) {
                            runCatching { deletedUri?.let { uri -> runBlocking { HubConfigManager.removeDeletedRomFromIndex(uri) } } }
                            LocadoraLibrarySyncReceiver.requestSync(applicationContext)
                        }
                        resolveJsPromise(cbId, JSONObject().put("deleted", deleted))
                    }
                }

                "httpRequest" -> {
                    val url = args.optString("url", "")
                    val method = args.optString("method", "GET")
                    val headers = args.optJSONObject("headers")
                    val sourceId = args.optString("sourceId", "").takeIf { it.isNotBlank() }
                    val cacheTtl = args.optInt("cacheTtlSec", 3600)
                    val maxBytes = args.optLong("maxBytes", 8L * 1024L * 1024L)
                    ioExecutor.execute {
                        val res = httpBridge.httpRequest(url, method, headers, sourceId, cacheTtl, maxBytes)
                        if (res.optBoolean("ok", false)) {
                            val body = res.optString("body", "")
                            if (body.length > INLINE_BRIDGE_BODY_THRESHOLD) {
                                val token = stashNativePayload(body.toByteArray(Charsets.UTF_8))
                                res.remove("body")
                                res.put("bodyToken", token)
                            }
                        }
                        resolveJsPromise(cbId, res)
                    }
                }

                "getRepoConfig" -> {
                    ioExecutor.execute {
                        val config = repoStore.getRepoConfig()
                        resolveJsPromise(cbId, config)
                    }
                }

                "toggleRepoSource" -> {
                    val sourceId = args.optString("sourceId", "")
                    val enabled = args.optBoolean("enabled", true)
                    ioExecutor.execute {
                        val config = repoStore.toggleRepoSource(sourceId, enabled)
                        resolveJsPromise(cbId, config)
                    }
                }

                "saveCustomSource" -> {
                    val id = args.optString("id", "").takeIf { it.isNotBlank() }
                    val type = args.optString("type", "")
                    val name = args.optString("name", "")
                    val baseUrl = args.optString("baseUrl", "")
                    val consoleId = args.optString("consoleId", "").takeIf { it.isNotBlank() }
                    val authType = args.optString("authType", "").takeIf { it.isNotBlank() }
                    val username = args.optString("username", "").takeIf { it.isNotBlank() }
                    val secret = args.optString("secret", "").takeIf { it.isNotBlank() }
                    ioExecutor.execute {
                        val res = repoStore.saveCustomSource(id, type, name, baseUrl, consoleId, authType, username, secret)
                        resolveJsPromise(cbId, res)
                    }
                }

                "deleteCustomSource" -> {
                    val id = args.optString("id", "")
                    ioExecutor.execute {
                        val res = repoStore.deleteCustomSource(id)
                        resolveJsPromise(cbId, res)
                    }
                }

                "saveApiCredentials" -> {
                    val provider = args.optString("provider", "")
                    val enabled = if (args.has("enabled")) args.optBoolean("enabled") else null
                    val username = if (args.has("username")) args.optString("username") else null
                    val password = if (args.has("password")) args.optString("password") else null
                    val apiKey = if (args.has("apiKey")) args.optString("apiKey") else null
                    ioExecutor.execute {
                        val res = repoStore.saveApiCredentials(provider, enabled, username, password, apiKey)
                        resolveJsPromise(cbId, res)
                    }
                }

                "clearHttpCache" -> {
                    ioExecutor.execute {
                        val res = httpBridge.clearHttpCache()
                        resolveJsPromise(cbId, res)
                    }
                }

                "fetchWebDavDir" -> {
                    val sourceId = args.optString("sourceId", "").takeIf { it.isNotBlank() }
                    val path = args.optString("path", "").takeIf { it.isNotBlank() }
                    ioExecutor.execute {
                        val res = httpBridge.fetchWebDavDir(sourceId, path)
                        resolveJsPromise(cbId, res)
                    }
                }

                "fetchGamelistXml" -> {
                    val url = args.optString("url", "")
                    val sourceId = args.optString("sourceId", "").takeIf { it.isNotBlank() }
                    ioExecutor.execute {
                        val res = httpBridge.fetchGamelistXml(url, sourceId)
                        resolveJsPromise(cbId, res)
                    }
                }

                "hashLocalFile" -> {
                    val docUri = args.optString("docUri", "").takeIf { it.isNotBlank() }
                    val treeUri = args.optString("treeUri", "").takeIf { it.isNotBlank() }
                    val filename = args.optString("filename", "").takeIf { it.isNotBlank() }
                    ioExecutor.execute {
                        val res = httpBridge.hashLocalFile(docUri, treeUri, filename)
                        resolveJsPromise(cbId, res)
                    }
                }

                "fetchGameMetadata" -> {
                    val consoleId = args.optString("consoleId", "").takeIf { it.isNotBlank() }
                    val title = args.optString("title", "")
                    val rom = args.optString("rom", "").takeIf { it.isNotBlank() }
                    val file = args.optString("file", "").takeIf { it.isNotBlank() }
                    val hash = args.optJSONObject("hash")
                    ioExecutor.execute {
                        try {
                            val res = kotlinx.coroutines.runBlocking(mediaRequests + kotlinx.coroutines.Dispatchers.IO) {
                                com.swordfish.lemuroid.app.shared.metadata.GamePresentationRepository.metadata(
                                    this@LocadoraWebActivity, consoleId.orEmpty(), title, file ?: rom.orEmpty(), hash, args.optString("docUri", ""),
                                )
                            }
                            // Keep local content URIs behind the same controlled image endpoint.
                            for ((field, kind) in listOf("coverUrl" to "cover", "snapUrl" to "snap", "titleUrl" to "title")) {
                                res.optString(field).takeIf { it.isNotBlank() }?.let { hint ->
                                    res.put(field, com.swordfish.lemuroid.app.shared.metadata.GamePresentationRepository.webUrl(
                                        consoleId.orEmpty(), title, file ?: rom.orEmpty(), kind, hint, args.optString("docUri", ""),
                                    ))
                                }
                            }
                            resolveJsPromise(cbId, res)
                        } catch (_: kotlinx.coroutines.CancellationException) {
                            if (!isFinishing && !isDestroyed) resolveJsPromise(cbId, JSONObject().put("ok", false).put("cancelled", true))
                        } catch (_: Exception) {
                            resolveJsPromise(cbId, JSONObject().put("ok", false).put("transient", true))
                        }
                    }
                }

                else -> rejectJsPromise(cbId, "Método nativo desconhecido: $method")
            }
        }
    }

    private fun downloadIntoSaf(
        cbId: String,
        id: String,
        urlStr: String,
        filename: String,
        treeUriStr: String,
        consoleId: String,
        cancelFlag: AtomicBoolean,
        sourceId: String? = null,
        expectedBytes: Long = 0L,
    ) {
        var conn: HttpURLConnection? = null
        var target: DocumentFile? = null
        var committed = false
        var reservation: StorageReservationManager.Ticket? = null
        try {
            requireDownloadFilename(filename)
            if (cancelFlag.get()) {
                resolveJsPromise(cbId, JSONObject().put("cancelled", true).put("id", id))
                emitDownloadProgress(id, filename, "cancelled", 0L, 0L, null)
                return
            }
            val globalUri = HubConfigManager.getGlobalRomFolderUri(this)
            val targetDir =
                if (treeUriStr == globalUri) {
                    HubConfigManager.resolveWritableConsoleDir(this, consoleId)
                } else {
                    DocumentFile.fromTreeUri(this, Uri.parse(treeUriStr))
                }
            if (targetDir == null || !targetDir.canWrite()) {
                emitDownloadProgress(id, filename, "failed", 0L, 0L, "Sem permissão de escrita na pasta global.")
                rejectJsPromise(cbId, "Sem permissão de escrita na pasta global.")
                return
            }

            conn =
                (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 20_000
                    readTimeout = 30_000
                    setRequestProperty("User-Agent", "LemuroidHub/1.0")
                }
            val authHeaders = repoStore.resolveAuthHeaders(sourceId)
            authHeaders.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            activeConnections[id] = conn
            if (cancelFlag.get()) {
                resolveJsPromise(cbId, JSONObject().put("cancelled", true).put("id", id))
                emitDownloadProgress(id, filename, "cancelled", 0L, 0L, null)
                return
            }
            val code = conn.responseCode
            requireCompleteDownloadResponse(code, conn.getHeaderField("Content-Range"), conn.contentType)
            if (cancelFlag.get()) {
                emitDownloadProgress(id, filename, "cancelled", 0L, 0L, null)
                resolveJsPromise(cbId, JSONObject().put("cancelled", true).put("id", id))
                return
            }

            check(targetDir.findFile(filename) == null) {
                "O arquivo $filename já existe. O download foi interrompido para preservar a cópia local."
            }
            val totalBytes = conn.contentLengthCompat.coerceAtLeast(0L)
            val storageTicket = SafDownloadStorage.reservations.reserve(
                totalBytes.takeIf { it > 0L } ?: expectedBytes.takeIf { it > 0L },
                authoritativeLength = totalBytes > 0L,
                probe = { SafDownloadStorage.inspect(this, targetDir.uri) },
            )
            reservation = storageTicket
            // Incomplete downloads must never replace a working ROM or enter the scanner.
            target = targetDir.createFile("application/octet-stream", "$filename.${java.util.UUID.randomUUID()}.part")
            if (target == null) {
                emitDownloadProgress(id, filename, "failed", 0L, 0L, "Falha ao criar arquivo na pasta.")
                rejectJsPromise(cbId, "Falha ao criar arquivo na pasta.")
                return
            }

            var downloaded = 0L
            var lastEmitMs = 0L
            var wasCancelled = false

            val outStream =
                contentResolver.openOutputStream(target.uri)
                    ?: throw java.io.IOException("Não foi possível abrir fluxo de escrita SAF para $filename.")

            conn.inputStream.use { input ->
                outStream.use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        if (cancelFlag.get()) {
                            wasCancelled = true
                            break
                        }
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        storageTicket.write(output, buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmitMs >= 200L) {
                            lastEmitMs = now
                            emitDownloadProgress(id, filename, "downloading", downloaded, totalBytes, null)
                        }
                    }
                    if (!wasCancelled) {
                        output.flush()
                    }
                }
            }

            if (wasCancelled || cancelFlag.get()) {
                runCatching { target.delete() }
                emitDownloadProgress(id, filename, "cancelled", downloaded, totalBytes, null)
                resolveJsPromise(cbId, JSONObject().put("cancelled", true).put("id", id))
                return
            }

            check(downloaded > 0L && (totalBytes <= 0L || downloaded == totalBytes)) {
                "Download incompleto: $downloaded de $totalBytes bytes. Tente novamente."
            }
            synchronized(cancelFlags) {
                check(!cancelFlag.get()) { "Download cancelado." }
                check(targetDir.findFile(filename) == null) { "O arquivo $filename já existe na pasta." }
                check(target.renameTo(filename)) { "Não foi possível concluir o arquivo $filename." }
                committed = true
            }

            emitDownloadProgress(id, filename, "completed", downloaded, totalBytes, null)
            // Publication already succeeded. A scheduling failure must not report a failed ROM.
            runCatching { LocadoraLibrarySyncReceiver.requestSync(applicationContext) }
            resolveJsPromise(
                cbId,
                JSONObject()
                    .put("ok", true)
                    .put("id", id)
                    .put("filename", filename)
                    .put("docUri", target.uri.toString())
                    .put("bytesDownloaded", downloaded),
            )
        } catch (e: Exception) {
            if (!committed) runCatching { target?.delete() }
            if (cancelFlag.get()) {
                emitDownloadProgress(id, filename, "cancelled", 0L, 0L, null)
                resolveJsPromise(cbId, JSONObject().put("cancelled", true).put("id", id))
            } else {
                val msg = e.message ?: "Erro de download"
                emitDownloadProgress(id, filename, "failed", 0L, 0L, msg)
                rejectJsPromise(cbId, msg)
            }
        } finally {
            reservation?.close()
            cancelFlags.remove(id)
            activeConnections.remove(id)
            runCatching { conn?.disconnect() }
        }
    }

    private fun storageJson(space: SafDownloadStorage.VolumeSpace): JSONObject = JSONObject()
        .put("known", space.known).put("label", space.label).put("volumeKey", space.volumeKey)
        .put("totalBytes", space.totalBytes).put("availableBytes", space.availableBytes)
        .put("usedBytes", space.usedBytes).put("reason", space.reason)

    private fun emitDownloadProgress(
        id: String,
        filename: String,
        status: String,
        bytesDownloaded: Long,
        totalBytes: Long,
        error: String?,
    ) {
        val ev =
            JSONObject()
                .put("id", id)
                .put("filename", filename)
                .put("status", status)
                .put("bytesDownloaded", bytesDownloaded)
                .put("totalBytes", totalBytes)
        if (!error.isNullOrBlank()) ev.put("error", error)
        runOnUiThread {
            webView?.evaluateJavascript(
                "window.__lemuroidEmit && window.__lemuroidEmit('downloadProgress', ${JSONObject.quote(
                    ev.toString(),
                )});",
                null,
            )
        }
    }

    private fun resolveJsPromise(
        cbId: String,
        payload: JSONObject,
    ) {
        runOnUiThread {
            webView?.evaluateJavascript(
                "window.__lemuroidResolve && window.__lemuroidResolve(${JSONObject.quote(
                    cbId,
                )}, ${JSONObject.quote(payload.toString())});",
                null,
            )
        }
    }

    private fun rejectJsPromise(
        cbId: String,
        message: String,
    ) {
        runOnUiThread {
            webView?.evaluateJavascript(
                "window.__lemuroidReject && window.__lemuroidReject(${JSONObject.quote(
                    cbId,
                )}, ${JSONObject.quote(message)});",
                null,
            )
        }
    }

    private fun mapLemuroidSystemToLocadora(systemId: String): String =
        when (systemId.lowercase()) {
            "arcade" -> "mame"
            "md", "genesis" -> "megadrive"
            "sms" -> "mastersystem"
            "scd", "segacd", "megacd" -> "segacd"
            else -> systemId.lowercase()
        }

    private fun readableUriPath(uri: Uri): String {
        val decoded = Uri.decode(uri.lastPathSegment ?: uri.toString())
        val idx = decoded.lastIndexOf(':')
        return if (idx >= 0 && idx + 1 < decoded.length) decoded.substring(idx + 1) else decoded
    }

    private fun guessMimeType(path: String): String =
        when {
            path.endsWith(".html", true) -> "text/html"
            path.endsWith(".js", true) -> "application/javascript"
            path.endsWith(".css", true) -> "text/css"
            path.endsWith(".json", true) -> "application/json"
            path.endsWith(".jpg", true) || path.endsWith(".jpeg", true) -> "image/jpeg"
            path.endsWith(".png", true) -> "image/png"
            path.endsWith(".webp", true) -> "image/webp"
            path.endsWith(".svg", true) -> "image/svg+xml"
            else -> "application/octet-stream"
        }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val keyCode = event.keyCode
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_BUTTON_B) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                backKeyPressTracker.down(keyCode, event.repeatCount)
            } else if (event.action == KeyEvent.ACTION_UP && backKeyPressTracker.up(keyCode, event.isCanceled)) {
                handleBackNavigation()
            }
            return true
        }
        val dpadAction =
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> "up"
                KeyEvent.KEYCODE_DPAD_DOWN -> "down"
                KeyEvent.KEYCODE_DPAD_LEFT -> "left"
                KeyEvent.KEYCODE_DPAD_RIGHT -> "right"
                else -> null
            }
        val textInputGuard =
            "var a=document.activeElement;var isText=a&&(a.tagName==='TEXTAREA'||(a.tagName==='INPUT'&&a.type!=='checkbox'&&a.type!=='radio'&&a.type!=='range'&&a.type!=='button'));if(isText)return;"
        if (dpadAction != null) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                val allowFromInput = dpadAction == "up" || dpadAction == "down"
                val guard = if (allowFromInput) "" else textInputGuard
                webView?.evaluateJavascript(
                    "(function(){${guard}if(window.__lemuroidDispatchAction)window.__lemuroidDispatchAction('$dpadAction');})();",
                    null,
                )
            }
            return true
        }
        val mappedAction =
            when (keyCode) {
                KeyEvent.KEYCODE_BUTTON_X -> "menu"
                KeyEvent.KEYCODE_BUTTON_Y -> "search"
                KeyEvent.KEYCODE_BUTTON_L1 -> "prevTab"
                KeyEvent.KEYCODE_BUTTON_R1 -> "nextTab"
                KeyEvent.KEYCODE_BUTTON_L2 -> "library"
                KeyEvent.KEYCODE_BUTTON_R2 -> "downloads"
                KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_MENU -> "menu"
                KeyEvent.KEYCODE_BUTTON_SELECT -> "toggleDownloaded"
                KeyEvent.KEYCODE_BUTTON_THUMBL -> "zoomPhoto"
                KeyEvent.KEYCODE_BUTTON_THUMBR -> "cycleRepository"
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> "confirm"
                else -> null
            }
        if (mappedAction != null) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                webView?.evaluateJavascript(
                    "(function(){${textInputGuard}if(window.__lemuroidDispatchAction)window.__lemuroidDispatchAction('$mappedAction');})();",
                    null,
                )
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_MOVE &&
            (event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
        ) {
            val rz = event.getAxisValue(MotionEvent.AXIS_RZ)
            val ry = event.getAxisValue(MotionEvent.AXIS_RY)
            val raw =
                when {
                    abs(rz) >= RIGHT_STICK_DEADZONE -> rz
                    abs(ry) >= RIGHT_STICK_DEADZONE -> ry
                    else -> 0f
                }
            val quantized =
                if (abs(raw) >= RIGHT_STICK_DEADZONE) {
                    ((raw * 20f).roundToInt() / 20f).coerceIn(-1f, 1f)
                } else {
                    0f
                }
            if (quantized != lastRightStickY) {
                lastRightStickY = quantized
                webView?.evaluateJavascript(
                    "if(window.__lemuroidSetRightStickY)window.__lemuroidSetRightStickY($quantized);",
                    null,
                )
            }
        }
        return super.dispatchGenericMotionEvent(event)
    }

    private fun resetRightStickScroll() {
        if (lastRightStickY != 0f) {
            lastRightStickY = 0f
            webView?.evaluateJavascript(
                "if(window.__lemuroidSetRightStickY)window.__lemuroidSetRightStickY(0);",
                null,
            )
        }
    }

    private fun handleBackNavigation() {
        if (backDispatchInFlight || isFinishing || isDestroyed || exitDialog != null) return
        val view = webView
        if (view == null) {
            requestCloseLocadora()
            return
        }
        backDispatchInFlight = true
        view.evaluateJavascript(
            "Boolean(window.__lemuroidHandleBack && window.__lemuroidHandleBack())",
        ) { handled ->
            backDispatchInFlight = false
            if (handled != "true") requestCloseLocadora()
        }
    }

    private fun requestCloseLocadora() {
        if (isFinishing || isDestroyed || exitDialog != null) return
        val activeCount =
            synchronized(cancelFlags) {
                cancelFlags.size.also { if (it == 0) exitCommitted = true }
            }
        if (activeCount == 0) {
            finish()
            return
        }
        val dialog =
            AlertDialog.Builder(this)
                .setTitle("Downloads em andamento")
                .setMessage(
                    "Há $activeCount download(s) na fila ou em andamento. " +
                        "Mantenha a Locadora aberta até a conclusão. Sair agora cancela as transferências incompletas; " +
                        "os arquivos já concluídos serão preservados.",
                )
                .setNegativeButton("Continuar baixando", null)
                .setPositiveButton("Cancelar downloads e sair") { _, _ ->
                    synchronized(cancelFlags) {
                        exitCommitted = true
                        cancelFlags.values.forEach { it.set(true) }
                    }
                    finish()
                }
                .create()
        exitDialog = dialog
        dialog.setOnDismissListener { exitDialog = null }
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus() }
        dialog.show()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) {
            backKeyPressTracker.reset()
            resetRightStickScroll()
        }
        if (hasFocus) applyImmersiveFullScreen()
    }

    private fun applyImmersiveFullScreen() {
        val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
    }

    override fun onResume() {
        super.onResume()
        if (webView != null) romFolderGate.enter(onReady = {}, closeOnDismiss = true)
        webView?.onResume()
        webView?.evaluateJavascript("window.dispatchEvent(new Event('focus'));", null)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_MODERATE) {
            runCatching { applicationContext.imageLoader.memoryCache?.clear() }
            runCatching { CoverFallbackInterceptor.clearCaches() }
            runCatching { webView?.clearCache(false) }
            runCatching {
                webView?.evaluateJavascript(
                    "if(window.__lemuroidTrimImageMemory)window.__lemuroidTrimImageMemory();",
                    null,
                )
            }
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        onTrimMemory(TRIM_MEMORY_RUNNING_CRITICAL)
    }

    override fun onPause() {
        backKeyPressTracker.reset()
        resetRightStickScroll()
        webView?.evaluateJavascript("window.dispatchEvent(new Event('blur'));", null)
        webView?.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        mediaRequests.cancel()
        clearPendingPayloads()
        dismissLoadingView()
        exitDialog?.dismiss()
        synchronized(cancelFlags) {
            exitCommitted = true
            cancelFlags.values.forEach { it.set(true) }
            cancelFlags.clear()
        }
        activeConnections.values.forEach { runCatching { it.disconnect() } }
        activeConnections.clear()
        runCatching { httpBridge.shutdown() }
        ioExecutor.shutdownNow()
        webView?.apply {
            (parent as? ViewGroup)?.removeView(this)
            stopLoading()
            loadUrl("about:blank")
            removeJavascriptInterface("LemuroidLocadoraNative")
            clearHistory()
            destroy()
        }
        webView = null
        rootContainer = null
        val shouldReclaimProcess = isFinishing && isLocadoraProcess()
        super.onDestroy()
        if (shouldReclaimProcess) {
            // Release Chromium's native library (~200 MB) back to Android TV immediately after exit.
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                { android.os.Process.killProcess(android.os.Process.myPid()) },
                150L,
            )
        }
    }

    companion object {
        private const val LOCAL_HOST = "locadoura.local"
        private const val RIGHT_STICK_DEADZONE = 0.22f
        private const val INLINE_BRIDGE_BODY_THRESHOLD = 48 * 1024
        private const val MAX_PENDING_PAYLOADS = 6
        private const val MAX_PENDING_PAYLOAD_BYTES = 12L * 1024L * 1024L
        private const val RENDERER_RECOVERY_COOLDOWN_MS = 30_000L
    }
}
