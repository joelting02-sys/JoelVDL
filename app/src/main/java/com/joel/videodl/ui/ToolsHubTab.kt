package com.joel.videodl.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.BookmarkAdded
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.FileCopy
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.PersonSearch
import androidx.compose.material.icons.outlined.PhotoSizeSelectLarge
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.TrendingUp
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import com.joel.videodl.AppSettings
import com.joel.videodl.AppStrings
import com.joel.videodl.CookieStore
import com.joel.videodl.DouyinCommentsExtractor
import com.joel.videodl.DouyinCommentsResult
import com.joel.videodl.DouyinExcelExporter
import com.joel.videodl.DouyinExtractor
import com.joel.videodl.DouyinProfileMeta
import com.joel.videodl.DouyinProfileWork
import com.joel.videodl.DownloadService
import com.joel.videodl.DuplicateGroup
import com.joel.videodl.FormatOptions
import com.joel.videodl.LinkExtractor
import com.joel.videodl.LocalAppLanguage
import com.joel.videodl.LocalToolsEngine
import com.joel.videodl.NamiCreatorStore
import com.joel.videodl.QualityOption
import com.joel.videodl.SubtitleTrackInfo
import com.joel.videodl.VideoSearchHit
import com.joel.videodl.XExtractor
import com.joel.videodl.XPostData
import com.joel.videodl.XProfileInsight
import com.joel.videodl.XThreadResult
import com.joel.videodl.XTrendItem
import com.joel.videodl.YoutubeEnhancer
import com.joel.videodl.tr
import com.joel.videodl.ui.theme.BadgeTone
import com.joel.videodl.ui.theme.PaneloBadge
import com.joel.videodl.ui.theme.PaneloCard
import com.joel.videodl.ui.theme.PaneloHairline
import com.joel.videodl.ui.theme.PaneloSegmentedBar
import com.joel.videodl.ui.theme.PaneloTheme
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private enum class ToolCategory(val en: String, val zh: String) {
    ALL("All", "全部"),
    X_SOCIAL("Douyin / X", "抖音 / X"),
    YT_BATCH("YouTube / Batch", "YouTube / 批量"),
    MEDIA_STUDIO("Media Studio", "音视频工坊"),
    DOC_FILE("PDF / Image / File", "PDF / 图片 / 文件");

    fun label(lang: String): String = AppStrings.tr(en, zh, lang)
}

