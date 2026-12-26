package com.example.idm.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.example.idm.R
import com.example.idm.core.Format
import com.example.idm.ui.MainActivity
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class Notifications @Inject constructor(@ApplicationContext private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.channel_downloads), NotificationManager.IMPORTANCE_LOW),
        )
    }

    private fun base() = NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_notification)
        .setOnlyAlertOnce(true)
        .setContentIntent(
            PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
            ),
        )

    private fun action(action: String, code: Int): PendingIntent = PendingIntent.getForegroundService(
        context, code, Intent(context, DownloadService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun working(): Notification = base()
        .setContentTitle(context.getString(R.string.notification_working))
        .setOngoing(true)
        .build()

    fun progress(active: Int, downloaded: Long, total: Long, speed: Long): Notification = base()
        .setContentTitle(context.resources.getQuantityString(R.plurals.active_downloads, active, active))
        .setContentText(context.getString(R.string.speed_value, Format.bytes(speed)))
        .setProgress(1000, if (total > 0) (downloaded * 1000 / total).toInt() else 0, total <= 0)
        .setOngoing(true)
        .addAction(0, context.getString(R.string.pause), action(DownloadService.PAUSE, 1))
        .addAction(0, context.getString(R.string.cancel), action(DownloadService.CANCEL, 2))
        .build()

    fun showPaused() {
        val notification = base()
            .setContentTitle(context.getString(R.string.notification_paused))
            .addAction(0, context.getString(R.string.resume), action(DownloadService.RESUME, 3))
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(PAUSED_ID, notification) }
    }

    fun update(notification: Notification) {
        runCatching { manager.notify(SERVICE_ID, notification) }
    }

    fun clearPaused() = manager.cancel(PAUSED_ID)

    companion object {
        const val CHANNEL = "downloads"
        const val SERVICE_ID = 1
        const val WORKER_ID = 2
        const val PAUSED_ID = 3
    }
}
