package com.swordfish.lemuroid.app.shared.hub

/** Keeps a cancelled or unmatched key release from becoming a navigation action. */
internal class BackKeyPressTracker {
    private var pressedKeyCode: Int? = null

    fun down(keyCode: Int, repeatCount: Int) {
        if (repeatCount == 0) pressedKeyCode = keyCode
    }

    fun up(keyCode: Int, cancelled: Boolean): Boolean {
        val matches = pressedKeyCode == keyCode
        reset()
        return matches && !cancelled
    }

    fun reset() {
        pressedKeyCode = null
    }
}
