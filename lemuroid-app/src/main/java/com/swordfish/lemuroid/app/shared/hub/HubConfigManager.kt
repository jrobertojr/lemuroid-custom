package com.swordfish.lemuroid.app.shared.hub

import android.content.Context
import android.net.Uri
import android.os.Looper
import android.provider.DocumentsContract
import androidx.compose.ui.graphics.Color
import androidx.documentfile.provider.DocumentFile
import com.swordfish.lemuroid.R
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.FrontendTheme
import com.swordfish.lemuroid.lib.library.SystemID
import com.swordfish.lemuroid.lib.library.db.RetrogradeDatabase
import com.swordfish.lemuroid.lib.preferences.SharedPreferencesHelper
import com.swordfish.lemuroid.lib.storage.local.StorageAccessFrameworkProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import java.io.IOException
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Unified server presets for the Multiplayer module.
 * [DEFAULT_SAO_PAULO] is the initial discovery preset; listing a room does not establish a netplay session.
 */
enum class MultiplayerServerPreset(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val lobbyListUrl: String,
    val relayHost: String,
    val relayPort: Int,
    val mitmHandle: String = "",
    val isLan: Boolean = false,
) {
    DEFAULT_SAO_PAULO(
        id = "default_sao_paulo",
        displayName = "Brasil — São Paulo",
        subtitle = "Somente salas do relay Brasil / América do Sul",
        lobbyListUrl = "http://lobby.libretro.com/list/",
        relayHost = "southamerica-east1.relay.retroarch.com",
        relayPort = 55435,
        mitmHandle = "saopaulo",
    ),
    RETROARCH_SOUTH_AMERICA_ALL(
        id = "retroarch_south_america_all",
        displayName = "América Latina (RetroArch)",
        subtitle = "Salas de toda a América do Sul e Central",
        lobbyListUrl = "http://lobby.libretro.com/list/",
        relayHost = "southamerica-east1.relay.retroarch.com",
        relayPort = 55435,
        mitmHandle = "saopaulo",
    ),
    SECONDARY_USA(
        id = "secondary_usa",
        displayName = "EUA — Nova York",
        subtitle = "Somente salas do relay EUA / América do Norte",
        lobbyListUrl = "http://lobby.libretro.com/list/",
        relayHost = "us-east1.relay.retroarch.com",
        relayPort = 55435,
        mitmHandle = "nyc",
    ),
    SECONDARY_EUROPE(
        id = "secondary_europe",
        displayName = "Europa — Bélgica / Madrid",
        subtitle = "Somente salas do relay Europa",
        lobbyListUrl = "http://lobby.libretro.com/list/",
        relayHost = "europe-west1.relay.retroarch.com",
        relayPort = 55435,
        mitmHandle = "madrid",
    ),
    SECONDARY_ASIA(
        id = "secondary_asia",
        displayName = "Ásia — Singapura",
        subtitle = "Somente salas do relay Ásia / Oceania",
        lobbyListUrl = "http://lobby.libretro.com/list/",
        relayHost = "asia-southeast1.relay.retroarch.com",
        relayPort = 55435,
        mitmHandle = "singapore",
    ),
    GLOBAL_ALL(
        id = "global_all",
        displayName = "Global — Todos os Servidores",
        subtitle = "Todas as salas públicas do RetroArch no mundo",
        lobbyListUrl = "http://lobby.libretro.com/list/",
        relayHost = "southamerica-east1.relay.retroarch.com",
        relayPort = 55435,
        mitmHandle = "saopaulo",
    ),
    KAILLERA_SOUTH_AMERICA(
        id = "kaillera_south_america",
        displayName = "Kaillera — Brasil & América do Sul",
        subtitle = "Servidores UDP na América do Sul (menor ping)",
        lobbyListUrl = "http://kaillera.com/raw_server_list2.php?version=0.9",
        relayHost = "",
        relayPort = 27888,
        mitmHandle = "kaillera_sa",
    ),
    KAILLERA_PUBLIC(
        id = "kaillera_public",
        displayName = "Kaillera — América do Norte & Europa",
        subtitle = "Servidores públicos UDP nas Américas e Europa",
        lobbyListUrl = "http://kaillera.com/raw_server_list2.php?version=0.9",
        relayHost = "",
        relayPort = 27888,
        mitmHandle = "kaillera_west",
    ),
    KAILLERA_EUROPE(
        id = "kaillera_europe",
        displayName = "Kaillera — Europa",
        subtitle = "Servidores públicos UDP na Europa",
        lobbyListUrl = "http://kaillera.com/raw_server_list2.php?version=0.9",
        relayHost = "",
        relayPort = 27888,
        mitmHandle = "kaillera_eu",
    ),
    KAILLERA_ASIA(
        id = "kaillera_asia",
        displayName = "Kaillera — Ásia (Arcade & Luta)",
        subtitle = "Coreia, China, Vietnã e Japão (salas de arcade)",
        lobbyListUrl = "http://kaillera.com/raw_server_list2.php?version=0.9",
        relayHost = "",
        relayPort = 27888,
        mitmHandle = "kaillera_asia",
    ),
    KAILLERA_ALL(
        id = "kaillera_all",
        displayName = "Kaillera — Global (Todos)",
        subtitle = "Todos os servidores públicos Kaillera ativos",
        lobbyListUrl = "http://kaillera.com/raw_server_list2.php?version=0.9",
        relayHost = "",
        relayPort = 27888,
        mitmHandle = "kaillera_all",
    ),
    PPSSPP_EAHUB(
        id = "ppsspp_eahub",
        displayName = "EA Nation Hub (PSP Ad-Hoc)",
        subtitle = "Salas públicas ao vivo de PSP (Monster Hunter, Tekken 6...)",
        lobbyListUrl = "https://adhoc.eahub.eu/data.json",
        relayHost = "eahub.eu",
        relayPort = 27312,
        mitmHandle = "eahub",
    ),
    PPSSPP_MGN(
        id = "ppsspp_mgn",
        displayName = "Madness Gaming Network (PSP Ad-Hoc)",
        subtitle = "Salas públicas ao vivo de PSP na América do Norte",
        lobbyListUrl = "http://psp.mgn.pub/status.xml",
        relayHost = "psp.mgn.pub",
        relayPort = 27312,
        mitmHandle = "mgn",
    ),
    PPSSPP_BRASIL(
        id = "ppsspp_brasil",
        displayName = "PSP Brasil & Socom (Ad-Hoc)",
        subtitle = "Relays públicos brasileiros e globais do registro PPSSPP",
        lobbyListUrl = "",
        relayHost = "brazil-01.sprawl-relay.link",
        relayPort = 27312,
        mitmHandle = "pspbr",
    ),
    PPSSPP_SPRAWL_BRASIL(
        id = "ppsspp_sprawl_brasil",
        displayName = "Sprawl Relay — Brasil (PSP Ad-Hoc)",
        subtitle = "Relay brasileiro de baixíssima latência para PSP",
        lobbyListUrl = "",
        relayHost = "brazil-01.sprawl-relay.link",
        relayPort = 27312,
        mitmHandle = "sprawl_br",
    ),
    PPSSPP_NT_ARENA_BRASIL(
        id = "ppsspp_nt_arena_brasil",
        displayName = "NT Arena Brasil (PSP Ad-Hoc)",
        subtitle = "Servidor brasileiro público de PSP Ad-Hoc",
        lobbyListUrl = "",
        relayHost = "ntarena.duckdns.org",
        relayPort = 27312,
        mitmHandle = "ntarena_br",
    ),
    PPSSPP_SOCOM(
        id = "ppsspp_socom",
        displayName = "Socom Ad-Hoc Oficial (PSP)",
        subtitle = "Servidor padrão global oficial do PPSSPP",
        lobbyListUrl = "",
        relayHost = "socom.cc",
        relayPort = 27312,
        mitmHandle = "socom",
    ),
    PPSSPP_PSI_HATE(
        id = "ppsspp_psi_hate",
        displayName = "Psi-Hate EUA (PSP Ad-Hoc)",
        subtitle = "Servidor público norte-americano (Minnesota)",
        lobbyListUrl = "",
        relayHost = "psi-hate.com",
        relayPort = 27312,
        mitmHandle = "psihate",
    ),
    PPSSPP_ARENA_ANYWHERE(
        id = "ppsspp_arena_anywhere",
        displayName = "ArenaAnywhere EUA (PSP Ad-Hoc)",
        subtitle = "Relay público ArenaAnywhere América do Norte",
        lobbyListUrl = "",
        relayHost = "relay-usa.arenaanywhere.site",
        relayPort = 27312,
        mitmHandle = "arena_us",
    ),
    PPSSPP_GAMES_NEXUS(
        id = "ppsspp_games_nexus",
        displayName = "Games Nexus Europa (PSP Ad-Hoc)",
        subtitle = "Servidor público europeu (Milão, Itália)",
        lobbyListUrl = "",
        relayHost = "adhoc.gamesnexus.ovh",
        relayPort = 27312,
        mitmHandle = "gamesnexus",
    ),
    DIRECT_IP(
        id = "direct_ip",
        displayName = "Conexão Direta (IP : Porta)",
        subtitle = "Conecte por IP:Porta em um amigo ou servidor privado",
        lobbyListUrl = "",
        relayHost = "",
        relayPort = 55435,
        mitmHandle = "direct",
    ),
    LOCAL_LAN(
        id = "local_lan",
        displayName = "Rede Local (Wi-Fi / LAN)",
        subtitle = "Salas na mesma rede Wi-Fi + download direto de ROM",
        lobbyListUrl = "",
        relayHost = "",
        relayPort = 55435,
        mitmHandle = "",
        isLan = true,
    ),
    ;

    companion object {
        val DEFAULT: MultiplayerServerPreset = DEFAULT_SAO_PAULO

        fun fromId(id: String?): MultiplayerServerPreset =
            entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

enum class HubLayoutVariant {
    ESSENTIAL,
    SHELF_VERTICAL,
    CINEMA_HERO,
    CONSOLE_DOCK,
    CRT_CHANNEL,
    SYNTH_GRID,
    VINYL_STAGE,
    STEEL_RACK,
    SHOWCASE_3D,
    ZYPER_OS,
}

data class HubThemeVisuals(
    val theme: FrontendTheme,
    val displayName: String,
    val subtitle: String,
    val accent: Color,
    val secondaryAccent: Color,
    val cardSurface: Color,
    val cardBorder: Color,
    val scrimTop: Color,
    val scrimBottom: Color,
    val webThemeKey: String,
    val webBgHex: String,
    val webSurfaceHex: String,
    val webCardHex: String,
    val webAccentHex: String,
    val webAccent2Hex: String,
    val isLight: Boolean = false,
    val textPrimary: Color = Color(0xFFF8FAFC),
    val textSecondary: Color = Color(0xFFCBD5E1),
    val textMuted: Color = Color(0xFF94A3B8),
    val accentContrast: Color = Color(0xFF0A0D12),
    val surfaceBg: Color = Color(0xFF0B1120),
    val cornerRadiusDp: Int = 18,
    val hubLayout: HubLayoutVariant = HubLayoutVariant.ESSENTIAL,
    val webLayoutKey: String = "essential",
    val webTextPrimaryHex: String = "#F8FAFC",
    val webTextSecondaryHex: String = "#CBD5E1",
    val webTextMutedHex: String = "#94A3B8",
    val webBorderHex: String = "rgba(255, 255, 255, 0.14)",
    val webOverlayHex: String = "rgba(6, 9, 14, 0.84)",
    val webAccentContrastHex: String = "#0A0D12",
)

object HubConfigManager {
    private const val PREF_KEY_MP_SERVER = "pref_key_multiplayer_server_preset"
    private const val PREF_KEY_CONSOLE_FOLDER_PREFIX = "pref_key_hub_console_folder_"
    private const val PREF_KEY_MP_PLAYER_DISPLAY_NAME = "hub_mp_player_display_name"
    private const val PREF_KEY_MP_PPSSPP_MAC_ADDRESS = "hub_mp_ppsspp_mac_address"
    private const val PREF_KEY_MP_SHOW_HUD = "hub_mp_show_hud"
    private val MAC_ADDRESS_REGEX = Regex("^[0-9a-fA-F]{2}(:[0-9a-fA-F]{2}){5}$")

    private val indexedCache = IndexedLibrarySnapshotCache()
    private val indexedScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val indexedLoadMutex = Mutex()
    private val indexedObserverLock = Any()
    private val libraryRevision = AtomicLong(1L)
    private var indexedObserver: Job? = null
    @Volatile private var initialLoadDeferred: CompletableDeferred<List<com.swordfish.lemuroid.lib.library.db.entity.Game>?>? = null
    @Volatile private var boundDatabase: RetrogradeDatabase? = null

    fun getLibraryRevision(): Long = libraryRevision.get()

    // A Room observer remains active while MainActivity is stopped behind the Locadora WebView.
    fun bindDatabase(retrogradeDb: RetrogradeDatabase) {
        synchronized(indexedObserverLock) {
            if (boundDatabase === retrogradeDb && indexedObserver?.isActive == true) return
            indexedObserver?.cancel()
            initialLoadDeferred?.complete(null)
            boundDatabase = retrogradeDb
            val loadSignal = if (indexedCache.loaded) null else CompletableDeferred<List<com.swordfish.lemuroid.lib.library.db.entity.Game>?>()
            initialLoadDeferred = loadSignal
            indexedObserver = indexedScope.launch {
                try {
                    retrogradeDb.gameDao().selectBySystemsList(SystemID.entries.map { it.dbname }).collect { games ->
                        if (boundDatabase === retrogradeDb) {
                            val published = publishIndexedGames(retrogradeDb, games)
                            loadSignal?.complete(published)
                        }
                    }
                } catch (cancelled: CancellationException) {
                    loadSignal?.complete(null)
                    throw cancelled
                } catch (error: Exception) {
                    loadSignal?.complete(null)
                    timber.log.Timber.e(error, "Could not observe the unified library; preserving the previous snapshot")
                }
            }
        }
    }

    fun updateIndexedGamesSnapshot(games: List<com.swordfish.lemuroid.lib.library.db.entity.Game>) {
        // Legacy UI emissions include an initial nullable.orEmpty placeholder. Once a DB is
        // bound, only its independent observer/query may publish authoritative contents.
        if (boundDatabase == null) {
            val previous = indexedCache.snapshot()
            val updated = indexedCache.replace(games)
            if (updated != previous) {
                libraryRevision.incrementAndGet()
            }
        }
    }

    suspend fun ensureIndexedGamesLoaded(retrogradeDb: RetrogradeDatabase): List<com.swordfish.lemuroid.lib.library.db.entity.Game> {
        bindDatabase(retrogradeDb)
        if (indexedCache.loaded) return indexedCache.snapshot()
        // If bindDatabase's Room observer is already fetching the initial snapshot, await it
        // instead of firing a duplicate full-table .first() scan.
        initialLoadDeferred?.let { deferred ->
            val fromObserver = deferred.await()
            if (fromObserver != null && indexedCache.loaded) return fromObserver
        }
        if (indexedCache.loaded) return indexedCache.snapshot()
        return indexedLoadMutex.withLock {
            if (indexedCache.loaded) return@withLock indexedCache.snapshot()
            try {
                refreshIndexedGamesSnapshot()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // An unavailable database is not an authoritative empty library; a later call retries.
                timber.log.Timber.e(error, "Could not load the unified library snapshot")
                indexedCache.snapshot()
            }
        }
    }

    /** Fresh DB read for scanFolders. Failure is surfaced so callers cannot publish a false empty scan. */
    suspend fun refreshIndexedGamesSnapshot(): List<com.swordfish.lemuroid.lib.library.db.entity.Game> = withContext(Dispatchers.IO) {
        val db = checkNotNull(boundDatabase) { "A biblioteca ainda não foi conectada ao banco de dados." }
        bindDatabase(db)
        val games = db.gameDao().selectBySystemsList(SystemID.entries.map { it.dbname }).first()
        publishIndexedGames(db, games)
    }

    private suspend fun publishIndexedGames(db: RetrogradeDatabase, games: List<com.swordfish.lemuroid.lib.library.db.entity.Game>): List<com.swordfish.lemuroid.lib.library.db.entity.Game> {
        val previous = indexedCache.snapshot()
        // Jogar observes Room directly. Remove a row inserted by an older in-flight scan,
        // not just its cached representation in the Locadora. The SQL timestamp condition
        // protects a re-download indexed after deletion, even if this emission is stale.
        indexedCache.staleDeletionCutoffs(games).forEach { (uri, cutoff) ->
            db.gameDao().deleteStaleByFileUri(uri, cutoff)
        }
        val updated = indexedCache.replace(games)
        if (updated != previous) {
            libraryRevision.incrementAndGet()
        }
        return updated
    }

    /** Call only after the provider confirmed physical deletion of this exact document URI. */
    suspend fun removeDeletedRomFromIndex(fileUri: String): Int = withContext(Dispatchers.IO) {
        require(fileUri.isNotBlank()) { "URI da ROM excluída ausente." }
        indexedCache.markDeleted(fileUri, System.currentTimeMillis())
        libraryRevision.incrementAndGet()
        val db = checkNotNull(boundDatabase) { "A biblioteca ainda não foi conectada ao banco de dados." }
        // Foreign-key cascade removes index datafile rows only. SRAM and savestates are untouched.
        val removed = db.gameDao().deleteByFileUri(fileUri)
        refreshIndexedGamesSnapshot()
        removed
    }

    private fun refreshIndexedGamesIfNeeded() {
        val db = boundDatabase ?: return
        bindDatabase(db)
        if (indexedCache.loaded || Looper.myLooper() == Looper.getMainLooper()) return
        runCatching { runBlocking(Dispatchers.IO) { ensureIndexedGamesLoaded(db) } }
    }

    fun getIndexedGamesSnapshot(): List<com.swordfish.lemuroid.lib.library.db.entity.Game> {
        refreshIndexedGamesIfNeeded()
        return indexedCache.snapshot()
    }

    fun getActiveTheme(context: Context): FrontendTheme {
        val prefs = SharedPreferencesHelper.getSharedPreferences(context)
        val key = prefs.getString(context.getString(R.string.pref_key_frontend_theme), null)
        return FrontendTheme.fromKey(key)
    }

    fun setActiveTheme(
        context: Context,
        theme: FrontendTheme,
    ) {
        val prefs = SharedPreferencesHelper.getSharedPreferences(context)
        prefs.edit()
            .putString(context.getString(R.string.pref_key_frontend_theme), theme.key)
            .commit()
    }

    fun getGlobalRomFolderUri(context: Context): String? =
        com.swordfish.lemuroid.lib.preferences.RomFolderPreferences.get(context)

    fun getReadableGlobalRomFolder(context: Context): String {
        val raw = getGlobalRomFolderUri(context)
        if (!raw.isNullOrBlank()) {
            return readableTreePath(raw)
        }
        return "Nenhuma pasta configurada"
    }

    fun getAllConsoleFolderUris(context: Context): Set<String> {
        val prefs = SharedPreferencesHelper.getSharedPreferences(context)
        return prefs.all.entries
            .filter { it.key.startsWith(PREF_KEY_CONSOLE_FOLDER_PREFIX) }
            .mapNotNull { it.value as? String }
            .filter { it.isNotBlank() }
            .toSet()
    }

    fun getConsoleFolderUri(
        context: Context,
        consoleId: String,
    ): String? {
        val prefs = SharedPreferencesHelper.getSharedPreferences(context)
        val direct =
            prefs.getString("$PREF_KEY_CONSOLE_FOLDER_PREFIX${consoleId.lowercase()}", null)
                ?.takeIf { it.isNotBlank() }
        if (direct != null) return direct
        for (alias in canonicalConsoleKeys(consoleId)) {
            val aliased =
                prefs.getString("$PREF_KEY_CONSOLE_FOLDER_PREFIX$alias", null)
                    ?.takeIf { it.isNotBlank() }
            if (aliased != null) return aliased
        }
        return getGlobalRomFolderUri(context)
    }

    fun setConsoleFolderUri(
        context: Context,
        consoleId: String,
        uri: String,
    ) {
        val prefs = SharedPreferencesHelper.getSharedPreferences(context)
        prefs.edit()
            .putString("$PREF_KEY_CONSOLE_FOLDER_PREFIX${consoleId.lowercase()}", uri)
            .apply()
    }

    fun clearConsoleFolderUri(
        context: Context,
        consoleId: String,
    ) {
        val prefs = SharedPreferencesHelper.getSharedPreferences(context)
        val editor = prefs.edit()
        editor.remove("$PREF_KEY_CONSOLE_FOLDER_PREFIX${consoleId.lowercase()}")
        for (alias in canonicalConsoleKeys(consoleId)) {
            editor.remove("$PREF_KEY_CONSOLE_FOLDER_PREFIX$alias")
        }
        editor.apply()
    }

    fun hasCustomConsoleFolderUri(
        context: Context,
        consoleId: String,
    ): Boolean {
        val prefs = SharedPreferencesHelper.getSharedPreferences(context)
        if (!prefs.getString("$PREF_KEY_CONSOLE_FOLDER_PREFIX${consoleId.lowercase()}", null).isNullOrBlank()) {
            return true
        }
        return canonicalConsoleKeys(consoleId).any { alias ->
            !prefs.getString("$PREF_KEY_CONSOLE_FOLDER_PREFIX$alias", null).isNullOrBlank()
        }
    }

    /**
     * Returns a unified per-console folder plan combining:
     * 1. Custom user override (if explicitly set)
     * 2. Exact subfolder already identified by Lemuroid's scanner (default priority!)
     * 3. Suggested uppercase short-code subfolder following the user's library convention
     *    (automatically created inside the global root on first download).
     */
    fun getConsoleFolderPlan(
        context: Context,
        consoleIds: List<String> = DEFAULT_KNOWN_CONSOLES,
        discoveredFolders: Map<String, String>? = null,
    ): Map<String, Map<String, String>> {
        val rootPath = getReadableGlobalRomFolder(context).trimEnd('/')
        val discovered = discoveredFolders ?: getDiscoveredConsoleFolders(context)
        val result = LinkedHashMap<String, Map<String, String>>()
        for (cid in consoleIds) {
            val key = cid.lowercase()
            val discoveredRel = canonicalConsoleKeys(key).firstNotNullOfOrNull { discovered[it] }
            val suggested = mapConsoleToFolderName(key)
            val isCustom = hasCustomConsoleFolderUri(context, key)
            val (folder, fullPath, source) =
                when {
                    isCustom -> {
                        val customUri = getConsoleFolderUri(context, key).orEmpty()
                        val readable = readableTreePath(customUri)
                        Triple(readable.substringAfterLast('/'), readable, "custom")
                    }
                    !discoveredRel.isNullOrBlank() -> {
                        Triple(discoveredRel, "$rootPath/$discoveredRel", "detected")
                    }
                    else -> {
                        Triple(suggested, "$rootPath/$suggested", "suggested")
                    }
                }
            result[key] =
                mapOf(
                    "folder" to folder,
                    "fullPath" to fullPath,
                    "source" to source,
                    "suggested" to suggested,
                )
        }
        return result
    }

    private fun readableTreePath(raw: String): String {
        val uri = Uri.parse(raw)
        val last = Uri.decode(uri.lastPathSegment ?: raw)
        val colonIdx = last.lastIndexOf(':')
        return if (colonIdx >= 0 && colonIdx + 1 < last.length) {
            last.substring(colonIdx + 1)
        } else {
            last
        }
    }

    private val DEFAULT_KNOWN_CONSOLES =
        listOf(
            "mame",
            "nes",
            "snes",
            "n64",
            "gb",
            "gbc",
            "gba",
            "nds",
            "megadrive",
            "md",
            "genesis",
            "mastersystem",
            "sms",
            "gg",
            "segacd",
            "psx",
            "psp",
            "pce",
            "atari2600",
            "atari7800",
            "lynx",
            "dos",
            "fbneo",
            "mame2003plus",
            "ngp",
            "ngc",
            "ws",
            "wsc",
            "3ds",
        )

    /**
     * Extracts the exact real subfolder path discovered by Lemuroid's own scanner for each console,
     * based on indexed [Game.fileUri] entries (works with SAF, TVFolderPicker, and legacy file:// URIs).
     */
    fun getDiscoveredConsoleFolders(context: Context): Map<String, String> {
        val globalUriStr = getGlobalRomFolderUri(context)
        val rootDocId =
            globalUriStr?.let { raw ->
                runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(raw)) }.getOrNull()
                    ?.let { Uri.decode(it) }
                    ?.trimEnd('/')
            }
        val rootReadable =
            if (!globalUriStr.isNullOrBlank()) {
                readableTreePath(globalUriStr).trimEnd('/')
            } else {
                null
            }

        val countsByConsole = HashMap<String, MutableMap<String, Int>>()
        refreshIndexedGamesIfNeeded()
        for (game in indexedCache.snapshot()) {
            val relDir = extractConsoleFolderFromGameUri(game.fileUri, rootDocId, rootReadable)
            if (relDir.isNullOrBlank()) continue

            val keys = canonicalConsoleKeys(game.systemId)
            for (k in keys) {
                val map = countsByConsole.getOrPut(k) { HashMap() }
                map[relDir] = (map[relDir] ?: 0) + 1
            }
        }

        val resolved = HashMap<String, String>()
        for ((consoleKey, dirCounts) in countsByConsole) {
            val mostCommon = dirCounts.maxByOrNull { it.value }?.key
            if (!mostCommon.isNullOrBlank()) {
                resolved[consoleKey] = mostCommon
            }
        }
        return resolved
    }

    private fun extractConsoleFolderFromGameUri(
        fileUriStr: String,
        rootDocId: String?,
        rootReadable: String?,
    ): String? {
        val uri = runCatching { Uri.parse(fileUriStr) }.getOrNull() ?: return null
        val decodedDocId =
            runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
                ?.let { Uri.decode(it) }
                ?: Uri.decode(uri.path ?: fileUriStr)

        // 1. Exact top-level console subfolder directly under global SAF tree root
        //    e.g. /storage/620F-B493/PSX/Fear Effect/Disc1.chd -> "PSX"
        if (!rootDocId.isNullOrBlank() && decodedDocId.startsWith(rootDocId, ignoreCase = true)) {
            val rel = decodedDocId.substring(rootDocId.length).trimStart('/', ':')
            val firstSlash = rel.indexOf('/')
            if (firstSlash > 0) {
                return rel.substring(0, firstSlash).trim('/')
            }
        }
        if (!rootReadable.isNullOrBlank()) {
            val idx = decodedDocId.indexOf(rootReadable, ignoreCase = true)
            if (idx >= 0) {
                val rel = decodedDocId.substring(idx + rootReadable.length).trimStart('/', ':')
                val firstSlash = rel.indexOf('/')
                if (firstSlash > 0) {
                    return rel.substring(0, firstSlash).trim('/')
                }
            }
        }

        // 2. Reliable fallback: take the immediate parent directory name of the indexed ROM file
        val cleanPath = decodedDocId.substringAfterLast(':').trimEnd('/')
        val segments = cleanPath.split('/').filter { it.isNotBlank() }
        if (segments.size >= 2) {
            return segments[segments.size - 2]
        }
        return null
    }

    private fun canonicalConsoleKeys(systemId: String): List<String> =
        when (systemId.lowercase()) {
            "fbneo", "mame2003plus", "arcade", "mame" -> listOf("mame", "fbneo", "mame2003plus", "arcade")
            "md", "genesis", "megadrive" -> listOf("megadrive", "md", "genesis")
            "sms", "mastersystem" -> listOf("mastersystem", "sms")
            "scd", "segacd", "megacd" -> listOf("segacd", "scd", "megacd")
            "nds", "ds" -> listOf("nds", "ds")
            else -> listOf(systemId.lowercase())
        }

    /**
     * Resolves (or creates) the console subfolder inside the shared global SAF root folder.
     * Prioritizes the exact real console folder already identified by Lemuroid's scanner so
     * Locadora & Multiplayer save straight into the user's original console folders!
     */
    fun resolveWritableConsoleDir(
        context: Context,
        consoleId: String,
    ): DocumentFile? {
        val specificUri = getConsoleFolderUri(context, consoleId) ?: return null
        val root = DocumentFile.fromTreeUri(context, Uri.parse(specificUri))
        if (root == null || !root.isDirectory || !root.canWrite()) {
            throw IOException("A pasta de jogos não está acessível para escrita. Reconecte a pasta em Configurações → Pastas Globais.")
        }

        val globalUri = getGlobalRomFolderUri(context)
        if (specificUri != globalUri) {
            return root
        }

        // 1. Prefer the exact existing subfolder discovered by Lemuroid's own library scanner
        val discovered = getDiscoveredConsoleFolders(context)
        val discoveredPath =
            canonicalConsoleKeys(consoleId).firstNotNullOfOrNull { discovered[it] }
        if (!discoveredPath.isNullOrBlank()) {
            var cursor: DocumentFile = root
            var allFound = true
            for (segment in discoveredPath.split('/').filter { it.isNotBlank() }) {
                val child =
                    cursor.findFile(segment)
                        ?: cursor.listFiles().firstOrNull {
                            it.isDirectory && it.name.equals(segment, ignoreCase = true)
                        }
                if (child != null && child.isDirectory) {
                    cursor = child
                } else {
                    allFound = false
                    break
                }
            }
            if (allFound) {
                if (!cursor.canWrite()) {
                    throw IOException("A subpasta $discoveredPath não permite escrita. Reconecte a pasta em Configurações → Pastas Globais.")
                }
                return cursor
            }
        }

        // 2. Fallback: find or create default folder name inside global SAF root
        val folderName = mapConsoleToFolderName(consoleId)
        return requireWritableConsoleSubdirectory(root, folderName)
    }

    fun mapConsoleToFolderName(consoleId: String): String =
        when (consoleId.lowercase()) {
            "fbneo" -> "FBNEO"
            "mame", "mame2003plus", "arcade", "cps1", "cps2", "neogeo" -> "ARCADE"
            "nes", "fc" -> "NES"
            "snes", "sfc" -> "SNES"
            "n64" -> "N64"
            "gb" -> "GB"
            "gbc" -> "GBC"
            "gba" -> "GBA"
            "nds", "ds" -> "DS"
            "psx", "ps1" -> "PSX"
            "psp" -> "PSP"
            "md", "genesis", "megadrive" -> "MEGA"
            "sms", "mastersystem" -> "MASTER"
            "gg", "gamegear" -> "GG"
            "scd", "segacd", "megacd" -> "SEGACD"
            "pce", "pcengine" -> "PCE"
            "atari2600" -> "ATARI2600"
            "atari7800" -> "ATARI7800"
            "lynx" -> "LYNX"
            "dos", "msdos" -> "DOS"
            "ngp" -> "NGP"
            "ngc" -> "NGC"
            "ws" -> "WS"
            "wsc" -> "WSC"
            "3ds" -> "3DS"
            else -> consoleId.uppercase()
        }

    fun getSelectedMultiplayerServer(context: Context): MultiplayerServerPreset {
        val prefs = SharedPreferencesHelper.getSharedPreferences(context)
        return MultiplayerServerPreset.fromId(prefs.getString(PREF_KEY_MP_SERVER, null))
    }

    fun setSelectedMultiplayerServer(
        context: Context,
        preset: MultiplayerServerPreset,
    ) {
        val prefs = SharedPreferencesHelper.getSharedPreferences(context)
        prefs.edit().putString(PREF_KEY_MP_SERVER, preset.id).commit()
    }

    fun resetMultiplayerDefaults(context: Context) {
        val prefs = SharedPreferencesHelper.getSharedPreferences(context)
        prefs.edit().putString(PREF_KEY_MP_SERVER, MultiplayerServerPreset.DEFAULT.id).commit()
    }

    fun visualsFor(theme: FrontendTheme): HubThemeVisuals =
        when (theme) {
            FrontendTheme.DEFAULT ->
                HubThemeVisuals(
                    theme = theme,
                    displayName = "Essencial",
                    subtitle = "Minimalista e direto ao ponto",
                    accent = Color(0xFF38BDF8),
                    secondaryAccent = Color(0xFF818CF8),
                    cardSurface = Color(0xCC111827),
                    cardBorder = Color(0x6638BDF8),
                    scrimTop = Color(0xB8090D16),
                    scrimBottom = Color(0xE8060910),
                    webThemeKey = "nextgen",
                    webBgHex = "#0B1120",
                    webSurfaceHex = "#111827",
                    webCardHex = "#1E293B",
                    webAccentHex = "#38BDF8",
                    webAccent2Hex = "#818CF8",
                    surfaceBg = Color(0xFF0B1120),
                    cornerRadiusDp = 18,
                    hubLayout = HubLayoutVariant.ESSENTIAL,
                    webLayoutKey = "essential",
                )
            FrontendTheme.LOCADORA ->
                HubThemeVisuals(
                    theme = theme,
                    displayName = "Locadora",
                    subtitle = "Clima de videolocadora anos 90",
                    accent = Color(0xFFFFC107),
                    secondaryAccent = Color(0xFF29B6F6),
                    cardSurface = Color(0xCC1F140E),
                    cardBorder = Color(0x88FFC107),
                    scrimTop = Color(0xA6140B07),
                    scrimBottom = Color(0xEB100805),
                    webThemeKey = "retro80s",
                    webBgHex = "#16100C",
                    webSurfaceHex = "#1F1712",
                    webCardHex = "#2F231B",
                    webAccentHex = "#FFC107",
                    webAccent2Hex = "#29B6F6",
                    surfaceBg = Color(0xFF16100C),
                    cornerRadiusDp = 12,
                    hubLayout = HubLayoutVariant.SHELF_VERTICAL,
                    webLayoutKey = "locadora",
                )
            FrontendTheme.NETFLIX ->
                HubThemeVisuals(
                    theme = theme,
                    displayName = "CineArcade",
                    subtitle = "Vitrine cinematográfica widescreen",
                    accent = Color(0xFFE50914),
                    secondaryAccent = Color(0xFFF59E0B),
                    cardSurface = Color(0xCC161114),
                    cardBorder = Color(0x88E50914),
                    scrimTop = Color(0xB00B080A),
                    scrimBottom = Color(0xEC080608),
                    webThemeKey = "cinema",
                    webBgHex = "#0D0B0E",
                    webSurfaceHex = "#161217",
                    webCardHex = "#221C24",
                    webAccentHex = "#E50914",
                    webAccent2Hex = "#F59E0B",
                    accentContrast = Color(0xFFFFFFFF),
                    surfaceBg = Color(0xFF0D0B0E),
                    cornerRadiusDp = 14,
                    hubLayout = HubLayoutVariant.CINEMA_HERO,
                    webLayoutKey = "cinema",
                    webAccentContrastHex = "#FFFFFF",
                )
            FrontendTheme.CONSOLE ->
                HubThemeVisuals(
                    theme = theme,
                    displayName = "Sala de Consoles",
                    subtitle = "Quarto gamer 3D dos anos 80/90",
                    accent = Color(0xFF38E8FF),
                    secondaryAccent = Color(0xFFFFB74D),
                    cardSurface = Color(0xCC151B26),
                    cardBorder = Color(0x8038E8FF),
                    scrimTop = Color(0xA80C1018),
                    scrimBottom = Color(0xEA080B12),
                    webThemeKey = "nextgen",
                    webBgHex = "#0E131D",
                    webSurfaceHex = "#161E2E",
                    webCardHex = "#1F2A3F",
                    webAccentHex = "#38E8FF",
                    webAccent2Hex = "#FFB74D",
                    surfaceBg = Color(0xFF0E131D),
                    cornerRadiusDp = 22,
                    hubLayout = HubLayoutVariant.CONSOLE_DOCK,
                    webLayoutKey = "console",
                )
            FrontendTheme.TV ->
                HubThemeVisuals(
                    theme = theme,
                    displayName = "TV de Tubo",
                    subtitle = "Tubo CRT com madeira e fósforo",
                    accent = Color(0xFFFFB74D),
                    secondaryAccent = Color(0xFF4CFF6A),
                    cardSurface = Color(0xCC1C120C),
                    cardBorder = Color(0x80FFB74D),
                    scrimTop = Color(0xAA120A06),
                    scrimBottom = Color(0xEC0D0704),
                    webThemeKey = "retro80s",
                    webBgHex = "#140C08",
                    webSurfaceHex = "#21140D",
                    webCardHex = "#2E1B11",
                    webAccentHex = "#FFB74D",
                    webAccent2Hex = "#4CFF6A",
                    surfaceBg = Color(0xFF140C08),
                    cornerRadiusDp = 10,
                    hubLayout = HubLayoutVariant.CRT_CHANNEL,
                    webLayoutKey = "crt",
                )
            FrontendTheme.RETRO_80_90 ->
                HubThemeVisuals(
                    theme = theme,
                    displayName = "Retrô 80/90",
                    subtitle = "Synthwave neon e grade laser",
                    accent = Color(0xFFFF2A85),
                    secondaryAccent = Color(0xFF00F0FF),
                    cardSurface = Color(0xCC1B0C33),
                    cardBorder = Color(0x9900F0FF),
                    scrimTop = Color(0xA8110624),
                    scrimBottom = Color(0xEC0C041A),
                    webThemeKey = "retro80s",
                    webBgHex = "#120822",
                    webSurfaceHex = "#1B0C33",
                    webCardHex = "#241042",
                    webAccentHex = "#FF2A85",
                    webAccent2Hex = "#00F0FF",
                    accentContrast = Color(0xFFFFFFFF),
                    surfaceBg = Color(0xFF120822),
                    cornerRadiusDp = 8,
                    hubLayout = HubLayoutVariant.SYNTH_GRID,
                    webLayoutKey = "synthwave",
                    webAccentContrastHex = "#FFFFFF",
                )
            FrontendTheme.ROCKSTAR ->
                HubThemeVisuals(
                    theme = theme,
                    displayName = "Lado B",
                    subtitle = "Vinil hard rock 80/90",
                    accent = Color(0xFFF5B942),
                    secondaryAccent = Color(0xFFE05A47),
                    cardSurface = Color(0xCC181412),
                    cardBorder = Color(0x88F5B942),
                    scrimTop = Color(0xB0100D0B),
                    scrimBottom = Color(0xEE0B0908),
                    webThemeKey = "cinema",
                    webBgHex = "#12100E",
                    webSurfaceHex = "#1C1815",
                    webCardHex = "#28221D",
                    webAccentHex = "#F5B942",
                    webAccent2Hex = "#E05A47",
                    surfaceBg = Color(0xFF12100E),
                    cornerRadiusDp = 12,
                    hubLayout = HubLayoutVariant.VINYL_STAGE,
                    webLayoutKey = "rockstar",
                )
            FrontendTheme.THRASH_METAL ->
                HubThemeVisuals(
                    theme = theme,
                    displayName = "Thrash Metal",
                    subtitle = "Aço escovado e brasas industriais",
                    accent = Color(0xFFFF4D2D),
                    secondaryAccent = Color(0xFFFFB020),
                    cardSurface = Color(0xCC171314),
                    cardBorder = Color(0x88FF4D2D),
                    scrimTop = Color(0xB40E0B0C),
                    scrimBottom = Color(0xEE090708),
                    webThemeKey = "cinema",
                    webBgHex = "#110E0F",
                    webSurfaceHex = "#1B1618",
                    webCardHex = "#272022",
                    webAccentHex = "#FF4D2D",
                    webAccent2Hex = "#FFB020",
                    accentContrast = Color(0xFFFFFFFF),
                    surfaceBg = Color(0xFF110E0F),
                    cornerRadiusDp = 4,
                    hubLayout = HubLayoutVariant.STEEL_RACK,
                    webLayoutKey = "thrash",
                    webAccentContrastHex = "#FFFFFF",
                )
            FrontendTheme.THREE_D ->
                HubThemeVisuals(
                    theme = theme,
                    displayName = "Vitrine 3D",
                    subtitle = "Galeria de hardware e mídias 3D",
                    accent = Color(0xFF60A5FA),
                    secondaryAccent = Color(0xFFFBBF24),
                    cardSurface = Color(0xCC101624),
                    cardBorder = Color(0x8060A5FA),
                    scrimTop = Color(0xA8090D18),
                    scrimBottom = Color(0xEC070A12),
                    webThemeKey = "nextgen",
                    webBgHex = "#0A0E1A",
                    webSurfaceHex = "#111827",
                    webCardHex = "#1C2538",
                    webAccentHex = "#60A5FA",
                    webAccent2Hex = "#FBBF24",
                    surfaceBg = Color(0xFF0A0E1A),
                    cornerRadiusDp = 24,
                    hubLayout = HubLayoutVariant.SHOWCASE_3D,
                    webLayoutKey = "showcase",
                )
            FrontendTheme.ZYPER_LIGHT ->
                HubThemeVisuals(
                    theme = theme,
                    displayName = "Zyper OS Claro",
                    subtitle = "OS portátil R36S claro com lime",
                    accent = Color(0xFF5B9908),
                    secondaryAccent = Color(0xFF0D9488),
                    cardSurface = Color(0xF2FFFFFF),
                    cardBorder = Color(0x555B9908),
                    scrimTop = Color(0x99F5F3EE),
                    scrimBottom = Color(0xD9EAE6DC),
                    webThemeKey = "zyper-light",
                    webBgHex = "#F5F3EE",
                    webSurfaceHex = "#FFFFFF",
                    webCardHex = "#FFFFFF",
                    webAccentHex = "#5B9908",
                    webAccent2Hex = "#0D9488",
                    isLight = true,
                    textPrimary = Color(0xFF18181B),
                    textSecondary = Color(0xFF44403C),
                    textMuted = Color(0xFF78716C),
                    accentContrast = Color(0xFFFFFFFF),
                    surfaceBg = Color(0xFFF5F3EE),
                    cornerRadiusDp = 20,
                    hubLayout = HubLayoutVariant.ZYPER_OS,
                    webLayoutKey = "zyper-light",
                    webTextPrimaryHex = "#18181B",
                    webTextSecondaryHex = "#44403C",
                    webTextMutedHex = "#78716C",
                    webBorderHex = "rgba(24, 24, 27, 0.14)",
                    webOverlayHex = "rgba(245, 243, 238, 0.92)",
                    webAccentContrastHex = "#FFFFFF",
                )
            FrontendTheme.ZYPER_DARK ->
                HubThemeVisuals(
                    theme = theme,
                    displayName = "Zyper OS Escuro",
                    subtitle = "OS portátil R36S escuro com lime",
                    accent = Color(0xFFA3E635),
                    secondaryAccent = Color(0xFF2DD4BF),
                    cardSurface = Color(0xEB13161E),
                    cardBorder = Color(0x70A3E635),
                    scrimTop = Color(0xAD090A0D),
                    scrimBottom = Color(0xF007080B),
                    webThemeKey = "zyper-dark",
                    webBgHex = "#090A0D",
                    webSurfaceHex = "#12151C",
                    webCardHex = "#181C26",
                    webAccentHex = "#A3E635",
                    webAccent2Hex = "#2DD4BF",
                    isLight = false,
                    textPrimary = Color(0xFFF8FAFC),
                    textSecondary = Color(0xFFCBD5E1),
                    textMuted = Color(0xFF94A3B8),
                    accentContrast = Color(0xFF0E1A00),
                    surfaceBg = Color(0xFF090A0D),
                    cornerRadiusDp = 20,
                    hubLayout = HubLayoutVariant.ZYPER_OS,
                    webLayoutKey = "zyper-dark",
                    webTextPrimaryHex = "#F8FAFC",
                    webTextSecondaryHex = "#CBD5E1",
                    webTextMutedHex = "#94A3B8",
                    webBorderHex = "rgba(255, 255, 255, 0.12)",
                    webOverlayHex = "rgba(9, 10, 13, 0.90)",
                    webAccentContrastHex = "#0E1A00",
                )
        }

    fun getCustomDirectHost(context: Context): String =
        SharedPreferencesHelper.getSharedPreferences(context)
            .getString("hub_mp_custom_direct_host", "")
            ?.trim()
            .orEmpty()

    fun setCustomDirectHost(
        context: Context,
        host: String,
    ) {
        SharedPreferencesHelper.getSharedPreferences(context)
            .edit()
            .putString("hub_mp_custom_direct_host", host.trim())
            .commit()
    }

    fun getCustomDirectPort(context: Context): Int =
        SharedPreferencesHelper.getSharedPreferences(context)
            .getInt("hub_mp_custom_direct_port", 55435)
            .coerceIn(1, 65535)

    fun setCustomDirectPort(
        context: Context,
        port: Int,
    ) {
        SharedPreferencesHelper.getSharedPreferences(context)
            .edit()
            .putInt("hub_mp_custom_direct_port", port.coerceIn(1, 65535))
            .commit()
    }

    fun getPlayerDisplayName(
        context: Context,
        isTvMode: Boolean,
    ): String {
        val saved =
            SharedPreferencesHelper.getSharedPreferences(context)
                .getString(PREF_KEY_MP_PLAYER_DISPLAY_NAME, null)
                ?.trim()
                .orEmpty()
        return saved.ifBlank { if (isTvMode) "Smart TV" else "Celular" }
    }

    fun setPlayerDisplayName(
        context: Context,
        name: String,
    ) {
        val cleaned = name.trim().take(24)
        SharedPreferencesHelper.getSharedPreferences(context)
            .edit()
            .putString(PREF_KEY_MP_PLAYER_DISPLAY_NAME, cleaned)
            .commit()
    }

    fun getOrCreatePpssppMacAddress(context: Context): String {
        val prefs = SharedPreferencesHelper.getSharedPreferences(context)
        val existing = prefs.getString(PREF_KEY_MP_PPSSPP_MAC_ADDRESS, null)?.trim().orEmpty()
        if (existing.isNotBlank() && MAC_ADDRESS_REGEX.matches(existing)) {
            return existing.lowercase(Locale.US)
        }
        val bytes = ByteArray(6)
        SecureRandom().nextBytes(bytes)
        bytes[0] = ((bytes[0].toInt() and 0xFE) or 0x02).toByte()
        val generated =
            String.format(
                Locale.US,
                "%02x:%02x:%02x:%02x:%02x:%02x",
                bytes[0].toInt() and 0xFF,
                bytes[1].toInt() and 0xFF,
                bytes[2].toInt() and 0xFF,
                bytes[3].toInt() and 0xFF,
                bytes[4].toInt() and 0xFF,
                bytes[5].toInt() and 0xFF,
            )
        prefs.edit()
            .putString(PREF_KEY_MP_PPSSPP_MAC_ADDRESS, generated)
            .commit()
        return generated
    }

    fun getShowMultiplayerHud(context: Context): Boolean =
        SharedPreferencesHelper.getSharedPreferences(context)
            .getBoolean(PREF_KEY_MP_SHOW_HUD, true)

    fun setShowMultiplayerHud(
        context: Context,
        show: Boolean,
    ) {
        SharedPreferencesHelper.getSharedPreferences(context)
            .edit()
            .putBoolean(PREF_KEY_MP_SHOW_HUD, show)
            .commit()
    }

    @Suppress("unused")
    fun hasStorageAccess(context: Context): Boolean {
        val uri = getGlobalRomFolderUri(context) ?: return false
        return runCatching {
            val doc = DocumentFile.fromTreeUri(context, Uri.parse(uri))
            doc != null && doc.exists()
        }.getOrDefault(false)
    }

    @Suppress("unused")
    fun safProviderClassName(): String = StorageAccessFrameworkProvider::class.java.simpleName
}

