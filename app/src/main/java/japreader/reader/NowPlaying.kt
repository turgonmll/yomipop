package japreader.reader

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat

/**
 * Android shows an app what other apps are playing only if it has notification access, and
 * that needs a service like this one. It does nothing: no notification is ever read, and
 * from Android 12 the manifest asks not to be sent any.
 */
class MusicAccessService : NotificationListenerService()

/** The song playing in another app (Spotify, YouTube Music…), asked for only when you tap the button. */
internal object NowPlaying {
    fun allowed(context: Context) = context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

    /** The song playing now, else one that is paused; null when no app has one. */
    fun track(context: Context): Lyrics.Track? {
        val sessions = context.getSystemService(MediaSessionManager::class.java)
            .getActiveSessions(ComponentName(context, MusicAccessService::class.java))
        return sessions.sortedByDescending { it.playbackState?.state == PlaybackState.STATE_PLAYING }.firstNotNullOfOrNull { c ->
            val m = c.metadata ?: return@firstNotNullOfOrNull null
            fun text(vararg keys: String) = keys.firstNotNullOfOrNull { k -> m.getText(k)?.toString()?.trim()?.ifEmpty { null } }.orEmpty()
            val title = text(MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            if (title.isEmpty()) null else Lyrics.Track(
                title, text(MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
                (m.getLong(MediaMetadata.METADATA_KEY_DURATION) / 1000).toInt().coerceAtLeast(0),
            )
        }
    }

    /** Android's own page for the permission: YomiPop's switch, or the list of apps before Android 11. */
    fun openSettings(context: Context) {
        val own = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
            Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
            ComponentName(context, MusicAccessService::class.java).flattenToString(),
        )
        if (Build.VERSION.SDK_INT >= 30 && runCatching { context.startActivity(own) }.isSuccess) return
        runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
    }
}
