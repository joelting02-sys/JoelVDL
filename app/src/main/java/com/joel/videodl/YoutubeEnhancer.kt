package com.joel.videodl

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

data class YoutubeDislikeInfo(
    val videoId: String,
    val likes: Long,
    val dislikes: Long,
    val viewCount: Long,
    val rating: Double
)

data class SponsorSegment(
    val category: String,
    val startSec: Double,
    val endSec: Double
)

object YoutubeEnhancer {
    private val ytIdRegex = Regex("""(?:v=|youtu\.be/|shorts/|embed/|live/)([A-Za-z0-9_-]{11})""")

    fun extractVideoId(url: String): String? {
        val host = try {
            URI(url.trim()).host?.lowercase()?.removePrefix("www.") ?: ""
        } catch (_: Exception) {
            ""
        }
        if (host != "youtube.com" && !host.endsWith(".youtube.com") && host != "youtu.be") {
            return null
        }
        return ytIdRegex.find(url)?.groupValues?.getOrNull(1)
    }

    fun fetchDislikeStats(videoId: String): YoutubeDislikeInfo? {
        val conn = (URL("https://returnyoutubedislikeapi.com/votes?videoId=$videoId").openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "JoelVDL/2.0")
        }
        return try {
            if (conn.responseCode !in 200..299) return null
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(body)
            YoutubeDislikeInfo(
                videoId = videoId,
                likes = json.optLong("likes", 0L),
                dislikes = json.optLong("dislikes", 0L),
                viewCount = json.optLong("viewCount", 0L),
                rating = json.optDouble("rating", 0.0)
            )
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    fun fetchSponsorSegments(videoId: String): List<SponsorSegment> {
        val url = "https://sponsor.ajay.app/api/skipSegments?videoID=$videoId&categories=[%22sponsor%22,%22selfpromo%22,%22interaction%22,%22intro%22,%22outro%22]"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "JoelVDL/2.0")
        }
        return try {
            if (conn.responseCode !in 200..299) return emptyList()
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val arr = JSONArray(body)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val seg = o.optJSONArray("segment") ?: continue
                    if (seg.length() >= 2) {
                        add(
                            SponsorSegment(
                                category = o.optString("category", "sponsor"),
                                startSec = seg.optDouble(0, 0.0),
                                endSec = seg.optDouble(1, 0.0)
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        } finally {
            conn.disconnect()
        }
    }
}
