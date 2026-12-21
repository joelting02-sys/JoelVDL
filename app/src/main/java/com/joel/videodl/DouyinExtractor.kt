package com.joel.videodl

import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap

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
    val musicUrl: String? = null,
    val isStory: Boolean = false,
    val livePhotoCount: Int = 0,
    val bestDirectVideoUrl: String? = null,
    val width: Int = 0,
    val height: Int = 0
)

data class DouyinProfileMeta(
    val secUserId: String,
    val nickname: String,
    val avatarUrl: String?,
    val signature: String,
    val awemeCount: Long,
    val followerCount: Long,
    val totalFavorited: Long,
    val profileUrl: String
)

data class DouyinProfileWork(
    val awemeId: String,
    val url: String,
    val title: String,
    val author: String,
    val coverUrl: String?,
    val durationSec: Int,
    val createTimeSec: Long,
    val diggCount: Long,
    val isNote: Boolean,
    val isStory: Boolean,
    val hasLivePhoto: Boolean,
    val livePhotoCount: Int,
    val imageCount: Int,
    val cachedResult: DouyinResult
)

data class DouyinProfilePage(
    val meta: DouyinProfileMeta?,
    val works: List<DouyinProfileWork>,
    val hasMore: Boolean,
    val maxCursor: Long
)

data class DouyinCookieBundle(
    val cookieHeader: String,
    val isLoggedIn: Boolean,
    val uifid: String,
    val msToken: String,
    val hasTtwid: Boolean
)

object DouyinExtractor {
    const val IPHONE_UA =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1"
    const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/139.0.0.0 Safari/537.36"
    const val REFERER = "https://www.douyin.com/"
    const val WEB_REFERER = "https://www.douyin.com/?recommend=1"

    private const val TIMEOUT_MS = 18_000
    private const val TTWID_TTL_MS = 30L * 60L * 1000L
    private const val POST_CACHE_TTL_MS = 5L * 60L * 1000L
    private const val TTWID_REGISTER_URL = "https://ttwid.bytedance.com/ttwid/union/register/"
    private const val DETAIL_API_URL = "https://www.douyin.com/aweme/v1/web/aweme/detail/"
    private const val SLIDESINFO_API_URL = "https://www.iesdouyin.com/web/api/v2/aweme/slidesinfo/"
    private const val PROFILE_META_API_URL = "https://www.douyin.com/aweme/v1/web/user/profile/other/"
    private const val PROFILE_POSTS_API_URL = "https://www.douyin.com/aweme/v1/web/aweme/post/"

    private val awemePathRegex = Regex("""/(?:share/)?(?:video|note|slides|story|moment)/(\d{8,})""")
    private val awemeQueryRegex = Regex("""[?&](?:modal_id|vid|aweme_id|item_id|item_ids)=(\d{8,})""")
    private val secUserPathRegex = Regex("""/(?:share/)?user/([A-Za-z0-9_-]{8,256})""")
    private val routerDataRegex = Regex(
        """window\._ROUTER_DATA\s*=\s*(\{.*?\})\s*;?\s*</script>""",
        RegexOption.DOT_MATCHES_ALL
    )
    private val renderDataRegex = Regex(
        """<script[^>]*id="RENDER_DATA"[^>]*>(.*?)</script>""",
        RegexOption.DOT_MATCHES_ALL
    )
    private val ttwidCookieRegex = Regex("""ttwid=([^;]+)""")
    private val canonicalIesRegex = Regex("""^/share/(?:video|note|slides|story|moment|user)/[^/]+""")

    private val postCache = ConcurrentHashMap<String, Pair<Long, DouyinResult>>()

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

    fun isShortLink(url: String): Boolean {
        val uri = try {
            URI(url.trim())
        } catch (_: Exception) {
            return false
        }
        val host = uri.host?.lowercase() ?: return false
        if (host == "v.douyin.com" || host == "amemv.com" || host.endsWith(".amemv.com")) {
            return true
        }
        if (host == "iesdouyin.com" || host.endsWith(".iesdouyin.com")) {
            return !canonicalIesRegex.containsMatchIn(uri.rawPath.orEmpty())
        }
        return false
    }

