package org.fossify.messages.activities

import android.os.Bundle
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.messages.R
import org.fossify.messages.daily.DailyTheme

open class SimpleActivity : BaseSimpleActivity() {
    private var dailyThemeSignature: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        val palette = DailyTheme.palette(this)
        DailyTheme.syncConfig(this, palette)
        // The daily skin is the single source of truth for the messages colors.
        // Select its matching dark/light shell ourselves instead of letting
        // Fossify map free-form colors onto its fixed palette themes.
        useDynamicTheme = false
        setTheme(DailyTheme.baseTheme(palette.dark))
        super.onCreate(savedInstanceState)
        DailyTheme.applyWindow(this, palette)
        dailyThemeSignature = DailyTheme.signature(this)
    }

    override fun onResume() {
        super.onResume()
        if (dailyThemeSignature != DailyTheme.signature(this)) {
            DailyTheme.syncConfig(this)
            recreate()
        }
    }

    override fun getAppIconIDs() = arrayListOf(
        R.mipmap.ic_launcher_red,
        R.mipmap.ic_launcher_pink,
        R.mipmap.ic_launcher_purple,
        R.mipmap.ic_launcher_deep_purple,
        R.mipmap.ic_launcher_indigo,
        R.mipmap.ic_launcher_blue,
        R.mipmap.ic_launcher_light_blue,
        R.mipmap.ic_launcher_cyan,
        R.mipmap.ic_launcher_teal,
        R.mipmap.ic_launcher,
        R.mipmap.ic_launcher_light_green,
        R.mipmap.ic_launcher_lime,
        R.mipmap.ic_launcher_yellow,
        R.mipmap.ic_launcher_amber,
        R.mipmap.ic_launcher_orange,
        R.mipmap.ic_launcher_deep_orange,
        R.mipmap.ic_launcher_brown,
        R.mipmap.ic_launcher_blue_grey,
        R.mipmap.ic_launcher_grey_black
    )

    override fun getAppLauncherName() = getString(R.string.app_launcher_name)

    override fun getRepositoryName() = "Messages"
}
