package org.iphonerestore

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.iphonerestore.restore.Downloader
import java.io.File

sealed class DownloadStatus {
    data object Idle : DownloadStatus()
    data class Running(val name: String, val done: Long, val total: Long, val phase: String) : DownloadStatus()
    data class Paused(val name: String, val done: Long, val total: Long) : DownloadStatus()
    data class Done(val file: File) : DownloadStatus()
    data class Failed(val message: String) : DownloadStatus()
}

/**
 * Downloads the firmware in a foreground service so it keeps going with the
 * screen off or the app in the background. Survives drops by resuming.
 */
class DownloadService : Service() {
    companion object {
        private const val CHANNEL = "firmware-download"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_START = "org.iphonerestore.download.START"
        private const val ACTION_PAUSE = "org.iphonerestore.download.PAUSE"

        private val _status = MutableStateFlow<DownloadStatus>(DownloadStatus.Idle)
        val status: StateFlow<DownloadStatus> = _status

        fun firmwareDir(ctx: Context): File =
            File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "firmware").apply { mkdirs() }

        fun targetFile(ctx: Context, fw: Firmware) = File(firmwareDir(ctx), fw.fileName)

        /** Works out what's already on disk for this firmware. */
        fun refreshFromDisk(ctx: Context, fw: Firmware) {
            if (_status.value is DownloadStatus.Running) return
            val target = targetFile(ctx, fw)
            val part = File(target.parentFile, target.name + ".part")
            _status.value = when {
                target.exists() && target.length() == fw.sizeBytes -> DownloadStatus.Done(target)
                part.exists() -> DownloadStatus.Paused(fw.fileName, part.length(), fw.sizeBytes)
                else -> DownloadStatus.Idle
            }
        }

        fun start(ctx: Context, fw: Firmware) {
            val i = Intent(ctx, DownloadService::class.java).setAction(ACTION_START)
                .putExtra("url", fw.url).putExtra("size", fw.sizeBytes)
                .putExtra("sha1", fw.sha1).putExtra("name", fw.fileName)
            ContextCompat.startForegroundService(ctx, i)
        }

        fun pause(ctx: Context) {
            ctx.startService(Intent(ctx, DownloadService::class.java).setAction(ACTION_PAUSE))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    @Volatile private var stopRequested = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> { stopRequested = true; return START_NOT_STICKY }
            ACTION_START -> {
                if (job?.isActive == true) return START_NOT_STICKY
                val url = intent.getStringExtra("url") ?: return START_NOT_STICKY
                val size = intent.getLongExtra("size", -1)
                val sha1 = intent.getStringExtra("sha1")
                val name = intent.getStringExtra("name") ?: url.substringAfterLast('/')
                goForeground(name, 0, size, "starting")
                run(url, size, sha1, name)
            }
        }
        return START_NOT_STICKY
    }

    private fun run(url: String, size: Long, sha1: String?, name: String) {
        stopRequested = false
        acquireLocks()
        job = scope.launch {
            val target = File(firmwareDir(this@DownloadService), name)
            try {
                var lastNotify = 0L
                val finished = Downloader(url, target, size, sha1).run(
                    { done, total, phase ->
                        _status.value = DownloadStatus.Running(name, done, total, phase)
                        val now = System.currentTimeMillis()
                        if (now - lastNotify > 1000) { lastNotify = now; goForeground(name, done, total, phase) }
                    },
                    { stopRequested },
                )
                _status.value = if (finished) DownloadStatus.Done(target)
                else DownloadStatus.Paused(name, File(target.parentFile, "$name.part").length(), size)
            } catch (e: Exception) {
                val part = File(target.parentFile, "$name.part")
                _status.value = if (part.exists() && !stopRequested)
                    DownloadStatus.Failed("Download interrupted (${e.message}). Tap Download to resume.")
                else DownloadStatus.Failed(e.message ?: e.toString())
            } finally {
                releaseLocks()
                ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun goForeground(name: String, done: Long, total: Long, phase: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Firmware download", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val pct = if (total > 0) (done * 100 / total).toInt() else 0
        val text = when (phase) {
            "verifying" -> "Checking file… $pct%"
            else -> "%.2f of %.2f GB".format(done / 1e9, total / 1e9)
        }
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Downloading iOS firmware")
            .setContentText(text)
            .setProgress(100, pct, total <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .build()
        ServiceCompat.startForeground(this, NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "iphonerestore:download").apply { acquire(4 * 60 * 60 * 1000L) }
        wifiLock = getSystemService(WifiManager::class.java)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "iphonerestore:download").apply { acquire() }
    }

    private fun releaseLocks() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wifiLock?.takeIf { it.isHeld }?.release()
    }

    override fun onDestroy() {
        stopRequested = true
        scope.cancel()
        releaseLocks()
        super.onDestroy()
    }
}
