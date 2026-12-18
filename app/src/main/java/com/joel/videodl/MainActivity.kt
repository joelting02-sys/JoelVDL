package com.joel.videodl

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.joel.videodl.ui.theme.PaneloTheme
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class MainActivity : ComponentActivity() {

    private var urlInput by mutableStateOf("")
    private var clipboardHintUrl by mutableStateOf<String?>(null)
    private var lastPromptedClipUrl: String? = null
    private var parseState by mutableStateOf(ParseUiState())

    private val requestNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val browserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                val targetUrl = result.data?.getStringExtra(BrowserActivity.EXTRA_PARSE_URL)
                if (!targetUrl.isNullOrBlank()) {
                    urlInput = targetUrl
                    clipboardHintUrl = null
                    parseUrlWhenReady(targetUrl)
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        lifecycleScope.launch {
            App.engineState.first { it is EngineState.Ready }
            withContext(Dispatchers.IO) {
                runCatching {
                    YoutubeDL.getInstance().updateYoutubeDL(applicationContext, YoutubeDL.UpdateChannel.NIGHTLY)
                }
            }
        }

        if (AppSettings.autoCheckUpdate.value) {
            lifecycleScope.launch {
                AppUpdater.checkForUpdate(manual = false)
            }
        }

        handleShareIntent(intent)

        setContent {
            val engineState by App.engineState.collectAsState()
            val tasks by DownloadRepository.tasks.collectAsState()
            val assets by MediaLibraryRepository.assets.collectAsState()
            val appUpdateState by AppUpdater.state.collectAsState()
            val autoCheckUpdate by AppSettings.autoCheckUpdate.collectAsState()
            val themeMode by AppSettings.themeMode.collectAsState()
            val appLanguage by AppSettings.language.collectAsState()
            val threads by AppSettings.threads.collectAsState()
            val useAria2c by AppSettings.useAria2c.collectAsState()
            val audioFormat by AppSettings.audioFormat.collectAsState()
            val subtitleMode by AppSettings.subtitleMode.collectAsState()
            val embedMetadata by AppSettings.embedMetadata.collectAsState()
            val sponsorBlock by AppSettings.sponsorBlock.collectAsState()
            val forceH264 by AppSettings.forceH264.collectAsState()
            val platformSubfolders by AppSettings.platformSubfolders.collectAsState()
            val autoParseClipboard by AppSettings.autoParseClipboard.collectAsState()
            val quickQuality by AppSettings.quickQuality.collectAsState()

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
                MainScreen(
                    urlInput = urlInput,
                    onUrlChange = { urlInput = it },
                    clipboardHintUrl = clipboardHintUrl,
                    onUseClipboardHint = { detected ->
                        urlInput = detected
                        clipboardHintUrl = null
                        parseUrlWhenReady(detected)
                    },
                    onPasteClick = { pasteFromClipboard() },
                    onPasteAndParseClick = { pasteAndParseFromClipboard() },
                    onParseClick = { parseUrl(urlInput) },
                    onOpenBrowser = { startUrl ->
                        val i = Intent(this, BrowserActivity::class.java)
                        if (!startUrl.isNullOrBlank()) {
                            i.putExtra(BrowserActivity.EXTRA_START_URL, startUrl)
                        }
                        browserLauncher.launch(i)
                    },
                    engineState = engineState,
                    parseState = parseState,
                    tasks = tasks,
                    assets = assets,
                    appUpdateState = appUpdateState,
                    autoCheckUpdate = autoCheckUpdate,
                    onAutoCheckUpdateChange = { AppSettings.setAutoCheckUpdate(it) },
                    onCheckAppUpdate = {
                        lifecycleScope.launch { AppUpdater.checkForUpdate(manual = true) }
                    },
                    onDownloadAppUpdate = { info ->
                        lifecycleScope.launch { AppUpdater.downloadAndInstall(this@MainActivity, info) }
                    },
                    onInstallAppUpdate = { apkFile ->
                        AppUpdater.installApk(this@MainActivity, apkFile)
                    },
                    themeMode = themeMode,
                    onThemeModeChange = { AppSettings.setThemeMode(it) },
                    language = appLanguage,
                    onLanguageChange = { AppSettings.setLanguage(it) },
                    threads = threads,
                    onThreadsChange = { AppSettings.setThreads(it) },
                    useAria2c = useAria2c,
                    onUseAria2cChange = { AppSettings.setUseAria2c(it) },
                    audioFormat = audioFormat,
                    onAudioFormatChange = { AppSettings.setAudioFormat(it) },
                    subtitleMode = subtitleMode,
                    onSubtitleModeChange = { AppSettings.setSubtitleMode(it) },
                    embedMetadata = embedMetadata,
                    onEmbedMetadataChange = { AppSettings.setEmbedMetadata(it) },
                    sponsorBlock = sponsorBlock,
                    onSponsorBlockChange = { AppSettings.setSponsorBlock(it) },
                    forceH264 = forceH264,
                    onForceH264Change = { AppSettings.setForceH264(it) },
                    platformSubfolders = platformSubfolders,
                    onPlatformSubfoldersChange = { AppSettings.setPlatformSubfolders(it) },
                    autoParseClipboard = autoParseClipboard,
                    onAutoParseClipboardChange = { AppSettings.setAutoParseClipboard(it) },
                    quickQuality = quickQuality,
                    onQuickQualityChange = { AppSettings.setQuickQuality(it) },
                    onCopyFirefoxScript = { copyFirefoxScript() },
                    onStartDownload = { media, option ->
                        val ref = when (media.platform) {
                            PlatformKind.X -> "https://x.com/"
                            PlatformKind.DOUYIN -> DouyinExtractor.REFERER
                            PlatformKind.XIAOHONGSHU -> XiaohongshuExtractor.REFERER
                            PlatformKind.BILIBILI -> BilibiliExtractor.REFERER
                            PlatformKind.TIKTOK -> TikTokExtractor.REFERER
                            PlatformKind.INSTAGRAM -> InstagramExtractor.REFERER
                            PlatformKind.PINTEREST -> PinterestExtractor.REFERER
                            PlatformKind.REDDIT -> RedditExtractor.REFERER
                            else -> null
                        }
                        DownloadService.startDownload(
                            context = this,
                            url = media.webpageUrl,
                            title = media.title,
                            option = option,
                            referer = ref,
                            thumbnailUrl = media.thumbnail
                        )
                        Toast.makeText(
                            this,
                            AppStrings.tr("Added to queue: ${option.label}", "已加入下载：${option.label}"),
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onEnqueuePlaylistEntries = { entries ->
                        val opt = AppSettings.quickQualityOption()
                        entries.forEach { entry ->
                            val ref = if (BilibiliExtractor.isBilibili(entry.url)) BilibiliExtractor.REFERER else null
                            DownloadService.startDownload(this, entry.url, entry.title, opt, referer = ref)
                        }
                        Toast.makeText(
                            this,
                            AppStrings.tr("Queued ${entries.size} items", "已批量加入 ${entries.size} 集任务"),
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onCancelTask = { taskId ->
                        DownloadService.cancelDownload(this, taskId)
                    },
                    onRemoveTask = { taskId ->
                        DownloadRepository.remove(taskId)
                        Toast.makeText(
                            this,
                            AppStrings.tr("Removed from queue (file kept)", "已从列表移除（文件保留）"),
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onClearFinished = {
                        DownloadRepository.clearFinished()
                        Toast.makeText(
                            this,
                            AppStrings.tr("Cleared finished tasks", "已清理结束记录"),
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onRetryTask = { task, customArgs ->
                        val option = QualityOption(
                            id = "retry",
                            label = task.qualityLabel,
                            subtitle = "",
                            formatSelector = task.formatSelector,
                            isAudioOnly = task.isAudioOnly,
                            estimatedBytes = null,
                            directUrls = task.directUrls,
                            isImageDownload = task.isImageDownload
                        )
                        DownloadService.startDownload(
                            context = this,
                            url = task.url,
                            title = task.title,
                            option = option,
                            referer = task.referer,
                            userAgent = task.userAgent,
                            customExtraArgs = customArgs
                        )
                        Toast.makeText(
                            this,
                            AppStrings.tr("Re-queued download", "已重新加入下载"),
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onRetryAllFailed = {
                        val failed = tasks.filter { it.status == TaskStatus.FAILED }
                        failed.forEach { t ->
                            DownloadService.startDownload(
                                context = this,
                                url = t.url,
                                title = t.title,
                                option = QualityOption("retry", t.qualityLabel, "", t.formatSelector, t.isAudioOnly, null, t.directUrls, t.isImageDownload),
                                referer = t.referer,
                                userAgent = t.userAgent,
                                customExtraArgs = t.customExtraArgs
                            )
                        }
                        Toast.makeText(
                            this,
                            AppStrings.tr("Retrying ${failed.size} failed tasks", "已重试 ${failed.size} 个失败任务"),
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onOpenTask = { task -> openUri(task.outputUri, task.mimeType) },
                    onShareTask = { task -> shareUri(task.outputUri, task.mimeType) },
                    onOpenAsset = { asset -> openUri(asset.uri, asset.mimeType) },
                    onShareAsset = { asset -> shareAsset(asset) },
                    onSendAssetToJoelNote = { asset ->
                        val i = MediaLibraryRepository.buildSendToJoelNoteIntent(asset)
                        if (i == null) {
                            Toast.makeText(this, AppStrings.tr("This item cannot be sent to JoelNote", "该素材不支持发送到 JoelNote"), Toast.LENGTH_SHORT).show()
                        } else {
                            try {
                                startActivity(i)
                            } catch (_: Exception) {
                                Toast.makeText(this, AppStrings.tr("JoelNote app not found", "未找到 JoelNote 应用"), Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onDeleteAsset = { asset, deleteFile ->
                        MediaLibraryRepository.removeAsset(this, asset, deleteFile)
                        Toast.makeText(
                            this,
                            if (deleteFile) AppStrings.tr("File deleted", "已删除文件")
                            else AppStrings.tr("Removed from library", "已移出媒体库"),
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onDeleteAssets = { targets, deleteFiles ->
                        MediaLibraryRepository.removeAssets(this, targets, deleteFiles)
                        Toast.makeText(
                            this,
                            if (deleteFiles) AppStrings.tr("Deleted ${targets.size} items", "已删除 ${targets.size} 项文件")
                            else AppStrings.tr("Removed ${targets.size} entries", "已移出 ${targets.size} 条记录"),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        checkClipboardForHint()
    }

    private fun handleShareIntent(intent: Intent?) {
        val pickUrl = intent?.getStringExtra(EXTRA_PICK_URL)
        if (!pickUrl.isNullOrBlank()) {
            urlInput = pickUrl
            clipboardHintUrl = null
            parseUrlWhenReady(pickUrl)
            return
        }
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            val extracted = LinkExtractor.extractFirstUrl(sharedText)
            if (!extracted.isNullOrBlank()) {
                urlInput = extracted
                clipboardHintUrl = null
                parseUrlWhenReady(extracted)
            }
        }
    }

    private fun copyFirefoxScript() {
        try {
            val script = assets.open("joel-video-dl.user.js").bufferedReader().use { it.readText() }
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("joel-video-dl.user.js", script))
            Toast.makeText(
                this,
                AppStrings.tr("Copied script. Paste into Firefox Violentmonkey / Tampermonkey.", "已复制脚本，请在 Firefox 暴力猴/油猴粘贴新建"),
                Toast.LENGTH_LONG
            ).show()
        } catch (e: Exception) {
            Toast.makeText(this, AppStrings.tr("Copy failed: ${e.message}", "复制失败：${e.message}"), Toast.LENGTH_SHORT).show()
        }
    }

    private fun checkClipboardForHint() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = cm.primaryClip ?: return
        if (clip.itemCount <= 0) return
        val text = clip.getItemAt(0).coerceToText(this)?.toString()
        val extracted = LinkExtractor.extractFirstUrl(text)
        if (!extracted.isNullOrBlank() && extracted != urlInput.trim() && extracted != lastPromptedClipUrl) {
            lastPromptedClipUrl = extracted
            if (AppSettings.autoParseClipboard.value && !parseState.isLoading) {
                urlInput = extracted
                clipboardHintUrl = null
                parseUrlWhenReady(extracted)
            } else {
                clipboardHintUrl = extracted
            }
        }
    }

    private fun pasteFromClipboard() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = cm.primaryClip
        val text = if (clip != null && clip.itemCount > 0) {
            clip.getItemAt(0).coerceToText(this)?.toString()
        } else null
        val extracted = LinkExtractor.extractFirstUrl(text) ?: text?.trim().orEmpty()
        if (extracted.isNotBlank()) {
            urlInput = extracted
            clipboardHintUrl = null
        } else {
            Toast.makeText(this, AppStrings.tr("Clipboard is empty", "剪贴板为空"), Toast.LENGTH_SHORT).show()
        }
    }

    private fun pasteAndParseFromClipboard() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = cm?.primaryClip
        val text = if (clip != null && clip.itemCount > 0) {
            clip.getItemAt(0).coerceToText(this)?.toString()
        } else null
        val extracted = LinkExtractor.extractFirstUrl(text) ?: text?.trim().orEmpty()
        if (extracted.isNotBlank()) {
            urlInput = extracted
            clipboardHintUrl = null
            parseUrlWhenReady(extracted)
        } else {
            Toast.makeText(this, AppStrings.tr("No link in clipboard", "剪贴板暂无链接"), Toast.LENGTH_SHORT).show()
        }
    }

    private fun parseUrlWhenReady(raw: String) {
        val clean = LinkExtractor.extractFirstUrl(raw) ?: raw.trim()
        val plat = PlatformDetector.detect(clean)
        if (plat in setOf(
                PlatformKind.X,
                PlatformKind.DOUYIN,
                PlatformKind.XIAOHONGSHU,
                PlatformKind.TIKTOK,
                PlatformKind.PINTEREST,
                PlatformKind.BILIBILI
            )
        ) {
            parseUrl(clean)
            return
        }
        lifecycleScope.launch {
            val ready = App.engineState.first { it !is EngineState.Initializing }
            if (ready is EngineState.Ready) {
                parseUrl(clean)
            }
        }
    }

    private fun parseUrl(raw: String) {
        val cleanUrl = LinkExtractor.extractFirstUrl(raw) ?: raw.trim()
        if (cleanUrl.isBlank()) {
            Toast.makeText(this, AppStrings.tr("Enter a valid link", "请输入有效链接"), Toast.LENGTH_SHORT).show()
            return
        }
        urlInput = cleanUrl
        clipboardHintUrl = null
        parseState = ParseUiState(isLoading = true)

        val audioFmt = AppSettings.audioFormat.value
        val forceH264 = AppSettings.forceH264.value

        lifecycleScope.launch {
            try {
                when {
                    XExtractor.isXUrl(cleanUrl) -> {
                        val nativeRes = withContext(Dispatchers.IO) {
                            runCatching {
                                val cookieHeader = CookieStore.cookieHeaderFor(applicationContext, cleanUrl)
                                val post = XExtractor.fetchPost(cleanUrl, cookieHeader)
                                val (m, opts) = FormatOptions.buildXMediaAndOptions(cleanUrl, post, audioFmt)
                                if (opts.isEmpty()) throw IllegalStateException(
                                    AppStrings.tr(
                                        "No downloadable video or image in this X post (if age-restricted, sign in to X via Sniff Browser).",
                                        "该推文未包含视频或图片（若为受限推文请用内置嗅探浏览器登录 X 后解析）"
                                    )
                                )
                                m to opts
                            }
                        }
                        if (nativeRes.isSuccess) {
                            val (media, options) = nativeRes.getOrThrow()
                            parseState = ParseUiState(isLoading = false, info = media, options = options)
                        } else {
                            val ytRes = tryParseWithYtDlp(cleanUrl, PlatformKind.X, "https://x.com/", null, audioFmt, forceH264)
                            if (ytRes != null) {
                                parseState = ParseUiState(isLoading = false, info = ytRes.first, options = ytRes.second)
                            } else {
                                throw nativeRes.exceptionOrNull()
                                    ?: IllegalStateException(AppStrings.tr("Unable to parse this X post", "无法解析该 X 帖子"))
                            }
                        }
                    }
                    DouyinExtractor.isDouyin(cleanUrl) -> {
                        val (media, options) = withContext(Dispatchers.IO) {
                            val result = DouyinExtractor.extract(cleanUrl)
                            val (m, opts) = FormatOptions.buildDouyinMediaAndOptions(cleanUrl, result, audioFmt)
                            if (opts.isEmpty()) throw IllegalStateException(AppStrings.tr("No media found in Douyin post", "该抖音作品未包含可下载的媒体流"))
                            m to opts
                        }
                        parseState = ParseUiState(isLoading = false, info = media, options = options)
                    }
                    XiaohongshuExtractor.isXiaohongshu(cleanUrl) -> {
                        val nativeRes = withContext(Dispatchers.IO) {
                            runCatching {
                                val cookieHeader = CookieStore.cookieHeaderFor(applicationContext, cleanUrl)
                                val note = XiaohongshuExtractor.extract(cleanUrl, cookieHeader)
                                val (m, opts) = FormatOptions.buildXiaohongshuMediaAndOptions(cleanUrl, note, audioFmt)
                                if (opts.isEmpty()) throw IllegalStateException(AppStrings.tr("No media found in RedNote post", "该小红书笔记未包含可下载媒体"))
                                m to opts
                            }
                        }
                        if (nativeRes.isSuccess) {
                            val (media, options) = nativeRes.getOrThrow()
                            parseState = ParseUiState(isLoading = false, info = media, options = options)
                        } else {
                            val ytRes = tryParseWithYtDlp(cleanUrl, PlatformKind.XIAOHONGSHU, XiaohongshuExtractor.REFERER, XiaohongshuExtractor.DESKTOP_UA, audioFmt, forceH264)
                            if (ytRes != null) {
                                parseState = ParseUiState(isLoading = false, info = ytRes.first, options = ytRes.second)
                            } else {
                                throw nativeRes.exceptionOrNull()
                                    ?: IllegalStateException(AppStrings.tr("Unable to parse this RedNote post", "无法解析该小红书笔记"))
                            }
                        }
                    }
                    TikTokExtractor.isTikTok(cleanUrl) -> {
                        val nativeRes = withContext(Dispatchers.IO) {
                            runCatching {
                                val r = TikTokExtractor.extract(cleanUrl)
                                val (m, opts) = FormatOptions.buildNativeSocialMediaAndOptions(cleanUrl, r, audioFmt)
                                if (opts.isEmpty()) throw IllegalStateException(AppStrings.tr("No media found in TikTok post", "该 TikTok 作品无可用媒体"))
                                m to opts
                            }
                        }
                        if (nativeRes.isSuccess) {
                            val (media, options) = nativeRes.getOrThrow()
                            parseState = ParseUiState(isLoading = false, info = media, options = options)
                        } else {
                            val ytRes = tryParseWithYtDlp(cleanUrl, PlatformKind.TIKTOK, TikTokExtractor.REFERER, null, audioFmt, forceH264)
                            if (ytRes != null) {
                                parseState = ParseUiState(isLoading = false, info = ytRes.first, options = ytRes.second)
                            } else {
                                throw nativeRes.exceptionOrNull()
                                    ?: IllegalStateException(AppStrings.tr("Unable to parse this TikTok link", "无法解析该 TikTok 链接"))
                            }
                        }
                    }
                    PinterestExtractor.isPinterest(cleanUrl) -> {
                        val nativeRes = withContext(Dispatchers.IO) {
                            runCatching {
                                val cookieHeader = CookieStore.cookieHeaderFor(applicationContext, cleanUrl)
                                val r = PinterestExtractor.extract(cleanUrl, cookieHeader)
                                val (m, opts) = FormatOptions.buildNativeSocialMediaAndOptions(cleanUrl, r, audioFmt)
                                if (opts.isEmpty()) throw IllegalStateException(AppStrings.tr("No media found in Pin", "该 Pin 无可用媒体"))
                                m to opts
                            }
                        }
                        if (nativeRes.isSuccess) {
                            val (media, options) = nativeRes.getOrThrow()
                            parseState = ParseUiState(isLoading = false, info = media, options = options)
                        } else {
                            val ytRes = tryParseWithYtDlp(cleanUrl, PlatformKind.PINTEREST, PinterestExtractor.REFERER, null, audioFmt, forceH264)
                            if (ytRes != null) {
                                parseState = ParseUiState(isLoading = false, info = ytRes.first, options = ytRes.second)
                            } else {
                                throw nativeRes.exceptionOrNull()
                                    ?: IllegalStateException(AppStrings.tr("Unable to parse Pinterest link", "无法解析该 Pinterest 链接"))
                            }
                        }
                    }
                    BilibiliExtractor.isBilibili(cleanUrl) -> {
                        val resolved = withContext(Dispatchers.IO) { BilibiliExtractor.resolveShortUrl(cleanUrl) }
                        val ytRes = tryParseWithYtDlp(resolved, PlatformKind.BILIBILI, BilibiliExtractor.REFERER, HttpSafeReader.DESKTOP_UA, audioFmt, forceH264)
                        if (ytRes != null) {
                            val pages = withContext(Dispatchers.IO) {
                                BilibiliExtractor.fetchViewPages(resolved, CookieStore.cookieHeaderFor(applicationContext, resolved))
                            }
                            val media = if (pages.size > 1) ytRes.first.copy(playlistEntries = pages) else ytRes.first
                            parseState = ParseUiState(isLoading = false, info = media, options = ytRes.second)
                        } else {
                            val (media, options) = withContext(Dispatchers.IO) {
                                val cookieHeader = CookieStore.cookieHeaderFor(applicationContext, resolved)
                                val r = BilibiliExtractor.extract(resolved, cookieHeader)
                                FormatOptions.buildNativeSocialMediaAndOptions(resolved, r, audioFmt)
                            }
                            parseState = ParseUiState(isLoading = false, info = media, options = options)
                        }
                    }
                    InstagramExtractor.isInstagram(cleanUrl) -> {
                        val resolved = withContext(Dispatchers.IO) { InstagramExtractor.resolveShareUrl(cleanUrl) }
                        val ytRes = tryParseWithYtDlp(resolved, PlatformKind.INSTAGRAM, InstagramExtractor.REFERER, null, audioFmt, forceH264)
                        if (ytRes != null) {
                            parseState = ParseUiState(isLoading = false, info = ytRes.first, options = ytRes.second)
                        } else {
                            val (media, options) = withContext(Dispatchers.IO) {
                                val cookieHeader = CookieStore.cookieHeaderFor(applicationContext, resolved)
                                val r = InstagramExtractor.extract(resolved, cookieHeader)
                                FormatOptions.buildNativeSocialMediaAndOptions(resolved, r, audioFmt)
                            }
                            parseState = ParseUiState(isLoading = false, info = media, options = options)
                        }
                    }
                    RedditExtractor.isReddit(cleanUrl) -> {
                        val resolved = withContext(Dispatchers.IO) { RedditExtractor.resolveShortOrShareUrl(cleanUrl) }
                        val ytRes = tryParseWithYtDlp(resolved, PlatformKind.REDDIT, RedditExtractor.REFERER, null, audioFmt, forceH264)
                        if (ytRes != null) {
                            parseState = ParseUiState(isLoading = false, info = ytRes.first, options = ytRes.second)
                        } else {
                            val (media, options) = withContext(Dispatchers.IO) {
                                val cookieHeader = CookieStore.cookieHeaderFor(applicationContext, resolved)
                                val r = RedditExtractor.extract(resolved, cookieHeader)
                                FormatOptions.buildNativeSocialMediaAndOptions(resolved, r, audioFmt)
                            }
                            parseState = ParseUiState(isLoading = false, info = media, options = options)
                        }
                    }
                    else -> {
                        val isPlaylistLink = cleanUrl.contains("list=") || cleanUrl.contains("/playlist")
                        if (isPlaylistLink) {
                            val playlistParsed = withContext(Dispatchers.IO) {
                                tryParsePlaylist(cleanUrl)
                            }
                            if (playlistParsed != null) {
                                parseState = ParseUiState(
                                    isLoading = false,
                                    info = playlistParsed,
                                    options = listOf(AppSettings.quickQualityOption())
                                )
                                return@launch
                            }
                        }

                        val ytId = YoutubeEnhancer.extractVideoId(cleanUrl)
                        val info = withContext(Dispatchers.IO) {
                            val request = YoutubeDLRequest(cleanUrl)
                            request.addOption("--no-playlist")
                            val cookieFile = CookieStore.cookieFileFor(applicationContext, cleanUrl)
                            if (cookieFile != null) {
                                request.addOption("--cookies", cookieFile.absolutePath)
                            }
                            YoutubeDL.getInstance().getInfo(request)
                        }
                        val (ryd, sbCount) = withContext(Dispatchers.IO) {
                            if (ytId != null) {
                                val r = YoutubeEnhancer.fetchDislikeStats(ytId)
                                val s = YoutubeEnhancer.fetchSponsorSegments(ytId).size
                                r to s
                            } else null to 0
                        }
                        val options = withContext(Dispatchers.Default) {
                            FormatOptions.buildOptions(info, audioFmt, forceH264)
                        }
                        parseState = ParseUiState(
                            isLoading = false,
                            info = info.toParsedMedia(cleanUrl, PlatformDetector.detect(cleanUrl), ryd, sbCount),
                            options = options
                        )
                    }
                }
            } catch (e: Exception) {
                val summary = e.message
                    ?.lines()
                    ?.lastOrNull { it.isNotBlank() }
                    ?: AppStrings.tr("Unable to parse this link", "无法解析该链接")
                parseState = ParseUiState(isLoading = false, error = summary)
            }
        }
    }

    private suspend fun tryParseWithYtDlp(
        targetUrl: String,
        platform: PlatformKind,
        referer: String?,
        userAgent: String?,
        audioFmt: String,
        forceH264: Boolean
    ): Pair<ParsedMedia, List<QualityOption>>? {
        val engineReady = App.engineState.first { it !is EngineState.Initializing }
        if (engineReady !is EngineState.Ready) return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val req = YoutubeDLRequest(targetUrl).apply {
                    addOption("--no-playlist")
                    if (!referer.isNullOrBlank()) addOption("--add-header", "Referer:$referer")
                    if (!userAgent.isNullOrBlank()) addOption("--user-agent", userAgent)
                    CookieStore.cookieFileFor(applicationContext, targetUrl)?.let {
                        addOption("--cookies", it.absolutePath)
                    }
                }
                val info = YoutubeDL.getInstance().getInfo(req)
                val opts = FormatOptions.buildOptions(info, audioFmt, forceH264)
                info.toParsedMedia(targetUrl, platform) to opts
            }.getOrNull()
        }
    }

    private fun tryParsePlaylist(url: String): ParsedMedia? {
        return runCatching {
            val req = YoutubeDLRequest(url).apply {
                addOption("--flat-playlist")
                addOption("--dump-single-json")
                CookieStore.cookieFileFor(applicationContext, url)?.let { addOption("--cookies", it.absolutePath) }
            }
            val res = YoutubeDL.getInstance().execute(req, null, null)
            val root = JSONObject(res.out)
            val entriesArr = root.optJSONArray("entries") ?: return null
            if (entriesArr.length() <= 1) return null
            val entries = buildList {
                for (i in 0 until entriesArr.length()) {
                    val e = entriesArr.optJSONObject(i) ?: continue
                    val id = e.optString("id", "ep_$i")
                    val rawUrl = e.optString("webpage_url", "").ifBlank { e.optString("url", "") }
                    val itemUrl = if (rawUrl.startsWith("http")) rawUrl else "https://www.youtube.com/watch?v=$id"
                    add(
                        PlaylistEntryItem(
                            id = id,
                            title = e.optString("title", "第 ${i + 1} 集"),
                            url = itemUrl,
                            durationSec = e.optInt("duration", 0)
                        )
                    )
                }
            }
            if (entries.size <= 1) null
            else ParsedMedia(
                title = root.optString("title", "播放列表 (${entries.size} 集)"),
                uploader = root.optString("uploader", "").takeIf { it.isNotBlank() },
                durationSec = 0,
                thumbnail = root.optJSONArray("thumbnails")?.optJSONObject(0)?.optString("url"),
                webpageUrl = url,
                platform = PlatformDetector.detect(url),
                playlistEntries = entries
            )
        }.getOrNull()
    }

    private fun openUri(uri: android.net.Uri?, mimeType: String) {
        val target = uri ?: return
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(target, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(Intent.createChooser(intent, AppStrings.tr("Open file", "打开文件")))
        } catch (_: Exception) {
            Toast.makeText(this, AppStrings.tr("No app found to open this file", "未找到可打开该文件的应用"), Toast.LENGTH_SHORT).show()
        }
    }

    private fun shareAsset(asset: MediaAsset) {
        val uris = asset.allUris
        if (uris.size > 1) {
            val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = if (asset.kind == AssetKind.IMAGE) "image/*" else "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, AppStrings.tr("Share ${uris.size} items", "分享 ${uris.size} 个文件")))
        } else {
            shareUri(asset.uri, asset.mimeType)
        }
    }

    private fun shareUri(uri: android.net.Uri?, mimeType: String) {
        val target = uri ?: return
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, target)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, AppStrings.tr("Share file", "分享文件")))
    }

    companion object {
        const val EXTRA_PICK_URL = "extra_pick_url"
    }
}
