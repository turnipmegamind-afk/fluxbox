@file:OptIn(ExperimentalMaterial3Api::class)

package com.fluxbox.app.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fluxbox.app.R
import com.fluxbox.app.browser.BrowserActivity
import com.fluxbox.app.core.Category
import com.fluxbox.app.core.DownloadStatus
import com.fluxbox.app.core.Format
import com.fluxbox.app.data.DownloadEntity
import com.fluxbox.app.data.DownloadWithSegments

@Composable
fun HomeScreen(viewModel: MainViewModel, onSettings: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val draft by viewModel.draft.collectAsStateWithLifecycle()
    val clip by viewModel.clipboardLink.collectAsStateWithLifecycle()
    var searching by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<Long?>(null) }
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (searching) {
                        OutlinedTextField(
                            value = query.text,
                            onValueChange = { viewModel.setQuery(query.copy(text = it)) },
                            placeholder = { Text(stringResource(R.string.search_hint)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Text(stringResource(R.string.title_downloads), style = MaterialTheme.typography.headlineMedium)
                    }
                },
                actions = {
                    IconButton(onClick = {
                        if (searching) viewModel.setQuery(query.copy(text = ""))
                        searching = !searching
                    }) {
                        Icon(
                            if (searching) Icons.Default.Close else Icons.Default.Search,
                            stringResource(if (searching) R.string.close_search else R.string.search),
                        )
                    }
                    IconButton(onClick = { context.startActivity(BrowserActivity.intent(context)) }) {
                        Icon(Icons.Default.Language, stringResource(R.string.browser_open))
                    }
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Default.Settings, stringResource(R.string.settings))
                    }
                },
            )
        },
        bottomBar = {
            Surface {
                Button(
                    onClick = { viewModel.openAdd() },
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.navigationBarsPadding().padding(16.dp).fillMaxWidth().height(52.dp),
                ) { Text(stringResource(R.string.add_link)) }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Summary(state)
            Tabs(query.tab) { viewModel.setQuery(query.copy(tab = it)) }
            HorizontalDivider()
            Filters(query, viewModel::setQuery)
            clip?.let { link ->
                ClipboardBanner(link, onUse = { viewModel.openAdd(link); viewModel.dismissClipboard() }, viewModel::dismissClipboard)
            }
            if (state.visible.isEmpty()) {
                EmptyState(filtered = state.items.isNotEmpty())
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(state.visible, key = { it.download.id }) { item ->
                        DownloadRow(
                            item = item,
                            speed = state.speeds[item.download.id] ?: 0,
                            onClick = { selectedId = item.download.id },
                            onPause = { viewModel.pause(item.download.id) },
                            onResume = { viewModel.resume(item.download.id) },
                        )
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    }
                }
            }
        }
    }

    draft?.let { AddSheet(it, viewModel::setDraft, viewModel::submit) }
    state.items.firstOrNull { it.download.id == selectedId }?.let { item ->
        DetailSheet(item, viewModel) { selectedId = null }
    }
}

@Composable
private fun Summary(state: HomeState) {
    val running = state.items.count { it.download.status == DownloadStatus.RUNNING }
    val text = if (running == 0) {
        stringResource(R.string.summary_idle)
    } else {
        stringResource(R.string.summary_running, running, Format.bytes(state.speeds.values.sum()))
    }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
}

