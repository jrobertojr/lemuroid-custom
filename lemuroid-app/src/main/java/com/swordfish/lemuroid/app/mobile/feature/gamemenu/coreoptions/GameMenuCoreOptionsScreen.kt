package com.swordfish.lemuroid.app.mobile.feature.gamemenu.coreoptions

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import com.swordfish.lemuroid.app.utils.android.settings.LemuroidSettingsMenuLink
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.swordfish.lemuroid.R
import com.swordfish.lemuroid.app.mobile.feature.gamemenu.GameMenuActivity
import com.swordfish.lemuroid.app.shared.coreoptions.CoreOptionsPreferenceHelper
import com.swordfish.lemuroid.app.shared.coreoptions.LemuroidCoreOption
import com.swordfish.lemuroid.app.shared.settings.ControllerConfigsManager
import com.swordfish.lemuroid.app.utils.android.settings.LemuroidSettingsGroup
import com.swordfish.lemuroid.app.utils.android.settings.LemuroidSettingsList
import com.swordfish.lemuroid.app.utils.android.settings.indexPreferenceState
import com.swordfish.lemuroid.lib.preferences.SharedPreferencesHelper

@Composable
fun GameMenuCoreOptionsScreen(
    viewModel: GameMenuCoreOptionsViewModel,
    gameMenuRequest: GameMenuActivity.GameMenuRequest,
) {
    val context = LocalContext.current

    val connectedGamePads by viewModel.connectedGamePads.collectAsState(0)

    val allOptions =
        remember(gameMenuRequest) {
            gameMenuRequest.coreOptions + gameMenuRequest.advancedCoreOptions
        }

    var resetGeneration by remember { mutableIntStateOf(0) }
    var confirmReset by remember { mutableStateOf(false) }
    var advanced by remember { mutableStateOf(false) }
    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false },
        title = { Text(stringResource(R.string.core_options_reset)) },
        text = { Text(stringResource(R.string.core_options_reset_message)) },
        confirmButton = { TextButton(onClick = {
            if (CoreOptionsPreferenceHelper.resetOptions(context, gameMenuRequest.game.systemId, allOptions)) {
                resetGeneration++
                confirmReset = false
            } else android.widget.Toast.makeText(context, R.string.core_options_save_failed, android.widget.Toast.LENGTH_LONG).show()
        }) { Text(stringResource(R.string.core_options_reset)) } },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(stringResource(android.R.string.cancel)) } },
    )
    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
        Text(stringResource(R.string.core_options_scope))
        Text(stringResource(if (allOptions.isEmpty()) R.string.core_options_empty else R.string.core_options_restart_notice))
        LemuroidSettingsMenuLink(enabled = allOptions.isNotEmpty(), title = { Text(stringResource(R.string.core_options_reset)) }, onClick = { confirmReset = true })
        key(resetGeneration) {
            val visibleOptions = if (advanced) allOptions else gameMenuRequest.coreOptions
            CoreOptions(gameMenuRequest.game.systemId,
                if (resetGeneration > 0) visibleOptions.map { it.resetSnapshot() } else visibleOptions, context)
        }
        if (gameMenuRequest.advancedCoreOptions.isNotEmpty()) LemuroidSettingsMenuLink(
            title = { Text(stringResource(R.string.core_options_advanced)) }, onClick = { advanced = !advanced },
        )
        ControllersOptions(gameMenuRequest, maxOf(1, connectedGamePads), context)
    }
}

@Composable
private fun CoreOptions(
    systemID: String,
    coreOptions: List<LemuroidCoreOption>,
    context: Context,
) {
    if (coreOptions.isEmpty()) {
        return
    }

    for (coreOption in coreOptions) {
        val state = remember(coreOption) { com.swordfish.lemuroid.app.shared.coreoptions.CoreOptionSettingState(context, systemID, coreOption) }
        LemuroidSettingsList(
            title = { Text(text = coreOption.getDisplayName(context)) },
            items = coreOption.getEntries(context),
            state = state,
        )
    }
}

@Composable
private fun ControllersOptions(
    gameMenuRequest: GameMenuActivity.GameMenuRequest,
    connectedGamePads: Int,
    context: Context,
) {
    val controllers = gameMenuRequest.coreConfig.controllerConfigs

    val visibleControllers =
        (0 until connectedGamePads)
            .map { it to controllers[it] }
            .filter { (_, controllers) -> controllers != null && controllers.size >= 2 }

    if (visibleControllers.isEmpty()) {
        return
    }

    val preferences = remember(context) { SharedPreferencesHelper.getSharedPreferences(context) }

    LemuroidSettingsGroup(
        title = { Text(text = stringResource(R.string.core_settings_category_controllers)) },
    ) {
        visibleControllers.forEach { (port, controllerConfigs) ->
            val configs = controllerConfigs!!
            val defaultName =
                ControllerConfigsManager.getDefaultControllerName(
                    preferences = preferences,
                    systemId = gameMenuRequest.game.systemId,
                    coreID = gameMenuRequest.coreConfig.coreID,
                    port = port,
                    controllers = configs,
                    game = gameMenuRequest.game,
                )
            LemuroidSettingsList(
                title = { Text(text = context.getString(R.string.core_settings_controller, (port + 1).toString())) },
                items = configs.map { stringResource(id = it.displayName) },
                state =
                    indexPreferenceState(
                        ControllerConfigsManager.getSharedPreferencesId(
                            gameMenuRequest.game.systemId,
                            gameMenuRequest.coreConfig.coreID,
                            port,
                            gameMenuRequest.game,
                        ),
                        defaultName,
                        configs.map { it.name },
                    ),
            )
        }
    }
}
