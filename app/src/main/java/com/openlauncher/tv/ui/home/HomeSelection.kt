package com.openlauncher.tv.ui.home

/** Input already follows Room's weight/label order. Keep that order within each group. */
internal fun <T> selectHome(rows: List<T>, limit: Int, isUserApp: (T) -> Boolean): List<T> {
    require(limit > 0)
    val selected = ArrayList<T>(limit)
    val system = ArrayList<T>(limit)
    for (row in rows) {
        if (isUserApp(row)) {
            selected.add(row)
            if (selected.size == limit) return selected
        } else if (system.size < limit) {
            system.add(row)
        }
    }
    selected.addAll(system.take(limit - selected.size))
    return selected
}
