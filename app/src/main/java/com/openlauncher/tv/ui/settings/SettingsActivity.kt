package com.openlauncher.tv.ui.settings

import android.bluetooth.BluetoothAdapter
import android.content.Context
import com.openlauncher.tv.ui.bindYunwanHeader
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.openlauncher.tv.BuildConfig
import com.openlauncher.tv.R
import com.openlauncher.tv.app.LauncherApplication
import com.openlauncher.tv.databinding.ActivitySettingsBinding
import com.openlauncher.tv.databinding.ViewSettingsRowBinding
import com.openlauncher.tv.ui.home.AppTime
import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * 极简设置：一列行，点进去是系统对应的细分页。
 *
 * 为什么不用系统那个设置主页：`com.xiaomi.mitv.settings/.entry.MainActivity`
 * 自己在主线程每 500ms 轮询 `getService()`，实测十几秒才绘制；
 * 这里每一行都直达细分页面（Wi-Fi 420ms、账号 467ms），入口感受完全不同。
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private var firstRow: View? = null

    /** 「日期与时间」行右侧的时间，onResume 时刷新。 */
    private var timeRowValue: TextView? = null

    private val timeFormat = SimpleDateFormat("HH:mm", Locale.CHINA)

    private val launcherApp: LauncherApplication get() = application as LauncherApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        bindYunwanHeader()

        binding.tvSettingsSub.text = "${Build.MODEL} · Android ${Build.VERSION.RELEASE}"
        binding.tvVersion.text =
            "OpenTV Launcher ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · MIT"

        // 先把手动偏移读进来，行右侧的时间才是桌面真正显示的那个
        AppTime.load(this)
        buildRows()

        // 遥控器过来就能直接按方向键
        firstRow?.post { firstRow?.requestFocus() }
    }

    override fun onResume() {
        super.onResume()
        // 从「日期与时间」页回来时把右侧时间刷新成最新值
        AppTime.load(this)
        timeRowValue?.text = timeText()
    }

    private fun timeText(): String {
        val base = timeFormat.format(Date(AppTime.now()))
        return if (AppTime.offset() == 0L) base else "$base（阿里校时）"
    }

    private fun buildRows() {
        addRow(R.drawable.ic_wifi, "Wi-Fi 与网络", networkText()) {
            openSystem(SystemSettingsLauncher.Target.WIFI)
        }
        addRow(R.drawable.ic_bt, "蓝牙与遥控器", bluetoothText()) {
            openSystem(SystemSettingsLauncher.Target.BLUETOOTH)
        }
        val display = Intent(android.provider.Settings.ACTION_DISPLAY_SETTINGS)
        val sound = Intent(android.provider.Settings.ACTION_SOUND_SETTINGS)
        val hasDisplay = display.resolveActivity(packageManager) != null
        val hasSound = sound.resolveActivity(packageManager) != null
        val audio = getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        val volumeOnly = !hasDisplay && !hasSound
        val unavailable = volumeOnly && audio.isVolumeFixed
        val hint = when {
            unavailable -> "固件不支持"
            volumeOnly -> "仅系统音量"
            !hasDisplay -> "仅声音"
            !hasSound -> "仅画面"
            else -> ""
        }
        val displayRow = addRow(R.drawable.ic_display, "画面与声音", hint) {
            if (hasDisplay && hasSound) {
                androidx.appcompat.app.AlertDialog.Builder(this)
                    .setItems(arrayOf("画面设置", "声音设置")) { _, index ->
                        val intent = if (index == 0) display else sound
                        runCatching { startActivity(intent) }.onFailure { showVolume(audio) }
                    }.show()
            } else if (volumeOnly || !SystemSettingsLauncher.open(this, SystemSettingsLauncher.Target.DISPLAY)) {
                showVolume(audio)
            }
        }
        if (unavailable) {
            (displayRow.parent as View).apply {
                setOnClickListener(null)
                isClickable = false
                isFocusable = false
                isEnabled = false
                alpha = 0.65f
            }
        }
        // 系统没有「日期与时间」页面（DATE_SETTINGS 解析不到、通用设置页会卡住），只能用自建页
        timeRowValue = addRow(R.drawable.ic_clock, "日期与时间", timeText()) {
            startActivity(Intent(this, TimeSettingsActivity::class.java))
        }
        val appsValue = addRow(R.drawable.ic_apps, "应用管理", "…") {
            if (!SystemSettingsLauncher.open(this, SystemSettingsLauncher.Target.APPS)) {
                startActivity(Intent(this, com.openlauncher.tv.ui.allapps.AllAppsActivity::class.java))
            }
        }
        addRow(R.drawable.ic_desktop, "桌面与分类", "") {
            startActivity(Intent(this, CategoryManagerActivity::class.java))
        }
        addRow(R.drawable.ic_shield, "账号与安全", "") {
            openSystem(SystemSettingsLauncher.Target.ACCOUNT)
        }
        addRow(R.drawable.ic_info, "关于本机", Build.MODEL) {
            openSystem(SystemSettingsLauncher.Target.ABOUT)
        }
        // 系统设置主页是这台机器上最慢的入口（十几秒才绘制），先把预期说清楚
        addRow(R.drawable.ic_gear, "系统设置", "") {
            Toast.makeText(this, "正在打开系统设置主页，可能要十几秒…", Toast.LENGTH_LONG).show()
            openSystem(SystemSettingsLauncher.Target.ROOT, watchdogMs = 14_000L)
        }

        lifecycleScope.launch {
            val count = runCatching {
                launcherApp.database.launcherDao().getAllVisibleAppsFlow().first().size
            }.getOrDefault(0)
            appsValue.text = "$count 个应用"
        }
    }

    private fun addRow(
        @DrawableRes iconRes: Int,
        title: String,
        value: String,
        onClick: () -> Unit
    ): TextView {
        val row = ViewSettingsRowBinding.inflate(layoutInflater, binding.settingsList, false)
        row.rowIcon.setImageResource(iconRes)
        row.rowTitle.text = title
        row.rowValue.text = value
        row.rowBody.setOnClickListener { onClick() }
        val index = binding.settingsList.childCount
        val params = android.widget.GridLayout.LayoutParams(
            android.widget.GridLayout.spec(index / 2),
            android.widget.GridLayout.spec(index % 2, 1f)
        ).apply {
            width = 0
            height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        }
        binding.settingsList.addView(row.root, params)
        if (firstRow == null) firstRow = row.rowBody
        return row.rowValue
    }

    private fun showVolume(audio: android.media.AudioManager) {
        // Show the native volume panel without changing the current stream level.
        audio.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,
            android.media.AudioManager.ADJUST_SAME, android.media.AudioManager.FLAG_SHOW_UI)
    }

    private fun networkText(): String = runCatching {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val info = cm.activeNetworkInfo
        if (info != null && info.isConnected) {
            if (info.type == ConnectivityManager.TYPE_WIFI) "Wi-Fi 已连接" else "已连接"
        } else {
            "未连接"
        }
    }.getOrDefault("—")

    private fun bluetoothText(): String = runCatching {
        val adapter = BluetoothAdapter.getDefaultAdapter()
        when {
            adapter == null -> "不支持"
            adapter.isEnabled -> "已开启"
            else -> "已关闭"
        }
    }.getOrDefault("—")

    /**
     * 打开系统页面 + 看门狗：小米电视有些设置页会「拉起来了但不绘制」，
     * 超时后如果本页还持有窗口焦点，就直接告诉用户，别让他干等。
     */
    private fun openSystem(target: SystemSettingsLauncher.Target, watchdogMs: Long = 1200L) {
        val started = SystemSettingsLauncher.open(this, target)
        if (!started) {
            Toast.makeText(this, "这台电视没有提供该设置入口", Toast.LENGTH_SHORT).show()
            return
        }
        binding.root.postDelayed({
            if (!isFinishing && hasWindowFocus()) {
                Toast.makeText(
                    this,
                    "系统页面没有响应（该机型固件限制），请换个入口试试",
                    Toast.LENGTH_LONG
                ).show()
            }
        }, watchdogMs)
    }
}
