package com.swordfish.lemuroid.app.shared.gamepreferences

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.lifecycleScope
import com.swordfish.lemuroid.app.shared.GameMenuContract
import com.swordfish.lemuroid.app.shared.ImmersiveActivity
import com.swordfish.lemuroid.app.shared.game.BaseGameActivity
import com.swordfish.lemuroid.app.shared.game.GameLauncher
import com.swordfish.lemuroid.app.shared.hub.HubConfigManager
import com.swordfish.lemuroid.app.shared.hub.HubThemeVisuals
import com.swordfish.lemuroid.app.shared.main.GameLaunchTaskHandler
import com.swordfish.lemuroid.app.tv.shared.TVHelper
import com.swordfish.lemuroid.lib.core.CoresSelection
import com.swordfish.lemuroid.lib.library.GameSystem
import com.swordfish.lemuroid.lib.library.CoreCompatibility
import com.swordfish.lemuroid.lib.library.isIsolatedArm32Experimental
import com.swordfish.lemuroid.lib.library.db.entity.Game
import com.swordfish.lemuroid.lib.preferences.GamePreferencesManager
import com.swordfish.lemuroid.lib.preferences.PerformanceProfile
import com.swordfish.lemuroid.lib.preferences.PerformanceProfileManager
import com.swordfish.lemuroid.lib.preferences.SharedPreferencesHelper
import kotlinx.coroutines.launch
import javax.inject.Inject

