package com.swordfish.lemuroid.app.shared.hub

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.PackageInfo
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.FileProvider
import com.swordfish.lemuroid.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipFile
import java.util.UUID

data class GitHubReleaseInfo(
    val tagName: String,
    val title: String,
    val notes: String,
    val assetName: String,
    val downloadUrl: String,
    val assetSizeBytes: Long,
    val isNewer: Boolean,
    val hasIncompatibleAssets: Boolean = false,
    val hasMissingApk: Boolean = false,
) {
    val canDownload: Boolean get() = isNewer && downloadUrl.isNotBlank()
}

object GitHubReleaseUpdater {
    private val downloadCoordinator = UpdateDownloadCoordinator()
    private const val REPO_OWNER = "jrobertojr"
    private const val REPO_NAME = "lemuroid-custom"
    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"

    @Volatile
    var cachedRelease: GitHubReleaseInfo? = null
        private set

    @Volatile
    private var checkedAtElapsedMs: Long? = null

    fun shouldRefreshRelease(): Boolean =
        cachedRelease == null || releaseCacheExpired(checkedAtElapsedMs, SystemClock.elapsedRealtime())

    fun nextRefreshDelayMs(): Long =
        releaseCacheRemainingMs(checkedAtElapsedMs, SystemClock.elapsedRealtime())

    internal fun lastCheckedElapsedMs(): Long? = checkedAtElapsedMs

    fun currentInstalledVersion(): String =
        BuildConfig.VERSION_NAME.substringBefore('-').trim()

