package com.swordfish.lemuroid.app.mobile.feature.settings.general

import android.net.Uri
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.documentfile.provider.DocumentFile
import androidx.navigation.NavController
import com.swordfish.lemuroid.R
import com.swordfish.lemuroid.app.mobile.feature.main.MainRoute
import com.swordfish.lemuroid.app.mobile.feature.main.navigateToRoute
import com.swordfish.lemuroid.app.shared.library.LibraryIndexScheduler
import com.swordfish.lemuroid.app.utils.android.settings.LemuroidCardSettingsGroup
import com.swordfish.lemuroid.app.utils.android.settings.LemuroidSettingsList
import com.swordfish.lemuroid.app.utils.android.settings.LemuroidSettingsMenuLink
import com.swordfish.lemuroid.app.utils.android.settings.LemuroidSettingsPage
import com.swordfish.lemuroid.app.utils.android.settings.LemuroidSettingsSwitch
import com.swordfish.lemuroid.app.utils.android.settings.booleanPreferenceState
import com.swordfish.lemuroid.app.utils.android.settings.indexPreferenceState
import com.swordfish.lemuroid.app.utils.android.stringListResource

@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel,
    navController: NavController,
) {
    val state =
        viewModel.uiState
            .collectAsState(SettingsViewModel.State())
            .value

    val scanInProgress =
        viewModel.directoryScanInProgress
            .collectAsState(false)
            .value

    val indexingInProgress =
        viewModel.indexingInProgress
            .collectAsState(false)
            .value

    LemuroidSettingsPage(modifier = modifier) {
        RomsSettings(
            state = state,
            onChangeFolder = { viewModel.changeLocalStorageFolder() },
            onChangeBiosFolder = { viewModel.changeBiosFolder() },
            onChangeCacheFolder = { viewModel.changeCacheFolder() },
            onCustomCacheEnabledChange = { viewModel.setCustomCacheEnabled(it) },
            indexingInProgress = indexingInProgress,
            scanInProgress = scanInProgress,
        )
        GeneralSettings()
        InputSettings(navController = navController)
        MiscSettings(
            indexingInProgress = indexingInProgress,
            isSaveSyncSupported = state.isSaveSyncSupported,
            navController = navController,
        )
    }
}

@Composable
private fun MiscSettings(
    indexingInProgress: Boolean,
    isSaveSyncSupported: Boolean,
    navController: NavController,
) {
    LemuroidCardSettingsGroup(
        title = { Text(text = stringResource(id = R.string.settings_category_misc)) },
    ) {
        if (isSaveSyncSupported) {
            LemuroidSettingsMenuLink(
                title = { Text(text = stringResource(id = R.string.settings_title_save_sync)) },
                subtitle = {
                    Text(text = stringResource(id = R.string.settings_description_save_sync))
                },
                onClick = { navController.navigateToRoute(MainRoute.SETTINGS_SAVE_SYNC) },
            )
        }
        LemuroidSettingsMenuLink(
            title = { Text(text = stringResource(id = R.string.settings_title_open_cores_selection)) },
            subtitle = {
                Text(text = stringResource(id = R.string.settings_description_open_cores_selection))
            },
            onClick = { navController.navigateToRoute(MainRoute.SETTINGS_CORES_SELECTION) },
        )
        LemuroidSettingsMenuLink(
            title = { Text(text = stringResource(id = R.string.settings_title_display_bios_info)) },
            subtitle = {
                Text(text = stringResource(id = R.string.settings_description_display_bios_info))
            },
            enabled = !indexingInProgress,
            onClick = { navController.navigateToRoute(MainRoute.SETTINGS_BIOS) },
        )
        LemuroidSettingsMenuLink(
            title = { Text(text = stringResource(id = R.string.settings_title_advanced_settings)) },
            subtitle = {
                Text(text = stringResource(id = R.string.settings_description_advanced_settings))
            },
            onClick = { navController.navigateToRoute(MainRoute.SETTINGS_ADVANCED) },
        )
    }
}

