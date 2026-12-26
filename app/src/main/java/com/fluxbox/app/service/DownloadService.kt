package com.fluxbox.app.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.fluxbox.app.core.DownloadStatus
import com.fluxbox.app.data.Coordinator
import com.fluxbox.app.data.DownloadDao
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class DownloadService : Service() {
    @Inject lateinit var coordinator: Coordinator
    @Inject lateinit var dao: DownloadDao
    @Inject lateinit var notifications: Notifications

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var monitor: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else 0
        val started = runCatching {
            ServiceCompat.startForeground(this, Notifications.SERVICE_ID, notifications.working(), type)
        }.isSuccess
        if (!started) {
            stopSelf()
            return START_NOT_STICKY
        }
        notifications.clearPaused()
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "fluxbox:download")
                .apply { acquire(6 * 60 * 60 * 1000L) }
        }
        val action = intent?.action
        monitor?.cancel()
        monitor = scope.launch {
            when (action) {
                PAUSE -> coordinator.pauseAll()
                RESUME -> coordinator.resumeAll()
                CANCEL -> coordinator.cancelActive()
            }
            watch()
        }
        return START_STICKY
    }

    private suspend fun watch() {
        delay(1_000)
        while (coordinator.busy.value) {
            val running = dao.observeAll().first().map { it.download }.filter { it.status == DownloadStatus.RUNNING }
            if (running.isNotEmpty()) {
                val known = running.all { it.total > 0 }
                notifications.update(
                    notifications.progress(
                        running.size,
                        running.sumOf { it.downloaded },
                        if (known) running.sumOf { it.total } else -1,
                        coordinator.speeds.value.values.sum(),
                    ),
                )
            }
            delay(1_000)
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (dao.byStatus(DownloadStatus.PAUSED).isNotEmpty()) notifications.showPaused()
        stopSelf()
    }

    /** Android 15 membatasi service dataSync 6 jam per 24 jam. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        monitor?.cancel()
        scope.launch {
            coordinator.suspendForSystemLimit()
            notifications.showPaused()
            stopSelf()
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() {
        wakeLock?.takeIf { it.isHeld }?.release()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val PAUSE = "com.fluxbox.app.PAUSE"
        const val RESUME = "com.fluxbox.app.RESUME"
        const val CANCEL = "com.fluxbox.app.CANCEL"

        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java)) }
        }
    }
}
