package com.swordfish.lemuroid.app.shared.hub

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackKeyPressTrackerTest {
    @Test
    fun cancelledReleaseDoesNotNavigateOrLeaveAPressLatched() {
        val tracker = BackKeyPressTracker()
        tracker.down(4, 0)
        assertFalse(tracker.up(4, true))
        assertFalse(tracker.up(4, false))
        tracker.down(4, 0)
        assertTrue(tracker.up(4, false))
    }

    @Test
    fun releaseMustMatchThePressedKeyAndCannotBeReused() {
        val tracker = BackKeyPressTracker()
        assertFalse(tracker.up(4, false))
        tracker.down(4, 0)
        assertFalse(tracker.up(97, false))
        assertFalse(tracker.up(4, false))
        tracker.down(97, 0)
        assertTrue(tracker.up(97, false))
        assertFalse(tracker.up(97, false))
    }

    @Test
    fun lostFocusClearsPressAndRepeatDoesNotArmANewAction() {
        val tracker = BackKeyPressTracker()
        tracker.down(4, 0)
        tracker.reset()
        tracker.down(4, 1)
        assertFalse(tracker.up(4, false))
        tracker.down(4, 0)
        tracker.down(4, 1)
        assertTrue(tracker.up(4, false))
    }
}
