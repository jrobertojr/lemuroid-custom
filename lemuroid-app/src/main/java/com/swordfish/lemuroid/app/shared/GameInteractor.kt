package com.swordfish.lemuroid.app.shared

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import com.swordfish.lemuroid.R
import com.swordfish.lemuroid.app.mobile.feature.shortcuts.ShortcutsGenerator
import com.swordfish.lemuroid.app.shared.game.GameLauncher
import com.swordfish.lemuroid.app.shared.main.BusyActivity
import com.swordfish.lemuroid.common.displayToast
import com.swordfish.lemuroid.lib.library.covers.CustomCoverManager
import com.swordfish.lemuroid.lib.library.db.RetrogradeDatabase
import com.swordfish.lemuroid.lib.library.db.entity.Game
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class GameInteractor(
    private val activity: BusyActivity,
    private val retrogradeDb: RetrogradeDatabase,
    private val useLeanback: Boolean,
    private val shortcutsGenerator: ShortcutsGenerator,
    private val gameLauncher: GameLauncher,
    private val customCoverManager: CustomCoverManager,
) {
    companion object {
        private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    fun onGamePreferences(game: Game) {
        if (ensureNotBusy()) com.swordfish.lemuroid.app.shared.gamepreferences.GamePreferencesActivity.open(activity.activity(), game)
    }

    fun onGamePlay(
        game: Game,
        multiplayerSessionToken: String? = null,
    ) {
        if (!ensureNotBusy()) {
            GameLauncher.clearPendingMultiplayerSession(multiplayerSessionToken)
            return
        }
        if (!ensureNotificationsPermissionAvailable()) {
            GameLauncher.clearPendingMultiplayerSession(multiplayerSessionToken)
            return
        }
        gameLauncher.launchGameAsync(
            activity.activity(),
            game,
            true,
            useLeanback,
            multiplayerSessionToken = multiplayerSessionToken,
        )
    }

    fun onGameRestart(game: Game) {
        if (!ensureNotBusy()) {
            return
        }
        if (!ensureNotificationsPermissionAvailable()) {
            return
        }
        gameLauncher.launchGameAsync(activity.activity(), game, false, useLeanback)
    }

    fun onFavoriteToggle(
        game: Game,
        isFavorite: Boolean,
    ) {
        val db = retrogradeDb
        ioScope.launch {
            db.gameDao().update(game.copy(isFavorite = isFavorite))
        }
    }

    fun onCreateShortcut(game: Game) {
        val shortcuts = shortcutsGenerator
        ioScope.launch {
            shortcuts.pinShortcutForGame(game)
        }
    }

    fun supportShortcuts(): Boolean {
        return shortcutsGenerator.supportShortcuts()
    }

    fun onSetCustomName(game: Game, customName: String) {
        val db = retrogradeDb
        ioScope.launch {
            db.gameDao().update(game.copy(customName = customName))
        }
    }

    fun onClearCustomName(game: Game) {
        val db = retrogradeDb
        ioScope.launch {
            db.gameDao().update(game.copy(customName = null))
        }
    }

    /**
     * Copies the image at [sourceUri] into app-private storage, then stores
     * the local file URI in the database.  This ensures the cover survives
     * app restarts regardless of where the user picked the file from.
     */
    fun onSetCustomCoverUri(game: Game, sourceUri: String) {
        val db = retrogradeDb
        val covers = customCoverManager
        ioScope.launch {
            val localUri = covers.importCover(game.id, Uri.parse(sourceUri))
            db.gameDao().update(game.copy(customCoverUri = localUri))
        }
    }

    /**
     * Removes the custom cover: deletes the file from private storage and
     * clears the database field.
     */
    fun onClearCustomCoverUri(game: Game) {
        val db = retrogradeDb
        val covers = customCoverManager
        ioScope.launch {
            covers.deleteCover(game.id)
            db.gameDao().update(game.copy(customCoverUri = null))
        }
    }

    private fun ensureNotificationsPermissionAvailable(): Boolean {
        if (useLeanback || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return true
        }

        val permissionResult =
            ContextCompat.checkSelfPermission(
                activity.activity(),
                Manifest.permission.POST_NOTIFICATIONS,
            )

        if (permissionResult == PackageManager.PERMISSION_GRANTED) {
            return true
        }

        activity.activity().displayToast(R.string.game_interactor_notification_permission_required)
        return false
    }

    private fun ensureNotBusy(): Boolean {
        if (activity.isBusy()) {
            activity.activity().displayToast(R.string.game_interactory_busy)
            return false
        }
        return true
    }
}
