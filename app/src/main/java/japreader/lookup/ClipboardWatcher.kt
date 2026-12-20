// Auto-popup on copy. The method (clipboard listener + ClipboardService log line
// + a short-lived focused activity) is the one KDE Connect uses
// (ClipboardListener.kt / ClipboardFloatingActivity.kt, GPL-2.0-or-3.0).
package japreader.lookup

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** The user's settings for auto-popup. */
object AutoPopup {
    private const val PREFS = "settings"
    private const val KEY_ENABLED = "auto_popup"
    private const val KEY_ON_BOOT = "auto_popup_on_boot"

    fun isEnabled(context: Context) = prefs(context).getBoolean(KEY_ENABLED, false)
    fun startsOnBoot(context: Context) = prefs(context).getBoolean(KEY_ON_BOOT, true)
    fun setStartsOnBoot(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_ON_BOOT, on).apply()

    fun setEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, on).apply()
        val intent = Intent(context, ClipboardWatcherService::class.java)
        if (on) context.startForegroundService(intent) else context.stopService(intent)
    }

    /**
     * Called when a YomiPop screen comes to the front: if auto-popup is on but its watcher
     * isn't running (an update or restart stopped it and the phone didn't let it start
     * again, as Xiaomi does without "Autostart"), start it now.
     */
    fun ensureRunning(context: Context) {
        if (ClipboardWatcherService.running || !isEnabled(context)) return
        if (!canReadLogs(context) || !canDrawOverlays(context)) return
        runCatching { context.startForegroundService(Intent(context, ClipboardWatcherService::class.java)) }
    }

    /** READ_LOGS: only grantable over adb (see the Settings tab). */
    fun canReadLogs(context: Context) =
        context.checkSelfPermission(Manifest.permission.READ_LOGS) == PackageManager.PERMISSION_GRANTED

    /** "Display over other apps": lets the app open the popup while in the background. */
    fun canDrawOverlays(context: Context) = Settings.canDrawOverlays(context)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/**
 * Runs while auto-popup is on, with a small permanent notification (Android
 * stops background services without one).
 *
 * Android 10+ lets only the focused app read the clipboard. When the clipboard
 * changes, Android refuses to tell this (background) app and writes one line to
 * the system log, tagged ClipboardService, naming this app. The service reads
 * the ClipboardService log (see [watchLog] for the exact filter) and reacts only to
 * lines naming this app, then opens [ClipboardProbeActivity], which gets focus for
 * a moment and reads the text. Log lines are never stored.
 */
class ClipboardWatcherService : Service() {
    @Volatile private var logcat: Process? = null
    @Volatile private var running = false
    private var lastTrigger = 0L
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { /* see class comment */ }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Companion.running = true
        val notification = notification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        // Registering a listener is what makes Android log the refusal on every copy.
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).addPrimaryClipChangedListener(clipListener)
        if (AutoPopup.canReadLogs(this)) watchLog() else Log.w(TAG, "READ_LOGS not granted: auto-popup cannot work")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            AutoPopup.setEnabled(this, false)
            stopSelf()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        Companion.running = false
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).removePrimaryClipChangedListener(clipListener)
        running = false
        logcat?.destroy()
        logcat = null
        super.onDestroy()
    }

    /**
     * Reads new log lines, starting again if logcat ends (e.g. when the log daemon
     * restarts), until the service stops. Filter: up to Android 15, the ClipboardService
     * tag at error level only; on Android 16 the filter KDE Connect uses there
     * ("E ClipboardService", which logcat reads as all ClipboardService lines plus
     * the tag "E"). Either way only lines naming this app do anything.
     */
    private fun watchLog() = thread(name = "clipboard-log", isDaemon = true) {
        running = true
        var failures = 0
        if (Build.VERSION.SDK_INT >= 33 && !screenShown) Log.i(TAG, "Log reader waits for a YomiPop screen (Android asks for log access then)")
        while (running && Build.VERSION.SDK_INT >= 33 && !screenShown) Thread.sleep(500)
        while (running) {
            try {
                val since = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
                val filter = if (Build.VERSION.SDK_INT > 35) "E ClipboardService" else "ClipboardService:E"
                val process = Runtime.getRuntime().exec(arrayOf("logcat", "-T", since, filter, "*:S"))
                logcat = process
                Log.i(TAG, "Log reader started")
                var first = true
                process.inputStream.bufferedReader().forEachLine { line ->
                    failures = 0
                    if (first) { first = false; Log.i(TAG, "Log reader receives lines") }
                    if (packageName in line) onClipboardChanged()
                }
                Log.i(TAG, "Log reader ended")
            } catch (e: Exception) {
                Log.w(TAG, "Clipboard log watch stopped", e)
            }
            if (!running) break
            // Wait a little longer after each failure in a row, at most a minute.
            Thread.sleep((1_000L shl failures.coerceAtMost(6)).coerceAtMost(60_000L))
            failures++
        }
    }

    private fun onClipboardChanged() {
        val now = System.currentTimeMillis()
        if (now - lastTrigger < 700) return // one copy can log more than one line
        lastTrigger = now
        startActivity(
            Intent(this, ClipboardProbeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
        )
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Auto-popup on copy", NotificationManager.IMPORTANCE_MIN).apply {
                description = "Shown while YomiPop watches for copied Japanese text"
                setShowBadge(false)
            },
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_TAB, SettingsActivity.TAB_SETTINGS),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, ClipboardWatcherService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(japreader.app.R.drawable.ic_tile)
            .setContentTitle("Auto-popup on copy is on")
            .setContentText("Copied Japanese opens the lookup popup")
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Turn off", stop).build())
            .setOngoing(true)
            .build()
    }

    companion object {
        /** A YomiPop screen has been in front since the app process started. */
        @Volatile private var screenShown = false

        /** The watcher service exists in this process. */
        @Volatile var running = false
            private set

        /**
         * Called whenever a YomiPop screen comes to the front. Android 13+ lets an app read
         * the device log only after asking the user, and asks only while one of the app's
         * screens is in front; a request from the background (the watcher starting after
         * the phone or app restarts) is refused quietly, and the refusal is remembered for
         * a while. So on Android 13+ the log reader waits for this before it starts.
         */
        fun onScreenShown() { screenShown = true }

        private const val TAG = "ClipboardWatcher"
        private const val CHANNEL = "auto_popup"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "japreader.STOP_AUTO_POPUP"
    }
}

/** Restarts the watcher after the phone restarts, if auto-popup is on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val start = when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> AutoPopup.isEnabled(context) && AutoPopup.startsOnBoot(context)
            // Installing an update stops the watcher: start it again if it was on.
            Intent.ACTION_MY_PACKAGE_REPLACED -> AutoPopup.isEnabled(context)
            else -> false
        }
        if (start) context.startForegroundService(Intent(context, ClipboardWatcherService::class.java))
    }
}
