package com.swordfish.lemuroid.app.shared.covers

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.widget.ImageView
import coil.ImageLoader
import coil.disk.DiskCache
import coil.imageLoader
import coil.load
import coil.memory.MemoryCache
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import com.swordfish.lemuroid.app.shared.network.SharedHttpClient
import com.swordfish.lemuroid.common.drawable.TextDrawable
import com.swordfish.lemuroid.common.graphics.ColorUtils
import com.swordfish.lemuroid.lib.library.db.entity.Game
import com.swordfish.lemuroid.lib.preferences.PerformanceProfileManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import okhttp3.Dispatcher
import java.util.concurrent.TimeUnit

object CoverUtils {
    private const val CONSTRAINED_MEMORY_CACHE_MAX_BYTES = 16L * 1024 * 1024
    private const val STANDARD_MEMORY_CACHE_MAX_BYTES = 48L * 1024 * 1024
    private const val CONSTRAINED_CARD_MAX_DIM_PX = 256
    private const val STANDARD_CARD_MAX_DIM_PX = 360
    private const val CONSTRAINED_SMALL_MAX_DIM_PX = 160
    private const val STANDARD_SMALL_MAX_DIM_PX = 224
    private const val CONSTRAINED_HERO_MAX_DIM_PX = 640
    private const val STANDARD_HERO_MAX_DIM_PX = 960
    private const val CONSTRAINED_BACKDROP_MAX_W_PX = 960
    private const val CONSTRAINED_BACKDROP_MAX_H_PX = 540
    private const val STANDARD_BACKDROP_MAX_W_PX = 1280
    private const val STANDARD_BACKDROP_MAX_H_PX = 720

    internal fun isConstrainedMemoryEnvironment(
        isTv: Boolean,
        is32BitOnly: Boolean,
    ): Boolean = isTv || is32BitOnly

    internal fun resolveMemoryCacheCapBytes(
        maxHeapBytes: Long,
        constrained: Boolean,
    ): Int {
        val safeHeap = maxHeapBytes.coerceAtLeast(16L * 1024 * 1024)
        val computed =
            if (constrained) {
                minOf(CONSTRAINED_MEMORY_CACHE_MAX_BYTES, safeHeap / 8L)
            } else {
                minOf(STANDARD_MEMORY_CACHE_MAX_BYTES, safeHeap / 6L)
            }
        return computed.coerceIn(4L * 1024 * 1024, Int.MAX_VALUE.toLong()).toInt()
    }

    internal fun cardMaxDimensionPx(constrained: Boolean): Int =
        if (constrained) CONSTRAINED_CARD_MAX_DIM_PX else STANDARD_CARD_MAX_DIM_PX

    internal fun smallCoverMaxDimensionPx(constrained: Boolean): Int =
        if (constrained) CONSTRAINED_SMALL_MAX_DIM_PX else STANDARD_SMALL_MAX_DIM_PX

    internal fun heroMaxDimensionPx(constrained: Boolean): Int =
        if (constrained) CONSTRAINED_HERO_MAX_DIM_PX else STANDARD_HERO_MAX_DIM_PX

    internal fun backdropMaxDimensionsPx(constrained: Boolean): Pair<Int, Int> =
        if (constrained) {
            CONSTRAINED_BACKDROP_MAX_W_PX to CONSTRAINED_BACKDROP_MAX_H_PX
        } else {
            STANDARD_BACKDROP_MAX_W_PX to STANDARD_BACKDROP_MAX_H_PX
        }

    fun isConstrainedMemoryDevice(context: Context): Boolean {
        val isTV =
            (context.applicationContext.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager)
                ?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        val is32BitOnly = Build.SUPPORTED_64_BIT_ABIS?.isEmpty() == true
        return isConstrainedMemoryEnvironment(isTV, is32BitOnly)
    }

    fun coverCardMaxDimensionPx(context: Context): Int = cardMaxDimensionPx(isConstrainedMemoryDevice(context))

    fun smallCoverMaxDimensionPx(context: Context): Int = smallCoverMaxDimensionPx(isConstrainedMemoryDevice(context))

    fun heroMediaMaxDimensionPx(context: Context): Int = heroMaxDimensionPx(isConstrainedMemoryDevice(context))

    fun backdropMaxDimensionsPx(context: Context): Pair<Int, Int> =
        backdropMaxDimensionsPx(isConstrainedMemoryDevice(context))

    fun buildHeroMediaRequest(
        context: Context,
        url: String,
        game: Game? = null,
    ): ImageRequest {
        val maxDim = heroMediaMaxDimensionPx(context)
        return ImageRequest.Builder(context)
            .data(url)
            .size(maxDim, maxDim)
            .precision(Precision.INEXACT)
            .allowRgb565(true)
            .crossfade(false)
            .apply {
                setHeader(CoverFallbackInterceptor.HEADER_MEDIA_SCOPE, CoverFallbackInterceptor.SCOPE_HERO)
                if (game != null) {
                    setHeader(CoverFallbackInterceptor.HEADER_GAME_SYSTEM, game.systemId)
                    setHeader(CoverFallbackInterceptor.HEADER_GAME_FILENAME, Uri.encode(game.fileName))
                }
            }
            .build()
    }

