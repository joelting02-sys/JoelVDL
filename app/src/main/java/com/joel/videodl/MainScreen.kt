package com.joel.videodl

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Queue
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.joel.videodl.ui.MediaQuickPreviewDialog
import com.joel.videodl.ui.MediaThumbWindow
import com.joel.videodl.ui.SettingsAndCookiesScreen
import com.joel.videodl.ui.SiteBrandMark
import com.joel.videodl.ui.ToolsHubTab
import com.joel.videodl.ui.theme.BadgeTone
import com.joel.videodl.ui.theme.PaneloBadge
import com.joel.videodl.ui.theme.PaneloCard
import com.joel.videodl.ui.theme.PaneloDropdownBox
import com.joel.videodl.ui.theme.PaneloHairline
import com.joel.videodl.ui.theme.PaneloSegmentedBar
import com.joel.videodl.ui.theme.PaneloTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CreatorWorkCard(
    val id: String,
    val url: String,
    val title: String,
    val coverUrl: String?,
    val durationSec: Int,
    val diggCount: Long,
    val isNote: Boolean,
    val isStory: Boolean,
    val hasLivePhoto: Boolean,
    val imageCount: Int,
    val mediaOption: QualityOption? = null,
    val referer: String? = null
)

data class CreatorProfileUi(
    val platform: PlatformKind,
    val profileId: String,
    val name: String,
    val subtitle: String,
    val avatarUrl: String?,
    val bio: String,
    val followerCount: Long,
    val totalCount: Long,
    val works: List<CreatorWorkCard>,
    val hasMore: Boolean,
    val nextCursor: String?,
    val isLoadingMore: Boolean = false,
    val isLoadingAll: Boolean = false,
    val loadError: String? = null,
    val selectedWorkIds: Set<String>? = null,
    val activeFilter: String = "all"
)

data class ProfileReturnSnapshot(
    val profile: CreatorProfileUi,
    val profileUrl: String,
    val selectedWorkIds: Set<String>,
    val activeFilter: String = "all"
)

data class ParseUiState(
    val isLoading: Boolean = false,
    val info: ParsedMedia? = null,
    val options: List<QualityOption> = emptyList(),
    val error: String? = null,
    val profile: CreatorProfileUi? = null,
    val returnToProfile: ProfileReturnSnapshot? = null,
    val needsDouyinLogin: Boolean = false
)

private enum class MainTab(val en: String, val zh: String, val icon: ImageVector) {
    DOWNLOAD("Download", "下载", Icons.Outlined.Download),
    QUEUE("Queue", "队列", Icons.Outlined.Queue),
    LIBRARY("Library", "媒体库", Icons.Outlined.FolderCopy),
    TOOLS("Studio", "工具箱", Icons.Outlined.Build);

    @Composable fun title(): String = tr(en, zh)
}

private enum class QueueFilter(val en: String, val zh: String) {
    ALL("All", "全部"),
    ACTIVE("Active", "进行中"),
    DONE("Done", "已完成"),
    FAILED("Failed", "失败");

