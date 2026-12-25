# JoelVDL v2.2.4

自用 Android 音视频、图集与媒体工具箱（融合 LibreGet 全功能生态与 Panelo UI 极简平面设计规范，纯本地直连，无中转、无广告；开源托管于 [joelting02-sys/JoelVDL](https://github.com/joelting02-sys/JoelVDL)）。

媒体库中音视频卡片的「笔记」按钮可将本地文件交给 JoelNote；在 JoelNote 确认「开始处理」后才会转录。未安装时可使用系统分享选择其他应用。转录完成后可通过 JoelNote 的 Obsidian 导出写入已授权目录。

## 核心特性

- **媒体库图集归拢、滑动预览、一键直传工坊与多选清理 (`v2.1.0`)**：
  - 同一次下载的小红书/抖音/X 多图自动收拢为 **1 张图集卡片（`NP` 角标）**，历史分散条目启动时自动归并；点缩略图小窗可左右滑动翻看全套原图，分享时自动多图批量发送。
  - 媒体库预览小窗与音视频卡片新增 **「剪切 / 转码」** 一键直达入口，直接带入当前作品 URI 进 FFmpeg 剪切/转码工坊；打开媒体库自动剔除外部已删的失效空壳记录，并支持长按/点击进入批量多选删除。
- **剪贴板自动预解析与防重下载提醒 (`v2.1.0`)**：
  - 切回 App 检测到新复制链接时默认自动填入并后台预解析（可在设置开关）；若媒体库已存在该作品且本地文件仍在，解析卡片顶部提示「已下载过 · 直接打开」。
- **内置嗅探浏览器单手重构与 OAuth 兼容 (`v2.1.0`)**：
  - 地址栏、一键剪贴板粘贴、桌面/移动 UA 切换与嗅探按钮全面下沉至底部拇指区；剥离 WebView `; wv`/`Version/4.0` 标识并开启多窗口 OAuth 登录弹窗与三方 Cookie 同步；异步探测直链体积并过滤 `<32KB` 伪分片与 HTML 误报，屏蔽外跳 App Scheme。
- **细节精修 (`v2.1.0`)**：
  - 修复剪贴板提示条对彩色平台图标误染单色的问题；下载完成通知直接提供「打开 / 分享」快捷按钮。

- **首页极简去噪、下拉画质/模式选择与字体锁定 (`v2.0.5`)**：
  - 正式定名 **`JoelVDL`**（保留包名 `com.joel.videodl` 无损覆盖更新），移除首页装饰性编号与 `LOCAL · NO PROXY` 标签，界面干净克制。
  - 下载模式与解析后的分辨率/格式选择全面升级为紧凑下拉框（如默认显示 `Video` 与 `1080P`，点击后展开 `2160P`/`1080P`/`720P`/`480P`/`360P` 或音频选项，不再平铺整页卡片）。
  - 排版固定为「极简原黑」（`Geist` + `Geist Mono` + 系统中文），移除多余字体包，APK 体积大幅瘦身约 `18 MB`。
- **媒体库作品小窗预览与右手顺手布局 (`v2.0.5`)**：
  - 每条「我下载过的作品」卡片左侧新增 `92×64dp` 真实缩略图预览窗（视频自动截取本地关键帧并显示时长、图片直出原图缩略图、音频读取内嵌/远端封面）；轻点缩略图即可弹出应用内悬浮预览小窗（内嵌视频/音频播放器与高清看图）。
  - 将媒体库与下载队列的删除/移除按钮从左侧统一移至最右侧，单手右手拇指操作更顺手（仍保留二次确认弹窗防误删）。
- **应用内 GitHub 一键更新与 `yt-dlp` 静默自动维护 (`v2.0.5`)**：
  - 设置第一列新增「应用更新 (GitHub)」卡片，支持启动时自动检测 `joelting02-sys/JoelVDL` 最新 Release，应用内直接下载 APK、SHA-256 校验并拉起覆盖安装。
  - 每次打开应用自动在后台静默更新 `yt-dlp` 解析内核，不再在设置页堆叠繁杂的手动引擎更新控件。
  - 配套 `scripts/publish-github-release.ps1` 与 `AGENTS.md` 发版规约，每次更新自动推送源码并发布 GitHub Release。

- **品牌更名 `JoelVD` 与家族化图标重构 (`v2.0.4`)**：
  - 全量更名为 **`JoelVD`**（保留包名 `com.joel.videodl` 原位无损覆盖升级），同步更新桌面启动器名称、顶栏 `Joel VD` 刊物级混排徽标、分享目标标签（`JoelVD` / `JoelVD Direct`）、下载通知栏、`joelvd://download` 深链（向后兼容 `joelvideodl://` 与 `libreget://`）及默认输出目录 `Download/JoelVD/`、`Pictures/JoelVD/`（重复文件扫描与 `FileProvider` 同时兼容历史 `JoelVideoDL/`）。
  - 全新设计 Panelo 深石墨 + 钴蓝家族图标（对齐 `JoelHub` 视觉体系）：深石墨底（`#282D38` → `#13161D` + `#4062E0` 环境微光）、瓷白播放卡片（`▶`）与钴蓝下载卡片（`↓_`）双层微缝切口结构，完整支持 Android 13+ `<monochrome>` 单色主题图标与 `mdpi`–`xxxhdpi` 5 档 4x 超采样光栅图标。

- **中英双语实时切换（默认英文 `EN`，一键切 `中文`） (`v2.0.3`)**：
  - 顶栏右侧内置 `36dp` 带框 `中文` / `EN` 快捷切换按钮，设置页「Appearance / 外观与排版」顶部提供 `English` / `简体中文` 分段开关，覆盖首页、工坊 16 项工具、队列、媒体库、设置与 Cookie 管理器、内置嗅探浏览器、快捷下载弹窗与通知栏。
- **小红书 / RedNote 原生无水印解析与海外域名兼容 (`v2.0.3`)**：
  - 新增 `XiaohongshuExtractor.kt`：自动跟踪 `xhslink.com` 短链与海外 `xiaohongshu.com` → `www.rednote.com` 302 跳转并保留 `xsec_token`，清洗并双通道解析移动端与桌面端 `window.__INITIAL_STATE__`，支持无压缩原片（`originVideoKey`）、多码率 MP4、无水印原画图集（`ci.xiaohongshu.com/<token>?imageView2/format/jpeg`）与 Live Photo 实况图。
  - 修复中文分享文案无空格拼接（如 `http://xhslink.com/...复制本条信息`）导致的 URL 截断，并补齐 `xiaohongshu.com` ↔ `rednote.com` Cookie 双向镜像与快捷登录入口。
- **全平台原生解析与直链下载加固 (`v2.0.3`)**：
  - 新增 `SocialPlatformExtractors.kt`：
    - **TikTok**：官方 `tiktokv` 移动流 API + `tikwm` 双通道绕过 `SlardarWAF`，支持无水印高清视频、Photo Mode 多图轮播与原声音频。
    - **Bilibili**：`b23.tv` 短链预展开、`av`/`BV` 互转、自动拉取 `/x/frontend/finger/spi` `buvid3`/`buvid4` 防 `HTTP 412`、多分 P 选集与 HTML5 直链 MP4 兜底。
    - **Pinterest / Instagram / Reddit**：补齐 `pin.it` 视频与原图、Instagram `/share/` + Embed + GraphQL 图集/单图、Reddit `redd.it` / `v.redd.it` 视频与画廊 JSON 兜底。
  - `DownloadService` 修正文件名动态平台标签、补齐各站 `Referer` 与 `aria2c` 豁免名单（`xhscdn` / `rednotecdn` / `bilivideo` / `tiktokcdn`），并在直链图集落盘时按文件魔数（JPEG/PNG/WebP/GIF/MP4）自动修正扩展名。

- **X / Twitter 5 层高可用解析与下载管线修复 (`v2.0.2`)**：
  - X 解析升级 5 层容错回退：官方 X GraphQL `TweetResultByRestId`（带 `auth_token` + `ct0` 登录态或自动申请 Guest Token）→ `FxTwitter API v2`（补全 `media.all`、转发与引用推文）→ `VxTwitter` → `FxTwitter v1` → `Syndication`（支持携带 Cookie），全部失败再自动兜底 `yt-dlp --cookies`。
  - 修复 X/通用下载失败根因：阻止 `.m3u8` 清单误走原始 HTTP 直下（HLS 流自动交由 `yt-dlp`/FFmpeg 合流）、直下补齐平台 `Referer` 与 `Cookie` 并增加直链失败自动回退 `yt-dlp`；移除易导致 Android 端后处理崩溃的 `--embed-thumbnail`、修复 `--downloader` 参数冲突且对 X/HLS/B 站跳过 `aria2c`、为画质选择器补齐 `/b/best` 保底、修复 Emoji 代理对文件名截断以及 Android 14+ `FOREGROUND_SERVICE_TYPE_DATA_SYNC` 前台服务拉起；结果卡片新增顶部全宽「立即下载最高画质」主 CTA 且位于图集挑图上方。
  - `CookieStore` 升级：完整支持 Netscape `#HttpOnly_` 行、`x.com` / `twitter.com` 多域合并导出且不覆盖已有登录态；内置油猴脚本在 X 信息流中自动解析所属 `<article>` 推文真实 `/status/<id>` 链接。
- **多语种排版字体引擎与界面重构 (`v2.0.1`)**：
  - 移除顶栏「就绪」状态标签，升级 `JoelVideo DL` 刊物级衬线标题徽标与带框「嗅探」/「设置」快捷按钮。
  - 基于 Android `Typeface.CustomFallbackBuilder` 打包多套 OFL 开源字体并在设置提供 3 种「字体风格」实时切换：**刊物混排**（默认：`Instrument Serif` + `霞鹜新致宋 / 霞鹜新晰黑` + `Geist Mono`）、**机能几何**（`Space Grotesk` + `霞鹜新晰黑` + `Geist Mono`）、**极简原黑**（`Geist` + `Geist Mono`）。
  - 下载首页升级为更高对比度的分节卡与 2×2「常用工坊」Bento 快捷网格，集成 Simple Icons CC0 站点矢量徽标、空输入时高对比「粘贴并解析」主按钮以及最近任务预览条。
- **X / Twitter 生态工具**：支持高码率 MP4 与原画图集直下、整条 Thread 长推展开（导出 MD/HTML）、X Post 卡片 PNG 渲染、创作者主页分析与批量抓取、本地离线趋势/搜索。
- **LibreGet 完整工具箱（16 项本地原生工具）**：
  - **X / 社交**：长推展开（Thread Unroll）、Post 排版卡片生成、账号主页洞察与媒体全量抓图、X 关键词搜索与趋势榜。
  - **YouTube / 批量**：YouTube/跨站关键词搜视频、最高清封面提取、多语字幕与双语 SRT 合并、视频体检（集成 Return YouTube Dislike 与 SponsorBlock 片段识别）、Nami 创作者订阅与批量队列、播放列表逐条挑选下载。
  - **音视频工坊**：FFmpeg 无损剪辑分段、转码压制与格式转换（MP4/MP3/M4A/OPUS/FLAC/WAV）、HLS/DASH 流拉取、aria2c 多线程直链与磁力任务。
  - **文档与文件**：多 PDF 合并、按页拆分、PDF 逐页转高清 PNG、PDF 元数据抹除、图片批量缩放转码、本地下载目录 SHA-256 重复文件扫描清理。
- **抖音无水印增强**：视频 + `/note/` `/slides/` 图文轮播 + Live Photo 动态照片 + BGM 独立音频提取；内置 `RENDER_DATA` 兜底、去水印过滤与伪 BGM 识别。
- **内置嗅探浏览器 & Cookie 管理器**：支持 `MediaSource` / MSE 与 Fetch/XHR JS 钩子实时捕获加密页 HLS/MP4 流；内置每站点 `cookies.txt` 与 Header 管理器（支持 `x.com` ↔ `twitter.com` 自动镜像）。
- **四模式下载器与队列排障**：自动 / 视频 / 图集 / 音频四模式、`yt-dlp` 429 指数退避重试、队列指令与日志详情查看、自定义参数覆盖重试、媒体库支持一键投递至 JoelNote。

## 致谢与开源许可声明

- 工具箱与 X/媒体工作流架构参考 [OpenSelena/libreget](https://github.com/OpenSelena/libreget)（`v1.0.1`，GPL-3.0）。
- X/Twitter 公开解析参考 `api.fxtwitter.com` 与 Twitter Syndication 公开端点。
- YouTube 增强数据参考 Return YouTube Dislike API 与 SponsorBlock API。
- 界面间距与无 AI 感排版结构参考 [Panelo UI](https://www.paneloui.com/)。
- 内置字体均采用 SIL Open Font License (OFL 1.1)：`Instrument Serif`、`Space Grotesk`、`Geist` & `Geist Mono`（见 `assets/licenses/Geist-OFL.txt`）、`LXGW Neo XiHei`、`LXGW Neo ZhiSong`；平台矢量图标来自 Simple Icons（CC0）。

## 构建说明

- 使用 `gradlew.bat testDebugUnitTest assembleRelease`（`arm64-v8a`，需配置与设备一致的 `debug.keystore`）。
- 构建产物已归档于 `apk/JoelVDL-v2.1.0.apk`（同步发布至 [GitHub Releases](https://github.com/joelting02-sys/JoelVDL/releases)）。
