package com.joel.videodl

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class DownloadService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val concurrencySemaphore = Semaphore(AppSettings.MAX_CONCURRENT)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private lateinit var notificationManager: NotificationManager

    private val ytSpeedRegex = Regex("""at\s+([\d.]+\s*[KMG]i?B/s)""")
    private val ariaSpeedRegex = Regex("""DL:([\d.]+[KMG]i?B)""")

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val url = intent.getStringExtra(EXTRA_URL) ?: return START_NOT_STICKY
                val title = intent.getStringExtra(EXTRA_TITLE) ?: AppStrings.tr("Video Download", "视频下载")
                val qualityLabel = intent.getStringExtra(EXTRA_QUALITY_LABEL) ?: AppStrings.tr("Best Quality", "最佳画质")
                val formatSelector = intent.getStringExtra(EXTRA_FORMAT_SELECTOR) ?: "bv*+ba/b"
                val isAudioOnly = intent.getBooleanExtra(EXTRA_IS_AUDIO_ONLY, false)
                val isImageDownload = intent.getBooleanExtra(EXTRA_IS_IMAGE, false)
                val directUrls = intent.getStringArrayListExtra(EXTRA_DIRECT_URLS)?.toList().orEmpty()
                val referer = intent.getStringExtra(EXTRA_REFERER)?.takeIf { it.isNotBlank() }
                val userAgent = intent.getStringExtra(EXTRA_USER_AGENT)?.takeIf { it.isNotBlank() }
                val fallbackUrl = intent.getStringExtra(EXTRA_FALLBACK_URL)?.takeIf { it.isNotBlank() }
                val customExtraArgs = intent.getStringExtra(EXTRA_CUSTOM_ARGS)?.trim().orEmpty()
                val thumbnailUrl = intent.getStringExtra(EXTRA_THUMBNAIL_URL)?.trim().orEmpty()

                val platformLabel = PlatformDetector.detect(url).displayLabel()
                val taskId = UUID.randomUUID().toString().take(8)
                val task = DownloadTask(
                    id = taskId,
                    url = url,
                    title = title,
                    qualityLabel = qualityLabel,
                    formatSelector = formatSelector,
                    isAudioOnly = isAudioOnly,
                    isImageDownload = isImageDownload,
                    directUrls = directUrls,
                    referer = referer,
                    userAgent = userAgent,
                    platformLabel = platformLabel,
                    customExtraArgs = customExtraArgs,
                    status = TaskStatus.QUEUED,
                    statusDetail = AppStrings.tr("Queued...", "排队中..."),
                    thumbnailUrl = thumbnailUrl
                )
                DownloadRepository.addOrUpdate(task)
                tryStartForeground(buildNotification(AppStrings.tr("Preparing: $title", "准备下载：$title"), 0, true))

                val job = serviceScope.launch {
                    try {
                        runDownload(
                            taskId = taskId,
                            url = url,
                            title = title,
                            qualityLabel = qualityLabel,
                            formatSelector = formatSelector,
                            isAudioOnly = isAudioOnly,
                            isImageDownload = isImageDownload,
                            directUrls = directUrls,
                            referer = referer,
                            userAgent = userAgent,
                            fallbackUrl = fallbackUrl,
                            platformLabel = platformLabel,
                            customExtraArgs = customExtraArgs
                        )
                    } finally {
                        activeJobs.remove(taskId)
                        maybeStopForeground()
                    }
                }
                activeJobs[taskId] = job
            }
            ACTION_CANCEL -> {
                val taskId = intent.getStringExtra(EXTRA_TASK_ID) ?: return START_NOT_STICKY
                YoutubeDL.destroyProcessById(taskId)
                activeJobs.remove(taskId)?.cancel()
                DownloadRepository.updateTask(taskId) {
                    it.copy(
                        status = TaskStatus.CANCELED,
                        statusDetail = AppStrings.tr("Canceled", "已取消")
                    )
                }
                maybeStopForeground()
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun runDownload(
        taskId: String,
        url: String,
        title: String,
        qualityLabel: String,
        formatSelector: String,
        isAudioOnly: Boolean,
        isImageDownload: Boolean,
        directUrls: List<String>,
        referer: String?,
        userAgent: String?,
        fallbackUrl: String?,
        platformLabel: String,
        customExtraArgs: String
    ) {
        concurrencySemaphore.withPermit {
            val existing = DownloadRepository.getTask(taskId)
            if (existing == null || existing.status == TaskStatus.CANCELED) {
                return
            }

            val workDir = File(cacheDir, "dl/$taskId").apply { mkdirs() }
            try {
                val resolvedReferer = referer ?: defaultRefererFor(url)
                val cookieHeader = CookieStore.cookieHeaderFor(this, url)

                // Dual Live Photo bundle: static high-res images + matching _live.mp4 clips
                if (directUrls.isNotEmpty() && formatSelector == "direct:live_bundle") {
                    runLivePhotoBundle(
                        taskId = taskId,
                        sourceUrl = url,
                        title = title,
                        workDir = workDir,
                        taggedUrls = directUrls,
                        referer = resolvedReferer,
                        userAgent = userAgent,
                        cookieHeader = cookieHeader,
                        platformLabel = platformLabel
                    )
                    return
                }

                // Direct HTTP multi-file or single-file fast path (X MP4, X :orig photos, Douyin images, covers)
                if (directUrls.isNotEmpty() && formatSelector.startsWith("direct:")) {
                    val hasManifest = directUrls.any { FormatOptions.isManifestUrl(it) }
                    if (!hasManifest) {
                        val directAttempt = runCatching {
                            runDirectBatch(
                                taskId = taskId,
                                sourceUrl = url,
                                title = title,
                                workDir = workDir,
                                urls = directUrls,
                                isAudioOnly = isAudioOnly,
                                isImageDownload = isImageDownload,
                                referer = resolvedReferer,
                                userAgent = userAgent,
                                cookieHeader = cookieHeader,
                                platformLabel = platformLabel
                            )
                        }
                        if (directAttempt.isSuccess) return
                        val err = directAttempt.exceptionOrNull()
                        if (err is CancellationException || err is YoutubeDL.CanceledException) throw err
                        // For image packs, rethrow immediately; for video/audio, fall through to yt-dlp engine!
                        if (isImageDownload) throw err ?: IllegalStateException(AppStrings.tr("Image download failed", "原图下载失败"))
                        workDir.deleteRecursively()
                        workDir.mkdirs()
                        DownloadRepository.updateTask(taskId) {
                            it.copy(
                                progress = 0f,
                                statusDetail = AppStrings.tr("Direct link restricted, switching to engine...", "直链受限，自动切换引擎下载..."),
                                logTail = "Direct HTTP failed: ${err?.message}\nFallback -> yt-dlp\n"
                            )
                        }
                    } else if (directUrls.size == 1) {
                        // Single HLS/DASH manifest -> route through yt-dlp with native HLS muxer
                        val engineReady = App.engineState.first { it !is EngineState.Initializing }
                        if (engineReady is EngineState.Error) throw IllegalStateException(engineReady.message)
                        executeYtDlpWithBackoff(
                            taskId = taskId,
                            targetUrl = directUrls.first(),
                            title = title,
                            workDir = workDir,
                            formatSelector = if (isAudioOnly) "ba/b/best" else "bv*+ba/b/best",
                            isAudioOnly = isAudioOnly,
                            referer = resolvedReferer,
                            userAgent = userAgent,
                            outputName = title,
                            customExtraArgs = customExtraArgs
                        )
                        finalizeSingleOutput(taskId, workDir, url, title, platformLabel)
                        return
                    }
                }

                DownloadRepository.updateTask(taskId) {
                    it.copy(status = TaskStatus.DOWNLOADING, statusDetail = AppStrings.tr("Waiting for engine...", "等待引擎就绪..."))
                }
                val engineReady = App.engineState.first { it !is EngineState.Initializing }
                if (engineReady is EngineState.Error) {
                    throw IllegalStateException(engineReady.message)
                }

                var targetUrl = url
                var effectiveTitle = title
                var effectiveSelector = if (formatSelector.startsWith("direct:")) {
                    if (isAudioOnly) "ba/b/best" else "bv*+ba/b/best"
                } else {
                    formatSelector
                }
                var effectiveReferer = resolvedReferer
                var effectiveUserAgent = userAgent
                var customOutputBase: String? = null

                if (DouyinExtractor.isDouyin(url)) {
                    val ratio = when {
                        formatSelector.startsWith("douyin:") ->
                            formatSelector.removePrefix("douyin:").ifBlank { "1080p" }
                        isAudioOnly || formatSelector.contains("height<=720") -> "720p"
                        else -> "1080p"
                    }
                    DownloadRepository.updateTask(taskId) {
                        it.copy(status = TaskStatus.DOWNLOADING, statusDetail = AppStrings.tr("Resolving Douyin stream...", "正在解析抖音无水印地址..."))
                    }
                    try {
                        val r = DouyinExtractor.extract(url, cookieHeader)
                        if (r.isImagePost && r.images.isNotEmpty() && !isAudioOnly) {
                            if (r.images.any { !it.liveVideoUrl.isNullOrBlank() }) {
                                runLivePhotoBundle(
                                    taskId = taskId,
                                    sourceUrl = url,
                                    title = r.title,
                                    workDir = workDir,
                                    taggedUrls = FormatOptions.buildLiveBundleFromDouyin(r.images),
                                    referer = DouyinExtractor.REFERER,
                                    userAgent = DouyinExtractor.DESKTOP_UA,
                                    cookieHeader = cookieHeader,
                                    platformLabel = platformLabel
                                )
                            } else {
                                runDirectBatch(
                                    taskId = taskId,
                                    sourceUrl = url,
                                    title = r.title,
                                    workDir = workDir,
                                    urls = r.images.map { it.imageUrl },
                                    isAudioOnly = false,
                                    isImageDownload = true,
                                    referer = DouyinExtractor.REFERER,
                                    userAgent = DouyinExtractor.DESKTOP_UA,
                                    cookieHeader = cookieHeader,
                                    platformLabel = platformLabel
                                )
                            }
                            return
                        }
                        if (!r.bestDirectVideoUrl.isNullOrBlank() && !isAudioOnly && ratio == "1080p") {
                            val directRes = runCatching {
                                runDirectBatch(
                                    taskId = taskId,
                                    sourceUrl = url,
                                    title = r.title,
                                    workDir = workDir,
                                    urls = listOf(r.bestDirectVideoUrl),
                                    isAudioOnly = false,
                                    isImageDownload = false,
                                    referer = DouyinExtractor.REFERER,
                                    userAgent = DouyinExtractor.IPHONE_UA,
                                    cookieHeader = cookieHeader,
                                    platformLabel = platformLabel
                                )
                            }
                            if (directRes.isSuccess) return
                            val err = directRes.exceptionOrNull()
                            if (err is CancellationException || err is YoutubeDL.CanceledException) throw err
                            workDir.deleteRecursively()
                            workDir.mkdirs()
                        }
                        targetUrl = DouyinExtractor.buildPlayUrl(r, ratio)
                        effectiveSelector = "b/bv*+ba/best"
                        effectiveReferer = DouyinExtractor.REFERER
                        effectiveUserAgent = DouyinExtractor.IPHONE_UA
                        customOutputBase = r.title
                        if (isGenericPlaceholderTitle(effectiveTitle)) {
                            effectiveTitle = r.title
                            DownloadRepository.updateTask(taskId) { it.copy(title = r.title) }
                        }
                    } catch (e: Exception) {
                        if (formatSelector.startsWith("douyin:")) throw e
                    }
                } else if (XiaohongshuExtractor.isXiaohongshu(url) && customExtraArgs.isBlank()) {
                    DownloadRepository.updateTask(taskId) {
                        it.copy(status = TaskStatus.DOWNLOADING, statusDetail = AppStrings.tr("Resolving RedNote post...", "正在解析小红书无水印资源..."))
                    }
                    val xhs = runCatching { XiaohongshuExtractor.extract(url, cookieHeader) }.getOrNull()
                    if (xhs != null) {
                        if (isGenericPlaceholderTitle(effectiveTitle)) {
                            effectiveTitle = xhs.title
                            DownloadRepository.updateTask(taskId) { it.copy(title = xhs.title) }
                        }
                        if (xhs.videos.isNotEmpty()) {
                            val chosen = xhs.videos.first().url
                            val directRes = runCatching {
                                runDirectBatch(
                                    taskId = taskId,
                                    sourceUrl = xhs.resolvedUrl,
                                    title = effectiveTitle,
                                    workDir = workDir,
                                    urls = listOf(chosen),
                                    isAudioOnly = isAudioOnly,
                                    isImageDownload = false,
                                    referer = XiaohongshuExtractor.REFERER,
                                    userAgent = XiaohongshuExtractor.DESKTOP_UA,
                                    cookieHeader = cookieHeader,
                                    platformLabel = platformLabel
                                )
                            }
                            if (directRes.isSuccess) return
                            val err = directRes.exceptionOrNull()
                            if (err is CancellationException || err is YoutubeDL.CanceledException) throw err
                            workDir.deleteRecursively()
                            workDir.mkdirs()
                            targetUrl = xhs.resolvedUrl
                            effectiveReferer = XiaohongshuExtractor.REFERER
                            customOutputBase = effectiveTitle
                        } else if (xhs.images.isNotEmpty() && !isAudioOnly) {
                            runDirectBatch(
                                taskId = taskId,
                                sourceUrl = xhs.resolvedUrl,
                                title = effectiveTitle,
                                workDir = workDir,
                                urls = xhs.images.map { it.url },
                                isAudioOnly = false,
                                isImageDownload = true,
                                referer = XiaohongshuExtractor.REFERER,
                                userAgent = XiaohongshuExtractor.DESKTOP_UA,
                                cookieHeader = cookieHeader,
                                platformLabel = platformLabel
                            )
                            return
                        }
                    }
                } else if (TikTokExtractor.isTikTok(url) && customExtraArgs.isBlank()) {
                    DownloadRepository.updateTask(taskId) {
                        it.copy(status = TaskStatus.DOWNLOADING, statusDetail = AppStrings.tr("Resolving TikTok stream...", "正在解析 TikTok 无水印流..."))
                    }
                    val tt = runCatching { TikTokExtractor.extract(url) }.getOrNull()
                    if (tt != null) {
                        if (isGenericPlaceholderTitle(effectiveTitle)) {
                            effectiveTitle = tt.title
                            DownloadRepository.updateTask(taskId) { it.copy(title = tt.title) }
                        }
                        if (tt.videos.isNotEmpty()) {
                            val v = tt.videos.first()
                            val directRes = runCatching {
                                runDirectBatch(
                                    taskId = taskId,
                                    sourceUrl = tt.resolvedUrl,
                                    title = effectiveTitle,
                                    workDir = workDir,
                                    urls = listOf(v.url),
                                    isAudioOnly = isAudioOnly,
                                    isImageDownload = false,
                                    referer = TikTokExtractor.REFERER,
                                    userAgent = v.userAgent,
                                    cookieHeader = cookieHeader,
                                    platformLabel = platformLabel
                                )
                            }
                            if (directRes.isSuccess) return
                            val err = directRes.exceptionOrNull()
                            if (err is CancellationException || err is YoutubeDL.CanceledException) throw err
                            workDir.deleteRecursively()
                            workDir.mkdirs()
                            targetUrl = tt.resolvedUrl
                            effectiveReferer = TikTokExtractor.REFERER
                            customOutputBase = effectiveTitle
                        } else if (tt.images.isNotEmpty() && !isAudioOnly) {
                            runDirectBatch(
                                taskId = taskId,
                                sourceUrl = tt.resolvedUrl,
                                title = effectiveTitle,
                                workDir = workDir,
                                urls = tt.images.map { it.url },
                                isAudioOnly = false,
                                isImageDownload = true,
                                referer = TikTokExtractor.REFERER,
                                userAgent = null,
                                cookieHeader = cookieHeader,
                                platformLabel = platformLabel
                            )
                            return
                        }
                    }
                } else if (PinterestExtractor.isPinterest(url) && customExtraArgs.isBlank()) {
                    val pin = runCatching { PinterestExtractor.extract(url, cookieHeader) }.getOrNull()
                    if (pin != null) {
                        if (isGenericPlaceholderTitle(effectiveTitle)) {
                            effectiveTitle = pin.title
                            DownloadRepository.updateTask(taskId) { it.copy(title = pin.title) }
                        }
                        val mediaUrls = if (pin.videos.isNotEmpty()) pin.videos.map { it.url } else pin.images.map { it.url }
                        val isImg = pin.videos.isEmpty()
                        if (mediaUrls.isNotEmpty()) {
                            runDirectBatch(
                                taskId = taskId,
                                sourceUrl = pin.resolvedUrl,
                                title = effectiveTitle,
                                workDir = workDir,
                                urls = mediaUrls,
                                isAudioOnly = isAudioOnly && !isImg,
                                isImageDownload = isImg,
                                referer = PinterestExtractor.REFERER,
                                userAgent = null,
                                cookieHeader = cookieHeader,
                                platformLabel = platformLabel
                            )
                            return
                        }
                    }
                } else if (XExtractor.isXUrl(url) && !formatSelector.contains("ytdlp_force") && customExtraArgs.isBlank()) {
                    DownloadRepository.updateTask(taskId) {
                        it.copy(status = TaskStatus.DOWNLOADING, statusDetail = AppStrings.tr("Resolving X direct stream...", "正在通过 X 多通道解析直链..."))
                    }
                    val xPost = runCatching { XExtractor.fetchPost(url, cookieHeader) }.getOrNull()
                    if (xPost != null) {
                        val media = xPost.media.ifEmpty { xPost.quotedPost?.media.orEmpty() }
                        val videos = media.filter { it.kind == "video" || it.kind == "gif" }
                        val photos = media.filter { it.kind == "photo" }
                        val cleanXTitle = xPost.text.lines().firstOrNull { it.isNotBlank() }?.take(72)?.trim()
                            ?: "@${xPost.author.handle}_${xPost.id}"
                        if (isGenericPlaceholderTitle(effectiveTitle)) {
                            effectiveTitle = cleanXTitle
                            DownloadRepository.updateTask(taskId) { it.copy(title = cleanXTitle) }
                        }
                        if (videos.isNotEmpty()) {
                            val chosenUrl = pickXVideoUrlByQuality(videos.first(), qualityLabel)
                            if (chosenUrl != null && !FormatOptions.isManifestUrl(chosenUrl)) {
                                val directRes = runCatching {
                                    runDirectBatch(
                                        taskId = taskId,
                                        sourceUrl = url,
                                        title = effectiveTitle,
                                        workDir = workDir,
                                        urls = listOf(chosenUrl),
                                        isAudioOnly = isAudioOnly,
                                        isImageDownload = false,
                                        referer = "https://x.com/",
                                        userAgent = null,
                                        cookieHeader = cookieHeader,
                                        platformLabel = platformLabel
                                    )
                                }
                                if (directRes.isSuccess) return
                                val err = directRes.exceptionOrNull()
                                if (err is CancellationException || err is YoutubeDL.CanceledException) throw err
                                workDir.deleteRecursively()
                                workDir.mkdirs()
                                // Fall through to yt-dlp with original tweet URL or chosen HLS stream
                                targetUrl = url
                                effectiveReferer = "https://x.com/"
                                customOutputBase = effectiveTitle
                            } else if (chosenUrl != null) {
                                targetUrl = chosenUrl
                                effectiveSelector = if (isAudioOnly) "ba/b/best" else "bv*+ba/b/best"
                                effectiveReferer = "https://x.com/"
                                customOutputBase = effectiveTitle
                            }
                        } else if (photos.isNotEmpty() && !isAudioOnly) {
                            runDirectBatch(
                                taskId = taskId,
                                sourceUrl = url,
                                title = effectiveTitle,
                                workDir = workDir,
                                urls = photos.map { it.url },
                                isAudioOnly = false,
                                isImageDownload = true,
                                referer = "https://x.com/",
                                userAgent = null,
                                cookieHeader = cookieHeader,
                                platformLabel = platformLabel
                            )
                            return
                        }
                    }
                } else {
                    if (BilibiliExtractor.isBilibili(url)) {
                        targetUrl = BilibiliExtractor.resolveShortUrl(url)
                        effectiveReferer = BilibiliExtractor.REFERER
                        effectiveUserAgent = effectiveUserAgent ?: HttpSafeReader.DESKTOP_UA
                    } else if (InstagramExtractor.isInstagram(url)) {
                        targetUrl = InstagramExtractor.resolveShareUrl(url)
                        effectiveReferer = InstagramExtractor.REFERER
                    } else if (RedditExtractor.isReddit(url)) {
                        targetUrl = RedditExtractor.resolveShortOrShareUrl(url)
                        effectiveReferer = RedditExtractor.REFERER
                    }
                }

                DownloadRepository.updateTask(taskId) {
                    it.copy(status = TaskStatus.DOWNLOADING, statusDetail = AppStrings.tr("Connecting...", "正在连接..."))
                }

                try {
                    executeYtDlpWithBackoff(
                        taskId = taskId,
                        targetUrl = targetUrl,
                        title = effectiveTitle,
                        workDir = workDir,
                        formatSelector = effectiveSelector,
                        isAudioOnly = isAudioOnly,
                        referer = effectiveReferer,
                        userAgent = effectiveUserAgent,
                        outputName = customOutputBase,
                        customExtraArgs = customExtraArgs
                    )
                } catch (e: YoutubeDL.CanceledException) {
                    throw e
                } catch (e: Exception) {
                    if (!fallbackUrl.isNullOrBlank() && fallbackUrl != targetUrl) {
                        workDir.deleteRecursively()
                        workDir.mkdirs()
                        DownloadRepository.updateTask(taskId) {
                            it.copy(progress = 0f, statusDetail = AppStrings.tr("Page extract failed, trying sniffed stream...", "网页解析失败，改用嗅探直链下载..."))
                        }
                        executeYtDlpWithBackoff(
                            taskId = taskId,
                            targetUrl = fallbackUrl,
                            title = effectiveTitle,
                            workDir = workDir,
                            formatSelector = "bv*+ba/b",
                            isAudioOnly = isAudioOnly,
                            referer = referer,
                            userAgent = userAgent,
                            customExtraArgs = customExtraArgs
                        )
                    } else {
                        throw e
                    }
                }

                finalizeSingleOutput(taskId, workDir, url, effectiveTitle, platformLabel)
            } catch (e: YoutubeDL.CanceledException) {
                workDir.deleteRecursively()
                DownloadRepository.updateTask(taskId) {
                    it.copy(status = TaskStatus.CANCELED, statusDetail = AppStrings.tr("Canceled", "已取消"))
                }
            } catch (e: Exception) {
                workDir.deleteRecursively()
                val msg = e.message?.lines()?.lastOrNull { it.isNotBlank() } ?: AppStrings.tr("Download failed", "下载失败")
                DownloadRepository.updateTask(taskId) {
                    it.copy(
                        status = TaskStatus.FAILED,
                        statusDetail = AppStrings.tr("Failed: $msg", "失败：$msg"),
                        errorMessage = msg
                    )
                }
            }
        }
    }

    private fun tryStartForeground(notification: Notification) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFY_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIFY_ID, notification)
            }
        }
    }

    private fun isGenericPlaceholderTitle(title: String): Boolean =
        title.isBlank() || title in setOf("快速下载", "视频下载", "Quick Download", "Video Download")

    private fun defaultRefererFor(url: String): String? {
        val lower = url.lowercase()
        return when {
            XExtractor.isXUrl(url) || lower.contains("twimg.com") -> "https://x.com/"
            DouyinExtractor.isDouyin(url) -> DouyinExtractor.REFERER
            XiaohongshuExtractor.isXiaohongshu(url) || lower.contains("xhscdn.com") || lower.contains("rednotecdn.com") -> XiaohongshuExtractor.REFERER
            BilibiliExtractor.isBilibili(url) || lower.contains("bilivideo.com") -> BilibiliExtractor.REFERER
            TikTokExtractor.isTikTok(url) || lower.contains("tiktokcdn") -> TikTokExtractor.REFERER
            InstagramExtractor.isInstagram(url) -> InstagramExtractor.REFERER
            PinterestExtractor.isPinterest(url) || lower.contains("pinimg.com") -> PinterestExtractor.REFERER
            RedditExtractor.isReddit(url) || lower.contains("redd.it") -> RedditExtractor.REFERER
            else -> null
        }
    }

    private fun finalizeSingleOutput(
        taskId: String,
        workDir: File,
        sourceUrl: String,
        effectiveTitle: String,
        platformLabel: String
    ) {
        val current = DownloadRepository.getTask(taskId)
        if (current == null || current.status == TaskStatus.CANCELED) {
            workDir.deleteRecursively()
            return
        }

        val outputFile = workDir.listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") && !it.name.endsWith(".aria2") }
            ?.maxByOrNull { it.length() }
            ?: throw IllegalStateException(AppStrings.tr("No output file produced", "未找到下载输出文件"))

        DownloadRepository.updateTask(taskId) {
            it.copy(progress = 100f, statusDetail = AppStrings.tr("Saving to Downloads...", "正在保存到下载目录..."))
        }

        val exported = exportToPublicStorage(outputFile, usePictures = false, platformLabel = platformLabel)
        val sizeBytes = outputFile.length()
        workDir.deleteRecursively()

        MediaLibraryRepository.addAsset(
            title = effectiveTitle,
            platform = platformLabel,
            mimeType = exported.mimeType,
            uri = exported.uri,
            displayName = exported.displayName,
            sizeBytes = sizeBytes,
            sourceUrl = sourceUrl,
            thumbnailUrl = DownloadRepository.getTask(taskId)?.thumbnailUrl.orEmpty()
        )

        DownloadRepository.updateTask(taskId) {
            it.copy(
                status = TaskStatus.COMPLETED,
                progress = 100f,
                etaSeconds = 0L,
                statusDetail = AppStrings.tr("Saved to ${exported.locationLabel}", "已保存到 ${exported.locationLabel}"),
                outputUri = exported.uri,
                outputName = exported.displayName,
                mimeType = exported.mimeType,
                sizeBytes = sizeBytes
            )
        }
        notificationManager.notify(
            completedNotifyId(taskId),
            buildCompletedNotification(
                taskId = taskId,
                title = AppStrings.tr("Completed: $effectiveTitle", "下载完成：$effectiveTitle"),
                fileName = exported.displayName,
                outputUri = exported.uri,
                mimeType = exported.mimeType
            )
        )
    }

    private fun pickXVideoUrlByQuality(asset: XMediaAsset, qualityLabel: String): String? {
        val mp4s = asset.formats.filter { it.container == "mp4" && !FormatOptions.isManifestUrl(it.url) }
        if (mp4s.isEmpty()) return asset.url
        val targetHeight = Regex("""(\d{3,4})P""").find(qualityLabel)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (targetHeight != null) {
            mp4s.firstOrNull { it.height in 1..targetHeight }?.let { return it.url }
        }
        return mp4s.first().url
    }

    private suspend fun runLivePhotoBundle(
        taskId: String,
        sourceUrl: String,
        title: String,
        workDir: File,
        taggedUrls: List<String>,
        referer: String?,
        userAgent: String?,
        cookieHeader: String?,
        platformLabel: String
    ) {
        val safeTitle = sanitizeFileName(title)
        val imageUrls = taggedUrls.filter { it.startsWith("img::") }.map { it.removePrefix("img::") }
        val videoUrls = taggedUrls.filter { it.startsWith("vid::") }.map { it.removePrefix("vid::") }
        val total = (imageUrls.size + videoUrls.size).coerceAtLeast(1)
        val thumbUrl = DownloadRepository.getTask(taskId)?.thumbnailUrl.orEmpty()

        DownloadRepository.updateTask(taskId) {
            it.copy(
                status = TaskStatus.DOWNLOADING,
                executedCommand = "LivePhoto Bundle (${imageUrls.size} imgs + ${videoUrls.size} live)",
                statusDetail = AppStrings.tr(
                    "Downloading ${imageUrls.size} images + ${videoUrls.size} live clips...",
                    "正在下载 ${imageUrls.size} 张原图 + ${videoUrls.size} 段实况视频..."
                )
            )
        }

        var done = 0
        var totalSize = 0L
        val exportedImages = mutableListOf<ExportResult>()
        var lastVideoExport: ExportResult? = null

        imageUrls.forEachIndexed { idx, imgUrl ->
            if (DownloadRepository.getTask(taskId)?.status == TaskStatus.CANCELED) return
            val ext = guessExtFromUrl(imgUrl, "jpg")
            val rawFile = File(workDir, "${safeTitle}_${idx + 1}.$ext")
            val downloaded = runCatching {
                downloadUrlWithRetry(
                    url = imgUrl,
                    dest = rawFile,
                    referer = referer,
                    userAgent = userAgent ?: DouyinExtractor.DESKTOP_UA,
                    cookieHeader = cookieHeader,
                    expectMedia = false
                ) { pct, speed ->
                    val overall = ((done + pct / 100f) / total.toFloat()) * 100f
                    DownloadRepository.updateTask(taskId) {
                        if (it.status == TaskStatus.CANCELED) it
                        else it.copy(
                            progress = overall,
                            statusDetail = AppStrings.tr(
                                "Image ${idx + 1}/${imageUrls.size} ${speed.orEmpty()}".trim(),
                                "原图 ${idx + 1}/${imageUrls.size} ${speed.orEmpty()}".trim()
                            )
                        )
                    }
                }
            }
            if (downloaded.isFailure) {
                downloadUrlWithRetry(
                    url = imgUrl,
                    dest = rawFile,
                    referer = "https://www.iesdouyin.com/",
                    userAgent = DouyinExtractor.IPHONE_UA,
                    cookieHeader = cookieHeader,
                    expectMedia = false
                ) { _, _ -> }
            }
            val finalImg = fixImageExtensionByMagic(rawFile)
            val exp = exportToPublicStorage(finalImg, usePictures = true, platformLabel = platformLabel)
            totalSize += finalImg.length()
            exportedImages += exp
            done++
        }

        if (exportedImages.size > 1) {
            val firstExp = exportedImages.first()
            MediaLibraryRepository.addGalleryAsset(
                title = title,
                platform = platformLabel,
                mimeType = firstExp.mimeType,
                uris = exportedImages.map { it.uri },
                displayName = firstExp.displayName,
                totalBytes = totalSize,
                sourceUrl = sourceUrl,
                thumbnailUrl = thumbUrl
            )
        } else if (exportedImages.size == 1) {
            val exp = exportedImages.first()
            MediaLibraryRepository.addAsset(
                title = title,
                platform = platformLabel,
                mimeType = exp.mimeType,
                uri = exp.uri,
                displayName = exp.displayName,
                sizeBytes = totalSize,
                sourceUrl = sourceUrl,
                thumbnailUrl = thumbUrl
            )
        }

        videoUrls.forEachIndexed { idx, vidUrl ->
            if (DownloadRepository.getTask(taskId)?.status == TaskStatus.CANCELED) return
            val rawFile = File(workDir, "${safeTitle}_${idx + 1}_live.mp4")
            downloadUrlWithRetry(
                url = vidUrl,
                dest = rawFile,
                referer = "https://www.iesdouyin.com/",
                userAgent = DouyinExtractor.IPHONE_UA,
                cookieHeader = cookieHeader,
                expectMedia = true
            ) { pct, speed ->
                val overall = ((done + pct / 100f) / total.toFloat()) * 100f
                DownloadRepository.updateTask(taskId) {
                    if (it.status == TaskStatus.CANCELED) it
                    else it.copy(
                        progress = overall,
                        statusDetail = AppStrings.tr(
                            "Live clip ${idx + 1}/${videoUrls.size} ${speed.orEmpty()}".trim(),
                            "实况视频 ${idx + 1}/${videoUrls.size} ${speed.orEmpty()}".trim()
                        )
                    )
                }
            }
            val exp = exportToPublicStorage(rawFile, usePictures = false, platformLabel = platformLabel)
            val fLen = rawFile.length()
            totalSize += fLen
            lastVideoExport = exp
            done++
            MediaLibraryRepository.addAsset(
                title = if (videoUrls.size > 1) "$title (Live ${idx + 1})" else "$title (Live)",
                platform = platformLabel,
                mimeType = exp.mimeType,
                uri = exp.uri,
                displayName = exp.displayName,
                sizeBytes = fLen,
                sourceUrl = sourceUrl,
                thumbnailUrl = thumbUrl
            )
        }

        val lastOut = lastVideoExport ?: exportedImages.lastOrNull()
            ?: throw IllegalStateException(AppStrings.tr("Live Photo bundle produced no files", "实况图集未产出文件"))
        workDir.deleteRecursively()
        DownloadRepository.updateTask(taskId) {
            it.copy(
                status = TaskStatus.COMPLETED,
                progress = 100f,
                etaSeconds = 0L,
                statusDetail = AppStrings.tr(
                    "Saved ${exportedImages.size} imgs + ${videoUrls.size} live clips",
                    "已完成 ${exportedImages.size} 张原图 + ${videoUrls.size} 段实况视频"
                ),
                outputUri = lastOut.uri,
                outputName = lastOut.displayName,
                mimeType = lastOut.mimeType,
                sizeBytes = totalSize
            )
        }
        val firstOut = exportedImages.firstOrNull() ?: lastOut
        notificationManager.notify(
            completedNotifyId(taskId),
            buildCompletedNotification(
                taskId = taskId,
                title = AppStrings.tr("Completed: $title", "下载完成：$title"),
                fileName = "${exportedImages.size}P + ${videoUrls.size} Live",
                outputUri = firstOut.uri,
                mimeType = firstOut.mimeType
            )
        )
    }

    private suspend fun runDirectBatch(
        taskId: String,
        sourceUrl: String,
        title: String,
        workDir: File,
        urls: List<String>,
        isAudioOnly: Boolean,
        isImageDownload: Boolean,
        referer: String?,
        userAgent: String?,
        cookieHeader: String?,
        platformLabel: String
    ) {
        val safeTitle = sanitizeFileName(title)
        val cmdDesc = "HTTP Direct (${urls.size} item${if (urls.size > 1) "s" else ""}): ${urls.first()}"
        DownloadRepository.updateTask(taskId) {
            it.copy(
                status = TaskStatus.DOWNLOADING,
                executedCommand = cmdDesc,
                statusDetail = AppStrings.tr("Direct download (${urls.size} item${if (urls.size > 1) "s" else ""})...", "正在直连下载 (${urls.size} 项)...")
            )
        }

        val exportedItems = mutableListOf<Pair<ExportResult, Long>>()
        var lastExported: ExportResult? = null
        var totalSize = 0L
        val total = urls.size
        val thumbUrl = DownloadRepository.getTask(taskId)?.thumbnailUrl.orEmpty()
        urls.forEachIndexed { idx, fileUrl ->
            val current = DownloadRepository.getTask(taskId)
            if (current == null || current.status == TaskStatus.CANCELED) return

            val ext = guessExtFromUrl(fileUrl, if (isImageDownload) "jpg" else "mp4")
            val suffix = if (total > 1) "_${idx + 1}" else ""
            val rawFile = File(workDir, "${safeTitle}${suffix}.$ext")
            downloadUrlWithRetry(
                url = fileUrl,
                dest = rawFile,
                referer = referer,
                userAgent = userAgent,
                cookieHeader = cookieHeader,
                expectMedia = !isImageDownload
            ) { pct, speedStr ->
                val overall = ((idx.toFloat() + (pct / 100f)) / total.toFloat()) * 100f
                val detail = buildString {
                    if (total > 1) append(AppStrings.tr("${idx + 1}/$total · ", "第 ${idx + 1}/$total 项 · "))
                    append(AppStrings.tr(String.format("Downloading %.0f%%", overall), String.format("下载中 %.0f%%", overall)))
                    if (!speedStr.isNullOrBlank()) append(" · $speedStr")
                }
                DownloadRepository.updateTask(taskId) {
                    if (it.status == TaskStatus.CANCELED) it
                    else it.copy(status = TaskStatus.DOWNLOADING, progress = overall, statusDetail = detail)
                }
            }

            var finalFile = if (isImageDownload) fixImageExtensionByMagic(rawFile) else rawFile
            if (isAudioOnly && !finalFile.extension.equals(AppSettings.audioFormat.value, ignoreCase = true)) {
                val targetAudioFmt = AppSettings.audioFormat.value
                DownloadRepository.updateTask(taskId) {
                    it.copy(progress = 92f, statusDetail = AppStrings.tr("Extracting audio (${targetAudioFmt.uppercase()})...", "正在提取音频 (${targetAudioFmt.uppercase()})..."))
                }
                val outAudio = File(workDir, "${safeTitle}${suffix}.$targetAudioFmt")
                val converted = LocalToolsEngine.convertAudioSync(applicationContext, finalFile, outAudio, targetAudioFmt)
                if (converted) {
                    finalFile.delete()
                    finalFile = outAudio
                }
            }

            val exported = exportToPublicStorage(
                source = finalFile,
                usePictures = isImageDownload,
                platformLabel = platformLabel
            )
            val fileLen = finalFile.length()
            totalSize += fileLen
            lastExported = exported
            exportedItems += (exported to fileLen)
            if (!isImageDownload || total <= 1) {
                MediaLibraryRepository.addAsset(
                    title = if (total > 1) "$title (${idx + 1}/$total)" else title,
                    platform = platformLabel,
                    mimeType = exported.mimeType,
                    uri = exported.uri,
                    displayName = exported.displayName,
                    sizeBytes = fileLen,
                    sourceUrl = sourceUrl,
                    thumbnailUrl = thumbUrl
                )
            }
        }

        if (isImageDownload && exportedItems.size > 1) {
            val firstExp = exportedItems.first().first
            MediaLibraryRepository.addGalleryAsset(
                title = title,
                platform = platformLabel,
                mimeType = firstExp.mimeType,
                uris = exportedItems.map { it.first.uri },
                displayName = firstExp.displayName,
                totalBytes = totalSize,
                sourceUrl = sourceUrl,
                thumbnailUrl = thumbUrl
            )
        }

        val finalExported = lastExported ?: throw IllegalStateException(AppStrings.tr("Direct download produced no file", "直连下载未产出文件"))
        workDir.deleteRecursively()
        val summaryLocation = if (total > 1) {
            AppStrings.tr("Saved $total files · ${finalExported.locationLabel}", "已完成 $total 个文件 · ${finalExported.locationLabel}")
        } else {
            AppStrings.tr("Saved to ${finalExported.locationLabel}", "已保存到 ${finalExported.locationLabel}")
        }
        DownloadRepository.updateTask(taskId) {
            it.copy(
                status = TaskStatus.COMPLETED,
                progress = 100f,
                etaSeconds = 0L,
                statusDetail = summaryLocation,
                outputUri = finalExported.uri,
                outputName = finalExported.displayName,
                mimeType = finalExported.mimeType,
                sizeBytes = totalSize
            )
        }
        val firstOutput = exportedItems.firstOrNull()?.first ?: finalExported
        notificationManager.notify(
            completedNotifyId(taskId),
            buildCompletedNotification(
                taskId = taskId,
                title = AppStrings.tr("Completed: $title", "下载完成：$title"),
                fileName = if (exportedItems.size > 1) AppStrings.tr("${exportedItems.size} photos saved", "已保存 ${exportedItems.size} 张原图") else finalExported.displayName,
                outputUri = firstOutput.uri,
                mimeType = firstOutput.mimeType
            )
        )
    }

    private suspend fun downloadUrlWithRetry(
        url: String,
        dest: File,
        referer: String?,
        userAgent: String?,
        cookieHeader: String?,
        expectMedia: Boolean,
        onProgress: (Float, String?) -> Unit
    ) {
        var attempt = 0
        var lastErr: Exception? = null
        while (attempt < 3) {
            try {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 20_000
                    readTimeout = 30_000
                    setRequestProperty(
                        "User-Agent",
                        userAgent ?: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/139.0.0.0 Safari/537.36"
                    )
                    if (!referer.isNullOrBlank()) setRequestProperty("Referer", referer)
                    if (!cookieHeader.isNullOrBlank()) setRequestProperty("Cookie", cookieHeader)
                }
                try {
                    val code = conn.responseCode
                    if (code == 429 || code == 503) {
                        throw RateLimitException("HTTP $code")
                    }
                    if (code !in 200..299) {
                        throw IllegalStateException("下载服务器返回 HTTP $code")
                    }
                    val contentType = conn.contentType?.lowercase().orEmpty()
                    if (expectMedia && (contentType.contains("mpegurl") || contentType.contains("text/html"))) {
                        throw IllegalStateException("直链返回非媒体流 ($contentType)")
                    }
                    val totalBytes = conn.contentLengthLong
                    var downloaded = 0L
                    var lastReportMs = 0L
                    var lastSampleBytes = 0L
                    val buf = ByteArray(16 * 1024)
                    conn.inputStream.use { input ->
                        FileOutputStream(dest).use { out ->
                            while (true) {
                                val read = input.read(buf)
                                if (read < 0) break
                                out.write(buf, 0, read)
                                downloaded += read
                                val now = System.currentTimeMillis()
                                if (now - lastReportMs >= 250L) {
                                    val dt = (now - lastReportMs).coerceAtLeast(1L)
                                    val speedBps = if (lastReportMs > 0L) ((downloaded - lastSampleBytes) * 1000L / dt) else 0L
                                    lastReportMs = now
                                    lastSampleBytes = downloaded
                                    val pct = if (totalBytes > 0L) (downloaded * 100f / totalBytes) else 0f
                                    val speedStr = if (speedBps > 0L) "${FormatOptions.formatBytes(speedBps)}/s" else null
                                    onProgress(pct.coerceIn(0f, 100f), speedStr)
                                }
                            }
                        }
                    }
                    if (downloaded < 512L) {
                        throw IllegalStateException("直连返回内容过小 (${downloaded}B)")
                    }
                    onProgress(100f, null)
                    return
                } finally {
                    conn.disconnect()
                }
            } catch (e: RateLimitException) {
                lastErr = e
                attempt++
                delay(2000L * attempt)
            }
        }
        throw lastErr ?: IllegalStateException("下载请求受限")
    }

    private class RateLimitException(msg: String) : Exception(msg)

    private fun guessExtFromUrl(url: String, defaultExt: String): String {
        val lower = url.lowercase()
        when {
            lower.contains("format/png") -> return "png"
            lower.contains("format/webp") -> return "webp"
            lower.contains("format/jpeg") || lower.contains("format/jpg") || lower.contains("!rnh5jpg") -> return "jpg"
            lower.contains("format/gif") -> return "gif"
        }
        val path = lower.substringBefore('?').substringBefore('#').substringBefore('!')
        val candidate = path.substringAfterLast('.', "")
        return if (candidate in listOf("mp4", "mkv", "webm", "mov", "mp3", "m4a", "opus", "flac", "wav", "jpg", "jpeg", "png", "webp", "gif")) {
            if (candidate == "jpeg") "jpg" else candidate
        } else {
            defaultExt
        }
    }

    private fun fixImageExtensionByMagic(file: File): File {
        val head = runCatching {
            file.inputStream().use { inp ->
                val b = ByteArray(12)
                val n = inp.read(b)
                if (n > 0) b.copyOf(n) else ByteArray(0)
            }
        }.getOrDefault(ByteArray(0))
        if (head.size < 4) return file
        val detected = when {
            head[0] == 0x89.toByte() && head[1] == 0x50.toByte() && head[2] == 0x4E.toByte() && head[3] == 0x47.toByte() -> "png"
            head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() && head[2] == 0xFF.toByte() -> "jpg"
            head[0] == 0x47.toByte() && head[1] == 0x49.toByte() && head[2] == 0x46.toByte() -> "gif"
            head.size >= 12 && head[0] == 'R'.code.toByte() && head[1] == 'I'.code.toByte() &&
                head[8] == 'W'.code.toByte() && head[9] == 'E'.code.toByte() && head[10] == 'B'.code.toByte() && head[11] == 'P'.code.toByte() -> "webp"
            else -> null
        } ?: return file
        if (file.extension.equals(detected, ignoreCase = true)) return file
        val renamed = File(file.parentFile, "${file.nameWithoutExtension}.$detected")
        return if (file.renameTo(renamed)) renamed else file
    }

    private suspend fun executeYtDlpWithBackoff(
        taskId: String,
        targetUrl: String,
        title: String,
        workDir: File,
        formatSelector: String,
        isAudioOnly: Boolean,
        referer: String?,
        userAgent: String?,
        outputName: String? = null,
        customExtraArgs: String = ""
    ) {
        var attempt = 0
        while (true) {
            try {
                executeOnce(
                    taskId = taskId,
                    targetUrl = targetUrl,
                    title = title,
                    workDir = workDir,
                    formatSelector = formatSelector,
                    isAudioOnly = isAudioOnly,
                    referer = referer,
                    userAgent = userAgent,
                    outputName = outputName,
                    customExtraArgs = customExtraArgs
                )
                return
            } catch (e: YoutubeDL.CanceledException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message.orEmpty()
                val rateLimited = msg.contains("429") || msg.contains("Too Many Requests", ignoreCase = true)
                if (rateLimited && attempt < 2) {
                    attempt++
                    val waitSec = attempt * 4
                    DownloadRepository.updateTask(taskId) {
                        it.copy(statusDetail = AppStrings.tr("Rate limited (429), retrying in ${waitSec}s...", "遇到限速 (429)，${waitSec}s 后自动退避重试..."))
                    }
                    delay(waitSec * 1000L)
                    workDir.deleteRecursively()
                    workDir.mkdirs()
                } else {
                    throw e
                }
            }
        }
    }

    private fun executeOnce(
        taskId: String,
        targetUrl: String,
        title: String,
        workDir: File,
        formatSelector: String,
        isAudioOnly: Boolean,
        referer: String?,
        userAgent: String?,
        outputName: String? = null,
        customExtraArgs: String = ""
    ) {
        val threads = AppSettings.threads.value
        val useAria2c = AppSettings.useAria2c.value
        val audioFmt = AppSettings.audioFormat.value
        val subMode = AppSettings.subtitleMode.value
        val embedMeta = AppSettings.embedMetadata.value
        val sponsorBlock = AppSettings.sponsorBlock.value

        val outputTemplate = if (outputName != null) {
            val tag = PlatformDetector.detect(targetUrl).id
            File(workDir, "${sanitizeFileName(outputName)} [$tag].%(ext)s").absolutePath
        } else {
            File(workDir, "%(title).80B [%(id)s].%(ext)s").absolutePath
        }

        val request = YoutubeDLRequest(targetUrl)
        val cmdLog = mutableListOf("yt-dlp")
        fun addOpt(flag: String, value: String? = null) {
            if (value == null) {
                request.addOption(flag)
                cmdLog += flag
            } else {
                request.addOption(flag, value)
                cmdLog += "$flag \"$value\""
            }
        }

        val safeSelector = if (formatSelector.startsWith("bv*") && !formatSelector.endsWith("/best")) {
            "$formatSelector/b/best"
        } else {
            formatSelector
        }
        addOpt("-f", safeSelector)
        addOpt("-o", outputTemplate)
        addOpt("--no-mtime")
        addOpt("--no-playlist")
        request.addOption("-N", threads)
        cmdLog += "-N $threads"

        val skipAria2 = FormatOptions.isManifestUrl(targetUrl) ||
            XExtractor.isXUrl(targetUrl) ||
            XiaohongshuExtractor.isXiaohongshu(targetUrl) ||
            targetUrl.contains("twimg.com", ignoreCase = true) ||
            targetUrl.contains("xhscdn.com", ignoreCase = true) ||
            targetUrl.contains("rednotecdn.com", ignoreCase = true) ||
            targetUrl.contains("bilibili.com", ignoreCase = true) ||
            targetUrl.contains("bilivideo.com", ignoreCase = true) ||
            targetUrl.contains("tiktokcdn", ignoreCase = true)
        if (useAria2c && threads > 1 && !skipAria2) {
            addOpt("--downloader", "libaria2c.so")
            addOpt("--external-downloader-args", "aria2c:-x $threads -s $threads -k 1M --file-allocation=none")
        }

        if (!referer.isNullOrBlank()) addOpt("--add-header", "Referer:$referer")
        if (!userAgent.isNullOrBlank()) addOpt("--user-agent", userAgent)

        val cookieFile = CookieStore.cookieFileFor(this, targetUrl)
            ?: referer?.let { CookieStore.cookieFileFor(this, it) }
        if (cookieFile != null) {
            addOpt("--cookies", cookieFile.absolutePath)
        }

        if (isAudioOnly) {
            addOpt("-x")
            addOpt("--audio-format", audioFmt)
            addOpt("--audio-quality", "0")
        } else {
            addOpt("--merge-output-format", "mp4")
            if (subMode == "srt") {
                addOpt("--write-subs")
                addOpt("--write-auto-subs")
                addOpt("--sub-langs", "zh.*,en.*")
                addOpt("--sub-format", "srt")
            } else if (subMode == "embed") {
                addOpt("--write-subs")
                addOpt("--embed-subs")
                addOpt("--sub-langs", "zh.*,en.*")
            }
        }

        if (embedMeta) {
            addOpt("--embed-metadata")
        }
        if (sponsorBlock && PlatformDetector.detect(targetUrl) == PlatformKind.YOUTUBE) {
            addOpt("--sponsorblock-remove", "sponsor")
        }

        if (customExtraArgs.isNotBlank()) {
            splitShellArgs(customExtraArgs).forEach { token ->
                request.addOption(token)
                cmdLog += token
            }
        }

        val fullCmd = cmdLog.joinToString(" ") + " \"$targetUrl\""
        DownloadRepository.updateTask(taskId) {
            it.copy(executedCommand = fullCmd)
        }

        val logBuf = StringBuilder()
        var lastNotifyTime = 0L
        YoutubeDL.execute(request, taskId) { rawProgress, etaInSeconds, line ->
            if (line.isNotBlank()) {
                if (logBuf.length > 1800) logBuf.delete(0, 600)
                logBuf.append(line.trim()).append('\n')
            }
            val clamped = if (rawProgress < 0f) 0f else rawProgress.coerceIn(0f, 100f)
            val speed = ytSpeedRegex.find(line)?.groupValues?.getOrNull(1)
                ?: ariaSpeedRegex.find(line)?.groupValues?.getOrNull(1)?.let { "$it/s" }
            val speedSuffix = if (!speed.isNullOrBlank()) " · $speed" else ""

            val baseDetail = when {
                clamped > 0f && etaInSeconds > 0 ->
                    AppStrings.tr(
                        String.format("Downloading %.1f%% · %ds left", clamped, etaInSeconds),
                        String.format("下载中 %.1f%% · 剩余 %ds", clamped, etaInSeconds)
                    )
                clamped > 0f ->
                    AppStrings.tr(String.format("Downloading %.1f%%", clamped), String.format("下载中 %.1f%%", clamped))
                line.isNotBlank() -> line.take(60)
                else -> AppStrings.tr("Downloading...", "下载中...")
            }
            val detail = "$baseDetail$speedSuffix"

            DownloadRepository.updateTask(taskId) {
                if (it.status == TaskStatus.CANCELED) it
                else it.copy(
                    status = TaskStatus.DOWNLOADING,
                    progress = clamped,
                    etaSeconds = etaInSeconds,
                    statusDetail = detail,
                    logTail = logBuf.toString()
                )
            }
            val now = System.currentTimeMillis()
            if (now - lastNotifyTime >= 600L) {
                lastNotifyTime = now
                notificationManager.notify(
                    NOTIFY_ID,
                    buildNotification(title, clamped.toInt(), clamped <= 0f)
                )
            }
        }
    }

    private fun splitShellArgs(raw: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuote: Char? = null
        for (ch in raw) {
            when {
                inQuote != null -> if (ch == inQuote) inQuote = null else cur.append(ch)
                ch == '"' || ch == '\'' -> inQuote = ch
                ch.isWhitespace() -> if (cur.isNotEmpty()) {
                    out += cur.toString()
                    cur.clear()
                }
                else -> cur.append(ch)
            }
        }
        if (cur.isNotEmpty()) out += cur.toString()
        return out
    }

    private fun sanitizeFileName(raw: String): String = FormatOptions.sanitizeFileName(raw)

    data class ExportResult(val uri: Uri, val displayName: String, val mimeType: String, val locationLabel: String)

    private fun exportToPublicStorage(
        source: File,
        usePictures: Boolean,
        platformLabel: String
    ): ExportResult {
        val ext = source.extension.lowercase()
        val mimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: when (ext) {
                "mp3" -> "audio/mpeg"
                "m4a" -> "audio/mp4"
                "opus" -> "audio/opus"
                "flac" -> "audio/flac"
                "wav" -> "audio/wav"
                "png" -> "image/png"
                "webp" -> "image/webp"
                "jpg", "jpeg" -> "image/jpeg"
                else -> "video/mp4"
            }
        val displayName = source.name
        val subFolder = if (AppSettings.platformSubfolders.value && platformLabel.isNotBlank()) {
            "JoelVDL/${sanitizeFileName(platformLabel)}"
        } else {
            "JoelVDL"
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (usePictures) MediaStore.Images.Media.EXTERNAL_CONTENT_URI else MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val baseDir = if (usePictures) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOWNLOADS
            val relativePath = "$baseDir/$subFolder"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = contentResolver
            val uri = resolver.insert(collection, values)
                ?: throw IllegalStateException("无法创建系统下载文件")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    source.inputStream().use { input -> input.copyTo(out) }
                } ?: throw IllegalStateException("无法写入系统目录")
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                return ExportResult(uri, displayName, mimeType, "$relativePath/$displayName")
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val root = Environment.getExternalStoragePublicDirectory(
                if (usePictures) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOWNLOADS
            )
            val dir = File(root, subFolder).apply { mkdirs() }
            var target = File(dir, displayName)
            if (target.exists()) {
                val base = source.nameWithoutExtension
                target = File(dir, "${base}_${System.currentTimeMillis()}.$ext")
            }
            source.copyTo(target, overwrite = true)
            MediaScannerConnection.scanFile(this, arrayOf(target.absolutePath), arrayOf(mimeType), null)
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", target)
            return ExportResult(uri, target.name, mimeType, "$subFolder/${target.name}")
        }
    }

    private fun maybeStopForeground() {
        val anyRunning = DownloadRepository.tasks.value.any {
            it.status == TaskStatus.QUEUED || it.status == TaskStatus.DOWNLOADING
        }
        if (!anyRunning && activeJobs.isEmpty()) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                AppStrings.tr("JoelVDL Downloads", "JoelVDL 下载进度"),
                NotificationManager.IMPORTANCE_LOW
            )
            notificationManager.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String, progress: Int, indeterminate: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("JoelVDL")
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, progress, indeterminate)
            .build()
    }

    private fun completedNotifyId(taskId: String): Int = NOTIFY_ID + 10 + (taskId.hashCode() and 0x7FFF)

    private fun buildCompletedNotification(
        taskId: String,
        title: String,
        fileName: String,
        outputUri: Uri?,
        mimeType: String
    ): Notification {
        val reqBase = (taskId.hashCode() and 0x3FFF) * 4
        val fallbackOpen = PendingIntent.getActivity(
            this,
            reqBase + 1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(AppStrings.tr("Saved: $fileName", "已保存：$fileName"))
            .setAutoCancel(true)

        if (outputUri != null) {
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(outputUri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val viewPi = PendingIntent.getActivity(
                this,
                reqBase + 2,
                viewIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, outputUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val shareChooser = Intent.createChooser(sendIntent, AppStrings.tr("Share", "分享")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val sharePi = PendingIntent.getActivity(
                this,
                reqBase + 3,
                shareChooser,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            builder
                .setContentIntent(viewPi)
                .addAction(0, AppStrings.tr("Open", "打开"), viewPi)
                .addAction(0, AppStrings.tr("Share", "分享"), sharePi)
        } else {
            builder.setContentIntent(fallbackOpen)
        }
        return builder.build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "joel_video_dl_channel"
        private const val NOTIFY_ID = 1001

        const val ACTION_START = "com.joel.videodl.ACTION_START"
        const val ACTION_CANCEL = "com.joel.videodl.ACTION_CANCEL"

        const val EXTRA_URL = "extra_url"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_QUALITY_LABEL = "extra_quality_label"
        const val EXTRA_FORMAT_SELECTOR = "extra_format_selector"
        const val EXTRA_IS_AUDIO_ONLY = "extra_is_audio_only"
        const val EXTRA_IS_IMAGE = "extra_is_image"
        const val EXTRA_DIRECT_URLS = "extra_direct_urls"
        const val EXTRA_REFERER = "extra_referer"
        const val EXTRA_USER_AGENT = "extra_user_agent"
        const val EXTRA_FALLBACK_URL = "extra_fallback_url"
        const val EXTRA_CUSTOM_ARGS = "extra_custom_args"
        const val EXTRA_THUMBNAIL_URL = "extra_thumbnail_url"
        const val EXTRA_TASK_ID = "extra_task_id"

        fun startDownload(
            context: Context,
            url: String,
            title: String,
            option: QualityOption,
            referer: String? = null,
            userAgent: String? = null,
            fallbackUrl: String? = null,
            customExtraArgs: String = "",
            thumbnailUrl: String? = null
        ) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_QUALITY_LABEL, option.label)
                putExtra(EXTRA_FORMAT_SELECTOR, option.formatSelector)
                putExtra(EXTRA_IS_AUDIO_ONLY, option.isAudioOnly)
                putExtra(EXTRA_IS_IMAGE, option.isImageDownload)
                if (option.directUrls.isNotEmpty()) {
                    putStringArrayListExtra(EXTRA_DIRECT_URLS, ArrayList(option.directUrls))
                }
                if (!referer.isNullOrBlank()) putExtra(EXTRA_REFERER, referer)
                if (!userAgent.isNullOrBlank()) putExtra(EXTRA_USER_AGENT, userAgent)
                if (!fallbackUrl.isNullOrBlank()) putExtra(EXTRA_FALLBACK_URL, fallbackUrl)
                if (customExtraArgs.isNotBlank()) putExtra(EXTRA_CUSTOM_ARGS, customExtraArgs)
                if (!thumbnailUrl.isNullOrBlank()) putExtra(EXTRA_THUMBNAIL_URL, thumbnailUrl)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                try {
                    context.startForegroundService(intent)
                } catch (_: Exception) {
                    runCatching { context.startService(intent) }
                }
            } else {
                context.startService(intent)
            }
        }

        fun cancelDownload(context: Context, taskId: String) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_CANCEL
                putExtra(EXTRA_TASK_ID, taskId)
            }
            context.startService(intent)
        }
    }
}