private enum class ToolId(
    val titleEn: String,
    val titleZh: String,
    val subtitleEn: String,
    val subtitleZh: String,
    val category: ToolCategory,
    val icon: ImageVector,
    val keywords: String
) {
    DOUYIN_PROFILE("Douyin Profile Batch", "抖音主页全量下载", "List creator works & batch download", "解析主页全部作品并一键勾选下载", ToolCategory.X_SOCIAL, Icons.Outlined.VideoLibrary, "douyin profile 主页 批量 抖音 作品"),
    DOUYIN_COMMENTS("Douyin Comments", "抖音评论与表情包", "Fetch replies, export Excel (.xlsx) & tap-save stickers", "采评论补全性别头像、导出 Excel 与表情包", ToolCategory.X_SOCIAL, Icons.Outlined.Forum, "douyin comment reply sticker excel xlsx 评论 表情包 抖音 表格"),
    X_THREAD("Thread Unroller", "长推展开", "Expand full X thread & export MD/HTML", "还原整条 Thread 并导出 MD/HTML", ToolCategory.X_SOCIAL, Icons.Outlined.Forum, "x twitter thread 长推"),
    X_CARD("Post to PNG Card", "帖子转 PNG 卡片", "Render clean shareable PNG card", "生成高质感无水印分享图", ToolCategory.X_SOCIAL, Icons.Outlined.Image, "x twitter card png 截图"),
    X_PROFILE("X Profile & Media", "X 主页透视与拉取", "Analyze profile & batch grab media", "分析互动率并批量下主页媒体", ToolCategory.X_SOCIAL, Icons.Outlined.PersonSearch, "x twitter profile media 主页"),
    X_SEARCH("X Search & Trends", "X 高级搜索与趋势", "Search posts or browse live trends", "实时搜索帖子或浏览热门趋势", ToolCategory.X_SOCIAL, Icons.Outlined.TrendingUp, "x twitter search trends 搜索 趋势"),

    VIDEO_SEARCH("Video Search", "全网视频直搜", "Search YouTube / Bilibili directly", "免切 App 搜 YouTube / B站", ToolCategory.YT_BATCH, Icons.Outlined.Search, "youtube bilibili search 搜索"),
    THUMBNAIL("HD Thumbnail", "高清封面提取", "Grab highest-res original cover", "提取最高分辨率原始封面", ToolCategory.YT_BATCH, Icons.Outlined.Image, "thumbnail cover 封面 缩略图"),
    SUBTITLES("Subtitles & Dual SRT", "字幕下载与双语合并", "Fetch SRT & merge bilingual subs", "抓取 SRT 并合成双语字幕", ToolCategory.YT_BATCH, Icons.Outlined.Subtitles, "subtitle srt bilingual 字幕 双语"),
    YT_INSPECT("Video Inspect (RYD)", "视频透视 (RYD/SB)", "Dislikes, SponsorBlock & metadata", "赞踩比、SponsorBlock 与元数据", ToolCategory.YT_BATCH, Icons.Outlined.Info, "ryd sponsorblock metadata 透视"),
    BATCH_NAMI("Batch & Nami Tracker", "批量队列与创作者追踪", "Multi-URL queue + creator tracking", "多链接批量入队 + Nami 增量拉取", ToolCategory.YT_BATCH, Icons.Outlined.PlaylistAdd, "batch nami creator 批量 追踪"),

    CLIP_CUTTER("Clip Trimmer", "视频 / 音频剪切", "FFmpeg lossless time-range cut", "FFmpeg 指定起止时间无损截取", ToolCategory.MEDIA_STUDIO, Icons.Outlined.ContentCut, "ffmpeg clip cut 剪切 裁剪"),
    CONVERT("Convert & Compress", "格式转换与压缩", "MP4/MKV/MP3/FLAC & resolution scale", "转 MP4/MKV/MP3/FLAC 及缩放压缩", ToolCategory.MEDIA_STUDIO, Icons.Outlined.SwapHoriz, "ffmpeg convert compress 转换 压缩"),
    HLS_MANIFEST("HLS / DASH Stream", "HLS / DASH 清单", "M3U8/MPD with custom headers", "M3U8/MPD 附 Referer 与 Cookie", ToolCategory.MEDIA_STUDIO, Icons.Outlined.Link, "m3u8 mpd hls dash 清单"),
    ARIA2_DIRECT("aria2c Direct / Magnet", "aria2c 极速直链 / 磁力", "Multi-connection direct & magnet", "多连接分段大文件与磁力链", ToolCategory.MEDIA_STUDIO, Icons.Outlined.Speed, "aria2 magnet torrent 磁力 直链"),

    IMAGE_BATCH("Batch Image Resize", "图片批量缩放 / 转码", "Batch resize & convert JPG/PNG/WebP", "批量调整尺寸与 JPG/PNG/WebP", ToolCategory.DOC_FILE, Icons.Outlined.PhotoSizeSelectLarge, "image resize webp jpg 图片 缩放"),
    PDF_TOOLBOX("PDF Toolbox", "PDF 工具箱", "Merge, split, PNG & safe sanitize", "合并、拆分、转图与安全栅格重建", ToolCategory.DOC_FILE, Icons.Outlined.PictureAsPdf, "pdf merge split sanitize 合并 拆分"),
    HASH_DUPES("Hash & Duplicates", "文件校验与重复扫描", "Compute SHA-256 & find dupes", "计算 SHA-256 并扫描重复下载", ToolCategory.DOC_FILE, Icons.Outlined.Security, "sha256 md5 duplicate 校验 重复");

    fun title(lang: String): String = AppStrings.tr(titleEn, titleZh, lang)
    fun subtitle(lang: String): String = AppStrings.tr(subtitleEn, subtitleZh, lang)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolsHubTab(
    initialToolKey: String? = null,
    initialMediaUri: Uri? = null,
    initialUrl: String? = null,
    onConsumeInitialTool: () -> Unit = {},
    onOpenDouyinLogin: (String?) -> Unit = {},
    onParseUrl: (String) -> Unit,
    onSwitchToQueue: () -> Unit
) {
    val c = PaneloTheme.colors
    val lang = LocalAppLanguage.current
    val pinnedKeys by AppSettings.pinnedTools.collectAsState()
    var pinnedExpanded by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(ToolCategory.ALL) }
    var activeTool by remember { mutableStateOf<ToolId?>(null) }
    var prefillMediaUri by remember { mutableStateOf<Uri?>(null) }
    var prefillUrl by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(initialToolKey, initialMediaUri, initialUrl) {
        if (!initialToolKey.isNullOrBlank()) {
            prefillMediaUri = initialMediaUri
            prefillUrl = initialUrl
            ToolId.entries.firstOrNull { it.name == initialToolKey }?.let { activeTool = it }
            onConsumeInitialTool()
        }
    }

    val filteredTools = remember(query, selectedCategory, lang) {
        val q = query.trim().lowercase()
        ToolId.entries.filter { tool ->
            val catOk = selectedCategory == ToolCategory.ALL || tool.category == selectedCategory
            val qOk = q.isEmpty() ||
                tool.titleEn.lowercase().contains(q) ||
                tool.titleZh.lowercase().contains(q) ||
                tool.subtitleEn.lowercase().contains(q) ||
                tool.subtitleZh.lowercase().contains(q) ||
                tool.keywords.contains(q)
            catOk && qOk
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(tr("Search 18 tools (Douyin, X, trim, PDF, SHA256)...", "搜索 18 项工具（如 抖音主页、评论、X、字幕、剪切、PDF）")) },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        )

        LazyRow(
            contentPadding = PaddingValues(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(ToolCategory.entries) { cat ->
                FilterChip(
                    selected = selectedCategory == cat,
                    onClick = { selectedCategory = cat },
                    label = { Text(cat.label(lang), maxLines = 1) }
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val pinnedTools = remember(pinnedKeys) {
                ToolId.entries.filter { it.name in pinnedKeys }
            }
            if (pinnedTools.isNotEmpty() && query.isBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { pinnedExpanded = !pinnedExpanded }
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        tr("Pinned (${pinnedTools.size})", "置顶工具 (${pinnedTools.size})"),
                        style = MaterialTheme.typography.labelLarge,
                        color = c.mutedForeground
                    )
                    Text(
                        if (pinnedExpanded) tr("Hide", "收起") else tr("Show", "展开"),
                        style = MaterialTheme.typography.labelSmall,
                        color = c.accent
                    )
                }
                if (pinnedExpanded) {
                    pinnedTools.chunked(2).forEach { pair ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            pair.forEach { tool ->
                                PaneloCard(
                                    onClick = { activeTool = tool },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(10.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Icon(tool.icon, contentDescription = null, tint = c.accent, modifier = Modifier.size(16.dp))
                                        Text(tool.title(lang), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        Icon(
                                            Icons.Outlined.PushPin,
                                            contentDescription = tr("Unpin", "取消置顶"),
                                            tint = c.accent,
                                            modifier = Modifier.size(15.dp).clickable { AppSettings.togglePinnedTool(tool.name) }
                                        )
                                    }
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
                PaneloHairline()
            }

            val rows = filteredTools.chunked(2)
            rows.forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    pair.forEach { tool ->
                        val isPinned = tool.name in pinnedKeys
                        PaneloCard(
                            onClick = { activeTool = tool },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(c.muted)
                                        .border(1.dp, c.border, RoundedCornerShape(8.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = tool.icon,
                                        contentDescription = null,
                                        tint = c.foreground,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                                Icon(
                                    Icons.Outlined.PushPin,
                                    contentDescription = if (isPinned) tr("Unpin", "取消置顶") else tr("Pin", "置顶"),
                                    tint = if (isPinned) c.accent else c.mutedForeground.copy(alpha = 0.55f),
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clickable { AppSettings.togglePinnedTool(tool.name) }
                                )
                            }
                            Text(
                                text = tool.title(lang),
                                style = MaterialTheme.typography.titleSmall,
                                color = c.foreground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = tool.subtitle(lang),
                                style = MaterialTheme.typography.bodySmall,
                                color = c.mutedForeground,
                                maxLines = 2,
                                minLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (pair.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    activeTool?.let { tool ->
        ModalBottomSheet(
            onDismissRequest = {
                activeTool = null
                prefillMediaUri = null
            },
            containerColor = c.card
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 28.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                when (tool) {
                    ToolId.DOUYIN_PROFILE -> DouyinProfileSheetContent(
                        initialUrl = prefillUrl,
                        onOpenDouyinLogin = { retUrl ->
                            activeTool = null
                            onOpenDouyinLogin(retUrl)
                        },
                        onSwitchToQueue = {
                            activeTool = null
                            onSwitchToQueue()
                        },
                        onOpenInHome = { url ->
                            activeTool = null
                            onParseUrl(url)
                        }
                    )
                    ToolId.DOUYIN_COMMENTS -> DouyinCommentsSheetContent(
                        initialUrl = prefillUrl,
                        onOpenDouyinLogin = { retUrl ->
                            activeTool = null
                            onOpenDouyinLogin(retUrl)
                        }
                    )
                    ToolId.X_THREAD -> XThreadSheetContent()
                    ToolId.X_CARD -> XCardSheetContent()
                    ToolId.X_PROFILE -> XProfileSheetContent(onSwitchToQueue = {
                        activeTool = null
                        onSwitchToQueue()
                    })
                    ToolId.X_SEARCH -> XSearchSheetContent(onParseUrl = { url ->
                        activeTool = null
                        onParseUrl(url)
                    })
                    ToolId.VIDEO_SEARCH -> VideoSearchSheetContent(onParseUrl = { url ->
                        activeTool = null
                        onParseUrl(url)
                    })
                    ToolId.THUMBNAIL -> ThumbnailSheetContent()
                    ToolId.SUBTITLES -> SubtitlesSheetContent()
                    ToolId.YT_INSPECT -> VideoInspectSheetContent()
                    ToolId.BATCH_NAMI -> BatchAndNamiSheetContent(onSwitchToQueue = {
                        activeTool = null
                        onSwitchToQueue()
                    })
                    ToolId.CLIP_CUTTER -> ClipCutterSheetContent(initialUri = prefillMediaUri)
                    ToolId.CONVERT -> ConvertMediaSheetContent(initialUri = prefillMediaUri)
                    ToolId.HLS_MANIFEST -> ManifestDownloadSheetContent(onSwitchToQueue = {
                        activeTool = null
                        onSwitchToQueue()
                    })
                    ToolId.ARIA2_DIRECT -> Aria2DownloadSheetContent(onSwitchToQueue = {
                        activeTool = null
                        onSwitchToQueue()
                    })
                    ToolId.IMAGE_BATCH -> ImageBatchSheetContent()
                    ToolId.PDF_TOOLBOX -> PdfToolboxSheetContent()
                    ToolId.HASH_DUPES -> HashAndDupesSheetContent()
                }
            }
        }
    }
}

@Composable
private fun SheetHeader(title: String, desc: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(bottom = 10.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = PaneloTheme.colors.foreground)
        Text(desc, style = MaterialTheme.typography.bodySmall, color = PaneloTheme.colors.mutedForeground)
        PaneloHairline(modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun XThreadSheetContent() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<XThreadResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetHeader(
            tr("X Thread Unroller", "X 长推展开 (Thread Unroller)"),
            tr("Enter any X post URL to unroll the full author thread and export MD / HTML", "输入任意推文链接，通过 FxTwitter 提取完整作者连推并导出")
        )
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text(tr("X Post URL", "X 帖子链接")) },
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            enabled = !busy && url.isNotBlank(),
            shape = RoundedCornerShape(8.dp),
            onClick = {
                scope.launch {
                    busy = true
                    error = null
                    runCatching { withContext(Dispatchers.IO) { XExtractor.fetchThread(url) } }
                        .onSuccess { result = it }
                        .onFailure { error = it.message }
                    busy = false
                }
            },
            modifier = Modifier.fillMaxWidth().height(42.dp)
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = PaneloTheme.colors.onPrimary)
            else Text(tr("Unroll Thread", "展开长推"))
        }
        error?.let { Text(it, color = PaneloTheme.colors.destructiveFg, style = MaterialTheme.typography.bodySmall) }
        result?.let { th ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    shape = RoundedCornerShape(8.dp),
                    onClick = {
                        val md = XExtractor.formatThreadMarkdown(th)
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("thread.md", md))
                        Toast.makeText(ctx, AppStrings.tr("Copied Markdown (${th.posts.size} posts)", "已复制 Markdown (${th.posts.size} 条)"), Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.weight(1f)
                ) { Text(tr("Copy MD", "复制 MD")) }
                OutlinedButton(
                    shape = RoundedCornerShape(8.dp),
                    onClick = {
                        scope.launch {
                            val saved = withContext(Dispatchers.IO) {
                                LocalToolsEngine.exportTextToDownloads(
                                    ctx,
                                    "thread_${th.focal.author.handle}_${th.focal.id}.html",
                                    "text/html",
                                    XExtractor.formatThreadHtml(th)
                                )
                            }
                            Toast.makeText(ctx, AppStrings.tr("Exported: ${saved.locationLabel}", "已导出：${saved.locationLabel}"), Toast.LENGTH_LONG).show()
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text(tr("Export HTML", "导出 HTML")) }
            }
            th.posts.forEachIndexed { idx, p ->
                PaneloCard(contentPadding = PaddingValues(10.dp)) {
                    Text("#${idx + 1} · @${p.author.handle} · ${p.createdAt}", style = MaterialTheme.typography.labelMedium, color = PaneloTheme.colors.mutedForeground)
                    Text(p.text.ifBlank { tr("(Media Post)", "(媒体帖)") }, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun XCardSheetContent() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetHeader(
            tr("Post to PNG Share Card", "帖子转分享卡 (PNG)"),
            tr("Render tweet text, author, and metrics as a 1080px PNG card to gallery", "抓取推文文字、作者与赞转数据，生成 1080px 高清卡片至相册")
        )
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text(tr("X Post URL", "X 帖子链接")) },
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            enabled = !busy && url.isNotBlank(),
            shape = RoundedCornerShape(8.dp),
            onClick = {
                scope.launch {
                    busy = true
                    status = null
                    runCatching {
                        withContext(Dispatchers.IO) {
                            val post = XExtractor.fetchPost(url)
                            LocalToolsEngine.renderXPostToPng(ctx, post)
                        }
                    }.onSuccess { out ->
                        status = AppStrings.tr("Saved to gallery: ${out.locationLabel}", "已保存至相册：${out.locationLabel}")
                    }.onFailure { err ->
                        status = AppStrings.tr("Failed: ${err.message}", "失败：${err.message}")
                    }
                    busy = false
                }
            },
            modifier = Modifier.fillMaxWidth().height(42.dp)
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = PaneloTheme.colors.onPrimary)
            else Text(tr("Render PNG Card", "生成 PNG 分享卡"))
        }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = PaneloTheme.colors.foreground) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun XProfileSheetContent(onSwitchToQueue: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var handle by remember { mutableStateOf("") }
    var mediaFilter by remember { mutableStateOf("all") } // all | video | photo
    var pullLimit by remember { mutableIntStateOf(20) }
    var busy by remember { mutableStateOf(false) }
    var insight by remember { mutableStateOf<XProfileInsight?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetHeader(
            tr("X Profile Insights & Batch Media", "X 主页透视与媒体批量拉取"),
            tr("Analyze engagement & top hashtags, or batch download profile videos/photos", "分析账号互动率与热门标签，或一键批量拉取主页视频和原图")
        )
        OutlinedTextField(
            value = handle,
            onValueChange = { handle = it },
            label = { Text(tr("@username or profile URL", "@用户名 或主页链接")) },
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                "all" to tr("All Media", "全部媒体"),
                "video" to tr("Videos Only", "仅视频"),
                "photo" to tr("Photos Only", "仅图片")
            ).forEach { (k, label) ->
                FilterChip(selected = mediaFilter == k, onClick = { mediaFilter = k }, label = { Text(label) })
            }
            listOf(10, 20, 50).forEach { n ->
                FilterChip(selected = pullLimit == n, onClick = { pullLimit = n }, label = { Text(tr("Max $n", "最多 $n 条")) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                enabled = !busy && handle.isNotBlank(),
                shape = RoundedCornerShape(8.dp),
                onClick = {
                    scope.launch {
                        busy = true
                        error = null
                        runCatching { withContext(Dispatchers.IO) { XExtractor.analyzeProfile(handle) } }
                            .onSuccess { insight = it }
                            .onFailure { error = it.message }
                        busy = false
                    }
                },
                modifier = Modifier.weight(1f)
            ) { Text(tr("Analyze", "主页分析")) }
            Button(
                enabled = !busy && handle.isNotBlank(),
                shape = RoundedCornerShape(8.dp),
                onClick = {
                    scope.launch {
                        busy = true
                        error = null
                        runCatching {
                            withContext(Dispatchers.IO) {
                                val res = XExtractor.fetchProfileMedia(handle)
                                val urls = mutableListOf<Pair<String, Boolean>>()
                                for (post in res.posts) {
                                    for (m in post.media) {
                                        val isPhoto = m.kind == "photo"
                                        if (mediaFilter == "video" && isPhoto) continue
                                        if (mediaFilter == "photo" && !isPhoto) continue
                                        urls += (m.url to isPhoto)
                                        if (urls.size >= pullLimit) break
                                    }
                                    if (urls.size >= pullLimit) break
                                }
                                urls
                            }
                        }.onSuccess { list ->
                            if (list.isEmpty()) {
                                error = AppStrings.tr("No matching media found on this profile", "该主页未找到符合条件的媒体")
                            } else {
                                val h = XExtractor.extractHandle(handle) ?: "x_profile"
                                val photos = list.filter { it.second }.map { it.first }
                                val videos = list.filter { !it.second }.map { it.first }
                                if (photos.isNotEmpty()) {
                                    DownloadService.startDownload(
                                        ctx, "https://x.com/$h", "@$h Photos (${photos.size})",
                                        QualityOption("x_prof_p", AppStrings.tr("Batch Photos", "批量原图"), "", "direct:images", false, null, photos, true),
                                        referer = "https://x.com/"
                                    )
                                }
                                videos.forEachIndexed { idx, vUrl ->
                                    DownloadService.startDownload(
                                        ctx, "https://x.com/$h", "@$h Video #${idx + 1}",
                                        QualityOption("x_prof_v", AppStrings.tr("Best Quality", "最高画质"), "", "direct:video", false, null, listOf(vUrl), false),
                                        referer = "https://x.com/"
                                    )
                                }
                                Toast.makeText(ctx, AppStrings.tr("Queued ${list.size} items", "已加入 ${list.size} 项下载任务"), Toast.LENGTH_SHORT).show()
                                onSwitchToQueue()
                            }
                        }.onFailure { error = it.message }
                        busy = false
                    }
                },
                modifier = Modifier.weight(1f)
            ) { Text(tr("Batch Pull", "批量拉取")) }
        }
        error?.let { Text(it, color = PaneloTheme.colors.destructiveFg, style = MaterialTheme.typography.bodySmall) }
        insight?.let { info ->
            PaneloCard {
                Text("${info.user.name} (@${info.user.handle})", style = MaterialTheme.typography.titleSmall)
                Text(
                    tr(
                        "Followers ${FormatOptions.formatCount(info.user.followers)} · Following ${FormatOptions.formatCount(info.user.following)} · Avg ER ${String.format(Locale.US, "%.2f%%", info.avgEngagementRate)}",
                        "粉丝 ${FormatOptions.formatCount(info.user.followers)} · 关注 ${FormatOptions.formatCount(info.user.following)} · 平均互动率 ${String.format(Locale.US, "%.2f%%", info.avgEngagementRate)}"
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = PaneloTheme.colors.accent
                )
                if (info.user.bio.isNotBlank()) Text(info.user.bio, style = MaterialTheme.typography.bodySmall)
                if (info.topHashtags.isNotEmpty()) {
                    Text(
                        tr("Top Tags: ", "高频标签：") + info.topHashtags.joinToString("  ") { "#${it.first}(${it.second})" },
                        style = MaterialTheme.typography.labelMedium,
                        color = PaneloTheme.colors.mutedForeground
                    )
                }
            }
        }
    }
}

@Composable
private fun XSearchSheetContent(onParseUrl: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var feed by remember { mutableStateOf("latest") }
    var busy by remember { mutableStateOf(false) }
    var posts by remember { mutableStateOf<List<XPostData>>(emptyList()) }
    var trends by remember { mutableStateOf<List<XTrendItem>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetHeader(
            tr("X Search & Live Trends", "X 搜索与实时趋势"),
            tr("Supports X operators (e.g. from:user filter:videos) or browse trending topics", "支持 X 检索语法（如 from:user filter:videos），或一键查看热门趋势")
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(tr("Keywords / query", "关键词 / 搜索语法")) },
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        )
        PaneloSegmentedBar(
            options = listOf("latest" to tr("Latest", "最新"), "top" to tr("Top", "热门")),
            selected = feed,
            onSelect = { feed = it }
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                enabled = !busy && query.isNotBlank(),
                shape = RoundedCornerShape(8.dp),
                onClick = {
                    scope.launch {
                        busy = true
                        error = null
                        trends = emptyList()
                        runCatching { withContext(Dispatchers.IO) { XExtractor.searchPosts(query, feed) } }
                            .onSuccess { posts = it.posts }
                            .onFailure { error = it.message }
                        busy = false
                    }
                },
                modifier = Modifier.weight(1f)
            ) { Text(tr("Search Posts", "搜索帖子")) }
            OutlinedButton(
                enabled = !busy,
                shape = RoundedCornerShape(8.dp),
                onClick = {
                    scope.launch {
                        busy = true
                        error = null
                        posts = emptyList()
                        runCatching { withContext(Dispatchers.IO) { XExtractor.fetchTrends() } }
                            .onSuccess { trends = it }
                            .onFailure { error = it.message }
                        busy = false
                    }
                },
                modifier = Modifier.weight(1f)
            ) { Text(tr("Trends", "查看趋势")) }
        }
        error?.let { Text(it, color = PaneloTheme.colors.destructiveFg, style = MaterialTheme.typography.bodySmall) }
        trends.forEach { t ->
            PaneloCard(
                onClick = { query = t.name },
                contentPadding = PaddingValues(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PaneloBadge("#${t.rank ?: "-"}", BadgeTone.ACCENT)
                    Text(t.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    if (t.context.isNotBlank()) Text(t.context, style = MaterialTheme.typography.labelSmall, color = PaneloTheme.colors.mutedForeground)
                }
            }
        }
        posts.forEach { p ->
            PaneloCard(onClick = { onParseUrl(p.url) }, contentPadding = PaddingValues(10.dp)) {
                Text("@${p.author.handle} · ${p.createdAt}", style = MaterialTheme.typography.labelMedium, color = PaneloTheme.colors.mutedForeground)
                Text(p.text.ifBlank { tr("(Media Post)", "(媒体帖)") }, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (p.media.isNotEmpty()) {
                    PaneloBadge(tr("${p.media.size} media · Tap to parse", "含 ${p.media.size} 个媒体 · 点击解析"), BadgeTone.ACCENT)
                }
            }
        }
    }
}

@Composable
private fun VideoSearchSheetContent(onParseUrl: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var platform by remember { mutableStateOf("youtube") }
    var busy by remember { mutableStateOf(false) }
    var hits by remember { mutableStateOf<List<VideoSearchHit>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetHeader(
            tr("Video Search", "全网视频直搜"),
            tr("Search YouTube & Bilibili directly; tap any result to parse", "调用内置引擎直接检索 YouTube 与 B站视频，点击结果即刻解析")
        )
        PaneloSegmentedBar(
            options = listOf("youtube" to "YouTube", "bilibili" to tr("Bilibili", "B站")),
            selected = platform,
            onSelect = { platform = it }
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(tr("Search keywords", "输入搜索关键词")) },
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            enabled = !busy && query.isNotBlank(),
            shape = RoundedCornerShape(8.dp),
            onClick = {
                scope.launch {
                    busy = true
                    error = null
                    runCatching { withContext(Dispatchers.IO) { LocalToolsEngine.searchVideos(platform, query) } }
                        .onSuccess { hits = it }
                        .onFailure { error = it.message }
                    busy = false
                }
            },
            modifier = Modifier.fillMaxWidth().height(42.dp)
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = PaneloTheme.colors.onPrimary)
            else Text(tr("Search", "搜索"))
        }
        error?.let { Text(it, color = PaneloTheme.colors.destructiveFg, style = MaterialTheme.typography.bodySmall) }
        hits.forEach { hit ->
            PaneloCard(onClick = { onParseUrl(hit.url) }, contentPadding = PaddingValues(10.dp)) {
                Text(hit.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "${hit.uploader} · ${FormatOptions.formatDuration(hit.durationSec)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = PaneloTheme.colors.mutedForeground
                )
            }
        }
    }
}

@Composable
private fun ThumbnailSheetContent() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetHeader(
            tr("HD Thumbnail Grabber", "高清封面提取"),
            tr("Extract full-resolution cover image to Pictures/JoelVDL", "提取视频原画封面并保存至相册 Pictures/JoelVDL")
        )
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text(tr("Video URL", "视频链接")) },
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            enabled = !busy && url.isNotBlank(),
            shape = RoundedCornerShape(8.dp),
            onClick = {
                scope.launch {
                    busy = true
                    status = null
                    runCatching {
                        withContext(Dispatchers.IO) {
                            val req = YoutubeDLRequest(url.trim()).apply { addOption("--no-playlist") }
                            val info = YoutubeDL.getInstance().getInfo(req)
                            val thumb = info.thumbnail?.takeIf { it.isNotBlank() }
                                ?: throw IllegalStateException(AppStrings.tr("Thumbnail not found", "未找到封面地址"))
                            DownloadService.startDownload(
                                ctx, url.trim(), "${info.title ?: "cover"}_cover",
                                QualityOption("cover", AppStrings.tr("HD Cover", "高清封面"), "", "direct:images", false, null, listOf(thumb), true)
                            )
                            thumb
                        }
                    }.onSuccess {
                        status = AppStrings.tr("Cover download queued to gallery", "已加入封面下载任务，将自动保存至相册")
                    }.onFailure {
                        status = AppStrings.tr("Failed: ${it.message}", "提取失败：${it.message}")
                    }
                    busy = false
                }
            },
            modifier = Modifier.fillMaxWidth().height(42.dp)
        ) { Text(tr("Extract & Save Cover", "提取并保存封面")) }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun SubtitlesSheetContent() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableIntStateOf(0) } // 0: fetch, 1: merge dual srt
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("subtitle") }
    var tracks by remember { mutableStateOf<List<SubtitleTrackInfo>>(emptyList()) }
    var uriA by remember { mutableStateOf<Uri?>(null) }
    var uriB by remember { mutableStateOf<Uri?>(null) }
    var status by remember { mutableStateOf<String?>(null) }

    val pickA = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uriA = it }
    val pickB = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uriB = it }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetHeader(
            tr("Subtitles & Dual SRT Merger", "字幕下载与双语合并"),
            tr("Fetch video subtitles as SRT or merge two subtitle files by timestamp", "抓取视频内嵌/自动字幕为 SRT，或将两个字幕文件按时间轴合并")
        )
        PaneloSegmentedBar(
            options = listOf(0 to tr("Fetch Subtitles", "抓取视频字幕"), 1 to tr("Merge Dual SRT", "双语 SRT 合并")),
            selected = mode,
            onSelect = { mode = it }
        )
        if (mode == 0) {
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text(tr("Video URL", "视频链接")) },
                singleLine = true,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                enabled = !busy && url.isNotBlank(),
                shape = RoundedCornerShape(8.dp),
                onClick = {
                    scope.launch {
                        busy = true
                        status = null
                        runCatching { withContext(Dispatchers.IO) { LocalToolsEngine.fetchSubtitleTracks(ctx, url.trim()) } }
                            .onSuccess { (t, list) ->
                                title = t
                                tracks = list
                                if (list.isEmpty()) status = AppStrings.tr("No subtitle tracks available", "该视频未提供可用字幕轨道")
                            }
                            .onFailure { status = AppStrings.tr("Failed: ${it.message}", "失败：${it.message}") }
                        busy = false
                    }
                },
                modifier = Modifier.fillMaxWidth().height(42.dp)
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = PaneloTheme.colors.onPrimary)
                else Text(tr("Load Subtitle Tracks", "读取字幕列表"))
            }
            tracks.forEach { trk ->
                PaneloCard(
                    onClick = {
                        scope.launch {
                            runCatching {
                                withContext(Dispatchers.IO) { LocalToolsEngine.downloadSubtitleAndSave(ctx, title, trk) }
                            }.onSuccess {
                                status = AppStrings.tr("Saved subtitle: ${it.locationLabel}", "已保存字幕：${it.locationLabel}")
                            }.onFailure {
                                status = AppStrings.tr("Subtitle download failed: ${it.message}", "下载字幕失败：${it.message}")
                            }
                        }
                    },
                    contentPadding = PaddingValues(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("${trk.lang} (${trk.ext.uppercase()})", style = MaterialTheme.typography.titleSmall)
                        PaneloBadge(
                            if (trk.isAuto) tr("Auto", "自动生成") else tr("Manual", "人工字幕"),
                            if (trk.isAuto) BadgeTone.NEUTRAL else BadgeTone.ACCENT
                        )
                    }
                }
            }
        } else {
            OutlinedButton(
                shape = RoundedCornerShape(8.dp),
                onClick = { pickA.launch(arrayOf("*/*")) },
                modifier = Modifier.fillMaxWidth()
            ) { Text(uriA?.let { tr("Primary: ", "主字幕：") + LocalToolsEngine.queryDisplayName(ctx, it) } ?: tr("Pick Primary Subtitle (.srt / .vtt)", "选择主字幕 (.srt / .vtt)")) }
            OutlinedButton(
                shape = RoundedCornerShape(8.dp),
                onClick = { pickB.launch(arrayOf("*/*")) },
                modifier = Modifier.fillMaxWidth()
            ) { Text(uriB?.let { tr("Secondary: ", "副字幕：") + LocalToolsEngine.queryDisplayName(ctx, it) } ?: tr("Pick Secondary Subtitle (.srt / .vtt)", "选择副字幕 (.srt / .vtt)")) }
            Button(
                enabled = !busy && uriA != null && uriB != null,
                shape = RoundedCornerShape(8.dp),
                onClick = {
                    scope.launch {
                        busy = true
                        runCatching { withContext(Dispatchers.IO) { LocalToolsEngine.mergeDualSrt(ctx, uriA!!, uriB!!) } }
                            .onSuccess { status = AppStrings.tr("Merged dual SRT: ${it.locationLabel}", "已合成双语字幕：${it.locationLabel}") }
                            .onFailure { status = AppStrings.tr("Merge failed: ${it.message}", "合并失败：${it.message}") }
                        busy = false
                    }
                },
                modifier = Modifier.fillMaxWidth().height(42.dp)
            ) { Text(tr("Merge & Export Dual SRT", "合并导出双语 SRT")) }
        }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun VideoInspectSheetContent() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetHeader(
            tr("Video Inspector (RYD / SponsorBlock)", "视频透视 (元数据 / RYD / SponsorBlock)"),
            tr("Inspect like/dislike ratio, SponsorBlock segments, and stream metadata", "查看真实赞踩数据、广告跳段片段与格式详情")
        )
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text(tr("YouTube or any video URL", "YouTube 或其他视频链接")) },
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            enabled = !busy && url.isNotBlank(),
            shape = RoundedCornerShape(8.dp),
            onClick = {
                scope.launch {
                    busy = true
                    report = null
                    runCatching {
                        withContext(Dispatchers.IO) {
                            val clean = LinkExtractor.extractFirstUrl(url) ?: url.trim()
                            val ytId = YoutubeEnhancer.extractVideoId(clean)
                            val sb = StringBuilder()
                            if (ytId != null) {
                                val ryd = YoutubeEnhancer.fetchDislikeStats(ytId)
                                val segs = YoutubeEnhancer.fetchSponsorSegments(ytId)
                                if (ryd != null) {
                                    sb.append(AppStrings.tr("YouTube RYD:\n", "YouTube RYD 数据：\n"))
                                    sb.append(AppStrings.tr("· Likes: ${FormatOptions.formatCount(ryd.likes)}  Dislikes: ${FormatOptions.formatCount(ryd.dislikes)}\n", "· 点赞：${FormatOptions.formatCount(ryd.likes)}  点踩：${FormatOptions.formatCount(ryd.dislikes)}\n"))
                                    sb.append(AppStrings.tr("· Rating: ${String.format(Locale.US, "%.2f / 5.0", ryd.rating)}\n\n", "· 评分：${String.format(Locale.US, "%.2f / 5.0", ryd.rating)}\n\n"))
                                }
                                if (segs.isNotEmpty()) {
                                    sb.append(AppStrings.tr("SponsorBlock Segments (${segs.size}):\n", "SponsorBlock 片段 (${segs.size} 个)：\n"))
                                    segs.take(10).forEach {
                                        sb.append("· [${it.category}] ${FormatOptions.formatDuration(it.startSec.toInt())} -> ${FormatOptions.formatDuration(it.endSec.toInt())}\n")
                                    }
                                    sb.append("\n")
                                }
                            }
                            val req = YoutubeDLRequest(clean).apply { addOption("--no-playlist") }
                            val info = YoutubeDL.getInstance().getInfo(req)
                            sb.append(AppStrings.tr("Title: ${info.title}\n", "标题：${info.title}\n"))
                            sb.append(AppStrings.tr("Author: ${info.uploader ?: "-"}\n", "作者：${info.uploader ?: "-"}\n"))
                            sb.append(AppStrings.tr("Duration: ${FormatOptions.formatDuration(info.duration)}\n", "时长：${FormatOptions.formatDuration(info.duration)}\n"))
                            sb.append(AppStrings.tr("Formats: ${info.formats?.size ?: 0}", "可用轨道数：${info.formats?.size ?: 0}"))
                            sb.toString()
                        }
                    }.onSuccess { report = it }
                        .onFailure { report = AppStrings.tr("Inspect failed: ${it.message}", "透视失败：${it.message}") }
                    busy = false
                }
            },
            modifier = Modifier.fillMaxWidth().height(42.dp)
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = PaneloTheme.colors.onPrimary)
            else Text(tr("Inspect Video", "开始透视"))
        }
        report?.let {
            PaneloCard {
                Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            }
        }
    }
}