@Composable
private fun Tabs(selected: Tab, onSelect: (Tab) -> Unit) {
    Row(Modifier.padding(start = 4.dp, top = 8.dp)) {
        Tab.entries.forEach { tab ->
            val active = tab == selected
            val label = stringResource(
                when (tab) {
                    Tab.ALL -> R.string.tab_all
                    Tab.ACTIVE -> R.string.tab_active
                    Tab.DONE -> R.string.tab_done
                    Tab.FAILED -> R.string.tab_failed
                },
            )
            Column(
                Modifier
                    .selectable(active, role = Role.Tab) { onSelect(tab) }
                    .padding(horizontal = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    label,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
                Box(
                    Modifier
                        .height(2.dp)
                        .background(if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 16.dp),
                )
            }
        }
    }
}

fun categoryLabel(category: Category?) = when (category) {
    null -> R.string.category_all
    Category.VIDEO -> R.string.category_video
    Category.AUDIO -> R.string.category_audio
    Category.DOCUMENT -> R.string.category_document
    Category.ARCHIVE -> R.string.category_archive
    Category.APP -> R.string.category_app
    Category.OTHER -> R.string.category_other
}

private fun sortLabel(sort: Sort) = when (sort) {
    Sort.NEWEST -> R.string.sort_newest
    Sort.NAME -> R.string.sort_name
    Sort.SIZE -> R.string.sort_size
}

@Composable
private fun Filters(query: Query, onChange: (Query) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Picker(listOf<Category?>(null) + Category.entries, query.category, ::categoryLabel) {
            onChange(query.copy(category = it))
        }
        Picker(Sort.entries, query.sort, ::sortLabel) { onChange(query.copy(sort = it)) }
    }
}

@Composable
private fun <T> Picker(options: List<T>, selected: T, label: (T) -> Int, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text(stringResource(label(selected)), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Icon(Icons.Default.ArrowDropDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(open, { open = false }) {
            options.forEach { option ->
                DropdownMenuItem({ Text(stringResource(label(option))) }, { onSelect(option); open = false })
            }
        }
    }
}

@Composable
private fun ClipboardBanner(link: String, onUse: () -> Unit, onDismiss: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.primaryContainer)
            .padding(start = 16.dp, end = 8.dp, top = 12.dp),
    ) {
        Text(stringResource(R.string.clipboard_title), style = MaterialTheme.typography.titleSmall)
        Text(link, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(Modifier.align(Alignment.End)) {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.ignore)) }
            TextButton(onClick = onUse) { Text(stringResource(R.string.download)) }
        }
    }
}

