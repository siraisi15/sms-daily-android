package org.fossify.messages.daily

import android.app.NotificationManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.PersistableBundle
import android.os.Handler
import android.os.Looper
import android.provider.Telephony.Sms
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.messages.extensions.conversationsDB
import org.fossify.messages.extensions.messagesDB
import org.fossify.messages.extensions.updateLastConversationMessage

/** Only new inbox inserts are scheduled. No SMS text or sender is persisted in jobs. */
class OtpExpiryService : JobService() {
    companion object {
        private val timer = Handler(Looper.getMainLooper())
        private const val KEY = "otp_expiry_since"
        private fun prefs(context: Context) =
            context.getSharedPreferences("otp_expiry", Context.MODE_PRIVATE)

        @JvmStatic fun enabled(context: Context) = prefs(context).getLong(KEY, 0L) > 0

        @JvmStatic @Synchronized
        fun setEnabled(context: Context, enabled: Boolean) {
            prefs(context).edit().putLong(KEY, if (enabled) System.currentTimeMillis() else 0L).apply()
            if (!enabled) runCatching {
                timer.removeCallbacksAndMessages(null)
                val jobs = context.getSystemService(JobScheduler::class.java) ?: return
                val component = ComponentName(context, OtpExpiryService::class.java)
                jobs.allPendingJobs.filter { it.service == component }.forEach { jobs.cancel(it.id) }
            }
        }

        @Synchronized fun schedule(context: Context, id: Long, thread: Long, date: Long, body: String) {
            val since = prefs(context).getLong(KEY, 0L)
            if (since <= 0 || date < since || id <= 0 || thread <= 0 || !OtpPolicy.eligible(body)) return
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            val jobId = 0x50000000 or (id.toInt() and 0x0fffffff)
            val extras = PersistableBundle().apply {
                putLong("id", id)
                putLong("thread", thread)
                putLong("date", date)
                putLong("since", since)
            }
            val delay = (date + OtpPolicy.DELAY - System.currentTimeMillis()).coerceIn(0L, OtpPolicy.DELAY)
            val job = JobInfo.Builder(jobId, ComponentName(context, OtpExpiryService::class.java))
                .setExtras(extras).setPersisted(true)
                .setMinimumLatency(delay).setOverrideDeadline(delay + 1000L).build()
            // Android can batch jobs. Keep the persisted job as fallback after sleep/process death.
            val app = context.applicationContext
            timer.postDelayed({
                ensureBackgroundThread {
                    runCatching {
                        if (System.currentTimeMillis() - date >= OtpPolicy.DELAY) {
                            app.processExpiry(extras)
                            scheduler.cancel(jobId)
                        }
                    }
                }
            }, delay + 50L)
            scheduler.schedule(job)
        }

        @Synchronized private fun expire(context: Context, extras: PersistableBundle): Boolean {
            val since = prefs(context).getLong(KEY, 0L)
            val id = extras.getLong("id")
            val thread = extras.getLong("thread")
            val date = extras.getLong("date")
            if (since <= 0 || since != extras.getLong("since") || date < since ||
                System.currentTimeMillis() - date < OtpPolicy.DELAY || id <= 0 || thread <= 0 ||
                !InboxDeletion.isDefault(context)) return false
            val sms = SmsInbox.original(context, id)
            if (sms.status != SmsInbox.Status.OK || sms.locked || sms.date != date ||
                !OtpPolicy.eligible(sms.body)) return false
            return InboxDeletion.deleteOne(context, id, thread, date, sms.body)
        }

        private fun Context.processExpiry(data: PersistableBundle) {
            if (!expire(this, data)) return
            val id = data.getLong("id")
            val thread = data.getLong("thread")
            runCatching {
                val notifications = getSystemService(NotificationManager::class.java)
                val item = notifications?.activeNotifications?.firstOrNull { it.id == thread.hashCode() }
                if (item?.notification?.extras?.getLong("otp_inbox_id") == id) notifications.cancel(thread.hashCode())
            }
            runCatching {
                InboxDeletion.removeCachedCopy(this, id, thread)
                updateLastConversationMessage(thread)
                if (messagesDB.getThreadMessages(thread).isEmpty()) {
                    contentResolver.query(Sms.CONTENT_URI, arrayOf(Sms._ID), "thread_id=?",
                        arrayOf(thread.toString()), null)?.use {
                        if (!it.moveToFirst() && !hasMms(thread)) conversationsDB.deleteThreadId(thread)
                    }
                }
            }
            InboxDeletion.refresh()
        }

        private fun Context.hasMms(thread: Long): Boolean =
            contentResolver.query(android.provider.Telephony.Mms.CONTENT_URI, arrayOf("_id"),
                "thread_id=?", arrayOf(thread.toString()), null)?.use { it.moveToFirst() } ?: true
    }

    override fun onStartJob(params: JobParameters): Boolean {
        ensureBackgroundThread {
            try {
                processExpiry(params.extras)
            } catch (_: Exception) {
                // Default role or provider access may have been revoked.
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = false
}
