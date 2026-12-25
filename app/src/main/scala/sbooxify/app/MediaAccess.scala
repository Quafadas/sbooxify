package sbooxify.app

import android.service.notification.NotificationListenerService

/** Does nothing itself: Android only shows other apps' media sessions to an app
  * with an enabled notification listener.
  */
class MediaAccess extends NotificationListenerService
