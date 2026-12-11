package com.swordfish.lemuroid.app.mobile.feature.game

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Closing drains accepted writes; no termination sentinel needs a free queue slot. */
internal class GameTaskQueue(capacity: Int = Channel.BUFFERED) {
    private data class Task(val write: suspend () -> Unit, val completion: CompletableDeferred<Unit>)
    private val tasks = Channel<Task>(capacity)

    fun submit(write: suspend () -> Unit): Deferred<Unit>? {
        val completion = CompletableDeferred<Unit>()
        return if (tasks.trySend(Task(write, completion)).isSuccess) completion else null
    }

    fun finish() { tasks.close() }

    suspend fun submitAwaitingCapacity(write: suspend () -> Unit): Deferred<Unit>? {
        val completion = CompletableDeferred<Unit>()
        return try {
            tasks.send(Task(write, completion))
            completion
        } catch (_: kotlinx.coroutines.channels.ClosedSendChannelException) {
            null
        }
    }

    suspend fun consume(onFailure: (Throwable) -> Unit) {
        try {
            for (task in tasks) {
                try {
                    task.write()
                    task.completion.complete(Unit)
                } catch (failure: Throwable) {
                    task.completion.completeExceptionally(failure)
                    // A task's own timeout/cancellation is a failed write, not cancellation of
                    // the service consumer. Genuine service cancellation still stops draining.
                    currentCoroutineContext().ensureActive()
                    onFailure(failure)
                }
            }
        } finally {
            tasks.close()
            while (true) {
                val pending = tasks.tryReceive().getOrNull() ?: break
                pending.completion.completeExceptionally(CancellationException("Game task consumer stopped"))
            }
        }
    }
}
