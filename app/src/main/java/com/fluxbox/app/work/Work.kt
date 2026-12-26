package com.fluxbox.app.work

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.fluxbox.app.data.Coordinator
import com.fluxbox.app.service.Notifications
import dagger.Lazy
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

private const val KEY_ID = "id"

@Singleton
class Scheduler @Inject constructor(@ApplicationContext private val context: Context) {
    private val work get() = WorkManager.getInstance(context)

    fun schedule(id: Long, startAt: Long?, charging: Boolean, wifi: Boolean) {
        val delayMillis = ((startAt ?: 0) - System.currentTimeMillis()).coerceAtLeast(0)
        val request = OneTimeWorkRequestBuilder<QueueWorker>()
            .setInputData(workDataOf(KEY_ID to id))
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .setConstraints(constraints(wifi, charging))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        work.enqueueUniqueWork("download-$id", ExistingWorkPolicy.REPLACE, request)
    }

    /** Melanjutkan antrean bila proses dimatikan atau jaringan baru kembali. */
    fun ensureRecovery(wifiOnly: Boolean) {
        val request = OneTimeWorkRequestBuilder<QueueWorker>()
            .setInitialDelay(15, TimeUnit.SECONDS)
            .setConstraints(constraints(wifiOnly, charging = false))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        work.enqueueUniqueWork("recovery", ExistingWorkPolicy.KEEP, request)
    }

    fun cancel(id: Long) {
        work.cancelUniqueWork("download-$id")
    }

    private fun constraints(wifi: Boolean, charging: Boolean) = Constraints.Builder()
        .setRequiredNetworkType(if (wifi) NetworkType.UNMETERED else NetworkType.CONNECTED)
        .setRequiresCharging(charging)
        .build()
}

@HiltWorker
class QueueWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val coordinator: Lazy<Coordinator>,
    private val notifications: Notifications,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val queue = coordinator.get()
        val id = inputData.getLong(KEY_ID, -1)
        if (id >= 0) queue.fire(id)
        // Dari latar belakang, Android bisa menolak foreground. Pekerjaan tetap jalan selama kuota.
        runCatching { setForeground(getForegroundInfo()) }
        delay(1_500)
        queue.busy.first { !it }
        return Result.success()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notification = notifications.working()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(Notifications.WORKER_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else ForegroundInfo(Notifications.WORKER_ID, notification)
    }
}
