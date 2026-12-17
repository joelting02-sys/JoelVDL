package com.joel.videodl

import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.io.PushbackInputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.zip.GZIPInputStream
import kotlin.random.Random

data class NativeVideoItem(
    val url: String,
    val label: String,
    val subtitle: String,
    val userAgent: String? = null
)

data class NativeSocialResult(
    val platform: PlatformKind,
    val resolvedUrl: String,
    val title: String,
    val author: String?,
    val coverUrl: String?,
    val durationSec: Int = 0,
    val videos: List<NativeVideoItem> = emptyList(),
    val images: List<MediaImageItem> = emptyList(),
    val musicUrl: String? = null,
    val playlistEntries: List<PlaylistEntryItem> = emptyList(),
    val referer: String? = null
)

internal object HttpSafeReader {
    const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    fun readText(conn: HttpURLConnection): String {
        val raw = (if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream) ?: return ""
        val pushback = PushbackInputStream(raw, 2)
        val hdr = ByteArray(2)
        val n = pushback.read(hdr)
        if (n > 0) pushback.unread(hdr, 0, n)
        val isGzip = (conn.contentEncoding?.contains("gzip", ignoreCase = true) == true) ||
            (n == 2 && hdr[0] == 0x1f.toByte() && hdr[1] == 0x8b.toByte())
        val stream = if (isGzip) GZIPInputStream(pushback) else pushback
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    fun resolveRedirects(url: String, ua: String = DESKTOP_UA, maxHops: Int = 5): String {
        var current = url.trim()
        repeat(maxHops) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 15_000
                requestMethod = "GET"
                setRequestProperty("User-Agent", ua)
            }
            try {
                val code = conn.responseCode
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    val loc = conn.getHeaderField("Location")?.takeIf { it.isNotBlank() } ?: return current
                    current = try {
                        URI(current).resolve(loc).toString()
                    } catch (_: Exception) {
                        loc
                    }
                } else {
                    return current
                }
            } finally {
                conn.disconnect()
            }
        }
        return current
    }
}

/**
 * Multi-tier TikTok extractor:
 *   1. Official TikTok mobile feed API (`api22-normal-c-alisg.tiktokv.com/aweme/v1/feed/`)
 *   2. Public TikWM JSON API (`https://www.tikwm.com/api/?url=...&hd=1`)
 * Handles unwatermarked HD/SD MP4 videos, Photo Mode carousels, music BGM, and vm/vt short links.
 */
object TikTokExtractor {
    const val REFERER = "https://www.tiktok.com/"
    private const val APP_UA =
        "com.zhiliaoapp.musically/2023501030 (Linux; U; Android 14; en_US; Pixel 8; Build/UQ1A.240205.002; Cronet/TTNetVersion:06c6a783 2023-11-15 QuicVersion:47946d2a 2023-10-12)"
    private val awemeIdRegex = Regex("""/(?:video|photo|v)/(\d{10,22})""")

    fun isTikTok(url: String): Boolean {
        val host = runCatching { URI(url.trim()).host?.lowercase() }.getOrNull() ?: return false
        return host == "tiktok.com" || host.endsWith(".tiktok.com")
    }

    fun extractAwemeId(url: String): String? =
        awemeIdRegex.find(url)?.groupValues?.getOrNull(1)

    fun resolveShortUrl(url: String): String {
        val host = runCatching { URI(url.trim()).host?.lowercase() }.getOrNull().orEmpty()
        return if (host.startsWith("vm.") || host.startsWith("vt.") || url.contains("/t/")) {
            runCatching { HttpSafeReader.resolveRedirects(url, "curl/7.88.1") }.getOrDefault(url)
        } else {
            url
        }
    }

    fun extract(rawUrl: String): NativeSocialResult {
        val resolved = resolveShortUrl(rawUrl)
        val awemeId = extractAwemeId(resolved) ?: extractAwemeId(rawUrl)
        val errors = mutableListOf<String>()

        if (!awemeId.isNullOrBlank()) {
            val mobileRes = runCatching { fetchFromMobileFeed(awemeId, resolved) }
            mobileRes.getOrNull()?.let { return it }
            mobileRes.exceptionOrNull()?.message?.let { errors += "TikTok API: $it" }
        }

        val tikwmRes = runCatching { fetchFromTikWm(resolved) }
        tikwmRes.getOrNull()?.let { return it }
        tikwmRes.exceptionOrNull()?.message?.let { errors += "TikWM: $it" }

        throw IllegalStateException(
            AppStrings.tr(
                "TikTok parse failed (${errors.joinToString("; ")})",
                "TikTok 解析失败（${errors.joinToString("；")}）"
            )
        )
    }

    private fun randomNumericId(): String {
        val sb = StringBuilder("73")
        repeat(17) { sb.append(Random.nextInt(0, 10)) }
        return sb.toString()
    }

