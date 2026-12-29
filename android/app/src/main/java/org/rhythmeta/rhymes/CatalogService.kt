package org.rhythmeta.rhymes

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.IBinder
import kotlinx.coroutines.*
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.components.games
import org.rhythmeta.rhymes.ui.settings.speed

class CatalogService : Service() {
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val manager by lazy { getSystemService(NotificationManager::class.java) }
    private val updates get() = (application as RhymesApplication).updates
    private var monitor: Job? = null

    override fun onCreate() {
        super.onCreate()
        manager.createNotificationChannel(NotificationChannel(CHANNEL, appString(R.string.text_game_data_downloads), NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        monitor?.cancel()
        startForeground(ID, notification())
        monitor = scope.launch {
            while (isActive) {
                delay(600)
                val active = Game.entries.filter { updates.status(it).value.busy || updates.covers(it).value.active }
                if (active.isEmpty()) {
                    stopSelf(startId)
                    return@launch
                }
                manager.notify(ID, notification(active))
            }
        }
        return START_NOT_STICKY
    }

    private fun notification(active: List<Game> = emptyList()): Notification {
        var saved = 0
        var total = 0
        val lines = active.map { game ->
            val covers = updates.covers(game).value
            val bundle = updates.status(game).value
            val info = if (covers.active) {
                saved += covers.saved
                total += covers.total
                appString(R.string.text_covers, covers.saved, covers.total, covers.bytesPerSecond.speed())
            } else when (bundle.stage) {
                UpdateStage.DOWNLOADING -> bundle.progress?.let { "Bundle ${(it * 100).toInt()}%" } ?: appString(R.string.text_download_bundle)
                UpdateStage.VERIFYING, UpdateStage.APPLYING -> appString(R.string.text_importing_library)
                else -> appString(R.string.text_check_version)
            }
            "${games[game.ordinal]} · $info"
        }
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(if (total > 0) appString(R.string.text_downloading_covers, saved * 100 / total) else appString(R.string.text_updating_game_data))
            .setContentText(lines.joinToString("  ").ifEmpty { appString(R.string.text_preparing_download) })
            .setContentIntent(open)
            .setProgress(total, saved, total == 0)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setShowWhen(false)
        if (lines.size > 1) builder.setStyle(Notification.BigTextStyle().bigText(lines.joinToString("\n")))
        if (android.os.Build.VERSION.SDK_INT >= 31) builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        return builder.build()
    }

    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() {
        scope.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "catalog"
        private const val ID = 4201
        fun start(context: Context) {
            // Background starts can be denied. The shared queue can still run while the app lives.
            try {
                context.startForegroundService(Intent(context, CatalogService::class.java))
            } catch (_: IllegalStateException) {
                return
            }
        }
    }
}
