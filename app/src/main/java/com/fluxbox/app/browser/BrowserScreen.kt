@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.fluxbox.app.browser

import android.content.Intent
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fluxbox.app.R
import com.fluxbox.app.core.SearchEngine
import com.fluxbox.app.ui.MainActivity

enum class LinkAction { NEW_TAB, DOWNLOAD, COPY, DISMISS }

private enum class Panel { NONE, MENU, TABS, BOOKMARKS, HISTORY, MEDIA }

@Composable
fun BrowserScreen(
    tabs: Tabs,
    viewModel: BrowserViewModel,
    linkUrl: String?,
    onLink: (LinkAction) -> Unit,
    onMediaDownload: (String) -> Unit,
) {
    val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    var panel by rememberSaveable { mutableStateOf(Panel.NONE) }
    var finding by rememberSaveable { mutableStateOf(false) }
    val tab = tabs.current

    BackHandler(enabled = finding || tab.url.isNotEmpty()) {
        when {
            finding -> finding = false
            tab.web?.canGoBack() == true -> tab.web?.goBack()
            else -> tabs.goHome()
        }
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().imePadding()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (tab.url.isEmpty()) {
                    StartPage(bookmarks, onOpen = tabs::load, onDelete = { viewModel.delete(it) })
                } else {
                    key(tab.id, tab.generation) { Web(tabs, tab) }
                }
                tab.error?.let { error ->
                    ErrorPage(error) {
                        tab.error = null
                        tab.web?.reload()
                    }
                }
            }
            if (tab.progress < 100) {
                LinearProgressIndicator(progress = { tab.progress / 100f }, Modifier.fillMaxWidth().height(2.dp))
            } else {
                HorizontalDivider()
            }
            if (finding && tab.url.isNotEmpty()) {
                FindBar(tab) { finding = false }
            } else {
                AddressBar(tabs, tab)
                Toolbar(tabs, tab) { panel = it }
            }
        }
    }

    if (panel != Panel.NONE) {
        ModalBottomSheet(onDismissRequest = { panel = Panel.NONE }) {
            val close = { panel = Panel.NONE }
            when (panel) {
                Panel.MENU -> Menu(tabs, viewModel, bookmarks, { panel = it }, { finding = true; close() }, close)
                Panel.TABS -> TabList(tabs, close)
                Panel.BOOKMARKS -> PageList(
                    R.string.browser_bookmarks, R.string.browser_no_bookmarks, bookmarks,
                    onOpen = { tabs.load(it); close() },
                    onDelete = { viewModel.delete(it) },
                )
                Panel.HISTORY -> {
                    val history by viewModel.history.collectAsStateWithLifecycle()
                    PageList(
                        R.string.browser_history, R.string.browser_no_history, history,
                        onOpen = { tabs.load(it); close() },
                        onDelete = { viewModel.delete(it) },
                    )
                }
                Panel.MEDIA -> MediaList(tab.media) { url ->
                    onMediaDownload(url)
                    close()
                }
                Panel.NONE -> Unit
            }
        }
    }

    if (linkUrl != null) {
        ModalBottomSheet(onDismissRequest = { onLink(LinkAction.DISMISS) }) {
            Text(
                linkUrl, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            MenuItem(R.string.browser_download_link) { onLink(LinkAction.DOWNLOAD) }
            MenuItem(R.string.browser_open_new_tab) { onLink(LinkAction.NEW_TAB) }
            MenuItem(R.string.browser_copy_link) { onLink(LinkAction.COPY) }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ErrorPage(error: PageError, onRetry: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.browser_error_title), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(if (error == PageError.SSL) R.string.browser_error_ssl else R.string.browser_error_network),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
        }
    }
}

