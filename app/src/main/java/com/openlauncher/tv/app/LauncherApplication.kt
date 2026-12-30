package com.openlauncher.tv.app

import android.app.Application
import com.openlauncher.tv.data.local.AppDatabase
import com.openlauncher.tv.data.repository.AppRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

class LauncherApplication : Application() {

    private val createdAt = android.os.SystemClock.uptimeMillis()

    fun markStartup(stage: String) {
        android.util.Log.i("OpenTVStartup", "$stage +${android.os.SystemClock.uptimeMillis() - createdAt}ms")
    }

    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val database by lazy { AppDatabase.getDatabase(this) }
    val appRepository by lazy { AppRepository(this, database.launcherDao()) }

    private val firstGrid = CompletableDeferred<Unit>()
    private val scans = Channel<Unit>(Channel.CONFLATED)

    fun gridPresented() {
        firstGrid.complete(Unit)
    }

    fun requestScan() {
        scans.trySend(Unit)
    }

    override fun onCreate() {
        super.onCreate()
        markStartup("application")
        // Empty and all-hidden databases need discovery immediately. Other entry points
        // (boot, settings) may never draw Home, so bound the wait.
        requestScan()
        applicationScope.launch(Dispatchers.IO) {
            if (runCatching { database.launcherDao().hasVisibleApps() }.getOrDefault(false)) {
                withTimeoutOrNull(1500) {
                    firstGrid.await()
                    // Give the cached grid and its first icons time to draw before package scans.
                    kotlinx.coroutines.delay(300)
                }
            }
            // A package change during a scan schedules one trailing reconciliation.
            for (request in scans) {
                runCatching { appRepository.scanAndSyncInstalledApps() }
            }
        }
    }
}
