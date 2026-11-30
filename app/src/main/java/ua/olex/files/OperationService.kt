package ua.olex.files

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.text.format.Formatter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ua.olex.files.ops.OpState
import ua.olex.files.ops.Operation

/**
 * Keeps copies, moves and deletes alive while the app is away, with one notification: progress, speed,
 * time left, Pause and Cancel. It exists only while an operation is running: when the last one ends it
 * posts the result, takes its notification down and stops itself, so nothing is left running.
 */
class OperationService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watcher: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "File operations", NotificationManager.IMPORTANCE_LOW).apply { description = "Progress of copies, moves and deletes" })
        manager.createNotificationChannel(NotificationChannel(RESULTS, "Results", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "When a copy, move or delete is done" })
    }

    private val center get() = (application as FilesApplication).services.center

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> center.pauseAll()
            ACTION_RESUME -> center.resumeAll()
            ACTION_CANCEL -> center.cancelAll()
        }
        startForeground(NOTIFICATION, build(center.active), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (watcher?.isActive != true) watcher = scope.launch { watch() }
        return START_NOT_STICKY
    }

    private suspend fun watch() {
        val manager = getSystemService(NotificationManager::class.java)
        val seen = LinkedHashSet<Operation>()
        while (true) {
            val active = center.active
            seen += center.operations.value
            if (active.isEmpty()) break
            manager.notify(NOTIFICATION, build(active))
            delay(500)
        }
        center.operations.value.filter { it.progress.value.finished }.let { finished ->
            if (finished.isNotEmpty()) manager.notify(RESULT, result(finished))
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Android 15 ends a data sync service after its time limit; stop cleanly instead of being killed. */
    override fun onTimeout(startId: Int, fgsType: Int) { center.cancelAll(); stopSelf() }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private fun action(label: String, action: String, code: Int) =
        Notification.Action.Builder(null, label, PendingIntent.getService(this, code, Intent(this, OperationService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build()

    private fun open(): PendingIntent = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)

    private fun build(active: List<Operation>): Notification {
        val paused = active.isNotEmpty() && active.all { it.progress.value.state == OpState.Paused }
        val first = active.firstOrNull()?.progress?.value
        val title = when { active.isEmpty() -> "Finishing" ; active.size == 1 -> active[0].title; else -> "${active.size} operations" }
        val totalBytes = active.sumOf { it.progress.value.bytesTotal }; val doneBytes = active.sumOf { it.progress.value.bytesDone }
        val speed = active.sumOf { it.progress.value.bytesPerSecond }
        val fraction = if (totalBytes > 0) doneBytes.toFloat() / totalBytes else first?.fraction ?: 0f
        val eta = active.mapNotNull { it.progress.value.etaSeconds }.maxOrNull()
        val text = when {
            paused -> "Paused"
            else -> listOfNotNull("${(fraction * 100).toInt()}%", if (speed > 0) Formatter.formatShortFileSize(this, speed) + "/s" else null, eta?.let(::etaText)).joinToString(" · ")
        }
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notification).setContentTitle(title).setContentText(text)
            .setProgress(1000, (fraction * 1000).toInt(), false).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open())
            .addAction(if (paused) action("Resume", ACTION_RESUME, 1) else action("Pause", ACTION_PAUSE, 2)).addAction(action("Cancel", ACTION_CANCEL, 3))
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE).build()
    }

    private fun result(finished: List<Operation>): Notification {
        val problems = finished.sumOf { it.progress.value.problems.size }
        val cancelled = finished.any { it.progress.value.state == OpState.Cancelled }
        val title = if (finished.size == 1) "${finished[0].kind.past} ${finished[0].subject}" else "${finished.size} operations finished"
        val text = when { cancelled -> "Cancelled"; problems > 0 -> "$problems could not be done"; else -> "Done" }
        return Notification.Builder(this, RESULTS).setSmallIcon(R.drawable.ic_notification).setContentTitle(title).setContentText(text).setAutoCancel(true).setContentIntent(open()).build()
    }

    companion object {
        const val CHANNEL = "operations"; const val RESULTS = "results"
        const val NOTIFICATION = 1; const val RESULT = 2
        const val ACTION_PAUSE = "ua.olex.files.PAUSE"; const val ACTION_RESUME = "ua.olex.files.RESUME"; const val ACTION_CANCEL = "ua.olex.files.CANCEL"
    }
}
