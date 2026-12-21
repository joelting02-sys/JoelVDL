package com.joel.videodl

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class DouyinCommentItem(
    val awemeId: String,
    val cid: String,
    val text: String,
    val diggCount: Long,
    val createTime: Long,
    val userNickname: String,
    val userAvatar: String,
    val imageUrls: List<String>,
    val stickerUrl: String?,
    val replyCommentTotal: Long,
    val ipLabel: String,
    val userSecUid: String = "",
    val userUniqueId: String = "",
    val userProfileUrl: String = "",
    val userSignature: String = "",
    val userGender: Int = 0
)

data class DouyinReplyItem(
    val awemeId: String,
    val cid: String,
    val replyId: String,
    val text: String,
    val diggCount: Long,
    val createTime: Long,
    val userNickname: String,
    val userAvatar: String,
    val imageUrls: List<String>,
    val stickerUrl: String?,
    val replyToUsername: String,
    val ipLabel: String,
    val userSecUid: String = "",
    val userUniqueId: String = "",
    val userProfileUrl: String = "",
    val userSignature: String = "",
    val userGender: Int = 0
)

data class DouyinExportUser(
    val userKey: String,
    val secUid: String,
    val nickname: String,
    val uniqueId: String,
    val profileUrl: String,
    val avatarUrl: String,
    val signature: String,
    val genderCode: Int,
    val ipLabel: String,
    val province: String,
    val city: String,
    val country: String,
    val followerCount: Long? = null,
    val totalFavorited: Long? = null,
    val awemeCount: Long? = null,
    val commentCount: Int = 0,
    val sampleComments: List<String> = emptyList()
) {
    val genderLabel: String
        get() = DouyinCommentsExtractor.genderLabel(genderCode)

    val displayRegion: String
        get() {
            val provCity = listOf(province.trim(), city.trim()).filter { it.isNotEmpty() }.distinct().joinToString(" ")
            if (provCity.isNotEmpty()) return provCity
            val c = country.trim()
            if (c.isNotEmpty()) return c
            val ip = DouyinCommentsExtractor.stripIpPrefix(ipLabel)
            return ip.ifEmpty { "未知" }
        }
}

data class DouyinCommentsResult(
    val awemeId: String,
    val title: String,
    val author: String,
    val comments: List<DouyinCommentItem>,
    val repliesByCid: Map<String, List<DouyinReplyItem>>,
    val warning: String? = null
)

object DouyinCommentsExtractor {
    private const val COMMENT_LIST_URL = "https://www.douyin.com/aweme/v1/web/comment/list/"
    private const val COMMENT_REPLY_URL = "https://www.douyin.com/aweme/v1/web/comment/list/reply/"
    private const val PAGE_SIZE = 20
    private const val TIMEOUT_MS = 18_000