    private fun fetchFromMobileFeed(awemeId: String, resolvedUrl: String): NativeSocialResult {
        val iid = randomNumericId()
        val did = randomNumericId()
        val apiUrl =
            "https://api22-normal-c-alisg.tiktokv.com/aweme/v1/feed/?aweme_id=$awemeId&iid=$iid&device_id=$did&channel=googleplay&app_name=musical_ly&version_code=300904&device_platform=android&device_type=Pixel+8&os_version=14"
        val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", APP_UA)
            setRequestProperty("Accept", "application/json")
        }
        val body = try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            HttpSafeReader.readText(conn)
        } finally {
            conn.disconnect()
        }
        val root = JSONObject(body)
        val list = root.optJSONArray("aweme_list") ?: throw IllegalStateException("empty aweme_list")
        var aweme: JSONObject? = null
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            if (item.optString("aweme_id") == awemeId) {
                aweme = item
                break
            }
        }
        val target = aweme ?: list.optJSONObject(0) ?: throw IllegalStateException("missing aweme item")
        val title = target.optString("desc", "").trim().ifBlank { "TikTok $awemeId" }
        val authorObj = target.optJSONObject("author")
        val author = authorObj?.optString("nickname", "")?.trim()?.takeIf { it.isNotEmpty() }
            ?: authorObj?.optString("unique_id", "")?.trim()?.takeIf { it.isNotEmpty() }
        val video = target.optJSONObject("video")
        val durationSec = ((video?.optLong("duration", 0L) ?: 0L) / 1000L).toInt().coerceAtLeast(0)
        val cover = video?.optJSONObject("cover")?.optJSONArray("url_list")?.optString(0, "")?.takeIf { it.isNotBlank() }

        val images = mutableListOf<MediaImageItem>()
        val imgPost = target.optJSONObject("image_post_info")?.optJSONArray("images")
        if (imgPost != null) {
            for (i in 0 until imgPost.length()) {
                val im = imgPost.optJSONObject(i) ?: continue
                val urls = im.optJSONObject("display_image")?.optJSONArray("url_list")
                val u = pickBestUrl(urls) ?: continue
                images += MediaImageItem(
                    index = i + 1,
                    url = u,
                    width = im.optJSONObject("display_image")?.optInt("width", 0) ?: 0,
                    height = im.optJSONObject("display_image")?.optInt("height", 0) ?: 0
                )
            }
        }

        val videos = mutableListOf<NativeVideoItem>()
        if (images.isEmpty() && video != null) {
            val playUrl = pickBestUrl(video.optJSONObject("play_addr")?.optJSONArray("url_list"))
                ?: pickBestUrl(video.optJSONObject("download_addr")?.optJSONArray("url_list"))
            if (!playUrl.isNullOrBlank()) {
                val h = video.optInt("height", 0)
                val w = video.optInt("width", 0)
                val resTag = if (w > 0 && h > 0) "${minOf(w, h)}P" else AppStrings.tr("Best", "最佳画质")
                videos += NativeVideoItem(
                    url = playUrl,
                    label = AppStrings.tr("$resTag MP4 (No Watermark)", "$resTag 无水印 MP4"),
                    subtitle = AppStrings.tr("TikTok direct MP4", "TikTok 无水印直链"),
                    userAgent = APP_UA
                )
            }
        }

        val musicUrl = pickBestUrl(target.optJSONObject("music")?.optJSONObject("play_url")?.optJSONArray("url_list"))
        if (videos.isEmpty() && images.isEmpty() && musicUrl.isNullOrBlank()) {
            throw IllegalStateException("no playable media in feed item")
        }
        return NativeSocialResult(
            platform = PlatformKind.TIKTOK,
            resolvedUrl = resolvedUrl,
            title = title,
            author = author,
            coverUrl = cover ?: images.firstOrNull()?.url,
            durationSec = durationSec,
            videos = videos,
            images = images,
            musicUrl = musicUrl,
            referer = REFERER
        )
    }

    private fun fetchFromTikWm(url: String): NativeSocialResult {
        val apiUrl = "https://www.tikwm.com/api/?url=${URLEncoder.encode(url, "UTF-8")}&hd=1"
        val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", HttpSafeReader.DESKTOP_UA)
            setRequestProperty("Accept", "application/json")
        }
        val body = try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            HttpSafeReader.readText(conn)
        } finally {
            conn.disconnect()
        }
        val root = JSONObject(body)
        if (root.optInt("code", -1) != 0) {
            throw IllegalStateException(root.optString("msg", "api error"))
        }
        val data = root.optJSONObject("data") ?: throw IllegalStateException("missing data")
        fun fixTikWmUrl(raw: String): String {
            val t = raw.trim()
            return if (t.startsWith("/")) "https://www.tikwm.com$t" else t
        }

        val title = data.optString("title", "").trim().ifBlank { "TikTok Video" }
        val author = data.optJSONObject("author")?.optString("nickname", "")?.trim()?.takeIf { it.isNotEmpty() }
            ?: data.optJSONObject("author")?.optString("unique_id", "")?.trim()?.takeIf { it.isNotEmpty() }
        val cover = data.optString("cover", "").let(::fixTikWmUrl).takeIf { it.isNotBlank() }
        val duration = data.optInt("duration", 0)

        val images = mutableListOf<MediaImageItem>()
        val imgArr = data.optJSONArray("images")
        if (imgArr != null) {
            for (i in 0 until imgArr.length()) {
                val u = imgArr.optString(i, "").let(::fixTikWmUrl)
                if (u.isNotBlank()) images += MediaImageItem(index = i + 1, url = u)
            }
        }

        val videos = mutableListOf<NativeVideoItem>()
        if (images.isEmpty()) {
            val hdPlay = data.optString("hdplay", "").let(::fixTikWmUrl)
            val sdPlay = data.optString("play", "").let(::fixTikWmUrl)
            if (hdPlay.isNotBlank()) {
                val sz = data.optLong("hd_size", 0L).takeIf { it > 0L }?.let { " · ${FormatOptions.formatBytes(it)}" }.orEmpty()
                videos += NativeVideoItem(
                    url = hdPlay,
                    label = AppStrings.tr("HD MP4 (No Watermark)", "高清无水印 MP4"),
                    subtitle = AppStrings.tr("TikTok HD direct", "TikTok 高清直链") + sz
                )
            }
            if (sdPlay.isNotBlank() && sdPlay != hdPlay) {
                val sz = data.optLong("size", 0L).takeIf { it > 0L }?.let { " · ${FormatOptions.formatBytes(it)}" }.orEmpty()
                videos += NativeVideoItem(
                    url = sdPlay,
                    label = AppStrings.tr("Standard MP4 (No Watermark)", "标清无水印 MP4"),
                    subtitle = AppStrings.tr("TikTok SD direct", "TikTok 标清直链") + sz
                )
            }
        }

        val music = data.optString("music", "").let(::fixTikWmUrl).takeIf { it.isNotBlank() }
        if (videos.isEmpty() && images.isEmpty() && music.isNullOrBlank()) {
            throw IllegalStateException("no media returned")
        }
        return NativeSocialResult(
            platform = PlatformKind.TIKTOK,
            resolvedUrl = url,
            title = title,
            author = author,
            coverUrl = cover ?: images.firstOrNull()?.url,
            durationSec = duration,
            videos = videos,
            images = images,
            musicUrl = music,
            referer = REFERER
        )
    }

    private fun pickBestUrl(arr: JSONArray?): String? {
        if (arr == null) return null
        for (i in 0 until arr.length()) {
            val u = arr.optString(i, "").trim()
            if (u.startsWith("http")) return u
        }
        return null
    }
}

