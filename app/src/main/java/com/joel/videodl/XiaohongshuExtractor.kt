package com.joel.videodl

import org.json.JSONArray
import org.json.JSONObject
import java.io.PushbackInputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.zip.GZIPInputStream

data class XhsVideoStream(
    val url: String,
    val label: String,
    val codec: String,
    val width: Int,
    val height: Int,
    val bitrate: Long,
    val sizeBytes: Long,
    val isMasterOriginal: Boolean = false
)

data class XhsImageItem(
    val index: Int,
    val url: String,
    val fallbackUrl: String?,
    val width: Int,
    val height: Int,
    val liveVideoUrl: String?
)

data class XhsNoteResult(
    val noteId: String,
    val resolvedUrl: String,
    val title: String,
    val desc: String,
    val author: String?,
    val coverUrl: String?,
    val durationSec: Int,
    val isVideo: Boolean,
    val videos: List<XhsVideoStream> = emptyList(),
    val images: List<XhsImageItem> = emptyList()
)

/**
 * Native Xiaohongshu / RedNote extractor inspired by XHS-Downloader (GPL-3.0).
 * Handles:
 * - Short links (`http://xhslink.com/a/...`, `/o/...`, `/m/...`)
 * - Overseas redirects (`xiaohongshu.com` -> `www.rednote.com`)
 * - Mobile SSR (`noteData.data.noteData` + `originVideoKey` + `mediaV2`) & Desktop SSR (`note.noteDetailMap`)
 * - JS literal sanitization (`new Set(...)`, `new Map(...)`, `undefined`, `NaN`)
 * - Unwatermarked original videos (`sns-video-bd.xhscdn.com/<originVideoKey>`), H.264/H.265 streams,
 *   unwatermarked JPEG images (`ci.xiaohongshu.com/<token>?imageView2/format/jpeg`), and Live Photo MP4s.
 */
object XiaohongshuExtractor {
    const val REFERER = "https://www.xiaohongshu.com/"
    const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    const val MOBILE_UA =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1"

    private const val TIMEOUT_MS = 18_000

    private val noteIdPathRegex = Regex("""/(?:explore|discovery/item|item|note)/([0-9a-fA-F]{16,32})""")
    private val profileNoteRegex = Regex("""/user/profile/[0-9a-fA-F]+/([0-9a-fA-F]{16,32})""")
    private val noteIdQueryRegex = Regex("""[?&](?:noteId|note_id)=([0-9a-fA-F]{16,32})""")
    private val htmlHrefRedirectRegex = Regex("""(?:location\.href\s*=\s*["']|<a[^>]+href=["'])(https?://[^"']+(?:xiaohongshu|rednote)\.com[^"']+)["']""")
    private val newSetRegex = Regex("""\bnew\s+Set\(\s*(\[[^\]]*\])?\s*\)""")
    private val newMapRegex = Regex("""\bnew\s+Map\(\s*(\[[^\]]*\])?\s*\)""")
    private val jsSpecialTokenRegex = Regex("""(?<=[:\[,])\s*(?:undefined|NaN|Infinity)\b""")

    fun isXiaohongshu(url: String): Boolean {
        val host = try {
            URI(url.trim()).host?.lowercase()?.removePrefix("www.") ?: ""
        } catch (_: Exception) {
            ""
        }
        return host == "xiaohongshu.com" || host.endsWith(".xiaohongshu.com") ||
            host == "xhslink.com" || host.endsWith(".xhslink.com") ||
            host == "rednote.com" || host.endsWith(".rednote.com")
    }

    fun extractNoteId(url: String): String? {
        noteIdPathRegex.find(url)?.groupValues?.getOrNull(1)?.let { return it }
        profileNoteRegex.find(url)?.groupValues?.getOrNull(1)?.let { return it }
        noteIdQueryRegex.find(url)?.groupValues?.getOrNull(1)?.let { return it }
        return null
    }

