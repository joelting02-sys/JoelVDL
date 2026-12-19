package com.joel.videodl

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Message
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.joel.videodl.ui.theme.BadgeTone
import com.joel.videodl.ui.theme.PaneloBadge
import com.joel.videodl.ui.theme.PaneloCard
import com.joel.videodl.ui.theme.PaneloHairline
import com.joel.videodl.ui.theme.PaneloTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

data class SniffedMedia(
    val url: String,
    val pageUrl: String,
    val pageTitle: String,
    val type: String,
    val sizeBytes: Long = -1L
)

class BrowserActivity : ComponentActivity() {

    private val sniffedMedia = mutableStateListOf<SniffedMedia>()
    private val probedUrls = ConcurrentHashMap.newKeySet<String>()
    private var webViewRef: WebView? = null
    private var popupWebView by mutableStateOf<WebView?>(null)
    private var currentPageUrl by mutableStateOf("https://x.com")
    private var currentPageTitle by mutableStateOf("")
    private var lastMainUrl: String = ""
    private var desktopMode by mutableStateOf(false)
    private lateinit var mobileCleanUa: String

    private val mediaIncludeRegex = Regex("""(?i)\.(m3u8|mpd|mp4|webm|flv|mov|m4v|mkv|mp3|m4a)(\?|$)""")
    private val mediaExcludeRegex = Regex("""(?i)(\.ts(\?|$)|\.m4s(\?|$)|/seg\b|frag|init\.mp4|/aud/|/0/0/|range=|~tplv)""")

    private inner class SniffBridge {
        @JavascriptInterface
        fun reportMedia(rawUrl: String) {
            if (isCandidateMediaUrl(rawUrl)) {
                tryAddSniffedUrl(rawUrl, currentPageUrl, currentPageTitle)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        mobileCleanUa = sanitizeWebViewUa(
            runCatching { WebSettings.getDefaultUserAgent(this) }.getOrDefault("")
        )

        val initialUrl = intent.getStringExtra(EXTRA_START_URL)
            ?.takeIf { it.isNotBlank() }
            ?: "https://x.com"
        val returnUrl = intent.getStringExtra(EXTRA_RETURN_URL)?.takeIf { it.isNotBlank() }
        desktopMode = intent.getBooleanExtra(EXTRA_DESKTOP_MODE, false)
        currentPageUrl = initialUrl
        lastMainUrl = initialUrl

        setContent {
            val themeMode by AppSettings.themeMode.collectAsState()
            val sysDark = isSystemInDarkTheme()
            val isDark = when (themeMode) {
                "dark" -> true
                "light" -> false
                else -> sysDark
            }
            SideEffect {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = !isDark
                controller.isAppearanceLightNavigationBars = !isDark
            }
            PaneloTheme(themeMode = themeMode) {
                BrowserScreen(initialUrl = initialUrl, returnUrl = returnUrl)
            }
        }
    }

    private fun activeUserAgent(): String = if (desktopMode) DESKTOP_CHROME_UA else mobileCleanUa

    private fun isCandidateMediaUrl(url: String): Boolean {
        return mediaIncludeRegex.containsMatchIn(url) ||
            url.contains("video.twimg.com/", ignoreCase = true) ||
            url.contains("douyinvod.com/", ignoreCase = true) ||
            url.contains("sns-video-", ignoreCase = true) ||
            url.contains("bilivideo.com/", ignoreCase = true)
    }

    private fun normalizeInputToUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "https://x.com"
        LinkExtractor.extractFirstUrl(trimmed)?.let { return it }
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return trimmed
        }
        return if (!trimmed.contains(' ') && trimmed.contains('.')) {
            "https://$trimmed"
        } else {
            "https://www.google.com/search?q=${Uri.encode(trimmed)}"
        }
    }