/**
 * Native Bilibili helper & fallback extractor (b23.tv resolver, av->BV, buvid3 spi cookie,
 * multi-part pages, and HTML5 direct MP4 fallback when yt-dlp fails).
 */
object BilibiliExtractor {
    const val REFERER = "https://www.bilibili.com/"
    private const val BUVID_TTL_MS = 30L * 60L * 1000L
    private val bvidRegex = Regex("""(BV[0-9A-Za-z]{10})""")
    private val aidRegex = Regex("""(?i)/video/av(\d+)""")
    private val pageQueryRegex = Regex("""[?&]p=(\d+)""")

    @Volatile
    private var cachedBuvidCookie: String? = null
    @Volatile
    private var cachedBuvidAtMs: Long = 0L

    fun isBilibili(url: String): Boolean {
        val host = runCatching { URI(url.trim()).host?.lowercase() }.getOrNull() ?: return false
        return host == "bilibili.com" || host.endsWith(".bilibili.com") ||
            host == "b23.tv" || host.endsWith(".b23.tv")
    }

    fun resolveShortUrl(url: String): String {
        val host = runCatching { URI(url.trim()).host?.lowercase() }.getOrNull().orEmpty()
        return if (host == "b23.tv" || host.endsWith(".b23.tv")) {
            runCatching { HttpSafeReader.resolveRedirects(url) }.getOrDefault(url)
        } else {
            url
        }
    }

    fun extractBvid(url: String): String? {
        bvidRegex.find(url)?.groupValues?.getOrNull(1)?.let { return it }
        val aid = aidRegex.find(url)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: return null
        return avToBv(aid)
    }

    fun avToBv(aid: Long): String {
        val table = "FcwAPNKTMug3GV5Lj7EJnHpWsx4tb8haYeviqBz6rkCy12mUSDQX9RdoZf"
        val xorCode = 23442827791579L
        val maxAid = 1L shl 51
        var tmp = (maxAid or aid) xor xorCode
        val chars = CharArray(12) { '1' }
        chars[0] = 'B'
        chars[1] = 'V'
        chars[2] = '1'
        var idx = 11
        while (tmp > 0L && idx >= 3) {
            chars[idx] = table[(tmp % 58L).toInt()]
            tmp /= 58L
            idx--
        }
        fun swap(a: Int, b: Int) {
            val t = chars[a]
            chars[a] = chars[b]
            chars[b] = t
        }
        swap(3, 9)
        swap(4, 7)
        return String(chars)
    }