@Composable
private fun InputSettings(navController: NavController) {
    LemuroidCardSettingsGroup(
        title = { Text(text = stringResource(id = R.string.settings_category_input)) },
    ) {
        LemuroidSettingsList(
            state =
                indexPreferenceState(
                    R.string.pref_key_haptic_feedback_mode,
                    "press",
                    stringListResource(R.array.pref_key_haptic_feedback_mode_values),
                ),
            title = {
                Text(text = stringResource(id = R.string.settings_title_enable_touch_feedback))
            },
            items = stringListResource(R.array.pref_key_haptic_feedback_mode_display_names),
        )
        LemuroidSettingsMenuLink(
            title = { Text(text = stringResource(id = R.string.settings_title_gamepad_settings)) },
            subtitle = {
                Text(text = stringResource(id = R.string.settings_description_gamepad_settings))
            },
            onClick = { navController.navigateToRoute(MainRoute.SETTINGS_INPUT_DEVICES) },
        )
    }
}

@Composable
private fun GeneralSettings() {
    val context = LocalContext.current
    val profileValues = stringListResource(R.array.pref_key_performance_profile_values)
    val profileState = indexPreferenceState(
        com.swordfish.lemuroid.lib.R.string.pref_key_performance_profile,
        com.swordfish.lemuroid.lib.preferences.PerformanceProfileManager.getActiveProfile(context).prefValue,
        profileValues,
    )
    val selectedProfile = com.swordfish.lemuroid.lib.preferences.PerformanceProfile.fromPrefValue(
        profileValues.getOrNull(profileState.value),
    )
    val immersiveMode = booleanPreferenceState(R.string.pref_key_enable_immersive_mode, false)

    LemuroidCardSettingsGroup(
        title = { Text(text = stringResource(id = R.string.settings_category_general)) },
    ) {
        // System-wide Frontend Theme lives exclusively in the Initial Hub Settings.
        LemuroidSettingsList(
            state = profileState,
            title = {
                Text(text = stringResource(id = R.string.settings_title_performance_profile))
            },
            items = stringListResource(R.array.pref_key_performance_profile_names),
            subtitle = { Text(stringResource(R.string.settings_description_performance_profile)) },
        )
        LemuroidSettingsMenuLink(
            title = { Text(stringResource(R.string.settings_title_system_performance_profiles)) },
            subtitle = { Text(stringResource(R.string.settings_description_system_performance_profiles)) },
            onClick = {
                context.startActivity(android.content.Intent(context,
                    com.swordfish.lemuroid.app.shared.gamepreferences.SystemProfilesActivity::class.java))
            },
        )
        LemuroidSettingsList(
            state =
                indexPreferenceState(
                    com.swordfish.lemuroid.lib.R.string.pref_key_console_bezel_mode,
                    "auto",
                    stringListResource(R.array.pref_key_console_bezel_mode_values),
                ),
            title = {
                Text(text = stringResource(id = R.string.settings_title_console_bezel_mode))
            },
            items = stringListResource(R.array.pref_key_console_bezel_mode_names),
        )
        LemuroidSettingsSwitch(
            state = booleanPreferenceState(R.string.pref_key_frontend_sounds, true),
            title = { Text(text = stringResource(id = R.string.settings_title_frontend_sounds)) },
            subtitle = { Text(text = stringResource(id = R.string.settings_description_frontend_sounds)) },
        )
        LemuroidSettingsSwitch(
            state = booleanPreferenceState(R.string.pref_key_autosave, true),
            title = { Text(text = stringResource(id = R.string.settings_title_enable_autosave)) },
            subtitle = { Text(text = stringResource(id = R.string.settings_description_enable_autosave)) },
        )
        LemuroidSettingsSwitch(
            state = immersiveMode,
            title = { Text(text = stringResource(id = R.string.settings_title_immersive_mode)) },
            subtitle = { Text(text = stringResource(id = R.string.settings_description_immersive_mode)) },
        )
        // Legacy HD/filter preferences remain stored; explicit mode policies own rendering now.
        LemuroidSettingsMenuLink(
            title = { Text(stringResource(R.string.settings_title_profile_rendering)) },
            subtitle = {
                Text(com.swordfish.lemuroid.app.shared.gamepreferences.PerformanceProfileUi.description(context, selectedProfile) +
                    "\n" + stringResource(R.string.settings_description_profile_rendering))
            },
            onClick = { com.swordfish.lemuroid.app.shared.gamepreferences.PerformanceProfileUi.showHelp(context) },
        )
        LemuroidSettingsList(
            state =
                indexPreferenceState(
                    R.string.pref_key_viewport_alignment,
                    "center",
                    stringListResource(R.array.pref_key_viewport_alignment_values).toList(),
                ),
            title = { Text(text = stringResource(id = R.string.settings_title_viewport_alignment)) },
            items = stringListResource(R.array.pref_key_viewport_alignment_display_names),
        )
    }
}

