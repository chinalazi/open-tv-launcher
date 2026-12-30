package com.openlauncher.tv.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeFocusNavigatorTest {
    private val navigator = HomeFocusNavigator(
        railCount = 4,
        gridCount = 8,
        columns = 3,
        emptyGridRailIndex = 1
    )

    @Test
    fun railBoundariesStayOnScreenAndEnterLastGridPosition() {
        val first = HomeFocusState(HomeZone.RAIL, railIndex = 0, gridIndex = 7)

        val up = navigator.move(first, HomeDirection.UP)
        assertFalse(up.moved)
        assertEquals(0, up.state.railIndex)

        val right = navigator.move(first, HomeDirection.RIGHT)
        assertTrue(right.moved)
        assertEquals(HomeZone.GRID, right.state.zone)
        assertEquals(7, right.state.gridIndex)
    }

    @Test
    fun gridMovesAcrossRowsAndClampsIntoShortLastRow() {
        val secondRowFirst = HomeFocusState(HomeZone.GRID, railIndex = 2, gridIndex = 3)

        val right = navigator.move(secondRowFirst, HomeDirection.RIGHT)
        assertEquals(4, right.state.gridIndex)

        val down = navigator.move(
            HomeFocusState(HomeZone.GRID, railIndex = 2, gridIndex = 3),
            HomeDirection.DOWN
        )
        assertEquals(6, down.state.gridIndex)

        val upFromShortRow = navigator.move(
            HomeFocusState(HomeZone.GRID, railIndex = 2, gridIndex = 7),
            HomeDirection.UP
        )
        assertEquals(4, upFromShortRow.state.gridIndex)
        assertEquals(HomeZone.GRID, upFromShortRow.state.zone)
    }

    @Test
    fun bordersConsumeWithoutLosingFocus() {
        val bottomRight = HomeFocusState(HomeZone.GRID, railIndex = 2, gridIndex = 7)

        val down = navigator.move(bottomRight, HomeDirection.DOWN)
        val right = navigator.move(bottomRight, HomeDirection.RIGHT)

        assertFalse(down.moved)
        assertEquals(bottomRight, down.state)
        assertFalse(right.moved)
        assertEquals(bottomRight, right.state)
    }

    @Test
    fun leftAndTopReturnToRememberedRailItem() {
        val secondRowFirst = HomeFocusState(HomeZone.GRID, railIndex = 3, gridIndex = 3)
        val left = navigator.move(secondRowFirst, HomeDirection.LEFT)
        val up = navigator.move(
            HomeFocusState(HomeZone.GRID, railIndex = 2, gridIndex = 1),
            HomeDirection.UP
        )

        assertEquals(HomeZone.RAIL, left.state.zone)
        assertEquals(3, left.state.railIndex)
        assertEquals(HomeZone.RAIL, up.state.zone)
        assertEquals(2, up.state.railIndex)
    }

    @Test
    fun emptyGridRedirectsRightToAllApps() {
        val empty = HomeFocusNavigator(4, 0, 3, emptyGridRailIndex = 1)
        val result = empty.move(
            HomeFocusState(HomeZone.RAIL, railIndex = 0, gridIndex = 9),
            HomeDirection.RIGHT
        )

        assertEquals(HomeZone.RAIL, result.state.zone)
        assertEquals(1, result.state.railIndex)
        assertEquals(0, result.state.gridIndex)
    }

    @Test
    fun backLeavesGridForRailAndIsConsumedOnRail() {
        val fromGrid = navigator.back(
            HomeFocusState(HomeZone.GRID, railIndex = 2, gridIndex = 5)
        )
        val fromRail = navigator.back(
            HomeFocusState(HomeZone.RAIL, railIndex = 2, gridIndex = 5)
        )

        assertTrue(fromGrid.moved)
        assertEquals(HomeZone.RAIL, fromGrid.state.zone)
        assertEquals(2, fromGrid.state.railIndex)
        assertEquals(5, fromGrid.state.gridIndex)
        assertFalse(fromRail.moved)
        assertEquals(fromRail.state, navigator.normalize(fromRail.state))
    }

    @Test
    fun roomRefreshRestoresSameComponentNotOldIndex() {
        val keys = listOf("a/.A", "b/.B", "c/.C")

        assertEquals(1, reconcileGridIndex(keys, "b/.B", fallbackIndex = 2))
        assertEquals(2, reconcileGridIndex(keys, "removed/.X", fallbackIndex = 2))
        assertEquals(0, reconcileGridIndex(emptyList(), "b/.B", fallbackIndex = 8))
    }

    @Test
    fun everyArrowKeyProducesOnlyValidNormalizedStates() {
        val states = buildList {
            for (railIndex in 0..3) add(HomeFocusState(HomeZone.RAIL, railIndex, 7))
            for (gridIndex in 0..7) add(HomeFocusState(HomeZone.GRID, 3, gridIndex))
        }

        states.forEach { state ->
            HomeDirection.values().forEach { direction ->
                val result = navigator.move(state, direction)
                assertEquals(result.state, navigator.normalize(result.state))
                assertTrue(result.state.railIndex in 0..3)
                assertTrue(result.state.gridIndex in 0..7)
                assertEquals(result.state != state, result.moved)
            }
        }
    }

    @Test
    fun arrowGraphReachesEveryGridTileAndRailEntry() {
        val start = HomeFocusState(HomeZone.RAIL, railIndex = 0, gridIndex = 0)
        val pending = ArrayDeque(listOf(start))
        val reached = mutableSetOf(start)
        while (pending.isNotEmpty()) {
            val state = pending.removeFirst()
            HomeDirection.values().forEach { direction ->
                val next = navigator.move(state, direction).state
                if (reached.add(next)) pending.addLast(next)
            }
        }

        (0..7).forEach { gridIndex ->
            assertTrue(
                "grid $gridIndex is unreachable",
                HomeFocusState(HomeZone.GRID, railIndex = 0, gridIndex = gridIndex) in reached
            )
        }
        (0..3).forEach { railIndex ->
            assertTrue(
                "rail $railIndex is unreachable",
                HomeFocusState(HomeZone.RAIL, railIndex = railIndex, gridIndex = 0) in reached
            )
        }
    }

    @Test
    fun adaptiveWidthIncludesFocusAndCanGrowAgain() {
        for (columns in 1..6) {
            for (width in listOf(608, 1216, 1920)) {
                val cell = fitCellWidth(width, columns, 380)
                assertEquals(true, columns * cell + cell * 0.05 + 2 <= width)
            }
        }
        assertEquals(299, fitCellWidth(1216, 4, 340))
        assertEquals(200, fitCellWidth(1216, 6, 276))
        assertEquals(276, fitCellWidth(1920, 6, 276))
    }
}