    fun fetchBuvidCookie(): String? {
        val now = System.currentTimeMillis()
        val existing = cachedBuvidCookie
        if (!existing.isNullOrBlank() && (now - cachedBuvidAtMs) < BUVID_TTL_MS) return existing
        return runCatching {
            val conn = (URL("https://api.bilibili.com/x/frontend/finger/spi").openConnection() as HttpURLConnection).apply {
                connectTimeout = 12_000
                readTimeout = 12_000
                requestMethod = "GET"
                setRequestProperty("User-Agent", HttpSafeReader.DESKTOP_UA)
                setRequestProperty("Referer", REFERER)
            }
            val body = try {
                HttpSafeReader.readText(conn)
            } finally {
                conn.disconnect()
            }
            val data = JSONObject(body).optJSONObject("data") ?: return null
            val b3 = data.optString("b_3", "").trim()
            val b4 = data.optString("b_4", "").trim()
            if (b3.isEmpty()) return null
            val header = if (b4.isNotEmpty()) "buvid3=$b3; buvid4=$b4" else "buvid3=$b3"
            cachedBuvidCookie = header
            cachedBuvidAtMs = System.currentTimeMillis()
            header
        }.getOrNull()
    }

    fun fetchViewPages(url: String, userCookieHeader: String? = null): List<PlaylistEntryItem> {
        val resolved = resolveShortUrl(url)
        if (pageQueryRegex.containsMatchIn(resolved)) return emptyList()
        val bvid = extractBvid(resolved) ?: return emptyList()
        return runCatching {
            val data = fetchViewData(bvid, userCookieHeader)
            val pages = data.optJSONArray("pages") ?: return emptyList()
            if (pages.length() <= 1) return emptyList()
            buildList {
                for (i in 0 until pages.length()) {
                    val p = pages.optJSONObject(i) ?: continue
                    val pNum = p.optInt("page", i + 1)
                    val part = p.optString("part", "").ifBlank { "P$pNum" }
                    add(
                        PlaylistEntryItem(
                            id = "${bvid}_p$pNum",
                            title = "P$pNum · $part",
                            url = "https://www.bilibili.com/video/$bvid?p=$pNum",
                            durationSec = p.optInt("duration", 0)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun extract(rawUrl: String, userCookieHeader: String? = null): NativeSocialResult {
        val resolved = resolveShortUrl(rawUrl)
        val bvid = extractBvid(resolved)
            ?: throw IllegalStateException(
                AppStrings.tr("Could not extract Bilibili BV/av ID", "无法识别 B站视频 BV/av 号")
            )
        val requestedPage = pageQueryRegex.find(resolved)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val data = fetchViewData(bvid, userCookieHeader)
        val title = data.optString("title", "Bilibili $bvid").trim()
        val author = data.optJSONObject("owner")?.optString("name", "")?.trim()?.takeIf { it.isNotEmpty() }
        val cover = data.optString("pic", "").let { if (it.startsWith("http://")) it.replaceFirst("http://", "https://") else it }.takeIf { it.isNotBlank() }
        val duration = data.optInt("duration", 0)

        val pagesArr = data.optJSONArray("pages")
        var cid = data.optLong("cid", 0L)
        val playlistEntries = mutableListOf<PlaylistEntryItem>()
        if (pagesArr != null && pagesArr.length() > 0) {
            for (i in 0 until pagesArr.length()) {
                val p = pagesArr.optJSONObject(i) ?: continue
                val pNum = p.optInt("page", i + 1)
                if (requestedPage != null && pNum == requestedPage) {
                    cid = p.optLong("cid", cid)
                }
                if (pagesArr.length() > 1) {
                    val part = p.optString("part", "").ifBlank { "P$pNum" }
                    playlistEntries += PlaylistEntryItem(
                        id = "${bvid}_p$pNum",
                        title = "P$pNum · $part",
                        url = "https://www.bilibili.com/video/$bvid?p=$pNum",
                        durationSec = p.optInt("duration", 0)
                    )
                }
            }
            if (cid == 0L) cid = pagesArr.optJSONObject(0)?.optLong("cid", 0L) ?: 0L
        }
        if (cid == 0L) throw IllegalStateException("Bilibili cid missing")

        val cookie = mergeCookies(fetchBuvidCookie(), userCookieHeader)
        val playUrl =
            "https://api.bilibili.com/x/player/playurl?bvid=$bvid&cid=$cid&qn=80&fnval=1&platform=html5&high_quality=1"
        val conn = (URL(playUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", HttpSafeReader.DESKTOP_UA)
            setRequestProperty("Referer", REFERER)
            if (!cookie.isNullOrBlank()) setRequestProperty("Cookie", cookie)
        }
        val body = try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("Bilibili playurl HTTP $code")
            HttpSafeReader.readText(conn)
        } finally {
            conn.disconnect()
        }
        val root = JSONObject(body)
        if (root.optInt("code", -1) != 0) {
            throw IllegalStateException(root.optString("message", "Bilibili playurl error"))
        }
        val durl = root.optJSONObject("data")?.optJSONArray("durl")?.optJSONObject(0)
        val mp4Url = durl?.optString("url", "")?.trim().orEmpty()
        if (mp4Url.isBlank()) throw IllegalStateException("Bilibili direct stream unavailable")
        val sizeBytes = durl?.optLong("size", 0L) ?: 0L
        val szStr = if (sizeBytes > 0L) " · ${FormatOptions.formatBytes(sizeBytes)}" else ""

        return NativeSocialResult(
            platform = PlatformKind.BILIBILI,
            resolvedUrl = "https://www.bilibili.com/video/$bvid" + if (requestedPage != null) "?p=$requestedPage" else "",
            title = title,
            author = author,
            coverUrl = cover,
            durationSec = duration,
            videos = listOf(
                NativeVideoItem(
                    url = mp4Url,
                    label = AppStrings.tr("HD MP4 (HTML5 Direct)", "高清 MP4（直链）"),
                    subtitle = AppStrings.tr("Bilibili MP4 stream", "B站直连 MP4") + szStr,
                    userAgent = HttpSafeReader.DESKTOP_UA
                )
            ),
            playlistEntries = if (requestedPage == null) playlistEntries else emptyList(),
            referer = REFERER
        )
    }

    private fun fetchViewData(bvid: String, userCookieHeader: String?): JSONObject {
        val cookie = mergeCookies(fetchBuvidCookie(), userCookieHeader)
        val conn = (URL("https://api.bilibili.com/x/web-interface/view?bvid=$bvid").openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", HttpSafeReader.DESKTOP_UA)
            setRequestProperty("Referer", REFERER)
            if (!cookie.isNullOrBlank()) setRequestProperty("Cookie", cookie)
        }
        val body = try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("Bilibili view HTTP $code")
            HttpSafeReader.readText(conn)
        } finally {
            conn.disconnect()
        }
        val root = JSONObject(body)
        if (root.optInt("code", -1) != 0) {
            throw IllegalStateException(root.optString("message", "Bilibili view error ${root.optInt("code")}"))
        }
        return root.optJSONObject("data") ?: throw IllegalStateException("Bilibili view missing data")
    }

    private fun mergeCookies(a: String?, b: String?): String? {
        val parts = listOfNotNull(a?.takeIf { it.isNotBlank() }, b?.takeIf { it.isNotBlank() })
        return parts.joinToString("; ").takeIf { it.isNotBlank() }
    }
}

/**
 * Native Pinterest extractor (resolves pin.it, extracts MP4 video pins AND high-res original JPG/PNG/GIF pins).
 */
object PinterestExtractor {
    const val REFERER = "https://www.pinterest.com/"
    private val pinIdRegex = Regex("""/pin/(?:[^/]+--)?(\d+)""")
    private val videoUrlRegex = Regex("""(https://v1\.pinimg\.com/videos/[^"'\s\\]+\.mp4)""")
    private val origImgRegex = Regex("""(https://i\.pinimg\.com/originals/[^"'\s\\]+\.(?:jpg|jpeg|png|gif|webp))""")
    private val anyImgRegex = Regex("""(https://i\.pinimg\.com/(?:1200x|736x|564x)/[^"'\s\\]+\.(?:jpg|jpeg|png|gif|webp))""")
    private val titleMetaRegex = Regex("""<meta[^>]+property=["']og:title["'][^>]+content=["']([^"']+)["']""")

    fun isPinterest(url: String): Boolean {
        val host = runCatching { URI(url.trim()).host?.lowercase() }.getOrNull() ?: return false
        return host == "pin.it" || host.contains("pinterest.")
    }

    fun resolveShortUrl(url: String): String {
        val host = runCatching { URI(url.trim()).host?.lowercase() }.getOrNull().orEmpty()
        return if (host == "pin.it") {
            runCatching { HttpSafeReader.resolveRedirects(url) }.getOrDefault(url)
        } else {
            url
        }
    }

    fun extractPinId(url: String): String? =
        pinIdRegex.find(url)?.groupValues?.getOrNull(1)

    fun extract(rawUrl: String, cookieHeader: String? = null): NativeSocialResult {
        val resolved = resolveShortUrl(rawUrl)
        val pinId = extractPinId(resolved)
            ?: throw IllegalStateException(AppStrings.tr("Could not extract Pinterest Pin ID", "无法识别 Pinterest Pin ID"))
        val pageUrl = "https://www.pinterest.com/pin/$pinId/"
        val conn = (URL(pageUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", HttpSafeReader.DESKTOP_UA)
            setRequestProperty("Accept", "text/html,application/xhtml+xml")
            setRequestProperty("Accept-Language", "en-US,en;q=0.9")
            if (!cookieHeader.isNullOrBlank()) setRequestProperty("Cookie", cookieHeader)
        }
        val html = try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("Pinterest HTTP $code")
            HttpSafeReader.readText(conn)
        } finally {
            conn.disconnect()
        }
        if (html.contains("\"PinNotFound\"")) {
            throw IllegalStateException(AppStrings.tr("Pinterest Pin not found", "该 Pinterest 内容不存在"))
        }

        val title = titleMetaRegex.find(html)?.groupValues?.getOrNull(1)?.trim()
            ?.takeIf { it.isNotBlank() } ?: "Pinterest $pinId"

        val videoUrl = videoUrlRegex.find(html)?.groupValues?.getOrNull(1)?.replace("\\/", "/")
        val origImgs = origImgRegex.findAll(html).map { it.groupValues[1].replace("\\/", "/") }.distinct().toList()
        val fallbackImgs = if (origImgs.isEmpty()) {
            anyImgRegex.findAll(html).map { it.groupValues[1].replace("\\/", "/") }.distinct().take(1).toList()
        } else {
            origImgs.take(1)
        }

        val videos = if (!videoUrl.isNullOrBlank()) {
            listOf(
                NativeVideoItem(
                    url = videoUrl,
                    label = AppStrings.tr("Original MP4", "原画 MP4"),
                    subtitle = "Pinterest MP4"
                )
            )
        } else emptyList()

        val images = fallbackImgs.mapIndexed { idx, u -> MediaImageItem(index = idx + 1, url = u) }
        if (videos.isEmpty() && images.isEmpty()) {
            throw IllegalStateException(AppStrings.tr("No media found in Pin", "未在该 Pin 中找到媒体"))
        }

        return NativeSocialResult(
            platform = PlatformKind.PINTEREST,
            resolvedUrl = pageUrl,
            title = title,
            author = null,
            coverUrl = images.firstOrNull()?.url,
            videos = videos,
            images = images,
            referer = REFERER
        )
    }
}

/**
 * Native Instagram fallback extractor (handles /share/ redirects, embed/captioned, and GraphQL
 * for Photo & Carousel posts where yt-dlp throws "There is no video in this post").
 */
object InstagramExtractor {
    const val REFERER = "https://www.instagram.com/"
    private const val IG_APP_ID = "936619743392459"
    private const val GQL_DOC_ID = "8845758582119845"
    private val shortcodeRegex = Regex("""/(?:p|reel|reels|tv)/([A-Za-z0-9_-]+)""")
    private val shareRegex = Regex("""/share/(?:[^/]+/)?([A-Za-z0-9_-]+)""")

    fun isInstagram(url: String): Boolean {
        val host = runCatching { URI(url.trim()).host?.lowercase() }.getOrNull() ?: return false
        return host == "instagram.com" || host.endsWith(".instagram.com") ||
            host == "ddinstagram.com" || host.endsWith(".ddinstagram.com")
    }

    fun resolveShareUrl(url: String): String {
        return if (shareRegex.containsMatchIn(url)) {
            runCatching { HttpSafeReader.resolveRedirects(url, "curl/7.88.1") }.getOrDefault(url)
        } else {
            url
        }
    }

    fun extractShortcode(url: String): String? =
        shortcodeRegex.find(url)?.groupValues?.getOrNull(1)

    fun extract(rawUrl: String, cookieHeader: String? = null): NativeSocialResult {
        val resolved = resolveShareUrl(rawUrl)
        val code = extractShortcode(resolved)
            ?: throw IllegalStateException(AppStrings.tr("Could not extract Instagram post ID", "无法识别 Instagram 帖子 ID"))

        // Tier 1: Embed captioned HTML
        val embedRes = runCatching { fetchFromEmbed(code, cookieHeader) }.getOrNull()
        if (embedRes != null && (embedRes.videos.isNotEmpty() || embedRes.images.isNotEmpty())) {
            return embedRes
        }

        // Tier 2: GraphQL PolarisPostActionLoadPostQueryQuery
        val gqlRes = runCatching { fetchFromGraphQl(code, cookieHeader) }.getOrNull()
        if (gqlRes != null && (gqlRes.videos.isNotEmpty() || gqlRes.images.isNotEmpty())) {
            return gqlRes
        }

        throw IllegalStateException(
            AppStrings.tr(
                "Instagram post requires login or is unavailable. Sign in via Sniff Browser to download.",
                "Instagram 需要登录或内容不可用，请在「嗅探」浏览器登录一次后重试。"
            )
        )
    }

    private fun fetchFromEmbed(shortcode: String, cookieHeader: String?): NativeSocialResult {
        val embedUrl = "https://www.instagram.com/p/$shortcode/embed/captioned/"
        val conn = (URL(embedUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", HttpSafeReader.DESKTOP_UA)
            setRequestProperty("Referer", REFERER)
            setRequestProperty("Accept", "text/html,application/xhtml+xml")
            if (!cookieHeader.isNullOrBlank()) setRequestProperty("Cookie", cookieHeader)
        }
        val html = try {
            if (conn.responseCode !in 200..299) throw IllegalStateException("HTTP ${conn.responseCode}")
            HttpSafeReader.readText(conn)
        } finally {
            conn.disconnect()
        }

        val initMatch = Regex(""""init",\[\],\[(.*?)\]\],""").find(html)?.groupValues?.getOrNull(1)
        if (!initMatch.isNullOrBlank()) {
            val embedData = runCatching { JSONObject(initMatch) }.getOrNull()
            val ctxJson = embedData?.optString("contextJSON", "")?.takeIf { it.isNotBlank() }
            if (ctxJson != null) {
                val ctx = JSONObject(ctxJson)
                val gql = ctx.optJSONObject("gql_data")?.let {
                    it.optJSONObject("shortcode_media") ?: it.optJSONObject("xdt_shortcode_media")
                }
                if (gql != null) return parseGqlMedia(gql, shortcode)
            }
        }

        // Fallback: EmbeddedMediaImage from embed HTML
        val imgUrl = Regex("""class="EmbeddedMediaImage"[^>]+src="([^"]+)"""").find(html)
            ?.groupValues?.getOrNull(1)?.replace("&amp;", "&")
        val vidUrl = Regex(""""video_url"\s*:\s*"([^"]+)"""").find(html)
            ?.groupValues?.getOrNull(1)?.replace("\\u0026", "&")?.replace("\\/", "/")

        val videos = if (!vidUrl.isNullOrBlank()) {
            listOf(NativeVideoItem(vidUrl, AppStrings.tr("Original MP4", "原画 MP4"), "Instagram MP4"))
        } else emptyList()
        val images = if (!imgUrl.isNullOrBlank() && videos.isEmpty()) {
            listOf(MediaImageItem(1, imgUrl))
        } else emptyList()

        return NativeSocialResult(
            platform = PlatformKind.INSTAGRAM,
            resolvedUrl = "https://www.instagram.com/p/$shortcode/",
            title = "instagram_$shortcode",
            author = null,
            coverUrl = imgUrl,
            videos = videos,
            images = images,
            referer = REFERER
        )
    }

    private fun fetchFromGraphQl(shortcode: String, cookieHeader: String?): NativeSocialResult {
        val variables = """{"shortcode":"$shortcode","fetch_tagged_user_count":null,"hoisted_comment_id":null,"hoisted_reply_id":null}"""
        val lsd = "AVqbxe3J_YA"
        val body = "av=0&__d=www&__user=0&__a=1&__req=3&dpr=2&lsd=${URLEncoder.encode(lsd, "UTF-8")}" +
            "&fb_api_caller_class=RelayModern&fb_api_req_friendly_name=PolarisPostActionLoadPostQueryQuery" +
            "&variables=${URLEncoder.encode(variables, "UTF-8")}&server_timestamps=true&doc_id=$GQL_DOC_ID"
        val conn = (URL("https://www.instagram.com/graphql/query").openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("User-Agent", HttpSafeReader.DESKTOP_UA)
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            setRequestProperty("X-IG-App-ID", IG_APP_ID)
            setRequestProperty("X-FB-LSD", lsd)
            setRequestProperty("X-ASBD-ID", "129477")
            setRequestProperty("Referer", REFERER)
            if (!cookieHeader.isNullOrBlank()) setRequestProperty("Cookie", cookieHeader)
        }
        val respText = try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body) }
            if (conn.responseCode !in 200..299) throw IllegalStateException("GQL HTTP ${conn.responseCode}")
            HttpSafeReader.readText(conn)
        } finally {
            conn.disconnect()
        }
        val data = JSONObject(respText).optJSONObject("data") ?: throw IllegalStateException("GQL no data")
        val media = data.optJSONObject("xdt_shortcode_media")
            ?: data.optJSONObject("shortcode_media")
            ?: throw IllegalStateException("GQL post missing")
        return parseGqlMedia(media, shortcode)
    }

    private fun parseGqlMedia(media: JSONObject, shortcode: String): NativeSocialResult {
        val author = media.optJSONObject("owner")?.optString("username", "")?.trim()?.takeIf { it.isNotEmpty() }
        val caption = media.optJSONObject("edge_media_to_caption")
            ?.optJSONArray("edges")
            ?.optJSONObject(0)
            ?.optJSONObject("node")
            ?.optString("text", "")
            ?.lines()?.firstOrNull { it.isNotBlank() }?.take(64)?.trim()
        val title = caption?.takeIf { it.isNotBlank() } ?: "instagram_$shortcode"
        val cover = media.optString("display_url", "").takeIf { it.isNotBlank() }

        val videos = mutableListOf<NativeVideoItem>()
        val images = mutableListOf<MediaImageItem>()

        val edges = media.optJSONObject("edge_sidecar_to_children")?.optJSONArray("edges")
        if (edges != null && edges.length() > 0) {
            for (i in 0 until edges.length()) {
                val node = edges.optJSONObject(i)?.optJSONObject("node") ?: continue
                val isVid = node.optBoolean("is_video", false)
                if (isVid) {
                    val vu = node.optString("video_url", "").trim()
                    if (vu.isNotBlank()) {
                        videos += NativeVideoItem(vu, "Clip #${videos.size + 1} MP4", "Instagram Carousel Video")
                    }
                } else {
                    val iu = node.optString("display_url", "").trim()
                    if (iu.isNotBlank()) {
                        images += MediaImageItem(index = images.size + 1, url = iu)
                    }
                }
            }
        } else {
            val vu = media.optString("video_url", "").trim()
            if (vu.isNotBlank()) {
                videos += NativeVideoItem(vu, AppStrings.tr("Original MP4", "原画 MP4"), "Instagram MP4")
            } else if (!cover.isNullOrBlank()) {
                images += MediaImageItem(1, cover)
            }
        }

        return NativeSocialResult(
            platform = PlatformKind.INSTAGRAM,
            resolvedUrl = "https://www.instagram.com/p/$shortcode/",
            title = title,
            author = author,
            coverUrl = cover ?: images.firstOrNull()?.url,
            videos = videos,
            images = images,
            referer = REFERER
        )
    }
}

/**
 * Native Reddit helper & fallback extractor (resolves redd.it / v.redd.it / /r/.../s/... share links,
 * and handles i.redd.it image posts & multi-image Reddit galleries when yt-dlp finds no video).
 */
object RedditExtractor {
    const val REFERER = "https://www.reddit.com/"
    private val postIdRegex = Regex("""/(?:r/[^/]+/)?comments/([a-z0-9]+)""", RegexOption.IGNORE_CASE)
    private val shareLinkRegex = Regex("""/r/[^/]+/s/[A-Za-z0-9]+""")

    fun isReddit(url: String): Boolean {
        val host = runCatching { URI(url.trim()).host?.lowercase() }.getOrNull() ?: return false
        return host == "reddit.com" || host.endsWith(".reddit.com") || host == "redd.it" || host == "v.redd.it"
    }

    fun resolveShortOrShareUrl(url: String): String {
        val host = runCatching { URI(url.trim()).host?.lowercase() }.getOrNull().orEmpty()
        return if (host == "redd.it" || host == "v.redd.it" || shareLinkRegex.containsMatchIn(url)) {
            runCatching { HttpSafeReader.resolveRedirects(url) }.getOrDefault(url)
        } else {
            url
        }
    }

    fun extract(rawUrl: String, cookieHeader: String? = null): NativeSocialResult {
        val resolved = resolveShortOrShareUrl(rawUrl)
        val postId = postIdRegex.find(resolved)?.groupValues?.getOrNull(1)
            ?: throw IllegalStateException(AppStrings.tr("Could not extract Reddit post ID", "无法识别 Reddit 帖子 ID"))

        val jsonUrl = "https://www.reddit.com/comments/$postId.json?raw_json=1"
        val conn = (URL(jsonUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "android:com.joel.videodl:v2.0.3")
            setRequestProperty("Accept", "application/json")
            if (!cookieHeader.isNullOrBlank()) setRequestProperty("Cookie", cookieHeader)
        }
        val body = try {
            if (conn.responseCode !in 200..299) throw IllegalStateException("Reddit HTTP ${conn.responseCode}")
            HttpSafeReader.readText(conn)
        } finally {
            conn.disconnect()
        }
        val arr = JSONArray(body)
        val post = arr.optJSONObject(0)
            ?.optJSONObject("data")
            ?.optJSONArray("children")
            ?.optJSONObject(0)
            ?.optJSONObject("data")
            ?: throw IllegalStateException("Reddit post data missing")

        val title = post.optString("title", "reddit_$postId").trim()
        val sub = post.optString("subreddit_name_prefixed", "").takeIf { it.isNotBlank() }
        val images = mutableListOf<MediaImageItem>()
        val videos = mutableListOf<NativeVideoItem>()

        // 1. Multi-image gallery
        if (post.optBoolean("is_gallery", false)) {
            val items = post.optJSONObject("gallery_data")?.optJSONArray("items")
            val meta = post.optJSONObject("media_metadata")
            if (items != null && meta != null) {
                for (i in 0 until items.length()) {
                    val mid = items.optJSONObject(i)?.optString("media_id", "") ?: continue
                    val s = meta.optJSONObject(mid)?.optJSONObject("s") ?: continue
                    val u = s.optString("u", "").ifBlank { s.optString("gif", "") }.replace("&amp;", "&")
                    if (u.isNotBlank()) {
                        images += MediaImageItem(index = images.size + 1, url = u, width = s.optInt("x", 0), height = s.optInt("y", 0))
                    }
                }
            }
        }

        // 2. Single image / GIF
        val directUrl = post.optString("url", "").trim()
        if (images.isEmpty() && (directUrl.contains("i.redd.it") || directUrl.matches(Regex("""(?i).*\.(jpg|jpeg|png|gif|webp)(\?.*)?""")))) {
            images += MediaImageItem(1, directUrl)
        }

        // 3. Reddit video fallback
        val fallbackVid = post.optJSONObject("secure_media")
            ?.optJSONObject("reddit_video")
            ?.optString("fallback_url", "")
            ?.substringBefore('?')
        if (!fallbackVid.isNullOrBlank()) {
            videos += NativeVideoItem(fallbackVid, AppStrings.tr("Reddit Video MP4", "Reddit 视频 MP4"), "v.redd.it MP4")
        }

        if (images.isEmpty() && videos.isEmpty()) {
            throw IllegalStateException(AppStrings.tr("No media found in Reddit post", "该 Reddit 帖子无可用媒体"))
        }
        return NativeSocialResult(
            platform = PlatformKind.REDDIT,
            resolvedUrl = resolved,
            title = title,
            author = sub,
            coverUrl = images.firstOrNull()?.url,
            videos = videos,
            images = images,
            referer = REFERER
        )
    }
}
