package japreader.lookup

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import japreader.Engine
import japreader.ImportState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch

/**
 * Keeps dictionary downloads and imports going after you leave the Dictionaries screen
 * (a foreground service, so Android does not stop the app halfway through a 5-minute
 * import), with progress in a notification. The work itself runs in [Engine]; this
 * service only shows it and stops when [Engine.queue] is empty.
 */
class DictionaryImportService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        val first = progress(Engine.importState.value, Engine.queue.value)
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(PROGRESS_ID, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(PROGRESS_ID, first)
        }
        val nm = getSystemService(NotificationManager::class.java)
        scope.launch {
            // At most two updates a second: Android drops notifications posted faster.
            combine(Engine.importState, Engine.queue) { s, q -> s to q }
                .sample(500)
                .collect { (s, q) -> if (q.isNotEmpty()) nm.notify(PROGRESS_ID, progress(s, q)) }
        }
        scope.launch {
            while (true) {
                Engine.queue.first { it.isEmpty() }
                // False when another import was queued meanwhile: keep going for that one.
                if (stopSelfResult(lastStartId)) break
                Engine.queue.first { it.isNotEmpty() }
            }
            nm.notify(RESULT_ID, result(Engine.results.value))
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
    }

    private var lastStartId = 0

    // The work lives in Engine's own scope; if Android ends the process anyway, a later
    // visit to Dictionaries shows what was installed.
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        return START_NOT_STICKY
    }

    /** Android 15+: a data-sync service may run 6 hours a day; far more than an import needs. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun createChannel() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Dictionary downloads", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Progress while YomiPop downloads and imports a dictionary"
                setShowBadge(false)
            },
        )
    }

    private fun openDictionaries(): PendingIntent = PendingIntent.getActivity(
        this, 2,
        Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_TAB, SettingsActivity.TAB_DICTIONARIES),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun progress(state: ImportState, queue: List<String>): Notification {
        val b = Notification.Builder(this, CHANNEL)
            .setSmallIcon(japreader.app.R.drawable.ic_tile)
            .setContentIntent(openDictionaries())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        val waiting = queue.size - 1
        val more = if (waiting > 0) " · $waiting more after this" else ""
        if (state is ImportState.Running) {
            b.setContentTitle("${state.title}: ${state.step}").setContentText("Dictionary download$more")
            if (state.fraction != null) b.setProgress(1000, (state.fraction * 1000).toInt(), false)
            else b.setProgress(0, 0, true)
        } else {
            b.setContentTitle("Dictionary download").setContentText("Starting$more").setProgress(0, 0, true)
        }
        return b.build()
    }

    private fun result(lines: List<String>): Notification =
        Notification.Builder(this, CHANNEL)
            .setSmallIcon(japreader.app.R.drawable.ic_tile)
            .setContentIntent(openDictionaries())
            .setAutoCancel(true)
            .setContentTitle(if (lines.any { "failed" in it }) "Dictionary download had a problem" else "Dictionaries ready")
            .setContentText(lines.joinToString(" "))
            .setStyle(Notification.BigTextStyle().bigText(lines.joinToString("\n")))
            .build()

    companion object {
        private const val CHANNEL = "dictionary_import"
        private const val PROGRESS_ID = 3
        private const val RESULT_ID = 4

        /** Called by Engine when an import is queued; the import still runs if Android refuses. */
        fun start(context: Context) {
            runCatching { context.startForegroundService(Intent(context, DictionaryImportService::class.java)) }
                .onFailure { Log.w("YomiPop", "Could not start the import service: $it") }
        }
    }
}