@Composable
private fun BatchAndNamiSheetContent(onSwitchToQueue: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val creators by NamiCreatorStore.creators.collectAsState()
    var mode by remember { mutableIntStateOf(0) }
    var batchText by remember { mutableStateOf("") }
    var creatorInput by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }

    val txtPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val content = ctx.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            batchText = if (batchText.isBlank()) content else "$batchText\n$content"
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetHeader(
            tr("Batch Queue & Nami Tracker", "批量队列与创作者追踪 (Nami)"),
            tr("Paste multiple links or import .txt; track X creators with deduplicated incremental pulls", "粘贴多条链接或导入 .txt 批量下载；追踪 X 创作者并自动去重增量拉取")
        )
        PaneloSegmentedBar(
            options = listOf(0 to tr("Batch URLs", "多链接批量入队"), 1 to tr("Creators (${creators.size})", "创作者追踪 (${creators.size})")),
            selected = mode,
            onSelect = { mode = it }
        )
        if (mode == 0) {
            OutlinedTextField(
                value = batchText,
                onValueChange = { batchText = it },
                label = { Text(tr("One link per line (mixed copy auto-extracted)", "每行一个链接（支持混杂文案自动提取）")) },
                minLines = 4,
                maxLines = 8,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    shape = RoundedCornerShape(8.dp),
                    onClick = { txtPicker.launch(arrayOf("text/*")) },
                    modifier = Modifier.weight(1f)
                ) { Text(tr("Import .txt", "导入 .txt")) }
                Button(
                    enabled = batchText.isNotBlank(),
                    shape = RoundedCornerShape(8.dp),
                    onClick = {
                        val urls = LinkExtractor.extractAllUrls(batchText)
                        if (urls.isEmpty()) {
                            status = AppStrings.tr("No valid links found", "未检测到有效链接")
                        } else {
                            val opt = com.joel.videodl.AppSettings.quickQualityOption()
                            urls.forEachIndexed { idx, u ->
                                DownloadService.startDownload(ctx, u, AppStrings.tr("Batch #${idx + 1}", "批量 #${idx + 1}"), opt)
                            }
                            Toast.makeText(ctx, AppStrings.tr("Queued ${urls.size} tasks", "已批量加入 ${urls.size} 个任务"), Toast.LENGTH_SHORT).show()
                            onSwitchToQueue()
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text(tr("Enqueue All", "全部加入队列")) }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = creatorInput,
                    onValueChange = { creatorInput = it },
                    label = { Text(tr("X @handle or profile URL", "X @用户名 或主页链接")) },
                    singleLine = true,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    enabled = creatorInput.isNotBlank(),
                    shape = RoundedCornerShape(8.dp),
                    onClick = {
                        runCatching { NamiCreatorStore.addCreator(creatorInput, "x") }
                            .onSuccess { creatorInput = "" }
                            .onFailure { status = it.message }
                    }
                ) { Text(tr("Add", "添加")) }
            }
            creators.forEach { c ->
                PaneloCard(contentPadding = PaddingValues(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(c.displayName, style = MaterialTheme.typography.titleSmall)
                            Text(
                                tr("Tracked ${c.seenIds.size} · ${c.platform.uppercase()}", "已记录 ${c.seenIds.size} 条 · ${c.platform.uppercase()}"),
                                style = MaterialTheme.typography.labelSmall,
                                color = PaneloTheme.colors.mutedForeground
                            )
                        }
                        TextButton(onClick = { NamiCreatorStore.removeCreator(c.id) }) { Text(tr("Remove", "移除")) }
                        Button(
                            shape = RoundedCornerShape(8.dp),
                            onClick = {
                                scope.launch {
                                    status = AppStrings.tr("Checking ${c.displayName}...", "正在增量检查 ${c.displayName}...")
                                    runCatching {
                                        withContext(Dispatchers.IO) {
                                            val res = XExtractor.fetchProfileMedia(c.handleOrUrl)
                                            val fresh = res.posts.filter { it.id !in c.seenIds }.take(15)
                                            fresh
                                        }
                                    }.onSuccess { freshPosts ->
                                        if (freshPosts.isEmpty()) {
                                            status = AppStrings.tr("No new media from ${c.displayName}", "${c.displayName} 暂无新媒体")
                                        } else {
                                            val seenIds = mutableListOf<String>()
                                            var count = 0
                                            freshPosts.forEach { p ->
                                                seenIds += p.id
                                                p.media.forEach { m ->
                                                    val isImg = m.kind == "photo"
                                                    DownloadService.startDownload(
                                                        ctx, p.url, "${c.displayName} ${p.id}",
                                                        QualityOption(
                                                            "nami_${p.id}",
                                                            if (isImg) AppStrings.tr("Photo", "原图") else AppStrings.tr("Video", "视频"),
                                                            "",
                                                            if (isImg) "direct:images" else "direct:video",
                                                            false, null, listOf(m.url), isImg
                                                        ),
                                                        referer = "https://x.com/"
                                                    )
                                                    count++
                                                }
                                            }
                                            NamiCreatorStore.markPulled(c.id, seenIds)
                                            Toast.makeText(ctx, AppStrings.tr("Pulled $count new media items", "已增量拉取 $count 个新媒体"), Toast.LENGTH_SHORT).show()
                                            onSwitchToQueue()
                                        }
                                    }.onFailure { status = AppStrings.tr("Pull failed: ${it.message}", "拉取失败：${it.message}") }
                                }
                            }
                        ) { Text(tr("Pull New", "增量拉取")) }
                    }
                }
            }
        }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun ClipCutterSheetContent(initialUri: Uri? = null) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var uri by remember(initialUri) { mutableStateOf<Uri?>(initialUri) }
    var startTime by remember { mutableStateOf("00:00:00") }
    var endTime by remember { mutableStateOf("00:00:30") }
    var reencode by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri = it }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetHeader(
            tr("Local Video / Audio Trimmer", "视频 / 音频本地剪切"),
            tr("Trim locally with FFmpeg; stream copy mode completes in milliseconds", "调用内置 FFmpeg 按时间段精准截取，默认流拷贝毫秒级完成")
        )
        OutlinedButton(
            shape = RoundedCornerShape(8.dp),
            onClick = { picker.launch(arrayOf("video/*", "audio/*")) },
            modifier = Modifier.fillMaxWidth()
        ) { Text(uri?.let { LocalToolsEngine.queryDisplayName(ctx, it) } ?: tr("Select local video or audio", "选择手机里的视频或音频")) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = startTime,
                onValueChange = { startTime = it },
                label = { Text(tr("Start Time", "开始时间")) },
                singleLine = true,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = endTime,
                onValueChange = { endTime = it },
                label = { Text(tr("End Time", "结束时间")) },
                singleLine = true,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.weight(1f)
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text(tr("Re-encode for frame accuracy (off = instant lossless copy)", "重编码精准帧对齐（关闭则为无损极速剪辑）"), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            Switch(checked = reencode, onCheckedChange = { reencode = it })
        }
        Button(
            enabled = !busy && uri != null,
            shape = RoundedCornerShape(8.dp),
            onClick = {
                scope.launch {
                    busy = true
                    status = null
                    runCatching {
                        withContext(Dispatchers.IO) { LocalToolsEngine.clipMediaUri(ctx, uri!!, startTime, endTime, reencode) }
                    }.onSuccess { status = AppStrings.tr("Saved: ${it.locationLabel}", "已保存：${it.locationLabel}") }
                        .onFailure { status = it.message }
                    busy = false
                }
            },
            modifier = Modifier.fillMaxWidth().height(42.dp)
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = PaneloTheme.colors.onPrimary)
            else Text(tr("Trim Clip", "开始剪切"))
        }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConvertMediaSheetContent(initialUri: Uri? = null) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var uri by remember(initialUri) { mutableStateOf<Uri?>(initialUri) }
    var targetFmt by remember { mutableStateOf("mp3") }
    var scaleHeight by remember { mutableStateOf<Int?>(null) }
    var crf by remember { mutableStateOf<Int?>(null) }
    var mute by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri = it }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetHeader(
            tr("Convert & Compress Media", "格式转换与视频压缩"),
            tr("Offline FFmpeg remux, audio extraction, scaling, compression, or muting", "离线调用内置 FFmpeg 转封装、提取音频、缩放分辨率或消除音轨")
        )
        OutlinedButton(
            shape = RoundedCornerShape(8.dp),
            onClick = { picker.launch(arrayOf("video/*", "audio/*")) },
            modifier = Modifier.fillMaxWidth()
        ) { Text(uri?.let { LocalToolsEngine.queryDisplayName(ctx, it) } ?: tr("Select video or audio file", "选择音视频文件")) }
        Text(tr("Target Format", "目标格式"), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("mp3", "m4a", "opus", "flac", "wav", "mp4", "mkv").forEach { fmt ->
                FilterChip(selected = targetFmt == fmt, onClick = { targetFmt = fmt }, label = { Text(fmt.uppercase()) })
            }
        }
        if (targetFmt == "mp4" || targetFmt == "mkv") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(null to tr("Original Res", "原分辨率"), 1080 to "1080P", 720 to "720P", 480 to "480P").forEach { (h, label) ->
                    FilterChip(selected = scaleHeight == h, onClick = { scaleHeight = h }, label = { Text(label) })
                }
                listOf(null to tr("Original Bitrate", "原码率"), 23 to tr("Balanced", "平衡压缩"), 28 to tr("Compact", "高压缩")).forEach { (cVal, label) ->
                    FilterChip(selected = crf == cVal, onClick = { crf = cVal }, label = { Text(label) })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text(tr("Remove Audio Track (Mute)", "去除音轨 (静音视频)"), style = MaterialTheme.typography.bodySmall)
                Switch(checked = mute, onCheckedChange = { mute = it })
            }
        }
        Button(
            enabled = !busy && uri != null,
            shape = RoundedCornerShape(8.dp),
            onClick = {
                scope.launch {
                    busy = true
                    status = null
                    runCatching {
                        withContext(Dispatchers.IO) { LocalToolsEngine.convertMediaUri(ctx, uri!!, targetFmt, scaleHeight, crf, mute) }
                    }.onSuccess { status = AppStrings.tr("Saved: ${it.locationLabel}", "已保存：${it.locationLabel}") }
                        .onFailure { status = it.message }
                    busy = false
                }
            },
            modifier = Modifier.fillMaxWidth().height(42.dp)
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = PaneloTheme.colors.onPrimary)
            else Text(tr("Start Conversion", "开始转换"))
        }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun ManifestDownloadSheetContent(onSwitchToQueue: () -> Unit) {
    val ctx = LocalContext.current
    var url by remember { mutableStateOf("") }
    var referer by remember { mutableStateOf("") }
    var ua by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetHeader(
            tr("HLS / DASH Stream Downloader", "HLS / DASH 清单下载"),
            tr("Pull .m3u8 or .mpd manifest streams and remux to MP4", "直接拉取 .m3u8 或 .mpd 流媒体清单并封装为 MP4")
        )
        OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text(tr(".m3u8 / .mpd URL", ".m3u8 / .mpd 地址")) }, singleLine = true, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text(tr("File name (optional)", "文件名（可选）")) }, singleLine = true, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = referer, onValueChange = { referer = it }, label = { Text(tr("Referer header (optional)", "Referer 请求头（可选）")) }, singleLine = true, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = ua, onValueChange = { ua = it }, label = { Text(tr("User-Agent (optional)", "User-Agent（可选）")) }, singleLine = true, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth())
        Button(
            enabled = url.isNotBlank(),
            shape = RoundedCornerShape(8.dp),
            onClick = {
                DownloadService.startDownload(
                    ctx, url.trim(), title.trim().ifBlank { "HLS_Stream" },
                    QualityOption("hls", AppStrings.tr("HLS/DASH Best", "HLS/DASH 原画"), "", "bv*+ba/b", false, null),
                    referer = referer.trim().takeIf { it.isNotBlank() },
                    userAgent = ua.trim().takeIf { it.isNotBlank() }
                )
                Toast.makeText(ctx, AppStrings.tr("Added to queue", "已加入下载队列"), Toast.LENGTH_SHORT).show()
                onSwitchToQueue()
            },
            modifier = Modifier.fillMaxWidth().height(42.dp)
        ) { Text(tr("Download & Remux MP4", "下载并封装为 MP4")) }
    }
}

