package com.fluxbox.app.browser

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fluxbox.app.R
import com.fluxbox.app.core.HeaderParser
import com.fluxbox.app.ui.AddDraft
import com.fluxbox.app.ui.AddSheet
import com.fluxbox.app.ui.FluxboxTheme
import com.fluxbox.app.ui.MainViewModel
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class BrowserActivity : ComponentActivity(), BrowserHost {
    private val downloads: MainViewModel by viewModels()
    private val browser: BrowserViewModel by viewModels()
    private lateinit var tabs: Tabs

    private var linkUrl by mutableStateOf<String?>(null)
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var fullscreen: Pair<View, WebChromeClient.CustomViewCallback>? = null

    private val filePicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        fileCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(it.resultCode, it.data))
        fileCallback = null
    }

    private val leaveFullscreen = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() = exitFullscreen()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        tabs = Tabs(this, this)
        setContent {
            val settings by downloads.settings.collectAsStateWithLifecycle()
            val draft by downloads.draft.collectAsStateWithLifecycle()
            FluxboxTheme(settings.theme) {
                BrowserScreen(tabs, browser, linkUrl, ::onLinkAction, ::downloadMedia)
                draft?.let { AddSheet(it, downloads::setDraft, downloads::submit) }
            }
        }
    }

    override fun onPause() {
        tabs.current.web?.onPause()
        tabs.save()
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        tabs.current.web?.onResume()
    }

    override fun onDestroy() {
        tabs.destroyAll()
        super.onDestroy()
    }

    /** Unduhan selalu dikonfirmasi lewat formulir yang sama dengan layar utama. */
    override fun download(url: String, userAgent: String, disposition: String?, mime: String?, referer: String?) {
        if (!url.startsWith("http", ignoreCase = true)) {
            toast(R.string.browser_unsupported_download)
            return
        }
        downloads.setDraft(
            AddDraft(
                url = url,
                fileName = HeaderParser.fileName(disposition, url, mime),
                connections = downloads.settings.value.connections,
                userAgent = userAgent,
                referer = referer.orEmpty(),
                cookie = CookieManager.getInstance().getCookie(url).orEmpty(),
            ),
        )
    }

    override fun linkMenu(url: String) {
        linkUrl = url
    }

    private fun downloadMedia(url: String) {
        val tab = tabs.current
        download(url, tab.web?.settings?.userAgentString.orEmpty(), null, null, tab.refererForDownload())
    }

    private fun onLinkAction(action: LinkAction) {
        val url = linkUrl ?: return
        linkUrl = null
        when (action) {
            LinkAction.NEW_TAB -> tabs.open(url, select = false)
            LinkAction.DOWNLOAD -> download(
                url, tabs.current.web?.settings?.userAgentString.orEmpty(), null, null,
                tabs.current.url.takeIf { it.startsWith("http") },
            )
            LinkAction.COPY -> getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("url", url))
            LinkAction.DISMISS -> Unit
        }
    }

    override fun chooseFile(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean {
        fileCallback?.onReceiveValue(null)
        fileCallback = callback
        return try {
            filePicker.launch(params.createIntent())
            true
        } catch (e: ActivityNotFoundException) {
            fileCallback = null
            false
        }
    }

    override fun enterFullscreen(view: View, callback: WebChromeClient.CustomViewCallback) {
        if (fullscreen != null) {
            callback.onCustomViewHidden()
            return
        }
        fullscreen = view to callback
        view.setBackgroundColor(android.graphics.Color.BLACK)
        (window.decorView as ViewGroup).addView(view, FrameLayout.LayoutParams(-1, -1))
        // Didaftarkan saat dipakai agar menang atas BackHandler milik layar.
        onBackPressedDispatcher.addCallback(this, leaveFullscreen)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun exitFullscreen() {
        val (view, callback) = fullscreen ?: return
        fullscreen = null
        leaveFullscreen.remove()
        (window.decorView as ViewGroup).removeView(view)
        WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
        callback.onCustomViewHidden()
    }

    override fun visited(url: String, title: String) {
        browser.visited(url, title)
    }

    private fun toast(text: Int) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    companion object {
        fun intent(context: android.content.Context): Intent =
            Intent(context, BrowserActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
