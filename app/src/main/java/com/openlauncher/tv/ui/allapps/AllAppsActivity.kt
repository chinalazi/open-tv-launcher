package com.openlauncher.tv.ui.allapps

import android.content.ComponentName
import com.openlauncher.tv.ui.bindYunwanHeader
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Bundle
import androidx.core.view.doOnNextLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import com.openlauncher.tv.app.LauncherApplication
import com.openlauncher.tv.data.local.AppItemEntity
import com.openlauncher.tv.databinding.ActivityAllAppsBinding
import com.openlauncher.tv.ui.home.TileAdapter
import com.openlauncher.tv.ui.home.TileCallbacks
import com.openlauncher.tv.ui.home.TileItem
import com.openlauncher.tv.ui.settings.SettingsActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 「更多」：桌面上没有直接摆放的应用（主要是系统自带应用）都在这里，
 * 网格布局，遥控器方向键直接走位。
 */
class AllAppsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAllAppsBinding
    private val launcherApp: LauncherApplication get() = application as LauncherApplication
    private val systemCache = HashMap<String, Boolean>()

    private val focusPrefs by lazy { getSharedPreferences("all_apps_focus", MODE_PRIVATE) }
    private var focusedKey: String? = null
    private fun key(app: AppItemEntity) = "${app.packageName}/${app.activityName}"

    override fun onPause() {
        focusedKey?.let { focusPrefs.edit().putString("component", it).apply() }
        super.onPause()
    }

    private val callbacks = TileCallbacks(
        onFocused = { if (it is TileItem.App) focusedKey = key(it.entity) },
        onClicked = { item -> if (item is TileItem.App) launchApp(item.entity) },
        onLongClicked = { item -> if (item is TileItem.App) hideApp(item.entity) }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAllAppsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        bindYunwanHeader()

        binding.gridAllApps.layoutManager = GridLayoutManager(this, MAX_COLUMNS)

        lifecycleScope.launch {
            val (sorted, remembered) = withContext(Dispatchers.IO) {
                val apps = launcherApp.database.launcherDao().getAllVisibleAppsFlow().first()
                apps.sortedWith(compareBy({ isSystem(it.packageName) }, { it.label.lowercase() })) to
                    focusPrefs.getString("component", null)
            }
            binding.tvAllAppsSub.text = "共 ${sorted.size} 个应用"
            val grid = binding.gridAllApps
            val manager = grid.layoutManager as GridLayoutManager
            grid.adapter = TileAdapter(
                sorted.map { TileItem.App(it) }, callbacks, MAX_COLUMNS, TILE_SIZE_DP,
                upNeighborId = com.openlauncher.tv.R.id.tab_apps
            )
            if (sorted.isNotEmpty()) {
                val index = sorted.indexOfFirst { key(it) == remembered }.coerceAtLeast(0)
                manager.scrollToPositionWithOffset(index, 0)
                grid.doOnNextLayout {
                    manager.findViewByPosition(index)?.requestFocus()
                }
            }
        }
    }

    private companion object {
        /** 小米电视「设置」的包名：它的主页入口慢到不可用，见 [launchApp]。 */
        const val MI_SETTINGS = "com.xiaomi.mitv.settings"
        const val TILE_SIZE_DP = 60
        const val MAX_COLUMNS = 4
    }

    private fun isSystem(packageName: String): Boolean = systemCache.getOrPut(packageName) {
        runCatching {
            val info = packageManager.getApplicationInfo(packageName, 0)
            (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
        }.getOrDefault(false)
    }

    private fun launchApp(entity: AppItemEntity) {
        // 小米系统设置的 launcher 入口（.entry.MainActivity）在主线程轮询自家系统服务，
        // 实测十几秒才绘制，用户观感就是"按了没反应"。这里换成我们自己的分类设置页：
        // 秒开，每一类再直达对应的系统细分页（Wi-Fi 420ms、账号 467ms）。
        if (entity.packageName == MI_SETTINGS) {
            startActivity(Intent(this, SettingsActivity::class.java))
            return
        }
        val intent = Intent().apply {
            component = ComponentName(entity.packageName, entity.activityName)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        }
        if (runCatching { startActivity(intent) }.isFailure) {
            Toast.makeText(this, "无法启动「${entity.label}」", Toast.LENGTH_SHORT).show()
        }
    }

    private fun hideApp(entity: AppItemEntity) {
        lifecycleScope.launch {
            launcherApp.database.launcherDao().setHidden(entity.id, true)
            Toast.makeText(this@AllAppsActivity, "已隐藏「${entity.label}」", Toast.LENGTH_SHORT).show()
            finish()
        }
    }
}
