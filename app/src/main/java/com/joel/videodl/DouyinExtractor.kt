package com.joel.videodl

import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder

data class DouyinImageItem(
    val index: Int,
    val width: Int,
    val height: Int,
    val imageUrl: String,
    val ext: String,
    val liveVideoUrl: String?
)

data class DouyinResult(
    val awemeId: String,
    val title: String,
    val author: String?,
    val coverUrl: String?,
    val durationSec: Int,
    val videoId: String?,
    val rawPlayUrl: String?,
    val isImagePost: Boolean,
    val images: List<DouyinImageItem> = emptyList(),
    val musicUrl: String? = null
)

object DouyinExtractor {
    const val IPHONE_UA =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1"
    const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/139.0.0.0 Safari/537.36"
    const val REFERER = "https://www.douyin.com/"

    private const val TIMEOUT_MS = 15_000
    private const val TTWID_TTL_MS = 30L * 60L * 1000L
    private const val TTWID_REGISTER_URL = "https://ttwid.bytedance.com/ttwid/union/register/"

    private val awemePathRegex = Regex("""/(?:video|note|slides)/(\d{8,})""")
    private val awemeQueryRegex = Regex("""[?&](?:modal_id|vid|aweme_id|item_id)=(\d{8,})""")
    private val routerDataRegex = Regex(
        """window\._ROUTER_DATA\s*=\s*(\{.*?\})\s*;?\s*</script>""",
        RegexOption.DOT_MATCHES_ALL
    )
    private val renderDataRegex = Regex(
        """<script[^>]*id="RENDER_DATA"[^>]*>(.*?)</script>""",
        RegexOption.DOT_MATCHES_ALL
    )
    private val ttwidCookieRegex = Regex("""ttwid=([^;]+)""")

    @Volatile
    var cachedTtwid: String? = null
        private set

    @Volatile
    private var cachedTtwidAtMs: Long = 0L

    fun isDouyin(url: String): Boolean {
        val host = try {
            URI(url.trim()).host?.lowercase()
        } catch (_: Exception) {
            null
        } ?: return false
        return host == "douyin.com" ||
            host.endsWith(".douyin.com") ||
            host == "iesdouyin.com" ||
            host.endsWith(".iesdouyin.com") ||
            host == "amemv.com" ||
            host.endsWith(".amemv.com")
    }

    fun extractAwemeId(url: String): String? {
        awemePathRegex.find(url)?.groupValues?.getOrNull(1)?.let { return it }
        awemeQueryRegex.find(url)?.groupValues?.getOrNull(1)?.let { return it }
        return null
    }

