package com.swordfish.lemuroid.app.shared.hub

import android.opengl.GLSurfaceView
import android.view.KeyEvent
import com.swordfish.lemuroid.app.shared.game.viewmodel.MultiplayerInputRouter
import com.swordfish.lemuroid.app.shared.settings.GameShortcutType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class MultiplayerInputMappingTest {
    @Test
    fun inputRouterSoloPassesThroughAllPorts() {
        assertEquals(
            MultiplayerInputRouter.KeyRouteDecision.LocalOnly(0),
            MultiplayerInputRouter.routeKeyEvent(
                devicePort = 0,
                isNetplayActive = false,
                isPlayingLocally = true,
                localNetplayPort = 0,
                isGameplayKey = true,
            ),
        )
        assertEquals(
            MultiplayerInputRouter.KeyRouteDecision.LocalOnly(1),
            MultiplayerInputRouter.routeKeyEvent(
                devicePort = 1,
                isNetplayActive = false,
                isPlayingLocally = true,
                localNetplayPort = 0,
                isGameplayKey = true,
            ),
        )
        assertEquals(
            MultiplayerInputRouter.KeyRouteDecision.LocalOnly(2),
            MultiplayerInputRouter.routeAxisButtonEvent(
                devicePort = 2,
                isNetplayActive = false,
                isPlayingLocally = true,
                localNetplayPort = 0,
            ),
        )
        assertEquals(
            1,
            MultiplayerInputRouter.resolveMotionTargetPort(
                devicePort = 1,
                isNetplayActive = false,
                isPlayingLocally = true,
                localNetplayPort = 0,
            ),
        )
        assertTrue(MultiplayerInputRouter.shouldAllowShortcut(GameShortcutType.QUICK_LOAD, isNetplayActive = false))
        assertTrue(MultiplayerInputRouter.shouldAllowShortcut(GameShortcutType.TOGGLE_FAST_FORWARD, isNetplayActive = false))
    }

    @Test
    fun inputRouterHostAndClientRoutePostBindingKeyIdenticallyLocallyAndToNetwork() {
        // Simulate A <-> B user binding swap on gamepad port 0
        val bindings =
            mapOf(
                KeyEvent.KEYCODE_BUTTON_A to KeyEvent.KEYCODE_BUTTON_B,
                KeyEvent.KEYCODE_BUTTON_B to KeyEvent.KEYCODE_BUTTON_A,
            )
        val physicalKey = KeyEvent.KEYCODE_BUTTON_A
        val bindKeyCode = bindings[physicalKey] ?: physicalKey
        assertEquals(KeyEvent.KEYCODE_BUTTON_B, bindKeyCode)

        // Host (localNetplayPort = 0) and Client (localNetplayPort = 1) both route post-binding key to LocalAndNetplay
        for (netplayPort in listOf(0, 1)) {
            val localSent = mutableListOf<Pair<Int, Int>>()
            val netSent = mutableListOf<Int>()

            val decision =
                MultiplayerInputRouter.routeKeyEvent(
                    devicePort = 0,
                    isNetplayActive = true,
                    isPlayingLocally = true,
                    localNetplayPort = netplayPort,
                    isGameplayKey = true,
                )
            assertEquals(MultiplayerInputRouter.KeyRouteDecision.LocalAndNetplay(netplayPort), decision)

            if (decision is MultiplayerInputRouter.KeyRouteDecision.LocalAndNetplay) {
                netSent += bindKeyCode
                localSent += bindKeyCode to decision.port
            }
            assertEquals(listOf(KeyEvent.KEYCODE_BUTTON_B), netSent)
            assertEquals(listOf(KeyEvent.KEYCODE_BUTTON_B to netplayPort), localSent)
        }
    }

    @Test
    fun inputRouterIgnoresSecondaryGamepadDuringOnlineNetplay() {
        assertEquals(
            MultiplayerInputRouter.KeyRouteDecision.Drop,
            MultiplayerInputRouter.routeKeyEvent(
                devicePort = 1,
                isNetplayActive = true,
                isPlayingLocally = true,
                localNetplayPort = 0,
                isGameplayKey = true,
            ),
        )
        assertEquals(
            MultiplayerInputRouter.KeyRouteDecision.Drop,
            MultiplayerInputRouter.routeAxisButtonEvent(
                devicePort = 1,
                isNetplayActive = true,
                isPlayingLocally = true,
                localNetplayPort = 1,
            ),
        )
        assertNull(
            MultiplayerInputRouter.resolveMotionTargetPort(
                devicePort = 1,
                isNetplayActive = true,
                isPlayingLocally = true,
                localNetplayPort = 1,
            ),
        )
    }

    @Test
    fun inputRouterSpectatorDropsGameplayKeysAndBlocksDesyncShortcutsWhileAllowingMenu() {
        // Spectator drops gameplay keys, axis buttons, and stick motions
        assertEquals(
            MultiplayerInputRouter.KeyRouteDecision.Drop,
            MultiplayerInputRouter.routeKeyEvent(
                devicePort = 0,
                isNetplayActive = true,
                isPlayingLocally = false,
                localNetplayPort = 1,
                isGameplayKey = true,
            ),
        )
        assertEquals(
            MultiplayerInputRouter.KeyRouteDecision.Drop,
            MultiplayerInputRouter.routeAxisButtonEvent(
                devicePort = 0,
                isNetplayActive = true,
                isPlayingLocally = false,
                localNetplayPort = 1,
            ),
        )
        assertNull(
            MultiplayerInputRouter.resolveMotionTargetPort(
                devicePort = 0,
                isNetplayActive = true,
                isPlayingLocally = false,
                localNetplayPort = 1,
            ),
        )

        // Non-gameplay keys still pass through locally
        assertEquals(
            MultiplayerInputRouter.KeyRouteDecision.LocalOnly(1),
            MultiplayerInputRouter.routeKeyEvent(
                devicePort = 0,
                isNetplayActive = true,
                isPlayingLocally = false,
                localNetplayPort = 1,
                isGameplayKey = false,
            ),
        )

        // Shortcuts during active netplay: MENU allowed; QUICK_LOAD and TOGGLE_FAST_FORWARD blocked
        assertTrue(MultiplayerInputRouter.shouldAllowShortcut(GameShortcutType.MENU, isNetplayActive = true))
        assertTrue(MultiplayerInputRouter.shouldAllowShortcut(GameShortcutType.QUICK_SAVE, isNetplayActive = true))
        assertFalse(MultiplayerInputRouter.shouldAllowShortcut(GameShortcutType.QUICK_LOAD, isNetplayActive = true))
        assertFalse(MultiplayerInputRouter.shouldAllowShortcut(GameShortcutType.TOGGLE_FAST_FORWARD, isNetplayActive = true))
    }

    @Test
    fun stateSyncCoordinatorTimeoutReturnsNullAndCloseReturnsImmediatelyWithoutDeadlock() {
        val startedLatch = CountDownLatch(1)
        val coordinator =
            StateSyncCoordinator(
                serializeBlock = {
                    startedLatch.countDown()
                    try {
                        Thread.sleep(5_000L)
                    } catch (_: InterruptedException) {
                        return@StateSyncCoordinator null
                    }
                    byteArrayOf(1, 2, 3)
                },
                unserializeBlock = { true },
            )
        coordinator.setActive(true)

        // 1. serializeSafely(timeoutMs = 100) times out cleanly returning null
        val startTimeout = System.nanoTime()
        val timedOutResult = coordinator.serializeSafely(timeoutMs = 100L)
        val timeoutElapsedMs = (System.nanoTime() - startTimeout) / 1_000_000L
        assertNull(timedOutResult)
        assertTrue("Timeout took too long: ${timeoutElapsedMs}ms", timeoutElapsedMs < 1_000L)

        // 2. While another serializeBlock is hung/blocking for 5s, close() must return in < 100ms
        val blockingCoordinator =
            StateSyncCoordinator(
                serializeBlock = {
                    startedLatch.countDown()
                    Thread.sleep(5_000L)
                    byteArrayOf(9)
                },
                unserializeBlock = { true },
            )
        val blockStarted = CountDownLatch(1)
        val hungCoordinator =
            StateSyncCoordinator(
                serializeBlock = {
                    blockStarted.countDown()
                    try {
                        Thread.sleep(5_000L)
                    } catch (_: InterruptedException) {
                        // interrupted by close()
                    }
                    byteArrayOf(9)
                },
                unserializeBlock = { true },
            )
        blockingCoordinator.close()
        hungCoordinator.setActive(true)
        val callerThread =
            Thread {
                hungCoordinator.serializeSafely(timeoutMs = 5_000L)
            }.apply {
                isDaemon = true
                start()
            }

        assertTrue("serializeBlock did not start in time", blockStarted.await(2, TimeUnit.SECONDS))
        val closeStart = System.nanoTime()
        hungCoordinator.close()
        val closeElapsedMs = (System.nanoTime() - closeStart) / 1_000_000L
        assertTrue("close() must return immediately (<100ms), took ${closeElapsedMs}ms", closeElapsedMs < 100L)

        callerThread.join(1_000L)
        coordinator.close()
    }

    @Test
    fun netplayFramePacerStallsWithWhenDirtyAndRestoresContinuouslyAndReleaseAlwaysRestores() {
        val modes = CopyOnWriteArrayList<Int>()
        val requestRenderCount = AtomicInteger(0)
        val restoredLatch = CountDownLatch(1)

        val pacer =
            NetplayFramePacer(
                onSetRenderMode = { mode ->
                    modes += mode
                },
                onRequestRender = {
                    requestRenderCount.incrementAndGet()
                    // Restoration changes the mode before requesting a frame. Await the
                    // final callback so assertions cannot race the scheduler between them.
                    restoredLatch.countDown()
                },
            )

        try {
            // requestStall(5) -> 5 * 16ms = 80ms stall
            pacer.requestStall(5)
            assertTrue(modes.isNotEmpty())
            assertEquals(GLSurfaceView.RENDERMODE_WHEN_DIRTY, modes.first())
            assertTrue("FramePacer did not restore RENDERMODE_CONTINUOUSLY", restoredLatch.await(2, TimeUnit.SECONDS))
            assertEquals(GLSurfaceView.RENDERMODE_CONTINUOUSLY, modes.last())
            assertTrue("Expected onRequestRender to be invoked on restore", requestRenderCount.get() >= 1)
        } finally {
            pacer.release()
        }

        // Verify release() always restores RENDERMODE_CONTINUOUSLY even during an active stall
        val releaseModes = CopyOnWriteArrayList<Int>()
        val releaseRenderCount = AtomicInteger(0)
        val pacer2 =
            NetplayFramePacer(
                onSetRenderMode = { releaseModes += it },
                onRequestRender = { releaseRenderCount.incrementAndGet() },
            )
        pacer2.requestStall(15)
        assertEquals(GLSurfaceView.RENDERMODE_WHEN_DIRTY, releaseModes.last())
        pacer2.release()
        assertEquals(GLSurfaceView.RENDERMODE_CONTINUOUSLY, releaseModes.last())
        assertTrue(releaseRenderCount.get() >= 1)
    }
}