    @Composable fun title(): String = tr(en, zh)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    urlInput: String,
    onUrlChange: (String) -> Unit,
    clipboardHintUrl: String?,
    onUseClipboardHint: (String) -> Unit,
    onPasteClick: () -> Unit,
    onPasteAndParseClick: () -> Unit,
    onParseClick: () -> Unit,
    onOpenBrowser: (String?) -> Unit,
    onOpenDouyinLogin: (String?) -> Unit = {},
    onLoadMoreProfile: (Boolean) -> Unit = {},
    onStopLoadAllProfile: () -> Unit = {},
    onEnqueueCreatorWorks: (CreatorProfileUi, List<CreatorWorkCard>) -> Unit = { _, _ -> },
    onInspectCreatorWork: (CreatorProfileUi, String, Set<String>, String) -> Unit = { _, _, _, _ -> },
    onReturnToProfile: () -> Unit = {},
    engineState: EngineState,
    parseState: ParseUiState,
    tasks: List<DownloadTask>,
    assets: List<MediaAsset>,
    appUpdateState: AppUpdateState,
    autoCheckUpdate: Boolean,
    onAutoCheckUpdateChange: (Boolean) -> Unit,
    onCheckAppUpdate: () -> Unit,
    onDownloadAppUpdate: (ReleaseUpdateInfo) -> Unit,
    onInstallAppUpdate: (java.io.File) -> Unit,
    themeMode: String,
    onThemeModeChange: (String) -> Unit,
    language: String,
    onLanguageChange: (String) -> Unit,
    threads: Int,
    onThreadsChange: (Int) -> Unit,
    useAria2c: Boolean,
    onUseAria2cChange: (Boolean) -> Unit,
    audioFormat: String,
    onAudioFormatChange: (String) -> Unit,
    subtitleMode: String,
    onSubtitleModeChange: (String) -> Unit,
    embedMetadata: Boolean,
    onEmbedMetadataChange: (Boolean) -> Unit,
    sponsorBlock: Boolean,
    onSponsorBlockChange: (Boolean) -> Unit,
    forceH264: Boolean,
    onForceH264Change: (Boolean) -> Unit,
    platformSubfolders: Boolean,
    onPlatformSubfoldersChange: (Boolean) -> Unit,
    autoParseClipboard: Boolean,
    onAutoParseClipboardChange: (Boolean) -> Unit,
    quickQuality: String,
    onQuickQualityChange: (String) -> Unit,
    onCopyFirefoxScript: () -> Unit,
    onStartDownload: (ParsedMedia, QualityOption) -> Unit,
    onEnqueuePlaylistEntries: (List<PlaylistEntryItem>) -> Unit,
    onCancelTask: (String) -> Unit,
    onRemoveTask: (String) -> Unit,
    onClearFinished: () -> Unit,
    onRetryTask: (DownloadTask, String) -> Unit,
    onRetryAllFailed: () -> Unit,
    onOpenTask: (DownloadTask) -> Unit,
    onShareTask: (DownloadTask) -> Unit,
    onOpenAsset: (MediaAsset) -> Unit,
    onShareAsset: (MediaAsset) -> Unit,
    onSendAssetToJoelNote: (MediaAsset) -> Unit,
    onDeleteAsset: (MediaAsset, Boolean) -> Unit,
    onDeleteAssets: (List<MediaAsset>, Boolean) -> Unit
) {
    var selectedTab by remember { mutableStateOf(MainTab.DOWNLOAD) }
    var showSettingsScreen by remember { mutableStateOf(false) }
    var pendingToolKey by remember { mutableStateOf<String?>(null) }
    var pendingToolMediaUri by remember { mutableStateOf<Uri?>(null) }
    var pendingToolUrl by remember { mutableStateOf<String?>(null) }

    if (showSettingsScreen) {
        SettingsAndCookiesScreen(
            onBack = { showSettingsScreen = false },
            onOpenLoginBrowser = { loginUrl ->
                showSettingsScreen = false
                onOpenBrowser(loginUrl)
            },
            appUpdateState = appUpdateState,
            autoCheckUpdate = autoCheckUpdate,
            onAutoCheckUpdateChange = onAutoCheckUpdateChange,
            onCheckAppUpdate = onCheckAppUpdate,
            onDownloadAppUpdate = onDownloadAppUpdate,
            onInstallAppUpdate = onInstallAppUpdate,
            themeMode = themeMode,
            onThemeModeChange = onThemeModeChange,
            language = language,
            onLanguageChange = onLanguageChange,
            threads = threads,
            onThreadsChange = onThreadsChange,
            useAria2c = useAria2c,
            onUseAria2cChange = onUseAria2cChange,
            audioFormat = audioFormat,
            onAudioFormatChange = onAudioFormatChange,
            subtitleMode = subtitleMode,
            onSubtitleModeChange = onSubtitleModeChange,
            embedMetadata = embedMetadata,
            onEmbedMetadataChange = onEmbedMetadataChange,
            sponsorBlock = sponsorBlock,
            onSponsorBlockChange = onSponsorBlockChange,
            forceH264 = forceH264,
            onForceH264Change = onForceH264Change,
            platformSubfolders = platformSubfolders,
            onPlatformSubfoldersChange = onPlatformSubfoldersChange,
            autoParseClipboard = autoParseClipboard,
            onAutoParseClipboardChange = onAutoParseClipboardChange,
            quickQuality = quickQuality,
            onQuickQualityChange = onQuickQualityChange,
            onCopyFirefoxScript = onCopyFirefoxScript
        )
        return
    }

    val c = PaneloTheme.colors
    val activeCount = tasks.count {
        it.status == TaskStatus.QUEUED || it.status == TaskStatus.DOWNLOADING
    }

    BackHandler(enabled = ParseFlowHelper.shouldShowBackToProfile(parseState)) {
        selectedTab = MainTab.DOWNLOAD
        onReturnToProfile()
    }

    Scaffold(
        containerColor = c.background,
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = c.background,
                        titleContentColor = c.foreground
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = "Joel",
                                    fontFamily = PaneloTheme.fonts.masthead,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 22.sp,
                                    color = c.foreground,
                                    letterSpacing = (-0.4).sp
                                )
                                Text(
                                    text = "VDL",
                                    fontFamily = PaneloTheme.fonts.mastheadAccent,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 22.sp,
                                    color = c.accent,
                                    modifier = Modifier.padding(start = 1.5.dp)
                                )
                            }
                            when (engineState) {
                                is EngineState.Initializing -> PaneloBadge(tr("Init…", "初始化…"), BadgeTone.WARNING)
                                is EngineState.Error -> PaneloBadge(tr("Engine Err", "引擎异常"), BadgeTone.DESTRUCTIVE)
                                is EngineState.Ready -> Unit
                            }
                        }
                    },
                    actions = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(end = 12.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(c.card)
                                    .border(1.dp, c.border, RoundedCornerShape(10.dp))
                                    .clickable { onLanguageChange(if (language == "zh") "en" else "zh") }
                                    .padding(horizontal = 9.dp)
                            ) {
                                Text(
                                    text = if (language == "zh") "EN" else "中文",
                                    fontFamily = PaneloTheme.fonts.monoMedium,
                                    fontSize = 11.5.sp,
                                    color = c.foreground
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(c.card)
                                    .border(1.dp, c.border, RoundedCornerShape(10.dp))
                                    .clickable {
                                        onOpenBrowser(urlInput.trim().takeIf { it.startsWith("http") })
                                    }
                                    .padding(horizontal = 10.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Language,
                                    contentDescription = tr("Sniff Browser", "嗅探浏览器"),
                                    tint = c.accent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = tr("Sniff", "嗅探"),
                                    fontFamily = PaneloTheme.fonts.sansMedium,
                                    fontSize = 12.5.sp,
                                    color = c.foreground
                                )
                            }
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(c.card)
                                    .border(1.dp, c.border, RoundedCornerShape(10.dp))
                                    .clickable { showSettingsScreen = true }
                            ) {
                                Icon(
                                    Icons.Outlined.Settings,
                                    contentDescription = tr("Settings & Cookies", "设置与 Cookie"),
                                    tint = c.foreground,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                )
                PaneloHairline()
            }
        },
        bottomBar = {
            PaneloBottomBar(
                selected = selectedTab,
                activeQueueCount = activeCount,
                onSelect = { selectedTab = it }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(c.background)
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                MainTab.DOWNLOAD -> ParseTab(
                    urlInput = urlInput,
                    onUrlChange = onUrlChange,
                    clipboardHintUrl = clipboardHintUrl,
                    onUseClipboardHint = onUseClipboardHint,
                    onPasteClick = onPasteClick,
                    onPasteAndParseClick = onPasteAndParseClick,
                    onParseClick = onParseClick,
                    onOpenBrowser = onOpenBrowser,
                    onOpenDouyinLogin = onOpenDouyinLogin,
                    onLoadMoreProfile = onLoadMoreProfile,
                    onStopLoadAllProfile = onStopLoadAllProfile,
                    onEnqueueCreatorWorks = { prof, selected ->
                        onEnqueueCreatorWorks(prof, selected)
                        selectedTab = MainTab.QUEUE
                    },
                    onInspectCreatorWork = onInspectCreatorWork,
                    onReturnToProfile = onReturnToProfile,
                    engineReady = engineState is EngineState.Ready,
                    parseState = parseState,
                    appUpdateState = appUpdateState,
                    onDownloadAppUpdate = onDownloadAppUpdate,
                    onInstallAppUpdate = onInstallAppUpdate,
                    recentTasks = tasks.take(2),
                    onSelectQuality = { info, opt ->
                        onStartDownload(info, opt)
                        selectedTab = MainTab.QUEUE
                    },
                    onEnqueuePlaylist = { entries ->
                        onEnqueuePlaylistEntries(entries)
                        selectedTab = MainTab.QUEUE
                    },
                    onOpenTool = { toolKey ->
                        pendingToolKey = toolKey
                        pendingToolMediaUri = null
                        pendingToolUrl = null
                        selectedTab = MainTab.TOOLS
                    },
                    onOpenToolWithUrl = { toolKey, targetUrl ->
                        pendingToolKey = toolKey
                        pendingToolMediaUri = null
                        pendingToolUrl = targetUrl
                        selectedTab = MainTab.TOOLS
                    },
                    onOpenToolsHub = { selectedTab = MainTab.TOOLS },
                    onOpenQueue = { selectedTab = MainTab.QUEUE },
                    onOpenTask = onOpenTask,
                    onOpenAsset = onOpenAsset
                )
                MainTab.QUEUE -> QueueTab(
                    tasks = tasks,
                    onCancelTask = onCancelTask,
                    onRemoveTask = onRemoveTask,
                    onClearFinished = onClearFinished,
                    onRetryTask = onRetryTask,
                    onRetryAllFailed = onRetryAllFailed,
                    onOpenTask = onOpenTask,
                    onShareTask = onShareTask
                )
                MainTab.LIBRARY -> LibraryTab(
                    assets = assets,
                    onOpenAsset = onOpenAsset,
                    onShareAsset = onShareAsset,
                    onSendToNote = onSendAssetToJoelNote,
                    onDeleteAsset = onDeleteAsset,
                    onDeleteAssets = onDeleteAssets,
                    onOpenInStudio = { toolKey, mediaUri ->
                        pendingToolKey = toolKey
                        pendingToolMediaUri = mediaUri
                        selectedTab = MainTab.TOOLS
                    }
                )
                MainTab.TOOLS -> ToolsHubTab(
                    initialToolKey = pendingToolKey,
                    initialMediaUri = pendingToolMediaUri,
                    initialUrl = pendingToolUrl,
                    onConsumeInitialTool = {
                        pendingToolKey = null
                        pendingToolMediaUri = null
                        pendingToolUrl = null
                    },
                    onOpenDouyinLogin = onOpenDouyinLogin,
                    onParseUrl = { url ->
                        onUseClipboardHint(url)
                        selectedTab = MainTab.DOWNLOAD
                    },
                    onSwitchToQueue = { selectedTab = MainTab.QUEUE }
                )
            }
        }
    }
}

