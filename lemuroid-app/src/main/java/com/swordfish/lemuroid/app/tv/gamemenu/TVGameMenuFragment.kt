package com.swordfish.lemuroid.app.tv.gamemenu

import android.os.Bundle
import android.view.View
import androidx.leanback.preference.LeanbackPreferenceFragmentCompat
import androidx.lifecycle.Lifecycle
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceScreen
import com.swordfish.lemuroid.R
import com.swordfish.lemuroid.app.shared.coreoptions.CoreOptionsPreferenceHelper
import com.swordfish.lemuroid.app.shared.coreoptions.LemuroidCoreOption
import com.swordfish.lemuroid.app.shared.gamemenu.GameMenuHelper
import com.swordfish.lemuroid.app.shared.input.InputDeviceManager
import com.swordfish.lemuroid.common.coroutines.launchOnState
import com.swordfish.lemuroid.common.coroutines.safeCollect
import com.swordfish.lemuroid.lib.library.SystemCoreConfig
import com.swordfish.lemuroid.lib.library.db.entity.Game
import com.swordfish.lemuroid.lib.preferences.SharedPreferencesHelper
import com.swordfish.lemuroid.lib.saves.StatesManager
import com.swordfish.lemuroid.lib.saves.StatesPreviewManager
import java.io.IOException
import timber.log.Timber

