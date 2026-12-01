package com.swordfish.lemuroid.app.shared.hub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatePromptSessionTest {
    private fun downloadableRelease(tag: String = "v1.18.0") =
        GitHubReleaseInfo(
            tagName = tag,
            title = "VideoGame $tag",
            notes = "Correções e melhorias",
            assetName = "VideoGame-$tag-arm64-v8a.apk",
            downloadUrl = "https://example.invalid/VideoGame-$tag-arm64-v8a.apk",
            assetSizeBytes = 78_200_000L,
            isNewer = true,
        )

    private fun currentRelease(tag: String = "v1.17.1") =
        GitHubReleaseInfo(
            tagName = tag,
            title = "VideoGame $tag",
            notes = "",
            assetName = "",
            downloadUrl = "",
            assetSizeBytes = 0L,
            isNewer = false,
        )

    private fun missingApkRelease(tag: String = "v1.18.0") =
        GitHubReleaseInfo(
            tagName = tag,
            title = "VideoGame $tag",
            notes = "",
            assetName = "",
            downloadUrl = "",
            assetSizeBytes = 0L,
            isNewer = true,
            hasMissingApk = true,
        )

    @Test fun promptsOnFirstAppEntryAfterSplashFinishes() {
        val state = AppEntrySessionStateMachine()
        val update = downloadableRelease()

        assertFalse(
            state.shouldShowUpdatePrompt(
                entryId = state.entryId,
                release = update,
                showSplash = true,
                hasActiveOverlay = false,
                isUpdatingApp = false,
            ),
        )
        assertTrue(
            state.shouldShowUpdatePrompt(
                entryId = state.entryId,
                release = update,
                showSplash = false,
                hasActiveOverlay = false,
                isUpdatingApp = false,
            ),
        )
    }

    @Test fun doesNotPromptWhenNoDownloadableUpdateExists() {
        val state = AppEntrySessionStateMachine()
        assertFalse(state.shouldShowUpdatePrompt(state.entryId, null, false, false, false))
        assertFalse(state.shouldShowUpdatePrompt(state.entryId, currentRelease(), false, false, false))
        assertFalse(state.shouldShowUpdatePrompt(state.entryId, missingApkRelease(), false, false, false))
    }

    @Test fun waitsWhenAnotherOverlayOrDownloadIsActive() {
        val state = AppEntrySessionStateMachine()
        val update = downloadableRelease()

        assertFalse(state.shouldShowUpdatePrompt(state.entryId, update, false, true, false))
        assertFalse(state.shouldShowUpdatePrompt(state.entryId, update, false, false, true))
    }

    @Test fun decliningHidesPromptForCurrentEntryAndPromptsAgainOnNextAppEntry() {
        val state = AppEntrySessionStateMachine()
        val update = downloadableRelease("v1.18.0")

        // Cold start entry #1
        assertEquals(1L, state.onActivityStarted())
        state.onActivityResumed()
        assertTrue(state.shouldShowUpdatePrompt(state.entryId, update, false, false, false))

        // User answers "Não"
        state.markUpdatePromptHandled(state.entryId, update.tagName)
        assertFalse(state.shouldShowUpdatePrompt(state.entryId, update, false, false, false))

        // Navigating to an in-app Activity (e.g. Locadora/TVSettings) does not bump entryId
        assertEquals(1L, state.onActivityStarted()) // 2nd activity starts
        state.onActivityStopped(isChangingConfigurations = false, isInternalHandoff = false) // 1st stops
        assertEquals(1L, state.onActivityStarted()) // 1st resumes
        state.onActivityStopped(isChangingConfigurations = false, isInternalHandoff = false) // 2nd stops
        assertEquals(1L, state.entryId)
        assertFalse(state.shouldShowUpdatePrompt(state.entryId, update, false, false, false))

        // Leaving the app completely and re-entering bumps entryId -> prompts again!
        state.onActivityStopped(isChangingConfigurations = false, isInternalHandoff = false)
        assertEquals(2L, state.onActivityStarted())
        state.onActivityResumed()
        assertTrue(state.shouldShowUpdatePrompt(state.entryId, update, false, false, false))
    }

    @Test fun screenRotationAndInternalHandoffsDoNotRePrompt() {
        val state = AppEntrySessionStateMachine()
        val update = downloadableRelease("v1.18.0")

        state.onActivityStarted()
        state.onActivityResumed()
        state.markUpdatePromptHandled(state.entryId, update.tagName)

        // Screen rotation
        state.onActivityStopped(isChangingConfigurations = true, isInternalHandoff = false)
        assertEquals(1L, state.onActivityStarted())
        state.onActivityResumed()
        assertFalse(state.shouldShowUpdatePrompt(state.entryId, update, false, false, false))

        // Launching a game in :game process or Android APK installer
        state.suppressNextForegroundTransition()
        state.onActivityStopped(isChangingConfigurations = false, isInternalHandoff = false)
        assertEquals(1L, state.onActivityStarted())
        state.onActivityResumed()
        assertFalse(state.shouldShowUpdatePrompt(state.entryId, update, false, false, false))

        // SAF folder picker handoff
        state.onActivityStopped(isChangingConfigurations = false, isInternalHandoff = true)
        assertEquals(1L, state.onActivityStarted())
        state.onActivityResumed()
        assertFalse(state.shouldShowUpdatePrompt(state.entryId, update, false, false, false))

        // A failed suppressed handoff must clear on resume and not hide a later real re-entry
        state.suppressNextForegroundTransition()
        state.onActivityResumed()
        state.onActivityStopped(isChangingConfigurations = false, isInternalHandoff = false)
        assertEquals(2L, state.onActivityStarted())
        assertTrue(state.shouldShowUpdatePrompt(state.entryId, update, false, false, false))
    }

    @Test fun promptsAgainInSameEntryIfNewerReleaseTagAppearsLater() {
        val state = AppEntrySessionStateMachine()
        val v18 = downloadableRelease("v1.18.0")
        val v19 = downloadableRelease("v1.19.0")

        state.markUpdatePromptHandled(state.entryId, v18.tagName)
        assertFalse(state.shouldShowUpdatePrompt(state.entryId, v18, false, false, false))
        assertTrue(state.shouldShowUpdatePrompt(state.entryId, v19, false, false, false))
    }

    @Test fun refreshPolicyReusesFreshDownloadableCacheAndRechecksCurrentOnNewEntryAfterCooldown() {
        val state = AppEntrySessionStateMachine()
        val update = downloadableRelease()
        val current = currentRelease()

        // First entry with expired/empty cache refreshes immediately
        assertTrue(state.shouldRefreshForEntry(1L, null, cacheExpired = true, nowElapsedMs = 1_000L, lastCheckedAtMs = null))
        state.recordEntryChecked(1L)

        // Same entry with valid cache does not refresh
        assertFalse(state.shouldRefreshForEntry(1L, current, cacheExpired = false, nowElapsedMs = 60_000L, lastCheckedAtMs = 1_000L))

        // New app entry with already-known downloadable update reuses cache (no redundant API call)
        assertFalse(state.shouldRefreshForEntry(2L, update, cacheExpired = false, nowElapsedMs = 60_000L, lastCheckedAtMs = 1_000L))

        // New app entry when previously "up-to-date" respects minimum debounce, then rechecks fresh
        assertFalse(
            state.shouldRefreshForEntry(
                entryId = 2L,
                cachedRelease = current,
                cacheExpired = false,
                nowElapsedMs = 1_000L + ENTRY_REFRESH_MIN_INTERVAL_MS - 1L,
                lastCheckedAtMs = 1_000L,
            ),
        )
        assertTrue(
            state.shouldRefreshForEntry(
                entryId = 2L,
                cachedRelease = current,
                cacheExpired = false,
                nowElapsedMs = 1_000L + ENTRY_REFRESH_MIN_INTERVAL_MS,
                lastCheckedAtMs = 1_000L,
            ),
        )
    }

    @Test fun formatsApkSizesCleanly() {
        assertNull(formatUpdateApkSize(0L))
        assertNull(formatUpdateApkSize(-10L))
        assertEquals("512 KB", formatUpdateApkSize(512L * 1024L))
        assertEquals("74,6 MB", formatUpdateApkSize((74.6 * 1024 * 1024).toLong()))
    }
}