@Composable
private fun EmptyState(filtered: Boolean) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 40.dp)) {
        Text(
            stringResource(if (filtered) R.string.empty_filtered_title else R.string.empty_title),
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(if (filtered) R.string.empty_filtered_body else R.string.empty_body),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun statusLine(d: DownloadEntity, speed: Long): String = when (d.status) {
    DownloadStatus.RUNNING -> {
        val rate = stringResource(R.string.speed_value, Format.bytes(speed))
        if (speed > 0 && d.total > 0) {
            stringResource(R.string.eta_value, rate, Format.duration((d.total - d.downloaded) / speed))
        } else rate
    }
    DownloadStatus.QUEUED -> d.error ?: stringResource(R.string.status_queued)
    DownloadStatus.PAUSED -> stringResource(R.string.status_paused)
    DownloadStatus.SCHEDULED -> stringResource(R.string.status_scheduled)
    DownloadStatus.COMPLETED -> stringResource(R.string.status_done)
    DownloadStatus.FAILED -> d.error ?: stringResource(R.string.error_unknown)
}

@Composable
private fun sizeLine(d: DownloadEntity): String = when {
    d.status == DownloadStatus.COMPLETED -> Format.bytes(d.total)
    d.total > 0 -> stringResource(R.string.size_of, Format.bytes(d.downloaded), Format.bytes(d.total))
    else -> Format.bytes(d.downloaded)
}

@Composable
private fun DownloadRow(
    item: DownloadWithSegments,
    speed: Long,
    onClick: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
) {
    val d = item.download
    Row(
        Modifier.clickable(onClick = onClick).padding(start = 16.dp, end = 4.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(d.fileName, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
            SegmentBar(item)
            Spacer(Modifier.height(6.dp))
            Text(sizeLine(d), style = MaterialTheme.typography.bodySmall)
            Text(statusLine(d, speed), style = MaterialTheme.typography.bodySmall, color = LocalStatusColors.current.of(d.status))
        }
        when (d.status) {
            DownloadStatus.RUNNING, DownloadStatus.QUEUED, DownloadStatus.SCHEDULED ->
                IconButton(onClick = onPause) { Icon(Icons.Default.Pause, stringResource(R.string.pause)) }
            DownloadStatus.PAUSED ->
                IconButton(onClick = onResume) { Icon(Icons.Default.PlayArrow, stringResource(R.string.resume)) }
            DownloadStatus.FAILED ->
                IconButton(onClick = onResume) { Icon(Icons.Default.Refresh, stringResource(R.string.retry)) }
            DownloadStatus.COMPLETED -> Spacer(Modifier.padding(start = 12.dp))
        }
    }
}

@Composable
private fun DetailSheet(item: DownloadWithSegments, viewModel: MainViewModel, onDismiss: () -> Unit) {
    val d = item.download
    val context = LocalContext.current
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(Modifier.padding(horizontal = 16.dp)) {
            item {
                Text(d.fileName, style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(categoryLabel(Category.of(d.fileName, d.mime))),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                SegmentBar(item, height = 28.dp)
                Spacer(Modifier.height(8.dp))
                Text(sizeLine(d))
                Text(statusLine(d, 0).takeIf { d.status != DownloadStatus.RUNNING } ?: stringResource(R.string.status_running))
                Spacer(Modifier.height(8.dp))
                Text(d.url, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                d.actualSha256?.let {
                    Text(stringResource(R.string.checksum_ok, it), style = MaterialTheme.typography.bodySmall)
                }
                Row {
                    if (d.status == DownloadStatus.COMPLETED && d.outputUri != null) {
                        TextButton(onClick = { openFile(context, d) }) { Text(stringResource(R.string.open)) }
                        TextButton(onClick = { shareFile(context, d) }) { Text(stringResource(R.string.share)) }
                    }
                    TextButton(onClick = { confirmDelete = true }) {
                        Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            if (d.status != DownloadStatus.COMPLETED) {
                items(item.segments.sortedBy { it.position }, key = { it.position }) { s ->
                    val length = s.endByte - s.start + 1
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.connection_number, s.position + 1), style = MaterialTheme.typography.bodySmall)
                        Text(
                            if (s.endByte >= 0) stringResource(R.string.size_of, Format.bytes(s.downloaded), Format.bytes(length))
                            else Format.bytes(s.downloaded),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            item { Spacer(Modifier.height(32.dp)) }
        }
    }

    if (confirmDelete) {
        val completed = d.status == DownloadStatus.COMPLETED
        fun remove(file: Boolean) {
            confirmDelete = false
            onDismiss()
            viewModel.remove(d.id, file)
        }
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.delete_title)) },
            text = { Text(stringResource(if (completed) R.string.delete_done_body else R.string.delete_partial_body)) },
            confirmButton = {
                TextButton(onClick = { remove(true) }) {
                    Text(stringResource(R.string.delete_file), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) }
                    if (completed) {
                        TextButton(onClick = { remove(false) }) { Text(stringResource(R.string.delete_entry)) }
                    }
                }
            },
        )
    }
}

private fun openFile(context: Context, d: DownloadEntity) {
    val uri = Uri.parse(d.outputUri)
    val type = context.contentResolver.getType(uri) ?: d.mime ?: "*/*"
    launch(context, Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
}

private fun shareFile(context: Context, d: DownloadEntity) {
    val uri = Uri.parse(d.outputUri)
    val send = Intent(Intent.ACTION_SEND)
        .setType(context.contentResolver.getType(uri) ?: d.mime ?: "*/*")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(d.fileName, uri)
    launch(context, Intent.createChooser(send, null))
}

private fun launch(context: Context, intent: Intent) {
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, R.string.no_app_for_file, Toast.LENGTH_LONG).show()
    } catch (e: SecurityException) {
        Toast.makeText(context, R.string.file_missing, Toast.LENGTH_LONG).show()
    }
}
