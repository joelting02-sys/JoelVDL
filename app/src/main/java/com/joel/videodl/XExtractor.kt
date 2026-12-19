package com.joel.videodl

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.floor

data class XVideoFormat(
    val url: String,
    val bitrate: Long,
    val width: Int,
    val height: Int,
    val container: String
)

data class XMediaAsset(
    val kind: String, // "video" | "photo" | "gif"
    val url: String,
    val thumbnailUrl: String?,
    val width: Int,
    val height: Int,
    val durationSec: Int,
    val formats: List<XVideoFormat> = emptyList()
)

data class XUserSummary(
    val handle: String,
    val name: String,
    val avatarUrl: String?,
    val bio: String,
    val followers: Long,
    val following: Long,
    val postsCount: Long,
    val mediaCount: Long,
    val verified: Boolean
)

data class XPostData(
    val id: String,
    val url: String,
    val text: String,
    val createdAt: String,
    val author: XUserSummary,
    val likes: Long,
    val reposts: Long,
    val replies: Long,
    val views: Long,
    val bookmarks: Long,
    val media: List<XMediaAsset>,
    val quotedPost: XPostData? = null
)

data class XThreadResult(
    val focal: XPostData,
    val posts: List<XPostData>,
    val truncated: Boolean
)

data class XTrendItem(
    val name: String,
    val context: String,
    val rank: Int?
)

data class XSearchResult(
    val posts: List<XPostData>,
    val cursor: String?
)

data class XProfileInsight(
    val user: XUserSummary,
    val recentPosts: List<XPostData>,
    val avgEngagementRate: Double,
    val topHashtags: List<Pair<String, Int>>,
    val topPosts: List<XPostData>
)

/**
 * Multi-tier X / Twitter extractor & social tool client inspired by LibreGet (`twitter/mod.rs` & `x/fx.rs`).
 * Tiers:
 *   1. Official X GraphQL `TweetResultByRestId` (Authenticated with `auth_token`+`ct0` or Guest Token)
 *   2. FxTwitter API v2 (`https://api.fxtwitter.com/2/status/<id>`)
 *   3. VxTwitter API (`https://api.vxtwitter.com/Twitter/status/<id>`)
 *   4. FxTwitter API v1 (`https://api.fxtwitter.com/status/<id>`)
 *   5. Twitter Syndication (`https://cdn.syndication.twimg.com/tweet-result`, with optional Cookie header)
 *   (Plus yt-dlp with `--cookies` fallback in MainActivity & DownloadService.)
 */
object XExtractor {
    private const val FX_BASE = "https://api.fxtwitter.com/2"
    private const val FX_V1_BASE = "https://api.fxtwitter.com"
    private const val VX_BASE = "https://api.vxtwitter.com/Twitter"
    private const val X_GUEST_ACTIVATE_URL = "https://api.x.com/1.1/guest/activate.json"
    private const val X_GRAPHQL_TWEET_BY_ID = "https://api.x.com/graphql/zAz9764BcLZOJ0JU2wrd1A/TweetResultByRestId"
    private const val X_PUBLIC_BEARER =
        "Bearer AAAAAAAAAAAAAAAAAAAAANRILgAAAAAAnNwIzUejRCOuH5E6I8xnZz4puTs%3D1Zv7ttfk8LF81IUq16cHjhLTvJu4FA33AGWWjCpTnA"
    private const val BROWSER_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private const val USER_AGENT = "JoelVDL/2.0 (+https://github.com/joelting02-sys/JoelVDL)"
    private const val TIMEOUT_MS = 18_000

    private const val GRAPHQL_FEATURES =
        """{"creator_subscriptions_tweet_preview_api_enabled":true,"premium_content_api_read_enabled":false,"communities_web_enable_tweet_community_results_fetch":true,"c9s_tweet_anatomy_moderator_badge_enabled":true,"responsive_web_grok_analyze_button_fetch_trends_enabled":false,"responsive_web_grok_analyze_post_followups_enabled":false,"responsive_web_jetfuel_frame":false,"responsive_web_grok_share_attachment_enabled":true,"articles_preview_enabled":true,"responsive_web_edit_tweet_api_enabled":true,"graphql_is_translatable_rweb_tweet_is_translatable_enabled":true,"view_counts_everywhere_api_enabled":true,"longform_notetweets_consumption_enabled":true,"responsive_web_twitter_article_tweet_consumption_enabled":true,"tweet_awards_web_tipping_enabled":false,"responsive_web_grok_show_grok_translated_post":false,"responsive_web_grok_analysis_button_from_backend":false,"creator_subscriptions_quote_tweet_preview_enabled":false,"freedom_of_speech_not_reach_fetch_enabled":true,"standardized_nudges_misinfo":true,"tweet_with_visibility_results_prefer_gql_limited_actions_policy_enabled":true,"longform_notetweets_rich_text_read_enabled":true,"longform_notetweets_inline_media_enabled":true,"responsive_web_grok_image_annotation_enabled":true,"responsive_web_enhance_cards_enabled":false,"rweb_tipjar_consumption_enabled":true,"responsive_web_graphql_exclude_directive_enabled":true,"verified_phone_label_enabled":false,"responsive_web_graphql_skip_user_profile_image_extensions_enabled":false,"responsive_web_graphql_timeline_navigation_enabled":true}"""

    private val statusRegex = Regex("""/(?:[^/]+/)?status(?:es)?/(\d+)""")
    private val hashtagRegex = Regex("""#([\p{L}\p{N}_]+)""")
    private val dimRegex = Regex("""/vid/(?:avc1|hevc|vp9)/(\d+)x(\d+)/""")

    @Volatile
    private var cachedGuestToken: String? = null

