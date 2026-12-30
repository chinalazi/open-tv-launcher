package com.openlauncher.tv.ui.home

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.lifecycleScope
import com.openlauncher.tv.R
import com.openlauncher.tv.app.LauncherApplication
import com.openlauncher.tv.data.local.AppItemEntity
import com.openlauncher.tv.data.local.CategoryEntity
import com.openlauncher.tv.databinding.ActivityMainBinding
import com.openlauncher.tv.ui.allapps.AllAppsActivity
import com.openlauncher.tv.ui.settings.CategoryManagerActivity
import com.openlauncher.tv.ui.settings.SettingsActivity
import com.openlauncher.tv.ui.settings.SystemSettingsLauncher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** TV home screen with deterministic D-pad routing between a persistent rail and app grid. */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val launcherApp: LauncherApplication get() = application as LauncherApplication

    private lateinit var focusStore: HomeFocusStore
    private var focusState = HomeFocusState()
    private var focusNavigator: HomeFocusNavigator? = null
    private var rememberedGridKey: String? = null
    private var hasLoadedData = false

    private var items: List<TileItem.App> = emptyList()
    private val tiles = HashMap<String, AppTileView>()
    private val boundItems = HashMap<String, TileItem.App>()
    private var renderedKeys = emptyList<String>()
    private var renderedSpec: GridSpec? = null

    private lateinit var railViews: List<View>
    private val statusHandler = Handler(Looper.getMainLooper())
    private var ticker: Runnable? = null

    private val dateFormat = SimpleDateFormat("M月d日", Locale.CHINA)
    private val weekFormat = SimpleDateFormat("EEEE", Locale.CHINA)
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.CHINA)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        launcherApp.markStartup("home-create")
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        launcherApp.markStartup("home-inflated")
        binding.root.doOnPreDraw { binding.root.post { launcherApp.markStartup("home-first-frame") } }

        focusStore = HomeFocusStore(this)
        focusState = focusStore.load()
        rememberedGridKey = focusStore.rememberedGridKey()
        focusNavigator = HomeFocusNavigator(
            railCount = railLabels.size,
            gridCount = 0,
            columns = COLUMNS,
            emptyGridRailIndex = HomeFocusStore.ALL_APPS_RAIL_INDEX
        )
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val navigator = focusNavigator ?: return
                applyNavigation(navigator.back(focusState).state)
            }
        })

        setupNavigation()
        observeData()
        updateFocusSummary()
    }

    override fun onResume() {
        super.onResume()
        AppTime.load(this)
        startTicker()
        updateClock()
        if (hasLoadedData && binding.root.findFocus() == null) {
            focusForState()
        }
        updateFocusSummary()
    }

    override fun onPause() {
        super.onPause()
        persistFocus()
        stopTicker()
    }

    private fun setupNavigation() {
        railViews = listOf(
            binding.btnNetwork,
            binding.btnCategories,
            binding.btnAllApps,
            binding.btnSettings
        )
        railViews.forEachIndexed { index, view ->
            view.setOnFocusChangeListener { _, focused ->
                if (focused && hasLoadedData && !rebuildingGrid) {
                    updateFocusState(
                        focusState.copy(zone = HomeZone.RAIL, railIndex = index)
                    )
                }
            }
            view.setOnKeyListener { _, keyCode, event ->
                handleDirectionKey(view, keyCode, event)
            }
        }
        binding.btnNetwork.setOnClickListener {
            openSystem(SystemSettingsLauncher.Target.WIFI)
        }
        binding.btnCategories.setOnClickListener {
            startActivity(Intent(this, CategoryManagerActivity::class.java))
        }
        binding.btnAllApps.setOnClickListener {
            startActivity(Intent(this, AllAppsActivity::class.java))
        }
        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
    }

    private fun openSystem(target: SystemSettingsLauncher.Target) {
        if (!SystemSettingsLauncher.open(this, target)) {
            toast("这台电视没有提供该设置入口")
        }
    }

    private fun observeData() {
        lifecycleScope.launch {
            val dao = withContext(Dispatchers.IO) { launcherApp.database.launcherDao() }
            dao.getAllVisibleAppsFlow()
                .map { rows ->
                    val flags = HashMap<String, Boolean>()
                    selectHome(rows, HOME_SLOTS) { row ->
                        flags.getOrPut(row.packageName) { isThirdParty(row.packageName) }
                    }.map { TileItem.App(it) }
                }
                .flowOn(Dispatchers.IO)
                .distinctUntilChanged()
                .collect { render(it) }
        }
    }

    private var rebuildingGrid = false

    private fun render(next: List<TileItem.App>) {
        val grid = binding.appGrid
        val firstPass = !hasLoadedData
        if (firstPass) launcherApp.markStartup("room-selection-ready")
        val focusWasInGrid = grid.hasFocus()
        val keys = next.map { appKey(it.entity) }
        val restoredIndex = reconcileGridIndex(
            keys,
            rememberedGridKey,
            focusState.gridIndex
        )
        val spec = gridSpec(next.size)

        items = next
        hasLoadedData = true
        if (keys.isNotEmpty()) rememberedGridKey = keys[restoredIndex]
        binding.appCount.text = "${next.size} 个应用"
        binding.emptyState.visibility = if (next.isEmpty()) View.VISIBLE else View.GONE

        grid.columns = spec.columns
        grid.preferredCellWidth = dp(spec.itemWidthDp)
        grid.rowGap = dp(12)
        rebuildingGrid = true
        try {
            renderTiles(next, keys, spec)
        } finally {
            rebuildingGrid = false
        }

        focusNavigator = HomeFocusNavigator(
            railCount = railViews.size,
            gridCount = next.size,
            columns = spec.columns,
            emptyGridRailIndex = HomeFocusStore.ALL_APPS_RAIL_INDEX
        ).also { navigator ->
            focusState = navigator.normalize(
                focusState.copy(gridIndex = restoredIndex)
            )
        }
        updateFocusSummary()

        if (next.isEmpty()) {
            if (binding.root.findFocus() == null || focusWasInGrid || firstPass) {
                binding.root.post { focusRail(focusState.railIndex) }
            }
        } else if (firstPass) {
            binding.root.post { focusForState() }
        } else if (focusWasInGrid) {
            grid.post { focusGrid(focusState.gridIndex) }
        }
        if (firstPass) grid.doOnPreDraw {
            grid.post {
                launcherApp.markStartup("grid-first-frame")
                launcherApp.gridPresented()
            }
        }
    }

    /**
     * Views are retained for unchanged keys and only rebound when their Room row changed.
     * At most twelve tiles exist, so a structural reorder can be handled without an adapter.
     */
    private fun renderTiles(
        next: List<TileItem.App>,
        keys: List<String>,
        spec: GridSpec
    ) {
        val grid = binding.appGrid
        val previousSpec = renderedSpec
        val tileSizeChanged = previousSpec?.tileDp != spec.tileDp
        val structureChanged = keys != renderedKeys || previousSpec != spec
        if (tileSizeChanged) {
            tiles.clear()
            boundItems.clear()
        }
        if (structureChanged) {
            grid.removeAllViews()
            keys.forEach { key ->
                val tile = tiles.getOrPut(key) { makeTile(key, spec) }
                (tile.parent as? ViewGroup)?.removeView(tile)
                grid.addView(tile)
            }
            tiles.keys.retainAll(keys.toSet())
            boundItems.keys.retainAll(keys.toSet())
            renderedKeys = keys
            renderedSpec = spec
        }
        next.forEachIndexed { index, item ->
            val key = keys[index]
            if (boundItems[key] != item) {
                tiles.getValue(key).bindApp(item.entity)
                boundItems[key] = item
            }
        }
    }

    private fun makeTile(key: String, spec: GridSpec): AppTileView {
        val tile = AppTileView(this, sizeDp = spec.tileDp)
        tile.tag = key
        tile.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        tile.setOnClickListener {
            items.firstOrNull { appKey(it.entity) == key }?.let(::onTileClicked)
        }
        var longClickHandled = false
        tile.setOnLongClickListener {
            longClickHandled = true
            items.firstOrNull { appKey(it.entity) == key }?.let(::onTileLongClicked)
            true
        }
        tile.focusChanged = { focused -> if (focused) onGridFocused(key) }
        tile.setOnKeyListener { view, keyCode, event ->
            // Some remotes send FLAG_LONG_PRESS before View's timeout callback.
            if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    longClickHandled = false
                }
                if (event.action == KeyEvent.ACTION_DOWN && event.isLongPress && !longClickHandled) {
                    view.cancelLongPress()
                    view.isPressed = false
                    view.performLongClick()
                }
                longClickHandled
            } else {
                handleDirectionKey(view, keyCode, event)
            }
        }
        return tile
    }

    private fun handleDirectionKey(view: View, keyCode: Int, event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false
        val direction = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> HomeDirection.UP
            KeyEvent.KEYCODE_DPAD_DOWN -> HomeDirection.DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> HomeDirection.LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> HomeDirection.RIGHT
            else -> return false
        }
        val navigator = focusNavigator ?: return true
        val result = navigator.move(currentStateFor(view), direction)
        applyNavigation(result.state)
        return true
    }

    private fun currentStateFor(view: View): HomeFocusState {
        val railIndex = railViews.indexOf(view)
        return if (railIndex >= 0) {
            focusState.copy(zone = HomeZone.RAIL, railIndex = railIndex)
        } else {
            val key = view.tag as? String
            val index = key?.let { items.indexOfFirst { it.entity.let(::appKey) == key } } ?: -1
            if (index >= 0) focusState.copy(zone = HomeZone.GRID, gridIndex = index) else focusState
        }
    }

    private fun applyNavigation(next: HomeFocusState) {
        focusState = next
        updateFocusSummary()
        rememberCurrentGridKey()
        persistFocus()
        when (next.zone) {
            HomeZone.RAIL -> focusRail(next.railIndex)
            HomeZone.GRID -> focusGrid(next.gridIndex)
        }
    }

    private fun onGridFocused(key: String) {
        val index = items.indexOfFirst { appKey(it.entity) == key }
        if (index < 0) return
        rememberedGridKey = key
        updateFocusState(focusState.copy(zone = HomeZone.GRID, gridIndex = index))
    }

    private fun updateFocusState(next: HomeFocusState) {
        focusState = next
        rememberCurrentGridKey()
        updateFocusSummary()
        persistFocus()
    }

    private fun focusForState() {
        if (focusState.zone == HomeZone.GRID && items.isNotEmpty()) {
            focusGrid(focusState.gridIndex)
        } else {
            focusRail(focusState.railIndex)
        }
    }

    private fun focusRail(index: Int) {
        val safe = index.coerceIn(0, railViews.lastIndex)
        railViews[safe].requestFocus()
    }

    private fun focusGrid(position: Int) {
        if (items.isEmpty()) return
        val safe = position.coerceIn(0, items.lastIndex)
        binding.appGrid.getChildAt(safe)?.requestFocus()
    }

    private fun updateFocusSummary() {
        if (focusState.zone == HomeZone.GRID && items.isNotEmpty()) {
            val safe = focusState.gridIndex.coerceIn(0, items.lastIndex)
            binding.focusSummaryTitle.text = items[safe].entity.label
            binding.focusSummaryMeta.text = "应用 ${safe + 1} / ${items.size}"
        } else {
            val safe = focusState.railIndex.coerceIn(0, railLabels.lastIndex)
            binding.focusSummaryTitle.text = railLabels[safe]
            binding.focusSummaryMeta.text = "导航 ${safe + 1} / ${railLabels.size}"
        }
    }

    private fun persistFocus() {
        if (!::focusStore.isInitialized || !hasLoadedData) return
        focusStore.save(focusState, rememberedGridKey)
    }

    private fun rememberCurrentGridKey() {
        items.getOrNull(focusState.gridIndex)?.let { rememberedGridKey = appKey(it.entity) }
    }

    private fun gridSpec(count: Int): GridSpec {
        if (count <= 0) return GridSpec(COLUMNS, 58, 100)
        val rows = if (count <= 6) 1 else 2
        val columns = Math.ceil(count / rows.toDouble()).toInt().coerceIn(1, 6)
        return when (columns) {
            1, 2, 3 -> GridSpec(columns, 68, 196)
            4 -> GridSpec(4, 68, 150)
            5 -> GridSpec(5, 62, 120)
            else -> GridSpec(6, 58, 100)
        }
    }

    private fun isThirdParty(packageName: String): Boolean =
        runCatching {
            val info = packageManager.getApplicationInfo(packageName, 0)
            (info.flags and ApplicationInfo.FLAG_SYSTEM) == 0
        }.getOrDefault(true)

    private fun appKey(entity: AppItemEntity): String =
        "${entity.packageName}/${entity.activityName}"

    private fun onTileClicked(item: TileItem.App) {
        launchApp(item.entity)
    }

    private fun launchApp(entity: AppItemEntity) {
        val intent = Intent().apply {
            component = ComponentName(entity.packageName, entity.activityName)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        }
        if (runCatching { startActivity(intent) }.isFailure) {
            toast("无法启动「${entity.label}」")
        }
    }

    private fun onTileLongClicked(item: TileItem.App) {
        val entity = item.entity
        AlertDialog.Builder(this, R.style.DialogDark)
            .setTitle(entity.label)
            .setItems(arrayOf("移动到其他分类", "在桌面隐藏")) { _, which ->
                when (which) {
                    0 -> lifecycleScope.launch {
                        val categories = launcherApp.database.launcherDao().getAllCategories()
                        if (!isFinishing && !isDestroyed) showMoveDialog(entity, categories)
                    }
                    1 -> hideApp(entity)
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showMoveDialog(entity: AppItemEntity, categories: List<CategoryEntity>) {
        val targets = categories.filter { it.id != entity.categoryId }
        if (targets.isEmpty()) {
            toast("还没有其他分类，可到「设置 → 桌面与分类」新建")
            return
        }
        AlertDialog.Builder(this, R.style.DialogDark)
            .setTitle("移动到")
            .setItems(targets.map { it.name }.toTypedArray()) { _, which ->
                val target = targets[which]
                lifecycleScope.launch {
                    launcherApp.database.launcherDao().setCategory(entity.id, target.id)
                    toast("已移动到「${target.name}」")
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun hideApp(entity: AppItemEntity) {
        lifecycleScope.launch {
            launcherApp.database.launcherDao().setHidden(entity.id, true)
            toast("已隐藏「${entity.label}」")
        }
    }

    private fun startTicker() {
        stopTicker()
        val runnable = object : Runnable {
            override fun run() {
                updateClock()
                statusHandler.postDelayed(this, 2000L)
            }
        }
        ticker = runnable
        statusHandler.postDelayed(runnable, 2000L)
    }

    private fun stopTicker() {
        ticker?.let { statusHandler.removeCallbacks(it) }
        ticker = null
    }

    private fun updateClock() {
        val now = Date(AppTime.now())
        val time = timeFormat.format(now)
        if (binding.clockTime.text != time) binding.clockTime.text = time
        val date = "${dateFormat.format(now)} ${weekFormat.format(now)}"
        if (binding.clockDate.text != date) binding.clockDate.text = date
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            startActivity(Intent(this, SettingsActivity::class.java))
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private data class GridSpec(val columns: Int, val tileDp: Int, val itemWidthDp: Int)

    companion object {
        private const val COLUMNS = 6
        private const val HOME_SLOTS = COLUMNS * 2
        private val railLabels = listOf("网络连接", "分类管理", "全部应用", "设置")
    }
}
