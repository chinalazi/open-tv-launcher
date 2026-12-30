package com.openlauncher.tv.ui

import android.app.Activity
import android.content.Intent
import android.view.View
import com.openlauncher.tv.R
import com.openlauncher.tv.ui.allapps.AllAppsActivity
import com.openlauncher.tv.ui.home.MainActivity
import com.openlauncher.tv.ui.settings.SettingsActivity

internal fun Activity.bindYunwanHeader() {
    listOf(
        R.id.tab_home to MainActivity::class.java,
        R.id.tab_apps to AllAppsActivity::class.java,
        R.id.tab_settings to SettingsActivity::class.java
    ).forEach { (id, destination) ->
        findViewById<View>(id).apply {
            isSelected = destination == this@bindYunwanHeader.javaClass
            setOnClickListener {
                if (!isSelected) {
                    startActivity(Intent(this@bindYunwanHeader, destination)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                    finish()
                }
            }
        }
    }
}
