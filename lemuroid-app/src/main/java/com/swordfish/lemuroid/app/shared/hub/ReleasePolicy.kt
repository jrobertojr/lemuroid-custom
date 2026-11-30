package com.swordfish.lemuroid.app.shared.hub

import java.util.Locale

internal const val RELEASE_CACHE_TTL_MS = 15 * 60 * 1000L

internal fun releaseCacheExpired(checkedAt: Long?, now: Long): Boolean =
    checkedAt == null || now < checkedAt || now - checkedAt >= RELEASE_CACHE_TTL_MS

internal fun releaseCacheRemainingMs(checkedAt: Long?, now: Long): Long =
    if (releaseCacheExpired(checkedAt, now)) 0L else RELEASE_CACHE_TTL_MS - (now - checkedAt!!)

internal enum class ReleaseAvailability { CURRENT, READY, MISSING_APK, INCOMPATIBLE }

internal fun releaseAvailability(newer: Boolean, apkCount: Int, compatible: Boolean): ReleaseAvailability =
    when {
        !newer -> ReleaseAvailability.CURRENT
        compatible -> ReleaseAvailability.READY
        apkCount == 0 -> ReleaseAvailability.MISSING_APK
        else -> ReleaseAvailability.INCOMPATIBLE
    }

/** Only explicit architecture names are accepted; "64bit" cannot distinguish ARM from x86. */
internal fun <T> selectReleaseApk(assets: List<T>, supportedAbis: List<String>, name: (T) -> String): T? {
    fun matches(asset: T, token: String): Boolean =
        Regex("(^|[^a-z0-9])${Regex.escape(token)}($|[^a-z0-9])")
            .containsMatchIn(name(asset).lowercase(Locale.ROOT))

    fun architecture(asset: T): String? = when {
        matches(asset, "arm64-v8a") || matches(asset, "arm64") -> "arm64-v8a"
        matches(asset, "armeabi-v7a") || matches(asset, "armv7") -> "armeabi-v7a"
        matches(asset, "x86_64") || matches(asset, "x86-64") || matches(asset, "x64") -> "x86_64"
        matches(asset, "x86") -> "x86"
        else -> null
    }
    val abis = supportedAbis.map { it.lowercase(Locale.ROOT) }
    // A universal build keeps the preferred ABI, unlike a secondary 32-bit-only build.
    assets.firstOrNull { architecture(it) == abis.firstOrNull() && abis.isNotEmpty() }?.let { return it }
    assets.firstOrNull { matches(it, "universal") }?.let { return it }
    for (abi in abis.drop(1)) {
        assets.firstOrNull { architecture(it) == abi }?.let { return it }
    }
    return null
}
