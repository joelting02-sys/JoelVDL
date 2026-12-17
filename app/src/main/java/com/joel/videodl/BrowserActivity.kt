package com.joel.videodl

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.outlined.Download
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import com.joel.videodl.ui.theme.BadgeTone
import com.joel.videodl.ui.theme.PaneloBadge
import com.joel.videodl.ui.theme.PaneloCard
import com.joel.videodl.ui.theme.PaneloHairline
import com.joel.videodl.ui.theme.PaneloTheme
import kotlinx.coroutines.delay
import org.json.JSONArray

data class SniffedMedia(
    val url: String,
    val pageUrl: String,
    val pageTitle: String,
    val type: String
)

class BrowserActivity : ComponentActivity() {

    private val sniffedMedia = mutableStateListOf<SniffedMedia>()
    private var webViewRef: WebView? = null
    private var currentPageUrl by mutableStateOf("https://x.com")
    private var currentPageTitle by mutableStateOf("")
    private var lastMainUrl: String = ""

    private val mediaIncludeRegex = Regex("""(?i)\.(m3u8|mpd|mp4|webm|flv|mov|m4v|mkv|mp3|m4a)(\?|$)""")
    private val mediaExcludeRegex = Regex("""(?i)(\.ts(\?|$)|\.m4s|/seg|frag|init\.mp4|range=)""")

    private inner class SniffBridge {
        @JavascriptInterface
        fun reportMedia(rawUrl: String) {
            if (mediaIncludeRegex.containsMatchIn(rawUrl) || rawUrl.contains("video.twimg.com/")) {
                tryAddSniffedUrl(rawUrl, currentPageUrl, currentPageTitle)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val initialUrl = intent.getStringExtra(EXTRA_START_URL)
            ?.takeIf { it.isNotBlank() }
            ?: "https://x.com"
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
                BrowserScreen(initialUrl = initialUrl)
            }
        }
    }

    private fun normalizeInputToUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "https://x.com"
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

        val match = mediaIncludeRegex.find(url)
        val ext = match?.groupValues?.getOrNull(1)?.lowercase() ?: "video"

