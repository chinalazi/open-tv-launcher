package com.openlauncher.tv.ui.home

import android.content.Context

/** Small, asynchronous persistence hop used to restore focus after a process restart. */
internal class HomeFocusStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        "home_focus_state",
        Context.MODE_PRIVATE
    )

    fun load(): HomeFocusState {
        val zone = preferences.getString(KEY_ZONE, null)
            ?.let { runCatching { HomeZone.valueOf(it) }.getOrNull() }
            ?: HomeZone.GRID
        return HomeFocusState(
            zone = zone,
            railIndex = preferences.getInt(KEY_RAIL_INDEX, ALL_APPS_RAIL_INDEX),
            gridIndex = preferences.getInt(KEY_GRID_INDEX, 0)
        )
    }

    fun rememberedGridKey(): String? = preferences.getString(KEY_GRID_ITEM, null)

    fun save(state: HomeFocusState, gridKey: String?) {
        preferences.edit()
            .putString(KEY_ZONE, state.zone.name)
            .putInt(KEY_RAIL_INDEX, state.railIndex)
            .putInt(KEY_GRID_INDEX, state.gridIndex)
            .apply {
                if (gridKey == null) remove(KEY_GRID_ITEM) else putString(KEY_GRID_ITEM, gridKey)
            }
            .apply()
    }

    companion object {
        const val ALL_APPS_RAIL_INDEX = 2
        private const val KEY_ZONE = "zone"
        private const val KEY_RAIL_INDEX = "rail_index"
        private const val KEY_GRID_INDEX = "grid_index"
        private const val KEY_GRID_ITEM = "grid_item"
    }
}
