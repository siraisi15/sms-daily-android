package org.fossify.messages.daily

import android.app.role.RoleManager
import android.content.Context
import android.os.Build
import android.provider.Telephony.Sms
import org.fossify.messages.extensions.messagesDB
import org.fossify.messages.helpers.refreshConversations
import org.fossify.messages.helpers.refreshMessages

internal object InboxDeletion {
    @JvmStatic
    fun isDefault(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roles = context.getSystemService(RoleManager::class.java) ?: return false
            return roles.isRoleAvailable(RoleManager.ROLE_SMS) && roles.isRoleHeld(RoleManager.ROLE_SMS)
        }
        return Sms.getDefaultSmsPackage(context) == context.packageName
    }

    // All constraints must still match the row the user saw. Never delete a whole thread.
    @JvmStatic
    @JvmOverloads
    fun deleteOne(context: Context, id: Long, thread: Long, date: Long, expectedBody: String? = null): Boolean {
        if (id <= 0 || thread <= 0 || !isDefault(context)) return false
        val where = "${Sms._ID}=? AND ${Sms.THREAD_ID}=? AND ${Sms.DATE}=? AND ${Sms.TYPE}=? AND ${Sms.LOCKED}=0"
        val args = arrayOf(id.toString(), thread.toString(), date.toString(), Sms.MESSAGE_TYPE_INBOX.toString())
        if (expectedBody != null) {
            return context.contentResolver.delete(Sms.CONTENT_URI, "$where AND ${Sms.BODY}=?", args + expectedBody) == 1
        }
        return context.contentResolver.delete(Sms.CONTENT_URI, where, args) == 1
    }

    @JvmStatic
    fun removeCachedCopy(context: Context, id: Long, thread: Long) {
        context.messagesDB.deleteInboxCopy(id, thread)
    }

    @JvmStatic
    fun refresh() {
        refreshConversations()
        refreshMessages()
    }
}
