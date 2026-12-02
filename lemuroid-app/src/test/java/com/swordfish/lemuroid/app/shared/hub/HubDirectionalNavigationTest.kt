package com.swordfish.lemuroid.app.shared.hub

import com.swordfish.lemuroid.app.shared.hub.HubDirectionalNavigation.Direction
import org.junit.Assert.assertEquals
import org.junit.Test

class HubDirectionalNavigationTest {
    @Test fun horizontalMovementDoesNotJumpAcrossRows() {
        assertEquals(2, HubDirectionalNavigation.move(2, 9, 3, Direction.RIGHT))
        assertEquals(3, HubDirectionalNavigation.move(3, 9, 3, Direction.LEFT))
        assertEquals(1, HubDirectionalNavigation.move(2, 9, 3, Direction.LEFT))
        assertEquals(4, HubDirectionalNavigation.move(3, 9, 3, Direction.RIGHT))
    }

    @Test fun verticalMovementKeepsColumnAndStopsAtEdges() {
        assertEquals(1, HubDirectionalNavigation.move(1, 9, 3, Direction.UP))
        assertEquals(4, HubDirectionalNavigation.move(1, 9, 3, Direction.DOWN))
        assertEquals(1, HubDirectionalNavigation.move(4, 9, 3, Direction.UP))
        assertEquals(7, HubDirectionalNavigation.move(7, 9, 3, Direction.DOWN))
    }

    @Test fun incompleteLastRowSelectsNearestExistingTile() {
        assertEquals(6, HubDirectionalNavigation.move(5, 7, 3, Direction.DOWN))
        assertEquals(6, HubDirectionalNavigation.move(6, 7, 3, Direction.RIGHT))
        assertEquals(6, HubDirectionalNavigation.move(6, 7, 3, Direction.DOWN))
    }

    @Test fun portraitReflowUsesVerticalOrderOnly() {
        assertEquals(5, HubDirectionalNavigation.move(4, 9, 1, Direction.DOWN))
        assertEquals(3, HubDirectionalNavigation.move(4, 9, 1, Direction.UP))
        assertEquals(4, HubDirectionalNavigation.move(4, 9, 1, Direction.LEFT))
        assertEquals(4, HubDirectionalNavigation.move(4, 9, 1, Direction.RIGHT))
    }

    @Test fun holdingDirectionNeverCyclesToOppositeEdge() {
        var index = 0
        repeat(30) { index = HubDirectionalNavigation.move(index, 9, 3, Direction.RIGHT) }
        assertEquals(2, index)
        repeat(30) { index = HubDirectionalNavigation.move(index, 9, 3, Direction.DOWN) }
        assertEquals(8, index)
    }

    @Test fun restoredSelectionAndEmptyContentAreSafe() {
        assertEquals(0, HubDirectionalNavigation.move(42, 0, 0, Direction.RIGHT))
        assertEquals(8, HubDirectionalNavigation.move(42, 9, 3, Direction.RIGHT))
        assertEquals(0, HubDirectionalNavigation.move(-1, 9, 3, Direction.UP))
    }
}
