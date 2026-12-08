package com.swordfish.lemuroid.app.shared.hub

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.swordfish.lemuroid.app.shared.library.LibraryIndexScheduler
import com.swordfish.lemuroid.app.utils.android.isMainProcess

/**
 * Main-process receiver invoked by the isolated `:locadora` process to schedule a WorkManager
 * library rescan after a ROM download, deletion, or manual sync request.
 */
class LocadoraLibrarySyncReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context?,
        intent: Intent?,
    ) {
        val appContext = context?.applicationContext ?: return
        runCatching { LibraryIndexScheduler.scheduleLibrarySync(appContext) }
    }

    companion object {
        private const val ACTION_REQUEST_SYNC = "com.swordfish.lemuroid.action.LOCADORA_REQUEST_LIBRARY_SYNC"

        fun requestSync(context: Context) {
            val appContext = context.applicationContext
            if (appContext.isMainProcess()) {
                runCatching { LibraryIndexScheduler.scheduleLibrarySync(appContext) }
                return
            }
            val intent =
                Intent(appContext, LocadoraLibrarySyncReceiver::class.java).apply {
                    action = ACTION_REQUEST_SYNC
                    setPackage(appContext.packageName)
                }
            runCatching { appContext.sendBroadcast(intent) }
        }
    }
}