class TVGameMenuFragment(
    private val statesManager: StatesManager,
    private val statesPreviewManager: StatesPreviewManager,
    private val inputDeviceManager: InputDeviceManager,
    private val game: Game,
    private val systemCoreConfig: SystemCoreConfig,
    private val coreOptions: Array<LemuroidCoreOption>,
    private val advancedCoreOptions: Array<LemuroidCoreOption>,
    private val numDisks: Int,
    private val currentDisk: Int,
    private val audioEnabled: Boolean,
    private val fastForwardEnabled: Boolean,
    private val fastForwardSupported: Boolean,
    private val multiplayerActive: Boolean = false,
    private val multiplayerIsHost: Boolean = false,
    private val multiplayerIsPlaying: Boolean = true,
    private val multiplayerStatus: String = "",
    private val multiplayerAddress: String = "",
    private val multiplayerPingMs: Int = -1,
    private val multiplayerCanResync: Boolean = false,
) : LeanbackPreferenceFragmentCompat() {
    override fun onCreatePreferences(
        savedInstanceState: Bundle?,
        rootKey: String?,
    ) {
        preferenceManager.preferenceDataStore =
            SharedPreferencesHelper.getSharedPreferencesDataStore(requireContext())
        setPreferencesFromResource(R.xml.tv_game_settings, rootKey)
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)

        if (multiplayerActive) {
            val mpCategory =
                PreferenceCategory(requireContext()).apply {
                    key = "pref_mp_category"
                    title = "Multiplayer"
                    order = -2
                }
            preferenceScreen.addPreference(mpCategory)

            val infoSummary =
                buildList {
                    if (multiplayerAddress.isNotBlank()) {
                        add(multiplayerAddress)
                    }
                    if (multiplayerPingMs >= 0) {
                        add("Ping: $multiplayerPingMs ms")
                    }
                }.joinToString(" • ")

            mpCategory.addPreference(
                Preference(requireContext()).apply {
                    key = "pref_mp_info"
                    title =
                        multiplayerStatus.ifBlank {
                            if (multiplayerIsHost) "Anfitrião (Host)" else "Conectado à sala"
                        }
                    if (infoSummary.isNotBlank()) {
                        summary = infoSummary
                    }
                    isSelectable = false
                },
            )

            if (multiplayerCanResync) {
                mpCategory.addPreference(
                    Preference(requireContext()).apply {
                        key = "pref_mp_resync"
                        title = "Ressincronizar partida"
                    },
                )
            }

            if (!multiplayerIsHost) {
                mpCategory.addPreference(
                    Preference(requireContext()).apply {
                        key = "pref_mp_toggle_spectator"
                        title =
                            if (multiplayerIsPlaying) {
                                "Mudar para Espectador"
                            } else {
                                "Entrar como Jogador"
                            }
                    },
                )
            }

            mpCategory.addPreference(
                Preference(requireContext()).apply {
                    key = "pref_mp_disconnect"
                    title = "Desconectar da sala"
                },
            )
        }

        preferenceScreen.addPreference(Preference(requireContext()).apply {
            key = "game_launch_preferences"
            title = "Núcleo e desempenho deste jogo"
            summary = "Salvar escolhas para a próxima abertura"
            order = -1
            setOnPreferenceClickListener {
                com.swordfish.lemuroid.app.shared.gamepreferences.GamePreferencesActivity.open(requireContext(), game, false)
                true
            }
        })
        GameMenuHelper.setupAudioOption(preferenceScreen, audioEnabled)
        GameMenuHelper.setupFastForwardOption(
            preferenceScreen,
            fastForwardEnabled,
            fastForwardSupported && !multiplayerActive,
        )
        GameMenuHelper.setupSaveOption(preferenceScreen, systemCoreConfig)

        if (multiplayerActive && !multiplayerIsHost) {
            preferenceScreen.findPreference<Preference>(GameMenuHelper.SECTION_LOAD_GAME)?.isVisible = false
            preferenceScreen.findPreference<Preference>("pref_game_reset")?.isVisible = false
        }

        if (numDisks > 1) {
            GameMenuHelper.setupChangeDiskOption(activity, preferenceScreen, currentDisk, numDisks)
        }

        launchOnState(Lifecycle.State.CREATED) {
            initializeLoadAndSave()
        }

        launchOnState(Lifecycle.State.CREATED) {
            initializeControllers()
        }
    }

    private suspend fun initializeControllers() {
        inputDeviceManager.getGamePadsObservable()
            .safeCollect { setupCoreOptions(it.size) }
    }

    private fun setupCoreOptions(connectedGamePads: Int) {
        val coreOptionsScreen =
            findPreference<PreferenceScreen>(GameMenuHelper.SECTION_CORE_OPTIONS)
                ?: return

        coreOptionsScreen.removeAll()

        CoreOptionsPreferenceHelper.addPreferences(
            coreOptionsScreen,
            game.systemId,
            coreOptions.toList(),
            advancedCoreOptions.toList(),
        )

        CoreOptionsPreferenceHelper.addControllers(
            coreOptionsScreen,
            game.systemId,
            systemCoreConfig.coreID,
            connectedGamePads,
            systemCoreConfig.controllerConfigs,
            game,
        )
    }

    private suspend fun initializeLoadAndSave() {
        val saveScreen = findPreference<PreferenceScreen>(GameMenuHelper.SECTION_SAVE_GAME)
        val loadScreen = findPreference<PreferenceScreen>(GameMenuHelper.SECTION_LOAD_GAME)

        // Until listing succeeds neither empty slots nor overwrites are known to be safe.
        saveScreen?.isEnabled = false
        loadScreen?.isEnabled = false
        if (!systemCoreConfig.statesSupported) return

        try {
            val slotsInfo = statesManager.getSavedSlotsInfo(game, systemCoreConfig.coreID)
            slotsInfo.forEachIndexed { index, saveInfo ->
                val bitmap =
                    GameMenuHelper.getSaveStateBitmap(
                        requireContext(),
                        statesPreviewManager,
                        saveInfo,
                        game,
                        systemCoreConfig.coreID,
                        index,
                    )

                if (saveScreen != null) {
                    GameMenuHelper.addSavePreference(saveScreen, index, saveInfo, bitmap)
                }
                if (loadScreen != null) {
                    GameMenuHelper.addLoadPreference(loadScreen, index, saveInfo, bitmap)
                }
            }
            saveScreen?.isEnabled = true
            loadScreen?.isEnabled = !(multiplayerActive && !multiplayerIsHost)
        } catch (error: IOException) {
            Timber.w(error, "Could not read TV save slots: storage unavailable")
            val message = "Armazenamento dos estados indisponível. Verifique o armazenamento do dispositivo e abra este menu novamente."
            listOfNotNull(saveScreen, loadScreen).forEach { screen ->
                screen.removeAll()
                screen.isEnabled = false
                screen.summary = message
            }
        }
    }

    override fun onPreferenceTreeClick(preference: Preference): Boolean {
        if (GameMenuHelper.onPreferenceTreeClicked(activity, preference)) {
            return true
        }
        return super.onPreferenceTreeClick(preference)
    }

    @dagger.Module
    class Module
}
