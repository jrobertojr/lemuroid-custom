package com.swordfish.lemuroid.lib.storage

import android.content.Context
import java.io.File

class DirectoriesManager(private val appContext: Context) {
    @Deprecated("Use the external states directory")
    fun getInternalStatesDirectory(): File =
        File(appContext.filesDir, "states").apply {
            mkdirs()
        }

    fun getCoresDirectory(): File =
        File(appContext.filesDir, "cores").apply {
            mkdirs()
        }

    fun getSystemDirectory(): File =
        File(appContext.filesDir, "system").apply {
            mkdirs()
        }

    fun getStatesDirectory(): File =
        requireExternalAppDirectory(appContext.getExternalFilesDir(null), "states")

    fun getStatesPreviewDirectory(): File =
        requireExternalAppDirectory(appContext.getExternalFilesDir(null), "state-previews")

    fun getSavesDirectory(): File =
        requireExternalAppDirectory(appContext.getExternalFilesDir(null), "saves")

    fun getInternalRomsDirectory(): File =
        requireExternalAppDirectory(appContext.getExternalFilesDir(null), "roms")
}