    fun loadCover(
        game: Game,
        imageView: ImageView?,
    ) {
        if (imageView == null) return
        val maxDim = coverCardMaxDimensionPx(imageView.context)

        imageView.load(game.displayCoverUrl(), imageView.context.imageLoader) {
            size(maxDim, maxDim)
            precision(Precision.INEXACT)
            allowRgb565(true)
            crossfade(shouldCrossfade(imageView.context))
            val fallbackDrawable = getFallbackDrawable(game)
            setHeader(CoverFallbackInterceptor.HEADER_GAME_SYSTEM, game.systemId)
            setHeader(CoverFallbackInterceptor.HEADER_GAME_FILENAME, Uri.encode(game.fileName))
            setHeader(CoverFallbackInterceptor.HEADER_MEDIA_SCOPE, CoverFallbackInterceptor.SCOPE_GRID)
            fallback(fallbackDrawable)
            error(fallbackDrawable)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun buildImageLoader(applicationContext: Context): ImageLoader {
        CoverFallbackInterceptor.initialize(applicationContext)
        val isTV = (applicationContext.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager)
            ?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        val capMemory = isConstrainedMemoryEnvironment(isTV, Build.SUPPORTED_64_BIT_ABIS?.isEmpty() == true)
        val diskCacheMaxBytes = if (isTV) 64L * 1024 * 1024 else 128L * 1024 * 1024
        val memoryCacheBytes = resolveMemoryCacheCapBytes(Runtime.getRuntime().maxMemory(), capMemory)
        val decodeParallelism = if (capMemory) 2 else 3
        val fetchParallelism = if (capMemory) 3 else 6
        val imageHttpDispatcher =
            Dispatcher().apply {
                maxRequests = if (capMemory) 8 else 16
                maxRequestsPerHost = if (capMemory) 4 else 6
            }
        return ImageLoader.Builder(applicationContext)
            .diskCache(
                DiskCache.Builder()
                    .directory(applicationContext.cacheDir.resolve("image_cache"))
                    .maxSizePercent(0.05)
                    .maximumMaxSizeBytes(diskCacheMaxBytes)
                    .build(),
            )
            .memoryCache {
                MemoryCache.Builder(applicationContext)
                    // A bounded cover cache leaves headroom for Compose HWUI, EGL textures, and emulation.
                    .maxSizeBytes(memoryCacheBytes)
                    .build()
            }
            .okHttpClient {
                SharedHttpClient.newBuilder()
                    .dispatcher(imageHttpDispatcher)
                    .connectTimeout(4, TimeUnit.SECONDS)
                    .readTimeout(6, TimeUnit.SECONDS)
                    .callTimeout(15, TimeUnit.SECONDS)
                    .addInterceptor(CoverFallbackInterceptor)
                    .addInterceptor(ThrottleFailedThumbnailsInterceptor)
                    .build()
            }
            .allowRgb565(true)
            .precision(Precision.INEXACT)
            .crossfade(shouldCrossfade(applicationContext))
            .interceptorDispatcher(Dispatchers.IO.limitedParallelism(fetchParallelism))
            .fetcherDispatcher(Dispatchers.IO.limitedParallelism(fetchParallelism))
            .decoderDispatcher(Dispatchers.IO.limitedParallelism(decodeParallelism))
            .diskCachePolicy(CachePolicy.ENABLED)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .respectCacheHeaders(false)
            .build()
    }

    fun shouldCrossfade(context: Context): Boolean =
        !PerformanceProfileManager.getActiveProfile(context).isPerformance

    fun getFallbackDrawable(game: Game) = TextDrawable(computeTitle(game), computeColor(game))

    fun getFallbackRemoteUrl(game: Game): String {
        val color = Integer.toHexString(computeColor(game)).substring(2)
        val title = computeTitle(game)
        return "https://fakeimg.pl/512x512/$color/fff/?font=bebas&text=$title"
    }

    internal fun computeTitle(game: Game): String {
        val display = game.displayName().trim()
        val sanitizedName =
            display.replace(Regex("\\(.*\\)"), "")

        return sanitizedName.asSequence()
            .filter { it.isDigit() or it.isUpperCase() or (it == '&') }
            .take(3)
            .joinToString("")
            .ifBlank { display.firstOrNull()?.toString() ?: "?" }
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(java.util.Locale.ROOT) else it.toString() }
    }

    private fun computeColor(game: Game): Int {
        return ColorUtils.randomColor(game.title)
    }
}
