package com.joel.videodl

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class LibreGetFeatureTest {

    @Test
    fun platformDetector_and_linkExtractor_workCorrectly() {
        val mixed = """
            看看这个 https://x.com/OpenAI/status/1899999999999999999 ，还有
            https://v.douyin.com/iRNB58xK/ 和
            https://youtu.be/dQw4w9WgXcQ
        """.trimIndent()
        val urls = LinkExtractor.extractAllUrls(mixed)
        assertEquals(3, urls.size)
        assertEquals(PlatformKind.X, PlatformDetector.detect(urls[0]))
        assertEquals(PlatformKind.DOUYIN, PlatformDetector.detect(urls[1]))
        assertEquals(PlatformKind.YOUTUBE, PlatformDetector.detect(urls[2]))
    }

    @Test
    fun xExtractor_parsesStatusId_token_and_fxPost() {
        assertEquals(
            "1899999999999999999",
            XExtractor.extractStatusId("https://x.com/elonmusk/status/1899999999999999999?s=20")
        )
        assertTrue(XExtractor.calculateSyndicationToken("20").isNotBlank())
        assertEquals(
            "https://pbs.twimg.com/media/abc.jpg?format=jpg&name=orig",
            XExtractor.photoOrigUrl("https://pbs.twimg.com/media/abc.jpg?format=jpg&name=large")
        )

        val fxJson = JSONObject(
            """
            {
              "id": "1234567890",
              "url": "https://x.com/joel/status/1234567890",
              "text": "Testing X video download",
              "created_timestamp": 1760000000,
              "author": {
                "screen_name": "joel",
                "name": "Joel",
                "followers": 1000,
                "following": 50,
                "statuses": 200,
                "media_count": 30
              },
              "likes": 42,
              "reposts": 5,
              "replies": 2,
              "views": 1200,
              "media": {
                "videos": [
                  {
                    "type": "video",
                    "duration": 18.4,
                    "width": 1280,
                    "height": 720,
                    "thumbnail_url": "https://pbs.twimg.com/thumb.jpg",
                    "url": "https://video.twimg.com/ext_tw_video/1/pu/vid/avc1/1280x720/hi.mp4",
                    "formats": [
                      {"container": "mp4", "bitrate": 832000, "url": "https://video.twimg.com/ext_tw_video/1/pu/vid/avc1/640x360/mid.mp4"},
                      {"container": "mp4", "bitrate": 2176000, "url": "https://video.twimg.com/ext_tw_video/1/pu/vid/avc1/1280x720/hi.mp4"}
                    ]
                  }
                ]
              }
            }
            """.trimIndent()
        )
        val post = XExtractor.parseFxPost(fxJson)
        assertNotNull(post)
        post!!
        assertEquals("joel", post.author.handle)
        assertEquals(1, post.media.size)
        val (media, options) = FormatOptions.buildXMediaAndOptions(post.url, post)
        assertEquals(PlatformKind.X, media.platform)
        assertTrue(options.any { it.label.contains("720P") && it.directUrls.first().contains("1280x720") })
        assertTrue(options.any { it.isAudioOnly })
    }

    @Test
    fun douyinExtractor_parsesImageNote_and_filtersWatermarkedUrls() {
        val mockHtml = """
            <html><script>
            window._ROUTER_DATA = {"loaderData":{"note_(id)/page":{"videoInfoRes":{"item_list":[{
                "aweme_id":"7710838267168383601",
                "aweme_type": 68,
                "desc":"实拍图文测试",
                "author":{"nickname":"摄影师"},
                "images":[
                  {
                    "width": 1080,
                    "height": 1440,
                    "url_list": [
                      "https://p3.douyinpic.com/tplv-dy-water/1.jpeg",
                      "https://p3.douyinpic.com/clean/1.jpeg"
                    ]
                  }
                ],
                "music":{"play_url":{"url_list":["https://sf3.music.com/bgm.mp3"]}},
                "video":{"play_addr":{"uri":"https://sf3.music.com/bgm.mp3","url_list":["https://sf3.music.com/bgm.mp3"]}}
            }]}}}};
            </script></html>
        """.trimIndent()

        val parsed = DouyinExtractor.parseRouterData(mockHtml)
        assertNotNull(parsed)
        parsed!!
        assertTrue(parsed.isImagePost)
        assertNull(parsed.videoId)
        assertEquals(1, parsed.images.size)
        assertEquals("https://p3.douyinpic.com/clean/1.jpeg", parsed.images[0].imageUrl)
        assertEquals("https://sf3.music.com/bgm.mp3", parsed.musicUrl)

        val (media, opts) = FormatOptions.buildDouyinMediaAndOptions("https://www.douyin.com/note/7710838267168383601", parsed)
        assertFalse(media.hasVideo)
        assertEquals(1, media.images.size)
        assertTrue(opts.any { it.isImageDownload })
        assertTrue(opts.any { it.isAudioOnly })
    }

    @Test
    fun xExtractor_parsesGraphQlTweet_vxPost_and_guardsHlsOnlyMedia() {
        val gqlJson = JSONObject(
            """
            {
              "data": {
                "tweetResult": {
                  "result": {
                    "__typename": "TweetWithVisibilityResults",
                    "tweet": {
                      "rest_id": "1758192957386342435",
                      "core": {
                        "user_results": {
                          "result": {
                            "is_blue_verified": true,
                            "legacy": {
                              "screen_name": "OpenAI",
                              "name": "OpenAI"
                            }
                          }
                        }
                      },
                      "legacy": {
                        "id_str": "1758192957386342435",
                        "full_text": "Introducing Sora",
                        "favorite_count": 50000,
                        "extended_entities": {
                          "media": [
                            {
                              "type": "video",
                              "media_url_https": "https://pbs.twimg.com/thumb.jpg",
                              "video_info": {
                                "duration_millis": 15200,
                                "variants": [
                                  {"content_type": "application/x-mpegURL", "url": "https://video.twimg.com/ext_tw_video/1/pl/master.m3u8?tag=12"},
                                  {"bitrate": 832000, "content_type": "video/mp4", "url": "https://video.twimg.com/ext_tw_video/1/pu/vid/avc1/640x360/low.mp4"},
                                  {"bitrate": 2176000, "content_type": "video/mp4", "url": "https://video.twimg.com/ext_tw_video/1/pu/vid/avc1/1280x720/hi.mp4"}
                                ]
                              }
                            }
                          ]
                        }
                      }
                    }
                  }
                }
              }
            }
            """.trimIndent()
        )
        val gqlPost = XExtractor.parseGraphQlTweet(gqlJson, "1758192957386342435")
        assertEquals("OpenAI", gqlPost.author.handle)
        assertEquals(1, gqlPost.media.size)
        assertEquals("https://video.twimg.com/ext_tw_video/1/pu/vid/avc1/1280x720/hi.mp4", gqlPost.media[0].url)
        val (_, gqlOpts) = FormatOptions.buildXMediaAndOptions(gqlPost.url, gqlPost)
        val videoOpt = gqlOpts.first { !it.isAudioOnly && !it.isImageDownload }
        assertEquals(1, videoOpt.directUrls.size)
        assertFalse(FormatOptions.isManifestUrl(videoOpt.directUrls.first()))

        val vxJson = JSONObject(
            """
            {
              "tweetID": "1758192957386342435",
              "tweetURL": "https://twitter.com/OpenAI/status/1758192957386342435",
              "text": "Vx test",
              "user_screen_name": "OpenAI",
              "user_name": "OpenAI",
              "media_extended": [
                {
                  "type": "video",
                  "duration_millis": 10000,
                  "size": {"width": 1280, "height": 720},
                  "thumbnail_url": "https://pbs.twimg.com/thumb.jpg",
                  "url": "https://video.twimg.com/ext_tw_video/1/pu/vid/avc1/1280x720/hi.mp4"
                }
              ]
            }
            """.trimIndent()
        )
        val vxPost = XExtractor.parseVxPost(vxJson, "1758192957386342435")
        assertEquals(1, vxPost.media.size)
        assertEquals(1280, vxPost.media[0].width)

        val hlsOnlyFxJson = JSONObject(
            """
            {
              "id": "999000",
              "url": "https://x.com/test/status/999000",
              "text": "HLS only stream",
              "author": {"screen_name": "test", "name": "Test"},
              "media": {
                "all": [
                  {
                    "type": "video",
                    "duration": 22.0,
                    "width": 1920,
                    "height": 1080,
                    "url": "https://video.twimg.com/amplify_video/999/pl/master.m3u8?variant_version=1",
                    "formats": [
                      {"container": "m3u8", "url": "https://video.twimg.com/amplify_video/999/pl/master.m3u8?variant_version=1"}
                    ]
                  }
                ]
              }
            }
            """.trimIndent()
        )
        val hlsPost = XExtractor.parseFxPost(hlsOnlyFxJson)
        assertNotNull(hlsPost)
        val (_, hlsOpts) = FormatOptions.buildXMediaAndOptions(hlsPost!!.url, hlsPost)
        val hlsVideoOpt = hlsOpts.first { !it.isAudioOnly && !it.isImageDownload }
        assertTrue(
            "HLS-only X video must keep directUrls empty so yt-dlp/FFmpeg remuxes instead of saving raw m3u8",
            hlsVideoOpt.directUrls.isEmpty()
        )
        assertTrue(hlsVideoOpt.formatSelector.contains("best"))
    }

    @Test
    fun cookieStore_netscapeToCookieHeader_handlesHttpOnly_and_sanitizeFileName_preservesEmoji() {
        val netscape = """
            # Netscape HTTP Cookie File
            # Comment line
            #HttpOnly_.x.com	TRUE	/	TRUE	1893456000	auth_token	tok_abc_123
            .x.com	TRUE	/	TRUE	1893456000	ct0	csrf_xyz_789
        """.trimIndent()
        val header = CookieStore.netscapeToCookieHeader(netscape)
        assertNotNull(header)
        assertEquals("tok_abc_123", CookieStore.cookieValue(header, "auth_token"))
        assertEquals("csrf_xyz_789", CookieStore.cookieValue(header, "ct0"))

        // 10 UTF-16 chars ending right in the middle of a surrogate pair (each 🔥 is 2 chars)
        val emojiTitle = "abcdefghi🔥🔥🔥/\\:*?\"<>|"
        val sanitized = FormatOptions.sanitizeFileName(emojiTitle, maxChars = 10)
        assertFalse("Must not end with orphan high surrogate", Character.isHighSurrogate(sanitized.last()))
        assertEquals("abcdefghi", sanitized)
        assertTrue(FormatOptions.isManifestUrl("https://video.twimg.com/pl/master.m3u8?tag=14"))
        assertTrue(FormatOptions.isManifestUrl("https://cdn.example.com/stream.mpd"))
        assertFalse(FormatOptions.isManifestUrl("https://video.twimg.com/vid/1280x720/a.mp4?tag=12"))
    }

    @Test
    fun xExtractor_livePublicVideo_resolvesAndDownloadsMp4Header() {
        val post = try {
            XExtractor.fetchPost("https://x.com/OpenAI/status/1758192957386342435")
        } catch (e: IOException) {
            Assume.assumeNoException("Skip live X network test when offline", e)
            return
        }
        assertTrue("Expected video media in public OpenAI Sora post", post.media.any { it.kind == "video" })
        val (_, options) = FormatOptions.buildXMediaAndOptions(post.url, post)
        val mp4Option = options.firstOrNull { !it.isAudioOnly && !it.isImageDownload && it.directUrls.isNotEmpty() }
        assertNotNull("Expected direct MP4 option for public X video", mp4Option)
        val mp4Url = mp4Option!!.directUrls.first()
        assertFalse("Direct URL must not be an m3u8 manifest", FormatOptions.isManifestUrl(mp4Url))

        val conn = (URL(mp4Url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            requestMethod = "GET"
            setRequestProperty("Range", "bytes=0-4095")
            setRequestProperty("Referer", "https://x.com/")
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
            )
        }
        try {
            val code = conn.responseCode
            assertTrue("Expected HTTP 200/206 from video.twimg.com, got $code", code == 200 || code == 206)
            val ct = conn.contentType.orEmpty().lowercase()
            assertTrue("Expected video/* content-type, got $ct", ct.startsWith("video/") || ct.contains("octet-stream"))
            val bytes = conn.inputStream.use { it.readBytes() }
            assertTrue("Expected at least 64 bytes of MP4 header, got ${bytes.size}", bytes.size >= 64)
            val headerAscii = String(bytes.copyOfRange(0, minOf(bytes.size, 64)), Charsets.ISO_8859_1)
            assertTrue("Expected ISO BMFF 'ftyp' header in MP4 bytes", headerAscii.contains("ftyp"))
        } finally {
            conn.disconnect()
        }
    }

    @Test
    fun linkExtractor_cjkShareCopy_cookieDomains_and_bilingualDefaults() {
        assertEquals(
            "http://xhslink.com/a/AbCdEf123",
            LinkExtractor.extractFirstUrl("79 博主发布了一篇小红书笔记 😆 http://xhslink.com/a/AbCdEf123复制本条信息，打开【小红书】")
        )
        assertEquals(
            "https://v.douyin.com/iRNB58xK/",
            LinkExtractor.extractFirstUrl("8.21 复制打开抖音 https://v.douyin.com/iRNB58xK/复制此链接")
        )
        assertEquals(
            "https://b23.tv/xyz999",
            LinkExtractor.extractFirstUrl("【标题】https://b23.tv/xyz999打开哔哩哔哩")
        )
        assertEquals(PlatformKind.XIAOHONGSHU, PlatformDetector.detect("https://www.rednote.com/discovery/item/6a3dd7b60000000007027c2f"))
        assertEquals(PlatformKind.XIAOHONGSHU, PlatformDetector.detect("http://xhslink.com/o/test"))

        assertEquals("xiaohongshu.com", CookieStore.extractDomain("http://xhslink.com/a/abc"))
        assertEquals("xiaohongshu.com", CookieStore.extractDomain("https://www.rednote.com/explore/123"))
        assertEquals("bilibili.com", CookieStore.extractDomain("https://b23.tv/abc"))
        assertEquals("youtube.com", CookieStore.extractDomain("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals("pinterest.com", CookieStore.extractDomain("https://pin.it/abc123"))
        assertEquals("reddit.com", CookieStore.extractDomain("https://redd.it/xyz"))
        assertEquals("x.com", CookieStore.extractDomain("https://fxtwitter.com/OpenAI/status/1"))

        // Bilingual default must be English, switchable to Chinese and back
        assertEquals("en", AppSettings.language.value)
        assertEquals("RedNote", PlatformKind.XIAOHONGSHU.displayLabel())
        assertEquals("Gallery", DownloadMode.IMAGES.displayLabel())
        assertEquals("Download", AppStrings.tr("Download", "下载"))

        AppSettings.setLanguage("zh")
        try {
            assertEquals("zh", AppSettings.language.value)
            assertEquals("小红书", PlatformKind.XIAOHONGSHU.displayLabel())
            assertEquals("图集", DownloadMode.IMAGES.displayLabel())
            assertEquals("下载", AppStrings.tr("Download", "下载"))
        } finally {
            AppSettings.setLanguage("en")
        }
        assertEquals("en", AppSettings.language.value)
    }

    @Test
    fun xiaohongshuExtractor_sanitizesJsState_and_parsesVideoAndCarousel() {
        val videoHtml = """
            <html><script>window.__INITIAL_STATE__={"noteData":{"data":{"noteData":{
              "noteId":"6a3dd7b60000000007027c2f",
              "type":"video",
              "title":"测试视频笔记",
              "desc":"视频描述",
              "user":{"nickname":"测试厨师"},
              "extra":undefined,
              "tagSet":new Set([]),
              "mapObj":new Map([]),
              "imageList":[{"fileId":"1040g008321s2oc7dnu005pea876iv44mjkkpqoo","width":1080,"height":1920}],
              "video":{
                "consumer":{"originVideoKey":"pre_post/orig123456"},
                "media":{
                  "video":{"duration":38},
                  "stream":{"h264":[{"width":1080,"height":1920,"videoBitrate":5200000,"size":24000000,"videoCodec":"h264","masterUrl":"http://sns-v11.rednotecdn.com/stream/test.mp4"}]}
                }
              }
            }}}};</script></html>
        """.trimIndent()

        val state = XiaohongshuExtractor.parseInitialStateJson(videoHtml)
        assertNotNull(state)
        val noteObj = XiaohongshuExtractor.extractNoteObject(state!!, "6a3dd7b60000000007027c2f")
        assertNotNull(noteObj)
        val res = XiaohongshuExtractor.parseNoteJson(noteObj!!, "6a3dd7b60000000007027c2f", "https://www.rednote.com/discovery/item/6a3dd7b60000000007027c2f")
        assertTrue(res.isVideo)
        assertEquals(2, res.videos.size)
        assertEquals("https://sns-video-bd.xhscdn.com/pre_post/orig123456", res.videos[0].url)
        assertEquals("http://sns-v11.rednotecdn.com/stream/test.mp4", res.videos[1].url)
        val (media, opts) = FormatOptions.buildXiaohongshuMediaAndOptions(res.resolvedUrl, res)
        assertEquals(PlatformKind.XIAOHONGSHU, media.platform)
        assertTrue(media.hasVideo)
        assertTrue(opts.any { it.directUrls.firstOrNull()?.contains("sns-video-bd.xhscdn.com") == true })

        val imgHtml = """
            <html><script>window.__INITIAL_STATE__={"note":{"noteDetailMap":{"62e67e47000000002402b67a":{"note":{
              "noteId":"62e67e47000000002402b67a",
              "type":"normal",
              "title":"九宫格图文",
              "user":{"nickname":"摄影博主"},
              "imageList":[
                {"fileId":"01027v016ib49wu5i3z011986460ow3yvj","width":1178,"height":1571,"stream":{"h264":[{"masterUrl":"http://sns-v11.rednotecdn.com/live1.mp4"}]}}
              ]
            }}}}};</script></html>
        """.trimIndent()
        val imgState = XiaohongshuExtractor.parseInitialStateJson(imgHtml)!!
        val imgNote = XiaohongshuExtractor.extractNoteObject(imgState, "62e67e47000000002402b67a")!!
        val imgRes = XiaohongshuExtractor.parseNoteJson(imgNote, "62e67e47000000002402b67a", "https://www.xiaohongshu.com/explore/62e67e47000000002402b67a")
        assertFalse(imgRes.isVideo)
        assertEquals(1, imgRes.images.size)
        assertEquals("https://ci.xiaohongshu.com/01027v016ib49wu5i3z011986460ow3yvj?imageView2/format/jpeg", imgRes.images[0].url)
        assertEquals("http://sns-v11.rednotecdn.com/live1.mp4", imgRes.images[0].liveVideoUrl)
        val (imgMedia, imgOpts) = FormatOptions.buildXiaohongshuMediaAndOptions(imgRes.resolvedUrl, imgRes)
        assertFalse(imgMedia.hasVideo)
        assertTrue(imgOpts.any { it.isImageDownload })
        assertTrue(imgOpts.any { it.id == "xhs_live" })
    }

    @Test
    fun liveMultiPlatform_xiaohongshuVideoAndImage_tiktok_bilibili_pinterest() {
        // 1. Live Xiaohongshu / RedNote: fetch fresh public feed notes (1 video + 1 image carousel)
        val homeHtml = try {
            val conn = (URL("https://www.rednote.com/").openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 15_000
                setRequestProperty("User-Agent", XiaohongshuExtractor.MOBILE_UA)
                setRequestProperty("Accept", "text/html")
            }
            try {
                XiaohongshuExtractor.readResponseText(conn)
            } finally {
                conn.disconnect()
            }
        } catch (e: IOException) {
            Assume.assumeNoException("Skip live multi-platform test when offline", e)
            return
        }
        val homeState = XiaohongshuExtractor.parseInitialStateJson(homeHtml)
        assertNotNull("RedNote home __INITIAL_STATE__ must parse", homeState)
        val notes = homeState!!.optJSONObject("home")?.optJSONArray("notes")
        assertNotNull(notes)
        assertTrue("Expected live notes on RedNote home", notes!!.length() > 0)

        var videoUrl: String? = null
        var imageUrl: String? = null
        for (i in 0 until notes.length()) {
            val n = notes.optJSONObject(i) ?: continue
            val id = n.optString("id", "")
            val tok = n.optString("xsecToken", "")
            if (id.isBlank() || tok.isBlank()) continue
            val link = "https://www.xiaohongshu.com/explore/$id?xsec_token=$tok&xsec_source=pc_feed"
            if (n.optString("type") == "video" && videoUrl == null) videoUrl = link
            if (n.optString("type") != "video" && imageUrl == null) imageUrl = link
        }
        assertNotNull("Expected at least 1 live RedNote video sample", videoUrl)
        assertNotNull("Expected at least 1 live RedNote image sample", imageUrl)

        val xhsVid = XiaohongshuExtractor.extract(videoUrl!!)
        assertTrue("Expected live RedNote video streams", xhsVid.videos.isNotEmpty())
        verifyMp4Header(xhsVid.videos.first().url, XiaohongshuExtractor.REFERER, XiaohongshuExtractor.DESKTOP_UA)

        val xhsImg = XiaohongshuExtractor.extract(imageUrl!!)
        assertTrue("Expected live RedNote images", xhsImg.images.isNotEmpty())
        verifyImageHeader(xhsImg.images.first().url, XiaohongshuExtractor.REFERER)

        // 2. Live TikTok Video
        val tt = TikTokExtractor.extract("https://www.tiktok.com/@tiktok/video/7106594312292453675")
        assertTrue("Expected TikTok video URL", tt.videos.isNotEmpty())
        verifyMp4Header(tt.videos.first().url, TikTokExtractor.REFERER, tt.videos.first().userAgent ?: HttpSafeReader.DESKTOP_UA)

        // 3. Live Bilibili Video (grab fresh popular BVID to avoid deleted/geo-locked samples)
        val biliConn = (URL("https://api.bilibili.com/x/web-interface/popular?ps=2&pn=1").openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", HttpSafeReader.DESKTOP_UA)
            setRequestProperty("Referer", BilibiliExtractor.REFERER)
        }
        val popBody = try { HttpSafeReader.readText(biliConn) } finally { biliConn.disconnect() }
        val bvid = JSONObject(popBody).getJSONObject("data").getJSONArray("list").getJSONObject(0).getString("bvid")
        val bili = BilibiliExtractor.extract("https://www.bilibili.com/video/$bvid")
        assertTrue("Expected Bilibili direct MP4 stream", bili.videos.isNotEmpty())
        verifyMp4Header(bili.videos.first().url, BilibiliExtractor.REFERER, HttpSafeReader.DESKTOP_UA)

        // 4. Live Pinterest Image Pin
        val pin = PinterestExtractor.extract("https://www.pinterest.com/pin/99360735500167749/")
        assertTrue("Expected Pinterest original image", pin.images.isNotEmpty())
        verifyImageHeader(pin.images.first().url, PinterestExtractor.REFERER)
    }

    private fun verifyMp4Header(url: String, referer: String, ua: String) {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            requestMethod = "GET"
            setRequestProperty("Range", "bytes=0-4095")
            setRequestProperty("Referer", referer)
            setRequestProperty("User-Agent", ua)
        }
        try {
            val code = conn.responseCode
            assertTrue("Expected HTTP 200/206 for MP4 ($url), got $code", code == 200 || code == 206)
            val bytes = conn.inputStream.use { it.readBytes() }
            assertTrue("Expected >= 64 bytes of MP4 header, got ${bytes.size}", bytes.size >= 64)
            val ascii = String(bytes.copyOfRange(0, minOf(bytes.size, 64)), Charsets.ISO_8859_1)
            assertTrue("Expected ISO BMFF 'ftyp' box in MP4 ($url)", ascii.contains("ftyp"))
        } finally {
            conn.disconnect()
        }
    }

    private fun verifyImageHeader(url: String, referer: String) {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            requestMethod = "GET"
            setRequestProperty("Referer", referer)
            setRequestProperty("User-Agent", HttpSafeReader.DESKTOP_UA)
        }
        try {
            val code = conn.responseCode
            assertTrue("Expected HTTP 200 for image ($url), got $code", code == 200)
            val bytes = conn.inputStream.use { it.readBytes() }
            assertTrue("Expected >= 512 bytes for image, got ${bytes.size}", bytes.size >= 512)
            val isJpeg = bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()
            val isPng = bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte()
            val isWebp = bytes.size >= 12 && bytes[0] == 'R'.code.toByte() && bytes[8] == 'W'.code.toByte()
            val isGif = bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte()
            assertTrue("Expected JPEG/PNG/WebP/GIF magic bytes for image ($url)", isJpeg || isPng || isWebp || isGif)
        } finally {
            conn.disconnect()
        }
    }

    @Test
    fun appUpdater_semverComparison_and_releaseJsonParsing() {
        assertTrue(AppUpdater.compareSemver("v2.0.5", "2.0.4") > 0)
        assertTrue(AppUpdater.compareSemver("2.1.0", "2.0.9") > 0)
        assertEquals(0, AppUpdater.compareSemver("v2.0.5", "2.0.5"))
        assertTrue(AppUpdater.compareSemver("2.0.4", "2.0.5") < 0)

        val sha = "684cc311b291c55b7dd3da97491beb2b62ffb590bf86a1ae9ae53f4918ba71aa"
        val sampleJson = """
            {
              "tag_name": "v2.0.5",
              "name": "JoelVDL v2.0.5",
              "body": "Library preview window & GitHub self-updater",
              "html_url": "https://github.com/joelting02-sys/JoelVDL/releases/tag/v2.0.5",
              "assets": [
                {
                  "name": "JoelVDL-v2.0.5.apk",
                  "size": 68000000,
                  "digest": "sha256:$sha",
                  "browser_download_url": "https://github.com/joelting02-sys/JoelVDL/releases/download/v2.0.5/JoelVDL-v2.0.5.apk"
                },
                {
                  "name": "JoelVDL-v2.0.5.apk.sha256",
                  "size": 90,
                  "browser_download_url": "https://github.com/joelting02-sys/JoelVDL/releases/download/v2.0.5/JoelVDL-v2.0.5.apk.sha256"
                }
              ]
            }
        """.trimIndent()
        val parsed = AppUpdater.parseLatestReleaseJson(sampleJson)
        assertNotNull(parsed)
        assertEquals("2.0.5", parsed!!.version)
        assertEquals("JoelVDL-v2.0.5.apk", parsed.apkName)
        assertEquals(sha, parsed.expectedSha256)
        assertEquals(68_000_000L, parsed.apkSizeBytes)
    }

    @Test
    fun v210_galleryCoalescing_cleanWebViewUa_and_fakeSegmentFilter() {
        val now = 1_700_000_000_000L
        val splitItems = listOf(
            MediaAsset("a3", "旅行日记 (3/3)", "RedNote", AssetKind.IMAGE, "content://img/3", "3.jpg", "image/jpeg", 200_000L, "https://xhs.test/1", now + 2000),
            MediaAsset("a2", "旅行日记 (2/3)", "RedNote", AssetKind.IMAGE, "content://img/2", "2.jpg", "image/jpeg", 180_000L, "https://xhs.test/1", now + 1000),
            MediaAsset("a1", "旅行日记 (1/3)", "RedNote", AssetKind.IMAGE, "content://img/1", "1.jpg", "image/jpeg", 220_000L, "https://xhs.test/1", now),
            MediaAsset("v1", "独立视频", "X", AssetKind.VIDEO, "content://vid/1", "v.mp4", "video/mp4", 4_000_000L, "https://x.com/u/status/1", now + 5000)
        )
        val merged = MediaLibraryRepository.coalesceCarouselAssets(splitItems)
        assertEquals(2, merged.size)
        val gallery = merged.first { it.kind == AssetKind.IMAGE }
        assertEquals("旅行日记", gallery.title)
        assertEquals(3, gallery.itemCount)
        assertEquals("content://img/1", gallery.uriString)
        assertEquals(listOf("content://img/2", "content://img/3"), gallery.extraUris)
        assertEquals(600_000L, gallery.sizeBytes)

        val rawWvUa = "Mozilla/5.0 (Linux; Android 14; SM-S928B Build/UP1A; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/131.0.6778.200 Mobile Safari/537.36"
        val cleanUa = BrowserActivity.sanitizeWebViewUa(rawWvUa)
        assertFalse(cleanUa.contains("; wv"))
        assertFalse(cleanUa.contains("Version/4.0"))
        assertTrue(cleanUa.contains("Chrome/131.0.6778.200"))

        assertTrue(BrowserActivity.isSmallOrFakeSegment("https://video.twimg.com/aud/init.mp4", 786L, "video/mp4"))
        assertTrue(BrowserActivity.isSmallOrFakeSegment("https://cdn.example.com/v.mp4", 120_000L, "text/html; charset=utf-8"))
        assertFalse(BrowserActivity.isSmallOrFakeSegment("https://video.twimg.com/vid/720/a.mp4", 4_884_006L, "video/mp4"))
        assertFalse(BrowserActivity.isSmallOrFakeSegment("https://cdn.example.com/master.m3u8", 1_200L, "application/vnd.apple.mpegurl"))
    }
}
