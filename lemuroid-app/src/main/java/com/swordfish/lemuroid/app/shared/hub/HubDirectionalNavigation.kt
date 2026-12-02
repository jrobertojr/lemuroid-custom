package com.swordfish.lemuroid.app.shared.hub

/** Spatial movement for finite dashboard rows/grids. Edges never wrap to a distant item. */
internal object HubDirectionalNavigation {
    enum class Direction { LEFT, RIGHT, UP, DOWN }

    fun move(index: Int, count: Int, columns: Int, direction: Direction): Int {
        if (count <= 0) return 0
        val current = index.coerceIn(0, count - 1)
        val width = columns.coerceAtLeast(1)
        return when (direction) {
            Direction.LEFT -> if (current % width > 0) current - 1 else current
            Direction.RIGHT -> if (current % width < width - 1 && current + 1 < count) current + 1 else current
            Direction.UP -> if (current >= width) current - width else current
            Direction.DOWN -> if (current / width < (count - 1) / width) (current + width).coerceAtMost(count - 1) else current
        }
    }
}