    fun canInstallPackages(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    fun createUnknownSourcesSettingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    suspend fun checkLatestRelease(context: Context): Result<GitHubReleaseInfo> =
        withContext(Dispatchers.IO) {
            runCatching {
                val conn =
                    (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 8000
                        readTimeout = 10000
                        setRequestProperty("Accept", "application/vnd.github+json")
                        setRequestProperty("User-Agent", "VideoGame-Updater/${BuildConfig.VERSION_NAME}")
                    }
                val body =
                    try {
                        val code = conn.responseCode
                        if (code == 404) {
                            throw IllegalStateException("Nenhum release publicado ainda no GitHub.")
                        }
                        if (code !in 200..299) {
                            throw IllegalStateException("GitHub respondeu HTTP $code")
                        }
                        conn.inputStream.use { String(it.readBoundedBytes(2L * 1024L * 1024L), Charsets.UTF_8) }
                    } finally {
                        conn.disconnect()
                    }

                val root = JSONObject(body)
                val tag = root.optString("tag_name", "").trim()
                val title = root.optString("name", tag).ifBlank { tag }
                val notes = root.optString("body", "").trim()
                val assets = root.optJSONArray("assets")

                val apkAssets = mutableListOf<Triple<String, String, Long>>()
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.optJSONObject(i) ?: continue
                        val name = a.optString("name", "")
                        val url = a.optString("browser_download_url", "")
                        val size = a.optLong("size", 0L)
                        if (name.endsWith(".apk", ignoreCase = true) && url.isNotBlank()) {
                            apkAssets += Triple(name, url, size)
                        }
                    }
                }

                val bestAsset = selectReleaseApk(apkAssets, Build.SUPPORTED_ABIS.toList()) { it.first }
                val installed = currentInstalledVersion()
                val isNewer = isRemoteVersionNewer(tag, installed)
                val availability = releaseAvailability(isNewer, apkAssets.size, bestAsset != null)
                val info =
                    GitHubReleaseInfo(
                        tagName = tag.ifBlank { installed },
                        title = title,
                        notes = notes,
                        assetName = bestAsset?.first.orEmpty(),
                        downloadUrl = bestAsset?.second.orEmpty(),
                        assetSizeBytes = bestAsset?.third ?: 0L,
                        isNewer = isNewer,
                        hasIncompatibleAssets = availability == ReleaseAvailability.INCOMPATIBLE,
                        hasMissingApk = availability == ReleaseAvailability.MISSING_APK,
                    )
                cachedRelease = info
                checkedAtElapsedMs = SystemClock.elapsedRealtime()
                Timber.i(
                    "GitHubReleaseUpdater: installed=%s latest=%s isNewer=%s asset=%s",
                    installed,
                    info.tagName,
                    info.isNewer,
                    info.assetName,
                )
                info
            }.onFailure { if (it is CancellationException) throw it }
        }

    suspend fun downloadAndLaunchInstaller(
        context: Context,
        release: GitHubReleaseInfo,
        onProgress: (percent: Int, message: String) -> Unit,
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                downloadCoordinator.runExclusive {
                    if (release.downloadUrl.isBlank()) {
                        throw IllegalStateException("Nenhum APK compatível encontrado para a arquitetura deste dispositivo.")
                    }
                    if (!canInstallPackages(context)) {
                        withContext(Dispatchers.Main) {
                            AppEntrySessionTracker.suppressNextEntry()
                            runCatching { context.startActivity(createUnknownSourcesSettingsIntent(context)) }
                        }
                        throw IllegalStateException(
                            "Autorize 'Instalar apps desconhecidos' nas configurações e tente atualizar novamente.",
                        )
                    }
                    val updatesDir = File(context.cacheDir, "updates")
                    check(updatesDir.isDirectory || updatesDir.mkdirs()) { "Não foi possível acessar a pasta de atualização." }
                    // Installer reads are asynchronous. Keep recently published APKs intact.
                    val now = System.currentTimeMillis()
                    updatesDir.listFiles()?.filter { it.isFile && staleUpdateFile(it.name, it.lastModified(), now) }
                        ?.forEach { runCatching { it.delete() } }
                    requireUpdateDownloadSpace(release.assetSizeBytes, updatesDir.usableSpace)

                    val rawName = release.assetName.ifBlank { "VideoGame-${release.tagName}.apk" }
                    val strippedName = rawName.substringAfterLast('/').substringAfterLast('\\').replace("..", "_")
                    val sanitized = strippedName.replace(Regex("[^a-zA-Z0-9._-]"), "_").trimStart('.')
                    val safeName =
                        when {
                            sanitized.isBlank() -> "VideoGame-update.apk"
                            sanitized.endsWith(".apk", ignoreCase = true) -> sanitized
                            else -> "$sanitized.apk"
                        }
                    val outFile = File(updatesDir, "update-${UUID.randomUUID()}-$safeName")
                    val partFile = File(updatesDir, outFile.name + ".part")

                    withContext(Dispatchers.Main) {
                        onProgress(0, "Baixando atualização ${release.tagName}...")
                    }

                    val conn =
                        (URL(release.downloadUrl).openConnection() as HttpURLConnection).apply {
                            instanceFollowRedirects = true
                            connectTimeout = 15000
                            readTimeout = 30000
                            setRequestProperty("User-Agent", "VideoGame-Updater/${BuildConfig.VERSION_NAME}")
                        }
                    var downloadSucceeded = false
                    try {
                        if (conn.responseCode !in 200..299) {
                            throw IllegalStateException("Falha ao baixar APK (HTTP ${conn.responseCode})")
                        }
                        val total = conn.contentLengthCompat.takeIf { it > 0L } ?: release.assetSizeBytes
                        check(total > 0L) { "Não foi possível confirmar o tamanho do APK da atualização." }
                        requireUpdateDownloadSpace(total, updatesDir.usableSpace)
                        var downloaded = 0L
                        var lastPct = -1
                        conn.inputStream.use { input ->
                            FileOutputStream(partFile).use { output ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val read = input.read(buf)
                                    if (read < 0) break
                                    if (read == 0) continue
                                    check(downloaded <= MAX_UPDATE_APK_BYTES - read) { "O download excedeu o limite de tamanho do APK." }
                                    output.write(buf, 0, read)
                                    downloaded += read
                                    val pct =
                                        if (total > 0L) {
                                            ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                        } else {
                                            0
                                        }
                                    if (pct != lastPct) {
                                        lastPct = pct
                                        withContext(Dispatchers.Main) {
                                            onProgress(pct, "Baixando ${release.tagName}... $pct%")
                                        }
                                    }
                                }
                            }
                        }
                        check(downloaded > 0L && (total <= 0L || downloaded == total)) {
                            "Download incompleto: $downloaded de $total bytes. Tente novamente."
                        }
                        currentCoroutineContext().ensureActive()
                        validateDownloadedApk(context, partFile)
                        currentCoroutineContext().ensureActive()
                        check(partFile.renameTo(outFile)) { "Não foi possível publicar o APK completo." }
                        downloadSucceeded = true
                    } catch (t: Throwable) {
                        runCatching { outFile.delete() }
                        throw t
                    } finally {
                        conn.disconnect()
                        runCatching { partFile.delete() }
                        if (!downloadSucceeded) {
                            runCatching { outFile.delete() }
                        }
                    }

                    val apkUri =
                        FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.updater.fileprovider",
                            outFile,
                        )
                    val installIntent =
                        Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(apkUri, "application/vnd.android.package-archive")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    withContext(Dispatchers.Main) {
                        onProgress(100, "Abrindo instalador da versão ${release.tagName}...")
                        AppEntrySessionTracker.suppressNextEntry()
                        context.startActivity(installIntent)
                    }
                }
            }.onFailure { if (it is CancellationException) throw it }
        }

    // The Android installer remains the final authority. Fail early with a useful explanation
    // instead of presenting a different app, a downgrade, or an incompatible native build.
    private fun validateDownloadedApk(context: Context, apk: File) {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val incoming = pm.getPackageArchiveInfo(apk.absolutePath, flags)
            ?: error("O arquivo baixado não é um APK válido.")
        check(incoming.packageName == context.packageName) {
            "O APK pertence a outro aplicativo (${incoming.packageName}); a instalação foi interrompida."
        }
        val installed = pm.getPackageInfo(context.packageName, flags)
        fun code(info: PackageInfo): Long = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            info.versionCode.toLong()
        }
        check(code(incoming) > code(installed)) {
            "O APK não possui um código de versão superior ao instalado. A release precisa ser corrigida."
        }
        val signatureMatches = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val currentSigners = installed.signingInfo?.apkContentsSigners.orEmpty()
            val incomingInfo = incoming.signingInfo
            val acceptedSigners = if (incomingInfo?.hasMultipleSigners() == true) {
                incomingInfo.apkContentsSigners.orEmpty()
            } else {
                incomingInfo?.signingCertificateHistory.orEmpty()
            }
            currentSigners.isNotEmpty() && if (currentSigners.size > 1 || incomingInfo?.hasMultipleSigners() == true) {
                currentSigners.toSet() == acceptedSigners.toSet()
            } else {
                acceptedSigners.contains(currentSigners.single())
            }
        } else {
            val installedSigners = installed.signatures.orEmpty().toSet()
            installedSigners.isNotEmpty() && installedSigners == incoming.signatures.orEmpty().toSet()
        }
        check(signatureMatches) {
            "A assinatura deste APK é diferente da instalação atual. Seus dados foram preservados."
        }
        val nativeAbis = ZipFile(apk).use { zip ->
            val abis = mutableSetOf<String>()
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val path = entries.nextElement().name.split('/')
                if (path.size == 3 && path[0] == "lib" && path[2].endsWith(".so")) abis += path[1]
            }
            abis
        }
        check(nativeAbis.isNotEmpty() && Build.SUPPORTED_ABIS.any { it in nativeAbis }) {
            "O APK não contém bibliotecas compatíveis com a arquitetura deste dispositivo."
        }
    }

    fun isRemoteVersionNewer(
        remoteTag: String,
        localVersion: String,
    ): Boolean {
        val rParts = parseVersionParts(remoteTag)
        val lParts = parseVersionParts(localVersion)
        val len = maxOf(rParts.size, lParts.size)
        for (i in 0 until len) {
            val r = rParts.getOrElse(i) { 0 }
            val l = lParts.getOrElse(i) { 0 }
            if (r != l) return r > l
        }
        return false
    }

    private fun parseVersionParts(raw: String): List<Int> {
        val clean = raw.trim().removePrefix("v").removePrefix("V").substringBefore('-')
        return clean.split('.').mapNotNull { it.toIntOrNull() }
    }
}
