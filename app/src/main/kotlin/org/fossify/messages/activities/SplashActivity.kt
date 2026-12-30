package org.fossify.messages.activities

import android.content.Intent
import org.fossify.commons.activities.BaseSplashActivity
import org.fossify.messages.daily.MainActivity as DailyReportActivity

class SplashActivity : BaseSplashActivity() {
    override fun initActivity() {
        // A normal launch opens the local read-only report. Messages (and its
        // default-SMS role request) is only entered from the bottom bar.
        startActivity(
            Intent(this, DailyReportActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        )
        finish()
    }
}
