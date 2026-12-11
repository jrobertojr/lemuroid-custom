package com.swordfish.lemuroid.app.shared.game.viewmodel

import android.content.Context
import com.swordfish.lemuroid.app.mobile.feature.settings.SettingsManager
import com.swordfish.lemuroid.common.graphics.GraphicsUtils
import com.swordfish.lemuroid.common.graphics.takeScreenshot
import com.swordfish.lemuroid.lib.library.db.entity.Game
import com.swordfish.lemuroid.lib.library.GameSystem
import com.swordfish.lemuroid.lib.library.SystemCoreConfig
import com.swordfish.lemuroid.lib.saves.IncompatibleStateException
import com.swordfish.lemuroid.lib.saves.SavesManager
import com.swordfish.lemuroid.lib.saves.SaveState
import com.swordfish.lemuroid.lib.saves.StatesManager
import com.swordfish.lemuroid.lib.saves.StatesPreviewManager
import com.swordfish.lemuroid.R
import com.swordfish.libretrodroid.GLRetroView
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

class GameViewModelSaves(
    private val appContext: Context,
    private val system: GameSystem,
    private val game: Game,
    private val systemCoreConfig: SystemCoreConfig,
    private val retroGameView: GameViewModelRetroGameView,
    private val settingsManager: SettingsManager,
    private val savesManager: SavesManager,
    private val statesManager: StatesManager,
    private val statesPreviewManager: StatesPreviewManager,
    private val sideEffects: GameViewModelSideEffects,
) {
    private var currentQuickSave: SaveState? = null

    data class SaveSnapshot(
        val sram: ByteArray,
        val autoSave: SaveState?,
        val autoSaveFailure: Exception? = null,
    )

    suspend fun saveSlot(index: Int) {
        val state = getCurrentSaveState()
        if (state == null) {
            sideEffects.showToast(appContext.getString(R.string.game_toast_save_state_failed))
            return
        }
        statesManager.setSlotSave(game, state, systemCoreConfig.coreID, index)
        try {
            takeScreenshotPreview(index)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "State was saved, but its preview could not be captured")
        }
    }

    suspend fun loadSlot(index: Int) {
        try {
            statesManager.getSlotSave(game, systemCoreConfig.coreID, index)?.let {
                val loaded =
                    withContext(Dispatchers.IO) {
                        loadSaveState(it)
                    }

                if (!loaded) {
                    sideEffects.showToast(appContext.getString(R.string.game_toast_load_state_failed))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val errorMessageId =
                when (e) {
                    is IncompatibleStateException -> R.string.error_message_incompatible_state
                    else -> R.string.game_toast_load_state_failed
                }
            sideEffects.showToast(appContext.getString(errorMessageId))
        }
    }

    suspend fun captureSaveSnapshot(): SaveSnapshot? {
        val retroView = retroGameView.retroGameView ?: return null
        val autoSaveEnabled = isAutoSaveEnabled()
        if (Thread.currentThread().name.startsWith("GLThread")) {
            return captureSaveSnapshotInline(retroView, autoSaveEnabled, useEmulationThread = false)
        }
        // Batch SRAM, disk index, and state serialization in a single GLThread event so we
        // avoid blocking the Main thread and avoid extra emulated frames between reads.
        return retroGameView.submitCoreTask {
            captureSaveSnapshotInline(retroView, autoSaveEnabled, useEmulationThread = false)
        }?.await()
    }

    /** Enqueue synchronously from ON_STOP; IO receives only the eventual immutable bytes. */
    fun enqueueBackgroundSnapshot(): Deferred<SaveSnapshot>? {
        val view = retroGameView.retroGameView ?: return null
        return retroGameView.submitCoreTask {
            captureSaveSnapshotInline(view, retroGameView.sessionAutoSaveEnabled, useEmulationThread = false)
        }
    }

    private fun captureSaveSnapshotInline(
        retroView: GLRetroView,
        autoSaveEnabled: Boolean,
        useEmulationThread: Boolean,
    ): SaveSnapshot {
        val sramState = retroView.serializeSRAM(useEmulationThread)
        var autoSaveFailure: Exception? = null
        val autoSaveState =
            try {
                if (autoSaveEnabled) getCurrentSaveState(useEmulationThread) else null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A declined save state must not discard the independently captured native save.
                autoSaveFailure = e
                null
            }
        return SaveSnapshot(sramState, autoSaveState, autoSaveFailure)
    }

    suspend fun writeSaveSnapshot(snapshot: SaveSnapshot?) {
        if (snapshot == null) return
        Timber.i(
            "GameViewModelSaves.write game=%s core=%s writingSram=%s writingAutoSave=%s",
            game.id,
            systemCoreConfig.coreID,
            true,
            snapshot.autoSave != null,
        )
        savesManager.setSaveRAM(game, snapshot.sram, systemCoreConfig.coreID)
        snapshot.autoSave?.let { statesManager.setAutoSave(game, systemCoreConfig.coreID, it) }
        snapshot.autoSaveFailure?.let { throw it }
    }

    // On some cores unserialize fails with no reason. So we need to try multiple times.
    suspend fun restoreAutoSaveAsync(saveState: SaveState) {
        // PPSSPP and Mupen64 initialize some state while rendering the first frame, so we have to wait before restoring
        // the autosave. Do not change thread here. Stick to the GL one to avoid issues with PPSSPP.
        if (!isAutoSaveEnabled()) return

        try {
            retroGameView.waitGLEvent<GLRetroView.GLRetroEvents.FrameRendered>()
            restoreQuickSave(saveState)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Error while loading auto-save")
        }
    }

    private fun getCurrentSaveState(useEmulationThread: Boolean = true): SaveState? {
        val retroGameView = retroGameView.retroGameView ?: return null
        val currentDisk =
            if (system.hasMultiDiskSupport) {
                retroGameView.getCurrentDisk(useEmulationThread)
            } else {
                0
            }
        if (!systemCoreConfig.statesSupported) return null
        val state = retroGameView.serializeState(useEmulationThread)
        // A core can decline serialization. Never replace a valid save with no state.
        check(state.isNotEmpty()) { "Core returned an empty save state" }
        return SaveState(
            state,
            SaveState.Metadata(currentDisk, systemCoreConfig.statesVersion),
        )
    }

    private suspend fun isAutoSaveEnabled(): Boolean {
        return systemCoreConfig.statesSupported && settingsManager.autoSave()
    }

    private suspend fun takeScreenshotPreview(index: Int) {
        val sizeInDp = StatesPreviewManager.PREVIEW_SIZE_DP
        val previewSize = GraphicsUtils.convertDpToPixel(sizeInDp, appContext).roundToInt()
        val preview = retroGameView.retroGameView?.takeScreenshot(previewSize, 3)
        if (preview != null) {
            statesPreviewManager.setPreviewForSlot(game, preview, systemCoreConfig.coreID, index)
        }
    }

    // Now that we wait for the first rendered frame this is probably no longer needed, but we'll keep it just to be sure
    private suspend fun restoreQuickSave(saveState: SaveState) {
        repeat(10) { attempt ->
            if (loadSaveState(saveState)) return
            if (attempt < 9) delay(200)
        }
        Timber.w("Core rejected auto-save after repeated restore attempts")
        sideEffects.showToast(appContext.getString(R.string.game_toast_load_state_failed))
    }

    private fun loadSaveState(saveState: SaveState): Boolean {
        val retroGameView = retroGameView.retroGameView ?: return false

        if (systemCoreConfig.statesVersion != saveState.metadata.version) {
            throw IncompatibleStateException()
        }

        if (system.hasMultiDiskSupport &&
            retroGameView.getAvailableDisks() > 1 &&
            retroGameView.getCurrentDisk() != saveState.metadata.diskIndex
        ) {
            retroGameView.changeDisk(saveState.metadata.diskIndex)
        }

        return retroGameView.unserializeState(saveState.state)
    }

    fun saveQuickSave() {
        try {
            val save = getCurrentSaveState()
            if (save != null) {
                currentQuickSave = save
                sideEffects.showToast(appContext.getString(R.string.game_toast_quick_save_saved))
            } else {
                sideEffects.showToast(appContext.getString(R.string.game_toast_save_state_failed))
            }
        } catch (e: Exception) {
            Timber.e(e, "Could not quick save")
            sideEffects.showToast(appContext.getString(R.string.game_toast_save_state_failed))
        }
    }

    fun loadQuickSave() {
        try {
            val loaded = loadSaveState(currentQuickSave ?: return)
            val message = if (loaded) R.string.game_toast_quick_save_loaded else R.string.game_toast_load_state_failed
            sideEffects.showToast(appContext.getString(message))
        } catch (e: Exception) {
            Timber.e(e, "Could not quick load")
            sideEffects.showToast(appContext.getString(R.string.game_toast_load_state_failed))
        }
    }
}
