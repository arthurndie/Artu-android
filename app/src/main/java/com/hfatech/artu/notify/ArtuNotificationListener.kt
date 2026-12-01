package com.hfatech.artu.notify

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Keeps the last 100 notifications in memory only (never saved, never sent anywhere by itself), so you can ask
 * "what did Paul just send me?". Works only after you allow notification access in Settings → Permissions.
 */
class ArtuNotificationListener : NotificationListenerService() {
    data class Note(val pkg: String, val app: String, val title: String, val text: String, val time: Long)

    companion object {
        private val recent = ArrayDeque<Note>()
        @Volatile var connected = false

        fun recent(): List<Note> = synchronized(recent) { recent.toList().reversed() }

        private fun add(n: Note) = synchronized(recent) {
            recent.removeAll { it.pkg == n.pkg && it.title == n.title && it.text == n.text }
            recent.addLast(n)
            while (recent.size > 100) recent.removeFirst()
        }
    }

    override fun onListenerConnected() {
        connected = true
        try {
            activeNotifications?.sortedBy { it.postTime }?.forEach { record(it) }
        } catch (e: Exception) {
            // not allowed yet
        }
    }

    override fun onListenerDisconnected() {
        connected = false
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn?.let { record(it) }
    }

    private fun record(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName || sbn.isOngoing) return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val e = n.extras ?: return
        val title = e.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        var text = (e.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: e.getCharSequence(Notification.EXTRA_TEXT))?.toString() ?: ""
        val lines = e.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
        if (lines != null && lines.isNotEmpty()) text = lines.takeLast(5).joinToString("\n")
        if (title.isBlank() && text.isBlank()) return
        val label = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString()
        } catch (e2: Exception) {
            sbn.packageName
        }
        add(Note(sbn.packageName, label, title.take(120), text.take(1000), sbn.postTime))
    }
}