        runOnUiThread {
            if (sniffedMedia.none { it.url == url }) {
                sniffedMedia.add(
                    SniffedMedia(
                        url = url,
                        pageUrl = pageUrl,
                        pageTitle = pageTitle.ifBlank { "嗅探视频" },
                        type = ext
                    )
                )
            }
        }
    }

    private fun injectMseSniffHook(webView: WebView?) {
        val hookJs = """
            (function() {
                if (window.__joelSniffHooked) return;
                window.__joelSniffHooked = true;
                var mediaRe = /\.(m3u8|mpd|mp4|webm|m4a|mp3)(\?|${'$'})|video\.twimg\.com/i;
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

    @OptIn(ExperimentalMaterial3Api::class)
    @SuppressLint("SetJavaScriptEnabled")
    @Composable
    private fun BrowserScreen(initialUrl: String) {
        val c = PaneloTheme.colors
        var addressText by remember { mutableStateOf(initialUrl) }
        var showSheet by remember { mutableStateOf(false) }
        val focusManager = LocalFocusManager.current

        BackHandler(enabled = webViewRef?.canGoBack() == true) {
            webViewRef?.goBack()
        }

        LaunchedEffect(Unit) {
            while (true) {
                delay(2800L)
                inspectDomMedia(webViewRef)
            }
        }

        Scaffold(
            containerColor = c.background,
            topBar = {
                Surface(color = c.card) {
                    Column(modifier = Modifier.statusBarsPadding()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = {
                                if (webViewRef?.canGoBack() == true) webViewRef?.goBack() else finish()
                            }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr("Back", "返回"))
                            }

                            OutlinedTextField(
                                value = addressText,
                                onValueChange = { addressText = it },
                                singleLine = true,
                                placeholder = { Text(tr("Enter URL or search", "输入网址或搜索")) },
                                shape = RoundedCornerShape(8.dp),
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

                            IconButton(onClick = { webViewRef?.reload() }) {
                                Icon(Icons.Outlined.Refresh, contentDescription = tr("Refresh", "刷新"))
                            }
                            IconButton(onClick = { finish() }) {
                                Icon(Icons.Outlined.Close, contentDescription = tr("Close", "关闭"))
                            }
                        }
                        PaneloHairline()
                    }
                }
            },
            bottomBar = {
                Surface(color = c.card) {
                    Column(modifier = Modifier.navigationBarsPadding()) {
                        PaneloHairline()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                shape = RoundedCornerShape(8.dp),
                                onClick = {
                                    val target = webViewRef?.url ?: currentPageUrl
                                    CookieStore.exportFromWebView(this@BrowserActivity, target)
                                    setResult(RESULT_OK, Intent().putExtra(EXTRA_PARSE_URL, target))
                                    finish()
                                },
                                modifier = Modifier.weight(1f).height(42.dp)
                            ) {
                                Text(tr("Save Cookie & Parse", "存 Cookie 并解析"))
                            }

                            val count = sniffedMedia.size
                            Button(
                                shape = RoundedCornerShape(8.dp),
                                onClick = { showSheet = true },
                                colors = if (count > 0) {
                                    ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = androidx.compose.ui.graphics.Color.White)
                                } else {
                                    ButtonDefaults.buttonColors(containerColor = c.muted, contentColor = c.mutedForeground)
                                },
                                modifier = Modifier.weight(1f).height(42.dp)
                            ) {
                                Text(
                                    if (count > 0) tr("Sniffed $count Media", "嗅探到 $count 个媒体")
                                    else tr("No Media Yet", "暂未嗅探到媒体")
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
                    .padding(innerPadding)
            ) {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.mediaPlaybackRequiresUserGesture = false
                            addJavascriptInterface(SniffBridge(), "JoelSniff")

                            val cm = CookieManager.getInstance()
                            cm.setAcceptCookie(true)
                            cm.setAcceptThirdPartyCookies(this, true)

                            webChromeClient = object : WebChromeClient() {
                                override fun onReceivedTitle(view: WebView?, title: String?) {
                                    if (!title.isNullOrBlank()) currentPageTitle = title
                                }
                            }

                            webViewClient = object : WebViewClient() {
                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    if (!url.isNullOrBlank() && url != lastMainUrl) {
                                        lastMainUrl = url
                                        currentPageUrl = url
                                        addressText = url
                                        sniffedMedia.clear()
                                    }
                                    injectMseSniffHook(view)
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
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
                                    if (!reqUrl.isNullOrBlank() &&
                                        (mediaIncludeRegex.containsMatchIn(reqUrl) || reqUrl.contains("video.twimg.com/"))
                                    ) {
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
                                        PaneloBadge(item.type.uppercase(), BadgeTone.ACCENT)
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
                                                CookieStore.exportFromWebView(this@BrowserActivity, item.pageUrl)
                                                val isAudio = item.type.lowercase() in listOf("mp3", "m4a", "opus")
                                                val option = QualityOption(
                                                    id = "sniff",
                                                    label = AppStrings.tr("Sniffed Stream", "嗅探原始流"),
                                                    subtitle = item.type.uppercase(),
                                                    formatSelector = "bv*+ba/b",
                                                    isAudioOnly = isAudio,
                                                    estimatedBytes = null
                                                )
                                                val ua = webViewRef?.settings?.userAgentString
                                                DownloadService.startDownload(
                                                    context = this@BrowserActivity,
                                                    url = item.url,
                                                    title = item.pageTitle,
                                                    option = option,
                                                    referer = item.pageUrl,
                                                    userAgent = ua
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
        webViewRef?.destroy()
        webViewRef = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_START_URL = "start_url"
        const val EXTRA_PARSE_URL = "parse_url"
    }
}
