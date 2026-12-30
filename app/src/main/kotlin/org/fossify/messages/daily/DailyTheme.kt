package org.fossify.messages.daily

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import androidx.core.view.WindowInsetsControllerCompat
import org.fossify.messages.extensions.config

/**
 * Shared appearance bridge between the local-only report and the Fossify screens.
 *
 * The report keeps its original `appearance` preferences and Skin model. Fossify's
 * normal theme getters are pointed at the same effective palette so the list,
 * conversation, new-conversation and contact pages use the selected colors.
 */
object DailyTheme {
    fun palette(context: Context): Palette = Skin(context).palette()

    fun signature(context: Context): String {
        val skin = Skin(context)
        return "${skin.revision()}:${if (skin.dark()) "night" else "day"}"
    }

    /**
     * Keep the existing Fossify theme getters working without using a separate
     * appearance preference file. Returns true when persisted values changed.
     */
    fun syncConfig(context: Context, palette: Palette = palette(context)): Boolean {
        val config = context.config
        var changed = false

        // Interactive accents have to stay readable on the page background. In the
        // report skin that role is `accent`; `hero` is a filled card background.
        if (config.textColor != palette.ink) {
            config.textColor = palette.ink
            changed = true
        }
        if (config.backgroundColor != palette.background) {
            config.backgroundColor = palette.background
            changed = true
        }
        if (config.primaryColor != palette.accent) {
            config.primaryColor = palette.accent
            changed = true
        }
        if (config.accentColor != palette.accent) {
            config.accentColor = palette.accent
            changed = true
        }
        if (config.isSystemThemeEnabled) {
            config.isSystemThemeEnabled = false
            changed = true
        }
        return changed
    }

    /** A neutral Material 3 dark/light shell; all visible colors come from the skin. */
    fun baseTheme(dark: Boolean): Int = if (dark) {
        org.fossify.commons.R.style.AppTheme_Base
    } else {
        org.fossify.messages.R.style.AppTheme_DailyLight
    }

    fun applyWindow(activity: Activity, palette: Palette = palette(activity)) {
        activity.window.setBackgroundDrawable(ColorDrawable(palette.background))
        val lightBackground = Palette.light(palette.background) > 0.179
        WindowInsetsControllerCompat(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = lightBackground
            isAppearanceLightNavigationBars = lightBackground
        }
    }

    fun openDaily(context: Context) {
        context.startActivity(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        )
    }

    fun openMessages(context: Context) {
        context.startActivity(
            Intent(context, org.fossify.messages.activities.MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        )
    }
}