@Composable
private fun PaneloBottomBar(
    selected: MainTab,
    activeQueueCount: Int,
    onSelect: (MainTab) -> Unit
) {
    val c = PaneloTheme.colors
    Surface(color = c.card) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            PaneloHairline()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MainTab.entries.forEach { tab ->
                    val isSel = tab == selected
                    val fg = if (isSel) c.accent else c.mutedForeground
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSelect(tab) }
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        val tabTitle = tab.title()
                        Box {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tabTitle,
                                tint = fg,
                                modifier = Modifier.size(20.dp)
                            )
                            if (tab == MainTab.QUEUE && activeQueueCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(c.accent)
                                )
                            }
                        }
                        Text(
                            text = if (tab == MainTab.QUEUE && activeQueueCount > 0) "$tabTitle($activeQueueCount)" else tabTitle,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                            color = fg,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ParseTab(
    urlInput: String,
    onUrlChange: (String) -> Unit,
    clipboardHintUrl: String?,
    onUseClipboardHint: (String) -> Unit,
    onPasteClick: () -> Unit,
    onPasteAndParseClick: () -> Unit,
    onParseClick: () -> Unit,
    onOpenBrowser: (String?) -> Unit,
    onOpenDouyinLogin: (String?) -> Unit,
    onLoadMoreProfile: (Boolean) -> Unit,
    onStopLoadAllProfile: () -> Unit,
    onEnqueueCreatorWorks: (CreatorProfileUi, List<CreatorWorkCard>) -> Unit,
    onInspectCreatorWork: (CreatorProfileUi, String, Set<String>, String) -> Unit,
    onReturnToProfile: () -> Unit,
    engineReady: Boolean,
    parseState: ParseUiState,
    appUpdateState: AppUpdateState,
    onDownloadAppUpdate: (ReleaseUpdateInfo) -> Unit,
    onInstallAppUpdate: (java.io.File) -> Unit,
    recentTasks: List<DownloadTask>,
    onSelectQuality: (ParsedMedia, QualityOption) -> Unit,
    onEnqueuePlaylist: (List<PlaylistEntryItem>) -> Unit,
    onOpenTool: (String) -> Unit,
    onOpenToolWithUrl: (String, String) -> Unit,
    onOpenToolsHub: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenTask: (DownloadTask) -> Unit,
    onOpenAsset: (MediaAsset) -> Unit
) {
    val c = PaneloTheme.colors
    var downloadMode by remember { mutableStateOf(DownloadMode.AUTO) }
    val detectedPlatform = remember(urlInput) {
        if (urlInput.isBlank()) null else PlatformDetector.detect(urlInput)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        when (appUpdateState) {
            is AppUpdateState.Available -> {
                PaneloCard(
                    backgroundColor = c.accentSoftBg,
                    borderColor = c.accentSoftBorder,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = tr("JoelVDL ${appUpdateState.info.tagName} available", "发现新版本 JoelVDL ${appUpdateState.info.tagName}"),
                                style = MaterialTheme.typography.titleSmall,
                                color = c.accentSoftFg
                            )
                            if (appUpdateState.info.apkSizeBytes > 0) {
                                Text(
                                    text = tr("Tap to update directly from GitHub", "点击即可直接从 GitHub 下载覆盖更新") +
                                        " · ${FormatOptions.formatBytes(appUpdateState.info.apkSizeBytes)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.accentSoftFg.copy(alpha = 0.85f)
                                )
                            }
                        }
                        Button(
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            onClick = { onDownloadAppUpdate(appUpdateState.info) }
                        ) { Text(tr("Update", "立即更新")) }
                    }
                }
            }
            is AppUpdateState.Downloading -> {
                PaneloCard(
                    backgroundColor = c.accentSoftBg,
                    borderColor = c.accentSoftBorder,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = tr(
                            "Downloading JoelVDL ${appUpdateState.info.tagName} (${appUpdateState.percent}%)",
                            "正在下载 JoelVDL ${appUpdateState.info.tagName} (${appUpdateState.percent}%)"
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = c.accentSoftFg
                    )
                    LinearProgressIndicator(
                        progress = { (appUpdateState.percent / 100f).coerceIn(0f, 1f) },
                        color = c.accent,
                        trackColor = c.card,
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp))
                    )
                }
            }
            is AppUpdateState.ReadyToInstall -> {
                PaneloCard(
                    backgroundColor = c.successBg,
                    borderColor = c.successBorder,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = tr("JoelVDL ${appUpdateState.info.tagName} ready", "JoelVDL ${appUpdateState.info.tagName} 已就绪"),
                            style = MaterialTheme.typography.titleSmall,
                            color = c.successFg
                        )
                        Button(
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            onClick = { onInstallAppUpdate(appUpdateState.apkFile) }
                        ) { Text(tr("Install", "立即安装")) }
                    }
                }
            }
            else -> Unit
        }

        if (!clipboardHintUrl.isNullOrBlank()) {
            PaneloCard(
                onClick = { onUseClipboardHint(clipboardHintUrl) },
                backgroundColor = c.accentSoftBg,
                borderColor = c.accentSoftBorder,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SiteBrandMark(
                        platform = PlatformDetector.detect(clipboardHintUrl),
                        size = 16.dp
                    )
                    Text(
                        text = clipboardHintUrl,
                        fontFamily = PaneloTheme.fonts.monoRegular,
                        fontSize = 12.sp,
                        color = c.accentSoftFg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    PaneloBadge(tr("Parse", "立即解析"), BadgeTone.ACCENT)
                }
            }
        }

        val lang = LocalAppLanguage.current
        PaneloCard(contentPadding = PaddingValues(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = tr("Media Download", "媒体下载"),
                    fontFamily = PaneloTheme.fonts.heading,
                    fontSize = 19.sp,
                    color = c.foreground
                )
                if (detectedPlatform != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SiteBrandMark(platform = detectedPlatform, size = 14.dp)
                        PaneloBadge(detectedPlatform.displayLabel(lang), BadgeTone.ACCENT)
                    }
                }
            }

            OutlinedTextField(
                value = urlInput,
                onValueChange = onUrlChange,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = PaneloTheme.fonts.monoRegular,
                    fontSize = 13.5.sp
                ),
                placeholder = {
                    Text(
                        tr("Paste X, RedNote, Douyin, YouTube, Bilibili, TikTok, IG, M3U8...", "支持 X / 小红书 / 抖音 / YouTube / B站 / TikTok / IG / 磁力..."),
                        fontFamily = PaneloTheme.fonts.sansRegular,
                        fontSize = 13.sp
                    )
                },
                leadingIcon = if (detectedPlatform != null) {
                    { SiteBrandMark(platform = detectedPlatform, size = 16.dp) }
                } else null,
                trailingIcon = {
                    if (urlInput.isNotEmpty()) {
                        IconButton(onClick = { onUrlChange("") }) {
                            Icon(Icons.Outlined.Close, contentDescription = tr("Clear", "清空"), modifier = Modifier.size(18.dp))
                        }
                    } else {
                        IconButton(onClick = onPasteClick) {
                            Icon(Icons.Outlined.ContentPaste, contentDescription = tr("Paste", "粘贴"), modifier = Modifier.size(18.dp))
                        }
                    }
                },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = c.muted,
                    unfocusedContainerColor = c.muted,
                    focusedBorderColor = c.accent,
                    unfocusedBorderColor = c.border,
                    focusedTextColor = c.foreground,
                    unfocusedTextColor = c.foreground
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            )

            if (urlInput.isBlank()) {
                val quickPlatforms = remember(lang) {
                    listOf(
                        PlatformKind.X to "X",
                        PlatformKind.XIAOHONGSHU to AppStrings.tr("RedNote", "小红书", lang),
                        PlatformKind.DOUYIN to AppStrings.tr("Douyin", "抖音", lang),
                        PlatformKind.YOUTUBE to "YouTube",
                        PlatformKind.BILIBILI to AppStrings.tr("Bilibili", "B站", lang),
                        PlatformKind.TIKTOK to "TikTok",
                        PlatformKind.INSTAGRAM to "IG",
                        PlatformKind.MAGNET to AppStrings.tr("M3U8/Magnet", "M3U8/磁力", lang)
                    )
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(quickPlatforms) { (plat, label) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier
                                .height(26.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(c.muted)
                                .border(1.dp, c.hairline, RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp)
                        ) {
                            SiteBrandMark(platform = plat, size = 12.dp)
                            Text(
                                text = label,
                                fontFamily = PaneloTheme.fonts.sansMedium,
                                fontSize = 11.5.sp,
                                color = c.mutedForeground
                            )
                        }
                    }
                }
            }

            val modeDropdownOptions = remember(lang) {
                DownloadMode.entries.map { Triple(it, it.displayLabel(lang), null as String?) }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PaneloDropdownBox(
                    options = modeDropdownOptions,
                    selected = downloadMode,
                    onSelect = { downloadMode = it },
                    modifier = Modifier.weight(0.38f)
                )
                if (urlInput.isBlank()) {
                    Button(
                        onClick = onPasteAndParseClick,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.primary,
                            contentColor = c.onPrimary
                        ),
                        modifier = Modifier.weight(0.62f).height(42.dp)
                    ) {
                        Icon(Icons.Outlined.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = tr("Paste & Parse", "粘贴并解析"),
                            fontFamily = PaneloTheme.fonts.sansSemiBold,
                            fontSize = 13.5.sp
                        )
                    }
                } else {
                    Button(
                        onClick = onParseClick,
                        enabled = !parseState.isLoading,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.primary,
                            contentColor = c.onPrimary
                        ),
                        modifier = Modifier.weight(0.62f).height(42.dp)
                    ) {
                        if (parseState.isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = c.onPrimary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(tr("Parsing…", "解析中…"))
                        } else {
                            Text(
                                text = tr("Parse Link", "开始解析"),
                                fontFamily = PaneloTheme.fonts.sansSemiBold,
                                fontSize = 13.5.sp
                            )
                        }
                    }
                }
            }
        }

        val returnSnapshot = parseState.returnToProfile
        if (returnSnapshot != null && parseState.profile == null) {
            PaneloCard(
                onClick = onReturnToProfile,
                backgroundColor = c.card,
                borderColor = c.border,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = tr("Back to Profile", "返回主页"),
                        tint = c.accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = tr(
                            "Back to Profile · ${returnSnapshot.profile.name}",
                            "返回主页 · ${returnSnapshot.profile.name}"
                        ),
                        fontFamily = PaneloTheme.fonts.sansSemiBold,
                        fontSize = 13.5.sp,
                        color = c.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    PaneloBadge(
                        tr("${returnSnapshot.profile.works.size} works", "已加载 ${returnSnapshot.profile.works.size}"),
                        BadgeTone.NEUTRAL
                    )
                }
            }
        }

        if (parseState.error != null) {
            PaneloCard(
                backgroundColor = c.destructiveBg,
                borderColor = c.destructiveBorder
            ) {
                Text(tr("Parse Failed", "解析失败"), style = MaterialTheme.typography.titleSmall, color = c.destructiveFg)
                Text(parseState.error, style = MaterialTheme.typography.bodySmall, color = c.destructiveFg)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (parseState.needsDouyinLogin || detectedPlatform == PlatformKind.DOUYIN) {
                        Button(
                            shape = RoundedCornerShape(8.dp),
                            onClick = { onOpenDouyinLogin(urlInput.trim().takeIf { it.startsWith("http") }) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(tr("Login Douyin", "登录抖音同步 Cookie"), maxLines = 1, fontSize = 12.5.sp)
                        }
                    }
                    OutlinedButton(
                        shape = RoundedCornerShape(8.dp),
                        onClick = { onOpenBrowser(urlInput.trim().takeIf { it.startsWith("http") }) },
                        modifier = if (parseState.needsDouyinLogin || detectedPlatform == PlatformKind.DOUYIN) Modifier.weight(0.8f) else Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.Language, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("Sniff Browser", "嗅探浏览器"), maxLines = 1, fontSize = 12.5.sp)
                    }
                }
            }
        }

        val profile = parseState.profile
        val info = parseState.info
        if (profile != null) {
            CreatorProfileCard(
                profile = profile,
                onLoadMore = { onLoadMoreProfile(false) },
                onLoadAll = { onLoadMoreProfile(true) },
                onStopLoadAll = onStopLoadAllProfile,
                onEnqueueSelected = { selected -> onEnqueueCreatorWorks(profile, selected) },
                onOpenDouyinLogin = { onOpenDouyinLogin(urlInput.trim().takeIf { it.startsWith("http") }) },
                onInspectWork = { workUrl, selectedIds, activeFilter ->
                    onInspectCreatorWork(profile, workUrl, selectedIds, activeFilter)
                }
            )
        } else if (info != null) {
            ParsedResultCard(
                info = info,
                options = parseState.options,
                mode = downloadMode,
                onSelectQuality = { opt -> onSelectQuality(info, opt) },
                onEnqueuePlaylist = onEnqueuePlaylist,
                onOpenExistingAsset = onOpenAsset,
                onOpenDouyinComments = { onOpenToolWithUrl("DOUYIN_COMMENTS", info.webpageUrl) }
            )
        } else {
            val pinnedKeys by AppSettings.pinnedTools.collectAsState()
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = tr("Quick Studio", "常用工坊"),
                        fontFamily = PaneloTheme.fonts.heading,
                        fontSize = 17.sp,
                        color = c.foreground
                    )
                    Text(
                        text = tr("All 18 tools →", "全部 18 项 →"),
                        fontFamily = PaneloTheme.fonts.sansMedium,
                        fontSize = 12.5.sp,
                        color = c.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onOpenToolsHub)
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                }

                if (pinnedKeys.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(pinnedKeys.toList().take(4)) { key ->
                            FilterChip(
                                selected = false,
                                onClick = { onOpenTool(key) },
                                label = {
                                    Text(
                                        when (key) {
                                            "DOUYIN_PROFILE" -> tr("Douyin Profile", "抖音主页下载")
                                            "DOUYIN_COMMENTS" -> tr("Douyin Comments", "抖音评论表情")
                                            "X_THREAD" -> tr("X Thread", "X 长推")
                                            "X_PROFILE" -> tr("X Profile", "X 主页")
                                            else -> key.replace('_', ' ')
                                        }
                                    )
                                }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BentoToolTile(
                        title = tr("Douyin Profile", "抖音主页全量下载"),
                        tag = "BATCH · LIVE",
                        subtitle = tr("Browse & pull creator works", "看全部作品并一键勾选下载"),
                        onClick = { onOpenTool("DOUYIN_PROFILE") },
                        iconContent = { SiteBrandMark(PlatformKind.DOUYIN, size = 16.dp) },
                        modifier = Modifier.weight(1f)
                    )
                    BentoToolTile(
                        title = tr("Douyin Comments", "抖音评论与表情"),
                        tag = "STICKER · CSV",
                        subtitle = tr("Comments, replies & stickers", "抓评论回复并点下表情包"),
                        onClick = { onOpenTool("DOUYIN_COMMENTS") },
                        iconContent = {
                            Icon(Icons.Outlined.Forum, contentDescription = null, tint = c.accent, modifier = Modifier.size(16.dp))
                        },
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BentoToolTile(
                        title = tr("Lossless Trim", "无损剪切转码"),
                        tag = "FFMPEG",
                        subtitle = tr("Cut by timestamp or to MP3", "按起止时间截取或转 MP3"),
                        onClick = { onOpenTool("CLIP_CUTTER") },
                        iconContent = {
                            Icon(Icons.Outlined.ContentCut, contentDescription = null, tint = c.foreground, modifier = Modifier.size(16.dp))
                        },
                        modifier = Modifier.weight(1f)
                    )
                    BentoToolTile(
                        title = tr("Sniff Browser", "嗅探浏览器"),
                        tag = "MSE · COOKIE",
                        subtitle = tr("Sign in for cookies / M3U8", "登录抓 Cookie / M3U8 流"),
                        onClick = { onOpenBrowser(null) },
                        iconContent = {
                            Icon(Icons.Outlined.Language, contentDescription = null, tint = c.accent, modifier = Modifier.size(16.dp))
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (recentTasks.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = tr("Recent Tasks", "最近任务"),
                            fontFamily = PaneloTheme.fonts.heading,
                            fontSize = 17.sp,
                            color = c.foreground
                        )
                        Text(
                            text = tr("View queue →", "查看队列 →"),
                            fontFamily = PaneloTheme.fonts.sansMedium,
                            fontSize = 12.5.sp,
                            color = c.mutedForeground,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(onClick = onOpenQueue)
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                    }

                    recentTasks.forEach { task ->
                        PaneloCard(
                            onClick = { onOpenTask(task) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(c.muted)
                                        .border(1.dp, c.border, RoundedCornerShape(8.dp))
                                ) {
                                    SiteBrandMark(PlatformDetector.detect(task.url), size = 15.dp)
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = task.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = c.foreground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${task.platformLabel} · ${task.qualityLabel}",
                                        fontFamily = PaneloTheme.fonts.monoRegular,
                                        fontSize = 11.sp,
                                        color = c.mutedForeground,
                                        maxLines = 1
                                    )
                                }
                                val (statusLabel, tone) = when (task.status) {
                                    TaskStatus.COMPLETED -> tr("Done", "已完成") to BadgeTone.SUCCESS
                                    TaskStatus.FAILED -> tr("Failed", "失败") to BadgeTone.DESTRUCTIVE
                                    TaskStatus.DOWNLOADING -> tr("Active", "下载中") to BadgeTone.ACCENT
                                    TaskStatus.QUEUED -> tr("Queued", "排队中") to BadgeTone.NEUTRAL
                                    TaskStatus.CANCELED -> tr("Canceled", "已取消") to BadgeTone.NEUTRAL
                                }
                                PaneloBadge(statusLabel, tone)
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun BentoToolTile(
    title: String,
    tag: String,
    subtitle: String,
    onClick: () -> Unit,
    iconContent: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = PaneloTheme.colors
    PaneloCard(
        onClick = onClick,
        contentPadding = PaddingValues(12.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(c.muted)
                    .border(1.dp, c.border, RoundedCornerShape(8.dp))
            ) {
                iconContent()
            }
            Text(
                text = tag,
                fontFamily = PaneloTheme.fonts.monoMedium,
                fontSize = 10.sp,
                letterSpacing = 0.4.sp,
                color = c.mutedForeground
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = c.foreground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = c.mutedForeground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CreatorProfileCard(
    profile: CreatorProfileUi,
    onLoadMore: () -> Unit,
    onLoadAll: () -> Unit,
    onStopLoadAll: () -> Unit,
    onEnqueueSelected: (List<CreatorWorkCard>) -> Unit,
    onOpenDouyinLogin: () -> Unit,
    onInspectWork: (String, Set<String>, String) -> Unit
) {
    val c = PaneloTheme.colors
    var filter by remember(profile.profileId, profile.activeFilter) { mutableStateOf(profile.activeFilter) } // all | video | note
    val selectedIds = remember(profile.profileId) {
        mutableStateListOf<String>().apply {
            val initial = profile.selectedWorkIds ?: profile.works.map { it.id }.toSet()
            addAll(profile.works.map { it.id }.filter { it in initial })
        }
    }
    var knownWorkIds by remember(profile.profileId) {
        mutableStateOf(profile.works.map { it.id }.toSet())
    }
    LaunchedEffect(profile.profileId, profile.works.size) {
        val newlyAdded = profile.works.map { it.id }.filter { it !in knownWorkIds }
        if (newlyAdded.isNotEmpty()) {
            selectedIds.addAll(newlyAdded)
            knownWorkIds = knownWorkIds + newlyAdded
        }
    }
    val filteredWorks = remember(profile.works, filter) {
        when (filter) {
            "video" -> profile.works.filter { !it.isNote }
            "note" -> profile.works.filter { it.isNote }
            else -> profile.works
        }
    }
    val visibleSelected = filteredWorks.filter { it.id in selectedIds }

    PaneloCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (!profile.avatarUrl.isNullOrBlank()) {
                AsyncImage(
                    model = profile.avatarUrl,
                    contentDescription = profile.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(c.muted)
                        .border(1.dp, c.border, CircleShape)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(profile.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    PaneloBadge(
                        if (profile.platform == PlatformKind.DOUYIN) tr("Douyin", "抖音主页") else "X",
                        BadgeTone.ACCENT
                    )
                }
                Text(
                    buildString {
                        append(profile.subtitle)
                        if (profile.followerCount > 0L) append(" · 粉丝 ${FormatOptions.formatCount(profile.followerCount)}")
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = c.mutedForeground
                )
            }
        }

        if (profile.bio.isNotBlank()) {
            Text(profile.bio, style = MaterialTheme.typography.bodySmall, color = c.mutedForeground, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }

        if (!profile.loadError.isNullOrBlank()) {
            PaneloCard(backgroundColor = c.destructiveBg, borderColor = c.destructiveBorder, contentPadding = PaddingValues(10.dp)) {
                Text(profile.loadError, style = MaterialTheme.typography.bodySmall, color = c.destructiveFg)
                if (profile.platform == PlatformKind.DOUYIN) {
                    Button(shape = RoundedCornerShape(8.dp), onClick = onOpenDouyinLogin, modifier = Modifier.fillMaxWidth()) {
                        Text(tr("Login Douyin to Load Works", "登录抖音并同步 Cookie"))
                    }
                }
            }
        }

        if (profile.works.isNotEmpty()) {
            PaneloHairline()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "all" to tr("All (${profile.works.size})", "全部 ${profile.works.size}"),
                        "video" to tr("Video", "视频"),
                        "note" to tr("Photo/Live", "图文实况")
                    ).forEach { (key, label) ->
                        FilterChip(selected = filter == key, onClick = { filter = key }, label = { Text(label, fontSize = 11.5.sp) })
                    }
                }
                TextButton(onClick = {
                    val allSelected = filteredWorks.isNotEmpty() && filteredWorks.all { it.id in selectedIds }
                    if (allSelected) {
                        selectedIds.removeAll(filteredWorks.map { it.id }.toSet())
                    } else {
                        filteredWorks.forEach { if (it.id !in selectedIds) selectedIds.add(it.id) }
                    }
                }) {
                    Text(
                        if (filteredWorks.isNotEmpty() && filteredWorks.all { it.id in selectedIds }) tr("None", "全不选")
                        else tr("All", "全选"),
                        fontSize = 12.sp
                    )
                }
            }

            Button(
                enabled = visibleSelected.isNotEmpty(),
                shape = RoundedCornerShape(10.dp),
                onClick = { onEnqueueSelected(visibleSelected) },
                modifier = Modifier.fillMaxWidth().height(44.dp)
            ) {
                Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text(tr("Download Selected (${visibleSelected.size})", "一键下载已选作品 (${visibleSelected.size})"))
            }

            val chunks = filteredWorks.chunked(2)
            chunks.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    row.forEach { work ->
                        val checked = work.id in selectedIds
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(c.muted)
                                .border(if (checked) 2.dp else 1.dp, if (checked) c.accent else c.border, RoundedCornerShape(8.dp))
                                .clickable {
                                    if (checked) selectedIds.remove(work.id) else selectedIds.add(work.id)
                                }
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(4f / 3f)
                                    .background(c.background)
                            ) {
                                if (!work.coverUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = work.coverUrl,
                                        contentDescription = work.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(4.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(if (checked) c.accent else Color.Black.copy(alpha = 0.58f))
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                ) {
                                    Text(if (checked) "✓" else " ", color = Color.White, fontSize = 10.sp)
                                }
                                val badge = when {
                                    work.isStory && work.hasLivePhoto -> "日常实况"
                                    work.isStory -> "日常"
                                    work.hasLivePhoto -> "实况 ${work.imageCount}P"
                                    work.isNote -> "图文 ${work.imageCount}P"
                                    work.durationSec > 0 -> FormatOptions.formatDuration(work.durationSec)
                                    else -> "视频"
                                }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(4.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color.Black.copy(alpha = 0.68f))
                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                ) {
                                    Text(badge, color = Color.White, fontSize = 9.5.sp)
                                }
                            }
                            Column(modifier = Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(work.title, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Text("♥ ${FormatOptions.formatCount(work.diggCount)}", style = MaterialTheme.typography.labelSmall, color = c.mutedForeground)
                                    Text(
                                        tr("Detail", "详情"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = c.accent,
                                        modifier = Modifier.clickable { onInspectWork(work.url, selectedIds.toSet(), filter) }
                                    )
                                }
                            }
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }

            if (profile.hasMore || profile.isLoadingAll) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    if (profile.isLoadingAll) {
                        OutlinedButton(shape = RoundedCornerShape(8.dp), onClick = onStopLoadAll, modifier = Modifier.fillMaxWidth()) {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(tr("Stop Loading (${profile.works.size})", "停止加载（已加载 ${profile.works.size}）"))
                        }
                    } else {
                        OutlinedButton(enabled = !profile.isLoadingMore, shape = RoundedCornerShape(8.dp), onClick = onLoadMore, modifier = Modifier.weight(1f)) {
                            Text(if (profile.isLoadingMore) tr("Loading…", "加载中…") else tr("Load More", "加载更多"))
                        }
                        Button(enabled = !profile.isLoadingMore, shape = RoundedCornerShape(8.dp), onClick = onLoadAll, modifier = Modifier.weight(1f)) {
                            Text(tr("Load All", "加载全部"))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ParsedResultCard(
    info: ParsedMedia,
    options: List<QualityOption>,
    mode: DownloadMode,
    onSelectQuality: (QualityOption) -> Unit,
    onEnqueuePlaylist: (List<PlaylistEntryItem>) -> Unit,
    onOpenExistingAsset: (MediaAsset) -> Unit,
    onOpenDouyinComments: () -> Unit = {}
) {
    val ctx = LocalContext.current
    val c = PaneloTheme.colors
    val lang = LocalAppLanguage.current
    var existingAsset by remember(info.webpageUrl) { mutableStateOf<MediaAsset?>(null) }
    LaunchedEffect(info.webpageUrl) {
        existingAsset = MediaLibraryRepository.findLiveAssetByUrl(ctx, info.webpageUrl)
    }
    val selectedImages = remember(info.webpageUrl, info.images.size) {
        mutableStateListOf<Int>().apply { addAll(info.images.map { it.index }) }
    }
    val selectedEntries = remember(info.webpageUrl, info.playlistEntries.size) {
        mutableStateListOf<String>().apply { addAll(info.playlistEntries.map { it.id }) }
    }

    val filteredOptions = remember(options, mode) {
        when (mode) {
            DownloadMode.AUTO -> options
            DownloadMode.VIDEO -> options.filter { !it.isAudioOnly && !it.isImageDownload }
            DownloadMode.IMAGES -> options.filter { it.isImageDownload }
            DownloadMode.AUDIO -> options.filter { it.isAudioOnly }
        }.ifEmpty { options }
    }

    PaneloCard {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            if (!info.thumbnail.isNullOrBlank()) {
                AsyncImage(
                    model = info.thumbnail,
                    contentDescription = "封面",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(116.dp)
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(c.muted)
                        .border(1.dp, c.border, RoundedCornerShape(8.dp))
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    PaneloBadge(info.platform.displayLabel(lang), BadgeTone.ACCENT)
                    if (info.isStory && info.livePhotoCount > 0) {
                        PaneloBadge(tr("Story Live", "日常实况"), BadgeTone.WARNING)
                    } else if (info.isStory && info.isNotePost) {
                        PaneloBadge(tr("Story Note", "日常图文"), BadgeTone.WARNING)
                    } else if (info.isStory) {
                        PaneloBadge(tr("Story", "日常视频"), BadgeTone.WARNING)
                    } else if (info.livePhotoCount > 0) {
                        PaneloBadge(tr("Live ${info.livePhotoCount}", "实况 ${info.livePhotoCount}"), BadgeTone.WARNING)
                    }
                    if (info.durationSec > 0) {
                        PaneloBadge(FormatOptions.formatDuration(info.durationSec), BadgeTone.NEUTRAL)
                    }
                }
                if (info.platform == PlatformKind.DOUYIN) {
                    Text(
                        text = tr("Collect comments →", "采集评论与表情包 →"),
                        style = MaterialTheme.typography.labelMedium,
                        color = c.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable(onClick = onOpenDouyinComments)
                            .padding(vertical = 2.dp)
                    )
                }
                Text(
                    text = info.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!info.uploader.isNullOrBlank()) {
                    Text(
                        text = info.uploader,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.mutedForeground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (info.dislikeInfo != null || info.sponsorSegmentsCount > 0) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                info.dislikeInfo?.let { ryd ->
                    PaneloBadge(
                        tr(
                            "Likes ${FormatOptions.formatCount(ryd.likes)} · Dislikes ${FormatOptions.formatCount(ryd.dislikes)}",
                            "赞 ${FormatOptions.formatCount(ryd.likes)} · 踩 ${FormatOptions.formatCount(ryd.dislikes)}"
                        ),
                        BadgeTone.NEUTRAL
                    )
                }
                if (info.sponsorSegmentsCount > 0) {
                    PaneloBadge(
                        tr("SponsorBlock ${info.sponsorSegmentsCount}", "SponsorBlock ${info.sponsorSegmentsCount} 段"),
                        BadgeTone.WARNING
                    )
                }
            }
        }

        if (info.playlistEntries.isNotEmpty()) {
            PaneloHairline()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    tr("Playlist (${info.playlistEntries.size} items)", "合集 / 播放列表 (${info.playlistEntries.size} 集)"),
                    style = MaterialTheme.typography.titleSmall
                )
                TextButton(onClick = {
                    if (selectedEntries.size == info.playlistEntries.size) selectedEntries.clear()
                    else {
                        selectedEntries.clear()
                        selectedEntries.addAll(info.playlistEntries.map { it.id })
                    }
                }) { Text(if (selectedEntries.size == info.playlistEntries.size) tr("Clear All", "全不选") else tr("Select All", "全选")) }
            }
            info.playlistEntries.take(30).forEach { entry ->
                val checked = entry.id in selectedEntries
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            if (checked) selectedEntries.remove(entry.id) else selectedEntries.add(entry.id)
                        }
                        .padding(vertical = 2.dp)
                ) {
                    Checkbox(checked = checked, onCheckedChange = {
                        if (checked) selectedEntries.remove(entry.id) else selectedEntries.add(entry.id)
                    })
                    Text(entry.title, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (entry.durationSec > 0) {
                        Text(FormatOptions.formatDuration(entry.durationSec), style = MaterialTheme.typography.labelSmall, color = c.mutedForeground)
                    }
                }
            }
            Button(
                enabled = selectedEntries.isNotEmpty(),
                shape = RoundedCornerShape(8.dp),
                onClick = {
                    val chosen = info.playlistEntries.filter { it.id in selectedEntries }
                    onEnqueuePlaylist(chosen)
                },
                modifier = Modifier.fillMaxWidth().height(42.dp)
            ) { Text(tr("Enqueue Selected (${selectedEntries.size})", "批量加入队列 (${selectedEntries.size} 集)")) }
        }

        if (options.isNotEmpty()) {
            PaneloHairline()
            existingAsset?.let { found ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(c.successBg)
                        .border(1.dp, c.successBorder, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = c.successFg,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = tr("Already downloaded", "已下载过该作品"),
                            style = MaterialTheme.typography.labelLarge,
                            color = c.successFg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(
                        onClick = { onOpenExistingAsset(found) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Text(tr("Open", "直接打开"), color = c.successFg, fontSize = 12.5.sp)
                    }
                }
            }
            val availableModes = remember(options) {
                buildList {
                    if (options.any { !it.isAudioOnly && !it.isImageDownload }) add(DownloadMode.VIDEO)
                    if (options.any { it.isImageDownload }) add(DownloadMode.IMAGES)
                    if (options.any { it.isAudioOnly }) add(DownloadMode.AUDIO)
                }.ifEmpty { listOf(DownloadMode.AUTO) }
            }
            var cardMode by remember(info.webpageUrl, mode, availableModes) {
                val initial = when {
                    mode != DownloadMode.AUTO && mode in availableModes -> mode
                    DownloadMode.VIDEO in availableModes -> DownloadMode.VIDEO
                    else -> availableModes.first()
                }
                mutableStateOf(initial)
            }
            val modeOptions = remember(options, cardMode) {
                when (cardMode) {
                    DownloadMode.VIDEO -> options.filter { !it.isAudioOnly && !it.isImageDownload }
                    DownloadMode.IMAGES -> options.filter { it.isImageDownload }
                    DownloadMode.AUDIO -> options.filter { it.isAudioOnly }
                    DownloadMode.AUTO -> options
                }.ifEmpty { options }
            }
            var selectedOptId by remember(info.webpageUrl, cardMode, modeOptions) {
                val preferred = modeOptions.firstOrNull { it.label.contains("1080") }
                    ?: modeOptions.firstOrNull()
                mutableStateOf(preferred?.id.orEmpty())
            }
            val chosenOption = modeOptions.firstOrNull { it.id == selectedOptId } ?: modeOptions.first()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (availableModes.size > 1) {
                    PaneloDropdownBox(
                        options = availableModes.map { Triple(it, it.displayLabel(lang), null as String?) },
                        selected = cardMode,
                        onSelect = { cardMode = it },
                        modifier = Modifier.weight(0.38f)
                    )
                }
                PaneloDropdownBox(
                    options = modeOptions.map { opt ->
                        Triple(opt.id, opt.label, opt.subtitle.takeIf { it.isNotBlank() })
                    },
                    selected = chosenOption.id,
                    onSelect = { selectedOptId = it },
                    modifier = Modifier.weight(if (availableModes.size > 1) 0.62f else 1f)
                )
            }

            Button(
                onClick = { onSelectQuality(chosenOption) },
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = c.primary,
                    contentColor = c.onPrimary
                ),
                modifier = Modifier.fillMaxWidth().height(44.dp)
            ) {
                Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = tr("Download · ${chosenOption.label}", "立即下载 · ${chosenOption.label}"),
                    fontFamily = PaneloTheme.fonts.sansSemiBold,
                    fontSize = 13.5.sp
                )
            }
        }

        if (info.images.isNotEmpty()) {
            PaneloHairline()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    tr("Pick Images (${selectedImages.size}/${info.images.size})", "图集挑图 (${selectedImages.size}/${info.images.size} 张)"),
                    style = MaterialTheme.typography.titleSmall
                )
                TextButton(onClick = {
                    if (selectedImages.size == info.images.size) selectedImages.clear()
                    else {
                        selectedImages.clear()
                        selectedImages.addAll(info.images.map { it.index })
                    }
                }) { Text(if (selectedImages.size == info.images.size) tr("Clear All", "全不选") else tr("Select All", "全选")) }
            }
            val chunks = info.images.chunked(3)
            chunks.forEach { rowItems ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    rowItems.forEach { img ->
                        val picked = img.index in selectedImages
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .border(
                                    width = if (picked) 2.dp else 1.dp,
                                    color = if (picked) c.accent else c.border,
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable {
                                    if (picked) selectedImages.remove(img.index) else selectedImages.add(img.index)
                                }
                        ) {
                            AsyncImage(
                                model = img.url,
                                contentDescription = "#${img.index}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(4.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (picked) c.accent else Color.Black.copy(alpha = 0.55f))
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    "#${img.index}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White
                                )
                            }
                            if (!img.liveVideoUrl.isNullOrBlank()) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(4.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(c.accent)
                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                ) {
                                    Text("LIVE", style = MaterialTheme.typography.labelSmall, color = Color.White, fontSize = 9.sp)
                                }
                            }
                        }
                    }
                    repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            val pickedItems = info.images.filter { it.index in selectedImages }
            val pickedLiveCount = pickedItems.count { !it.liveVideoUrl.isNullOrBlank() }
            if (pickedLiveCount > 0) {
                Button(
                    enabled = pickedItems.isNotEmpty(),
                    shape = RoundedCornerShape(8.dp),
                    onClick = {
                        onSelectQuality(
                            QualityOption(
                                id = "picked_live_bundle",
                                label = AppStrings.tr(
                                    "Live Bundle (${pickedItems.size}P + ${pickedLiveCount} Live)",
                                    "实况双轨（${pickedItems.size} 原图 + ${pickedLiveCount} 动图）"
                                ),
                                subtitle = AppStrings.tr("Static images + _live.mp4 clips", "静态无水印原图 + 对应动态小视频"),
                                formatSelector = "direct:live_bundle",
                                isAudioOnly = false,
                                estimatedBytes = null,
                                directUrls = FormatOptions.buildLiveBundleUrls(pickedItems),
                                isImageDownload = false
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth().height(42.dp)
                ) {
                    Text(tr("Download Live Photos (${pickedItems.size}P + $pickedLiveCount Live)", "下载已选实况（${pickedItems.size} 图 + $pickedLiveCount 动图）"))
                }
                OutlinedButton(
                    enabled = pickedItems.isNotEmpty(),
                    shape = RoundedCornerShape(8.dp),
                    onClick = {
                        val chosenUrls = pickedItems.map { it.url }
                        onSelectQuality(
                            QualityOption(
                                id = "picked_images",
                                label = AppStrings.tr("Selected Images (${chosenUrls.size})", "已选原图 (${chosenUrls.size} 张)"),
                                subtitle = AppStrings.tr("Save to Pictures/JoelVDL", "保存至相册 Pictures/JoelVDL"),
                                formatSelector = "direct:images",
                                isAudioOnly = false,
                                estimatedBytes = null,
                                directUrls = chosenUrls,
                                isImageDownload = true
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth().height(40.dp)
                ) { Text(tr("Static Images Only (${pickedItems.size})", "仅下载已选静态原图 (${pickedItems.size} 张)")) }
            } else {
                Button(
                    enabled = selectedImages.isNotEmpty(),
                    shape = RoundedCornerShape(8.dp),
                    onClick = {
                        val chosenUrls = pickedItems.map { it.url }
                        onSelectQuality(
                            QualityOption(
                                id = "picked_images",
                                label = AppStrings.tr("Selected Images (${chosenUrls.size})", "已选原图 (${chosenUrls.size} 张)"),
                                subtitle = AppStrings.tr("Save to Pictures/JoelVDL", "保存至相册 Pictures/JoelVDL"),
                                formatSelector = "direct:images",
                                isAudioOnly = false,
                                estimatedBytes = null,
                                directUrls = chosenUrls,
                                isImageDownload = true
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth().height(42.dp)
                ) { Text(tr("Download ${selectedImages.size} Original Images", "下载已选 ${selectedImages.size} 张无水印原图")) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueTab(
    tasks: List<DownloadTask>,
    onCancelTask: (String) -> Unit,
    onRemoveTask: (String) -> Unit,
    onClearFinished: () -> Unit,
    onRetryTask: (DownloadTask, String) -> Unit,
    onRetryAllFailed: () -> Unit,
    onOpenTask: (DownloadTask) -> Unit,
    onShareTask: (DownloadTask) -> Unit
) {
    val c = PaneloTheme.colors
    var filter by remember { mutableStateOf(QueueFilter.ALL) }
    var inspectingTask by remember { mutableStateOf<DownloadTask?>(null) }

    val filtered = remember(tasks, filter) {
        tasks.filter { t ->
            when (filter) {
                QueueFilter.ALL -> true
                QueueFilter.ACTIVE -> t.status == TaskStatus.QUEUED || t.status == TaskStatus.DOWNLOADING
                QueueFilter.DONE -> t.status == TaskStatus.COMPLETED
                QueueFilter.FAILED -> t.status == TaskStatus.FAILED || t.status == TaskStatus.CANCELED
            }
        }
    }

    val hasFailed = tasks.any { it.status == TaskStatus.FAILED }
    val hasFinished = tasks.any { it.status == TaskStatus.COMPLETED || it.status == TaskStatus.FAILED || it.status == TaskStatus.CANCELED }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(QueueFilter.entries) { f ->
                    FilterChip(
                        selected = filter == f,
                        onClick = { filter = f },
                        label = { Text(f.title(), maxLines = 1) }
                    )
                }
            }
            if (hasFailed) {
                TextButton(onClick = onRetryAllFailed) { Text(tr("Retry Failed", "重试失败")) }
            }
            if (hasFinished) {
                TextButton(onClick = onClearFinished) { Text(tr("Clear Done", "清已结束")) }
            }
        }

        if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(tr("No matching download tasks", "暂无符合条件的下载任务"), style = MaterialTheme.typography.bodyMedium, color = c.mutedForeground)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered, key = { it.id }) { task ->
                    PaneloCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = task.title,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            PaneloBadge(task.qualityLabel, BadgeTone.NEUTRAL)
                        }

                        if (task.status == TaskStatus.QUEUED || task.status == TaskStatus.DOWNLOADING) {
                            LinearProgressIndicator(
                                progress = { (task.progress / 100f).coerceIn(0f, 1f) },
                                color = c.accent,
                                trackColor = c.muted,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(3.dp))
                            )
                        }

                        Text(
                            text = task.statusDetail,
                            style = MaterialTheme.typography.bodySmall,
                            color = when (task.status) {
                                TaskStatus.FAILED -> c.destructiveFg
                                TaskStatus.COMPLETED -> c.successFg
                                else -> c.mutedForeground
                            }
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { inspectingTask = task }) {
                                Icon(Icons.Outlined.Terminal, contentDescription = tr("Command & Logs", "命令与日志"), tint = c.mutedForeground, modifier = Modifier.size(18.dp))
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                when (task.status) {
                                    TaskStatus.QUEUED, TaskStatus.DOWNLOADING -> {
                                        OutlinedButton(shape = RoundedCornerShape(8.dp), onClick = { onCancelTask(task.id) }) { Text(tr("Cancel", "取消")) }
                                    }
                                    TaskStatus.FAILED, TaskStatus.CANCELED -> {
                                        Button(shape = RoundedCornerShape(8.dp), onClick = { onRetryTask(task, task.customExtraArgs) }) {
                                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(tr("Retry", "重试"))
                                        }
                                    }
                                    TaskStatus.COMPLETED -> {
                                        OutlinedButton(shape = RoundedCornerShape(8.dp), onClick = { onShareTask(task) }) {
                                            Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(tr("Share", "分享"))
                                        }
                                        Button(shape = RoundedCornerShape(8.dp), onClick = { onOpenTask(task) }) {
                                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(tr("Open", "打开"))
                                        }
                                    }
                                }
                                val running = task.status == TaskStatus.QUEUED || task.status == TaskStatus.DOWNLOADING
                                if (!running) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(c.muted)
                                            .border(1.dp, c.border, RoundedCornerShape(8.dp))
                                            .clickable { onRemoveTask(task.id) }
                                    ) {
                                        Icon(
                                            Icons.Outlined.DeleteOutline,
                                            contentDescription = tr("Remove", "移除"),
                                            tint = c.destructiveFg,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    inspectingTask?.let { task ->
        var extraArgs by remember(task.id) { mutableStateOf(task.customExtraArgs) }
        ModalBottomSheet(onDismissRequest = { inspectingTask = null }, containerColor = c.card) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 28.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(tr("Command & Logs", "命令审查与日志"), style = MaterialTheme.typography.titleMedium)
                PaneloCard(backgroundColor = c.muted, contentPadding = PaddingValues(10.dp)) {
                    Text(
                        text = task.executedCommand.ifBlank { task.url },
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                }
                if (task.logTail.isNotBlank()) {
                    Text(tr("Recent Output", "最近输出日志"), style = MaterialTheme.typography.labelLarge)
                    PaneloCard(backgroundColor = c.muted, contentPadding = PaddingValues(10.dp)) {
                        Text(task.logTail.takeLast(900), style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                    }
                }
                OutlinedTextField(
                    value = extraArgs,
                    onValueChange = { extraArgs = it },
                    label = { Text(tr("Custom yt-dlp flags (e.g. --force-ipv4)", "自定义额外 yt-dlp 参数（如 --force-ipv4）")) },
                    singleLine = true,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    shape = RoundedCornerShape(8.dp),
                    onClick = {
                        inspectingTask = null
                        onRetryTask(task, extraArgs)
                    },
                    modifier = Modifier.fillMaxWidth().height(42.dp)
                ) { Text(tr("Retry with Custom Flags", "带参数重新下载")) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryTab(
    assets: List<MediaAsset>,
    onOpenAsset: (MediaAsset) -> Unit,
    onShareAsset: (MediaAsset) -> Unit,
    onSendToNote: (MediaAsset) -> Unit,
    onDeleteAsset: (MediaAsset, Boolean) -> Unit,
    onDeleteAssets: (List<MediaAsset>, Boolean) -> Unit,
    onOpenInStudio: (String, Uri?) -> Unit
) {
    val ctx = LocalContext.current
    val c = PaneloTheme.colors
    val lang = LocalAppLanguage.current
    var search by remember { mutableStateOf("") }
    var kindFilter by remember { mutableStateOf<AssetKind?>(null) }
    var pendingDelete by remember { mutableStateOf<MediaAsset?>(null) }
    var pendingBatchDelete by remember { mutableStateOf<List<MediaAsset>?>(null) }
    var previewingAsset by remember { mutableStateOf<MediaAsset?>(null) }
    var selectionMode by remember { mutableStateOf(false) }
    val selectedIds = remember { mutableStateListOf<String>() }
    val dateFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    LaunchedEffect(Unit) {
        MediaLibraryRepository.pruneMissingAssets(ctx)
    }

    val filtered = remember(assets, search, kindFilter) {
        val q = search.trim().lowercase()
        assets.filter { a ->
            val kindOk = kindFilter == null || a.kind == kindFilter
            val qOk = q.isEmpty() || a.title.lowercase().contains(q) || a.platform.lowercase().contains(q)
            kindOk && qOk
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            placeholder = { Text(tr("Search downloaded videos, audio, or images...", "搜索已下载的视频、音频或图片...")) },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            LazyRow(
                contentPadding = PaddingValues(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                item {
                    FilterChip(selected = kindFilter == null, onClick = { kindFilter = null }, label = { Text(tr("All (${assets.size})", "全部 (${assets.size})")) })
                }
                items(AssetKind.entries) { k ->
                    FilterChip(selected = kindFilter == k, onClick = { kindFilter = k }, label = { Text(k.displayLabel(lang)) })
                }
            }
            if (filtered.isNotEmpty()) {
                TextButton(
                    onClick = {
                        selectionMode = !selectionMode
                        if (!selectionMode) selectedIds.clear()
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(if (selectionMode) tr("Done", "完成") else tr("Select", "多选"))
                }
            }
        }

        if (selectionMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(c.card)
                    .border(1.dp, c.border, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = tr("Selected ${selectedIds.size}", "已选 ${selectedIds.size} 项"),
                    style = MaterialTheme.typography.labelLarge,
                    color = c.foreground
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = {
                            if (selectedIds.size == filtered.size) {
                                selectedIds.clear()
                            } else {
                                selectedIds.clear()
                                selectedIds.addAll(filtered.map { it.id })
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(if (selectedIds.size == filtered.size) tr("None", "全不选") else tr("All", "全选"))
                    }
                    Button(
                        enabled = selectedIds.isNotEmpty(),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = c.destructiveFg, contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        onClick = {
                            val chosen = filtered.filter { it.id in selectedIds }
                            if (chosen.isNotEmpty()) pendingBatchDelete = chosen
                        },
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text(tr("Delete (${selectedIds.size})", "删除 (${selectedIds.size})"), fontSize = 12.sp)
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(tr("Library is empty", "媒体库暂无记录"), style = MaterialTheme.typography.bodyMedium, color = c.mutedForeground)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered, key = { it.id }) { asset ->
                    val isSelected = asset.id in selectedIds
                    PaneloCard(
                        borderColor = if (selectionMode && isSelected) c.accent else c.border,
                        modifier = Modifier.combinedClickable(
                            onClick = {
                                if (selectionMode) {
                                    if (isSelected) selectedIds.remove(asset.id) else selectedIds.add(asset.id)
                                } else {
                                    previewingAsset = asset
                                }
                            },
                            onLongClick = {
                                if (!selectionMode) {
                                    selectionMode = true
                                    selectedIds.clear()
                                    selectedIds.add(asset.id)
                                }
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            if (selectionMode) {
                                Checkbox(
                                    checked = isSelected,
                                    onCheckedChange = {
                                        if (isSelected) selectedIds.remove(asset.id) else selectedIds.add(asset.id)
                                    },
                                    modifier = Modifier.align(Alignment.CenterVertically)
                                )
                            }
                            MediaThumbWindow(
                                asset = asset,
                                onClick = {
                                    if (selectionMode) {
                                        if (isSelected) selectedIds.remove(asset.id) else selectedIds.add(asset.id)
                                    } else {
                                        previewingAsset = asset
                                    }
                                }
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    PaneloBadge(
                                        if (asset.itemCount > 1) tr("${asset.itemCount} Photos", "${asset.itemCount} 张图集")
                                        else asset.kind.displayLabel(lang),
                                        BadgeTone.ACCENT
                                    )
                                    PaneloBadge(asset.platform, BadgeTone.NEUTRAL)
                                }
                                Text(
                                    text = asset.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = buildString {
                                        if (asset.sizeBytes > 0) append("${FormatOptions.formatBytes(asset.sizeBytes)} · ")
                                        append(dateFmt.format(Date(asset.createdAtMs)))
                                    },
                                    fontFamily = PaneloTheme.fonts.monoRegular,
                                    fontSize = 11.sp,
                                    color = c.mutedForeground
                                )
                            }
                        }

                        if (!selectionMode) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if ((asset.kind == AssetKind.AUDIO || asset.kind == AssetKind.VIDEO) && asset.uri != null) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(c.muted)
                                                .border(1.dp, c.border, RoundedCornerShape(8.dp))
                                                .clickable { onOpenInStudio("CLIP_CUTTER", asset.uri) }
                                        ) {
                                            Icon(
                                                Icons.Outlined.ContentCut,
                                                contentDescription = tr("Trim Clip", "剪切"),
                                                tint = c.foreground,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                        OutlinedButton(
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp),
                                            onClick = { onSendToNote(asset) },
                                            modifier = Modifier.height(34.dp)
                                        ) {
                                            Icon(Icons.Outlined.EditNote, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(3.dp))
                                            Text(tr("Note", "笔记"), fontSize = 12.sp)
                                        }
                                    }
                                    OutlinedButton(
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        onClick = { onShareAsset(asset) },
                                        modifier = Modifier.height(34.dp)
                                    ) { Text(tr("Share", "分享"), fontSize = 12.sp) }
                                    Button(
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 4.dp),
                                        onClick = { onOpenAsset(asset) },
                                        modifier = Modifier.height(34.dp)
                                    ) { Text(tr("Open", "打开"), fontSize = 12.sp) }
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(c.muted)
                                            .border(1.dp, c.border, RoundedCornerShape(8.dp))
                                            .clickable { pendingDelete = asset }
                                    ) {
                                        Icon(
                                            Icons.Outlined.DeleteOutline,
                                            contentDescription = tr("Delete", "删除"),
                                            tint = c.destructiveFg,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    previewingAsset?.let { asset ->
        MediaQuickPreviewDialog(
            asset = asset,
            onDismiss = { previewingAsset = null },
            onOpenExternal = { onOpenAsset(asset) },
            onShare = { onShareAsset(asset) },
            onTrim = if ((asset.kind == AssetKind.VIDEO || asset.kind == AssetKind.AUDIO) && asset.uri != null) {
                { onOpenInStudio("CLIP_CUTTER", asset.uri) }
            } else null,
            onConvert = if ((asset.kind == AssetKind.VIDEO || asset.kind == AssetKind.AUDIO) && asset.uri != null) {
                { onOpenInStudio("CONVERT", asset.uri) }
            } else null
        )
    }

    pendingBatchDelete?.let { targets ->
        AlertDialog(
            onDismissRequest = { pendingBatchDelete = null },
            title = { Text(tr("Remove ${targets.size} Items", "批量移除 ${targets.size} 项素材")) },
            text = {
                Text(
                    tr(
                        "Remove only library entries, or permanently delete all ${targets.size} selected items from phone storage.",
                        "选择仅移除媒体库记录，或同时从手机存储彻底删除所选 ${targets.size} 项文件。"
                    )
                )
            },
            confirmButton = {
                Button(onClick = {
                    onDeleteAssets(targets, true)
                    pendingBatchDelete = null
                    selectedIds.clear()
                    selectionMode = false
                }) { Text(tr("Delete Files", "彻底删除文件")) }
            },
            dismissButton = {
                TextButton(onClick = {
                    onDeleteAssets(targets, false)
                    pendingBatchDelete = null
                    selectedIds.clear()
                    selectionMode = false
                }) { Text(tr("Entries Only", "仅移除记录")) }
            }
        )
    }

    pendingDelete?.let { asset ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(tr("Remove Media", "移除素材")) },
            text = {
                Text(
                    tr(
                        "Remove only the library entry, or permanently delete \"${asset.displayName}\" from storage.",
                        "选择仅从媒体库移除记录，或同时从手机存储中删除「${asset.displayName}」。"
                    )
                )
            },
            confirmButton = {
                Button(onClick = {
                    onDeleteAsset(asset, true)
                    pendingDelete = null
                }) { Text(tr("Delete File", "彻底删除文件")) }
            },
            dismissButton = {
                TextButton(onClick = {
                    onDeleteAsset(asset, false)
                    pendingDelete = null
                }) { Text(tr("Remove Entry Only", "仅移除记录")) }
            }
        )
    }
}
