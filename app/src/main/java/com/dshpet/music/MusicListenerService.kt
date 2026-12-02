package com.dshpet.music

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.text.TextUtils
import android.util.Log

/**
 * Now-playing detection, replacing the desktop's Win32 media-session polling.
 *
 * The desktop reads the Windows media session (SMTC) to show lyrics in the pet's
 * bubble and to drive the music menu. Android's equivalent is a
 * NotificationListenerService: media apps post a `MediaStyle` notification whose
 * extras carry title/artist/album, and whose actions carry play/pause/next/prev.
 *
 * The listener needs an explicit user grant in Settings; [isEnabled] reports it.
 */
class MusicListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        Log.i(TAG, "notification listener connected")
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        if (instance === this) instance = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val n = sbn.notification ?: return
        if (n.extras == null) return
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (title.isBlank()) return
        if (n.flags and Notification.FLAG_ONGOING_EVENT == 0) return
        // API 29-safe media detection: MediaStyle notifications always carry a
        // media session token, and most players also set the transport category.
        val isMedia = n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION) ||
            n.category == Notification.CATEGORY_TRANSPORT
        if (!isMedia) return
        val state = NowPlaying(
            title = title,
            artist = text,
            packageName = sbn.packageName,
            // No public "isPlaying" extra exists; an ongoing media notification is
            // the closest reliable signal and matches what the user sees.
            playing = true,
            postedAt = sbn.postTime,
        )
        current = state
        listener?.invoke(state)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (current?.packageName == sbn.packageName) {
            current = null
            listener?.invoke(null)
        }
    }

    data class NowPlaying(
        val title: String,
        val artist: String,
        val packageName: String,
        val playing: Boolean,
        val postedAt: Long,
    )

    companion object {
        private const val TAG = "MusicListener"

        @Volatile private var instance: MusicListenerService? = null

        @Volatile var current: NowPlaying? = null
            private set

        /** Set by the service layer to push lyrics/now-playing into the bubble. */
        @Volatile var listener: ((NowPlaying?) -> Unit)? = null

        /** True when the user granted notification access to this app. */
        fun isEnabled(ctx: Context): Boolean {
            val flat = Settings.Secure.getString(
                ctx.contentResolver, "enabled_notification_listeners",
            ) ?: return false
            val cn = ComponentName(ctx, MusicListenerService::class.java)
            return flat.split(':').any {
                TextUtils.equals(it, cn.flattenToString()) ||
                    TextUtils.equals(it, cn.flattenToShortString())
            }
        }

        fun nowPlaying(): NowPlaying? = current
    }
}
