package com.joel.videodl.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Cookie
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.joel.videodl.AppSettings
import com.joel.videodl.AppStrings
import com.joel.videodl.AppUpdateState
import com.joel.videodl.BuildConfig
import com.joel.videodl.CookieStore
import com.joel.videodl.FormatOptions
import com.joel.videodl.ReleaseUpdateInfo
import com.joel.videodl.SiteCookieSession
import com.joel.videodl.tr
import com.joel.videodl.ui.theme.BadgeTone
import com.joel.videodl.ui.theme.PaneloBadge
import com.joel.videodl.ui.theme.PaneloCard
import com.joel.videodl.ui.theme.PaneloDropdownBox
import com.joel.videodl.ui.theme.PaneloHairline
import com.joel.videodl.ui.theme.PaneloSegmentedBar
import com.joel.videodl.ui.theme.PaneloTheme
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsAndCookiesScreen(
    onBack: () -> Unit,
    onOpenLoginBrowser: (String) -> Unit,
    appUpdateState: AppUpdateState,
    autoCheckUpdate: Boolean,
    onAutoCheckUpdateChange: (Boolean) -> Unit,
    onCheckAppUpdate: () -> Unit,
    onDownloadAppUpdate: (ReleaseUpdateInfo) -> Unit,
    onInstallAppUpdate: (File) -> Unit,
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
    onCopyFirefoxScript: () -> Unit
) {
    val ctx = LocalContext.current
    val c = PaneloTheme.colors
    var refreshTick by remember { mutableIntStateOf(0) }
    val sessions: List<SiteCookieSession> = remember(refreshTick) {
        CookieStore.listSessions(ctx)
    }

    var importDomain by remember { mutableStateOf("x.com") }
    var importCookieText by remember { mutableStateOf("") }

    Scaffold(
        containerColor = c.background,
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = c.background,
                        titleContentColor = c.foreground
                    ),
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr("Back", "返回"))
                        }
                    },
                    title = {
                        Text(
                            tr("Settings", "设置"),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                )
                PaneloHairline()
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1st Card: App Update (GitHub Releases)
            PaneloCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Outlined.SystemUpdate, contentDescription = null, tint = c.accent, modifier = Modifier.size(18.dp))
                        Text(tr("App Update", "应用更新"), style = MaterialTheme.typography.titleMedium)
                    }
                    PaneloBadge("v${BuildConfig.VERSION_NAME}", BadgeTone.ACCENT)
                }

                Text(
                    text = "GitHub · ${AppSettings.DEFAULT_GITHUB_REPO}",
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    color = c.mutedForeground
                )

                SettingToggleRow(
                    tr("Auto-check on launch", "启动时自动检查 GitHub 更新"),
                    tr("Notify when a newer APK is published to GitHub Releases", "有新版本推送到 GitHub 后自动提醒一键安装"),
                    autoCheckUpdate,
                    onAutoCheckUpdateChange
                )

                when (appUpdateState) {
                    is AppUpdateState.Checking -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = c.accent)
                            Text(tr("Checking GitHub Releases...", "正在检查 GitHub 最新版本..."), style = MaterialTheme.typography.bodySmall, color = c.mutedForeground)
                        }
                    }
                    is AppUpdateState.UpToDate -> {
                        Text(
                            text = tr("Up to date (v${appUpdateState.currentVersion})", "已是最新版本 (v${appUpdateState.currentVersion})"),
                            style = MaterialTheme.typography.bodySmall,
                            color = c.successFg
                        )
                    }
                    is AppUpdateState.Available -> {
                        PaneloCard(
                            backgroundColor = c.accentSoftBg,
                            borderColor = c.accentSoftBorder,
                            contentPadding = PaddingValues(10.dp)
                        ) {
                            Text(
                                text = tr("New version ${appUpdateState.info.tagName}", "发现新版本 ${appUpdateState.info.tagName}") +
                                    if (appUpdateState.info.apkSizeBytes > 0) " · ${FormatOptions.formatBytes(appUpdateState.info.apkSizeBytes)}" else "",
                                style = MaterialTheme.typography.titleSmall,
                                color = c.accentSoftFg
                            )
                            if (appUpdateState.info.notes.isNotBlank()) {
                                Text(
                                    text = appUpdateState.info.notes.take(220),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.accentSoftFg.copy(alpha = 0.88f),
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Button(
                                shape = RoundedCornerShape(8.dp),
                                onClick = { onDownloadAppUpdate(appUpdateState.info) },
                                modifier = Modifier.fillMaxWidth().height(40.dp)
                            ) {
                                Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(tr("Download & Update ${appUpdateState.info.tagName}", "下载并覆盖更新 ${appUpdateState.info.tagName}"))
                            }
                        }
                    }
                    is AppUpdateState.Downloading -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = tr(
                                    "Downloading ${appUpdateState.info.tagName}: ${appUpdateState.percent}% (${FormatOptions.formatBytes(appUpdateState.downloadedBytes)} / ${FormatOptions.formatBytes(appUpdateState.totalBytes)})",
                                    "正在下载 ${appUpdateState.info.tagName}：${appUpdateState.percent}% (${FormatOptions.formatBytes(appUpdateState.downloadedBytes)} / ${FormatOptions.formatBytes(appUpdateState.totalBytes)})"
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = c.accent
                            )
                            LinearProgressIndicator(
                                progress = { (appUpdateState.percent / 100f).coerceIn(0f, 1f) },
                                color = c.accent,
                                trackColor = c.muted,
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp))
                            )
                        }
                    }
                    is AppUpdateState.ReadyToInstall -> {
                        Button(
                            shape = RoundedCornerShape(8.dp),
                            onClick = { onInstallAppUpdate(appUpdateState.apkFile) },
                            modifier = Modifier.fillMaxWidth().height(42.dp)
                        ) {
                            Icon(Icons.Outlined.SystemUpdate, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Install ${appUpdateState.info.tagName} Now", "立即安装 ${appUpdateState.info.tagName}"))
                        }
                    }
                    is AppUpdateState.Error -> {
                        Text(
                            text = appUpdateState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.destructiveFg
                        )
                    }
                    AppUpdateState.Idle -> Unit
                }

                if (appUpdateState !is AppUpdateState.Downloading && appUpdateState !is AppUpdateState.Available && appUpdateState !is AppUpdateState.ReadyToInstall) {
                    Button(
                        enabled = appUpdateState !is AppUpdateState.Checking,
                        shape = RoundedCornerShape(8.dp),
                        onClick = onCheckAppUpdate,
                        modifier = Modifier.fillMaxWidth().height(42.dp)
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("Check for Updates", "检查 GitHub 更新"))
                    }
                } else if (appUpdateState is AppUpdateState.Available || appUpdateState is AppUpdateState.ReadyToInstall) {
                    OutlinedButton(
                        shape = RoundedCornerShape(8.dp),
                        onClick = onCheckAppUpdate,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(tr("Re-check GitHub", "重新检查更新")) }
                }
            }

            // 2nd Card: Appearance (Language & Theme only; font locked to Minimal Sans)
            PaneloCard {
                Text(tr("Appearance", "外观"), style = MaterialTheme.typography.titleSmall)
                Text(tr("Language", "界面语言"), style = MaterialTheme.typography.labelMedium, color = c.mutedForeground)
                PaneloSegmentedBar(
                    options = listOf("en" to "English", "zh" to "简体中文"),
                    selected = language,
                    onSelect = onLanguageChange
                )
                Text(tr("Theme", "外观主题"), style = MaterialTheme.typography.labelMedium, color = c.mutedForeground)
                PaneloSegmentedBar(
                    options = listOf(
                        "system" to tr("System", "跟随系统"),
                        "light" to tr("Light", "浅色"),
                        "dark" to tr("Dark", "深色")
                    ),
                    selected = themeMode,
                    onSelect = onThemeModeChange
                )
            }

            // 3rd Card: Downloads & Default Formats (Dropdown Selectors)
            PaneloCard {
                Text(tr("Downloads & Default Formats", "下载与默认格式"), style = MaterialTheme.typography.titleSmall)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(tr("Quick Quality", "快捷画质"), style = MaterialTheme.typography.labelMedium, color = c.mutedForeground)
                        PaneloDropdownBox(
                            options = listOf(
                                Triple("best", tr("Best", "最佳"), tr("Highest available", "自动最高清")),
                                Triple("1080", "1080P", "Full HD MP4"),
                                Triple("720", "720P", "HD MP4"),
                                Triple("480", "480P", "SD MP4"),
                                Triple("mp3", tr("Audio", "仅音频"), audioFormat.uppercase())
                            ),
                            selected = quickQuality,
                            onSelect = onQuickQualityChange
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(tr("Threads", "并行线程"), style = MaterialTheme.typography.labelMedium, color = c.mutedForeground)
                        PaneloDropdownBox(
                            options = listOf(1, 4, 8, 16).map { n ->
                                Triple(n, tr("${n}x", "${n} 线程"), null as String?)
                            },
                            selected = threads,
                            onSelect = onThreadsChange
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(tr("Audio Format", "音频格式"), style = MaterialTheme.typography.labelMedium, color = c.mutedForeground)
                        PaneloDropdownBox(
                            options = listOf("mp3", "m4a", "opus", "flac", "wav").map { fmt ->
                                Triple(fmt, fmt.uppercase(), null as String?)
                            },
                            selected = audioFormat,
                            onSelect = onAudioFormatChange
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(tr("Subtitles", "字幕策略"), style = MaterialTheme.typography.labelMedium, color = c.mutedForeground)
                        PaneloDropdownBox(
                            options = listOf(
                                Triple("none", tr("Off", "不下载"), null),
                                Triple("srt", tr("External SRT", "外挂 SRT"), null),
                                Triple("embed", tr("Embed", "内嵌字幕"), null)
                            ),
                            selected = subtitleMode,
                            onSelect = onSubtitleModeChange
                        )
                    }
                }

                SettingToggleRow(
                    tr("aria2c Multi-Connection", "aria2c 多连接加速"),
                    tr("Segmented acceleration for direct links", "直链分段并发"),
                    useAria2c,
                    onUseAria2cChange
                )
                SettingToggleRow(
                    tr("Prefer H.264 Codec", "强制 H.264 编码"),
                    tr("Best compatibility with editors & players", "兼容老设备或剪辑软件"),
                    forceH264,
                    onForceH264Change
                )
                SettingToggleRow(
                    tr("Embed Metadata", "嵌入封面与元数据"),
                    tr("Write title & author tags into output", "自动写入标题、作者与专辑图"),
                    embedMetadata,
                    onEmbedMetadataChange
                )
                SettingToggleRow(
                    "YouTube SponsorBlock",
                    tr("Automatically skip sponsor segments", "自动跳过视频赞助广告片段"),
                    sponsorBlock,
                    onSponsorBlockChange
                )
                SettingToggleRow(
                    tr("Auto-parse copied links", "切回应用自动解析剪贴板链接"),
                    tr("Pre-parse newly copied media URLs automatically on resume", "复制新链接打开应用时自动后台预解析画质"),
                    autoParseClipboard,
                    onAutoParseClipboardChange
                )
                SettingToggleRow(
                    tr("Subfolders by Platform", "按平台分文件夹保存"),
                    tr("Download/JoelVDL/<Platform>/", "Download/JoelVDL/<平台>/"),
                    platformSubfolders,
                    onPlatformSubfoldersChange
                )
                Text(
                    tr("Output: Download/JoelVDL/ · Pictures/JoelVDL/", "保存位置：Download/JoelVDL/ · Pictures/JoelVDL/"),
                    style = MaterialTheme.typography.bodySmall,
                    color = c.mutedForeground
                )
            }

            // 4th Card: Site Cookie Manager
            PaneloCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Outlined.Cookie, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(tr("Site Cookie Manager", "站点 Cookie 管理器"), style = MaterialTheme.typography.titleSmall)
                    }
                    PaneloBadge(
                        tr("${sessions.size} sites", "${sessions.size} 个站点"),
                        if (sessions.isNotEmpty()) BadgeTone.ACCENT else BadgeTone.NEUTRAL
                    )
                }
                Text(
                    tr(
                        "Cookies stay 100% local on device for restricted X posts, RedNote, Bilibili 4K, or Instagram. Mirrors x.com/twitter.com and xiaohongshu.com/rednote.com.",
                        "已保存的 Cookie 仅存本机，用于受限推文、小红书、B站 4K 或 Instagram 登录下载。自动同步 x.com/twitter.com 与 xiaohongshu.com/rednote.com。"
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = c.mutedForeground
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        tr("X Login", "X 登录") to "https://x.com/i/flow/login",
                        tr("RedNote", "小红书登录") to "https://www.xiaohongshu.com/explore",
                        tr("Bilibili", "B站登录") to "https://passport.bilibili.com/login",
                        tr("Douyin", "抖音登录") to "https://www.douyin.com/",
                        "YouTube" to "https://accounts.google.com/"
                    ).forEach { (label, loginUrl) ->
                        OutlinedButton(
                            shape = RoundedCornerShape(8.dp),
                            onClick = { onOpenLoginBrowser(loginUrl) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Outlined.Language, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(label, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }

                if (sessions.isNotEmpty()) {
                    val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
                    sessions.forEach { s ->
                        PaneloCard(
                            backgroundColor = c.muted,
                            contentPadding = PaddingValues(10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(s.domain, style = MaterialTheme.typography.titleSmall, fontFamily = FontFamily.Monospace)
                                    Text(
                                        tr("${s.cookieCount} cookies · ${fmt.format(Date(s.updatedAtMs))}", "${s.cookieCount} 条 · ${fmt.format(Date(s.updatedAtMs))}"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = c.mutedForeground
                                    )
                                }
                                IconButton(onClick = {
                                    val txt = CookieStore.readSiteText(ctx, s.domain)
                                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("${s.domain}.cookies.txt", txt))
                                    Toast.makeText(ctx, AppStrings.tr("Copied ${s.domain} cookies.txt", "已复制 ${s.domain} cookies.txt"), Toast.LENGTH_SHORT).show()
                                }) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = tr("Export", "导出"), modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = {
                                    CookieStore.removeSite(ctx, s.domain)
                                    refreshTick++
                                }) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = tr("Delete", "删除"), tint = c.destructiveFg, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }

                PaneloHairline()
                Text(
                    tr("Manual Cookie Import (Netscape cookies.txt or Cookie header)", "手动导入 Cookie (Netscape cookies.txt 或 Cookie 请求头)"),
                    style = MaterialTheme.typography.labelMedium,
                    color = c.mutedForeground
                )
                OutlinedTextField(
                    value = importDomain,
                    onValueChange = { importDomain = it },
                    label = { Text(tr("Domain (e.g. x.com / xiaohongshu.com / bilibili.com)", "目标域名（如 x.com / xiaohongshu.com / bilibili.com）")) },
                    singleLine = true,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = importCookieText,
                    onValueChange = { importCookieText = it },
                    label = { Text(tr("Paste Netscape cookies.txt or key=value; ...", "粘贴 Netscape 格式或 auth_token=...; ct0=...")) },
                    minLines = 3,
                    maxLines = 5,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        enabled = sessions.isNotEmpty(),
                        shape = RoundedCornerShape(8.dp),
                        onClick = {
                            CookieStore.clearAll(ctx)
                            refreshTick++
                            Toast.makeText(ctx, AppStrings.tr("Cleared all site cookies", "已清空全部站点 Cookie"), Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text(tr("Clear All", "全部清空")) }
                    Button(
                        enabled = importCookieText.isNotBlank(),
                        shape = RoundedCornerShape(8.dp),
                        onClick = {
                            val count = CookieStore.saveRawCookie(ctx, importDomain, importCookieText)
                            if (count > 0) {
                                importCookieText = ""
                                refreshTick++
                                Toast.makeText(ctx, AppStrings.tr("Imported $count cookies", "已导入 $count 条 Cookie"), Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(ctx, AppStrings.tr("No valid cookies detected", "未识别到有效 Cookie"), Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text(tr("Save Import", "保存导入")) }
                }
            }

            // 5th Card: Browser Userscript (yt-dlp updates silently in background on launch)
            PaneloCard {
                Text(tr("Browser Userscript", "浏览器悬浮脚本"), style = MaterialTheme.typography.titleSmall)
                OutlinedButton(
                    shape = RoundedCornerShape(8.dp),
                    onClick = onCopyFirefoxScript,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(tr("Copy Firefox Floating Userscript", "复制 Firefox 悬浮下载脚本")) }
            }

            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = PaneloTheme.colors.foreground)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = PaneloTheme.colors.mutedForeground)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
