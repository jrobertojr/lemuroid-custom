package com.swordfish.lemuroid.app.shared.hub

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.swordfish.lemuroid.app.shared.settings.StorageFrameworkPickerLauncher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal const val ENTRY_REFRESH_MIN_INTERVAL_MS = 15_000L

/**
 * Tracks real entries into the VideoGame app (cold start and returning from outside the app),
 * while ignoring in-app Activity transitions, screen rotations, gameplay in `:game`, SAF pickers,
 * and the update installer handoff.
 */
internal class AppEntrySessionStateMachine(
    initialEntryId: Long = 1L,
) {
    var entryId: Long = initialEntryId
        private set

    private var startedCount: Int = 0
    private var wasBackgrounded: Boolean = false
    private var suppressNextEntry: Boolean = false
    private var handledEntryId: Long? = null
    private var handledReleaseTag: String? = null
    private var lastCheckedEntryId: Long? = null

    fun suppressNextForegroundTransition() {
        suppressNextEntry = true
    }

    fun onActivityStarted(): Long {
        startedCount += 1
        if (startedCount == 1 && wasBackgrounded) {
            wasBackgrounded = false
            if (suppressNextEntry) {
                suppressNextEntry = false
            } else {
                entryId += 1
            }
        }
        return entryId
    }

    fun onActivityResumed() {
        // Any real handoff has already been consumed during onActivityStarted.
        // Clearing here ensures a failed startActivity never suppresses a future backgrounding.
        if (!wasBackgrounded) {
            suppressNextEntry = false
        }
    }

    fun onActivityStopped(
        isChangingConfigurations: Boolean,
        isInternalHandoff: Boolean,
    ) {
        startedCount = (startedCount - 1).coerceAtLeast(0)
        if (startedCount == 0 && !isChangingConfigurations) {
            if (isInternalHandoff) {
                suppressNextEntry = true
            }
            wasBackgrounded = true
        }
    }

    fun shouldShowUpdatePrompt(
        entryId: Long,
        release: GitHubReleaseInfo?,
        showSplash: Boolean,
        hasActiveOverlay: Boolean,
        isUpdatingApp: Boolean,
    ): Boolean {
        if (showSplash || hasActiveOverlay || isUpdatingApp) return false
        if (release == null || !release.canDownload) return false
        return handledEntryId != entryId || handledReleaseTag != release.tagName
    }

    fun markUpdatePromptHandled(
        entryId: Long,
        releaseTag: String,
    ) {
        handledEntryId = entryId
        handledReleaseTag = releaseTag
    }

    fun recordEntryChecked(entryId: Long) {
        lastCheckedEntryId = entryId
    }

    fun shouldRefreshForEntry(
        entryId: Long,
        cachedRelease: GitHubReleaseInfo?,
        cacheExpired: Boolean,
        nowElapsedMs: Long,
        lastCheckedAtMs: Long?,
    ): Boolean {
        if (cacheExpired || cachedRelease == null) return true
        // When a downloadable update is already known and fresh, re-prompt directly from cache.
        if (cachedRelease.canDownload) return false
        if (lastCheckedEntryId == entryId) return false
        return lastCheckedAtMs == null ||
            nowElapsedMs < lastCheckedAtMs ||
            nowElapsedMs - lastCheckedAtMs >= ENTRY_REFRESH_MIN_INTERVAL_MS
    }
}

internal fun formatUpdateApkSize(bytes: Long): String? {
    if (bytes <= 0L) return null
    val megabytes = bytes / (1024.0 * 1024.0)
    return if (megabytes >= 1.0) {
        String.format(java.util.Locale.forLanguageTag("pt-BR"), "%.1f MB", megabytes)
    } else {
        val kilobytes = (bytes / 1024.0).coerceAtLeast(1.0)
        String.format(java.util.Locale.forLanguageTag("pt-BR"), "%.0f KB", kilobytes)
    }
}

object AppEntrySessionTracker {
    private val lock = Any()
    private val state = AppEntrySessionStateMachine()
    private val _entryId = MutableStateFlow(state.entryId)
    val entryId: StateFlow<Long> = _entryId.asStateFlow()

    @Volatile
    private var installed = false

    fun install(application: Application) {
        synchronized(lock) {
            if (installed) return
            installed = true
        }
        application.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityCreated(
                    activity: Activity,
                    savedInstanceState: Bundle?,
                ) = Unit

                override fun onActivityStarted(activity: Activity) {
                    val current =
                        synchronized(lock) {
                            state.onActivityStarted()
                        }
                    _entryId.value = current
                }

                override fun onActivityResumed(activity: Activity) {
                    synchronized(lock) {
                        state.onActivityResumed()
                    }
                }

                override fun onActivityPaused(activity: Activity) = Unit

                override fun onActivityStopped(activity: Activity) {
                    val isInternalHandoff = activity is StorageFrameworkPickerLauncher
                    synchronized(lock) {
                        state.onActivityStopped(
                            isChangingConfigurations = activity.isChangingConfigurations,
                            isInternalHandoff = isInternalHandoff,
                        )
                    }
                }

                override fun onActivitySaveInstanceState(
                    activity: Activity,
                    outState: Bundle,
                ) = Unit

                override fun onActivityDestroyed(activity: Activity) = Unit
            },
        )
    }

    fun suppressNextEntry() {
        synchronized(lock) {
            state.suppressNextForegroundTransition()
        }
    }

    fun shouldShowPrompt(
        entryId: Long,
        release: GitHubReleaseInfo?,
        showSplash: Boolean,
        hasActiveOverlay: Boolean,
        isUpdatingApp: Boolean,
    ): Boolean =
        synchronized(lock) {
            state.shouldShowUpdatePrompt(
                entryId = entryId,
                release = release,
                showSplash = showSplash,
                hasActiveOverlay = hasActiveOverlay,
                isUpdatingApp = isUpdatingApp,
            )
        }

    fun markPromptHandled(
        entryId: Long,
        releaseTag: String,
    ) {
        synchronized(lock) {
            state.markUpdatePromptHandled(entryId, releaseTag)
        }
    }

    fun recordEntryChecked(entryId: Long) {
        synchronized(lock) {
            state.recordEntryChecked(entryId)
        }
    }

    fun shouldRefreshForEntry(
        entryId: Long,
        cachedRelease: GitHubReleaseInfo?,
        cacheExpired: Boolean,
        nowElapsedMs: Long,
        lastCheckedAtMs: Long?,
    ): Boolean =
        synchronized(lock) {
            state.shouldRefreshForEntry(
                entryId = entryId,
                cachedRelease = cachedRelease,
                cacheExpired = cacheExpired,
                nowElapsedMs = nowElapsedMs,
                lastCheckedAtMs = lastCheckedAtMs,
            )
        }
}
