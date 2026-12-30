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
        // Empty and all-hidden databases need discovery immediately. Other entry points
        // (boot, settings) may never draw Home, so bound the wait.
        requestScan()
        applicationScope.launch(Dispatchers.IO) {
            if (runCatching { database.launcherDao().hasVisibleApps() }.getOrDefault(false)) {
                withTimeoutOrNull(1500) { firstGrid.await() }
            }
            // A package change during a scan schedules one trailing reconciliation.
            for (request in scans) {
                runCatching { appRepository.scanAndSyncInstalledApps() }
            }
        }
    }
}
