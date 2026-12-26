package com.fluxbox.app.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.View
import android.widget.Toast
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.fluxbox.app.R
import com.fluxbox.app.core.Address
import com.fluxbox.app.core.AdBlock
import com.fluxbox.app.core.IntentUrl
import com.fluxbox.app.core.MediaCollector
import com.fluxbox.app.core.SearchEngine
import com.fluxbox.app.core.TabData
import com.fluxbox.app.core.TabState
import com.fluxbox.app.core.desktopUserAgent
import java.io.ByteArrayInputStream

enum class PageError { NETWORK, SSL }

class Tab(val id: Long, url: String, title: String = "") {
    var url by mutableStateOf(url)
    var title by mutableStateOf(title)
    var progress by mutableIntStateOf(100)
    var canGoBack by mutableStateOf(false)
    var canGoForward by mutableStateOf(false)
    var desktop by mutableStateOf(false)
    var error by mutableStateOf<PageError?>(null)

    /** Halaman pembuka untuk tab popup, dipakai sebagai Referer unduhan. */
    var openerUrl by mutableStateOf<String?>(null)
    var openerTabId: Long? = null
    var shownPage by mutableStateOf(false)

    fun refererForDownload(): String? {
        val own = url.takeIf { it.startsWith("http") }
        return if (openerUrl != null && !shownPage) openerUrl else own ?: openerUrl
    }

    fun closeAfterDownload(): Boolean = openerUrl != null && !shownPage

    val media = mutableStateListOf<String>()
    private val mediaCollector = MediaCollector()
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    @Volatile private var mediaSession = 0

    /** Naik bila WebView harus dibuat ulang setelah proses render mati. */
    var generation by mutableIntStateOf(0)
    var web: WebView? = null

    fun resetMedia() {
        mediaSession++
        mediaCollector.clear()
        media.clear()
    }

    // Dipanggil dari shouldInterceptRequest yang berjalan di thread latar.
    fun offerMedia(url: String) {
        val session = mediaSession
        if (!mediaCollector.offer(url)) return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            if (session == mediaSession && url !in media) media.add(url)
        } else {
            mainHandler.post {
                if (session == mediaSession && url !in media) media.add(url)
            }
        }
    }
}

/** Hal yang hanya bisa dikerjakan Activity. */
interface BrowserHost {
    fun download(url: String, userAgent: String, disposition: String?, mime: String?, referer: String?)
    fun linkMenu(url: String)
    fun chooseFile(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean
    fun enterFullscreen(view: View, callback: WebChromeClient.CustomViewCallback)
    fun exitFullscreen()
    fun visited(url: String, title: String)
}

class Tabs(private val activity: Activity, private val host: BrowserHost) {
    private val prefs = activity.getSharedPreferences("browser", Context.MODE_PRIVATE)
    private var nextId = 0L

    val list = mutableStateListOf<Tab>()
    var index by mutableIntStateOf(0)
        private set
    val current: Tab get() = list[index.coerceIn(0, list.lastIndex)]

    private var engineState by mutableStateOf(
        SearchEngine.entries.firstOrNull { it.name == prefs.getString("engine", null) } ?: SearchEngine.GOOGLE,
    )
    var engine: SearchEngine
        get() = engineState
        set(value) {
            engineState = value
            prefs.edit().putString("engine", value.name).apply()
        }

    // Dibaca dari thread jaringan WebView.
    @Volatile private var blockFlag = prefs.getBoolean("adblock", true)
    private var blockState by mutableStateOf(blockFlag)
    var blockAds: Boolean
        get() = blockState
        set(value) {
            blockState = value
            blockFlag = value
            prefs.edit().putBoolean("adblock", value).apply()
            current.web?.reload()
        }

    init {
        for (saved in TabState.decode(prefs.getString("tabs", null))) {
            list += Tab(nextId++, saved.url, saved.title)
        }
        if (list.isEmpty()) list += Tab(nextId++, "")
        index = prefs.getInt("index", 0).coerceIn(0, list.lastIndex)
    }

    fun save() {
        prefs.edit()
            .putString("tabs", TabState.encode(list.map { TabData(it.url, it.title) }))
            .putInt("index", index)
            .apply()
    }

    fun select(position: Int) {
        index = position.coerceIn(0, list.lastIndex)
        save()
    }

    fun open(url: String = "", select: Boolean = true) {
        list += Tab(nextId++, url)
        if (select) index = list.lastIndex
        save()
    }

    fun close(position: Int) {
        val tab = list.removeAt(position)
        destroy(tab)
        if (list.isEmpty()) list += Tab(nextId++, "")
        if (position < index) index--
        index = index.coerceIn(0, list.lastIndex)
        save()
    }

    private fun closePopup(tab: Tab) {
        val position = list.indexOf(tab)
        if (position < 0) return
        val wasCurrent = position == index
        val openerId = tab.openerTabId
        close(position)
        if (wasCurrent) {
            val target = TabSelection.openerIndex(list.map { it.id }, openerId)
            if (target != null) {
                index = target
                save()
            }
        }
    }

