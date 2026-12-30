package com.openlauncher.tv.ui.home

import kotlin.math.max
import kotlin.math.min

internal enum class HomeZone { RAIL, GRID }

internal enum class HomeDirection { UP, DOWN, LEFT, RIGHT }

internal data class HomeFocusState(
    val zone: HomeZone = HomeZone.RAIL,
    val railIndex: Int = 0,
    val gridIndex: Int = 0
)

internal data class HomeFocusResult(
    val state: HomeFocusState,
    val moved: Boolean
)

/** Deterministic D-pad routing for the two home-screen focus areas. */
internal class HomeFocusNavigator(
    private val railCount: Int,
    private val gridCount: Int,
    private val columns: Int,
    private val emptyGridRailIndex: Int
) {
    init {
        require(railCount > 0)
        require(gridCount >= 0)
        require(columns > 0)
        require(emptyGridRailIndex in 0 until railCount)
    }

    fun move(state: HomeFocusState, direction: HomeDirection): HomeFocusResult {
        val safe = normalize(state)
        val next = when (safe.zone) {
            HomeZone.RAIL -> moveRail(safe, direction)
            HomeZone.GRID -> moveGrid(safe, direction)
        }
        return HomeFocusResult(next, next != safe)
    }

    fun normalize(state: HomeFocusState): HomeFocusState = state.copy(
        railIndex = state.railIndex.coerceIn(0, railCount - 1),
        gridIndex = state.gridIndex.coerceIn(0, max(0, gridCount - 1))
    ).let { safe ->
        if (gridCount == 0 && safe.zone == HomeZone.GRID) {
            safe.copy(zone = HomeZone.RAIL, gridIndex = 0)
        } else {
            safe
        }
    }

    fun back(state: HomeFocusState): HomeFocusResult {
        val safe = normalize(state)
        val next = if (safe.zone == HomeZone.GRID) {
            safe.copy(zone = HomeZone.RAIL)
        } else {
            safe
        }
        return HomeFocusResult(next, next != safe)
    }

    private fun moveRail(state: HomeFocusState, direction: HomeDirection): HomeFocusState = when (direction) {
        HomeDirection.UP -> state.copy(railIndex = (state.railIndex - 1).coerceAtLeast(0))
        HomeDirection.DOWN -> state.copy(railIndex = (state.railIndex + 1).coerceAtMost(railCount - 1))
        HomeDirection.LEFT -> state
        HomeDirection.RIGHT -> if (gridCount == 0) {
            state.copy(railIndex = emptyGridRailIndex)
        } else {
            state.copy(zone = HomeZone.GRID)
        }
    }

    private fun moveGrid(state: HomeFocusState, direction: HomeDirection): HomeFocusState {
        val position = state.gridIndex
        val row = position / columns
        val column = position % columns
        return when (direction) {
            HomeDirection.RIGHT -> {
                val rowEnd = min(gridCount - 1, row * columns + columns - 1)
                if (position < rowEnd) state.copy(gridIndex = position + 1) else state
            }
            HomeDirection.LEFT -> if (column == 0) {
                state.copy(zone = HomeZone.RAIL)
            } else {
                state.copy(gridIndex = position - 1)
            }
            HomeDirection.UP -> if (row == 0) {
                state.copy(zone = HomeZone.RAIL)
            } else {
                val previousRowEnd = row * columns - 1
                state.copy(gridIndex = min(previousRowEnd, position - columns))
            }
            HomeDirection.DOWN -> {
                val nextPosition = position + columns
                if (nextPosition < gridCount) {
                    state.copy(gridIndex = nextPosition)
                } else {
                    state
                }
            }
        }
    }
}

/** Keeps selection on the same app component when Room publishes a reordered list. */
internal fun reconcileGridIndex(
    nextKeys: List<String>,
    rememberedKey: String?,
    fallbackIndex: Int
): Int {
    val exact = rememberedKey?.let(nextKeys::indexOf) ?: -1
    return if (exact >= 0) exact else fallbackIndex.coerceIn(0, max(0, nextKeys.lastIndex))
}