@Composable
private fun RomsSettings(
    state: SettingsViewModel.State,
    onChangeFolder: () -> Unit,
    onChangeBiosFolder: () -> Unit,
    onChangeCacheFolder: () -> Unit,
    onCustomCacheEnabledChange: (Boolean) -> Unit,
    indexingInProgress: Boolean,
    scanInProgress: Boolean,
) {
    val context = LocalContext.current

    val currentDirectory = state.currentDirectory
    val currentBiosDirectory = state.currentBiosDirectory
    val currentCacheDirectory = state.currentCacheDirectory
    val emptyDirectory = stringResource(R.string.none)

    val customCacheEnabledState =
        booleanPreferenceState(
            com.swordfish.lemuroid.lib.R.string.pref_key_custom_cache_enabled,
            state.customCacheEnabled,
        )

    val currentDirectoryName =
        remember(state.currentDirectory) {
            runCatching {
                DocumentFile.fromTreeUri(context, Uri.parse(currentDirectory))?.name
            }.getOrNull() ?: emptyDirectory
        }

    val currentBiosDirectoryName =
        remember(state.currentBiosDirectory) {
            runCatching {
                DocumentFile.fromTreeUri(context, Uri.parse(currentBiosDirectory))?.name
            }.getOrNull() ?: emptyDirectory
        }

    val currentCacheDirectoryName =
        remember(state.currentCacheDirectory) {
            runCatching {
                DocumentFile.fromTreeUri(context, Uri.parse(currentCacheDirectory))?.name
            }.getOrNull() ?: emptyDirectory
        }

    LemuroidCardSettingsGroup(title = { Text(text = stringResource(id = R.string.roms)) }) {
        // Global ROM Directory & Library Sync now live in the Initial Hub Settings.
        LemuroidSettingsMenuLink(
            title = { Text(text = stringResource(id = R.string.bios_directory)) },
            subtitle = { Text(text = currentBiosDirectoryName) },
            onClick = { onChangeBiosFolder() },
            enabled = !indexingInProgress,
        )
        LemuroidSettingsSwitch(
            state = customCacheEnabledState,
            title = { Text(text = stringResource(id = R.string.settings_title_custom_cache_enabled)) },
            subtitle = { Text(text = stringResource(id = R.string.settings_description_custom_cache_enabled)) },
            enabled = !indexingInProgress,
            onCheckedChange = { onCustomCacheEnabledChange(it) },
        )
        LemuroidSettingsMenuLink(
            title = { Text(text = stringResource(id = R.string.cache_directory)) },
            subtitle = { Text(text = currentCacheDirectoryName) },
            onClick = { onChangeCacheFolder() },
            enabled = !indexingInProgress && customCacheEnabledState.value,
        )
        if (scanInProgress) {
            LemuroidSettingsMenuLink(
                title = { Text(text = stringResource(id = R.string.stop)) },
                onClick = { LibraryIndexScheduler.cancelLibrarySync(context) },
            )
        }
    }
}