    fun resolveShareUrl(rawUrl: String, cookieHeader: String? = null): Pair<String, String?> {
        var current = rawUrl.trim()
        val cookies = LinkedHashMap<String, String>()
        mergeCookieHeaderInto(cookies, cookieHeader)

        repeat(6) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                requestMethod = "GET"
                setRequestProperty("User-Agent", MOBILE_UA)
                setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                val ck = buildCookieString(cookies)
                if (ck.isNotEmpty()) setRequestProperty("Cookie", ck)
            }
            try {
                val code = conn.responseCode
                collectSetCookies(conn, cookies)
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    val loc = conn.getHeaderField("Location")?.takeIf { it.isNotBlank() }
                        ?: return current to buildCookieString(cookies).takeIf { it.isNotEmpty() }
                    val next = try {
                        URI(current).resolve(loc).toString()
                    } catch (_: Exception) {
                        loc
                    }
                    // If redirected to /404 error page, stop before overwriting a valid note URL!
                    if (next.contains("/404") && extractNoteId(current) != null) {
                        return current to buildCookieString(cookies).takeIf { it.isNotEmpty() }
                    }
                    current = next
                } else {
                    if (current.contains("xhslink.com", ignoreCase = true)) {
                        val body = readResponseText(conn)
                        val found = htmlHrefRedirectRegex.find(body)?.groupValues?.getOrNull(1)
                        if (!found.isNullOrBlank()) {
                            current = found.replace("&amp;", "&")
                        }
                    }
                    return current to buildCookieString(cookies).takeIf { it.isNotEmpty() }
                }
            } finally {
                conn.disconnect()
            }
        }
        return current to buildCookieString(cookies).takeIf { it.isNotEmpty() }
    }

    fun parseInitialStateJson(html: String): JSONObject? {
        val marker = "window.__INITIAL_STATE__"
        var searchFrom = html.length
        while (searchFrom > 0) {
            val idx = html.lastIndexOf(marker, searchFrom - 1)
            if (idx < 0) return null
            val braceStart = html.indexOf('{', idx)
            if (braceStart < 0) {
                searchFrom = idx
                continue
            }
            val endScript = html.indexOf("</script>", braceStart)
            val candidate = if (endScript > braceStart) {
                html.substring(braceStart, endScript).trim().trimEnd(';')
            } else {
                extractBalancedJsonObject(html, braceStart)
            }
            if (!candidate.isNullOrBlank()) {
                val parsed = parseSanitizedJsObject(candidate)
                if (parsed != null) return parsed
            }
            // Fallback: try balanced object extraction if </script> appeared inside a string literal
            val balanced = extractBalancedJsonObject(html, braceStart)
            if (!balanced.isNullOrBlank() && balanced != candidate) {
                val parsed = parseSanitizedJsObject(balanced)
                if (parsed != null) return parsed
            }
            searchFrom = idx
        }
        return null
    }

    private fun parseSanitizedJsObject(raw: String): JSONObject? {
        val sanitized = sanitizeJsToJson(raw)
        return try {
            JSONObject(sanitized)
        } catch (_: Exception) {
            null
        }
    }

    fun sanitizeJsToJson(raw: String): String {
        var s = raw.trim().trimEnd(';')
        s = newSetRegex.replace(s) { m -> m.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "[]" }
        s = newMapRegex.replace(s) { m -> m.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "{}" }
        s = jsSpecialTokenRegex.replace(s, "null")
        return s
    }

    private fun extractBalancedJsonObject(src: String, start: Int): String? {
        if (start < 0 || start >= src.length || src[start] != '{') return null
        var depth = 0
        var inStr = false
        var esc = false
        for (i in start until src.length) {
            val ch = src[i]
            if (inStr) {
                if (esc) {
                    esc = false
                } else if (ch == '\\') {
                    esc = true
                } else if (ch == '"') {
                    inStr = false
                }
            } else {
                when (ch) {
                    '"' -> inStr = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return src.substring(start, i + 1)
                    }
                }
            }
        }
        return null
    }

    fun extractNoteObject(state: JSONObject, noteId: String? = null): JSONObject? {
        // 1. Mobile SSR: state.noteData.data.noteData
        val mobileNote = state.optJSONObject("noteData")
            ?.optJSONObject("data")
            ?.optJSONObject("noteData")
        if (mobileNote != null && isPopulatedNote(mobileNote)) {
            return mobileNote
        }

        // 2. Desktop SSR: state.note.noteDetailMap[noteId].note
        val detailMap = state.optJSONObject("note")?.optJSONObject("noteDetailMap")
        if (detailMap != null) {
            if (!noteId.isNullOrBlank()) {
                val exact = detailMap.optJSONObject(noteId)?.optJSONObject("note")
                if (exact != null && isPopulatedNote(exact)) return exact
            }
            val keys = detailMap.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (k == "undefined" || k == "null") continue
                val n = detailMap.optJSONObject(k)?.optJSONObject("note")
                if (n != null && isPopulatedNote(n)) return n
            }
        }
        return null
    }

    private fun isPopulatedNote(note: JSONObject): Boolean {
        val hasId = note.optString("noteId", "").isNotBlank() || note.optString("id", "").isNotBlank()
        val hasImgs = (note.optJSONArray("imageList")?.length() ?: 0) > 0
        val hasVideo = note.optJSONObject("video") != null
        return hasId || hasImgs || hasVideo
    }

    fun parseNoteJson(note: JSONObject, fallbackId: String, resolvedUrl: String): XhsNoteResult {
        val noteId = note.optString("noteId", "").ifBlank { note.optString("id", fallbackId) }.trim()
        val titleRaw = note.optString("title", "").trim()
        val desc = note.optString("desc", "").trim()
        val title = titleRaw.ifBlank {
            desc.lines().firstOrNull { it.isNotBlank() }?.take(64)?.trim().orEmpty()
        }.ifBlank {
            AppStrings.tr("RedNote Post $noteId", "小红书笔记 $noteId")
        }
        val author = note.optJSONObject("user")?.optString("nickname", "")?.trim()?.takeIf { it.isNotEmpty() }
        val typeStr = note.optString("type", "").lowercase()

        val images = parseImageList(note.optJSONArray("imageList"))
        val videoObj = note.optJSONObject("video")
        val videos = parseVideoStreams(videoObj)

        val durationSec = extractDurationSec(videoObj)
        val coverUrl = images.firstOrNull()?.url
            ?: note.optJSONObject("cover")?.optString("url", "")?.let(::normalizeUrl)?.takeIf { it.isNotBlank() }
            ?: images.firstOrNull()?.fallbackUrl

        val isVideo = typeStr == "video" || videos.isNotEmpty()

        return XhsNoteResult(
            noteId = noteId,
            resolvedUrl = resolvedUrl,
            title = title,
            desc = desc,
            author = author,
            coverUrl = coverUrl,
            durationSec = durationSec,
            isVideo = isVideo,
            videos = videos,
            images = images
        )
    }

    private fun extractDurationSec(videoObj: JSONObject?): Int {
        if (videoObj == null) return 0
        val direct = videoObj.optJSONObject("media")?.optJSONObject("video")?.optInt("duration", 0) ?: 0
        if (direct > 0) return direct
        val capa = videoObj.optJSONObject("capa")?.optInt("duration", 0) ?: 0
        if (capa > 0) return capa
        val mediaV2 = parseMediaV2(videoObj)
        val v2Dur = mediaV2?.optJSONObject("video")?.optInt("duration", 0) ?: 0
        if (v2Dur > 0) return v2Dur
        return 0
    }

    private fun parseMediaV2(videoObj: JSONObject?): JSONObject? {
        if (videoObj == null) return null
        val raw = videoObj.opt("mediaV2") ?: return null
        return when (raw) {
            is JSONObject -> raw
            is String -> raw.trim().takeIf { it.startsWith("{") }?.let { runCatching { JSONObject(it) }.getOrNull() }
            else -> null
        }
    }

    private fun parseVideoStreams(videoObj: JSONObject?): List<XhsVideoStream> {
        if (videoObj == null) return emptyList()
        val out = mutableListOf<XhsVideoStream>()
        val seenUrls = HashSet<String>()

        // 1. Original uncompressed master video via consumer.originVideoKey
        val originKey = videoObj.optJSONObject("consumer")?.optString("originVideoKey", "")?.trim().orEmpty()
        if (originKey.isNotEmpty()) {
            val cleanKey = originKey.trimStart('/')
            val origUrl = "https://sns-video-bd.xhscdn.com/$cleanKey"
            if (seenUrls.add(origUrl)) {
                out += XhsVideoStream(
                    url = origUrl,
                    label = AppStrings.tr("Original Master MP4 (No Watermark)", "原画母带无水印 MP4"),
                    codec = "original",
                    width = 0,
                    height = 0,
                    bitrate = Long.MAX_VALUE,
                    sizeBytes = 0L,
                    isMasterOriginal = true
                )
            }
        }

        // 2. Encoded streams from video.media.stream.{h264, h265, av1} and video.mediaV2.stream
        val streamContainers = listOfNotNull(
            videoObj.optJSONObject("media")?.optJSONObject("stream"),
            parseMediaV2(videoObj)?.optJSONObject("stream")
        )
        val encoded = mutableListOf<XhsVideoStream>()
        for (container in streamContainers) {
            for (codecKey in listOf("h264", "h265", "av1")) {
                val arr = container.optJSONArray(codecKey) ?: continue
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val master = normalizeUrl(item.optString("masterUrl", "").ifBlank { item.optString("master_url", "") })
                    val backupArr = item.optJSONArray("backupUrls") ?: item.optJSONArray("backup_urls")
                    val backup = backupArr?.optString(0, "")?.let(::normalizeUrl).orEmpty()
                    val bestUrl = master.ifBlank { backup }
                    if (bestUrl.isBlank() || !seenUrls.add(bestUrl)) continue

                    val w = item.optInt("width", 0)
                    val h = item.optInt("height", 0)
                    val br = item.optLong("videoBitrate", 0L)
                        .takeIf { it > 0L } ?: item.optLong("video_bitrate", 0L)
                        .takeIf { it > 0L } ?: item.optLong("avgBitrate", 0L)
                    val sz = item.optLong("size", 0L)
                    val codecName = item.optString("videoCodec", codecKey).ifBlank { codecKey }.uppercase()
                    val resTag = when {
                        h > 0 && w > 0 -> "${minOf(w, h)}P"
                        h > 0 -> "${h}P"
                        else -> item.optString("qualityType", "HD").ifBlank { "HD" }
                    }
                    encoded += XhsVideoStream(
                        url = bestUrl,
                        label = "$resTag $codecName MP4",
                        codec = codecKey,
                        width = w,
                        height = h,
                        bitrate = br,
                        sizeBytes = sz,
                        isMasterOriginal = false
                    )
                }
            }
        }

        // Sort encoded streams: prefer H.264 compatibility then higher height & bitrate
        val sortedEncoded = encoded.sortedWith(
            compareByDescending<XhsVideoStream> { maxOf(it.width, it.height) }
                .thenByDescending { it.codec == "h264" }
                .thenByDescending { it.bitrate }
        )
        out.addAll(sortedEncoded)
        return out
    }

    private fun parseImageList(arr: JSONArray?): List<XhsImageItem> {
        if (arr == null) return emptyList()
        val out = mutableListOf<XhsImageItem>()
        for (i in 0 until arr.length()) {
            val im = arr.optJSONObject(i) ?: continue
            val w = im.optInt("width", 0)
            val h = im.optInt("height", 0)

            val rawCandidates = mutableListOf<String>()
            im.optJSONArray("infoList")?.let { infoList ->
                for (j in 0 until infoList.length()) {
                    val u = infoList.optJSONObject(j)?.optString("url", "")?.let(::normalizeUrl).orEmpty()
                    if (u.isNotBlank()) rawCandidates += u
                }
            }
            listOf("urlDefault", "url", "urlPre").forEach { key ->
                val u = im.optString(key, "").let(::normalizeUrl)
                if (u.isNotBlank()) rawCandidates += u
            }

            val token = im.optString("fileId", "").trim()
                .ifBlank { im.optString("traceId", "").trim() }
                .ifBlank { rawCandidates.firstNotNullOfOrNull(::extractImageToken).orEmpty() }

            val fallbackUrl = rawCandidates.firstOrNull { !it.contains("w/240") } ?: rawCandidates.firstOrNull()
            val cleanUrl = if (token.isNotBlank()) {
                "https://ci.xiaohongshu.com/$token?imageView2/format/jpeg"
            } else {
                fallbackUrl ?: continue
            }

            var liveUrl: String? = null
            val streamObj = im.optJSONObject("stream")
            if (streamObj != null) {
                for (codecKey in listOf("h264", "h265", "av1")) {
                    val sArr = streamObj.optJSONArray(codecKey) ?: continue
                    val s0 = sArr.optJSONObject(0) ?: continue
                    val u = normalizeUrl(
                        s0.optString("masterUrl", "")
                            .ifBlank { s0.optJSONArray("backupUrls")?.optString(0, "").orEmpty() }
                    )
                    if (u.isNotBlank()) {
                        liveUrl = u
                        break
                    }
                }
            }

            out += XhsImageItem(
                index = i + 1,
                url = cleanUrl,
                fallbackUrl = fallbackUrl,
                width = w,
                height = h,
                liveVideoUrl = liveUrl
            )
        }
        return out
    }

    fun extractImageToken(url: String): String? {
        val cleaned = url.substringBefore('?').substringBefore('!').trim()
        if (cleaned.isBlank()) return null
        val path = try {
            URI(cleaned).path?.trimStart('/') ?: return null
        } catch (_: Exception) {
            return null
        }
        if (path.isBlank()) return null
        val segs = path.split('/').filter { it.isNotBlank() }
        // Paths like /202612171802/<md5>/<token> or /spectrum/<token> or /notes_pre_post/<token>
        val token = when {
            segs.size >= 3 && segs[0].all { it.isDigit() } && segs[1].length == 32 ->
                segs.drop(2).joinToString("/")
            segs.isNotEmpty() -> segs.last()
            else -> ""
        }
        return token.takeIf { it.length >= 10 && !it.contains('.') }
    }

    fun extract(rawUrl: String, cookieHeader: String? = null): XhsNoteResult {
        val (resolvedUrl, mergedCookies) = resolveShareUrl(rawUrl, cookieHeader)
        val noteId = extractNoteId(resolvedUrl) ?: extractNoteId(rawUrl)
            ?: throw IllegalStateException(
                AppStrings.tr(
                    "Could not find Xiaohongshu / RedNote post ID in link",
                    "无法识别小红书链接中的笔记 ID"
                )
            )

        val queryPart = runCatching { URI(resolvedUrl).rawQuery }.getOrNull()
            ?: runCatching { URI(rawUrl).rawQuery }.getOrNull()
        val querySuffix = if (!queryPart.isNullOrBlank()) "?$queryPart" else ""

        // 1. Mobile SSR fetch (captures consumer.originVideoKey + mediaV2 + mobile imageList)
        val mobileUrl = if (resolvedUrl.contains("/discovery/item/")) {
            resolvedUrl
        } else {
            "https://www.xiaohongshu.com/discovery/item/$noteId$querySuffix"
        }
        val mobileNote = fetchNoteSsr(mobileUrl, MOBILE_UA, mergedCookies, noteId)

        // 2. Desktop SSR fetch (captures multi-bitrate video.media.stream.h264/h265 + desktop imageList)
        val desktopUrl = if (resolvedUrl.contains("/explore/")) {
            resolvedUrl
        } else {
            "https://www.xiaohongshu.com/explore/$noteId$querySuffix"
        }
        val desktopNote = if (mobileNote == null || mobileNote.videos.none { !it.isMasterOriginal }) {
            fetchNoteSsr(desktopUrl, DESKTOP_UA, mergedCookies, noteId)
        } else {
            null
        }

        val combined = mergeResults(mobileNote, desktopNote)
        if (combined != null && (combined.videos.isNotEmpty() || combined.images.isNotEmpty())) {
            return combined
        }

        throw IllegalStateException(
            AppStrings.tr(
                "RedNote blocked anonymous access or the share token expired. Copy the full share link from RedNote (with xsec_token / xhslink.com) or sign in once via Sniff Browser.",
                "小红书拒绝访问或链接已失效：请从 App 复制完整分享短链（含 xsec_token / xhslink.com），或在右上角「嗅探」登录一次小红书后重试。"
            )
        )
    }

    private fun fetchNoteSsr(
        url: String,
        userAgent: String,
        cookieHeader: String?,
        noteId: String
    ): XhsNoteResult? {
        return runCatching {
            val (finalUrl, html) = fetchHtmlFollowingRedirects(url, userAgent, cookieHeader)
            if (finalUrl.contains("/404") || html.isBlank()) return null
            val state = parseInitialStateJson(html) ?: return null
            val noteObj = extractNoteObject(state, noteId) ?: return null
            parseNoteJson(noteObj, noteId, finalUrl)
        }.getOrNull()
    }

    private fun mergeResults(a: XhsNoteResult?, b: XhsNoteResult?): XhsNoteResult? {
        if (a == null) return b
        if (b == null) return a
        val mergedVideos = LinkedHashMap<String, XhsVideoStream>()
        // Put original master first, then encoded streams from both
        (a.videos.filter { it.isMasterOriginal } + b.videos.filter { it.isMasterOriginal }).forEach {
            mergedVideos.putIfAbsent(it.url, it)
        }
        val encoded = (a.videos.filter { !it.isMasterOriginal } + b.videos.filter { !it.isMasterOriginal })
            .sortedWith(
                compareByDescending<XhsVideoStream> { maxOf(it.width, it.height) }
                    .thenByDescending { it.codec == "h264" }
                    .thenByDescending { it.bitrate }
            )
        encoded.forEach { mergedVideos.putIfAbsent(it.url, it) }

        val mergedImages = if (a.images.size >= b.images.size) a.images else b.images
        return a.copy(
            title = a.title.ifBlank { b.title },
            desc = a.desc.ifBlank { b.desc },
            author = a.author ?: b.author,
            coverUrl = a.coverUrl ?: b.coverUrl,
            durationSec = maxOf(a.durationSec, b.durationSec),
            isVideo = a.isVideo || b.isVideo || mergedVideos.isNotEmpty(),
            videos = mergedVideos.values.toList(),
            images = mergedImages
        )
    }

    private fun fetchHtmlFollowingRedirects(
        startUrl: String,
        userAgent: String,
        initialCookie: String?
    ): Pair<String, String> {
        var current = startUrl
        val cookies = LinkedHashMap<String, String>()
        mergeCookieHeaderInto(cookies, initialCookie)

        repeat(6) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                requestMethod = "GET"
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Referer", REFERER)
                setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                val ck = buildCookieString(cookies)
                if (ck.isNotEmpty()) setRequestProperty("Cookie", ck)
            }
            try {
                val code = conn.responseCode
                collectSetCookies(conn, cookies)
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    val loc = conn.getHeaderField("Location")?.takeIf { it.isNotBlank() } ?: return current to ""
                    current = try {
                        URI(current).resolve(loc).toString()
                    } catch (_: Exception) {
                        loc
                    }
                } else {
                    return current to readResponseText(conn)
                }
            } finally {
                conn.disconnect()
            }
        }
        return current to ""
    }

    internal fun readResponseText(conn: HttpURLConnection): String {
        val rawStream = (if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream) ?: return ""
        val pushback = PushbackInputStream(rawStream, 2)
        val header = ByteArray(2)
        val n = pushback.read(header)
        if (n > 0) pushback.unread(header, 0, n)
        val isGzip = (conn.contentEncoding?.contains("gzip", ignoreCase = true) == true) ||
            (n == 2 && header[0] == 0x1f.toByte() && header[1] == 0x8b.toByte())
        val stream = if (isGzip) GZIPInputStream(pushback) else pushback
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private fun normalizeUrl(raw: String): String {
        val u = raw.trim().replace("\\u002F", "/").replace("\\/", "/")
        return if (u.startsWith("//")) "https:$u" else u
    }

    private fun mergeCookieHeaderInto(map: MutableMap<String, String>, header: String?) {
        if (header.isNullOrBlank()) return
        header.split(';').forEach { part ->
            val idx = part.indexOf('=')
            if (idx > 0) {
                val k = part.substring(0, idx).trim()
                val v = part.substring(idx + 1).trim()
                if (k.isNotEmpty()) map[k] = v
            }
        }
    }

    private fun collectSetCookies(conn: HttpURLConnection, map: MutableMap<String, String>) {
        conn.headerFields.entries
            .filter { it.key != null && it.key.equals("Set-Cookie", ignoreCase = true) }
            .flatMap { it.value.orEmpty() }
            .forEach { sc ->
                val pair = sc.substringBefore(';')
                val idx = pair.indexOf('=')
                if (idx > 0) {
                    val k = pair.substring(0, idx).trim()
                    val v = pair.substring(idx + 1).trim()
                    if (k.isNotEmpty()) map[k] = v
                }
            }
    }

    private fun buildCookieString(map: Map<String, String>): String =
        map.entries.joinToString("; ") { "${it.key}=${it.value}" }
}