    fun extractAwemeIdOrResolve(input: String): String {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) throw IllegalArgumentException("请输入抖音作品链接或作品 ID")
        if (trimmed.length >= 10 && trimmed.all { it.isDigit() }) return trimmed
        val extracted = LinkExtractor.extractFirstUrl(trimmed) ?: trimmed
        val resolved = DouyinExtractor.resolveShortLink(extracted)
        return DouyinExtractor.extractAwemeId(resolved)
            ?: throw IllegalArgumentException("无法从输入中识别抖音作品 ID")
    }

    private fun extractImageUrls(obj: JSONObject): List<String> {
        val out = mutableListOf<String>()
        val arr = obj.optJSONArray("image_list") ?: return out
        for (i in 0 until arr.length()) {
            val img = arr.optJSONObject(i) ?: continue
            val u = listOf("origin_url", "medium_url", "crop_url").firstNotNullOfOrNull { key ->
                img.optJSONObject(key)?.optJSONArray("url_list")?.optString(0, "")?.trim()?.takeIf { it.isNotEmpty() }
            }
            if (!u.isNullOrEmpty()) out += u
        }
        return out
    }

    private fun extractStickerUrl(obj: JSONObject): String? {
        val sticker = obj.optJSONObject("sticker") ?: return null
        return sticker.optJSONObject("animate_url")?.optJSONArray("url_list")?.optString(0, "")?.trim()?.takeIf { it.isNotEmpty() }
            ?: sticker.optJSONObject("static_url")?.optJSONArray("url_list")?.optString(0, "")?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun parseCommentsJson(root: JSONObject, awemeId: String): Triple<List<DouyinCommentItem>, Boolean, Long> {
        val arr = root.optJSONArray("comments")
        val items = mutableListOf<DouyinCommentItem>()
        val seen = HashSet<String>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val c = arr.optJSONObject(i) ?: continue
                val cid = c.optString("cid", "").trim()
                if (cid.isEmpty() || !seen.add(cid)) continue
                val user = c.optJSONObject("user")
                val secUid = user?.optString("sec_uid", "").orEmpty().trim()
                    .ifEmpty { user?.optString("sec_user_id", "").orEmpty().trim() }
                val uniqueId = user?.optString("unique_id", "").orEmpty().trim()
                    .ifEmpty { user?.optString("short_id", "").orEmpty().trim() }
                val profileUrl = if (secUid.isNotEmpty()) "https://www.douyin.com/user/$secUid" else ""
                items += DouyinCommentItem(
                    awemeId = awemeId,
                    cid = cid,
                    text = c.optString("text", "").trim(),
                    diggCount = c.optLong("digg_count", 0L),
                    createTime = c.optLong("create_time", 0L),
                    userNickname = user?.optString("nickname", "").orEmpty().trim(),
                    userAvatar = user?.optJSONObject("avatar_thumb")?.optJSONArray("url_list")?.optString(0, "").orEmpty().trim(),
                    imageUrls = extractImageUrls(c),
                    stickerUrl = extractStickerUrl(c),
                    replyCommentTotal = c.optLong("reply_comment_total", 0L),
                    ipLabel = c.optString("ip_label", "").trim(),
                    userSecUid = secUid,
                    userUniqueId = uniqueId,
                    userProfileUrl = profileUrl,
                    userSignature = user?.optString("signature", "").orEmpty().trim(),
                    userGender = user?.optInt("gender", 0) ?: 0
                )
            }
        }
        val hasMore = root.optInt("has_more", if (root.optBoolean("has_more", false)) 1 else 0) != 0
        val cursor = root.optLong("cursor", 0L)
        return Triple(items, hasMore, cursor)
    }

    fun parseRepliesJson(root: JSONObject, awemeId: String, commentId: String): Triple<List<DouyinReplyItem>, Boolean, Long> {
        val arr = root.optJSONArray("comments")
        val items = mutableListOf<DouyinReplyItem>()
        val seen = HashSet<String>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val r = arr.optJSONObject(i) ?: continue
                val replyId = r.optString("cid", "").trim()
                if (replyId.isEmpty() || !seen.add(replyId)) continue
                val user = r.optJSONObject("user")
                val secUid = user?.optString("sec_uid", "").orEmpty().trim()
                    .ifEmpty { user?.optString("sec_user_id", "").orEmpty().trim() }
                val uniqueId = user?.optString("unique_id", "").orEmpty().trim()
                    .ifEmpty { user?.optString("short_id", "").orEmpty().trim() }
                val profileUrl = if (secUid.isNotEmpty()) "https://www.douyin.com/user/$secUid" else ""
                items += DouyinReplyItem(
                    awemeId = awemeId,
                    cid = commentId,
                    replyId = replyId,
                    text = r.optString("text", "").trim(),
                    diggCount = r.optLong("digg_count", 0L),
                    createTime = r.optLong("create_time", 0L),
                    userNickname = user?.optString("nickname", "").orEmpty().trim(),
                    userAvatar = user?.optJSONObject("avatar_thumb")?.optJSONArray("url_list")?.optString(0, "").orEmpty().trim(),
                    imageUrls = extractImageUrls(r),
                    stickerUrl = extractStickerUrl(r),
                    replyToUsername = r.optString("reply_to_username", "").trim(),
                    ipLabel = r.optString("ip_label", "").trim(),
                    userSecUid = secUid,
                    userUniqueId = uniqueId,
                    userProfileUrl = profileUrl,
                    userSignature = user?.optString("signature", "").orEmpty().trim(),
                    userGender = user?.optInt("gender", 0) ?: 0
                )
            }
        }
        val hasMore = root.optInt("has_more", if (root.optBoolean("has_more", false)) 1 else 0) != 0
        val cursor = root.optLong("cursor", 0L)
        return Triple(items, hasMore, cursor)
    }

    private fun requestSigned(endpoint: String, params: List<Pair<String, String>>, referer: String, bundle: DouyinCookieBundle): JSONObject {
        val allParams = mutableListOf(
            "device_platform" to "webapp",
            "aid" to "6383",
            "channel" to "channel_pc_web"
        )
        allParams.addAll(params)
        allParams.addAll(
            listOf(
                "update_version_code" to "170400",
                "pc_client_type" to "1",
                "version_code" to "170400",
                "version_name" to "17.4.0",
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
                "uifid" to bundle.uifid,
                "msToken" to bundle.msToken
            )
        )
        val rawQuery = DouyinSign.encodePairsWebSign(allParams)
        val signedQuery = DouyinSign.signDouyinWebQuery(endpoint, rawQuery, "", DouyinSign.WEB_CHROME_UA)
        val conn = (URL("$endpoint?$signedQuery").openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            requestMethod = "GET"
            setRequestProperty("User-Agent", DouyinSign.WEB_CHROME_UA)
            setRequestProperty("Referer", referer)
            setRequestProperty("Accept", "application/json, text/plain, */*")
            setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
            if (bundle.cookieHeader.isNotBlank()) setRequestProperty("Cookie", bundle.cookieHeader)
            if (bundle.uifid.isNotBlank()) setRequestProperty("uifid", bundle.uifid)
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code == 401 || code == 403) {
                throw IllegalStateException("抖音 Cookie 已过期或触发风控 (HTTP $code)，请点击「登录抖音」")
            }
            if (code !in 200..299 || body.isBlank()) {
                throw IllegalStateException("评论接口返回异常 (HTTP $code)")
            }
            val lower = body.trimStart().lowercase()
            if (lower.startsWith("<!doctype") || lower.startsWith("<html")) {
                throw IllegalStateException("抖音触发了验证或要求登录，请先点击「登录抖音」")
            }
            val root = JSONObject(body)
            if (root.optInt("status_code", 0) == 8) {
                throw IllegalStateException("Cookie 已过期，请重新登录抖音")
            }
            root
        } finally {
            conn.disconnect()
        }
    }

    fun fetchComments(
        rawInput: String,
        cookieHeader: String?,
        maxComments: Int = 100,
        includeReplies: Boolean = true,
        onProgress: (String) -> Unit = {}
    ): DouyinCommentsResult {
        val awemeId = extractAwemeIdOrResolve(rawInput)
        val bundle = DouyinExtractor.prepareCookieBundle(cookieHeader, fetchTtwidIfMissing = true)
        val referer = "https://www.douyin.com/video/$awemeId"

        val meta = runCatching {
            DouyinExtractor.getCached(awemeId) ?: DouyinExtractor.extract("https://www.douyin.com/video/$awemeId", cookieHeader)
        }.getOrNull()
        val title = meta?.title?.takeIf { it.isNotBlank() } ?: "抖音作品 $awemeId"
        val author = meta?.author.orEmpty()

        val comments = mutableListOf<DouyinCommentItem>()
        val seenCids = HashSet<String>()
        var cursor = 0L
        var hasMore = true
        var warning: String? = null

        while (hasMore && comments.size < maxComments) {
            onProgress("正在采集评论 ${comments.size} / $maxComments…")
            val json = try {
                requestSigned(
                    COMMENT_LIST_URL,
                    listOf(
                        "aweme_id" to awemeId,
                        "cursor" to cursor.toString(),
                        "count" to PAGE_SIZE.toString(),
                        "item_type" to "0",
                        "whale_cut_token" to "",
                        "cut_version" to "1",
                        "rcFT" to ""
                    ),
                    referer,
                    bundle
                )
            } catch (e: Exception) {
                if (comments.isEmpty()) throw e
                warning = e.message
                break
            }
            val (page, more, nextCursor) = parseCommentsJson(json, awemeId)
            if (page.isEmpty()) break
            for (c in page) {
                if (seenCids.add(c.cid)) {
                    comments += c
                    if (comments.size >= maxComments) break
                }
            }
            hasMore = more && nextCursor != cursor
            cursor = nextCursor
            if (hasMore && comments.size < maxComments) {
                Thread.sleep(380L)
            }
        }

        val repliesByCid = LinkedHashMap<String, List<DouyinReplyItem>>()
        if (includeReplies && comments.isNotEmpty()) {
            val targets = comments.filter { it.replyCommentTotal > 0 }.take(25)
            targets.forEachIndexed { idx, c ->
                onProgress("正在采集二级回复 (${idx + 1}/${targets.size})…")
                runCatching {
                    val replyList = mutableListOf<DouyinReplyItem>()
                    var rCursor = 0L
                    var rMore = true
                    var pages = 0
                    while (rMore && pages < 2) {
                        val json = requestSigned(
                            COMMENT_REPLY_URL,
                            listOf(
                                "item_id" to awemeId,
                                "comment_id" to c.cid,
                                "cursor" to rCursor.toString(),
                                "count" to PAGE_SIZE.toString(),
                                "item_type" to "0",
                                "cut_version" to "1"
                            ),
                            referer,
                            bundle
                        )
                        val (pageR, moreR, nextR) = parseRepliesJson(json, awemeId, c.cid)
                        if (pageR.isEmpty()) break
                        replyList += pageR
                        rMore = moreR && nextR != rCursor
                        rCursor = nextR
                        pages++
                        if (rMore && pages < 2) Thread.sleep(260L)
                    }
                    if (replyList.isNotEmpty()) {
                        repliesByCid[c.cid] = replyList
                    }
                }
            }
        }

        return DouyinCommentsResult(
            awemeId = awemeId,
            title = title,
            author = author,
            comments = comments,
            repliesByCid = repliesByCid,
            warning = warning
        )
    }

    fun genderLabel(code: Int): String = when (code) {
        2 -> "女"
        1 -> "男"
        else -> "未知"
    }

    fun stripIpPrefix(raw: String): String {
        var s = raw.trim()
        for (prefix in listOf("IP属地：", "IP属地:", "IP：", "IP:")) {
            if (s.startsWith(prefix, ignoreCase = true)) {
                s = s.substring(prefix.length).trim()
                break
            }
        }
        return s
    }

    fun resolveProfileUrl(profileUrl: String, secUid: String): String {
        val cleanUrl = profileUrl.trim()
        if (cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://")) return cleanUrl
        val cleanSec = secUid.trim()
        return if (cleanSec.isNotEmpty()) "https://www.douyin.com/user/$cleanSec" else ""
    }

    private data class MutableUserAgg(
        val userKey: String,
        var secUid: String,
        var nickname: String,
        var uniqueId: String,
        var profileUrl: String,
        var avatarUrl: String,
        var signature: String,
        var genderCode: Int,
        var ipLabel: String,
        var commentCount: Int = 0,
        val sampleComments: MutableList<String> = mutableListOf()
    )

    fun aggregateUsers(result: DouyinCommentsResult): List<DouyinExportUser> {
        val map = LinkedHashMap<String, MutableUserAgg>()

        fun upsert(
            secUid: String,
            nickname: String,
            uniqueId: String,
            profileUrl: String,
            avatarUrl: String,
            signature: String,
            genderCode: Int,
            ipLabel: String,
            text: String,
            fallbackCid: String
        ) {
            val cleanSec = secUid.trim()
            val cleanNick = nickname.trim()
            val key = cleanSec.ifEmpty { cleanNick.ifEmpty { "anon_$fallbackCid" } }
            val resolvedProfile = resolveProfileUrl(profileUrl, cleanSec)
            val entry = map.getOrPut(key) {
                MutableUserAgg(
                    userKey = key,
                    secUid = cleanSec,
                    nickname = cleanNick,
                    uniqueId = uniqueId.trim(),
                    profileUrl = resolvedProfile,
                    avatarUrl = avatarUrl.trim(),
                    signature = signature.trim(),
                    genderCode = genderCode,
                    ipLabel = stripIpPrefix(ipLabel)
                )
            }
            if (entry.secUid.isEmpty() && cleanSec.isNotEmpty()) entry.secUid = cleanSec
            if (entry.nickname.isEmpty() && cleanNick.isNotEmpty()) entry.nickname = cleanNick
            if (entry.uniqueId.isEmpty() && uniqueId.isNotBlank()) entry.uniqueId = uniqueId.trim()
            if (entry.profileUrl.isEmpty() && resolvedProfile.isNotEmpty()) entry.profileUrl = resolvedProfile
            if (entry.avatarUrl.isEmpty() && avatarUrl.isNotBlank()) entry.avatarUrl = avatarUrl.trim()
            if (entry.signature.isEmpty() && signature.isNotBlank()) entry.signature = signature.trim()
            if (entry.genderCode == 0 && genderCode != 0) entry.genderCode = genderCode
            if (entry.ipLabel.isEmpty() && ipLabel.isNotBlank()) entry.ipLabel = stripIpPrefix(ipLabel)
            entry.commentCount += 1
            val trimmedText = text.trim()
            if (trimmedText.isNotEmpty() && entry.sampleComments.size < 3) {
                val clipped = if (trimmedText.length > 140) trimmedText.take(140) + "…" else trimmedText
                if (clipped !in entry.sampleComments) {
                    entry.sampleComments += clipped
                }
            }
        }

        for (c in result.comments) {
            upsert(
                secUid = c.userSecUid,
                nickname = c.userNickname,
                uniqueId = c.userUniqueId,
                profileUrl = c.userProfileUrl,
                avatarUrl = c.userAvatar,
                signature = c.userSignature,
                genderCode = c.userGender,
                ipLabel = c.ipLabel,
                text = c.text,
                fallbackCid = c.cid
            )
            result.repliesByCid[c.cid].orEmpty().forEach { r ->
                upsert(
                    secUid = r.userSecUid,
                    nickname = r.userNickname,
                    uniqueId = r.userUniqueId,
                    profileUrl = r.userProfileUrl,
                    avatarUrl = r.userAvatar,
                    signature = r.userSignature,
                    genderCode = r.userGender,
                    ipLabel = r.ipLabel,
                    text = r.text,
                    fallbackCid = r.replyId
                )
            }
        }

        return map.values.map {
            DouyinExportUser(
                userKey = it.userKey,
                secUid = it.secUid,
                nickname = it.nickname,
                uniqueId = it.uniqueId,
                profileUrl = it.profileUrl,
                avatarUrl = it.avatarUrl,
                signature = it.signature,
                genderCode = it.genderCode,
                ipLabel = it.ipLabel,
                province = "",
                city = "",
                country = "",
                commentCount = it.commentCount,
                sampleComments = it.sampleComments.toList()
            )
        }
    }

    fun enrichUsersWithProfiles(
        users: List<DouyinExportUser>,
        cookieHeader: String?,
        maxEnrich: Int = 100,
        delayMs: Long = 220L,
        onProgress: (String) -> Unit = {}
    ): List<DouyinExportUser> {
        val targetIndices = users.indices.filter { users[it].secUid.isNotBlank() }.take(maxEnrich)
        if (targetIndices.isEmpty()) return users
        val mutable = users.toMutableList()

        targetIndices.forEachIndexed { idx, userIdx ->
            onProgress("正在补全用户主页资料 (${idx + 1}/${targetIndices.size})…")
            val cur = mutable[userIdx]
            val mobile = runCatching {
                DouyinMobileApi.fetchUserProfile(cur.secUid, cookieHeader)
            }.getOrNull()
            if (mobile != null) {
                mutable[userIdx] = cur.copy(
                    nickname = cur.nickname.ifBlank { mobile.nickname },
                    uniqueId = cur.uniqueId.ifBlank { mobile.uniqueId },
                    avatarUrl = cur.avatarUrl.ifBlank { mobile.avatarUrl },
                    signature = cur.signature.ifBlank { mobile.signature },
                    genderCode = if (cur.genderCode != 0) cur.genderCode else mobile.gender,
                    ipLabel = cur.ipLabel.ifBlank { stripIpPrefix(mobile.ipLocation) },
                    province = cur.province.ifBlank { mobile.province },
                    city = cur.city.ifBlank { mobile.city },
                    country = cur.country.ifBlank { mobile.country },
                    followerCount = mobile.followerCount ?: cur.followerCount,
                    totalFavorited = mobile.totalFavorited ?: cur.totalFavorited,
                    awemeCount = mobile.awemeCount ?: cur.awemeCount
                )
            } else {
                val webMeta = runCatching {
                    DouyinExtractor.fetchProfileMeta(cur.secUid, cookieHeader)
                }.getOrNull()
                if (webMeta != null) {
                    mutable[userIdx] = cur.copy(
                        nickname = cur.nickname.ifBlank { webMeta.nickname },
                        avatarUrl = cur.avatarUrl.ifBlank { webMeta.avatarUrl.orEmpty() },
                        signature = cur.signature.ifBlank { webMeta.signature },
                        followerCount = webMeta.followerCount.takeIf { it > 0 } ?: cur.followerCount,
                        totalFavorited = webMeta.totalFavorited.takeIf { it > 0 } ?: cur.totalFavorited,
                        awemeCount = webMeta.awemeCount.takeIf { it > 0 } ?: cur.awemeCount
                    )
                }
            }
            if (idx + 1 < targetIndices.size && delayMs > 0L) {
                runCatching { Thread.sleep(delayMs) }
            }
        }
        return mutable
    }

    private fun csvCell(raw: String): String {
        val escaped = raw.replace("\"", "\"\"")
        return "\"$escaped\""
    }

    private fun escHtml(raw: String): String =
        raw.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")

    fun formatCsv(result: DouyinCommentsResult): String {
        val sb = StringBuilder("\uFEFF类型,作者,IP,点赞,回复对象,内容,图片链接,表情包链接\n")
        for (c in result.comments) {
            sb.append(
                listOf(
                    "评论",
                    c.userNickname,
                    c.ipLabel,
                    c.diggCount.toString(),
                    "",
                    c.text,
                    c.imageUrls.joinToString(" | "),
                    c.stickerUrl.orEmpty()
                ).joinToString(",") { csvCell(it) }
            ).append('\n')
            result.repliesByCid[c.cid].orEmpty().forEach { r ->
                sb.append(
                    listOf(
                        "回复",
                        r.userNickname,
                        r.ipLabel,
                        r.diggCount.toString(),
                        r.replyToUsername,
                        r.text,
                        r.imageUrls.joinToString(" | "),
                        r.stickerUrl.orEmpty()
                    ).joinToString(",") { csvCell(it) }
                ).append('\n')
            }
        }
        return sb.toString()
    }

    fun formatHtml(result: DouyinCommentsResult): String {
        val sb = StringBuilder()
        sb.append("<!DOCTYPE html><html lang=\"zh-CN\"><head><meta charset=\"UTF-8\">")
        sb.append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
        sb.append("<title>${escHtml(result.title)} - 抖音评论</title>")
        sb.append("<style>body{font-family:system-ui,sans-serif;max-width:760px;margin:0 auto;padding:16px;background:#f7f7f8;color:#111}article{background:#fff;border:1px solid #e5e7eb;border-radius:10px;padding:12px;margin:10px 0}.meta{font-size:12px;color:#666}.reply{margin:8px 0 0 18px;padding:8px;border-left:2px solid #2563eb;background:#f8fafc;border-radius:4px}img{max-width:180px;border-radius:6px;margin:6px 6px 0 0}</style>")
        sb.append("</head><body><h1>${escHtml(result.title)}</h1>")
        sb.append("<p class=\"meta\">作者：${escHtml(result.author)} · 作品 ID：${escHtml(result.awemeId)} · 共 ${result.comments.size} 条主评论</p>")
        for (c in result.comments) {
            sb.append("<article><div class=\"meta\"><b>${escHtml(c.userNickname)}</b>")
            if (c.ipLabel.isNotBlank()) sb.append(" · ${escHtml(c.ipLabel)}")
            sb.append(" · ♥ ${c.diggCount}</div><p>${escHtml(c.text)}</p>")
            c.imageUrls.forEach { u -> sb.append("<img src=\"${escHtml(u)}\" loading=\"lazy\">") }
            c.stickerUrl?.let { u -> sb.append("<img src=\"${escHtml(u)}\" loading=\"lazy\">") }
            result.repliesByCid[c.cid].orEmpty().forEach { r ->
                sb.append("<div class=\"reply\"><div class=\"meta\"><b>${escHtml(r.userNickname)}</b>")
                if (r.replyToUsername.isNotBlank()) sb.append(" 回复 ${escHtml(r.replyToUsername)}")
                if (r.ipLabel.isNotBlank()) sb.append(" · ${escHtml(r.ipLabel)}")
                sb.append(" · ♥ ${r.diggCount}</div><p>${escHtml(r.text)}</p>")
                r.imageUrls.forEach { u -> sb.append("<img src=\"${escHtml(u)}\" loading=\"lazy\">") }
                r.stickerUrl?.let { u -> sb.append("<img src=\"${escHtml(u)}\" loading=\"lazy\">") }
                sb.append("</div>")
            }
            sb.append("</article>")
        }
        sb.append("</body></html>")
        return sb.toString()
    }
}