    private fun tryAddSniffedUrl(url: String?, pageUrl: String, pageTitle: String) {
        if (url.isNullOrBlank()) return
        if (url.startsWith("blob:", ignoreCase = true) || url.startsWith("data:", ignoreCase = true)) return
        if (mediaExcludeRegex.containsMatchIn(url)) return
        if (!probedUrls.add(url)) return

        val match = mediaIncludeRegex.find(url)
        val ext = match?.groupValues?.getOrNull(1)?.lowercase() ?: "video"
        val isManifest = ext == "m3u8" || ext == "mpd" || FormatOptions.isManifestUrl(url)

        if (isManifest) {
            runOnUiThread {
                if (sniffedMedia.none { it.url == url }) {
                    sniffedMedia.add(
                        SniffedMedia(
                            url = url,
                            pageUrl = pageUrl,
                            pageTitle = pageTitle.ifBlank { AppStrings.tr("Sniffed Stream", "嗅探媒体流") },
                            type = if (ext == "mpd") "dash" else "hls",
                            sizeBytes = -1L
                        )
                    )
                }
            }
            return
        }

        // Async probe direct streams to filter <32KB fake init headers / HTML responses & capture file size
        val ua = activeUserAgent()
        val cookie = runCatching { CookieManager.getInstance().getCookie(url) ?: CookieManager.getInstance().getCookie(pageUrl) }.getOrNull()
        lifecycleScope.launch(Dispatchers.IO) {
            var probedSize = -1L
            var contentType: String? = null
            var shouldDrop = false
            try {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6_000
                    readTimeout = 6_000
                    instanceFollowRedirects = true
                    requestMethod = "GET"
                    setRequestProperty("Range", "bytes=0-0")
                    setRequestProperty("User-Agent", ua)
                    if (pageUrl.startsWith("http")) setRequestProperty("Referer", pageUrl)
                    if (!cookie.isNullOrBlank()) setRequestProperty("Cookie", cookie)
                }
                try {
                    val code = conn.responseCode
                    contentType = conn.contentType
                    if (code == 206 || code == 200) {
                        val cr = conn.getHeaderField("Content-Range")
                        probedSize = parseTotalFromContentRange(cr) ?: conn.contentLengthLong
                        if (isSmallOrFakeSegment(url, probedSize, contentType)) {
                            shouldDrop = true
                        }
                    } else if (code in 200..299) {
                        probedSize = conn.contentLengthLong
                    }
                    // Keep stream on 403/401/network timeout (CDNs sometimes block Range probes without exact headers)
                } finally {
                    conn.disconnect()
                }
            } catch (_: Exception) {
                // Keep candidate when probe times out
            }

            if (!shouldDrop) {
                runOnUiThread {
                    if (sniffedMedia.none { it.url == url }) {
                        sniffedMedia.add(
                            SniffedMedia(
                                url = url,
                                pageUrl = pageUrl,
                                pageTitle = pageTitle.ifBlank { AppStrings.tr("Sniffed Video", "嗅探视频") },
                                type = ext,
                                sizeBytes = probedSize
                            )
                        )
                    }
                }
            }
        }
    }

    private fun parseTotalFromContentRange(header: String?): Long? {
        if (header.isNullOrBlank()) return null
        val slash = header.lastIndexOf('/')
        if (slash < 0) return null
        return header.substring(slash + 1).trim().toLongOrNull()
    }

    private fun injectMseSniffHook(webView: WebView?) {
        val hookJs = """
            (function() {
                if (window.__joelSniffHooked) return;
                window.__joelSniffHooked = true;
                var mediaRe = /\.(m3u8|mpd|mp4|webm|m4a|mp3)(\?|${'$'})|video\.twimg\.com|douyinvod\.com|sns-video-|bilivideo\.com/i;
                function report(u) {
                    try {
                        if (typeof u === 'string' && mediaRe.test(u) && window.JoelSniff) {
                            window.JoelSniff.reportMedia(u);
                        }
                    } catch (e) {}
                }
                if (window.fetch) {
                    var origFetch = window.fetch;
                    window.fetch = function(input) {
                        var u = (typeof input === 'string') ? input : (input && input.url ? input.url : '');
                        report(u);
                        return origFetch.apply(this, arguments);
                    };
                }
                var origOpen = XMLHttpRequest.prototype.open;
                XMLHttpRequest.prototype.open = function(method, url) {
                    report(url);
                    return origOpen.apply(this, arguments);
                };
            })();
        """.trimIndent()
        webView?.evaluateJavascript(hookJs, null)
    }

    private fun inspectDomMedia(webView: WebView?) {
        val wv = webView ?: return
        val pageUrl = wv.url ?: currentPageUrl
        val pageTitle = wv.title ?: currentPageTitle
        val js = """
            (function() {
                var list = [];
                var els = document.querySelectorAll('video, source, audio');
                for (var i = 0; i < els.length; i++) {
                    var s = els[i].currentSrc || els[i].src || '';
                    if (s && s.indexOf('blob:') !== 0) list.push(s);
                }
                return JSON.stringify(list);
            })();
        """.trimIndent()
        wv.evaluateJavascript(js) { rawResult ->
            if (rawResult.isNullOrBlank() || rawResult == "null") return@evaluateJavascript
            try {
                val unquoted = if (rawResult.startsWith("\"") && rawResult.endsWith("\"")) {
                    org.json.JSONTokener(rawResult).nextValue().toString()
                } else {
                    rawResult
                }
                val arr = JSONArray(unquoted)
                for (i in 0 until arr.length()) {
                    val src = arr.optString(i)
                    if (src.startsWith("http://") || src.startsWith("https://")) {
                        tryAddSniffedUrl(src, pageUrl, pageTitle)
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureCommonSettings(wv: WebView) {
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            useWideViewPort = true
            loadWithOverviewMode = true
            userAgentString = activeUserAgent()
        }
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(wv, true)
    }

    private fun closePopupWebView() {
        val p = popupWebView
        popupWebView = null
        runCatching { CookieManager.getInstance().flush() }
        if (p != null) {
            p.url?.let { CookieStore.exportFromWebView(this, it) }
            runCatching { p.destroy() }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @SuppressLint("SetJavaScriptEnabled")
    @Composable
    private fun BrowserScreen(initialUrl: String, returnUrl: String?) {
        val c = PaneloTheme.colors
        var addressText by remember { mutableStateOf(initialUrl) }
        var showSheet by remember { mutableStateOf(false) }
        val focusManager = LocalFocusManager.current

        BackHandler(enabled = popupWebView != null || webViewRef?.canGoBack() == true) {
            val popup = popupWebView
            if (popup != null) {
                if (popup.canGoBack()) popup.goBack() else closePopupWebView()
            } else {
                webViewRef?.goBack()
            }
        }

        LaunchedEffect(Unit) {
            while (true) {
                delay(2800L)
                inspectDomMedia(webViewRef)
            }
        }

        Scaffold(
            containerColor = c.background,
            bottomBar = {
                Surface(color = c.card) {
                    Column(
                        modifier = Modifier
                            .navigationBarsPadding()
                            .imePadding()
                    ) {
                        PaneloHairline()
                        // Row 1: Bottom thumb-zone navigation & smart address bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            IconButton(
                                onClick = {
                                    if (popupWebView != null) {
                                        closePopupWebView()
                                    } else if (webViewRef?.canGoBack() == true) {
                                        webViewRef?.goBack()
                                    } else {
                                        finish()
                                    }
                                },
                                modifier = Modifier.size(38.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr("Back", "返回"), modifier = Modifier.size(20.dp))
                            }

                            OutlinedTextField(
                                value = addressText,
                                onValueChange = { addressText = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodySmall,
                                placeholder = { Text(tr("URL or search", "输入网址或搜索"), fontSize = 12.5.sp) },
                                shape = RoundedCornerShape(8.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = c.muted,
                                    unfocusedContainerColor = c.muted,
                                    focusedBorderColor = c.accent,
                                    unfocusedBorderColor = c.border
                                ),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(
                                    onGo = {
                                        focusManager.clearFocus()
                                        val target = normalizeInputToUrl(addressText)
                                        addressText = target
                                        webViewRef?.loadUrl(target)
                                    }
                                ),
                                modifier = Modifier.weight(1f)
                            )

                            IconButton(
                                onClick = {
                                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    val clipText = cm?.primaryClip?.takeIf { it.itemCount > 0 }
                                        ?.getItemAt(0)?.coerceToText(this@BrowserActivity)?.toString().orEmpty()
                                    if (clipText.isNotBlank()) {
                                        val target = normalizeInputToUrl(clipText)
                                        addressText = target
                                        focusManager.clearFocus()
                                        webViewRef?.loadUrl(target)
                                    } else {
                                        Toast.makeText(this@BrowserActivity, AppStrings.tr("Clipboard is empty", "剪贴板为空"), Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.size(38.dp)
                            ) {
                                Icon(Icons.Outlined.ContentPaste, contentDescription = tr("Paste & Go", "粘贴访问"), modifier = Modifier.size(18.dp))
                            }

                            IconButton(
                                onClick = { webViewRef?.reload() },
                                modifier = Modifier.size(38.dp)
                            ) {
                                Icon(Icons.Outlined.Refresh, contentDescription = tr("Refresh", "刷新"), modifier = Modifier.size(19.dp))
                            }

                            IconButton(
                                onClick = { finish() },
                                modifier = Modifier.size(38.dp)
                            ) {
                                Icon(Icons.Outlined.Close, contentDescription = tr("Close", "关闭"), modifier = Modifier.size(19.dp))
                            }
                        }

                        // Row 2: UA Toggle + Save Cookie & Parse + Sniffed Media Drawer
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp)
                                .padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (desktopMode) c.accentSoftBg else c.muted)
                                    .border(1.dp, if (desktopMode) c.accentSoftBorder else c.border, RoundedCornerShape(8.dp))
                                    .clickable {
                                        desktopMode = !desktopMode
                                        webViewRef?.settings?.userAgentString = activeUserAgent()
                                        webViewRef?.reload()
                                        Toast.makeText(
                                            this@BrowserActivity,
                                            if (desktopMode) AppStrings.tr("Desktop UA", "已切换桌面版 UA") else AppStrings.tr("Mobile UA", "已切换移动版 UA"),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                            ) {
                                Icon(
                                    imageVector = if (desktopMode) Icons.Outlined.DesktopWindows else Icons.Outlined.PhoneAndroid,
                                    contentDescription = tr("Switch UA", "切换 UA"),
                                    tint = if (desktopMode) c.accentSoftFg else c.foreground,
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            OutlinedButton(
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                onClick = {
                                    runCatching { CookieManager.getInstance().flush() }
                                    val target = webViewRef?.url ?: currentPageUrl
                                    CookieStore.exportFromWebView(this@BrowserActivity, target)
                                    setResult(RESULT_OK, Intent().putExtra(EXTRA_PARSE_URL, returnUrl ?: target))
                                    finish()
                                },
                                modifier = Modifier.weight(1f).height(40.dp)
                            ) {
                                Text(tr("Save Cookie & Parse", "存 Cookie 并解析"), maxLines = 1, fontSize = 12.5.sp)
                            }

                            val count = sniffedMedia.size
                            Button(
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                onClick = { showSheet = true },
                                colors = if (count > 0) {
                                    ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = Color.White)
                                } else {
                                    ButtonDefaults.buttonColors(containerColor = c.muted, contentColor = c.mutedForeground)
                                },
                                modifier = Modifier.weight(0.88f).height(40.dp)
                            ) {
                                Text(
                                    if (count > 0) tr("Sniffed ($count)", "嗅探 ($count)")
                                    else tr("Sniff (0)", "嗅探 (0)"),
                                    maxLines = 1,
                                    fontSize = 12.5.sp
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(innerPadding)
            ) {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            configureCommonSettings(this)
                            addJavascriptInterface(SniffBridge(), "JoelSniff")

                            webChromeClient = object : WebChromeClient() {
                                override fun onReceivedTitle(view: WebView?, title: String?) {
                                    if (!title.isNullOrBlank()) currentPageTitle = title
                                }

                                override fun onCreateWindow(
                                    view: WebView?,
                                    isDialog: Boolean,
                                    isUserGesture: Boolean,
                                    resultMsg: Message?
                                ): Boolean {
                                    val child = WebView(ctx).apply {
                                        configureCommonSettings(this)
                                        webChromeClient = object : WebChromeClient() {
                                            override fun onCloseWindow(window: WebView?) {
                                                closePopupWebView()
                                            }
                                        }
                                        webViewClient = object : WebViewClient() {
                                            override fun shouldOverrideUrlLoading(v: WebView?, req: WebResourceRequest?): Boolean {
                                                val scheme = req?.url?.scheme?.lowercase().orEmpty()
                                                return scheme !in setOf("http", "https", "about", "javascript", "data", "blob")
                                            }

                                            override fun onPageFinished(v: WebView?, url: String?) {
                                                runCatching { CookieManager.getInstance().flush() }
                                                if (!url.isNullOrBlank()) {
                                                    CookieStore.exportFromWebView(this@BrowserActivity, url)
                                                }
                                            }
                                        }
                                    }
                                    popupWebView = child
                                    val transport = resultMsg?.obj as? WebView.WebViewTransport
                                    transport?.webView = child
                                    resultMsg?.sendToTarget()
                                    return true
                                }

                                override fun onCloseWindow(window: WebView?) {
                                    closePopupWebView()
                                }
                            }

                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                    val scheme = request?.url?.scheme?.lowercase().orEmpty()
                                    return scheme !in setOf("http", "https", "about", "javascript", "data", "blob")
                                }

                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    if (!url.isNullOrBlank() && url != lastMainUrl) {
                                        lastMainUrl = url
                                        currentPageUrl = url
                                        addressText = url
                                        sniffedMedia.clear()
                                        probedUrls.clear()
                                    }
                                    injectMseSniffHook(view)
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    runCatching { CookieManager.getInstance().flush() }
                                    if (!url.isNullOrBlank()) {
                                        currentPageUrl = url
                                        addressText = url
                                        CookieStore.exportFromWebView(this@BrowserActivity, url)
                                    }
                                    currentPageTitle = view?.title.orEmpty()
                                    injectMseSniffHook(view)
                                    inspectDomMedia(view)
                                }

                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): WebResourceResponse? {
                                    val reqUrl = request?.url?.toString()
                                    if (!reqUrl.isNullOrBlank() && isCandidateMediaUrl(reqUrl)) {
                                        tryAddSniffedUrl(reqUrl, currentPageUrl, currentPageTitle)
                                    }
                                    return super.shouldInterceptRequest(view, request)
                                }
                            }

                            loadUrl(initialUrl)
                            webViewRef = this
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                // Embedded OAuth popup window overlay (Google Sign-In / X OAuth / Bilibili login)
                popupWebView?.let { childWebView ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(c.background)
                    ) {
                        AndroidView(
                            factory = { childWebView },
                            modifier = Modifier.weight(1f).fillMaxWidth()
                        )
                        PaneloHairline()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(c.card)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = tr("Sign-In Popup Window", "授权登录弹窗"),
                                style = MaterialTheme.typography.labelLarge,
                                color = c.mutedForeground
                            )
                            OutlinedButton(
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                onClick = { closePopupWebView() },
                                modifier = Modifier.height(34.dp)
                            ) {
                                Text(tr("Close Popup", "关闭弹窗"), fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        if (showSheet) {
            ModalBottomSheet(onDismissRequest = { showSheet = false }, containerColor = c.card) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(tr("Sniffed Streams (${sniffedMedia.size})", "嗅探到的媒体流 (${sniffedMedia.size})"), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))

                    if (sniffedMedia.isEmpty()) {
                        Text(
                            text = tr("No media streams detected yet. Play the video on the page first.", "尚未检测到媒体流，请先点击播放视频后再试。"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.mutedForeground,
                            modifier = Modifier.padding(vertical = 24.dp)
                        )
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(sniffedMedia, key = { it.url }) { item ->
                                PaneloCard(backgroundColor = c.muted, contentPadding = PaddingValues(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            PaneloBadge(item.type.uppercase(), BadgeTone.ACCENT)
                                            if (item.sizeBytes > 0) {
                                                Text(
                                                    FormatOptions.formatBytes(item.sizeBytes),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = c.mutedForeground
                                                )
                                            }
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            text = item.url,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Button(
                                            shape = RoundedCornerShape(8.dp),
                                            onClick = {
                                                runCatching { CookieManager.getInstance().flush() }
                                                CookieStore.exportFromWebView(this@BrowserActivity, item.pageUrl)
                                                val isAudio = item.type.lowercase() in listOf("mp3", "m4a", "opus")
                                                val option = QualityOption(
                                                    id = "sniff",
                                                    label = AppStrings.tr("Sniffed Stream", "嗅探原始流"),
                                                    subtitle = item.type.uppercase(),
                                                    formatSelector = "bv*+ba/b",
                                                    isAudioOnly = isAudio,
                                                    estimatedBytes = item.sizeBytes.takeIf { it > 0 }
                                                )
                                                DownloadService.startDownload(
                                                    context = this@BrowserActivity,
                                                    url = item.url,
                                                    title = item.pageTitle,
                                                    option = option,
                                                    referer = item.pageUrl,
                                                    userAgent = activeUserAgent()
                                                )
                                                Toast.makeText(this@BrowserActivity, AppStrings.tr("Added to download queue", "已加入下载"), Toast.LENGTH_SHORT).show()
                                            }
                                        ) {
                                            Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(tr("Save", "下载"))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        closePopupWebView()
        webViewRef?.destroy()
        webViewRef = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_START_URL = "start_url"
        const val EXTRA_PARSE_URL = "parse_url"
        const val EXTRA_DESKTOP_MODE = "desktop_mode"
        const val EXTRA_RETURN_URL = "return_url"

        const val DESKTOP_CHROME_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        private val wvTokenRegex = Regex(""";\s*wv\b""")
        private val version4Regex = Regex("""Version/\d+\.\d+\s*""")

        fun sanitizeWebViewUa(rawUa: String): String {
            if (rawUa.isBlank()) {
                return "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
            }
            return rawUa
                .replace(wvTokenRegex, "")
                .replace(version4Regex, "")
                .replace(Regex("""\s{2,}"""), " ")
                .trim()
        }

        fun isSmallOrFakeSegment(url: String, contentLength: Long, contentType: String?): Boolean {
            if (FormatOptions.isManifestUrl(url)) return false
            val ct = contentType?.lowercase().orEmpty()
            if (ct.startsWith("text/html") || ct.startsWith("application/json") || ct.startsWith("text/plain")) {
                return true
            }
            if (contentLength in 1L..32_767L) return true
            return false
        }
    }
}