    fun load(input: String) {
        val url = Address.resolve(input, engine)
        if (url.isEmpty()) return
        val tab = current
        tab.url = url
        tab.title = ""
        tab.error = null
        tab.web?.loadUrl(url)
        save()
    }

    fun goHome() {
        val tab = current
        destroy(tab)
        tab.url = ""
        tab.title = ""
        tab.error = null
        tab.resetMedia()
        tab.progress = 100
        tab.canGoBack = false
        tab.canGoForward = false
        save()
    }

    fun toggleDesktop() {
        val tab = current
        tab.desktop = !tab.desktop
        tab.web?.let {
            applyUserAgent(it, tab.desktop)
            it.reload()
        }
    }

    fun destroyAll() = list.forEach(::destroy)

    private fun destroy(tab: Tab) {
        val web = tab.web ?: return
        tab.web = null
        (web.parent as? android.view.ViewGroup)?.removeView(web)
        web.destroy()
    }

    private fun applyUserAgent(web: WebView, desktop: Boolean) {
        val standard = WebSettings.getDefaultUserAgent(activity)
        web.settings.userAgentString = if (desktop) desktopUserAgent(standard) else standard
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    fun webView(tab: Tab): WebView = tab.web ?: WebView(activity).also { web ->
        tab.web = web
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            setSupportMultipleWindows(true)
            // Halaman web tidak boleh membaca file atau content provider lokal.
            allowFileAccess = false
            allowContentAccess = false
        }
        applyUserAgent(web, tab.desktop)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false)
        web.webViewClient = client(tab)
        web.webChromeClient = chrome(tab)
        web.setDownloadListener { url, userAgent, disposition, mime, _ ->
            tab.offerMedia(url)
            host.download(url, userAgent, disposition, mime, tab.refererForDownload())
            if (tab.closeAfterDownload()) {
                web.post { if (tab.closeAfterDownload()) closePopup(tab) }
            }
        }
        web.setOnLongClickListener {
            val hit = web.hitTestResult
            val url = hit.extra?.takeIf {
                it.startsWith("http") && (hit.type == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                    hit.type == WebView.HitTestResult.IMAGE_TYPE ||
                    hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE)
            }
            url?.let(host::linkMenu)
            url != null
        }
        if (tab.url.isNotEmpty()) web.loadUrl(tab.url)
    }

    private fun client(tab: Tab) = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val scheme = request.url.scheme?.lowercase()
            if (scheme == "http" || scheme == "https" || scheme == "about") return false
            if (scheme == "intent") {
                val fallback = IntentUrl.fallbackUrl(request.url.toString())
                if (fallback != null) {
                    view.loadUrl(fallback)
                } else {
                    Toast.makeText(activity, R.string.browser_intent_unsupported, Toast.LENGTH_LONG).show()
                }
                return true
            }
            if (request.hasGesture() && scheme in listOf("mailto", "tel", "sms", "market")) {
                runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
            }
            return true
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            tab.offerMedia(request.url.toString())
            if (!blockFlag || request.isForMainFrame || !AdBlock.isBlocked(request.url.host)) return null
            return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            tab.resetMedia()
            tab.url = url
            tab.title = ""
            tab.error = null
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) tab.error = PageError.NETWORK
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            tab.error = PageError.SSL
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            tab.url = url
            tab.canGoBack = view.canGoBack()
            tab.canGoForward = view.canGoForward()
        }

        override fun onPageCommitVisible(view: WebView, url: String) {
            if (url.startsWith("http")) tab.shownPage = true
        }

        override fun onPageFinished(view: WebView, url: String) {
            tab.canGoBack = view.canGoBack()
            tab.canGoForward = view.canGoForward()
            if (url.startsWith("http")) host.visited(url, view.title.orEmpty().ifBlank { url })
            save()
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            destroy(tab)
            tab.resetMedia()
            tab.generation++
            return true
        }
    }

    private fun chrome(tab: Tab) = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            tab.progress = newProgress
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            tab.title = title.orEmpty()
        }

        // Popup hanya dibuka sebagai tab bila berasal dari ketukan pengguna.
        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            if (!isUserGesture) return false
            val opener = view.url?.takeIf { it.startsWith("http") }
                ?: tab.url.takeIf { it.startsWith("http") }
            open("")
            val popup = current
            popup.openerUrl = opener
            popup.openerTabId = tab.id
            // WebView popup tidak boleh pernah memuat apa pun sebelum diserahkan.
            val web = webView(popup)
            popup.url = "about:blank"
            (resultMsg.obj as WebView.WebViewTransport).webView = web
            resultMsg.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView) {
            window.post {
                val position = list.indexOf(tab)
                if (position >= 0) close(position)
            }
        }

        override fun onShowFileChooser(
            webView: WebView,
            filePathCallback: ValueCallback<Array<Uri>>,
            fileChooserParams: FileChooserParams,
        ) = host.chooseFile(filePathCallback, fileChooserParams)

        override fun onShowCustomView(view: View, callback: CustomViewCallback) = host.enterFullscreen(view, callback)

        override fun onHideCustomView() = host.exitFullscreen()
    }
}
