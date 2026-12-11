package com.swordfish.lemuroid.app.shared.game.viewmodel

import java.util.ArrayDeque
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class GameCoreTaskGateTest {
    @Test fun captureAndDestroyExecuteOnTheOwningQueueInOrderEvenAfterClosing() = runBlocking {
        val glEvents = ArrayDeque<() -> Unit>()
        val calls = mutableListOf<String>()
        val gate = GameCoreTaskGate { glEvents.addLast(it) }
        val snapshot = gate.submit { calls.add("capture"); byteArrayOf(1, 2, 3) }
        gate.close { calls.add("destroy") }
        gate.close { fail("destroy must run only once") }
        val lateCapture = gate.submit { fail("must not access a closing core") }
        assertTrue(calls.isEmpty())
        assertFalse(snapshot.isCompleted)
        assertNotNull(runCatching { lateCapture.await() }.exceptionOrNull())
        while (glEvents.isNotEmpty()) glEvents.removeFirst().invoke()
        assertArrayEquals(byteArrayOf(1, 2, 3), snapshot.await())
        assertEquals(listOf("capture", "destroy"), calls)
    }

    @Test fun aFailedCaptureIsReportedWithoutPreventingNativeCleanup() = runBlocking {
        val glEvents = ArrayDeque<() -> Unit>()
        val gate = GameCoreTaskGate { glEvents.addLast(it) }
        val failure = IllegalStateException("serialization failed")
        val snapshot = gate.submit<ByteArray> { throw failure }
        var destroyed = false
        gate.close { destroyed = true }
        while (glEvents.isNotEmpty()) glEvents.removeFirst().invoke()
        val observed = runCatching { snapshot.await() }.exceptionOrNull()!!
        assertEquals(failure.javaClass, observed.javaClass)
        assertEquals(failure.message, observed.message)
        assertTrue(generateSequence(observed) { it.cause }.any { it === failure })
        assertTrue(destroyed)
    }

    @Test fun inabilityToEnqueueIsAnExplicitFailureInsteadOfAnUncompletedWait() = runBlocking {
        val failure = IllegalStateException("GL queue unavailable")
        val gate = GameCoreTaskGate { throw failure }
        val snapshot = gate.submit { byteArrayOf(1) }
        assertTrue(snapshot.isCompleted)
        val observed = runCatching { snapshot.await() }.exceptionOrNull()!!
        assertEquals(failure.javaClass, observed.javaClass)
        assertEquals(failure.message, observed.message)
        assertTrue(generateSequence(observed) { it.cause }.any { it === failure })
    }
}
