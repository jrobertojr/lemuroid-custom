package com.swordfish.lemuroid.app.shared.hub

import android.app.AlertDialog
import android.content.Context
import android.content.ContextWrapper
import android.view.KeyEvent
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.swordfish.lemuroid.app.shared.settings.StorageFrameworkPickerLauncher
import com.swordfish.lemuroid.app.tv.folderpicker.TVFolderPickerLauncher
import com.swordfish.lemuroid.app.tv.shared.TVHelper
import com.swordfish.lemuroid.lib.preferences.RomFolderPreferences
import com.swordfish.lemuroid.lib.preferences.SharedPreferencesHelper
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One pending entry check/dialog per owner, with provider IO off the UI thread. */
class RomFolderGate(context: Context) : DefaultLifecycleObserver {
    private val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
        .filterIsInstance<ComponentActivity>().first()
    private var check: Job? = null
    private var dialog: AlertDialog? = null

    init { activity.lifecycle.addObserver(this) }

    override fun onDestroy(owner: LifecycleOwner) {
        check?.cancel()
        dialog?.setOnDismissListener(null)
        dialog?.dismiss()
        dialog = null
    }


    fun enter(onReady: () -> Unit, onBlocked: () -> Unit = {}, closeOnDismiss: Boolean = false) {
        if (check?.isActive == true || dialog?.isShowing == true) return
        check = activity.lifecycleScope.launch {
            val accessible = withContext(Dispatchers.IO) { isAccessible(activity) }
            if (activity.isFinishing || activity.isDestroyed) return@launch
            if (accessible) {
                onReady()
            } else {
                onBlocked()
                dialog = AlertDialog.Builder(activity)
                    .setTitle("Configure a pasta dos jogos")
                    .setMessage("Para abrir Jogar, Locadora ou Multiplayer, selecione a pasta padrão dos jogos e permita o acesso. Se ela estiver em um pendrive, verifique se ele está conectado.")
                    .setPositiveButton("Configurar pasta") { _, _ ->
                        if (TVHelper.isSAFSupported(activity)) StorageFrameworkPickerLauncher.pickFolder(activity)
                        else TVFolderPickerLauncher.pickFolder(activity)
                    }
                    .setNegativeButton("Voltar à Central", null)
                    .create().also { warning ->
                        warning.setOnDismissListener {
                            dialog = null
                            if (closeOnDismiss) activity.finish()
                        }
                        val back = BackKeyPressTracker()
                        var downTime = -1L
                        warning.setOnKeyListener { _, code, event ->
                            if (code != KeyEvent.KEYCODE_BUTTON_B) false
                            else {
                                if (event.action == KeyEvent.ACTION_DOWN) {
                                    back.down(code, event.repeatCount)
                                    if (event.repeatCount == 0) downTime = event.downTime
                                } else if (event.action == KeyEvent.ACTION_UP) {
                                    if (back.up(code, event.isCanceled) && downTime == event.downTime) warning.dismiss()
                                    downTime = -1L
                                }
                                true
                            }
                        }
                        warning.show()
                        warning.getButton(AlertDialog.BUTTON_POSITIVE)?.requestFocus()
                    }
            }
        }
    }

    companion object {
        fun isAccessible(context: Context): Boolean {
            if (TVHelper.isSAFSupported(context)) return RomFolderPreferences.isAccessible(context)
            val path = SharedPreferencesHelper.getLegacySharedPreferences(context).getString(
                context.getString(com.swordfish.lemuroid.lib.R.string.pref_key_legacy_external_folder), null,
            ) ?: return false
            return File(path).let { it.isDirectory && it.canRead() }
        }
    }
}
