package com.aethron.app

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class AethronNotificationService : NotificationListenerService() {

    companion object {
        val recentNotifications = mutableListOf<String>()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        val extras = sbn.notification.extras
        val title = extras.getString("android.title") ?: ""
        val text = extras.getCharSequence("android.text")?.toString() ?: ""
        if (title.isNotBlank() || text.isNotBlank()) {
            val entry = "${sbn.packageName}: $title - $text"
            recentNotifications.add(0, entry)
            if (recentNotifications.size > 15) {
                recentNotifications.removeAt(recentNotifications.lastIndex)
            }
        }
    }
}
