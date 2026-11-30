package com.swordfish.lemuroid.app.shared.hub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleasePolicyTest {
    private fun select(vararg assets: String, abis: List<String> = listOf("arm64-v8a", "armeabi-v7a")): String? =
        selectReleaseApk(assets.toList(), abis) { it }

    @Test fun newerReleaseWithoutAnApkIsNotCurrent() {
        assertEquals(ReleaseAvailability.MISSING_APK, releaseAvailability(true, 0, false))
        assertEquals(ReleaseAvailability.INCOMPATIBLE, releaseAvailability(true, 1, false))
        assertEquals(ReleaseAvailability.READY, releaseAvailability(true, 1, true))
        assertEquals(ReleaseAvailability.CURRENT, releaseAvailability(false, 0, false))
    }

    @Test fun prefersPrimaryAbiRegardlessOfAssetOrder() {
        assertEquals("app-arm64-v8a.apk", select("app-universal.apk", "app-armv7.apk", "app-arm64-v8a.apk"))
    }

    @Test fun universalPreservesPreferredArchitectureInsteadOfFallingBackTo32Bit() {
        assertEquals("app-universal.apk", select("app-armv7.apk", "app-universal.apk"))
        assertEquals("app-armv7.apk", select("app-armv7.apk"))
    }

    @Test fun ambiguousBitCountsAndNamesAreNotArchitectureIdentifiers() {
        assertNull(select("app-64bit.apk", "app-32bit.apk", "app-notarm64.apk"))
        assertNull(select("app-x86_64.apk", abis = listOf("x86")))
        assertNull(select("app-arm64.apk", abis = listOf("armeabi-v7a")))
    }

    @Test fun supportsExplicitX86AndCaseInsensitiveNames() {
        assertEquals("APP-X86_64.APK", select("app-x86.apk", "APP-X86_64.APK", abis = listOf("x86_64", "x86")))
        assertEquals("app-x86.apk", select("app-x86.apk", abis = listOf("x86")))
        assertEquals("APP-ARMEABI-V7A.APK", select("APP-ARMEABI-V7A.APK", abis = listOf("armeabi-v7a")))
    }

    @Test fun cacheExpiresAtDeadlineAndAfterClockReset() {
        assertTrue(releaseCacheExpired(null, 10))
        assertFalse(releaseCacheExpired(100, 100 + RELEASE_CACHE_TTL_MS - 1))
        assertTrue(releaseCacheExpired(100, 100 + RELEASE_CACHE_TTL_MS))
        assertTrue(releaseCacheExpired(100, 99))
    }

    @Test fun schedulesOnlyTheRemainingCacheLifetime() {
        assertEquals(RELEASE_CACHE_TTL_MS - 100L, releaseCacheRemainingMs(100L, 200L))
        assertEquals(0L, releaseCacheRemainingMs(null, 200L))
        assertEquals(0L, releaseCacheRemainingMs(100L, 100L + RELEASE_CACHE_TTL_MS))
        assertEquals(0L, releaseCacheRemainingMs(100L, 99L))
    }

    @Test fun versionComparisonRequiresAnActualIncrease() {
        assertTrue(GitHubReleaseUpdater.isRemoteVersionNewer("v1.18.0", "1.17.0-DEBUG"))
        assertFalse(GitHubReleaseUpdater.isRemoteVersionNewer("v1.17.0", "1.17.0-DEBUG"))
        assertFalse(GitHubReleaseUpdater.isRemoteVersionNewer("v1.16.99", "1.17.0"))
        assertTrue(GitHubReleaseUpdater.isRemoteVersionNewer("v1.17.0.1", "1.17"))
    }
}
