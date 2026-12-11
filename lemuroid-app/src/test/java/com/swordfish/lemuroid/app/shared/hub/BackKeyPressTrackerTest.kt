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
    @Test
    fun olderReleaseCannotConfirmANewerPressOfTheSameButton() {
        val tracker = BackKeyPressTracker()
        tracker.down(96, 0, 100L)
        tracker.down(96, 0, 200L)
        assertFalse(tracker.up(96, false, 100L))
        assertFalse(tracker.up(96, false, 200L))
        tracker.down(96, 0, 300L)
        assertTrue(tracker.up(96, false, 300L))
    }

    @Test
    fun resetAfterModalOrPauseRejectsReleaseEvenWithMatchingTimestamp() {
        val tracker = BackKeyPressTracker()
        tracker.down(97, 0, 100L)
        tracker.reset()
        tracker.down(97, 1, 100L)
        assertFalse(tracker.up(97, false, 100L))
        tracker.down(97, 0, 200L)
        assertTrue(tracker.up(97, false, 200L))
    }
}
