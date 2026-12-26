package com.example.idm.ui

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.idm.core.Category
import com.example.idm.core.DownloadStatus
import com.example.idm.data.Coordinator
import com.example.idm.data.DownloadDao
import com.example.idm.data.DownloadWithSegments
import com.example.idm.data.NewDownload
import com.example.idm.data.Settings
import com.example.idm.data.SettingsRepository
import com.example.idm.service.DownloadService
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.Serializable
import javax.inject.Inject

enum class Tab { ALL, ACTIVE, DONE, FAILED }

enum class Sort { NEWEST, NAME, SIZE }

data class Query(
    val text: String = "",
    val tab: Tab = Tab.ALL,
    val category: Category? = null,
    val sort: Sort = Sort.NEWEST,
) : Serializable

data class AddDraft(
    val url: String = "",
    val fileName: String = "",
    val connections: Int = 8,
    val limit: String = "",
    val userAgent: String = "",
    val referer: String = "",
    val cookie: String = "",
    val sha256: String = "",
    val delayMinutes: String = "",
    val charging: Boolean = false,
    val wifi: Boolean = false,
) : Serializable

data class HomeState(
    val items: List<DownloadWithSegments> = emptyList(),
    val visible: List<DownloadWithSegments> = emptyList(),
    val speeds: Map<Long, Long> = emptyMap(),
)

@HiltViewModel
class MainViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val coordinator: Coordinator,
    private val settingsRepository: SettingsRepository,
    @ApplicationContext private val context: Context,
    dao: DownloadDao,
) : ViewModel() {
    val query = saved.getStateFlow("query", Query())
    val draft = saved.getStateFlow<AddDraft?>("draft", null)
    val clipboardLink = saved.getStateFlow<String?>("clip", null)

    val settings = settingsRepository.settings.stateIn(viewModelScope, SharingStarted.Eagerly, Settings())

    val state = combine(dao.observeAll(), coordinator.speeds, query) { items, speeds, q ->
        val filtered = items.filter { item ->
            val d = item.download
            val inTab = when (q.tab) {
                Tab.ALL -> true
                Tab.ACTIVE -> d.status != DownloadStatus.COMPLETED && d.status != DownloadStatus.FAILED
                Tab.DONE -> d.status == DownloadStatus.COMPLETED
                Tab.FAILED -> d.status == DownloadStatus.FAILED
            }
            inTab && d.fileName.contains(q.text, ignoreCase = true) &&
                (q.category == null || Category.of(d.fileName, d.mime) == q.category)
        }
        val sorted = when (q.sort) {
            Sort.NEWEST -> filtered
            Sort.NAME -> filtered.sortedBy { it.download.fileName.lowercase() }
            Sort.SIZE -> filtered.sortedByDescending { it.download.total }
        }
        HomeState(items, sorted, speeds)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    fun setQuery(value: Query) {
        saved["query"] = value
    }

    fun openAdd(url: String = "") {
        saved["draft"] = AddDraft(url = url, connections = settings.value.connections)
    }

    fun setDraft(value: AddDraft?) {
        saved["draft"] = value
    }

    fun offerClipboard(url: String) {
        if (url != saved.get<String>("seenClip") && state.value.items.none { it.download.url == url }) {
            saved["clip"] = url
        }
    }

    fun dismissClipboard() {
        saved["seenClip"] = clipboardLink.value
        saved["clip"] = null
    }

    fun submit() {
        val d = draft.value ?: return
        saved["draft"] = null
        val delay = d.delayMinutes.toLongOrNull() ?: 0
        viewModelScope.launch {
            coordinator.add(
                NewDownload(
                    url = d.url.trim(),
                    fileName = d.fileName,
                    connections = d.connections,
                    limitKbps = d.limit.toIntOrNull() ?: 0,
                    headers = mapOf("User-Agent" to d.userAgent, "Referer" to d.referer, "Cookie" to d.cookie),
                    sha256 = d.sha256,
                    startAt = if (delay > 0) System.currentTimeMillis() + delay * 60_000 else null,
                    requireCharging = d.charging,
                    requireWifi = d.wifi,
                ),
            )
            DownloadService.start(context)
        }
    }

    fun pause(id: Long) = viewModelScope.launch { coordinator.pause(id) }

    fun resume(id: Long) = viewModelScope.launch {
        coordinator.resume(id)
        DownloadService.start(context)
    }

    fun remove(id: Long, deleteFile: Boolean) = viewModelScope.launch { coordinator.remove(id, deleteFile) }

    fun resumeQueueIfNeeded() = viewModelScope.launch {
        if (coordinator.busy.value) DownloadService.start(context)
    }

    fun update(value: Settings) = viewModelScope.launch { settingsRepository.update(value) }
}