/** A stale or mixed library must not silently select a download destination. */
internal fun recoverReadableRomTree(
    fileUris: Sequence<String>,
    isReadableTree: (String) -> Boolean,
): String? {
    val trees = fileUris.mapNotNull { raw ->
        val documentIndex = raw.indexOf("/document/")
        if (raw.startsWith("content://") && raw.contains("/tree/") && documentIndex > 0) {
            raw.substring(0, documentIndex)
        } else {
            null
        }
    }.distinct().take(2).toList()
    return trees.singleOrNull()?.takeIf(isReadableTree)
}

/** Never turn a failed subfolder resolution into a successful write to the root. */
internal fun requireWritableConsoleSubdirectory(root: DocumentFile, folderName: String): DocumentFile {
    if (folderName.isBlank() || folderName == "." || folderName == ".." || '/' in folderName || '\\' in folderName) {
        throw IOException("Nome de subpasta de console inválido.")
    }
    val message = "Não foi possível acessar ou criar a subpasta $folderName. Verifique a pasta em Configurações → Pastas Globais."
    return try {
        val directory = root.findFile(folderName)
            ?: root.listFiles().firstOrNull { it.name.equals(folderName, ignoreCase = true) }
            ?: root.createDirectory(folderName)
        if (directory == null || !directory.isDirectory || !directory.canWrite()) {
            throw IOException(message)
        }
        directory
    } catch (error: SecurityException) {
        throw IOException(message, error)
    }
}