    fun resolveShortLink(url: String): String {
        val initialHost = try {
            URI(url.trim()).host?.lowercase()
        } catch (_: Exception) {
            null
        }
        if (initialHost != "v.douyin.com" && initialHost != "amemv.com") {
            return url
        }

        var current = url.trim()
        repeat(4) {
            if (extractAwemeId(current) != null) {
                return current
            }
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                requestMethod = "GET"
                setRequestProperty("User-Agent", IPHONE_UA)
            }
            try {
                val code = conn.responseCode
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    val location = conn.getHeaderField("Location")?.takeIf { it.isNotBlank() }
                        ?: return current
                    current = try {
                        URI(current).resolve(location).toString()
                    } catch (_: Exception) {
                        location
                    }
                    if (extractAwemeId(current) != null) {
                        return current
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

    fun registerTtwid(): String? {
        val now = System.currentTimeMillis()
        val existing = cachedTtwid
        if (!existing.isNullOrBlank() && (now - cachedTtwidAtMs) < TTWID_TTL_MS) {
            return existing
        }

        val payload =
            """{"region":"cn","aid":1768,"needFid":false,"service":"www.ixigua.com","migrate_info":{"ticket":"","source":"node"},"cbUrlProtocol":"https","union":true}"""
        val conn = (URL(TTWID_REGISTER_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("User-Agent", IPHONE_UA)
        }
        return try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload)
            }
            conn.responseCode
            val setCookies = conn.headerFields.entries
                .filter { it.key != null && it.key.equals("Set-Cookie", ignoreCase = true) }
                .flatMap { it.value.orEmpty() }
            var extracted: String? = null
            for (cookie in setCookies) {
                val match = ttwidCookieRegex.find(cookie)
                if (match != null) {
                    extracted = match.groupValues[1]
                    break
                }
            }
            if (!extracted.isNullOrBlank()) {
                cachedTtwid = extracted
                cachedTtwidAtMs = System.currentTimeMillis()
            }
            extracted
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    fun parseRouterData(html: String): DouyinResult? {
        val jsonText = routerDataRegex.find(html)?.groupValues?.getOrNull(1) ?: return null
        val root = try {
            JSONObject(jsonText)
        } catch (_: Exception) {
            return null
        }

        val itemList = findItemList(root) ?: return null
        if (itemList.length() == 0) return null
        val item = itemList.optJSONObject(0) ?: return null
        return parseAwemeItem(item)
    }

    fun parseRenderData(html: String): DouyinResult? {
        val encoded = renderDataRegex.find(html)?.groupValues?.getOrNull(1)?.trim() ?: return null
        val jsonText = try {
            URLDecoder.decode(encoded, "UTF-8")
        } catch (_: Exception) {
            encoded
        }
        val root = try {
            JSONObject(jsonText)
        } catch (_: Exception) {
            return null
        }
        val itemList = findItemList(root)
        if (itemList != null && itemList.length() > 0) {
            itemList.optJSONObject(0)?.let { return parseAwemeItem(it) }
        }
        val awemeDetail = findObjectForKey(root, "awemeDetail")
            ?: findObjectForKey(root, "aweme_detail")
            ?: return null
        return parseAwemeItem(awemeDetail)
    }

    private fun cleanImageUrl(urls: JSONArray?): Pair<String, String>? {
        if (urls == null) return null
        val candidates = mutableListOf<String>()
        for (i in 0 until urls.length()) {
            val u = urls.optString(i, "").trim()
            if (u.isNotEmpty() && !u.contains("tplv-dy-water")) {
                candidates += u
            }
        }
        if (candidates.isEmpty()) return null
        val pick = candidates.firstOrNull {
            val l = it.lowercase()
            l.contains(".jpeg") || l.contains(".jpg")
        } ?: candidates.firstOrNull {
            it.lowercase().contains(".png")
        } ?: candidates.first()
        val l = pick.lowercase()
        val ext = when {
            l.contains(".jpeg") || l.contains(".jpg") -> "jpg"
            l.contains(".png") -> "png"
            l.contains(".webp") -> "webp"
            else -> "jpg"
        }
        return pick to ext
    }

    private fun isBogusAudioPlayUrl(url: String): Boolean {
        val l = url.lowercase()
        return l.contains(".mp3") || l.contains(".m4a") || l.contains("ies-music")
    }

    private fun extractEmbeddedAudioFromPlayUrl(playUrl: String): String? {
        return try {
            val query = URI(playUrl).rawQuery.orEmpty()
            query.split('&').firstNotNullOfOrNull { pair ->
                val (k, v) = pair.split('=', limit = 2).let {
                    if (it.size == 2) it[0] to URLDecoder.decode(it[1], "UTF-8") else return@firstNotNullOfOrNull null
                }
                if (k == "video_id" && (v.startsWith("http://") || v.startsWith("https://")) && isBogusAudioPlayUrl(v)) {
                    v
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseAwemeItem(item: JSONObject): DouyinResult {
        val awemeId = item.optString("aweme_id", "").ifBlank { item.optString("awemeId", "") }.trim()
        val title = item.optString("desc", "").trim().ifEmpty { "抖音作品" }
        val author = item.optJSONObject("author")
            ?.optString("nickname", "")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        val images = mutableListOf<DouyinImageItem>()
        val imagesArr = item.optJSONArray("images")
        if (imagesArr != null) {
            for (i in 0 until imagesArr.length()) {
                val im = imagesArr.optJSONObject(i) ?: continue
                val (imageUrl, ext) = cleanImageUrl(im.optJSONArray("url_list")) ?: continue
                val liveUrls = im.optJSONObject("video")?.optJSONObject("play_addr")?.optJSONArray("url_list")
                var liveUrl: String? = null
                if (liveUrls != null) {
                    for (j in 0 until liveUrls.length()) {
                        val u = liveUrls.optString(j, "").trim()
                        if (u.isNotEmpty() && !isBogusAudioPlayUrl(u)) {
                            liveUrl = u.replace("/playwm/", "/play/")
                            break
                        }
                    }
                }
                images += DouyinImageItem(
                    index = i + 1,
                    width = im.optInt("width", 0),
                    height = im.optInt("height", 0),
                    imageUrl = imageUrl,
                    ext = ext,
                    liveVideoUrl = liveUrl
                )
            }
        }

        var musicUrl = item.optJSONObject("music")
            ?.optJSONObject("play_url")
            ?.optJSONArray("url_list")
            ?.let { arr ->
                (0 until arr.length()).firstNotNullOfOrNull { idx ->
                    arr.optString(idx, "").trim().takeIf { it.isNotEmpty() }
                }
            }

        val video = item.optJSONObject("video")
        val coverUrl = cleanImageUrl(video?.optJSONObject("origin_cover")?.optJSONArray("url_list"))?.first
            ?: cleanImageUrl(video?.optJSONObject("cover")?.optJSONArray("url_list"))?.first
            ?: images.firstOrNull()?.imageUrl

        val durationSec = ((video?.optLong("duration", 0L) ?: 0L) / 1000L).toInt().coerceAtLeast(0)

        val playAddr = video?.optJSONObject("play_addr")
        val rawVideoId = playAddr?.optString("uri", "")?.trim()?.takeIf { it.isNotEmpty() }
        val rawPlayUrl = playAddr?.optJSONArray("url_list")?.optString(0, "")?.trim()?.takeIf { it.isNotEmpty() }

        if (musicUrl.isNullOrBlank() && !rawPlayUrl.isNullOrBlank()) {
            musicUrl = extractEmbeddedAudioFromPlayUrl(rawPlayUrl)
        }

        val bogusPlay = rawPlayUrl?.let(::isBogusAudioPlayUrl) == true ||
            rawVideoId?.let(::isBogusAudioPlayUrl) == true
        val effectiveVideoId = if (bogusPlay && images.isNotEmpty()) null else rawVideoId
        val effectivePlayUrl = if (bogusPlay && images.isNotEmpty()) null else rawPlayUrl

        val awemeType = item.optInt("aweme_type", 0)
        val isImagePost = (images.isNotEmpty() || awemeType == 68) && effectiveVideoId.isNullOrBlank() && effectivePlayUrl.isNullOrBlank()

        return DouyinResult(
            awemeId = awemeId,
            title = title,
            author = author,
            coverUrl = coverUrl,
            durationSec = durationSec,
            videoId = effectiveVideoId,
            rawPlayUrl = effectivePlayUrl,
            isImagePost = isImagePost,
            images = images,
            musicUrl = musicUrl
        )
    }

    private fun findObjectForKey(node: Any?, keyName: String): JSONObject? {
        when (node) {
            is JSONObject -> {
                val direct = node.optJSONObject(keyName)
                if (direct != null) return direct
                val keys = node.keys()
                while (keys.hasNext()) {
                    val found = findObjectForKey(node.opt(keys.next()), keyName)
                    if (found != null) return found
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    val found = findObjectForKey(node.opt(i), keyName)
                    if (found != null) return found
                }
            }
        }
        return null
    }

    private fun findItemList(node: Any?): JSONArray? {
        when (node) {
            is JSONObject -> {
                val direct = node.optJSONArray("item_list")
                if (direct != null) return direct
                val keys = node.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val found = findItemList(node.opt(key))
                    if (found != null) return found
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    val found = findItemList(node.opt(i))
                    if (found != null) return found
                }
            }
        }
        return null
    }

    fun extract(inputUrl: String): DouyinResult {
        val resolvedUrl = resolveShortLink(inputUrl)
        val awemeId = extractAwemeId(resolvedUrl)
            ?: throw IllegalStateException("无法识别抖音作品 ID")

        val preferNote = resolvedUrl.contains("/note/") || resolvedUrl.contains("/slides/") || inputUrl.contains("/note/")
        val kinds = if (preferNote) listOf("note", "video") else listOf("video", "note")

        var result: DouyinResult? = null
        val ttwid = registerTtwid()
        for (kind in kinds) {
            result = fetchAndParse("https://www.iesdouyin.com/share/$kind/$awemeId/", ttwid)
            if (result != null) break
        }
        if (result == null) {
            cachedTtwid = null
            cachedTtwidAtMs = 0L
            val freshTtwid = registerTtwid()
            for (kind in kinds) {
                result = fetchAndParse("https://www.iesdouyin.com/share/$kind/$awemeId/", freshTtwid)
                if (result != null) break
            }
        }
        if (result == null) {
            for (kind in kinds) {
                result = fetchDesktopRenderData("https://www.douyin.com/$kind/$awemeId", ttwid)
                if (result != null) break
            }
        }
        return result
            ?: throw IllegalStateException("抖音页面未返回作品数据（可能已删除或设为私密）")
    }

    private fun fetchAndParse(shareUrl: String, ttwid: String?): DouyinResult? {
        val conn = (URL(shareUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            requestMethod = "GET"
            setRequestProperty("User-Agent", IPHONE_UA)
            setRequestProperty("Referer", REFERER)
            if (!ttwid.isNullOrBlank()) {
                setRequestProperty("Cookie", "ttwid=$ttwid")
            }
        }
        return try {
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            val html = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: return null
            parseRouterData(html)
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchDesktopRenderData(webUrl: String, ttwid: String?): DouyinResult? {
        val conn = (URL(webUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            requestMethod = "GET"
            setRequestProperty("User-Agent", DESKTOP_UA)
            setRequestProperty("Referer", REFERER)
            if (!ttwid.isNullOrBlank()) {
                setRequestProperty("Cookie", "ttwid=$ttwid")
            }
        }
        return try {
            val stream = if (conn.responseCode in 200..299) conn.inputStream else return null
            val html = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            parseRenderData(html)
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    fun buildPlayUrl(r: DouyinResult, ratio: String): String {
        val vid = r.videoId
        return if (!vid.isNullOrBlank()) {
            "https://aweme.snssdk.com/aweme/v1/play/?line=0&ratio=$ratio&video_id=$vid"
        } else {
            r.rawPlayUrl?.replace("playwm", "play")
                ?: r.musicUrl
                ?: throw IllegalStateException("未找到可用的抖音播放地址")
        }
    }
}
