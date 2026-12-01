package com.swordfish.lemuroid.app.mobile.feature.gamemenu

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.alorma.compose.settings.storage.memory.rememberMemoryBooleanSettingState
import com.alorma.compose.settings.storage.memory.rememberMemoryIntSettingState
import com.swordfish.lemuroid.R
import com.swordfish.lemuroid.app.mobile.feature.gamemenu.tilt.TiltConfigurationMenuEntry
import com.swordfish.lemuroid.app.shared.GameMenuContract
import com.swordfish.lemuroid.app.utils.android.settings.LemuroidSettingsList
import com.swordfish.lemuroid.app.utils.android.settings.LemuroidSettingsMenuLink
import com.swordfish.lemuroid.app.utils.android.settings.LemuroidSettingsSwitch
import kotlin.reflect.KFunction1

@Composable
fun GameMenuHomeScreen(
    navController: NavController,
    gameMenuRequest: GameMenuActivity.GameMenuRequest,
    onResult: KFunction1<Intent.() -> Unit, Unit>,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val isMultiplayerClient = gameMenuRequest.multiplayerActive && !gameMenuRequest.multiplayerIsHost
    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
        if (gameMenuRequest.multiplayerActive) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "Multiplayer",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    val statusLine =
                        gameMenuRequest.multiplayerStatus.ifBlank {
                            if (gameMenuRequest.multiplayerIsHost) "Anfitrião (Host)" else "Conectado à sala"
                        }
                    Text(
                        text = statusLine,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    val metaParts =
                        buildList {
                            if (gameMenuRequest.multiplayerAddress.isNotBlank()) {
                                add(gameMenuRequest.multiplayerAddress)
                            }
                            if (gameMenuRequest.multiplayerPingMs >= 0) {
                                add("Ping: ${gameMenuRequest.multiplayerPingMs} ms")
                            }
                        }
                    if (metaParts.isNotEmpty()) {
                        Text(
                            text = metaParts.joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (gameMenuRequest.multiplayerCanResync) {
                LemuroidSettingsMenuLink(
                    title = { Text("Ressincronizar partida") },
                    icon = {
                        Icon(
                            imageVector = Icons.Default.Sync,
                            contentDescription = "Ressincronizar partida",
                        )
                    },
                    onClick = {
                        onResult { putExtra(GameMenuContract.RESULT_MP_RESYNC, true) }
                    },
                )
            }
            if (!gameMenuRequest.multiplayerIsHost) {
                val toggleLabel =
                    if (gameMenuRequest.multiplayerIsPlaying) {
                        "Mudar para Espectador"
                    } else {
                        "Entrar como Jogador"
                    }
                LemuroidSettingsMenuLink(
                    title = { Text(toggleLabel) },
                    icon = {
                        Icon(
                            imageVector =
                                if (gameMenuRequest.multiplayerIsPlaying) {
                                    Icons.Default.Visibility
                                } else {
                                    Icons.Default.Groups
                                },
                            contentDescription = toggleLabel,
                        )
                    },
                    onClick = {
                        onResult { putExtra(GameMenuContract.RESULT_MP_TOGGLE_SPECTATOR, true) }
                    },
                )
            }
            LemuroidSettingsMenuLink(
                title = { Text("Desconectar da sala") },
                icon = {
                    Icon(
                        imageVector = Icons.Default.LinkOff,
                        contentDescription = "Desconectar da sala",
                    )
                },
                onClick = {
                    onResult { putExtra(GameMenuContract.RESULT_MP_DISCONNECT, true) }
                },
            )
            HorizontalDivider()
        }
        LemuroidSettingsMenuLink(
            title = { Text("Núcleo e desempenho deste jogo") },
            onClick = { com.swordfish.lemuroid.app.shared.gamepreferences.GamePreferencesActivity.open(context, gameMenuRequest.game, false) },
        )
        if (gameMenuRequest.coreConfig.statesSupported) {
            LemuroidSettingsMenuLink(
                title = { Text(text = stringResource(id = R.string.game_menu_save)) },
                icon = {
                    Icon(
                        painterResource(R.drawable.ic_menu_save),
                        contentDescription = stringResource(id = R.string.game_menu_save),
                    )
                },
                onClick = { navController.navigateToRoute(GameMenuRoute.SAVE) },
            )

            if (!isMultiplayerClient) {
                LemuroidSettingsMenuLink(
                    title = { Text(text = stringResource(id = R.string.game_menu_load)) },
                    icon = {
                        Icon(
                            painterResource(R.drawable.ic_menu_load),
                            contentDescription = stringResource(id = R.string.game_menu_load),
                        )
                    },
                    onClick = { navController.navigateToRoute(GameMenuRoute.LOAD) },
                )
            }
        }

        LemuroidSettingsMenuLink(
            title = { Text(text = stringResource(id = R.string.game_menu_quit)) },
            icon = {
                Icon(
                    painterResource(R.drawable.ic_menu_quit),
                    contentDescription = stringResource(id = R.string.game_menu_quit),
                )
            },
            onClick = {
                onResult { putExtra(GameMenuContract.RESULT_QUIT, true) }
            },
        )

        if (!isMultiplayerClient) {
            LemuroidSettingsMenuLink(
                title = { Text(text = stringResource(id = R.string.game_menu_restart)) },
                icon = {
                    Icon(
                        painterResource(R.drawable.ic_menu_restart),
                        contentDescription = stringResource(id = R.string.game_menu_restart),
                    )
                },
                onClick = {
                    onResult { putExtra(GameMenuContract.RESULT_RESET, true) }
                },
            )
        }

        LemuroidSettingsSwitch(
            title = { Text(text = stringResource(id = R.string.game_menu_mute_audio)) },
            icon = {
                Icon(
                    painterResource(R.drawable.ic_menu_mute),
                    contentDescription = stringResource(id = R.string.game_menu_mute_audio),
                )
            },
            state = rememberMemoryBooleanSettingState(!gameMenuRequest.audioEnabled),
            onCheckedChange = {
                onResult { putExtra(GameMenuContract.RESULT_ENABLE_AUDIO, !it) }
            },
        )

        if (gameMenuRequest.fastForwardSupported && !gameMenuRequest.multiplayerActive) {
            LemuroidSettingsSwitch(
                title = { Text(text = stringResource(id = R.string.game_menu_fast_forward)) },
                icon = {
                    Icon(
                        painterResource(R.drawable.ic_menu_fast_forward),
                        contentDescription = stringResource(id = R.string.game_menu_fast_forward),
                    )
                },
                state = rememberMemoryBooleanSettingState(gameMenuRequest.fastForwardEnabled),
                onCheckedChange = {
                    onResult { putExtra(GameMenuContract.RESULT_ENABLE_FAST_FORWARD, it) }
                },
            )
        }

        if (gameMenuRequest.numDisks > 1) {
            LemuroidSettingsList(
                title = { Text(text = stringResource(id = R.string.game_menu_change_disk_button)) },
                items = (1..gameMenuRequest.numDisks).map { stringResource(R.string.game_menu_change_disk_disk, it) },
                useSelectedValueAsSubtitle = false,
                icon = {
                    Icon(
                        painterResource(R.drawable.ic_menu_disk),
                        contentDescription = stringResource(id = R.string.game_menu_change_disk_button),
                    )
                },
                state = rememberMemoryIntSettingState(gameMenuRequest.currentDisk),
                onItemSelected = { index, _ ->
                    onResult { putExtra(GameMenuContract.RESULT_CHANGE_DISK, index) }
                },
            )
        }

        LemuroidSettingsMenuLink(
            title = { Text(text = stringResource(id = R.string.game_menu_edit_touch_controls)) },
            icon = {
                Icon(
                    painterResource(R.drawable.ic_menu_controls),
                    contentDescription = stringResource(id = R.string.game_menu_edit_touch_controls),
                )
            },
            onClick = {
                onResult { putExtra(GameMenuContract.RESULT_EDIT_TOUCH_CONTROLS, true) }
            },
        )

        if (gameMenuRequest.advancedCoreOptions.isNotEmpty() ||
            gameMenuRequest.coreOptions.isNotEmpty() ||
            gameMenuRequest.coreConfig.controllerConfigs.values.any { it.size > 1 }
        ) {
            LemuroidSettingsMenuLink(
                title = { Text(text = stringResource(id = R.string.game_menu_settings)) },
                icon = {
                    Icon(
                        painterResource(R.drawable.ic_menu_settings),
                        contentDescription = stringResource(id = R.string.game_menu_settings),
                    )
                },
                onClick = { navController.navigateToRoute(GameMenuRoute.OPTIONS) },
            )
        }

        if (gameMenuRequest.allTiltConfigurations.isNotEmpty()) {
            val tiltConfigurationEntries =
                gameMenuRequest.allTiltConfigurations
                    .map { TiltConfigurationMenuEntry.fromTiltConfiguration(it) }

            val selectedIndex =
                gameMenuRequest.allTiltConfigurations
                    .indexOf(gameMenuRequest.currentTiltConfiguration)

            LemuroidSettingsList(
                title = { Text(text = stringResource(id = R.string.game_menu_tilt_sensor)) },
                items = tiltConfigurationEntries.map { stringResource(it.descriptionId) },
                useSelectedValueAsSubtitle = false,
                icon = {
                    Icon(
                        imageVector = Icons.Default.Sensors,
                        contentDescription = stringResource(id = R.string.game_menu_tilt_sensor),
                    )
                },
                state = rememberMemoryIntSettingState(selectedIndex),
                onItemSelected = { index, _ ->
                    onResult {
                        putExtra(
                            GameMenuContract.RESULT_CHANGE_TILT_CONFIG,
                            tiltConfigurationEntries[index].configuration,
                        )
                    }
                },
            )
        }
    }
}
