package com.swordfish.lemuroid.app.shared.library

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import java.util.concurrent.Executor

object LibraryIndexScheduler {
    val CORE_UPDATE_WORK_ID: String = CoreUpdateWork::class.java.simpleName
    val LIBRARY_INDEX_WORK_ID: String = LibraryIndexWork::class.java.simpleName
    private val DIRECT_EXECUTOR = Executor { it.run() }

    /**
     * Coalesces rapid download/delete triggers into at most one running scan plus one pending
     * follow-up scan so we never drop a needed rescan while avoiding N back-to-back full scans.
     */
    fun scheduleLibrarySync(applicationContext: Context) {
        val workManager = WorkManager.getInstance(applicationContext)
        val future = workManager.getWorkInfosForUniqueWork(LIBRARY_INDEX_WORK_ID)
        future.addListener(
            {
                val infos = runCatching { future.get() }.getOrNull().orEmpty()
                val alreadyPending =
                    infos.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }
                if (alreadyPending) return@addListener
                workManager
                    .beginUniqueWork(
                        LIBRARY_INDEX_WORK_ID,
                        ExistingWorkPolicy.APPEND_OR_REPLACE,
                        OneTimeWorkRequestBuilder<LibraryIndexWork>().build(),
                    )
                    .enqueue()
            },
            DIRECT_EXECUTOR,
        )
    }

    fun scheduleCoreUpdate(applicationContext: Context) {
        WorkManager.getInstance(applicationContext)
            .beginUniqueWork(
                CORE_UPDATE_WORK_ID,
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<CoreUpdateWork>().build(),
            )
            .enqueue()
    }

    fun cancelLibrarySync(applicationContext: Context) {
        WorkManager.getInstance(applicationContext).cancelUniqueWork(LIBRARY_INDEX_WORK_ID)
    }

    fun cancelCoreUpdate(applicationContext: Context) {
        WorkManager.getInstance(applicationContext).cancelUniqueWork(CORE_UPDATE_WORK_ID)
    }
}
