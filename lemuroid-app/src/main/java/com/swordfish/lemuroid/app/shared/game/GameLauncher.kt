package com.swordfish.lemuroid.app.shared.game

import android.app.Activity
import com.swordfish.lemuroid.R
import com.swordfish.lemuroid.app.shared.hub.MultiplayerCoreResolver
import com.swordfish.lemuroid.app.shared.hub.MultiplayerSessionConfig
import com.swordfish.lemuroid.app.shared.main.GameLaunchTaskHandler
import com.swordfish.lemuroid.common.displayToast
import com.swordfish.lemuroid.lib.core.CoresSelection
import com.swordfish.lemuroid.lib.library.GameSystem
import com.swordfish.lemuroid.lib.library.db.entity.Game
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch

class GameLauncher(
    private val coresSelection: CoresSelection,
    private val gameLaunchTaskHandler: GameLaunchTaskHandler,
    private val coreUpdater: com.swordfish.lemuroid.lib.core.CoreUpdater,
) {
    @OptIn(DelicateCoroutinesApi::class)
    fun launchGameAsync(
        activity: Activity,
        game: Game,
        loadSave: Boolean,
        leanback: Boolean,
        multiplayerSessionToken: String? = null,
        onPreparationFailed: () -> Unit = {},
    ): Boolean {
        val stagedMp = consumePendingMultiplayerSession(game.id, multiplayerSessionToken)
        if (GameProcessLock.isHeldByAnotherProcess(activity.applicationContext)) {
            clearPendingMultiplayerSession(multiplayerSessionToken)
            activity.displayToast(R.string.game_process_another_game_running)
            return false
        }

        GlobalScope.launch(kotlinx.coroutines.Dispatchers.Main) {
            try {
                val system = GameSystem.findById(game.systemId)
                val coreConfig =
                    if (stagedMp != null && !stagedMp.second.isHost) {
                        MultiplayerCoreResolver.resolveCoreForRoom(system, stagedMp.second.coreName)
                            ?: coresSelection.getCoreConfigForGame(game)
                    } else {
                        coresSelection.getCoreConfigForGame(game)
                    }
                val launchMpConfig =
                    stagedMp?.second?.let { mpConfig ->
                        val supportsSync = MultiplayerCoreResolver.supportsNetplaySavestateSync(coreConfig)
                        mpConfig.copy(supportsSavestateSync = supportsSync)
                    }
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    coreUpdater.downloadCores(activity.applicationContext, listOf(coreConfig.coreID))
                }
                if (activity.isFinishing || activity.isDestroyed) return@launch
                pendingLaunchProfile =
                    com.swordfish.lemuroid.lib.preferences.PerformanceProfileManager.getActiveProfile(activity, game)
                gameLaunchTaskHandler.handleGameStart(activity.applicationContext)
                BaseGameActivity.launchGame(
                    activity,
                    coreConfig,
                    game,
                    loadSave,
                    leanback,
                    launchMpConfig,
                    stagedMp?.first,
                )
            } catch (error: Exception) {
                clearPendingMultiplayerSession(multiplayerSessionToken)
                onPreparationFailed()
                if (activity.isFinishing || activity.isDestroyed) return@launch
                timber.log.Timber.e(error, "Could not prepare selected core")
                android.app.AlertDialog.Builder(activity).setTitle("Não foi possível preparar o núcleo")
                    .setMessage("Verifique a conexão e tente novamente, ou selecione outro núcleo.")
                    .setPositiveButton(android.R.string.ok, null).show()
            }
        }

        return true
    }

    private data class PendingMultiplayerEntry(
        val token: String,
        val gameId: Int,
        val config: MultiplayerSessionConfig,
        val createdAtMs: Long,
    )

    companion object {
        private const val PENDING_MP_TTL_MS = 15_000L
        private val pendingMpLock = Any()
        private var pendingMpEntry: PendingMultiplayerEntry? = null

        var pendingLaunchProfile: com.swordfish.lemuroid.lib.preferences.PerformanceProfile? = null

        fun stageMultiplayerSession(
            gameId: Int,
            config: MultiplayerSessionConfig,
        ): String {
            val token = java.util.UUID.randomUUID().toString()
            synchronized(pendingMpLock) {
                pendingMpEntry =
                    PendingMultiplayerEntry(
                        token = token,
                        gameId = gameId,
                        config = config,
                        createdAtMs = System.currentTimeMillis(),
                    )
            }
            return token
        }

        fun clearPendingMultiplayerSession(token: String? = null) {
            synchronized(pendingMpLock) {
                if (token == null || pendingMpEntry?.token == token) {
                    pendingMpEntry = null
                }
            }
        }

        private fun consumePendingMultiplayerSession(
            gameId: Int,
            expectedToken: String?,
        ): Pair<String, MultiplayerSessionConfig>? {
            synchronized(pendingMpLock) {
                val entry = pendingMpEntry ?: return null
                pendingMpEntry = null
                val ageMs = System.currentTimeMillis() - entry.createdAtMs
                if (ageMs < 0L || ageMs > PENDING_MP_TTL_MS) {
                    return null
                }
                if (entry.gameId != gameId) {
                    return null
                }
                if (expectedToken != null && entry.token != expectedToken) {
                    return null
                }
                return entry.token to entry.config
            }
        }
    }

}