@Composable
private fun Web(tabs: Tabs, tab: Tab) {
    val web = remember { tabs.webView(tab) }
    DisposableEffect(web) {
        web.onResume()
        onDispose { if (tab.web === web) web.onPause() }
    }
    AndroidView(
        factory = { FrameLayout(it) },
        update = { frame ->
            if (frame.getChildAt(0) !== web) {
                frame.removeAllViews()
                (web.parent as? ViewGroup)?.removeView(web)
                frame.addView(web, FrameLayout.LayoutParams(-1, -1))
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun AddressBar(tabs: Tabs, tab: Tab) {
    val focus = LocalFocusManager.current
    var editing by remember { mutableStateOf(false) }
    var text by remember(tab.id) { mutableStateOf(TextFieldValue()) }
    val shown = if (editing) text else TextFieldValue(tab.url.removePrefix("https://"))

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                value = shown,
                onValueChange = { text = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = {
                    tabs.load(text.text)
                    focus.clearFocus()
                }),
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp, vertical = 12.dp)
                    .onFocusChanged {
                        if (it.isFocused && !editing) text = TextFieldValue(tab.url, TextRange(0, tab.url.length))
                        editing = it.isFocused
                    },
                decorationBox = { field ->
                    if (shown.text.isEmpty()) {
                        Text(stringResource(R.string.browser_address_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    field()
                },
            )
            if (tab.url.isNotEmpty()) {
                IconButton(onClick = { tab.web?.reload() }) {
                    Icon(Icons.Default.Refresh, stringResource(R.string.browser_reload))
                }
            }
        }
    }
}

@Composable
private fun Toolbar(tabs: Tabs, tab: Tab, onPanel: (Panel) -> Unit) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().navigationBarsPadding(), Arrangement.SpaceAround, Alignment.CenterVertically) {
        IconButton(onClick = { tab.web?.goBack() }, enabled = tab.canGoBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
        }
        IconButton(onClick = { tab.web?.goForward() }, enabled = tab.canGoForward) {
            Icon(Icons.AutoMirrored.Filled.ArrowForward, stringResource(R.string.browser_forward))
        }
        IconButton(onClick = { onPanel(Panel.TABS) }) {
            Box(
                Modifier.size(22.dp).border(2.dp, MaterialTheme.colorScheme.onSurface, MaterialTheme.shapes.small),
                Alignment.Center,
            ) {
                Text("${tabs.list.size}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            }
        }
        if (tab.media.isNotEmpty()) {
            IconButton(onClick = { onPanel(Panel.MEDIA) }) {
                BadgedBox(badge = { Badge { Text("${tab.media.size}") } }) {
                    Icon(Icons.Default.PlayArrow, stringResource(R.string.browser_media))
                }
            }
        }
        IconButton(onClick = { context.startActivity(Intent(context, MainActivity::class.java)) }) {
            Icon(Icons.Default.Download, stringResource(R.string.title_downloads))
        }
        IconButton(onClick = { onPanel(Panel.MENU) }) {
            Icon(Icons.Default.MoreVert, stringResource(R.string.browser_menu))
        }
    }
}

@Composable
private fun FindBar(tab: Tab, onClose: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    DisposableEffect(tab.web) {
        val web = tab.web
        web?.setFindListener { active, count, done ->
            if (done) result = if (count == 0) "0/0" else "${active + 1}/$count"
        }
        onDispose { web?.clearMatches() }
    }
    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            value = text,
            onValueChange = {
                text = it
                tab.web?.findAllAsync(it)
            },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier.weight(1f),
            decorationBox = { field ->
                if (text.isEmpty()) {
                    Text(stringResource(R.string.browser_find), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                field()
            },
        )
        Text(result, style = MaterialTheme.typography.bodySmall)
        IconButton(onClick = { tab.web?.findNext(false) }) {
            Icon(Icons.Default.KeyboardArrowUp, stringResource(R.string.browser_previous))
        }
        IconButton(onClick = { tab.web?.findNext(true) }) {
            Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.browser_next))
        }
        IconButton(onClick = onClose) { Icon(Icons.Default.Close, stringResource(R.string.browser_close_find)) }
    }
}

@Composable
private fun MediaList(media: List<String>, onSelect: (String) -> Unit) {
    LazyColumn(Modifier.fillMaxWidth()) {
        item {
            Text(
                stringResource(R.string.browser_media_title),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(16.dp),
            )
        }
        itemsIndexed(media, key = { _, url -> url }) { _, url ->
            Row(
                Modifier.fillMaxWidth().clickable { onSelect(url) }.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(url, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun StartPage(bookmarks: List<Page>, onOpen: (String) -> Unit, onDelete: (Page) -> Unit) {
    PageList(R.string.browser_bookmarks, R.string.browser_no_bookmarks, bookmarks, onOpen, onDelete)
}

/** Ketuk untuk membuka, tekan lama atau tombol silang untuk menghapus. */
@Composable
private fun PageList(title: Int, empty: Int, pages: List<Page>, onOpen: (String) -> Unit, onDelete: (Page) -> Unit) {
    LazyColumn(Modifier.fillMaxWidth()) {
        item {
            Text(
                stringResource(title),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(16.dp),
            )
            if (pages.isEmpty()) {
                Text(
                    stringResource(empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 32.dp),
                )
            }
        }
        itemsIndexed(pages, key = { _, page -> page.url }) { _, page ->
            Row(
                Modifier.combinedClickable(onClick = { onOpen(page.url) }, onLongClick = { onDelete(page) }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(page.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        page.url, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { onDelete(page) }) { Icon(Icons.Default.Close, stringResource(R.string.delete)) }
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        }
    }
}

@Composable
private fun TabList(tabs: Tabs, onClose: () -> Unit) {
    LazyColumn(Modifier.fillMaxWidth()) {
        itemsIndexed(tabs.list, key = { _, tab -> tab.id }) { position, tab ->
            Row(
                Modifier.clickable { tabs.select(position); onClose() }.padding(start = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    tab.title.ifBlank { tab.url.ifBlank { stringResource(R.string.browser_new_tab) } },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = if (position == tabs.index) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { tabs.close(position) }) {
                    Icon(Icons.Default.Close, stringResource(R.string.browser_close_tab))
                }
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        }
        item {
            MenuItem(R.string.browser_new_tab) { tabs.open(); onClose() }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Menu(
    tabs: Tabs,
    viewModel: BrowserViewModel,
    bookmarks: List<Page>,
    onPanel: (Panel) -> Unit,
    onFind: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val tab = tabs.current
    val clearConfirmation = remember { ClearDataConfirmation() }
    fun clearData() {
        viewModel.clearHistory()
        CookieManager.getInstance().removeAllCookies(null)
        WebStorage.getInstance().deleteAllData()
        tab.web?.clearCache(true)
        tab.web?.clearHistory()
        tab.canGoBack = false
        tab.canGoForward = false
        onClose()
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        if (tab.url.startsWith("http")) {
            val saved = bookmarks.any { it.url == tab.url }
            MenuItem(if (saved) R.string.browser_remove_bookmark else R.string.browser_add_bookmark) {
                viewModel.toggleBookmark(tab.url, tab.title.ifBlank { tab.url })
                onClose()
            }
            MenuItem(R.string.browser_find, onClick = onFind)
            MenuItem(R.string.share) {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, tab.url)
                context.startActivity(Intent.createChooser(send, null))
                onClose()
            }
            MenuItem(R.string.browser_home) { tabs.goHome(); onClose() }
        }
        MenuItem(R.string.browser_new_tab) { tabs.open(); onClose() }
        MenuItem(R.string.browser_bookmarks) { onPanel(Panel.BOOKMARKS) }
        MenuItem(R.string.browser_history) { onPanel(Panel.HISTORY) }
        HorizontalDivider()
        SwitchItem(R.string.browser_desktop, tab.desktop) { tabs.toggleDesktop() }
        SwitchItem(R.string.browser_block_ads, tabs.blockAds) { tabs.blockAds = it }
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.browser_engine), Modifier.weight(1f))
            TextButton(onClick = {
                tabs.engine = SearchEngine.entries[(tabs.engine.ordinal + 1) % SearchEngine.entries.size]
            }) { Text(tabs.engine.label) }
        }
        HorizontalDivider()
        MenuItem(R.string.browser_clear_data) { clearConfirmation.request() }
    }
    if (clearConfirmation.pending) {
        AlertDialog(
            onDismissRequest = { clearConfirmation.dismiss() },
            title = { Text(stringResource(R.string.browser_clear_data_title)) },
            text = { Text(stringResource(R.string.browser_clear_data_body)) },
            confirmButton = {
                TextButton(onClick = {
                    if (clearConfirmation.confirm()) clearData()
                }) { Text(stringResource(R.string.browser_clear_data_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { clearConfirmation.dismiss() }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun MenuItem(label: Int, onClick: () -> Unit) {
    Text(
        stringResource(label),
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
    )
}

@Composable
private fun SwitchItem(label: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f))
        Switch(checked, onChange)
    }
}
