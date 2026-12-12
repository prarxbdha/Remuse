package com.remuse.app

import android.app.Notification
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Android only lets an app see other apps' media sessions if it has an enabled notification
 * listener. Notifications are read for one thing: the cover image, when a player leaves it out of
 * its media session.
 */
class MediaListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        instance = this
        NowPlayingRepository.get(this).connect()
    }

    override fun onListenerDisconnected() {
        instance = null
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.isMedia()) NowPlayingRepository.get(this).onMediaNotification(sbn.packageName)
    }

    companion object {
        @Volatile
        private var instance: MediaListenerService? = null

        fun notificationArt(packageName: String): Bitmap? {
            val service = instance ?: return null
            return runCatching {
                service.activeNotifications
                    .firstOrNull { it.packageName == packageName && it.isMedia() }
                    ?.notification?.getLargeIcon()?.loadDrawable(service)
                    ?.let { (it as? BitmapDrawable)?.bitmap }
            }.getOrNull()
        }

        private fun StatusBarNotification.isMedia() =
            notification.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
    }
}