    fun extractAwemeId(url: String): String? {
        awemePathRegex.find(url)?.groupValues?.getOrNull(1)?.let { return it }
        awemeQueryRegex.find(url)?.groupValues?.getOrNull(1)?.let { return it }
        return null
    }

    fun extractSecUserId(url: String): String? {
        if (!isDouyin(url)) return null
        if (awemeQueryRegex.containsMatchIn(url)) return null
        val path = try {
            URI(url.trim()).rawPath.orEmpty()
        } catch (_: Exception) {
            url
        }
        return secUserPathRegex.find(path)?.groupValues?.getOrNull(1)
    }

    fun isProfileUrl(url: String): Boolean = isDouyin(url) && extractSecUserId(url) != null

    fun urlPrefersStory(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("/story/") || lower.contains("/moment/")
    }

    fun urlPrefersNote(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("/note/") || lower.contains("/slides/") ||
            lower.contains("/story/") || lower.contains("/moment/")
    }

    fun primeCache(results: List<DouyinResult>) {
        val now = System.currentTimeMillis()
        postCache.entries.removeIf { (now - it.value.first) > POST_CACHE_TTL_MS }
        for (r in results) {
            if (r.awemeId.isNotBlank()) {
                postCache[r.awemeId] = now to r
            }
        }
    }

    fun getCached(awemeId: String): DouyinResult? {
        val entry = postCache[awemeId] ?: return null
        if ((System.currentTimeMillis() - entry.first) > POST_CACHE_TTL_MS) {
            postCache.remove(awemeId)
            return null
        }
        return entry.second
    }

    fun invalidateCache(urlOrId: String) {
        val trimmed = urlOrId.trim()
        if (trimmed.isEmpty()) return
        val id = if (trimmed.all { it.isDigit() }) trimmed else extractAwemeId(trimmed) ?: return
        postCache.remove(id)
    }

    fun resolveShortLink(url: String): String {
        val trimmed = url.trim()
        if (!isShortLink(trimmed)) {
            return trimmed
        }

        var current = trimmed
        var best = trimmed
        repeat(8) {
            if (extractAwemeId(current) != null || extractSecUserId(current) != null) {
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
                        ?: return best
                    val next = try {
                        URI(current).resolve(location).toString()
                    } catch (_: Exception) {
                        location
                    }
                    if (extractAwemeId(next) != null || extractSecUserId(next) != null) {
                        return next
                    }
                    val nextLower = next.lowercase()
                    if (nextLower.contains("passport.douyin.com") || nextLower.contains("/login")) {
                        return best
                    }
                    best = next
                    current = next
                } else {
                    return best
                }
            } catch (_: Exception) {
                return best
            } finally {
                conn.disconnect()
            }
        }
        return best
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

    fun prepareCookieBundle(userCookieHeader: String?, fetchTtwidIfMissing: Boolean = false): DouyinCookieBundle {
        val map = LinkedHashMap<String, Pair<String, String>>() // lower -> (origKey, value)
        if (!userCookieHeader.isNullOrBlank()) {
            for (part in userCookieHeader.split(';')) {
                val trimmed = part.trim()
                val eq = trimmed.indexOf('=')
                if (eq <= 0) continue
                val key = trimmed.substring(0, eq).trim()
                val value = trimmed.substring(eq + 1).trim()
                if (key.isEmpty()) continue
                val lower = key.lowercase()
                val prev = map[lower]
                if (prev == null || (prev.second.isEmpty() && value.isNotEmpty())) {
                    map[lower] = key to value
                }
            }
        }
        var hasTtwid = map["ttwid"]?.second?.isNotEmpty() == true
        if (!hasTtwid && fetchTtwidIfMissing) {
            val ttwid = registerTtwid()
            if (!ttwid.isNullOrBlank()) {
                map["ttwid"] = "ttwid" to ttwid
                hasTtwid = true
            }
        }
        val isLoggedIn = listOf("sessionid", "sessionid_ss", "uid_tt", "sid_tt", "sid_guard").any {
            map[it]?.second?.isNotEmpty() == true
        }
        val uifid = map["uifid"]?.second.orEmpty()
        val msToken = map["mstoken"]?.second.orEmpty()
        val header = map.values.joinToString("; ") { "${it.first}=${it.second}" }
        return DouyinCookieBundle(
            cookieHeader = header,
            isLoggedIn = isLoggedIn,
            uifid = uifid,
            msToken = msToken,
            hasTtwid = hasTtwid
        )
    }

