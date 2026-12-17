package com.joel.videodl

import java.net.URI

object LinkExtractor {
    private val urlRegex = Regex("""https?://[^\s\u3000-\u303F\u4E00-\u9FFF\uFF00-\uFFEF，。！？、；：“”‘’（）【】《》「」『』<>]+""")
    private val magnetRegex = Regex("""magnet:\?xt=urn:[a-zA-Z0-9]+:[a-zA-Z0-9]+[^\s]*""")

    fun extractFirstUrl(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val trimmed = text.trim()
        magnetRegex.find(trimmed)?.let { return it.value }
        val match = urlRegex.find(trimmed) ?: return null
        return match.value.trimEnd('.', ',', ';', ')', ']', '"', '\'')
    }

    fun extractAllUrls(text: String?): List<String> {
        if (text.isNullOrBlank()) return emptyList()
        val out = LinkedHashSet<String>()
        for (line in text.lines()) {
            val t = line.trim()
            if (t.isEmpty()) continue
            for (m in magnetRegex.findAll(t)) {
                out += m.value
            }
            for (m in urlRegex.findAll(t)) {
                val cleaned = m.value.trimEnd('.', ',', ';', ')', ']', '"', '\'')
                if (cleaned.isNotBlank()) out += cleaned
            }
        }
        return out.toList()
    }
}

enum class PlatformKind(val id: String, val label: String) {
    X("x", "X / Twitter"),
    DOUYIN("douyin", "抖音"),
    YOUTUBE("youtube", "YouTube"),
    BILIBILI("bilibili", "B站"),
    INSTAGRAM("instagram", "Instagram"),
    TIKTOK("tiktok", "TikTok"),
    XIAOHONGSHU("xiaohongshu", "小红书"),
    PINTEREST("pinterest", "Pinterest"),
    REDDIT("reddit", "Reddit"),
    TWITCH("twitch", "Twitch"),
    HLS_DASH("manifest", "HLS / DASH"),
    MAGNET("magnet", "磁力 / 种子"),
    DIRECT("direct", "直链文件"),
    GENERIC("web", "通用站点")
}

object PlatformDetector {
    private val directExtRegex = Regex("""(?i)\.(mp4|mkv|webm|mov|m4v|mp3|m4a|opus|flac|wav|jpg|jpeg|png|webp|gif|pdf|zip)(\?|$)""")

    fun detect(rawUrl: String): PlatformKind {
        val url = rawUrl.trim()
        val lower = url.lowercase()
        if (lower.startsWith("magnet:?") || lower.endsWith(".torrent")) {
            return PlatformKind.MAGNET
        }
        if (lower.contains(".m3u8") || lower.contains(".mpd")) {
            return PlatformKind.HLS_DASH
        }
        val host = try {
            URI(url).host?.lowercase()?.removePrefix("www.") ?: ""
        } catch (_: Exception) {
            ""
        }
        return when {
            host == "x.com" || host.endsWith(".x.com") ||
                host == "twitter.com" || host.endsWith(".twitter.com") ||
                host == "fxtwitter.com" || host == "vxtwitter.com" ||
                host == "fixupx.com" || host == "fixvx.com" ||
                host == "t.co" -> PlatformKind.X
            host == "douyin.com" || host.endsWith(".douyin.com") ||
                host == "iesdouyin.com" || host.endsWith(".iesdouyin.com") ||
                host == "amemv.com" || host.endsWith(".amemv.com") -> PlatformKind.DOUYIN
            host == "youtube.com" || host.endsWith(".youtube.com") ||
                host == "youtu.be" || host == "music.youtube.com" -> PlatformKind.YOUTUBE
            host == "bilibili.com" || host.endsWith(".bilibili.com") ||
                host == "b23.tv" || host.endsWith(".b23.tv") -> PlatformKind.BILIBILI
            host == "instagram.com" || host.endsWith(".instagram.com") ||
                host == "ddinstagram.com" || host.endsWith(".ddinstagram.com") -> PlatformKind.INSTAGRAM
            host == "tiktok.com" || host.endsWith(".tiktok.com") -> PlatformKind.TIKTOK
            host == "xiaohongshu.com" || host.endsWith(".xiaohongshu.com") ||
                host == "xhslink.com" || host.endsWith(".xhslink.com") ||
                host == "rednote.com" || host.endsWith(".rednote.com") -> PlatformKind.XIAOHONGSHU
            host == "pinterest.com" || host.endsWith(".pinterest.com") ||
                host.contains("pinterest.") ||
                host == "pin.it" -> PlatformKind.PINTEREST
            host == "reddit.com" || host.endsWith(".reddit.com") ||
                host == "v.redd.it" || host == "redd.it" -> PlatformKind.REDDIT
            host == "twitch.tv" || host.endsWith(".twitch.tv") -> PlatformKind.TWITCH
            directExtRegex.containsMatchIn(lower) -> PlatformKind.DIRECT
            else -> PlatformKind.GENERIC
        }
    }
}
