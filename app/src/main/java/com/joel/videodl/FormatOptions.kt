package com.joel.videodl

import com.yausername.youtubedl_android.mapper.VideoFormat
import com.yausername.youtubedl_android.mapper.VideoInfo
import java.util.Locale

data class QualityOption(
    val id: String,
    val label: String,
    val subtitle: String,
    val formatSelector: String,
    val isAudioOnly: Boolean,
    val estimatedBytes: Long?,
    val directUrls: List<String> = emptyList(),
    val isImageDownload: Boolean = false
)

data class MediaImageItem(
    val index: Int,
    val url: String,
    val width: Int = 0,
    val height: Int = 0,
    val liveVideoUrl: String? = null
)

data class PlaylistEntryItem(
    val id: String,
    val title: String,
    val url: String,
    val durationSec: Int = 0
)

data class ParsedMedia(
    val title: String,
    val uploader: String?,
    val durationSec: Int,
    val thumbnail: String?,
    val webpageUrl: String,
    val platform: PlatformKind = PlatformKind.GENERIC,
    val images: List<MediaImageItem> = emptyList(),
    val hasVideo: Boolean = true,
    val hasAudio: Boolean = true,
    val isNotePost: Boolean = false,
    val dislikeInfo: YoutubeDislikeInfo? = null,
    val sponsorSegmentsCount: Int = 0,
    val playlistEntries: List<PlaylistEntryItem> = emptyList(),
    val isStory: Boolean = false,
    val livePhotoCount: Int = 0
)

fun VideoInfo.toParsedMedia(
    fallbackUrl: String,
    platform: PlatformKind = PlatformDetector.detect(fallbackUrl),
    dislikeInfo: YoutubeDislikeInfo? = null,
    sponsorCount: Int = 0
): ParsedMedia = ParsedMedia(
    title = title?.takeIf { it.isNotBlank() }
        ?: fulltitle?.takeIf { it.isNotBlank() }
        ?: AppStrings.tr("Untitled Video", "未命名视频"),
    uploader = uploader?.takeIf { it.isNotBlank() }
        ?: extractorKey?.takeIf { it.isNotBlank() },
    durationSec = duration,
    thumbnail = thumbnail?.takeIf { it.isNotBlank() },
    webpageUrl = webpageUrl?.takeIf { it.isNotBlank() } ?: fallbackUrl,
    platform = platform,
    dislikeInfo = dislikeInfo,
    sponsorSegmentsCount = sponsorCount
)

object FormatOptions {

    fun isManifestUrl(url: String): Boolean {
        val lower = url.trim().lowercase()
        val path = lower.substringBefore('?').substringBefore('#')
        return path.endsWith(".m3u8") ||
            path.endsWith(".mpd") ||
            lower.contains(".m3u8?") ||
            lower.contains(".mpd?") ||
            lower.contains("mpegurl")
    }

