package com.fluxbox.app.data

import android.content.Context
import com.fluxbox.app.R
import com.fluxbox.app.core.DownloadEngine
import com.fluxbox.app.core.DownloadEvent
import com.fluxbox.app.core.DownloadStateMachine
import com.fluxbox.app.core.DownloadStatus
import com.fluxbox.app.core.HeaderParser
import com.fluxbox.app.core.HttpStatusException
import com.fluxbox.app.core.RateLimiter
import com.fluxbox.app.core.RemoteChangeAction
import com.fluxbox.app.core.RemoteChangePolicy
import com.fluxbox.app.core.StorageBudget
import com.fluxbox.app.core.RemoteChangedException
import com.fluxbox.app.core.ResumeState
import com.fluxbox.app.core.StorageException
import com.fluxbox.app.work.Scheduler
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

data class NewDownload(
    val url: String,
    val fileName: String = "",
    val connections: Int = 8,
    val limitKbps: Int = 0,
    val headers: Map<String, String> = emptyMap(),
    val sha256: String? = null,
    val startAt: Long? = null,
    val requireCharging: Boolean = false,
    val requireWifi: Boolean = false,
)

/** Satu-satunya pemilik antrean. Semua perubahan status lewat sini. */
@Singleton
class Coordinator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: DownloadDao,
    private val engine: DownloadEngine,
    private val files: FileStore,
    private val settingsRepository: SettingsRepository,
    private val network: NetworkMonitor,
    private val scheduler: Scheduler,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val jobs = mutableMapOf<Long, Job>()
    private val stopping = mutableMapOf<Long, Job>()
    private val ticks = MutableStateFlow(0)
    private val globalLimiter = RateLimiter(0)
    private val reconciled = scope.launch { dao.requeueInterrupted() }
    private val remoteChanges = ConcurrentHashMap<Long, RemoteChangePolicy>()

    private val _speeds = MutableStateFlow<Map<Long, Long>>(emptyMap())
    val speeds: StateFlow<Map<Long, Long>> = _speeds.asStateFlow()

    private val _busy = MutableStateFlow(true)
    /** True selama masih ada yang berjalan atau bisa dijalankan sekarang. */
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    init {
        scope.launch {
            reconciled.join()
            combine(dao.observeQueueKeys(), settingsRepository.settings, network.state, ticks) { _, s, n, _ -> s to n }
                .collect { (settings, net) -> pump(settings, net) }
        }
    }

    private suspend fun pump(settings: Settings, net: NetworkState) = mutex.withLock {
        globalLimiter.bytesPerSecond = settings.globalLimitKbps * 1024L
        fun allowed(d: DownloadEntity) =
            net.online && (net.unmetered || (!settings.wifiOnly && !d.requireWifi))

        dao.byStatus(DownloadStatus.RUNNING).filterNot(::allowed).forEach {
            stop(it.id)
            dao.move(it.id, DownloadStatus.RUNNING, DownloadStatus.QUEUED, context.getString(R.string.waiting_network))
        }
        val queued = dao.byStatus(DownloadStatus.QUEUED)
        for (download in queued.filter(::allowed)) {
            if (jobs.size >= settings.maxParallel) break
            if (dao.move(download.id, DownloadStatus.QUEUED, DownloadStatus.RUNNING) == 1) start(download.id, settings)
        }
        _busy.value = jobs.isNotEmpty() || queued.any(::allowed)
        if (queued.isNotEmpty() || jobs.isNotEmpty()) {
            scheduler.ensureRecovery(wifiOnly = settings.wifiOnly || queued.any { it.requireWifi })
        }
    }

    private fun start(id: Long, settings: Settings) {
        val previous = stopping.remove(id)
        val job = scope.launch {
            previous?.join()
            run(id, settings)
        }
        jobs[id] = job
        job.invokeOnCompletion {
            scope.launch {
                mutex.withLock { if (jobs[id] === job) jobs.remove(id) }
                _speeds.update { it - id }
                ticks.update { it + 1 }
            }
        }
    }

    private fun stop(id: Long) {
        jobs.remove(id)?.let {
            stopping[id] = it
            it.cancel()
        }
    }

    private suspend fun run(id: Long, settings: Settings) {
        try {
            transfer(id, settings)
        } catch (e: CancellationException) {
            throw e
        } catch (e: RemoteChangedException) {
            val policy = remoteChanges.computeIfAbsent(id) { RemoteChangePolicy() }
            when (policy.onRemoteChanged()) {
                RemoteChangeAction.RETRY_FROM_ZERO, RemoteChangeAction.SINGLE_STREAM -> {
                    // Data lama dibuang, lalu masuk antrean lagi dari awal.
                    dao.clearSegments(id)
                    files.partFile(id).delete()
                    dao.move(id, DownloadStatus.RUNNING, DownloadStatus.QUEUED)
                }
                RemoteChangeAction.FAIL -> {
                    remoteChanges.remove(id)
                    dao.clearSegments(id)
                    files.partFile(id).delete()
                    dao.move(
                        id, DownloadStatus.RUNNING, DownloadStatus.FAILED,
                        context.getString(R.string.error_server_changed),
                    )
                }
            }
        } catch (e: Exception) {
            val policy = remoteChanges.remove(id)
            if (policy?.singleStream == true) {
                dao.clearSegments(id)
                files.partFile(id).delete()
                dao.move(
                    id, DownloadStatus.RUNNING, DownloadStatus.FAILED,
                    context.getString(R.string.error_server_changed),
                )
            } else {
                dao.move(id, DownloadStatus.RUNNING, DownloadStatus.FAILED, describe(e))
            }
        }
    }

    private suspend fun transfer(id: Long, settings: Settings) {
        val download = dao.get(id) ?: return
        val headers = dao.headers(id).associate { it.name to it.value }
        val part = files.partFile(id)
        val probed = engine.probe(download.url, headers)
        val info = if (remoteChanges[id]?.singleStream == true) probed.copy(acceptsRanges = false) else probed

        val name = if (download.userNamed || download.total >= 0) download.fileName
        else HeaderParser.fileName(info.disposition, info.finalUrl, info.mime)
        val old = dao.segments(id).map { it.toSegment() }
        val previous = old.takeIf { it.isNotEmpty() }
            ?.let { ResumeState(download.total, download.etag, download.lastModified, it) }
        val segments = engine.plan(previous, info, download.connections, part)
        dao.setRemoteInfo(id, name, info.mime, info.total, info.etag, info.lastModified)
        dao.saveSegments(id, segments)

        val tree = settingsRepository.settings.first().treeUri
        val missing = info.total - segments.sumOf { it.downloaded }
        val needed = StorageBudget.neededBytes(
            total = info.total,
            missing = missing,
            copyOnSameVolume = StorageBudget.sameVolumeAsPart(tree),
        )
        if (needed > files.usableSpace()) throw StorageException(IOException("ENOSPC"))

        var lastBytes = segments.sumOf { it.downloaded }
        var lastTime = System.nanoTime()
        var speed = 0.0
        val limiters = listOf(globalLimiter, RateLimiter(download.limitKbps * 1024L))
        engine.download(info, headers, part, segments, limiters) { current ->
            dao.saveSegments(id, current)
            val bytes = current.sumOf { it.downloaded }
            val now = System.nanoTime()
            val elapsed = (now - lastTime) / 1e9
            if (elapsed >= 0.4) {
                val instant = (bytes - lastBytes).coerceAtLeast(0) / elapsed
                speed = if (speed == 0.0) instant else speed * 0.6 + instant * 0.4
                lastBytes = bytes
                lastTime = now
                _speeds.update { it + (id to speed.toLong()) }
            }
        }

        val size = part.length()
        val expected = download.expectedSha256
        val sha = if (expected != null) DownloadEngine.sha256(part) else null
        if (expected != null && !expected.equals(sha, ignoreCase = true)) {
            part.delete()
            dao.clearSegments(id)
            throw IOException(context.getString(R.string.error_checksum))
        }
        val exported = files.export(part, name, info.mime, tree)
        remoteChanges.remove(id)
        dao.complete(id, System.currentTimeMillis(), exported.uri, exported.fileName, sha, size)
    }

    private fun describe(e: Exception): String = when {
        e is StorageException && e.isDiskFull -> context.getString(R.string.error_disk_full)
        e is StorageException -> context.getString(R.string.error_storage)
        e is HttpStatusException && e.code in 400..499 -> context.getString(R.string.error_http_client, e.code)
        e is HttpStatusException -> context.getString(R.string.error_http_server, e.code)
        else -> e.message ?: context.getString(R.string.error_unknown)
    }

    suspend fun add(request: NewDownload): Long = withContext(Dispatchers.IO) {
        reconciled.join()
        val name = request.fileName.trim()
        val scheduled = request.startAt != null || request.requireCharging
        val id = dao.insert(
            DownloadEntity(
                url = request.url,
                fileName = if (name.isEmpty()) HeaderParser.fileName(null, request.url, null)
                else HeaderParser.sanitize(name),
                userNamed = name.isNotEmpty(),
                connections = request.connections.coerceIn(1, 16),
                limitKbps = request.limitKbps.coerceAtLeast(0),
                expectedSha256 = request.sha256?.trim()?.takeIf { it.isNotEmpty() },
                status = if (scheduled) DownloadStatus.SCHEDULED else DownloadStatus.QUEUED,
                scheduledAt = request.startAt,
                requireCharging = request.requireCharging,
                requireWifi = request.requireWifi,
            ),
        )
        dao.insertHeaders(request.headers.filterValues { it.isNotBlank() }.map { HeaderEntity(id, it.key, it.value.trim()) })
        if (scheduled) scheduler.schedule(id, request.startAt, request.requireCharging, request.requireWifi)
        ticks.update { it + 1 }
        id
    }

    private suspend fun apply(id: Long, event: DownloadEvent) = mutex.withLock {
        val current = dao.get(id) ?: return@withLock
        val next = DownloadStateMachine.next(current.status, event) ?: return@withLock
        if (event == DownloadEvent.PAUSE) {
            stop(id)
            scheduler.cancel(id)
        }
        // Status bisa berubah oleh job yang baru selesai, jadi tetap bersyarat.
        dao.move(id, current.status, next)
        ticks.update { it + 1 }
    }

    suspend fun pause(id: Long) = apply(id, DownloadEvent.PAUSE)
    suspend fun resume(id: Long) = apply(id, DownloadEvent.RESUME)
    suspend fun fire(id: Long) {
        reconciled.join()
        apply(id, DownloadEvent.FIRE)
    }

    suspend fun pauseAll() = active().forEach { pause(it.id) }

    suspend fun resumeAll() {
        reconciled.join()
        dao.byStatus(DownloadStatus.PAUSED).forEach { resume(it.id) }
    }

    suspend fun cancelActive() = active().forEach { remove(it.id, deleteFile = true) }

    private suspend fun active() = dao.byStatus(DownloadStatus.RUNNING) + dao.byStatus(DownloadStatus.QUEUED)

    suspend fun remove(id: Long, deleteFile: Boolean) = withContext(Dispatchers.IO) {
        val job = mutex.withLock {
            stop(id)
            stopping.remove(id)
        }
        job?.join()
        scheduler.cancel(id)
        val download = dao.get(id)
        if (deleteFile) download?.outputUri?.let(files::delete)
        files.partFile(id).delete()
        remoteChanges.remove(id)
        dao.delete(id)
        ticks.update { it + 1 }
    }

    /** Dipakai saat sistem membatasi durasi foreground service. */
    suspend fun suspendForSystemLimit() = mutex.withLock {
        dao.byStatus(DownloadStatus.RUNNING).forEach {
            stop(it.id)
            dao.move(it.id, DownloadStatus.RUNNING, DownloadStatus.PAUSED)
        }
        dao.byStatus(DownloadStatus.QUEUED).forEach { dao.move(it.id, DownloadStatus.QUEUED, DownloadStatus.PAUSED) }
    }
}
