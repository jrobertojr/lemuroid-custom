package com.swordfish.lemuroid.app.shared.game

import android.app.Activity
import com.swordfish.lemuroid.R
import com.swordfish.lemuroid.app.shared.hub.MultiplayerCoreResolver
import com.swordfish.lemuroid.app.shared.hub.MultiplayerSessionConfig
import com.swordfish.lemuroid.app.shared.main.GameLaunchTaskHandler
import com.swordfish.lemuroid.common.displayToast
import com.swordfish.lemuroid.lib.core.CoresSelection
import com.swordfish.lemuroid.lib.library.GameSystem
import com.swordfish.lemuroid.lib.library.isIsolatedArm32Experimental
import com.swordfish.lemuroid.lib.library.db.entity.Game
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

class GameLauncher(
    private val coresSelection: CoresSelection,
    private val gameLaunchTaskHandler: GameLaunchTaskHandler,
    private val coreUpdater: com.swordfish.lemuroid.lib.core.CoreUpdater,
) {
    private val launchInProgress = AtomicBoolean(false)

    @OptIn(DelicateCoroutinesApi::class)
    fun launchGameAsync(
        activity: Activity,
        game: Game,
        loadSave: Boolean,
        leanback: Boolean,
        multiplayerSessionToken: String? = null,
        onPreparationFailed: () -> Unit = {},
    ): Boolean {
        if (!launchInProgress.compareAndSet(false, true)) {
            return false
        }
        val stagedMp = consumePendingMultiplayerSession(game.id, multiplayerSessionToken)
        val appContext = activity.applicationContext

        GlobalScope.launch(kotlinx.coroutines.Dispatchers.Main) {
            try {
                // If the previous :game process just exited and is still flushing its atomic save
                // in GameService, wait briefly for the OS to release its file lock rather than
                // failing immediately on a rapid relaunch.
                val lockCleared =
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        awaitPreviousGameProcessExit(
                            isLockHeld = { GameProcessLock.isHeldByAnotherProcess(appContext) },
                        )
                    }
                if (!lockCleared) {
                    clearPendingMultiplayerSession(multiplayerSessionToken)
                    onPreparationFailed()
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        activity.displayToast(R.string.game_process_another_game_running)
                    }
                    return@launch
                }
                if (activity.isFinishing || activity.isDestroyed) return@launch
                val system = GameSystem.findById(game.systemId)
                val coreConfig =
                    if (stagedMp != null && !stagedMp.second.isHost) {
                        MultiplayerCoreResolver.resolveCoreForRoom(system, stagedMp.second.coreName)
                            ?: coresSelection.getCoreConfigForGame(game)
                    } else {
                        coresSelection.getCoreConfigForGame(game)
                    }
                val experimental = coreConfig.coreID.isIsolatedArm32Experimental()
                val unavailableReason = when {
                    experimental && stagedMp != null -> "${coreConfig.coreID.coreDisplayName} ainda não oferece multiplayer validado. Selecione manualmente um núcleo compatível."
                    !com.swordfish.lemuroid.lib.library.CoreCompatibility.supports(coreConfig) -> if (experimental) {
                        "Este núcleo está indisponível neste processo. ${coreConfig.coreID.coreDisplayName} requer um aplicativo ARM de 32 bits. Sua escolha foi preservada."
                    } else "Este núcleo está indisponível na arquitetura deste processo. Sua escolha foi preservada."
                    else -> null
                }
                if (unavailableReason != null) {
                    clearPendingMultiplayerSession(multiplayerSessionToken)
                    onPreparationFailed()
                    android.app.AlertDialog.Builder(activity).setTitle("Núcleo indisponível")
                        .setMessage(unavailableReason).setPositiveButton(android.R.string.ok, null).show()
                    return@launch
                }
                val launchMpConfig =
                    stagedMp?.second?.let { mpConfig ->
                        val supportsSync = MultiplayerCoreResolver.supportsNetplaySavestateSync(coreConfig)
                        mpConfig.copy(supportsSavestateSync = supportsSync)
                    }
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    coreUpdater.downloadCores(appContext, listOf(coreConfig.coreID))
                }
                if (activity.isFinishing || activity.isDestroyed) return@launch
                pendingLaunchProfile =
                    com.swordfish.lemuroid.lib.preferences.PerformanceProfileManager.getActiveProfile(activity, game)
                gameLaunchTaskHandler.handleGameStart(appContext)
                com.swordfish.lemuroid.app.shared.hub.AppEntrySessionTracker.suppressNextEntry()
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
            } finally {
                launchInProgress.set(false)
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
        private const val PREVIOUS_PROCESS_EXIT_TIMEOUT_MS = 3_000L
        private const val PREVIOUS_PROCESS_POLL_INTERVAL_MS = 25L
        private val pendingMpLock = Any()
        private var pendingMpEntry: PendingMultiplayerEntry? = null

        var pendingLaunchProfile: com.swordfish.lemuroid.lib.preferences.PerformanceProfile? = null

        internal suspend fun awaitPreviousGameProcessExit(
            isLockHeld: () -> Boolean,
            timeoutMs: Long = PREVIOUS_PROCESS_EXIT_TIMEOUT_MS,
            pollIntervalMs: Long = PREVIOUS_PROCESS_POLL_INTERVAL_MS,
        ): Boolean {
            if (!isLockHeld()) return true
            val deadlineNanos = System.nanoTime() + timeoutMs * 1_000_000L
            while (System.nanoTime() < deadlineNanos) {
                delay(pollIntervalMs)
                if (!isLockHeld()) return true
            }
            return !isLockHeld()
        }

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
