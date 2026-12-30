package com.openlauncher.tv.ui.home

import android.content.Context
import android.graphics.drawable.Drawable
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

object AppIconCache {
    private val cache = LruCache<String, Drawable.ConstantState>(80)
    private val permits = Semaphore(2)
    private val generation = MutableStateFlow(0L)
    val changes = generation.asStateFlow()

    @Synchronized
    fun invalidate(packageName: String) {
        cache.remove(packageName)
        generation.value++
    }

    suspend fun load(context: Context, packageName: String, version: Long): Drawable? {
        cache.get(packageName)?.let { return it.newDrawable(context.resources) }
        return permits.withPermit {
            withContext(Dispatchers.IO) {
                val pm = context.packageManager
                val icon = runCatching {
                    val info = pm.getApplicationInfo(packageName, 0)
                    if (info.icon == 0) return@withContext null
                    pm.getResourcesForApplication(info).getDrawableForDensity(
                        info.icon, maxOf(context.resources.displayMetrics.densityDpi, 320), null
                    )
                }.recoverCatching { pm.getApplicationIcon(packageName) }
                    .getOrNull() ?: return@withContext null
                synchronized(this@AppIconCache) {
                    if (generation.value == version) {
                        icon.constantState?.let { cache.put(packageName, it) }
                    }
                }
                icon
            }
        }
    }
}
