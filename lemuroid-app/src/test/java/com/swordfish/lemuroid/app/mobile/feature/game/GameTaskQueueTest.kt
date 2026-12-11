package com.swordfish.lemuroid.app.mobile.feature.game

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class GameTaskQueueTest {
    @Test fun admissionDoesNotReportPersistenceBeforeTheWriteCompletes() = runBlocking {
        val queue = GameTaskQueue(1)
        val releaseWrite = CompletableDeferred<Unit>()
        val entered = CompletableDeferred<Unit>()
        val completion = queue.submit { entered.complete(Unit); releaseWrite.await() }!!
        val consumer = launch { queue.consume { throw AssertionError(it) } }
        withTimeout(2_000) { entered.await() }
        assertFalse(completion.isCompleted)
        releaseWrite.complete(Unit)
        withTimeout(2_000) { completion.await() }
        queue.finish()
        consumer.join()
    }

    @Test fun aWriteFailureReachesItsCallerAndDoesNotDiscardTheNextSave() = runBlocking {
        val queue = GameTaskQueue(2)
        val failure = IOException("storage full")
        val first = queue.submit { throw failure }!!
        var secondWritten = false
        val second = queue.submit { secondWritten = true }!!
        val errors = mutableListOf<Throwable>()
        queue.finish()
        queue.consume { errors.add(it) }
        val observed = runCatching { first.await() }.exceptionOrNull()!!
        assertEquals(failure.javaClass, observed.javaClass)
        assertEquals(failure.message, observed.message)
        assertTrue(generateSequence(observed) { it.cause }.any { it === failure })
        second.await()
        assertTrue(secondWritten)
        assertEquals(listOf(failure), errors)
    }

    @Test fun closingAFullQueueDrainsEverythingWithoutNeedingASentinelSlot() = runBlocking {
        val queue = GameTaskQueue(64)
        val written = mutableListOf<Int>()
        val confirmations = (0 until 64).map { n -> queue.submit { written.add(n); Unit }!! }
        assertNull(queue.submit { fail("must not accept a 65th queued task") })
        queue.finish()
        queue.finish()
        assertNull(queue.submit { fail("must not accept after closing") })
        withTimeout(2_000) { queue.consume { throw AssertionError(it) } }
        confirmations.forEach { it.await() }
        assertEquals((0 until 64).toList(), written)
    }

    @Test fun aFullQueueSuspendsTheFinalWriteWithoutRunningItOutOfOrder() = runBlocking {
        val queue = GameTaskQueue(1)
        val written = mutableListOf<String>()
        queue.submit { written.add("older"); Unit }
        val finalAdmission = async(start = CoroutineStart.UNDISPATCHED) {
            queue.submitAwaitingCapacity { written.add("final"); Unit }!!
        }
        assertFalse(finalAdmission.isCompleted)
        val consumer = launch { queue.consume { throw AssertionError(it) } }
        val finalCompletion = withTimeout(2_000) { finalAdmission.await() }
        queue.finish()
        finalCompletion.await()
        consumer.join()
        assertEquals(listOf("older", "final"), written)
    }

    @Test fun taskTimeoutDoesNotCancelTheServiceConsumer() = runBlocking {
        val queue = GameTaskQueue(2)
        val timedOut = queue.submit { withTimeout(1) { awaitCancellation() } }!!
        var laterWrite = false
        val next = queue.submit { laterWrite = true }!!
        queue.finish()
        var failures = 0
        queue.consume { failures++ }
        assertNotNull(runCatching { timedOut.await() }.exceptionOrNull())
        next.await()
        assertTrue(laterWrite)
        assertEquals(1, failures)
    }

    @Test fun stoppingTheConsumerCompletesPendingConfirmationsAsFailures() = runBlocking {
        val queue = GameTaskQueue(2)
        val started = CompletableDeferred<Unit>()
        val running = queue.submit { started.complete(Unit); awaitCancellation() }!!
        val pending = queue.submit { fail("cancelled pending write must not run") }!!
        val consumer = launch { queue.consume { } }
        started.await()
        consumer.cancelAndJoin()
        assertTrue(running.isCompleted)
        assertTrue(pending.isCompleted)
        assertNotNull(runCatching { pending.await() }.exceptionOrNull())
    }
}
