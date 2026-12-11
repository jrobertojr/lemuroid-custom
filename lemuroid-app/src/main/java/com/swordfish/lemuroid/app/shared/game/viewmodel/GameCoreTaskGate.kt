package com.swordfish.lemuroid.app.shared.game.viewmodel

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred

/** All accepted native operations and destruction run in order on the same GL queue. */
internal class GameCoreTaskGate(private val enqueue: (() -> Unit) -> Unit) {
    private val lock = Any()
    private var closed = false

    fun <T> submit(operation: () -> T): Deferred<T> {
        val result = CompletableDeferred<T>()
        synchronized(lock) {
            if (closed) {
                result.completeExceptionally(IllegalStateException("Game core is closing"))
            } else {
                try {
                    enqueue {
                        try { result.complete(operation()) }
                        catch (failure: Throwable) { result.completeExceptionally(failure) }
                    }
                } catch (failure: Throwable) {
                    result.completeExceptionally(failure)
                }
            }
        }
        return result
    }

    fun close(destroy: () -> Unit) {
        synchronized(lock) {
            if (closed) return
            closed = true
            enqueue(destroy)
        }
    }
}
