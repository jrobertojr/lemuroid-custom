package com.swordfish.lemuroid.app.shared.hub

import org.junit.Assert.*
import org.junit.Test

class MultiplayerUiPolicyTest {
    @Test fun hostAndClientUseTheSameCustomDirectPort() {
        assertEquals(60000, MultiplayerUiPolicy.sessionPort(true, false, 60000, 55435))
        assertEquals(27888, MultiplayerUiPolicy.sessionPort(false, true, 60000, 55435))
        assertEquals(55435, MultiplayerUiPolicy.sessionPort(false, false, 60000, 55435))
    }

    @Test fun invalidPortIsRejectedInsteadOfSilentlyClamped() {
        for (text in listOf("", "0", "-1", "65536", "99999", "abc")) assertNull(text, MultiplayerUiPolicy.directPort(text))
        assertEquals(1, MultiplayerUiPolicy.directPort("1"))
        assertEquals(65535, MultiplayerUiPolicy.directPort("65535"))
    }

    @Test fun refreshPreservesIdentityAndFallsBackToNearestSurvivingRow() {
        assertEquals(2, MultiplayerUiPolicy.restoredSelection(listOf("c", "a", "b"), "b", 1))
        assertEquals(1, MultiplayerUiPolicy.restoredSelection(listOf("c", "a"), "removed", 5))
        assertEquals(0, MultiplayerUiPolicy.restoredSelection(emptyList(), "b", 1))
    }

    @Test fun silenceBecomesUncertaintyOnlyAfterLoginAndGracePeriod() {
        assertFalse(MultiplayerUiPolicy.confirmationOverdue(false, 0, 90_000_000_000))
        assertFalse(MultiplayerUiPolicy.confirmationOverdue(true, 0, 44_999_999_999))
        assertTrue(MultiplayerUiPolicy.confirmationOverdue(true, 0, 45_000_000_000))
        assertFalse(MultiplayerUiPolicy.confirmationOverdue(true, 44_000_000_000, 45_000_000_000))
    }

    @Test fun aReleaseFromAnotherPressCannotActivateAModal() {
        val press = BackKeyPressTracker()
        press.down(96, 0, 100)
        assertFalse(press.up(96, false, 200))
        assertFalse(press.up(96, false, 100))
        press.down(96, 0, 300)
        press.down(96, 1, 300)
        assertTrue(press.up(96, false, 300))
        assertFalse(press.up(96, false, 300))
    }
}