    fun sanitizeFileName(raw: String, maxChars: Int = 80): String {
        val cleaned = raw
            .replace(Regex("""[\p{Cntrl}]"""), " ")
            .replace(Regex("""[\\/:*?"<>|\r\n]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (cleaned.isEmpty()) return "joel_media"
        var clipped = if (cleaned.length > maxChars) cleaned.substring(0, maxChars) else cleaned
        if (clipped.isNotEmpty() && Character.isHighSurrogate(clipped.last())) {
            clipped = clipped.dropLast(1)
        }
        return clipped.trim().trimEnd('.').ifEmpty { "joel_media" }
    }

    fun buildLiveBundleUrls(images: List<MediaImageItem>): List<String> = buildList {
        for (im in images) {
            add("img::${im.url}")
            if (!im.liveVideoUrl.isNullOrBlank()) {
                add("vid::${im.liveVideoUrl}")
            }
        }
    }

    fun buildLiveBundleFromDouyin(images: List<DouyinImageItem>): List<String> = buildList {
        for (im in images) {
            add("img::${im.imageUrl}")
            if (!im.liveVideoUrl.isNullOrBlank()) {
                add("vid::${im.liveVideoUrl}")
            }
        }
    }

    fun buildDouyinMediaAndOptions(
        url: String,
        r: DouyinResult,
        audioFormat: String = "mp3"
    ): Pair<ParsedMedia, List<QualityOption>> {
        val mediaImages = r.images.map {
            MediaImageItem(
                index = it.index,
                url = it.imageUrl,
                width = it.width,
                height = it.height,
                liveVideoUrl = it.liveVideoUrl
            )
        }
        val hasVideo = !r.videoId.isNullOrBlank() || !r.rawPlayUrl.isNullOrBlank()
        val hasAudio = hasVideo || !r.musicUrl.isNullOrBlank()
        val liveCount = mediaImages.count { !it.liveVideoUrl.isNullOrBlank() }
        val parsed = ParsedMedia(
            title = r.title,
            uploader = r.author,
            durationSec = r.durationSec,
            thumbnail = r.coverUrl ?: mediaImages.firstOrNull()?.url,
            webpageUrl = url,
            platform = PlatformKind.DOUYIN,
            images = mediaImages,
            hasVideo = hasVideo,
            hasAudio = hasAudio,
            isNotePost = r.isImagePost,
            isStory = r.isStory,
            livePhotoCount = liveCount
        )

        val opts = mutableListOf<QualityOption>()
        if (hasVideo) {
            opts.addAll(buildDouyinOptions(audioFormat))
        }
        if (mediaImages.isNotEmpty()) {
            val liveItems = mediaImages.mapNotNull { it.liveVideoUrl }
            if (liveItems.isNotEmpty()) {
                opts += QualityOption(
                    id = "douyin_live_bundle",
                    label = AppStrings.tr(
                        "Full Live Photos (${mediaImages.size} imgs + ${liveItems.size} live)",
                        "实况完整下载（${mediaImages.size} 张原图 + ${liveItems.size} 段动图）"
                    ),
                    subtitle = AppStrings.tr(
                        "Static high-res + matching _live.mp4",
                        "静态无水印原图 + 对应动态小视频"
                    ),
                    formatSelector = "direct:live_bundle",
                    isAudioOnly = false,
                    estimatedBytes = null,
                    directUrls = buildLiveBundleUrls(mediaImages),
                    isImageDownload = false
                )
            }
            opts += QualityOption(
                id = "douyin_images",
                label = AppStrings.tr("Original Images (${mediaImages.size})", "无水印原图 (${mediaImages.size} 张)"),
                subtitle = AppStrings.tr("Save to Pictures/JoelVDL", "保存高清原图至相册 Pictures/JoelVDL"),
                formatSelector = "direct:images",
                isAudioOnly = false,
                estimatedBytes = null,
                directUrls = mediaImages.map { it.url },
                isImageDownload = true
            )
            if (liveItems.isNotEmpty()) {
                opts += QualityOption(
                    id = "douyin_live",
                    label = AppStrings.tr("Live Photo Videos (${liveItems.size})", "实况动图视频 (${liveItems.size} 段)"),
                    subtitle = AppStrings.tr("Save Live Photo MP4s", "保存 Live Photo MP4"),
                    formatSelector = "direct:videos",
                    isAudioOnly = false,
                    estimatedBytes = null,
                    directUrls = liveItems
                )
            }
        }
        if (!hasVideo && !r.musicUrl.isNullOrBlank()) {
            opts += QualityOption(
                id = "douyin_bgm",
                label = AppStrings.tr("Extract BGM (${audioFormat.uppercase()})", "提取背景音乐 (${audioFormat.uppercase()})"),
                subtitle = AppStrings.tr("Direct background audio stream", "图文背景配乐直链"),
                formatSelector = "direct:audio",
                isAudioOnly = true,
                estimatedBytes = null,
                directUrls = listOf(r.musicUrl)
            )
        }
        return parsed to opts
    }

    fun buildDouyinOptions(audioFormat: String = "mp3"): List<QualityOption> = listOf(
        QualityOption(
            id = "douyin_1080p",
            label = AppStrings.tr("Best Quality (No Watermark 1080P)", "最佳画质（无水印 1080P）"),
            subtitle = AppStrings.tr("Douyin no-watermark direct", "抖音无水印直链"),
            formatSelector = "douyin:1080p",
            isAudioOnly = false,
            estimatedBytes = null
        ),
        QualityOption(
            id = "douyin_720p",
            label = AppStrings.tr("720P No Watermark", "720P 无水印"),
            subtitle = AppStrings.tr("Douyin no-watermark direct", "抖音无水印直链"),
            formatSelector = "douyin:720p",
            isAudioOnly = false,
            estimatedBytes = null
        ),
        QualityOption(
            id = "douyin_audio",
            label = AppStrings.tr("Audio Only ${audioFormat.uppercase()}", "仅音频 ${audioFormat.uppercase()}"),
            subtitle = AppStrings.tr("Extract and convert audio track", "提取音轨并转码"),
            formatSelector = "douyin:720p",
            isAudioOnly = true,
            estimatedBytes = null
        )
    )

    fun buildXiaohongshuMediaAndOptions(
        rawUrl: String,
        r: XhsNoteResult,
        audioFormat: String = "mp3"
    ): Pair<ParsedMedia, List<QualityOption>> {
        val mediaImages = r.images.map {
            MediaImageItem(
                index = it.index,
                url = it.url,
                width = it.width,
                height = it.height,
                liveVideoUrl = it.liveVideoUrl
            )
        }
        val hasVideo = r.videos.isNotEmpty()
        val parsed = ParsedMedia(
            title = r.title,
            uploader = r.author,
            durationSec = r.durationSec,
            thumbnail = r.coverUrl ?: mediaImages.firstOrNull()?.url,
            webpageUrl = r.resolvedUrl.ifBlank { rawUrl },
            platform = PlatformKind.XIAOHONGSHU,
            images = if (hasVideo) emptyList() else mediaImages,
            hasVideo = hasVideo,
            hasAudio = hasVideo,
            isNotePost = !hasVideo && mediaImages.isNotEmpty()
        )
        val opts = mutableListOf<QualityOption>()
        if (hasVideo) {
            r.videos.forEachIndexed { idx, v ->
                val brText = if (!v.isMasterOriginal && v.bitrate > 0L) "${v.bitrate / 1000} kbps · " else ""
                val dimText = if (v.width > 0 && v.height > 0) "${v.width}×${v.height}" else if (v.isMasterOriginal) AppStrings.tr("Uncompressed original upload", "未压缩原始母带") else "MP4"
                val szText = if (v.sizeBytes > 0L) " · ${formatBytes(v.sizeBytes)}" else ""
                opts += QualityOption(
                    id = "xhs_v_$idx",
                    label = v.label,
                    subtitle = "$brText$dimText$szText",
                    formatSelector = "direct:video",
                    isAudioOnly = false,
                    estimatedBytes = v.sizeBytes.takeIf { it > 0L },
                    directUrls = listOf(v.url)
                )
            }
            val audioSrc = r.videos.firstOrNull { !it.isMasterOriginal }?.url ?: r.videos.first().url
            opts += QualityOption(
                id = "xhs_audio",
                label = AppStrings.tr("Audio Only ${audioFormat.uppercase()}", "仅音频 ${audioFormat.uppercase()}"),
                subtitle = AppStrings.tr("Extract video audio track", "提取视频音轨"),
                formatSelector = "direct:audio",
                isAudioOnly = true,
                estimatedBytes = null,
                directUrls = listOf(audioSrc)
            )
        }
        if (!hasVideo && mediaImages.isNotEmpty()) {
            opts += QualityOption(
                id = "xhs_images",
                label = AppStrings.tr("No-Watermark Images (${mediaImages.size})", "无水印原图 (${mediaImages.size} 张)"),
                subtitle = AppStrings.tr("Save original JPEGs to Pictures/JoelVDL", "保存无水印原图至相册 Pictures/JoelVDL"),
                formatSelector = "direct:images",
                isAudioOnly = false,
                estimatedBytes = null,
                directUrls = mediaImages.map { it.url },
                isImageDownload = true
            )
            val liveItems = mediaImages.mapNotNull { it.liveVideoUrl }
            if (liveItems.isNotEmpty()) {
                opts += QualityOption(
                    id = "xhs_live",
                    label = AppStrings.tr("Live Photo Videos (${liveItems.size})", "实况动图视频 (${liveItems.size} 段)"),
                    subtitle = AppStrings.tr("Save Live Photo MP4 clips", "保存 Live Photo 动图 MP4"),
                    formatSelector = "direct:videos",
                    isAudioOnly = false,
                    estimatedBytes = null,
                    directUrls = liveItems
                )
            }
        }
        return parsed to opts
    }

    fun buildNativeSocialMediaAndOptions(
        rawUrl: String,
        r: NativeSocialResult,
        audioFormat: String = "mp3"
    ): Pair<ParsedMedia, List<QualityOption>> {
        val hasVideo = r.videos.isNotEmpty()
        val parsed = ParsedMedia(
            title = r.title,
            uploader = r.author,
            durationSec = r.durationSec,
            thumbnail = r.coverUrl ?: r.images.firstOrNull()?.url,
            webpageUrl = r.resolvedUrl.ifBlank { rawUrl },
            platform = r.platform,
            images = r.images,
            hasVideo = hasVideo,
            hasAudio = hasVideo || !r.musicUrl.isNullOrBlank(),
            isNotePost = !hasVideo && r.images.isNotEmpty(),
            playlistEntries = r.playlistEntries
        )
        val opts = mutableListOf<QualityOption>()
        if (r.videos.size == 1) {
            val v = r.videos.first()
            opts += QualityOption(
                id = "${r.platform.id}_v0",
                label = v.label,
                subtitle = v.subtitle,
                formatSelector = "direct:video",
                isAudioOnly = false,
                estimatedBytes = null,
                directUrls = listOf(v.url)
            )
        } else if (r.videos.size > 1) {
            r.videos.forEachIndexed { idx, v ->
                opts += QualityOption(
                    id = "${r.platform.id}_v$idx",
                    label = v.label,
                    subtitle = v.subtitle,
                    formatSelector = "direct:video",
                    isAudioOnly = false,
                    estimatedBytes = null,
                    directUrls = listOf(v.url)
                )
            }
        }
        if (hasVideo) {
            opts += QualityOption(
                id = "${r.platform.id}_audio",
                label = AppStrings.tr("Audio Only ${audioFormat.uppercase()}", "仅音频 ${audioFormat.uppercase()}"),
                subtitle = AppStrings.tr("Extract audio track", "提取视频音轨"),
                formatSelector = "direct:audio",
                isAudioOnly = true,
                estimatedBytes = null,
                directUrls = listOf(r.videos.first().url)
            )
        } else if (!r.musicUrl.isNullOrBlank()) {
            opts += QualityOption(
                id = "${r.platform.id}_bgm",
                label = AppStrings.tr("Extract Audio (${audioFormat.uppercase()})", "提取背景音乐 (${audioFormat.uppercase()})"),
                subtitle = AppStrings.tr("Direct audio track", "背景配乐直链"),
                formatSelector = "direct:audio",
                isAudioOnly = true,
                estimatedBytes = null,
                directUrls = listOf(r.musicUrl)
            )
        }
        if (r.images.isNotEmpty()) {
            opts += QualityOption(
                id = "${r.platform.id}_images",
                label = AppStrings.tr("Original Images (${r.images.size})", "原图下载 (${r.images.size} 张)"),
                subtitle = AppStrings.tr("Save to Pictures/JoelVDL", "保存高清原图至相册"),
                formatSelector = "direct:images",
                isAudioOnly = false,
                estimatedBytes = null,
                directUrls = r.images.map { it.url },
                isImageDownload = true
            )
        }
        return parsed to opts
    }

    fun buildXMediaAndOptions(
        rawUrl: String,
        post: XPostData,
        audioFormat: String = "mp3"
    ): Pair<ParsedMedia, List<QualityOption>> {
        val effectiveMedia = post.media.ifEmpty { post.quotedPost?.media.orEmpty() }
        val videoAssets = effectiveMedia.filter { it.kind == "video" || it.kind == "gif" }
        val photoAssets = effectiveMedia.filter { it.kind == "photo" }

        val firstVideo = videoAssets.firstOrNull()
        val thumb = firstVideo?.thumbnailUrl ?: photoAssets.firstOrNull()?.thumbnailUrl
        val cleanTitle = post.text.lines().firstOrNull { it.isNotBlank() }?.take(72)?.trim()
            ?.ifEmpty { null }
            ?: AppStrings.tr("@${post.author.handle}'s X Post", "@${post.author.handle} 的 X 帖子")

        val mediaImages = photoAssets.mapIndexed { i, p ->
            MediaImageItem(index = i + 1, url = p.url, width = p.width, height = p.height)
        }

        val parsed = ParsedMedia(
            title = cleanTitle,
            uploader = "${post.author.name} (@${post.author.handle})",
            durationSec = firstVideo?.durationSec ?: 0,
            thumbnail = thumb,
            webpageUrl = rawUrl,
            platform = PlatformKind.X,
            images = mediaImages,
            hasVideo = videoAssets.isNotEmpty(),
            hasAudio = videoAssets.any { it.kind == "video" }
        )

        val opts = mutableListOf<QualityOption>()
        if (videoAssets.size == 1 && firstVideo != null) {
            val mp4Formats = firstVideo.formats.filter {
                it.container == "mp4" && !isManifestUrl(it.url)
            }
            if (mp4Formats.isNotEmpty()) {
                mp4Formats.forEachIndexed { idx, f ->
                    val res = if (f.height > 0) "${f.height}P" else if (idx == 0) AppStrings.tr("Best", "最高画质") else AppStrings.tr("Stream ${idx + 1}", "清晰度 ${idx + 1}")
                    val brText = if (f.bitrate > 0) "${f.bitrate / 1000} kbps · " else ""
                    val dimText = if (f.width > 0 && f.height > 0) "${f.width}×${f.height}" else AppStrings.tr("Direct MP4", "MP4 直链")
                    opts += QualityOption(
                        id = "x_mp4_$idx",
                        label = if (firstVideo.kind == "gif") AppStrings.tr("GIF MP4 ($res)", "动图 MP4 ($res)") else "$res MP4",
                        subtitle = "$brText$dimText",
                        formatSelector = "direct:video",
                        isAudioOnly = false,
                        estimatedBytes = null,
                        directUrls = listOf(f.url)
                    )
                }
            } else {
                val isHls = isManifestUrl(firstVideo.url)
                opts += QualityOption(
                    id = "x_best",
                    label = if (isHls) AppStrings.tr("Best Quality (HLS MP4)", "最佳画质 (HLS 合并 MP4)") else AppStrings.tr("Best Quality", "最佳画质"),
                    subtitle = if (isHls) AppStrings.tr("X adaptive stream auto-mux", "X 自适应视频流自动合片") else AppStrings.tr("X native media stream", "X 原生媒体流"),
                    formatSelector = if (isHls) "bv*+ba/b/best" else "direct:video",
                    isAudioOnly = false,
                    estimatedBytes = null,
                    directUrls = if (isHls) emptyList() else listOf(firstVideo.url)
                )
            }
            if (firstVideo.kind == "video") {
                val directMp4 = mp4Formats.firstOrNull()?.url
                opts += QualityOption(
                    id = "x_audio",
                    label = AppStrings.tr("Audio Only ${audioFormat.uppercase()}", "仅音频 ${audioFormat.uppercase()}"),
                    subtitle = AppStrings.tr("Extract audio track", "提取视频音轨"),
                    formatSelector = if (directMp4 != null) "direct:audio" else "ba/b/best",
                    isAudioOnly = true,
                    estimatedBytes = null,
                    directUrls = if (directMp4 != null) listOf(directMp4) else emptyList()
                )
            }
        } else if (videoAssets.size > 1) {
            val resolvedUrls = videoAssets.map { v ->
                v.formats.firstOrNull { f -> f.container == "mp4" && !isManifestUrl(f.url) }?.url ?: v.url
            }
            opts += QualityOption(
                id = "x_all_videos",
                label = AppStrings.tr("All Videos (${videoAssets.size})", "全部视频 (${videoAssets.size} 个)"),
                subtitle = AppStrings.tr("Batch download highest-res clips", "批量下载该帖全部最高画质视频"),
                formatSelector = "direct:videos",
                isAudioOnly = false,
                estimatedBytes = null,
                directUrls = resolvedUrls
            )
        }

        if (photoAssets.isNotEmpty()) {
            opts += QualityOption(
                id = "x_photos",
                label = AppStrings.tr("Original Photos (${photoAssets.size} :orig)", "原图下载 (${photoAssets.size} 张 :orig)"),
                subtitle = AppStrings.tr("Save full-resolution photos to gallery", "最高分辨率原图至相册"),
                formatSelector = "direct:images",
                isAudioOnly = false,
                estimatedBytes = null,
                directUrls = photoAssets.map { it.url },
                isImageDownload = true
            )
        }

        return parsed to opts
    }

    fun buildOptions(
        info: VideoInfo,
        audioFormat: String = "mp3",
        forceH264: Boolean = false
    ): List<QualityOption> {
        val formats = info.formats.orEmpty()

        val bestAudioSize = formats
            .filter { isAudioOnlyFormat(it) }
            .maxByOrNull { it.abr.takeIf { abr -> abr > 0 } ?: it.tbr }
            ?.let(::effectiveSize)

        val videoByHeight = formats
            .filter { !it.vcodec.isNullOrBlank() && it.vcodec != "none" && it.height > 0 }
            .groupBy { it.height }
            .toSortedMap(compareByDescending { it })

        val options = mutableListOf<QualityOption>()

        val topVideoSize = videoByHeight.values.firstOrNull()
            ?.let { list -> pickBestVideo(list, forceH264) }
            ?.let(::effectiveSize)
        val bestTotal = combineSize(topVideoSize, bestAudioSize)
        val bestSelector = if (forceH264) {
            "bv*[vcodec^=avc1]+ba[ext=m4a]/bv*[ext=mp4]+ba[ext=m4a]/bv*+ba/b"
        } else {
            "bv*+ba/b"
        }
        options += QualityOption(
            id = "best",
            label = AppStrings.tr("Best Quality", "最佳画质"),
            subtitle = buildSubtitle(
                if (forceH264) AppStrings.tr("Force H.264 + Audio (MP4)", "强制 H.264 + 音频 (MP4)")
                else AppStrings.tr("Auto best video + audio (MP4)", "自动最高清视频 + 音频 (MP4)"),
                bestTotal
            ),
            formatSelector = bestSelector,
            isAudioOnly = false,
            estimatedBytes = bestTotal
        )

        for ((height, candidates) in videoByHeight) {
            val picked = pickBestVideo(candidates, forceH264)
            val videoSize = picked?.let(::effectiveSize)
            val hasAudio = picked?.acodec != null && picked.acodec != "none"
            val totalSize = if (hasAudio) videoSize else combineSize(videoSize, bestAudioSize)
            val fpsText = picked?.fps?.takeIf { it > 30 }?.let { " ${it}fps" } ?: ""
            val h264Prefix = if (forceH264) "bv*[height<=$height][vcodec^=avc1]+ba[ext=m4a]/" else ""
            options += QualityOption(
                id = "h_$height",
                label = "${height}P$fpsText",
                subtitle = buildSubtitle(AppStrings.tr("MP4 merged output", "MP4 合并输出"), totalSize),
                formatSelector = "${h264Prefix}bv*[height<=$height][ext=mp4]+ba[ext=m4a]/bv*[height<=$height]+ba/b[height<=$height]",
                isAudioOnly = false,
                estimatedBytes = totalSize
            )
        }

        options += QualityOption(
            id = "audio_only",
            label = AppStrings.tr("Audio Only ${audioFormat.uppercase()}", "仅音频 ${audioFormat.uppercase()}"),
            subtitle = buildSubtitle(
                AppStrings.tr("Extract best audio as ${audioFormat.uppercase()}", "提取最佳音轨并转为 ${audioFormat.uppercase()}"),
                bestAudioSize
            ),
            formatSelector = "ba/b",
            isAudioOnly = true,
            estimatedBytes = bestAudioSize
        )

        val thumb = info.thumbnail?.takeIf { it.isNotBlank() }
        if (thumb != null) {
            options += QualityOption(
                id = "cover_image",
                label = AppStrings.tr("Cover Image Only", "仅保存高清封面图"),
                subtitle = AppStrings.tr("Save original thumbnail to gallery", "保存缩略图原图至相册"),
                formatSelector = "direct:images",
                isAudioOnly = false,
                estimatedBytes = null,
                directUrls = listOf(thumb),
                isImageDownload = true
            )
        }

        return options
    }

    private fun isAudioOnlyFormat(f: VideoFormat): Boolean {
        val noVideo = f.vcodec.isNullOrBlank() || f.vcodec == "none"
        val hasAudio = !f.acodec.isNullOrBlank() && f.acodec != "none"
        return noVideo && hasAudio
    }

    private fun pickBestVideo(candidates: List<VideoFormat>, preferH264: Boolean): VideoFormat? {
        return candidates.maxWithOrNull(
            compareBy<VideoFormat>(
                { preferH264 && (it.vcodec?.startsWith("avc") == true) },
                { it.ext == "mp4" },
                { it.fps },
                { it.tbr },
                { effectiveSize(it) ?: 0L }
            )
        )
    }

    private fun effectiveSize(f: VideoFormat): Long? {
        return when {
            f.fileSize > 0L -> f.fileSize
            f.fileSizeApproximate > 0L -> f.fileSizeApproximate
            else -> null
        }
    }

    private fun combineSize(video: Long?, audio: Long?): Long? {
        return when {
            video != null && audio != null -> video + audio
            video != null -> video
            else -> null
        }
    }

    private fun buildSubtitle(prefix: String, bytes: Long?): String {
        val sizeStr = bytes?.let(::formatBytes)
        return if (sizeStr != null) "$prefix · ${AppStrings.tr("~$sizeStr", "约 $sizeStr")}" else prefix
    }

    fun formatBytes(bytes: Long): String {
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    fun formatCount(count: Long): String {
        return when {
            count >= 1_000_000L -> String.format(Locale.US, "%.1fM", count / 1_000_000.0)
            count >= 1_000L -> String.format(Locale.US, "%.1fK", count / 1_000.0)
            else -> count.toString()
        }
    }

    fun formatDuration(seconds: Int): String {
        if (seconds <= 0) return "--:--"
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%02d:%02d", m, s)
        }
    }
}
