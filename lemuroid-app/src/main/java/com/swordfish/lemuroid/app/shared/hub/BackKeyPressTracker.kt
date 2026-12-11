package com.swordfish.lemuroid.app.shared.hub

/** Keeps a cancelled or unmatched key release from becoming a navigation action. */
internal class BackKeyPressTracker {
    private var pressedKeyCode: Int? = null
    private var pressedDownTime: Long? = null

    fun down(keyCode: Int, repeatCount: Int, downTime: Long? = null) {
        if (repeatCount == 0) {
            pressedKeyCode = keyCode
            pressedDownTime = downTime
        }
    }

    fun up(keyCode: Int, cancelled: Boolean, downTime: Long? = null): Boolean {
        val matches = pressedKeyCode == keyCode &&
            (pressedDownTime == null || pressedDownTime == downTime)
        reset()
        return matches && !cancelled
    }

    fun reset() {
        pressedKeyCode = null
        pressedDownTime = null
    }
}