    private fun baseWebParams(uifid: String, msToken: String, versionCode: String = "290100", versionName: String = "29.1.0"): MutableList<Pair<String, String>> =
        mutableListOf(
            "device_platform" to "webapp",
            "aid" to "6383",
            "channel" to "channel_pc_web",
            "update_version_code" to "170400",
            "pc_client_type" to "1",
            "pc_libra_divert" to "Mac",
            "support_h265" to "1",
            "support_dash" to "1",
            "version_code" to versionCode,
            "version_name" to versionName,
            "cookie_enabled" to "true",
            "screen_width" to "1536",
            "screen_height" to "864",
            "browser_language" to "zh-CN",
            "browser_platform" to "MacIntel",
            "browser_name" to "Chrome",
            "browser_version" to "146.0.0.0",
            "browser_online" to "true",
            "engine_name" to "Blink",
            "engine_version" to "146.0.0.0",
            "os_name" to "Mac OS",
            "os_version" to "10.15.7",
            "cpu_core_num" to "16",
            "device_memory" to "8",
            "platform" to "PC",
            "downlink" to "10",
            "effective_type" to "4g",
            "round_trip_time" to "200",
            "uifid" to uifid,
            "msToken" to msToken
        )

    private fun signedWebGet(endpoint: String, extraParams: List<Pair<String, String>>, referer: String, bundle: DouyinCookieBundle, versionCode: String = "290100", versionName: String = "29.1.0"): JSONObject {
        val params = baseWebParams(bundle.uifid, bundle.msToken, versionCode, versionName)
        val msIdx = params.indexOfFirst { it.first == "msToken" }
        if (msIdx >= 0) {
            val ms = params.removeAt(msIdx)
            params.addAll(extraParams)
            params.add(ms)
        } else {
            params.addAll(extraParams)
        }
        val rawQuery = DouyinSign.encodePairsWebSign(params)
        val signedQuery = DouyinSign.signDouyinWebQuery(endpoint, rawQuery, "", DouyinSign.WEB_CHROME_UA)
        val conn = (URL("$endpoint?$signedQuery").openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            requestMethod = "GET"
            setRequestProperty("User-Agent", DouyinSign.WEB_CHROME_UA)
            setRequestProperty("Referer", referer)
            setRequestProperty("Accept", "application/json, text/plain, */*")
            setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
            if (bundle.cookieHeader.isNotBlank()) {
                setRequestProperty("Cookie", bundle.cookieHeader)
            }
            if (bundle.uifid.isNotBlank()) {
                setRequestProperty("uifid", bundle.uifid)
            }
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code == 401 || code == 403) {
                throw IllegalStateException("抖音接口需要登录或 Cookie 已失效 (HTTP $code)")
            }
            if (code !in 200..299) {
                throw IllegalStateException("抖音接口请求失败 (HTTP $code)")
            }
            if (body.isBlank()) {
                throw IllegalStateException("抖音接口返回空响应（可能需要登录抖音或完成验证）")
            }
            val lower = body.trimStart().lowercase()
            if (lower.startsWith("<!doctype") || lower.startsWith("<html")) {
                throw IllegalStateException("抖音触发了登录或安全验证，请点击「登录抖音」后重试")
            }
            val root = JSONObject(body)
            checkApiStatus(root)
            root
        } finally {
            conn.disconnect()
        }
    }

    private fun checkApiStatus(root: JSONObject) {
        if (root.has("status_code")) {
            val code = root.optInt("status_code", 0)
            if (code != 0) {
                val msg = root.optString("status_msg", "").trim()
                val suffix = if (msg.isNotEmpty()) " ($msg)" else ""
                throw IllegalStateException("抖音接口返回 status_code=$code$suffix")
            }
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
            if (u.isEmpty()) continue
            val lower = u.lowercase()
            if (!lower.contains("tplv-dy-water") && !lower.contains("watermark")) {
                candidates += u
            }
        }
        if (candidates.isEmpty()) return null
        // Reverse preference matching TikTokDownloader IMAGE_INDEX = -1.
        val pick = candidates.lastOrNull {
            val l = it.lowercase()
            l.contains(".jpeg") || l.contains(".jpg")
        } ?: candidates.lastOrNull {
            it.lowercase().contains(".png")
        } ?: candidates.last()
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

    private fun pickVideoUrlFromList(arr: JSONArray?): String? {
        if (arr == null) return null
        for (i in arr.length() - 1 downTo 0) {
            val u = arr.optString(i, "").trim()
            if (u.isNotEmpty() && !isBogusAudioPlayUrl(u)) {
                return u.replace("/playwm/", "/play/")
            }
        }
        return null
    }

    private data class RankedVideo(
        val width: Int,
        val height: Int,
        val durationSec: Int,
        val uri: String?,
        val playUrl: String
    )

    private fun videoCodecTier(isBytevc1: Int, isH265: Int): Long = when {
        isBytevc1 >= 2 || isH265 >= 2 -> 0L // ByteVC2 (bvc2) — unsupported by OS decoders
        isBytevc1 == 1 || isH265 == 1 -> 1L // HEVC / H.265
        else -> 2L                          // H.264 / AVC1 — universally playable
    }

    private fun extractBestVideo(videoObj: JSONObject?): RankedVideo? {
        if (videoObj == null) return null
        val durSec = ((videoObj.optLong("duration", 0L)) / 1000L).toInt().coerceAtLeast(0)
        val fallbackW = videoObj.optInt("width", 0)
        val fallbackH = videoObj.optInt("height", 0)
        val uri = videoObj.optJSONObject("play_addr_h264")
            ?.optString("uri", "")
            ?.trim()
            ?.takeIf { it.isNotEmpty() && !isBogusAudioPlayUrl(it) }
            ?: videoObj.optJSONObject("play_addr")
                ?.optString("uri", "")
                ?.trim()
                ?.takeIf { it.isNotEmpty() && !isBogusAudioPlayUrl(it) }

        var bestKey: LongArray? = null
        var bestItem: RankedVideo? = null
        fun consider(key: LongArray, candidate: RankedVideo) {
            val better = bestKey == null ||
                (0 until key.size).firstOrNull { k -> key[k] != bestKey!![k] }?.let { k -> key[k] > bestKey!![k] } == true
            if (better) {
                bestKey = key
                bestItem = candidate
            }
        }

        val bitRateArr = videoObj.optJSONArray("bit_rate")
        if (bitRateArr != null) {
            for (i in 0 until bitRateArr.length()) {
                val entry = bitRateArr.optJSONObject(i) ?: continue
                val playAddr = entry.optJSONObject("play_addr") ?: continue
                val url = pickVideoUrlFromList(playAddr.optJSONArray("url_list")) ?: continue
                val tier = videoCodecTier(entry.optInt("is_bytevc1", 0), entry.optInt("is_h265", 0))
                val w = playAddr.optInt("width", fallbackW)
                val h = playAddr.optInt("height", fallbackH)
                val fps = entry.optLong("FPS", entry.optLong("fps", 0L))
                val br = entry.optLong("bit_rate", 0L)
                val dataSize = playAddr.optLong("data_size", 0L)
                consider(
                    longArrayOf(tier, maxOf(w, h).toLong(), fps, br, dataSize),
                    RankedVideo(w, h, durSec, uri, url)
                )
            }
        }

        videoObj.optJSONObject("play_addr_h264")?.let { addr ->
            pickVideoUrlFromList(addr.optJSONArray("url_list"))?.let { url ->
                val w = addr.optInt("width", fallbackW)
                val h = addr.optInt("height", fallbackH)
                val dataSize = addr.optLong("data_size", 0L)
                consider(
                    longArrayOf(2L, maxOf(w, h).toLong(), 0L, 0L, dataSize),
                    RankedVideo(w, h, durSec, uri, url)
                )
            }
        }

        videoObj.optJSONObject("play_addr")?.let { addr ->
            pickVideoUrlFromList(addr.optJSONArray("url_list"))?.let { url ->
                val tier = videoCodecTier(videoObj.optInt("is_bytevc1", 0), videoObj.optInt("is_h265", 0))
                val w = addr.optInt("width", fallbackW)
                val h = addr.optInt("height", fallbackH)
                val dataSize = addr.optLong("data_size", 0L)
                consider(
                    longArrayOf(tier, maxOf(w, h).toLong(), 0L, 0L, dataSize),
                    RankedVideo(w, h, durSec, uri, url)
                )
            }
        }

        if (bestItem != null) return bestItem

        if (!uri.isNullOrBlank() && !uri.startsWith("http://") && !uri.startsWith("https://")) {
            val synthesized = "https://aweme.snssdk.com/aweme/v1/play/?video_id=${DouyinMobileApi.quotePlus(uri)}&ratio=default&line=0"
            return RankedVideo(
                width = fallbackW,
                height = fallbackH,
                durationSec = durSec,
                uri = uri,
                playUrl = synthesized
            )
        }
        return null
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

    fun parseAwemeItem(item: JSONObject): DouyinResult {
        val awemeId = item.optString("aweme_id", "").ifBlank { item.optString("awemeId", "") }.trim()
        val title = item.optString("desc", "")
            .lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
            ?.take(80)
            ?: "抖音作品"
        val author = item.optJSONObject("author")
            ?.optString("nickname", "")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        val images = mutableListOf<DouyinImageItem>()
        val imagesArr = item.optJSONArray("images")
        if (imagesArr != null) {
            for (i in 0 until imagesArr.length()) {
                val im = imagesArr.optJSONObject(i) ?: continue
                val picked = cleanImageUrl(im.optJSONArray("url_list"))
                    ?: cleanImageUrl(im.optJSONArray("download_url_list"))
                    ?: continue
                val liveUrl = extractBestVideo(im.optJSONObject("video"))?.playUrl
                images += DouyinImageItem(
                    index = i + 1,
                    width = im.optInt("width", 0),
                    height = im.optInt("height", 0),
                    imageUrl = picked.first,
                    ext = picked.second,
                    liveVideoUrl = liveUrl
                )
            }
        }

        val awemeType = item.optInt("aweme_type", 0)
        val isStory = awemeType in setOf(51, 53, 61, 122, 150) ||
            item.optInt("story_ttl", 0) > 0 ||
            item.optBoolean("is_story", false) ||
            item.optInt("is_24_story", 0) == 1 ||
            item.optInt("is_25_story", 0) == 1 ||
            item.optBoolean("is_25_story", false) ||
            (!item.isNull("story_info") && item.optJSONObject("story_info") != null)

        var musicUrl = item.optJSONObject("music")
            ?.optJSONObject("play_url")
            ?.optJSONArray("url_list")
            ?.let { arr ->
                (0 until arr.length()).firstNotNullOfOrNull { idx ->
                    arr.optString(idx, "").trim().takeIf { it.isNotEmpty() }
                }
            }

        val videoObj = item.optJSONObject("video")
        val rawPlayCandidate = videoObj?.optJSONObject("play_addr")
            ?.optJSONArray("url_list")
            ?.optString(0, "")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        if (musicUrl.isNullOrBlank() && !rawPlayCandidate.isNullOrBlank()) {
            musicUrl = extractEmbeddedAudioFromPlayUrl(rawPlayCandidate)
        }

        val coverUrl = cleanImageUrl(videoObj?.optJSONObject("origin_cover")?.optJSONArray("url_list"))?.first
            ?: cleanImageUrl(videoObj?.optJSONObject("cover")?.optJSONArray("url_list"))?.first
            ?: images.firstOrNull()?.imageUrl

        val bestVideo = if (images.isEmpty()) extractBestVideo(videoObj) else null
        val isImagePost = (images.isNotEmpty() || awemeType == 2 || awemeType == 68) && bestVideo == null
        val livePhotoCount = images.count { !it.liveVideoUrl.isNullOrBlank() }

        return DouyinResult(
            awemeId = awemeId,
            title = title,
            author = author,
            coverUrl = coverUrl,
            durationSec = bestVideo?.durationSec ?: 0,
            videoId = bestVideo?.uri,
            rawPlayUrl = bestVideo?.playUrl,
            isImagePost = isImagePost,
            images = images,
            musicUrl = musicUrl,
            isStory = isStory,
            livePhotoCount = livePhotoCount,
            bestDirectVideoUrl = bestVideo?.playUrl,
            width = bestVideo?.width ?: 0,
            height = bestVideo?.height ?: 0
        )
    }

    fun parseProfileMetaJson(json: String): DouyinProfileMeta? {
        val root = JSONObject(json)
        checkApiStatus(root)
        val user = root.optJSONObject("user") ?: return null
        val secUid = user.optString("sec_uid", "").trim().ifEmpty { return null }
        val nickname = user.optString("nickname", "").trim()
        val avatarUrl = listOf("avatar_larger", "avatar_medium", "avatar_thumb").firstNotNullOfOrNull { key ->
            cleanImageUrl(user.optJSONObject(key)?.optJSONArray("url_list"))?.first
        }
        return DouyinProfileMeta(
            secUserId = secUid,
            nickname = nickname,
            avatarUrl = avatarUrl,
            signature = user.optString("signature", "").trim(),
            awemeCount = user.optLong("aweme_count", 0L),
            followerCount = user.optLong("follower_count", 0L),
            totalFavorited = user.optLong("total_favorited", 0L),
            profileUrl = "https://www.douyin.com/user/$secUid"
        )
    }

    fun parseAwemeListJson(json: String): DouyinProfilePage {
        val root = JSONObject(json)
        checkApiStatus(root)
        val hasMore = root.optInt("has_more", if (root.optBoolean("has_more", false)) 1 else 0) != 0
        val maxCursor = root.optLong("max_cursor", root.optString("max_cursor", "0").toLongOrNull() ?: 0L)
        val list = root.optJSONArray("aweme_list")
        val works = mutableListOf<DouyinProfileWork>()
        if (list != null) {
            for (i in 0 until list.length()) {
                val item = list.optJSONObject(i) ?: continue
                val parsed = parseAwemeItem(item)
                if (parsed.awemeId.isBlank()) continue
                if (parsed.bestDirectVideoUrl == null && parsed.images.isEmpty()) continue
                val kind = if (parsed.isImagePost) "note" else "video"
                val digg = item.optJSONObject("statistics")?.optLong("digg_count", 0L) ?: 0L
                val createTime = item.optLong("create_time", 0L)
                works += DouyinProfileWork(
                    awemeId = parsed.awemeId,
                    url = "https://www.douyin.com/$kind/${parsed.awemeId}",
                    title = parsed.title,
                    author = parsed.author.orEmpty(),
                    coverUrl = parsed.coverUrl,
                    durationSec = parsed.durationSec,
                    createTimeSec = createTime,
                    diggCount = digg,
                    isNote = parsed.isImagePost,
                    isStory = parsed.isStory,
                    hasLivePhoto = parsed.livePhotoCount > 0,
                    livePhotoCount = parsed.livePhotoCount,
                    imageCount = parsed.images.size,
                    cachedResult = parsed
                )
            }
        }
        return DouyinProfilePage(meta = null, works = works, hasMore = hasMore, maxCursor = maxCursor)
    }

    fun fetchProfileMeta(secUserId: String, cookieHeader: String? = null): DouyinProfileMeta? {
        val bundle = prepareCookieBundle(cookieHeader, fetchTtwidIfMissing = true)
        val root = signedWebGet(
            endpoint = PROFILE_META_API_URL,
            extraParams = listOf(
                "publish_video_strategy_type" to "2",
                "source" to "channel_pc_web",
                "sec_user_id" to secUserId,
                "personal_center_strategy" to "1",
                "profile_other_record_enable" to "1",
                "land_to" to "1"
            ),
            referer = "https://www.douyin.com/user/$secUserId",
            bundle = bundle,
            versionCode = "170400",
            versionName = "17.4.0"
        )
        return parseProfileMetaJson(root.toString())
    }

    fun fetchProfilePostsPage(
        secUserId: String,
        maxCursor: Long = 0L,
        count: Int = 18,
        cookieHeader: String? = null
    ): DouyinProfilePage {
        val bundle = prepareCookieBundle(cookieHeader, fetchTtwidIfMissing = true)
        val root = signedWebGet(
            endpoint = PROFILE_POSTS_API_URL,
            extraParams = listOf(
                "sec_user_id" to secUserId,
                "max_cursor" to maxCursor.toString(),
                "locate_query" to "false",
                "show_live_replay_strategy" to "1",
                "need_time_list" to "1",
                "time_list_query" to "0",
                "whale_cut_token" to "",
                "cut_version" to "1",
                "count" to count.toString(),
                "publish_video_strategy_type" to "2",
                "from_user_page" to "1"
            ),
            referer = "https://www.douyin.com/user/$secUserId",
            bundle = bundle
        )
        val page = parseAwemeListJson(root.toString())
        if (page.works.isNotEmpty()) {
            primeCache(page.works.map { it.cachedResult })
        }
        return page
    }

    private fun fetchDetailApi(awemeId: String, bundle: DouyinCookieBundle): DouyinResult {
        val root = signedWebGet(
            endpoint = DETAIL_API_URL,
            extraParams = listOf("aweme_id" to awemeId),
            referer = WEB_REFERER,
            bundle = bundle,
            versionCode = "190500",
            versionName = "19.5.0"
        )
        val detail = root.optJSONObject("aweme_detail")
            ?: run {
                val reason = root.optJSONObject("filter_detail")?.optString("filter_reason", "").orEmpty()
                if (reason.isNotEmpty()) throw IllegalStateException("Douyin detail filtered: $reason")
                throw IllegalStateException("抖音 detail 接口未返回作品内容（可能需要登录抖音 Cookie）")
            }
        return parseAwemeItem(detail)
    }

    private fun fetchSlidesInfoApi(awemeId: String, bundle: DouyinCookieBundle): DouyinResult {
        val query = DouyinSign.encodePairsWebSign(
            listOf("aweme_ids" to "[$awemeId]", "request_source" to "200")
        )
        val conn = (URL("$SLIDESINFO_API_URL?$query").openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            requestMethod = "GET"
            setRequestProperty("User-Agent", IPHONE_UA)
            setRequestProperty("Referer", "https://www.iesdouyin.com/")
            setRequestProperty("Accept", "application/json, text/plain, */*")
            if (bundle.cookieHeader.isNotBlank()) {
                setRequestProperty("Cookie", bundle.cookieHeader)
            }
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299 || body.isBlank()) {
                throw IllegalStateException("slidesinfo HTTP $code")
            }
            val root = JSONObject(body)
            checkApiStatus(root)
            val item = root.optJSONArray("aweme_details")?.optJSONObject(0)
                ?: root.optJSONArray("aweme_list")?.optJSONObject(0)
                ?: throw IllegalStateException("slidesinfo 未返回作品数据")
            parseAwemeItem(item)
        } finally {
            conn.disconnect()
        }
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

    fun extract(
        inputUrl: String,
        cookieHeader: String? = null,
        forceRefresh: Boolean = false
    ): DouyinResult {
        val resolvedUrl = resolveShortLink(inputUrl)
        val awemeId = extractAwemeId(resolvedUrl)
            ?: throw IllegalStateException("无法识别抖音作品 ID")

        if (forceRefresh) {
            postCache.remove(awemeId)
        } else {
            getCached(awemeId)?.let { return it }
        }

        val preferStory = urlPrefersStory(resolvedUrl) || urlPrefersStory(inputUrl)
        val preferNote = urlPrefersNote(resolvedUrl) || urlPrefersNote(inputUrl)
        val kinds = when {
            preferStory -> listOf("slides", "note", "video")
            preferNote -> listOf("note", "slides", "video")
            else -> listOf("video", "note", "slides")
        }

        val bundle = prepareCookieBundle(cookieHeader, fetchTtwidIfMissing = true)
        val cookieForMobile = if (bundle.isLoggedIn) bundle.cookieHeader else null

        // Fast-path: stories are filtered out on Web APIs with story_25_filter.
        if (preferStory) {
            val mobileDetail = runCatching {
                DouyinMobileApi.fetchAwemeDetail(awemeId, cookieForMobile)
            }.getOrNull()
            if (mobileDetail != null) {
                val parsed = runCatching { parseAwemeItem(mobileDetail) }.getOrNull()
                if (parsed != null) {
                    val finalRes = parsed.copy(isStory = true)
                    primeCache(listOf(finalRes))
                    return finalRes
                }
            }
        }

        val steps: List<() -> DouyinResult?> = if (bundle.isLoggedIn) {
            listOf(
                { runCatching { fetchDetailApi(awemeId, bundle) }.getOrNull() },
                { runCatching { fetchSlidesInfoApi(awemeId, bundle) }.getOrNull() },
                {
                    kinds.firstNotNullOfOrNull { kind ->
                        fetchAndParse("https://www.iesdouyin.com/share/$kind/$awemeId/", bundle.cookieHeader)
                    }
                },
                {
                    kinds.filter { it != "slides" }.firstNotNullOfOrNull { kind ->
                        fetchDesktopRenderData("https://www.douyin.com/$kind/$awemeId", bundle.cookieHeader)
                    }
                }
            )
        } else {
            listOf(
                {
                    kinds.firstNotNullOfOrNull { kind ->
                        fetchAndParse("https://www.iesdouyin.com/share/$kind/$awemeId/", bundle.cookieHeader)
                    }
                },
                { runCatching { fetchDetailApi(awemeId, bundle) }.getOrNull() },
                { runCatching { fetchSlidesInfoApi(awemeId, bundle) }.getOrNull() },
                {
                    kinds.filter { it != "slides" }.firstNotNullOfOrNull { kind ->
                        fetchDesktopRenderData("https://www.douyin.com/$kind/$awemeId", bundle.cookieHeader)
                    }
                }
            )
        }

        for (step in steps) {
            val found = step()
            if (found != null) {
                val finalRes = if (preferStory) found.copy(isStory = true) else found
                primeCache(listOf(finalRes))
                return finalRes
            }
        }

        // Mobile App API fallback (covers story_25_filter discovered on /video/ share links).
        if (!preferStory) {
            val mobileDetail = runCatching {
                DouyinMobileApi.fetchAwemeDetail(awemeId, cookieForMobile)
            }.getOrNull()
            if (mobileDetail != null) {
                val parsed = runCatching { parseAwemeItem(mobileDetail) }.getOrNull()
                if (parsed != null) {
                    primeCache(listOf(parsed))
                    return parsed
                }
            }
        }

        if (preferStory) {
            throw IllegalStateException(
                if (!bundle.isLoggedIn) {
                    "未能解析该抖音「日常」动态：已尝试网页端与手机 App 接口（aid=1128），请先点击「登录抖音」同步账号 Cookie 后重试"
                } else {
                    "未能解析该抖音「日常」动态：已尝试网页端与手机 App 接口（aid=1128），可能已过期、已删除，或需要手机端 App 登录态 / 互关权限"
                }
            )
        }
        throw IllegalStateException(
            if (!bundle.isLoggedIn) {
                "抖音页面未返回作品数据（若为「日常」限时动态或受限作品，请先登录抖音同步 Cookie 后重试）"
            } else {
                "抖音页面未返回作品数据（可能已删除、设为私密，或当前 Cookie 已失效）"
            }
        )
    }

    private fun fetchAndParse(shareUrl: String, cookieHeader: String?): DouyinResult? {
        val conn = (URL(shareUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            requestMethod = "GET"
            setRequestProperty("User-Agent", IPHONE_UA)
            setRequestProperty("Referer", REFERER)
            if (!cookieHeader.isNullOrBlank()) {
                setRequestProperty("Cookie", cookieHeader)
            }
        }
        return try {
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            val html = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: return null
            parseRouterData(html)
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchDesktopRenderData(webUrl: String, cookieHeader: String?): DouyinResult? {
        val conn = (URL(webUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            requestMethod = "GET"
            setRequestProperty("User-Agent", DESKTOP_UA)
            setRequestProperty("Referer", REFERER)
            if (!cookieHeader.isNullOrBlank()) {
                setRequestProperty("Cookie", cookieHeader)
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
            r.bestDirectVideoUrl
                ?: r.rawPlayUrl?.replace("/playwm/", "/play/")
                ?: r.musicUrl
                ?: throw IllegalStateException("未找到可用的抖音播放地址")
        }
    }
}