@Composable
private fun Aria2DownloadSheetContent(onSwitchToQueue: () -> Unit) {
    val ctx = LocalContext.current
    var url by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetHeader(
            tr("aria2c Direct / Magnet", "aria2c 极速直链 / 磁力"),
            tr("Multi-connection segmented download for direct URLs or magnet:? links", "对大文件直链或 magnet:? 磁力链接启用多线程下载")
        )
        OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text(tr("Direct URL or magnet:?...", "直链 URL 或 magnet:?...")) }, singleLine = true, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text(tr("Task title (optional)", "任务标题（可选）")) }, singleLine = true, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth())
        Button(
            enabled = url.isNotBlank(),
            shape = RoundedCornerShape(8.dp),
            onClick = {
                val target = url.trim()
                DownloadService.startDownload(
                    ctx, target, title.trim().ifBlank { AppStrings.tr("Direct Task", "直链加速任务") },
                    QualityOption("aria2", AppStrings.tr("aria2c Boost", "aria2c 加速"), "", "b/bv*+ba", false, null)
                )
                Toast.makeText(ctx, AppStrings.tr("Submitted to queue", "已提交下载队列"), Toast.LENGTH_SHORT).show()
                onSwitchToQueue()
            },
            modifier = Modifier.fillMaxWidth().height(42.dp)
        ) { Text(tr("Start Fast Download", "开始高速下载")) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ImageBatchSheetContent() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var uris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var fmt by remember { mutableStateOf("jpg") }
    var scalePct by remember { mutableIntStateOf(100) }
    var maxWidth by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris = it }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetHeader(
            tr("Batch Image Resize & Convert", "图片批量缩放与转换"),
            tr("Convert to JPG / PNG / WebP or cap max width, auto-saved to gallery", "批量转换 JPG / PNG / WebP 或限制最大宽度，自动存相册")
        )
        OutlinedButton(
            shape = RoundedCornerShape(8.dp),
            onClick = { picker.launch(arrayOf("image/*")) },
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (uris.isEmpty()) tr("Select Images", "选择多张图片") else tr("Selected ${uris.size} images", "已选择 ${uris.size} 张图片")) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("jpg", "png", "webp").forEach { f ->
                FilterChip(selected = fmt == f, onClick = { fmt = f }, label = { Text(f.uppercase()) })
            }
            listOf(100 to tr("Original", "原尺寸"), 75 to "75%", 50 to "50%").forEach { (p, label) ->
                FilterChip(selected = scalePct == p, onClick = { scalePct = p }, label = { Text(label) })
            }
        }
        OutlinedTextField(
            value = maxWidth,
            onValueChange = { maxWidth = it.filter { ch -> ch.isDigit() } },
            label = { Text(tr("Max width in px (blank = keep scale)", "限制最大宽度 px（留空按比例）")) },
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            enabled = !busy && uris.isNotEmpty(),
            shape = RoundedCornerShape(8.dp),
            onClick = {
                scope.launch {
                    busy = true
                    status = null
                    runCatching {
                        withContext(Dispatchers.IO) {
                            LocalToolsEngine.batchConvertImages(ctx, uris, maxWidth.toIntOrNull(), scalePct, fmt, 90)
                        }
                    }.onSuccess { out ->
                        status = AppStrings.tr("Processed ${out.size} images to Pictures/JoelVDL", "已完成 ${out.size} 张图片，保存至 Pictures/JoelVDL")
                    }.onFailure { status = AppStrings.tr("Failed: ${it.message}", "处理失败：${it.message}") }
                    busy = false
                }
            },
            modifier = Modifier.fillMaxWidth().height(42.dp)
        ) { Text(tr("Process & Save", "批量处理并保存")) }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun PdfToolboxSheetContent() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableIntStateOf(0) } // 0 merge, 1 split/sanitize/png
    var multiUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var singleUri by remember { mutableStateOf<Uri?>(null) }
    var fromPage by remember { mutableStateOf("1") }
    var toPage by remember { mutableStateOf("999") }
    var asImages by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }

    val multiPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { multiUris = it }
    val singlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { singleUri = it }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetHeader(
            tr("PDF Toolbox", "PDF 工具箱"),
            tr("Offline native PDF merge, page split, PNG render, or rasterized safe sanitize", "使用系统原生渲染引擎离线合并、拆分页面、转长图或栅格化去脚本安全重建")
        )
        PaneloSegmentedBar(
            options = listOf(0 to tr("Merge PDFs", "合并多个 PDF"), 1 to tr("Split / PNG / Safe", "拆分 / 转图 / 安全PDF")),
            selected = mode,
            onSelect = { mode = it }
        )
        if (mode == 0) {
            OutlinedButton(
                shape = RoundedCornerShape(8.dp),
                onClick = { multiPicker.launch(arrayOf("application/pdf")) },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (multiUris.isEmpty()) tr("Select 2+ PDF files", "选择 2 个及以上 PDF") else tr("Selected ${multiUris.size} PDFs", "已选 ${multiUris.size} 个 PDF")) }
            Button(
                enabled = !busy && multiUris.size >= 2,
                shape = RoundedCornerShape(8.dp),
                onClick = {
                    scope.launch {
                        busy = true
                        runCatching { withContext(Dispatchers.IO) { LocalToolsEngine.mergePdfs(ctx, multiUris) } }
                            .onSuccess { status = AppStrings.tr("Merged: ${it.locationLabel}", "合并完成：${it.locationLabel}") }
                            .onFailure { status = AppStrings.tr("Merge failed: ${it.message}", "合并失败：${it.message}") }
                        busy = false
                    }
                },
                modifier = Modifier.fillMaxWidth().height(42.dp)
            ) { Text(tr("Merge & Export", "合并导出")) }
        } else {
            OutlinedButton(
                shape = RoundedCornerShape(8.dp),
                onClick = { singlePicker.launch(arrayOf("application/pdf")) },
                modifier = Modifier.fillMaxWidth()
            ) { Text(singleUri?.let { LocalToolsEngine.queryDisplayName(ctx, it) } ?: tr("Select PDF file", "选择 PDF 文件")) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = fromPage, onValueChange = { fromPage = it.filter(Char::isDigit) }, label = { Text(tr("From Page", "起始页")) }, singleLine = true, shape = RoundedCornerShape(8.dp), modifier = Modifier.weight(1f))
                OutlinedTextField(value = toPage, onValueChange = { toPage = it.filter(Char::isDigit) }, label = { Text(tr("To Page", "结束页")) }, singleLine = true, shape = RoundedCornerShape(8.dp), modifier = Modifier.weight(1f))
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text(tr("Export pages as PNGs (off = rebuild safe PDF)", "导出为每页 PNG 图片（关闭则安全重建为 PDF）"), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                Switch(checked = asImages, onCheckedChange = { asImages = it })
            }
            Button(
                enabled = !busy && singleUri != null,
                shape = RoundedCornerShape(8.dp),
                onClick = {
                    scope.launch {
                        busy = true
                        runCatching {
                            withContext(Dispatchers.IO) {
                                LocalToolsEngine.splitOrSanitizePdf(
                                    ctx, singleUri!!,
                                    fromPage.toIntOrNull() ?: 1,
                                    toPage.toIntOrNull() ?: 999,
                                    asImages
                                )
                            }
                        }.onSuccess { list ->
                            status = AppStrings.tr("Exported ${list.size} file(s): ${list.lastOrNull()?.locationLabel.orEmpty()}", "已完成 ${list.size} 个文件：${list.lastOrNull()?.locationLabel.orEmpty()}")
                        }.onFailure { status = AppStrings.tr("Failed: ${it.message}", "处理失败：${it.message}") }
                        busy = false
                    }
                },
                modifier = Modifier.fillMaxWidth().height(42.dp)
            ) { Text(if (asImages) tr("Export Page PNGs", "导出页面 PNG") else tr("Split / Sanitize PDF", "拆分 / 安全重建 PDF")) }
        }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun HashAndDupesSheetContent() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var uri by remember { mutableStateOf<Uri?>(null) }
    var expectedHash by remember { mutableStateOf("") }
    var hashResult by remember { mutableStateOf<Triple<String, String, Long>?>(null) }
    var dupes by remember { mutableStateOf<List<DuplicateGroup>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { picked ->
        uri = picked
        if (picked != null) {
            scope.launch {
                busy = true
                runCatching { withContext(Dispatchers.IO) { LocalToolsEngine.computeUriHashes(ctx, picked) } }
                    .onSuccess { hashResult = it }
                    .onFailure { status = it.message }
                busy = false
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetHeader(
            tr("SHA-256 Checksum & Duplicate Scanner", "SHA-256 完整性校验与重复文件扫描"),
            tr("Verify file checksums or scan Download/JoelVDL for exact duplicates", "核对下载安装包/文件哈希，或扫描 Download/JoelVDL 重复项")
        )
        OutlinedButton(
            shape = RoundedCornerShape(8.dp),
            onClick = { picker.launch(arrayOf("*/*")) },
            modifier = Modifier.fillMaxWidth()
        ) { Text(uri?.let { LocalToolsEngine.queryDisplayName(ctx, it) } ?: tr("Pick file for SHA-256 / MD5", "选择文件计算 SHA-256 / MD5")) }
        OutlinedTextField(
            value = expectedHash,
            onValueChange = { expectedHash = it },
            label = { Text(tr("Expected SHA-256 (optional match)", "预期 SHA-256（可选比对）")) },
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        )
        hashResult?.let { (sha, md5, sz) ->
            PaneloCard {
                Text(tr("Size: ${FormatOptions.formatBytes(sz)}", "大小：${FormatOptions.formatBytes(sz)}"), style = MaterialTheme.typography.labelMedium)
                Text("SHA-256:\n$sha", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                Text("MD5: $md5", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                if (expectedHash.isNotBlank()) {
                    val matched = sha.equals(expectedHash.trim(), ignoreCase = true)
                    PaneloBadge(
                        if (matched) tr("SHA-256 Matched", "SHA-256 校验通过") else tr("Hash Mismatch", "哈希不匹配"),
                        if (matched) BadgeTone.SUCCESS else BadgeTone.DESTRUCTIVE
                    )
                }
            }
        }
        Button(
            enabled = !busy,
            shape = RoundedCornerShape(8.dp),
            onClick = {
                scope.launch {
                    busy = true
                    status = null
                    runCatching { withContext(Dispatchers.IO) { LocalToolsEngine.scanDownloadDuplicates(ctx) } }
                        .onSuccess { list ->
                            dupes = list
                            status = if (list.isEmpty()) AppStrings.tr("No duplicates in Download/JoelVDL", "Download/JoelVDL 未发现重复文件")
                            else AppStrings.tr("Found ${list.size} duplicate group(s)", "发现 ${list.size} 组完全相同的文件")
                        }
                        .onFailure { status = AppStrings.tr("Scan failed: ${it.message}", "扫描失败：${it.message}") }
                    busy = false
                }
            },
            modifier = Modifier.fillMaxWidth().height(42.dp)
        ) { Text(tr("Scan Downloads for Duplicates", "扫描下载目录重复文件")) }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        dupes.forEach { grp ->
            PaneloCard(contentPadding = PaddingValues(10.dp)) {
                Text(tr("${grp.files.size} duplicates · ${FormatOptions.formatBytes(grp.sizeBytes)}", "${grp.files.size} 个重复文件 · ${FormatOptions.formatBytes(grp.sizeBytes)}"), style = MaterialTheme.typography.titleSmall)
                grp.files.forEach { (name, _) ->
                    Text("· $name", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun DouyinProfileSheetContent(
    initialUrl: String?,
    onOpenDouyinLogin: (String?) -> Unit,
    onSwitchToQueue: () -> Unit,
    onOpenInHome: (String) -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = PaneloTheme.colors
    var input by remember { mutableStateOf(initialUrl.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var loadingAll by remember { mutableStateOf(false) }
    var stopAll by remember { mutableStateOf(false) }
    var meta by remember { mutableStateOf<DouyinProfileMeta?>(null) }
    var secUid by remember { mutableStateOf<String?>(null) }
    var works by remember { mutableStateOf<List<DouyinProfileWork>>(emptyList()) }
    val selectedIds = remember { mutableStateListOf<String>() }
    var hasMore by remember { mutableStateOf(false) }
    var nextCursor by remember { mutableStateOf(0L) }
    var error by remember { mutableStateOf<String?>(null) }

    fun loadPage(uid: String, cursor: Long, append: Boolean, autoAll: Boolean) {
        scope.launch {
            if (autoAll) {
                loadingAll = true
                stopAll = false
            } else {
                busy = true
            }
            error = null
            var cur = cursor
            var more = true
            var pages = 0
            val maxPages = if (autoAll) 20 else 1
            val cookie = CookieStore.cookieHeaderFor(ctx, "https://www.douyin.com/")
            while (pages < maxPages && more && !stopAll) {
                val res = withContext(Dispatchers.IO) {
                    runCatching { DouyinExtractor.fetchProfilePostsPage(uid, cur, 18, cookie) }
                }
                if (res.isFailure) {
                    error = res.exceptionOrNull()?.message
                    break
                }
                val page = res.getOrThrow()
                val base = if (append || pages > 0) works else emptyList()
                val seen = base.map { it.awemeId }.toHashSet()
                val added = page.works.filter { it.awemeId !in seen }
                works = base + added
                if (!append && pages == 0) {
                    selectedIds.clear()
                    selectedIds.addAll(works.map { it.awemeId })
                } else {
                    added.forEach { if (it.awemeId !in selectedIds) selectedIds.add(it.awemeId) }
                }
                more = page.hasMore && added.isNotEmpty() && works.size < 360
                cur = page.maxCursor
                hasMore = more
                nextCursor = cur
                pages++
                if (autoAll && more && !stopAll) kotlinx.coroutines.delay(350L)
            }
            busy = false
            loadingAll = false
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetHeader(
            tr("Douyin Profile Batch Download", "抖音主页全量作品下载"),
            tr("Paste a creator profile share copy or URL to view all works and queue them in one tap", "粘贴抖音主页分享文案或链接，浏览全部作品并一键勾选批量下载")
        )
        OutlinedTextField(
            value = input,
            onValueChange = { raw ->
                input = LinkExtractor.extractFirstUrl(raw) ?: raw
            },
            label = { Text(tr("Profile URL or share copy", "主页链接 / 分享文案")) },
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                enabled = !busy && !loadingAll && input.isNotBlank(),
                shape = RoundedCornerShape(8.dp),
                onClick = {
                    val clean = LinkExtractor.extractFirstUrl(input) ?: input.trim()
                    scope.launch {
                        busy = true
                        error = null
                        val cookie = CookieStore.cookieHeaderFor(ctx, "https://www.douyin.com/")
                        val uidRes = withContext(Dispatchers.IO) {
                            runCatching {
                                val resolved = DouyinExtractor.resolveShortLink(clean)
                                val id = DouyinExtractor.extractSecUserId(resolved)
                                    ?: throw IllegalStateException("未识别出抖音主页 sec_user_id")
                                val m = runCatching { DouyinExtractor.fetchProfileMeta(id, cookie) }.getOrNull()
                                id to m
                            }
                        }
                        if (uidRes.isFailure) {
                            error = uidRes.exceptionOrNull()?.message
                            busy = false
                            return@launch
                        }
                        val (id, m) = uidRes.getOrThrow()
                        secUid = id
                        meta = m
                        loadPage(id, 0L, append = false, autoAll = false)
                    }
                },
                modifier = Modifier.weight(1f)
            ) { Text(if (busy) tr("Loading…", "解析中…") else tr("Load Profile", "解析主页")) }
            OutlinedButton(
                enabled = input.isNotBlank(),
                shape = RoundedCornerShape(8.dp),
                onClick = { onOpenInHome(LinkExtractor.extractFirstUrl(input) ?: input.trim()) }
            ) { Text(tr("Open Home", "首页打开")) }
        }
        error?.let { msg ->
            PaneloCard(backgroundColor = c.destructiveBg, borderColor = c.destructiveBorder, contentPadding = PaddingValues(10.dp)) {
                Text(msg, color = c.destructiveFg, style = MaterialTheme.typography.bodySmall)
                Button(
                    shape = RoundedCornerShape(8.dp),
                    onClick = { onOpenDouyinLogin(LinkExtractor.extractFirstUrl(input) ?: input.trim()) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(tr("Login Douyin", "登录抖音同步 Cookie")) }
            }
        }
        meta?.let { m ->
            Text("${m.nickname} · 作品 ${m.awemeCount} · 粉丝 ${FormatOptions.formatCount(m.followerCount)}", style = MaterialTheme.typography.labelLarge)
        }
        if (works.isNotEmpty()) {
            val chosen = works.filter { it.awemeId in selectedIds }
            Button(
                enabled = chosen.isNotEmpty(),
                shape = RoundedCornerShape(8.dp),
                onClick = {
                    val audioFmt = AppSettings.audioFormat.value
                    chosen.forEach { w ->
                        val opt = FormatOptions.buildDouyinMediaAndOptions(w.url, w.cachedResult, audioFmt).second.firstOrNull()
                            ?: QualityOption("dy_auto", "最佳无水印", "", "douyin:1080p", false, null)
                        DownloadService.startDownload(
                            ctx, w.url, w.title, opt, referer = DouyinExtractor.REFERER, thumbnailUrl = w.coverUrl
                        )
                    }
                    Toast.makeText(ctx, AppStrings.tr("Queued ${chosen.size} works", "已一键加入 ${chosen.size} 个作品"), Toast.LENGTH_SHORT).show()
                    onSwitchToQueue()
                },
                modifier = Modifier.fillMaxWidth().height(42.dp)
            ) { Text(tr("Download Selected (${chosen.size}/${works.size})", "一键下载已选 (${chosen.size}/${works.size})")) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = {
                    if (selectedIds.size == works.size) selectedIds.clear()
                    else { selectedIds.clear(); selectedIds.addAll(works.map { it.awemeId }) }
                }) { Text(if (selectedIds.size == works.size) tr("Clear", "全不选") else tr("Select All", "全选")) }
                if (hasMore && !loadingAll) {
                    TextButton(onClick = { secUid?.let { loadPage(it, nextCursor, append = true, autoAll = false) } }) {
                        Text(tr("Load More", "加载更多"))
                    }
                    TextButton(onClick = { secUid?.let { loadPage(it, nextCursor, append = true, autoAll = true) } }) {
                        Text(tr("Load All", "加载全部"))
                    }
                } else if (loadingAll) {
                    TextButton(onClick = { stopAll = true }) { Text(tr("Stop", "停止")) }
                }
            }
            works.forEach { w ->
                val checked = w.awemeId in selectedIds
                PaneloCard(
                    onClick = { if (checked) selectedIds.remove(w.awemeId) else selectedIds.add(w.awemeId) },
                    contentPadding = PaddingValues(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (checked) "✓" else "○", color = if (checked) c.accent else c.mutedForeground)
                        if (!w.coverUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = w.coverUrl,
                                contentDescription = w.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(6.dp))
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(w.title, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                buildString {
                                    if (w.isStory) append("日常 · ")
                                    if (w.hasLivePhoto) append("实况 ${w.imageCount}P")
                                    else if (w.isNote) append("图文 ${w.imageCount}P")
                                    else append(FormatOptions.formatDuration(w.durationSec))
                                    append(" · ♥ ${FormatOptions.formatCount(w.diggCount)}")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = c.mutedForeground
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DouyinCommentsSheetContent(
    initialUrl: String?,
    onOpenDouyinLogin: (String?) -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = PaneloTheme.colors
    var input by remember { mutableStateOf(initialUrl.orEmpty()) }
    var maxCap by remember { mutableIntStateOf(100) }
    var includeReplies by remember { mutableStateOf(true) }
    var enrichProfiles by remember { mutableStateOf(true) }
    var embedAvatars by remember { mutableStateOf(true) }
    var onlyMedia by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var exportingExcel by remember { mutableStateOf(false) }
    var exportStatus by remember { mutableStateOf<String?>(null) }
    var lastSavedExcel by remember { mutableStateOf<LocalToolsEngine.SavedOutput?>(null) }
    var progressText by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<DouyinCommentsResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val savedMedia = remember { mutableStateMapOf<String, Boolean>() }

    fun saveMedia(url: String, prefix: String) {
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) { LocalToolsEngine.downloadImageToGallery(ctx, url, prefix) }
            }.onSuccess { out ->
                savedMedia[url] = true
                Toast.makeText(ctx, AppStrings.tr("Saved: ${out.displayName}", "已保存到相册：${out.displayName}"), Toast.LENGTH_SHORT).show()
            }.onFailure { e ->
                Toast.makeText(ctx, e.message ?: "下载失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetHeader(
            tr("Douyin Comments & Stickers", "抖音评论与表情包"),
            tr("Paste any Douyin share copy; tap any comment image or sticker to save straight to gallery", "粘贴分享文案自动提取链接，点击评论或回复中的图片/表情包直接保存到相册")
        )
        OutlinedTextField(
            value = input,
            onValueChange = { raw -> input = LinkExtractor.extractFirstUrl(raw) ?: raw },
            label = { Text(tr("Douyin link / share text", "抖音链接或分享文案")) },
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(50, 100, 200, 500).forEach { cap ->
                FilterChip(selected = maxCap == cap, onClick = { maxCap = cap }, label = { Text(tr("Max $cap", "上限 $cap")) })
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Include replies", "同时采集二级回复"), style = MaterialTheme.typography.bodyMedium)
            Switch(checked = includeReplies, onCheckedChange = { includeReplies = it })
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Enrich user profiles (gender / region)", "补全用户主页资料（性别 / 地区 / 粉丝）"), style = MaterialTheme.typography.bodyMedium)
            Switch(checked = enrichProfiles, onCheckedChange = { enrichProfiles = it })
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Embed avatars in Excel", "Excel 嵌入用户头像"), style = MaterialTheme.typography.bodyMedium)
            Switch(checked = embedAvatars, onCheckedChange = { embedAvatars = it })
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Only images / stickers", "仅看含图片/表情包"), style = MaterialTheme.typography.bodyMedium)
            Switch(checked = onlyMedia, onCheckedChange = { onlyMedia = it })
        }
        Button(
            enabled = !busy && !exportingExcel && input.isNotBlank(),
            shape = RoundedCornerShape(8.dp),
            onClick = {
                scope.launch {
                    busy = true
                    error = null
                    lastSavedExcel = null
                    exportStatus = null
                    progressText = AppStrings.tr("Starting…", "正在连接…")
                    val cookie = CookieStore.cookieHeaderFor(ctx, "https://www.douyin.com/")
                    runCatching {
                        withContext(Dispatchers.IO) {
                            DouyinCommentsExtractor.fetchComments(
                                rawInput = input,
                                cookieHeader = cookie,
                                maxComments = maxCap,
                                includeReplies = includeReplies,
                                onProgress = { msg -> progressText = msg }
                            )
                        }
                    }.onSuccess { res ->
                        result = res
                        progressText = null
                    }.onFailure { e ->
                        error = e.message
                        progressText = null
                    }
                    busy = false
                }
            },
            modifier = Modifier.fillMaxWidth().height(42.dp)
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = c.onPrimary)
            else Text(tr("Fetch Comments", "开始提取评论"))
        }
        progressText?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.mutedForeground) }
        error?.let { msg ->
            PaneloCard(backgroundColor = c.destructiveBg, borderColor = c.destructiveBorder, contentPadding = PaddingValues(10.dp)) {
                Text(msg, color = c.destructiveFg, style = MaterialTheme.typography.bodySmall)
                Button(
                    shape = RoundedCornerShape(8.dp),
                    onClick = { onOpenDouyinLogin(LinkExtractor.extractFirstUrl(input) ?: input.trim()) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(tr("Login Douyin", "登录抖音同步 Cookie")) }
            }
        }
        result?.let { res ->
            val totalReplies = remember(res) { res.repliesByCid.values.sumOf { it.size } }
            val uniqueUsers = remember(res) { DouyinCommentsExtractor.aggregateUsers(res).size }
            Text(
                tr(
                    "${res.comments.size} comments · $totalReplies replies · $uniqueUsers unique users",
                    "共 ${res.comments.size} 条评论 · $totalReplies 条回复 · $uniqueUsers 位去重用户"
                ),
                style = MaterialTheme.typography.labelMedium,
                color = c.mutedForeground
            )
            Button(
                enabled = !exportingExcel && !busy,
                shape = RoundedCornerShape(8.dp),
                onClick = {
                    scope.launch {
                        exportingExcel = true
                        exportStatus = AppStrings.tr("Aggregating users…", "正在聚合用户…")
                        val cookie = CookieStore.cookieHeaderFor(ctx, "https://www.douyin.com/")
                        runCatching {
                            withContext(Dispatchers.IO) {
                                var users = DouyinCommentsExtractor.aggregateUsers(res)
                                if (enrichProfiles) {
                                    users = DouyinCommentsExtractor.enrichUsersWithProfiles(
                                        users = users,
                                        cookieHeader = cookie,
                                        maxEnrich = 100,
                                        delayMs = 220L,
                                        onProgress = { msg -> exportStatus = msg }
                                    )
                                }
                                val avatars = if (embedAvatars) {
                                    DouyinExcelExporter.downloadAvatarPngThumbnails(
                                        users = users,
                                        maxAvatars = 120,
                                        onProgress = { msg -> exportStatus = msg }
                                    )
                                } else emptyMap()
                                exportStatus = AppStrings.tr("Building Excel workbook…", "正在生成 Excel…")
                                val bytes = DouyinExcelExporter.buildWorkbookBytes(
                                    result = res,
                                    users = users,
                                    avatarPngsByUrl = avatars
                                )
                                LocalToolsEngine.exportBytesToDownloads(
                                    context = ctx,
                                    fileName = "douyin_comments_${res.awemeId}.xlsx",
                                    mimeType = DouyinExcelExporter.XLSX_MIME_TYPE,
                                    bytes = bytes
                                )
                            }
                        }.onSuccess { saved ->
                            lastSavedExcel = saved
                            exportStatus = null
                            Toast.makeText(
                                ctx,
                                AppStrings.tr("Saved Excel: ${saved.locationLabel}", "已保存 Excel：${saved.locationLabel}"),
                                Toast.LENGTH_LONG
                            ).show()
                        }.onFailure { e ->
                            exportStatus = null
                            Toast.makeText(
                                ctx,
                                e.message ?: AppStrings.tr("Excel export failed", "导出 Excel 失败"),
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        exportingExcel = false
                    }
                },
                modifier = Modifier.fillMaxWidth().height(42.dp)
            ) {
                if (exportingExcel) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = c.onPrimary)
                } else {
                    Text(tr("Export Excel (.xlsx)", "导出 Excel (.xlsx)"))
                }
            }
            exportStatus?.let { msg ->
                Text(msg, style = MaterialTheme.typography.bodySmall, color = c.mutedForeground)
            }
            lastSavedExcel?.let { saved ->
                PaneloCard(contentPadding = PaddingValues(10.dp)) {
                    Text(
                        AppStrings.tr("Saved: ${saved.locationLabel}", "已保存：${saved.locationLabel}"),
                        style = MaterialTheme.typography.bodySmall,
                        color = c.successFg
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            shape = RoundedCornerShape(8.dp),
                            onClick = {
                                if (!LocalToolsEngine.openFileUri(ctx, saved.uri, saved.mimeType)) {
                                    Toast.makeText(
                                        ctx,
                                        AppStrings.tr("No Excel app found, try Share", "未找到可打开 Excel 的应用，可点击分享"),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text(tr("Open Excel", "打开 Excel")) }
                        OutlinedButton(
                            shape = RoundedCornerShape(8.dp),
                            onClick = {
                                LocalToolsEngine.shareFileUri(
                                    ctx,
                                    saved.uri,
                                    saved.mimeType,
                                    AppStrings.tr("Share Excel", "分享 Excel")
                                )
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text(tr("Share", "分享")) }
                    }
                }
            }
            val displayComments = res.comments.filter { cm ->
                if (!onlyMedia) true else {
                    cm.imageUrls.isNotEmpty() || cm.stickerUrl != null ||
                        res.repliesByCid[cm.cid].orEmpty().any { r -> r.imageUrls.isNotEmpty() || r.stickerUrl != null }
                }
            }
            displayComments.forEach { cm ->
                PaneloCard(contentPadding = PaddingValues(10.dp)) {
                    Text("${cm.userNickname}${if (cm.ipLabel.isNotBlank()) " · ${cm.ipLabel}" else ""} · ♥ ${cm.diggCount}", style = MaterialTheme.typography.labelMedium, color = c.mutedForeground)
                    if (cm.text.isNotBlank()) Text(cm.text, style = MaterialTheme.typography.bodySmall)
                    val imgs = buildList {
                        addAll(cm.imageUrls)
                        cm.stickerUrl?.let(::add)
                    }
                    if (imgs.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            imgs.forEach { u ->
                                Box(
                                    modifier = Modifier
                                        .size(88.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .border(1.dp, c.border, RoundedCornerShape(8.dp))
                                        .clickable { saveMedia(u, "${cm.userNickname}_cmt") }
                                ) {
                                    AsyncImage(model = u, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(3.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(if (savedMedia[u] == true) c.successFg else Color.Black.copy(alpha = 0.65f))
                                            .padding(horizontal = 4.dp, vertical = 1.dp)
                                    ) {
                                        Text(if (savedMedia[u] == true) "✓ 已存" else "下载", color = Color.White, fontSize = 9.sp)
                                    }
                                }
                            }
                        }
                    }
                    res.repliesByCid[cm.cid].orEmpty().forEach { r ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 10.dp, top = 4.dp)
                                .border(1.dp, c.hairline, RoundedCornerShape(6.dp))
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("${r.userNickname}${if (r.replyToUsername.isNotBlank()) " → ${r.replyToUsername}" else ""} · ♥ ${r.diggCount}", style = MaterialTheme.typography.labelSmall, color = c.mutedForeground)
                            if (r.text.isNotBlank()) Text(r.text, style = MaterialTheme.typography.bodySmall)
                            val rImgs = buildList {
                                addAll(r.imageUrls)
                                r.stickerUrl?.let(::add)
                            }
                            if (rImgs.isNotEmpty()) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    rImgs.forEach { u ->
                                        Box(
                                            modifier = Modifier
                                                .size(72.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .border(1.dp, c.border, RoundedCornerShape(6.dp))
                                                .clickable { saveMedia(u, "${r.userNickname}_reply") }
                                        ) {
                                            AsyncImage(model = u, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(2.dp)
                                                    .clip(RoundedCornerShape(3.dp))
                                                    .background(if (savedMedia[u] == true) c.successFg else Color.Black.copy(alpha = 0.65f))
                                                    .padding(horizontal = 3.dp, vertical = 1.dp)
                                            ) {
                                                Text(if (savedMedia[u] == true) "✓" else "存", color = Color.White, fontSize = 9.sp)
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
    }
}
