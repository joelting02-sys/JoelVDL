package com.joel.videodl

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

val LocalAppLanguage = staticCompositionLocalOf { "en" }

object AppStrings {
    fun tr(en: String, zh: String, lang: String = AppSettings.language.value): String =
        if (lang == "zh") zh else en
}

@Composable
fun tr(en: String, zh: String): String =
    if (LocalAppLanguage.current == "zh") zh else en

fun PlatformKind.displayLabel(lang: String = AppSettings.language.value): String = when (this) {
    PlatformKind.X -> "X / Twitter"
    PlatformKind.DOUYIN -> AppStrings.tr("Douyin", "抖音", lang)
    PlatformKind.YOUTUBE -> "YouTube"
    PlatformKind.BILIBILI -> AppStrings.tr("Bilibili", "B站", lang)
    PlatformKind.INSTAGRAM -> "Instagram"
    PlatformKind.TIKTOK -> "TikTok"
    PlatformKind.XIAOHONGSHU -> AppStrings.tr("RedNote", "小红书", lang)
    PlatformKind.PINTEREST -> "Pinterest"
    PlatformKind.REDDIT -> "Reddit"
    PlatformKind.TWITCH -> "Twitch"
    PlatformKind.HLS_DASH -> "HLS / DASH"
    PlatformKind.MAGNET -> AppStrings.tr("Magnet / Torrent", "磁力 / 种子", lang)
    PlatformKind.DIRECT -> AppStrings.tr("Direct File", "直链文件", lang)
    PlatformKind.GENERIC -> AppStrings.tr("Web", "通用站点", lang)
}

fun AssetKind.displayLabel(lang: String = AppSettings.language.value): String = when (this) {
    AssetKind.VIDEO -> AppStrings.tr("Video", "视频", lang)
    AssetKind.AUDIO -> AppStrings.tr("Audio", "音频", lang)
    AssetKind.IMAGE -> AppStrings.tr("Image", "图片", lang)
    AssetKind.DOC -> AppStrings.tr("Doc", "文档", lang)
}