/** One controller-friendly editor for concrete ROMs, including individual discs/versions. */
class GamePreferencesActivity : ImmersiveActivity() {
    @Inject lateinit var coresSelection: CoresSelection
    @Inject lateinit var gameLauncher: GameLauncher
    @Inject lateinit var gameLaunchTaskHandler: GameLaunchTaskHandler
    private lateinit var game: Game
    private lateinit var preferences: GamePreferencesManager
    private var launching = false
    private val controllerBack = com.swordfish.lemuroid.app.shared.hub.BackKeyPressTracker()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        game = intent.getSerializableExtra(GameMenuContract.EXTRA_GAME) as? Game ?: run { finish(); return }
        preferences = GamePreferencesManager(SharedPreferencesHelper.getSharedPreferences(this))
        render()
    }

    private fun profileName(profile: PerformanceProfile): String = PerformanceProfileUi.name(this, profile)

    private fun dialogThemeRes(visuals: HubThemeVisuals): Int =
        if (visuals.isLight) {
            android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
        } else {
            android.R.style.Theme_DeviceDefault_Dialog_Alert
        }

    private fun buildButtonBackground(visuals: HubThemeVisuals, isPrimary: Boolean): StateListDrawable {
        val density = resources.displayMetrics.density
        val radius = visuals.cornerRadiusDp.coerceAtMost(20) * density
        val normal = GradientDrawable().apply {
            cornerRadius = radius
            setColor(if (isPrimary) visuals.accent.toArgb() else visuals.cardSurface.toArgb())
            setStroke(
                (1.5f * density).toInt().coerceAtLeast(1),
                if (isPrimary) visuals.accent.toArgb() else visuals.cardBorder.toArgb(),
            )
        }
        val focused = GradientDrawable().apply {
            cornerRadius = radius
            setColor(if (isPrimary) visuals.secondaryAccent.toArgb() else visuals.accent.toArgb())
            setStroke((2.5f * density).toInt().coerceAtLeast(2), visuals.accent.toArgb())
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(android.R.attr.state_pressed), focused)
            addState(intArrayOf(), normal)
        }
    }

    private fun buildButtonTextColors(visuals: HubThemeVisuals, isPrimary: Boolean): ColorStateList {
        val focusedColor = visuals.accentContrast.toArgb()
        val normalColor = if (isPrimary) visuals.accentContrast.toArgb() else visuals.textPrimary.toArgb()
        return ColorStateList(
            arrayOf(
                intArrayOf(android.R.attr.state_focused),
                intArrayOf(android.R.attr.state_pressed),
                intArrayOf(),
            ),
            intArrayOf(focusedColor, focusedColor, normalColor),
        )
    }

    private fun render(focusIndex: Int = 0) {
        val visuals = HubConfigManager.visualsFor(HubConfigManager.getActiveTheme(this))
        val density = resources.displayMetrics.density
        window.decorView.setBackgroundColor(visuals.surfaceBg.toArgb())

        val system = GameSystem.findById(game.systemId)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (24 * density).toInt()
            setPadding(padding, padding, padding, padding)
            setBackgroundColor(visuals.surfaceBg.toArgb())
        }
        fun text(value: String, size: Float = 18f, color: Int = visuals.textSecondary.toArgb(), bold: Boolean = false) {
            column.addView(TextView(this).apply {
                text = value
                textSize = size
                setTextColor(color)
                if (bold) setTypeface(typeface, Typeface.BOLD)
                setPadding(8, 8, 8, 12)
            })
        }
        val buttons = mutableListOf<Button>()
        fun button(label: String, isPrimary: Boolean = false, action: () -> Unit) {
            val hPad = (16 * density).toInt()
            val vPad = (13 * density).toInt()
            val button = Button(this).apply {
                text = label
                isAllCaps = false
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setPadding(hPad, vPad, hPad, vPad)
                minHeight = (48 * density).toInt()
                background = buildButtonBackground(visuals, isPrimary)
                setTextColor(buildButtonTextColors(visuals, isPrimary))
                setTypeface(typeface, if (isPrimary) Typeface.BOLD else Typeface.NORMAL)
                setOnClickListener { action() }
            }
            buttons.add(button)
            val lp = LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = (8 * density).toInt()
            }
            column.addView(button, lp)
        }
        text(game.displayName(), 24f, visuals.textPrimary.toArgb(), bold = true)
        text("${getString(system.titleResId)} • Escolhas salvas para este arquivo de jogo", 16f, visuals.accent.toArgb(), bold = true)
        val core = preferences.getCoreOverride(game)
        val inheritedCore = coresSelection.getCurrentCoreForSystem(system)
        button("Núcleo do jogo: ${core?.coreDisplayName ?: "Usar o do sistema (${inheritedCore.coreDisplayName})"}") {
            val cores = system.systemCoreConfigs.map { it.coreID }
            val labels = listOf("Usar o núcleo do sistema") + system.systemCoreConfigs.map { CoreCompatibility.selectionLabel(it) }
            AlertDialog.Builder(this, dialogThemeRes(visuals)).setTitle("Núcleo deste jogo")
                .setSingleChoiceItems(labels.toTypedArray(), cores.indexOf(core) + 1) { dialog, which ->
                    if (preferences.setCoreOverride(game, cores.getOrNull(which - 1))) { dialog.dismiss(); render(0) }
                }.setNegativeButton("Cancelar", null).create().showForController(visuals)
        }
        val gameProfile = preferences.getGameProfileOverride(game)
        val systemProfile = preferences.getSystemProfileOverride(system.id)
        val global = PerformanceProfileManager.getActiveProfile(this)
        button("Modo do jogo: ${gameProfile?.let(::profileName) ?: "Usar o do sistema (${profileName(systemProfile ?: global)})"}") {
            chooseProfile("Modo deste jogo", gameProfile, "Usar o modo do sistema", visuals) {
                preferences.setGameProfileOverride(game, it).also { saved -> if (saved) render(1) }
            }
        }
        button("Modo do sistema: ${systemProfile?.let(::profileName) ?: "Usar o geral (${profileName(global)})"}") {
            chooseProfile("Modo de ${getString(system.titleResId)}", systemProfile, getString(com.swordfish.lemuroid.R.string.performance_profile_inherit_global), visuals) {
                preferences.setSystemProfileOverride(system.id, it).also { saved -> if (saved) render(2) }
            }
        }
        button("Gráficos e desempenho do núcleo: ${(core ?: inheritedCore).coreDisplayName}") {
            val config = system.systemCoreConfigs.first { it.coreID == (core ?: inheritedCore) }
            com.swordfish.lemuroid.app.shared.coreoptions.CoreOptionsCatalog.show(
                this, system, config, PerformanceProfileManager.getActiveProfile(this, game),
            )
        }
        text("Prioridade: jogo → sistema → geral. A moldura continua seguindo sua configuração. Estados rápidos são separados por núcleo; teste o mesmo trecho e compare imagem e áudio. Arcade exige um ROMset compatível.", 15f, visuals.textSecondary.toArgb())
        if ((core ?: inheritedCore).isIsolatedArm32Experimental()) {
            text("Experimental: cartões e estados separados, sem importação automática de progresso. Multiplayer indisponível até validação. Desempenho na TCL ainda não medido.", 15f, visuals.secondaryAccent.toArgb())
        }
        text(getString(com.swordfish.lemuroid.R.string.performance_profile_next_launch), 15f, visuals.textMuted.toArgb())
        button(getString(com.swordfish.lemuroid.R.string.settings_title_profile_rendering)) {
            PerformanceProfileUi.showHelp(this)
        }
        button("Restaurar este jogo: usar as escolhas do sistema") {
            val prefs = SharedPreferencesHelper.getSharedPreferences(this)
            if (prefs.edit().remove(GamePreferencesManager.coreKey(game)).remove(GamePreferencesManager.gameProfileKey(game)).commit()) render(5)
        }
        if (intent.getBooleanExtra(EXTRA_ALLOW_LAUNCH, true)) {
            button("Iniciar com estas opções / testar núcleo", isPrimary = true) {
                if (!launching) launching = gameLauncher.launchGameAsync(this, game, true, TVHelper.isTV(this)) { launching = false }
            }
        } else {
            text("As alterações serão aplicadas na próxima abertura do jogo.", 15f, visuals.textSecondary.toArgb())
        }
        button("Voltar (escolhas salvas)") { finish() }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(visuals.surfaceBg.toArgb())
            addView(column)
        })
        buttons.getOrNull(focusIndex)?.requestFocus()
    }

    private fun AlertDialog.showForController(visuals: HubThemeVisuals) {
        val backPress = com.swordfish.lemuroid.app.shared.hub.BackKeyPressTracker()
        setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BUTTON_B) {
                when (event.action) {
                    KeyEvent.ACTION_DOWN -> if (event.isCanceled) backPress.reset()
                        else backPress.down(keyCode, event.repeatCount, event.downTime)
                    KeyEvent.ACTION_UP -> if (backPress.up(keyCode, event.isCanceled, event.downTime)) dismiss()
                }
                true
            } else false
        }
        // The dialog consumes its B press; it cannot arm the editor underneath it.
        controllerBack.reset()
        setOnDismissListener { backPress.reset(); controllerBack.reset() }
        show()
        getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(visuals.accent.toArgb())
    }

    private fun chooseProfile(title: String, selected: PerformanceProfile?, inherit: String, visuals: HubThemeVisuals, save: (PerformanceProfile?) -> Boolean) {
        val profiles = listOf(null) + PerformanceProfile.displayOrder
        AlertDialog.Builder(this, dialogThemeRes(visuals)).setTitle(title)
            .setSingleChoiceItems((listOf(inherit) + PerformanceProfile.displayOrder.map(::profileName)).toTypedArray(), profiles.indexOf(selected)) { dialog, which ->
                if (save(profiles[which])) dialog.dismiss()
            }.setNegativeButton("Cancelar", null).create().showForController(visuals)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode != KeyEvent.KEYCODE_BUTTON_B || event == null) return super.onKeyDown(keyCode, event)
        if (event.isCanceled) controllerBack.reset()
        else controllerBack.down(keyCode, event.repeatCount, event.downTime)
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode != KeyEvent.KEYCODE_BUTTON_B || event == null) return super.onKeyUp(keyCode, event)
        if (controllerBack.up(keyCode, event.isCanceled, event.downTime)) finish()
        return true
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        if (!hasFocus) controllerBack.reset()
        super.onWindowFocusChanged(hasFocus)
    }

    override fun onPause() {
        controllerBack.reset()
        super.onPause()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == BaseGameActivity.REQUEST_PLAY_GAME) {
            lifecycleScope.launch {
                gameLaunchTaskHandler.handleGameFinish(false, this@GamePreferencesActivity, resultCode, data)
                finish()
            }
        }
    }

    companion object {
        private const val EXTRA_ALLOW_LAUNCH = "ALLOW_LAUNCH"
        fun open(context: Context, game: Game, allowLaunch: Boolean = true) {
            context.startActivity(Intent(context, GamePreferencesActivity::class.java)
                .putExtra(GameMenuContract.EXTRA_GAME, game).putExtra(EXTRA_ALLOW_LAUNCH, allowLaunch))
        }
    }
}