    fun isXUrl(url: String): Boolean {
        val host = try {
            URI(url.trim()).host?.lowercase()?.removePrefix("www.") ?: ""
        } catch (_: Exception) {
            ""
        }
        return host == "x.com" || host.endsWith(".x.com") ||
            host == "twitter.com" || host.endsWith(".twitter.com") ||
            host == "fxtwitter.com" || host == "vxtwitter.com" ||
            host == "fixupx.com" || host == "fixvx.com" ||
            host == "t.co"
    }

    fun resolveShortUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        val host = try {
            URI(trimmed).host?.lowercase() ?: ""
        } catch (_: Exception) {
            ""
        }
        if (host != "t.co") return trimmed
        var current = trimmed
        repeat(3) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 10_000
                readTimeout = 10_000
                requestMethod = "GET"
                setRequestProperty("User-Agent", BROWSER_UA)
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location")?.takeIf { it.isNotBlank() } ?: return current
                    current = try {
                        URI(current).resolve(loc).toString()
                    } catch (_: Exception) {
                        loc
                    }
                    if (extractStatusId(current) != null) return current
                } else {
                    return current
                }
            } finally {
                conn.disconnect()
            }
        }
        return current
    }

    fun extractStatusId(url: String): String? {
        val trimmed = url.trim()
        if (trimmed.all { it.isDigit() } && trimmed.length >= 6) return trimmed
        return statusRegex.find(trimmed)?.groupValues?.getOrNull(1)
    }

    fun isProfileUrl(url: String): Boolean {
        if (!isXUrl(url)) return false
        if (extractStatusId(url) != null) return false
        val uri = try {
            URI(url.trim())
        } catch (_: Exception) {
            return false
        }
        val firstSeg = uri.path.orEmpty().trim('/').split('/').firstOrNull()?.removePrefix("@").orEmpty()
        val reserved = setOf(
            "i", "home", "explore", "search", "hashtag", "intent",
            "notifications", "messages", "settings", "compose", "login", "signup"
        )
        return firstSeg.isNotEmpty() && firstSeg.lowercase() !in reserved &&
            firstSeg.matches(Regex("""[A-Za-z0-9_]{1,30}"""))
    }

    fun extractHandle(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null
        if (!trimmed.contains("://") && !trimmed.contains('/')) {
            return trimmed.removePrefix("@").takeIf { it.matches(Regex("""[A-Za-z0-9_]{1,30}""")) }
        }
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return null
        }
        val firstSeg = uri.path.orEmpty().trim('/').split('/').firstOrNull()?.removePrefix("@").orEmpty()
        if (firstSeg.isEmpty() || firstSeg in listOf("i", "home", "explore", "search", "hashtag", "intent")) {
            return null
        }
        return firstSeg
    }

    fun calculateSyndicationToken(tweetId: String): String {
        val num = tweetId.toDoubleOrNull() ?: 0.0
        val raw = (num / 1e15) * PI
        return doubleToBase36(raw)
            .replace(".", "")
            .trimStart('0')
            .trimEnd('0')
            .ifEmpty { "0" }
    }

    private fun doubleToBase36(value: Double): String {
        if (value == 0.0) return "0"
        val intPart = floor(value).toLong()
        var frac = value - intPart.toDouble()
        val intStr = if (intPart == 0L) "0" else intPart.toString(36)
        if (frac <= 0.0) return intStr
        val sb = StringBuilder(intStr).append('.')
        repeat(12) {
            frac *= 36.0
            val digit = floor(frac).toInt().coerceIn(0, 35)
            sb.append(Character.forDigit(digit, 36))
            frac -= digit
            if (frac <= 0.0) return sb.toString()
        }
        return sb.toString()
    }

    fun photoOrigUrl(raw: String): String {
        val cleaned = raw.trim()
        return try {
            val uri = URI(cleaned)
            val query = uri.rawQuery.orEmpty()
                .split('&')
                .filter { it.isNotBlank() && !it.startsWith("name=") }
                .toMutableList()
            query.add("name=orig")
            URI(uri.scheme, uri.authority, uri.path, query.joinToString("&"), null).toString()
        } catch (_: Exception) {
            if (cleaned.contains('?')) "$cleaned&name=orig" else "$cleaned?name=orig"
        }
    }

    private fun hasDownloadableMedia(post: XPostData): Boolean =
        post.media.isNotEmpty() || !post.quotedPost?.media.isNullOrEmpty()

    fun fetchPost(rawUrl: String, authCookieHeader: String? = null): XPostData {
        val resolved = resolveShortUrl(rawUrl)
        val id = extractStatusId(resolved)
            ?: throw IllegalStateException("无法识别 X 帖子链接中的状态 ID")

        val hasAuth = CookieStore.cookieValue(authCookieHeader, "auth_token") != null
        val errors = mutableListOf<String>()
        var textOnlyFallback: XPostData? = null

        val tiers: List<Pair<String, () -> XPostData>> = if (hasAuth) {
            listOf(
                "GraphQL(登录态)" to { fetchPostFromGraphQl(id, authCookieHeader) },
                "FxTwitter v2" to { fetchPostFromFx(id) },
                "VxTwitter" to { fetchPostFromVx(id) },
                "FxTwitter v1" to { fetchPostFromFxV1(id) },
                "Syndication" to { fetchPostFromSyndication(id, resolved, authCookieHeader) },
                "GraphQL(访客)" to { fetchPostFromGraphQl(id, null) }
            )
        } else {
            listOf(
                "FxTwitter v2" to { fetchPostFromFx(id) },
                "GraphQL(访客)" to { fetchPostFromGraphQl(id, null) },
                "VxTwitter" to { fetchPostFromVx(id) },
                "FxTwitter v1" to { fetchPostFromFxV1(id) },
                "Syndication" to { fetchPostFromSyndication(id, resolved, authCookieHeader) }
            )
        }

        for ((name, fetcher) in tiers) {
            val res = runCatching { fetcher() }
            val post = res.getOrNull()
            if (post != null) {
                if (hasDownloadableMedia(post)) return post
                if (textOnlyFallback == null) textOnlyFallback = post
            } else {
                val msg = res.exceptionOrNull()?.message?.take(120) ?: "失败"
                errors += "$name: $msg"
            }
        }

        textOnlyFallback?.let { return it }
        throw IllegalStateException("X 多通道解析失败（${errors.take(3).joinToString("；")}）")
    }

    fun fetchGuestToken(forceRefresh: Boolean = false): String {
        if (!forceRefresh) {
            cachedGuestToken?.takeIf { it.isNotBlank() }?.let { return it }
        }
        val conn = (URL(X_GUEST_ACTIVATE_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Authorization", X_PUBLIC_BEARER)
            setRequestProperty("User-Agent", BROWSER_UA)
            setRequestProperty("x-twitter-client-language", "en")
            setRequestProperty("x-twitter-active-user", "yes")
            setRequestProperty("Content-Length", "0")
        }
        return try {
            conn.outputStream.use { /* empty POST body */ }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299 || body.isBlank()) {
                throw IllegalStateException("获取 X Guest Token 失败 (HTTP $code)")
            }
            val token = JSONObject(body).optString("guest_token", "").trim()
            if (token.isEmpty()) throw IllegalStateException("X Guest Token 响应缺失")
            cachedGuestToken = token
            token
        } finally {
            conn.disconnect()
        }
    }

    fun fetchPostFromGraphQl(id: String, authCookieHeader: String? = null): XPostData {
        val variables =
            """{"tweetId":"$id","withCommunity":false,"includePromotedContent":false,"withVoice":false}"""
        val url = "$X_GRAPHQL_TWEET_BY_ID?variables=${URLEncoder.encode(variables, "UTF-8")}" +
            "&features=${URLEncoder.encode(GRAPHQL_FEATURES, "UTF-8")}"

        val hasAuth = CookieStore.cookieValue(authCookieHeader, "auth_token") != null
        val ct0 = CookieStore.cookieValue(authCookieHeader, "ct0")

        fun exec(forceGuestRefresh: Boolean): Pair<Int, String> {
            val guestToken = if (!hasAuth) fetchGuestToken(forceGuestRefresh) else null
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                requestMethod = "GET"
                setRequestProperty("Authorization", X_PUBLIC_BEARER)
                setRequestProperty("User-Agent", BROWSER_UA)
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Accept-Language", "en-US,en;q=0.9")
                setRequestProperty("x-twitter-client-language", "en")
                setRequestProperty("x-twitter-active-user", "yes")
                setRequestProperty("Referer", "https://x.com/")
                if (hasAuth && !authCookieHeader.isNullOrBlank()) {
                    setRequestProperty("Cookie", authCookieHeader)
                    setRequestProperty("x-twitter-auth-type", "OAuth2Session")
                    if (!ct0.isNullOrBlank()) {
                        setRequestProperty("x-csrf-token", ct0)
                    }
                } else if (!guestToken.isNullOrBlank()) {
                    setRequestProperty("x-guest-token", guestToken)
                    setRequestProperty("Cookie", "guest_id=v1%3A$guestToken")
                }
            }
            return try {
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                code to body
            } finally {
                conn.disconnect()
            }
        }

        var (code, body) = exec(forceGuestRefresh = false)
        if (!hasAuth && (code == 401 || code == 403 || code == 429)) {
            val retry = exec(forceGuestRefresh = true)
            code = retry.first
            body = retry.second
        }
        if (code !in 200..299 || body.isBlank()) {
            throw IllegalStateException("X GraphQL 返回 HTTP $code")
        }
        return parseGraphQlTweet(JSONObject(body), id)
    }

    fun parseGraphQlTweet(root: JSONObject, fallbackId: String): XPostData {
        val rawResult = root.optJSONObject("data")
            ?.optJSONObject("tweetResult")
            ?.optJSONObject("result")
            ?: throw IllegalStateException("GraphQL 未返回帖子数据")

        val typename = rawResult.optString("__typename", "")
        if (typename == "TweetTombstone" || typename == "TweetUnavailable") {
            val reason = rawResult.optString("reason", "")
            val tomb = rawResult.optJSONObject("tombstone")
                ?.optJSONObject("text")
                ?.optString("text", "")
                .orEmpty()
            val detail = when {
                reason == "NsfwLoggedOut" || tomb.startsWith("Age-restricted", ignoreCase = true) ->
                    "年龄受限内容（需登录 X Cookie）"
                reason == "Protected" -> "私密保护推文"
                tomb.isNotBlank() -> tomb
                else -> "帖子不可用 ($typename)"
            }
            throw IllegalStateException(detail)
        }

        val tweetObj = if (typename == "TweetWithVisibilityResults") {
            rawResult.optJSONObject("tweet") ?: rawResult
        } else {
            rawResult
        }

        val legacy = tweetObj.optJSONObject("legacy")
            ?: throw IllegalStateException("GraphQL 缺少 legacy 字段")
        val id = tweetObj.optString("rest_id", "").ifBlank { legacy.optString("id_str", fallbackId) }

        val userLegacy = tweetObj.optJSONObject("core")
            ?.optJSONObject("user_results")
            ?.optJSONObject("result")
            ?.optJSONObject("legacy")
        val handle = userLegacy?.optString("screen_name", "")?.trim().orEmpty().ifEmpty { "x_user" }
        val name = userLegacy?.optString("name", "")?.trim().orEmpty().ifEmpty { handle }
        val avatar = userLegacy?.optString("profile_image_url_https", "")
            ?.replace("_normal.", "_400x400.")
            ?.takeIf { it.isNotBlank() }

        val noteText = tweetObj.optJSONObject("note_tweet")
            ?.optJSONObject("note_tweet_results")
            ?.optJSONObject("result")
            ?.optString("text", "")
            ?.trim()
            .orEmpty()
        val text = noteText.ifBlank { legacy.optString("full_text", "").trim() }

        val mediaArray = legacy.optJSONObject("extended_entities")?.optJSONArray("media")
            ?: legacy.optJSONObject("entities")?.optJSONArray("media")
            ?: unwrapGraphQlResult(legacy.optJSONObject("retweeted_status_result"))
                ?.optJSONObject("legacy")
                ?.let { it.optJSONObject("extended_entities")?.optJSONArray("media") ?: it.optJSONObject("entities")?.optJSONArray("media") }

        val assets = parseTwitterMediaArray(mediaArray)

        val quotedObj = unwrapGraphQlResult(tweetObj.optJSONObject("quoted_status_result"))
            ?: unwrapGraphQlResult(legacy.optJSONObject("quoted_status_result"))
        val quotedPost = quotedObj?.let { q ->
            val qLegacy = q.optJSONObject("legacy") ?: return@let null
            val qMedia = qLegacy.optJSONObject("extended_entities")?.optJSONArray("media")
                ?: qLegacy.optJSONObject("entities")?.optJSONArray("media")
            val qAssets = parseTwitterMediaArray(qMedia)
            if (qAssets.isEmpty()) null else XPostData(
                id = q.optString("rest_id", ""),
                url = "https://x.com/i/status/${q.optString("rest_id", "")}",
                text = qLegacy.optString("full_text", "").trim(),
                createdAt = qLegacy.optString("created_at", ""),
                author = XUserSummary("x", "X", null, "", 0, 0, 0, 0, false),
                likes = qLegacy.optLong("favorite_count", 0L),
                reposts = qLegacy.optLong("retweet_count", 0L),
                replies = qLegacy.optLong("reply_count", 0L),
                views = 0L,
                bookmarks = qLegacy.optLong("bookmark_count", 0L),
                media = qAssets
            )
        }

        return XPostData(
            id = id,
            url = "https://x.com/$handle/status/$id",
            text = text,
            createdAt = legacy.optString("created_at", ""),
            author = XUserSummary(
                handle = handle,
                name = name,
                avatarUrl = avatar,
                bio = userLegacy?.optString("description", "").orEmpty(),
                followers = userLegacy?.optLong("followers_count", 0L) ?: 0L,
                following = userLegacy?.optLong("friends_count", 0L) ?: 0L,
                postsCount = userLegacy?.optLong("statuses_count", 0L) ?: 0L,
                mediaCount = userLegacy?.optLong("media_count", 0L) ?: 0L,
                verified = tweetObj.optJSONObject("core")?.optJSONObject("user_results")
                    ?.optJSONObject("result")?.optBoolean("is_blue_verified", false) ?: false
            ),
            likes = legacy.optLong("favorite_count", 0L),
            reposts = legacy.optLong("retweet_count", 0L),
            replies = legacy.optLong("reply_count", 0L),
            views = tweetObj.optJSONObject("views")?.optString("count", "")?.toLongOrNull() ?: 0L,
            bookmarks = legacy.optLong("bookmark_count", 0L),
            media = assets,
            quotedPost = quotedPost
        )
    }

    private fun unwrapGraphQlResult(wrapper: JSONObject?): JSONObject? {
        val r = wrapper?.optJSONObject("result") ?: return null
        return if (r.optString("__typename", "") == "TweetWithVisibilityResults") {
            r.optJSONObject("tweet") ?: r
        } else r
    }

    private fun parseTwitterMediaArray(mediaArray: JSONArray?): List<XMediaAsset> {
        if (mediaArray == null) return emptyList()
        val assets = mutableListOf<XMediaAsset>()
        for (i in 0 until mediaArray.length()) {
            val m = mediaArray.optJSONObject(i) ?: continue
            val type = m.optString("type", "")
            val vInfo = m.optJSONObject("video_info") ?: m.optJSONObject("video")
            if (type == "video" || type == "animated_gif" || vInfo != null) {
                val variants = vInfo?.optJSONArray("variants") ?: JSONArray()
                val formats = mutableListOf<XVideoFormat>()
                for (j in 0 until variants.length()) {
                    val v = variants.optJSONObject(j) ?: continue
                    val ct = v.optString("content_type", "")
                    val vUrl = v.optString("url", "").trim()
                    if (vUrl.isBlank()) continue
                    if ((ct == "video/mp4" || vUrl.contains(".mp4")) && !FormatOptions.isManifestUrl(vUrl)) {
                        val br = v.optLong("bitrate", 0L)
                        val (w, h) = parseDimensionsFromUrl(vUrl)
                        formats += XVideoFormat(vUrl, br, w, h, "mp4")
                    } else if (ct.contains("mpegurl", ignoreCase = true) || FormatOptions.isManifestUrl(vUrl)) {
                        formats += XVideoFormat(vUrl, 0L, 0, 0, "m3u8")
                    }
                }
                val mp4Sorted = formats.filter { it.container == "mp4" }.sortedByDescending { it.bitrate }
                val hlsList = formats.filter { it.container == "m3u8" }
                val ordered = mp4Sorted + hlsList
                val bestUrl = ordered.firstOrNull()?.url ?: continue
                val durMs = vInfo?.optLong("duration_millis", 0L) ?: 0L
                val origInfo = m.optJSONObject("original_info")
                assets += XMediaAsset(
                    kind = if (type == "animated_gif") "gif" else "video",
                    url = bestUrl,
                    thumbnailUrl = m.optString("media_url_https", "").takeIf { it.isNotBlank() },
                    width = mp4Sorted.firstOrNull()?.width?.takeIf { it > 0 } ?: origInfo?.optInt("width", 0) ?: 0,
                    height = mp4Sorted.firstOrNull()?.height?.takeIf { it > 0 } ?: origInfo?.optInt("height", 0) ?: 0,
                    durationSec = (durMs / 1000L).toInt().coerceAtLeast(0),
                    formats = ordered
                )
            } else {
                val rawPhoto = m.optString("media_url_https", "")
                    .ifBlank { m.optString("media_url", "") }
                    .ifBlank { m.optString("url", "") }
                if (rawPhoto.isNotBlank()) {
                    val origInfo = m.optJSONObject("original_info")
                    assets += XMediaAsset(
                        kind = "photo",
                        url = photoOrigUrl(rawPhoto),
                        thumbnailUrl = rawPhoto,
                        width = origInfo?.optInt("width", 0) ?: 0,
                        height = origInfo?.optInt("height", 0) ?: 0,
                        durationSec = 0
                    )
                }
            }
        }
        return assets
    }

    fun fetchPostFromFx(id: String): XPostData {
        val root = getJson("$FX_BASE/status/$id")
        val statusObj = root.optJSONObject("status")
            ?: root.optJSONObject("tweet")
            ?: throw IllegalStateException("X 帖子不可用或为私密内容")
        return parseFxPost(statusObj)
            ?: throw IllegalStateException("无法解析 X 帖子内容")
    }

    fun fetchPostFromFxV1(id: String): XPostData {
        val root = getJson("$FX_V1_BASE/status/$id")
        val tweetObj = root.optJSONObject("tweet")
            ?: root.optJSONObject("status")
            ?: throw IllegalStateException("FxTwitter v1 未返回内容")
        return parseFxPost(tweetObj)
            ?: throw IllegalStateException("FxTwitter v1 解析失败")
    }

    fun fetchPostFromVx(id: String): XPostData {
        val root = getJson("$VX_BASE/status/$id")
        return parseVxPost(root, id)
    }

    fun parseVxPost(json: JSONObject, fallbackId: String): XPostData {
        val id = json.optString("tweetID", "").ifBlank { fallbackId }
        val handle = json.optString("user_screen_name", "").trim().ifEmpty { "x_user" }
        val name = json.optString("user_name", "").trim().ifEmpty { handle }
        val avatar = json.optString("user_profile_image_url", "")
            .replace("_normal.", "_400x400.")
            .takeIf { it.isNotBlank() }

        fun parseExtended(arr: JSONArray?): List<XMediaAsset> {
            if (arr == null) return emptyList()
            val out = mutableListOf<XMediaAsset>()
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                val type = m.optString("type", "").lowercase()
                val mUrl = m.optString("url", "").trim()
                if (mUrl.isBlank()) continue
                val sizeObj = m.optJSONObject("size")
                val w = sizeObj?.optInt("width", 0) ?: 0
                val h = sizeObj?.optInt("height", 0) ?: 0
                if (type == "video" || type == "gif") {
                    val isM3u8 = FormatOptions.isManifestUrl(mUrl)
                    val (uw, uh) = parseDimensionsFromUrl(mUrl)
                    val effW = if (uw > 0) uw else w
                    val effH = if (uh > 0) uh else h
                    out += XMediaAsset(
                        kind = if (type == "gif") "gif" else "video",
                        url = mUrl,
                        thumbnailUrl = m.optString("thumbnail_url", "").takeIf { it.isNotBlank() },
                        width = effW,
                        height = effH,
                        durationSec = (m.optLong("duration_millis", 0L) / 1000L).toInt().coerceAtLeast(0),
                        formats = listOf(XVideoFormat(mUrl, 0L, effW, effH, if (isM3u8) "m3u8" else "mp4"))
                    )
                } else {
                    out += XMediaAsset(
                        kind = "photo",
                        url = photoOrigUrl(mUrl),
                        thumbnailUrl = mUrl,
                        width = w,
                        height = h,
                        durationSec = 0
                    )
                }
            }
            return out
        }

        val media = parseExtended(json.optJSONArray("media_extended"))
            .ifEmpty { parseExtended(json.optJSONObject("retweet")?.optJSONArray("media_extended")) }
        val qrt = json.optJSONObject("qrt")?.let { q ->
            val qMedia = parseExtended(q.optJSONArray("media_extended"))
            if (qMedia.isEmpty()) null else parseVxPost(q, q.optString("tweetID", ""))
        }

        return XPostData(
            id = id,
            url = json.optString("tweetURL", "").ifBlank { "https://x.com/$handle/status/$id" },
            text = json.optString("text", "").trim(),
            createdAt = json.optString("date", ""),
            author = XUserSummary(handle, name, avatar, "", 0, 0, 0, 0, false),
            likes = json.optLong("likes", 0L),
            reposts = json.optLong("retweets", 0L),
            replies = json.optLong("replies", 0L),
            views = 0L,
            bookmarks = 0L,
            media = media,
            quotedPost = qrt
        )
    }

    fun fetchPostFromSyndication(
        id: String,
        originalUrl: String,
        authCookieHeader: String? = null
    ): XPostData {
        val token = calculateSyndicationToken(id)
        val url = "https://cdn.syndication.twimg.com/tweet-result?id=$id&token=$token"
        val json = getJson(url, cookieHeader = authCookieHeader)
        val typename = json.optString("__typename", "")
        if (typename == "TweetTombstone" || typename == "TweetUnavailable") {
            throw IllegalStateException("Syndication: 帖子受限或已删除")
        }
        val userObj = json.optJSONObject("user")
        val handle = userObj?.optString("screen_name", "")?.trim().orEmpty().ifEmpty { "x_user" }
        val name = userObj?.optString("name", "")?.trim().orEmpty().ifEmpty { handle }
        val avatar = userObj?.optString("profile_image_url_https", "")?.replace("_normal.", "_400x400.")
        val text = json.optString("text", "").trim()

        val mediaDetails = json.optJSONArray("mediaDetails") ?: json.optJSONArray("photos")
        val assets = parseTwitterMediaArray(mediaDetails).toMutableList()
        if (assets.isEmpty()) {
            val topVideo = json.optJSONObject("video")
            val variants = topVideo?.optJSONArray("variants")
            if (variants != null && variants.length() > 0) {
                val synthetic = JSONArray().put(
                    JSONObject().apply {
                        put("type", "video")
                        put("media_url_https", topVideo.optString("poster", ""))
                        put("video_info", JSONObject().apply {
                            put("duration_millis", topVideo.optLong("durationMs", 0L))
                            put("variants", variants)
                        })
                    }
                )
                assets.addAll(parseTwitterMediaArray(synthetic))
            }
        }

        val quotedPost = json.optJSONObject("quoted_tweet")?.let { qt ->
            val qMedia = parseTwitterMediaArray(qt.optJSONArray("mediaDetails") ?: qt.optJSONArray("photos"))
            if (qMedia.isEmpty()) null else XPostData(
                id = qt.optString("id_str", ""),
                url = "https://x.com/i/status/${qt.optString("id_str", "")}",
                text = qt.optString("text", "").trim(),
                createdAt = qt.optString("created_at", ""),
                author = XUserSummary("x", "X", null, "", 0, 0, 0, 0, false),
                likes = qt.optLong("favorite_count", 0L),
                reposts = 0L,
                replies = 0L,
                views = 0L,
                bookmarks = 0L,
                media = qMedia
            )
        }

        return XPostData(
            id = id,
            url = originalUrl,
            text = text,
            createdAt = json.optString("created_at", ""),
            author = XUserSummary(
                handle = handle,
                name = name,
                avatarUrl = avatar,
                bio = "",
                followers = 0,
                following = 0,
                postsCount = 0,
                mediaCount = 0,
                verified = userObj?.optBoolean("verified", false) ?: false
            ),
            likes = json.optLong("favorite_count", 0L),
            reposts = json.optLong("conversation_count", 0L),
            replies = 0L,
            views = 0L,
            bookmarks = 0L,
            media = assets,
            quotedPost = quotedPost
        )
    }

    fun fetchThread(input: String): XThreadResult {
        val resolved = resolveShortUrl(input)
        val id = extractStatusId(resolved)
            ?: throw IllegalStateException("请输入有效的 X 帖子链接或状态 ID")
        val root = getJson("$FX_BASE/thread/$id")
        val focal = root.optJSONObject("status")?.let(::parseFxPost)
            ?: throw IllegalStateException("未找到该帖子或帖子为私密")
        val posts = mutableListOf<XPostData>()
        var truncated = false
        val threadVal = root.opt("thread")
        when (threadVal) {
            is JSONObject -> {
                truncated = threadVal.optBoolean("truncated", false)
                val arr = threadVal.optJSONArray("statuses") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let(::parseFxPost)?.let { posts += it }
                }
            }
            is JSONArray -> {
                for (i in 0 until threadVal.length()) {
                    threadVal.optJSONObject(i)?.let(::parseFxPost)?.let { posts += it }
                }
            }
        }
        val ordered = if (posts.isEmpty()) listOf(focal) else posts
        return XThreadResult(focal = focal, posts = ordered, truncated = truncated)
    }

    fun fetchProfile(handleOrUrl: String): XUserSummary {
        val handle = extractHandle(handleOrUrl)
            ?: throw IllegalStateException("无法识别 X 用户名（例如 @elonmusk 或主页链接）")
        val root = getJson("$FX_BASE/profile/$handle")
        val userObj = root.optJSONObject("user")
            ?: throw IllegalStateException("未找到 @$handle 的主页信息")
        return parseFxUser(userObj)
    }

    fun fetchProfileMedia(handleOrUrl: String, cursor: String? = null): XSearchResult {
        val handle = extractHandle(handleOrUrl)
            ?: throw IllegalStateException("无法识别 X 用户名")
        val url = if (cursor.isNullOrBlank()) {
            "$FX_BASE/profile/$handle/media?count=100"
        } else {
            "$FX_BASE/profile/$handle/media?count=100&cursor=${URLEncoder.encode(cursor, "UTF-8")}"
        }
        val root = getJson(url)
        val arr = root.optJSONArray("results") ?: JSONArray()
        val list = buildList {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let(::parseFxPost)?.let(::add)
            }
        }
        val nextCursor = root.optJSONObject("cursor")?.optString("bottom", "")?.takeIf { it.isNotBlank() }
        return XSearchResult(list, nextCursor)
    }

    fun analyzeProfile(handleOrUrl: String, limit: Int = 50): XProfileInsight {
        val user = fetchProfile(handleOrUrl)
        val url = "$FX_BASE/profile/${user.handle}/statuses?count=${limit.coerceIn(20, 100)}"
        val root = getJson(url)
        val arr = root.optJSONArray("results") ?: JSONArray()
        val posts = buildList {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let(::parseFxPost)?.let(::add)
            }
        }
        val totalEng = posts.sumOf { it.likes + it.reposts + it.replies }
        val followers = user.followers.coerceAtLeast(1L)
        val avgRate = if (posts.isNotEmpty()) {
            (totalEng.toDouble() / posts.size.toDouble()) / followers.toDouble() * 100.0
        } else 0.0

        val tagCounts = HashMap<String, Int>()
        for (p in posts) {
            for (m in hashtagRegex.findAll(p.text)) {
                val tag = m.groupValues[1]
                tagCounts[tag] = (tagCounts[tag] ?: 0) + 1
            }
        }
        val topTags = tagCounts.entries.sortedByDescending { it.value }.take(8).map { it.key to it.value }
        val topPosts = posts.sortedByDescending { it.likes + it.reposts * 2 }.take(5)
        return XProfileInsight(
            user = user,
            recentPosts = posts,
            avgEngagementRate = avgRate,
            topHashtags = topTags,
            topPosts = topPosts
        )
    }

    fun searchPosts(query: String, feed: String = "latest", cursor: String? = null): XSearchResult {
        val qEnc = URLEncoder.encode(query.trim(), "UTF-8")
        val fEnc = if (feed == "top") "top" else "latest"
        val url = buildString {
            append("$FX_BASE/search?q=$qEnc&feed=$fEnc&count=50")
            if (!cursor.isNullOrBlank()) {
                append("&cursor=${URLEncoder.encode(cursor, "UTF-8")}")
            }
        }
        val root = getJson(url)
        val arr = root.optJSONArray("results") ?: JSONArray()
        val list = buildList {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let(::parseFxPost)?.let(::add)
            }
        }
        val nextCursor = root.optJSONObject("cursor")?.optString("bottom", "")?.takeIf { it.isNotBlank() }
        return XSearchResult(list, nextCursor)
    }

    fun fetchTrends(): List<XTrendItem> {
        val root = getJson("$FX_BASE/trends")
        val arr = root.optJSONArray("trends") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name", "").trim()
                if (name.isNotEmpty()) {
                    add(
                        XTrendItem(
                            name = name,
                            context = o.optString("context", "").trim(),
                            rank = o.optInt("rank", i + 1).takeIf { it > 0 }
                        )
                    )
                }
            }
        }
    }

    fun formatThreadMarkdown(thread: XThreadResult): String {
        val sb = StringBuilder()
        val author = thread.focal.author
        sb.append("# @${author.handle} 的长推 (${thread.posts.size} 条)\n\n")
        sb.append("- 作者：${author.name} (@${author.handle})\n")
        sb.append("- 原帖：${thread.focal.url}\n\n---\n\n")
        thread.posts.forEachIndexed { idx, post ->
            sb.append("### ${idx + 1}/${thread.posts.size}")
            if (post.createdAt.isNotBlank()) sb.append(" · ${post.createdAt}")
            sb.append("\n\n")
            if (post.text.isNotBlank()) sb.append(post.text.trim()).append("\n\n")
            for (m in post.media) {
                sb.append("- [${m.kind.uppercase()}] ${m.url}\n")
            }
            if (post.media.isNotEmpty()) sb.append("\n")
        }
        return sb.toString().trim()
    }

    fun formatThreadHtml(thread: XThreadResult): String {
        val esc = { s: String ->
            s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        }
        val sb = StringBuilder()
        sb.append("<!doctype html><html><meta charset='utf-8'><title>@${esc(thread.focal.author.handle)} Thread</title>")
        sb.append("<style>body{font-family:system-ui,-apple-system,sans-serif;max-width:680px;margin:32px auto;padding:0 16px;background:#f9fafb;color:#0a0a0a;line-height:1.6}")
        sb.append(".card{background:#fff;border:1px solid #e5e5e5;border-radius:12px;padding:16px;margin-bottom:12px}.meta{color:#737373;font-size:12px;margin-bottom:8px}</style>")
        sb.append("<body><h2>${esc(thread.focal.author.name)} (@${esc(thread.focal.author.handle)})</h2>")
        thread.posts.forEachIndexed { i, p ->
            sb.append("<div class='card'><div class='meta'>#${i + 1} · ${esc(p.createdAt)}</div>")
            sb.append("<p>${esc(p.text).replace("\n", "<br/>")}</p>")
            p.media.forEach { m ->
                if (m.kind == "photo") {
                    sb.append("<img src='${esc(m.url)}' style='max-width:100%;border-radius:8px;margin-top:8px'/>")
                } else {
                    sb.append("<p><a href='${esc(m.url)}'>${esc(m.kind.uppercase())} 视频直链</a></p>")
                }
            }
            sb.append("</div>")
        }
        sb.append("</body></html>")
        return sb.toString()
    }

    fun parseFxPost(v: JSONObject): XPostData? {
        if (v.optString("type", "") == "tombstone") return null
        val id = v.optString("id", "").trim()
        if (id.isEmpty()) return null
        val author = v.optJSONObject("author")?.let(::parseFxUser) ?: XUserSummary(
            handle = "x",
            name = "X User",
            avatarUrl = null,
            bio = "",
            followers = 0,
            following = 0,
            postsCount = 0,
            mediaCount = 0,
            verified = false
        )
        val ts = v.optLong("created_timestamp", 0L)
        val createdAt = if (ts > 0L) {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ts * 1000L))
        } else {
            v.optString("created_at", "")
        }

        val mediaList = mutableListOf<XMediaAsset>()
        val seenUrls = HashSet<String>()

        fun parseFxVideoObject(vd: JSONObject) {
            val formats = mutableListOf<XVideoFormat>()
            val fmtArr = vd.optJSONArray("formats")
            if (fmtArr != null) {
                for (j in 0 until fmtArr.length()) {
                    val f = fmtArr.optJSONObject(j) ?: continue
                    val container = f.optString("container", "").lowercase()
                    val fUrl = f.optString("url", "").trim()
                    if (fUrl.isBlank()) continue
                    if ((container == "mp4" || fUrl.contains(".mp4")) && !FormatOptions.isManifestUrl(fUrl)) {
                        val (w, h) = parseDimensionsFromUrl(fUrl)
                        formats += XVideoFormat(
                            url = fUrl,
                            bitrate = f.optLong("bitrate", 0L),
                            width = w,
                            height = h,
                            container = "mp4"
                        )
                    } else if (container.contains("m3u8") || FormatOptions.isManifestUrl(fUrl)) {
                        formats += XVideoFormat(fUrl, 0L, 0, 0, "m3u8")
                    }
                }
            }
            val mp4Sorted = formats.filter { it.container == "mp4" }.sortedByDescending { it.bitrate }
            val hlsList = formats.filter { it.container == "m3u8" }
            val ordered = mp4Sorted + hlsList
            val fallbackBest = vd.optString("url", "").trim()
            val bestUrl = mp4Sorted.firstOrNull()?.url
                ?: fallbackBest.takeIf { it.isNotBlank() }
                ?: ordered.firstOrNull()?.url
                ?: return
            if (!seenUrls.add(bestUrl)) return

            val finalFormats = if (ordered.isEmpty()) {
                val (w, h) = parseDimensionsFromUrl(bestUrl)
                listOf(
                    XVideoFormat(
                        url = bestUrl,
                        bitrate = 0L,
                        width = w,
                        height = h,
                        container = if (FormatOptions.isManifestUrl(bestUrl)) "m3u8" else "mp4"
                    )
                )
            } else ordered

            val durSec = vd.optDouble("duration", 0.0).toInt().coerceAtLeast(0)
            mediaList += XMediaAsset(
                kind = if (vd.optString("type").equals("gif", ignoreCase = true)) "gif" else "video",
                url = bestUrl,
                thumbnailUrl = vd.optString("thumbnail_url", "").takeIf { it.isNotBlank() },
                width = vd.optInt("width", 0),
                height = vd.optInt("height", 0),
                durationSec = durSec,
                formats = finalFormats
            )
        }

        val mediaObj = v.optJSONObject("media")
        if (mediaObj != null) {
            val videos = mediaObj.optJSONArray("videos")
            if (videos != null) {
                for (i in 0 until videos.length()) {
                    videos.optJSONObject(i)?.let(::parseFxVideoObject)
                }
            }
            val allArr = mediaObj.optJSONArray("all")
            if (allArr != null) {
                for (i in 0 until allArr.length()) {
                    val item = allArr.optJSONObject(i) ?: continue
                    val itemType = item.optString("type", "").lowercase()
                    val fmtStr = item.optString("format", "").lowercase()
                    if (itemType == "video" || itemType == "gif" || fmtStr.contains("video")) {
                        parseFxVideoObject(item)
                    } else if (itemType == "photo") {
                        val raw = item.optString("url", "").trim()
                        if (raw.isNotBlank()) {
                            val orig = photoOrigUrl(raw)
                            if (seenUrls.add(orig)) {
                                mediaList += XMediaAsset(
                                    kind = "photo",
                                    url = orig,
                                    thumbnailUrl = raw,
                                    width = item.optInt("width", 0),
                                    height = item.optInt("height", 0),
                                    durationSec = 0
                                )
                            }
                        }
                    }
                }
            }
            val photos = mediaObj.optJSONArray("photos")
            if (photos != null) {
                for (i in 0 until photos.length()) {
                    val p = photos.optJSONObject(i) ?: continue
                    val raw = p.optString("url", "").trim()
                    if (raw.isBlank()) continue
                    val orig = photoOrigUrl(raw)
                    if (seenUrls.add(orig)) {
                        mediaList += XMediaAsset(
                            kind = if (p.optString("type") == "gif") "gif" else "photo",
                            url = orig,
                            thumbnailUrl = raw,
                            width = p.optInt("width", 0),
                            height = p.optInt("height", 0),
                            durationSec = 0
                        )
                    }
                }
            }
        }

        val quote = v.optJSONObject("quote")?.let(::parseFxPost)
            ?: v.optJSONObject("retweet")?.let(::parseFxPost)
        return XPostData(
            id = id,
            url = v.optString("url", "").ifBlank { "https://x.com/${author.handle}/status/$id" },
            text = v.optString("text", ""),
            createdAt = createdAt,
            author = author,
            likes = v.optLong("likes", 0L),
            reposts = v.optLong("reposts", 0L),
            replies = v.optLong("replies", 0L),
            views = v.optLong("views", 0L),
            bookmarks = v.optLong("bookmarks", 0L),
            media = mediaList,
            quotedPost = quote
        )
    }

    private fun parseFxUser(v: JSONObject): XUserSummary {
        return XUserSummary(
            handle = v.optString("screen_name", ""),
            name = v.optString("name", ""),
            avatarUrl = v.optString("avatar_url", "").replace("_normal.", "_400x400.").takeIf { it.isNotBlank() },
            bio = v.optString("description", ""),
            followers = v.optLong("followers", 0L),
            following = v.optLong("following", 0L),
            postsCount = v.optLong("statuses", 0L),
            mediaCount = v.optLong("media_count", 0L),
            verified = v.optJSONObject("verification")?.optBoolean("verified", false) ?: false
        )
    }

    private fun parseDimensionsFromUrl(url: String): Pair<Int, Int> {
        val m = dimRegex.find(url) ?: return 0 to 0
        val w = m.groupValues[1].toIntOrNull() ?: 0
        val h = m.groupValues[2].toIntOrNull() ?: 0
        return w to h
    }

    private fun getJson(url: String, cookieHeader: String? = null): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            requestMethod = "GET"
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
            if (!cookieHeader.isNullOrBlank()) {
                setRequestProperty("Cookie", cookieHeader)
            }
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (body.isBlank()) throw IllegalStateException("X 接口返回空响应 (HTTP $code)")
            val json = JSONObject(body)
            val apiCode = json.optInt("code", code)
            if (apiCode == 404) throw IllegalStateException("帖子或主页不存在（或已设为私密）")
            if (apiCode == 401) throw IllegalStateException("该内容为私密帖子，需登录后用 Cookie 下载")
            if (apiCode == 429) throw IllegalStateException("X 解析请求频率受限，请稍后再试")
            if (apiCode >= 400) {
                val msg = json.optString("message", "HTTP $apiCode")
                throw IllegalStateException("X 解析失败：$msg")
            }
            json
        } finally {
            conn.disconnect()
        }
    }
}
