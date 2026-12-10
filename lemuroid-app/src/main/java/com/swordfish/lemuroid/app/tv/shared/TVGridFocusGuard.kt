package com.swordfish.lemuroid.app.tv.shared

import android.view.View
import android.view.ViewGroup
import androidx.leanback.widget.BaseGridView

/** Keeps the native library cursor in content grids, excluding title/search/header controls. */
internal object TVGridFocusGuard {
    fun restoreIfOutside(root: View, previous: View?, current: View): Boolean {
        if (insideGrid(current, root)) return false
        if (previous != null && previous.isAttachedToWindow && insideGrid(previous, root) && previous.requestFocus()) return true
        return firstGrid(root)?.requestFocus() == true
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
