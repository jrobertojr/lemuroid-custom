package com.swordfish.lemuroid.app.tv.shared

import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.leanback.widget.BaseGridView

/** Keeps the native library cursor in content grids, excluding title/search/header controls. */
internal object TVGridFocusGuard {
    fun handle(root: View, event: KeyEvent): Boolean {
        val direction = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> View.FOCUS_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> View.FOCUS_DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> View.FOCUS_LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> View.FOCUS_RIGHT
            else -> return false
        }
        val focused = root.findFocus()
        if (focused == null || !insideGrid(focused, root)) {
            if (event.action == KeyEvent.ACTION_DOWN) firstGrid(root)?.requestFocus()
            return true
        }
        val next = focused.focusSearch(direction)
        return next == null || !insideGrid(next, root)
    }

    private fun insideGrid(view: View, root: View): Boolean {
        var node: View? = view
        var grid = false
        while (node != null) {
            if (node is BaseGridView) grid = true
            if (node === root) return grid
            node = node.parent as? View
        }
        return false
    }

    private fun firstGrid(view: View): BaseGridView? {
        if (view is BaseGridView) return view
        if (view is ViewGroup) for (index in 0 until view.childCount) {
            firstGrid(view.getChildAt(index))?.let { return it }
        }
        return null
    }
}
