package com.joel.videodl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNoException
import org.junit.Test
import java.io.IOException

class DouyinExtractorTest {

    @Test
    fun extractAwemeId_coversShareVideoAndUserVid() {
        assertEquals(
            "7705382643298683338",
            DouyinExtractor.extractAwemeId("https://www.iesdouyin.com/share/video/7705382643298683338/?region=CN")
        )
        assertEquals(
            "7705382643298683338",
            DouyinExtractor.extractAwemeId("https://www.douyin.com/video/7705382643298683338")
        )
        assertEquals(
            "7705382643298683338",
            DouyinExtractor.extractAwemeId("https://www.douyin.com/user/MS4wLjABAAAA123?vid=7705382643298683338")
        )
    }

    @Test
    fun parseRouterData_fixtureReturnsVideoIdAndPlayUrl() {
        val stream = javaClass.getResourceAsStream("/douyin_share_page.html")
        assertNotNull("Fixture douyin_share_page.html should exist", stream)
        val html = stream!!.bufferedReader(Charsets.UTF_8).use { it.readText() }

        val result = DouyinExtractor.parseRouterData(html)
        assertNotNull("parseRouterData should succeed", result)
        result!!
        assertFalse("videoId should not be blank", result.videoId.isNullOrBlank())
        assertTrue("title should not be blank", result.title.isNotBlank())

        val playUrl = DouyinExtractor.buildPlayUrl(result, "1080p")
        assertTrue("playUrl should contain aweme.snssdk.com/aweme/v1/play/", playUrl.contains("aweme.snssdk.com/aweme/v1/play/"))
        assertTrue("playUrl should contain ratio=1080p", playUrl.contains("ratio=1080p"))
    }

    @Test
    fun liveExtract_shortLinkReturnsVideoId() {
        val result = try {
            DouyinExtractor.extract("https://v.douyin.com/oSep0tapVfs/")
        } catch (e: IOException) {
            assumeNoException("Skipping live test due to network error", e)
            return
        }
        assertFalse("videoId should not be blank", result.videoId.isNullOrBlank())
    }

    @Test
    fun storyAndSlidesAndProfileUrlParsing() {
        assertEquals(
            "7481234567890123456",
            DouyinExtractor.extractAwemeId("https://www.iesdouyin.com/share/slides/7481234567890123456/?u_code=abc")
        )
        assertEquals(
            "7481234567890123456",
            DouyinExtractor.extractAwemeId("https://www.iesdouyin.com/share/story/7481234567890123456/")
        )
        assertEquals(
            "7481234567890123456",
            DouyinExtractor.extractAwemeId("https://www.douyin.com/moment/7481234567890123456")
        )
        assertEquals(
            "7481234567890123456",
            DouyinExtractor.extractAwemeId("https://www.iesdouyin.com/share/?item_ids=7481234567890123456,111")
        )
        assertTrue(DouyinExtractor.urlPrefersStory("https://www.douyin.com/story/7481234567890123456"))
        assertEquals(
            "MS4wLjABAAAA_testUser123",
            DouyinExtractor.extractSecUserId("https://www.douyin.com/user/MS4wLjABAAAA_testUser123?from_tab_name=main")
        )
        assertEquals(
            null,
            DouyinExtractor.extractSecUserId("https://www.douyin.com/user/MS4wLjABAAAA_testUser123?modal_id=7704466212453371235")
        )
        assertTrue(DouyinExtractor.isProfileUrl("https://www.iesdouyin.com/share/user/MS4wLjABAAAA_testUser123/"))
        assertFalse(DouyinExtractor.isProfileUrl("https://www.douyin.com/video/7704466212453371235"))
    }

    @Test
    fun parseStoryLivePhotoBitrateAndWatermarkFallback() {
        val json = org.json.JSONObject(
            """
            {
              "aweme_id": "7481234567890123456",
              "aweme_type": 122,
              "story_ttl": 86400,
              "desc": "日常实况测试",
              "author": { "nickname": "StoryAuthor" },
              "images": [
                {
                  "width": 1080,
                  "height": 1440,
                  "url_list": [
                    "https://p3.douyinpic.com/low.jpeg",
                    "https://p3.douyinpic.com/high.jpeg",
                    "https://p3.douyinpic.com/bad~tplv-dy-water-v1.jpeg"
                  ],
                  "video": {
                    "duration": 2400,
                    "bit_rate": [
                      {
                        "FPS": 30,
                        "bit_rate": 800000,
                        "play_addr": {
                          "width": 720,
                          "height": 960,
                          "data_size": 200000,
                          "url_list": ["https://cdn.example.com/live_720.mp4"]
                        }
                      },
                      {
                        "FPS": 60,
                        "bit_rate": 2400000,
                        "play_addr": {
                          "width": 1080,
                          "height": 1440,
                          "data_size": 600000,
                          "url_list": ["https://aweme.snssdk.com/aweme/v1/playwm/?video_id=live_hi"]
                        }
                      }
                    ]
                  }
                },
                {
                  "width": 1080,
                  "height": 1440,
                  "url_list": ["https://p3.douyinpic.com/only_wm.jpeg?watermark=1"],
                  "download_url_list": ["https://p3.douyinpic.com/fallback_clean.png"]
                }
              ]
            }
            """.trimIndent()
        )

        val parsed = DouyinExtractor.parseAwemeItem(json)
        assertTrue(parsed.isStory)
        assertTrue(parsed.isImagePost)
        assertEquals(1, parsed.livePhotoCount)
        assertEquals("https://p3.douyinpic.com/high.jpeg", parsed.images[0].imageUrl)
        assertEquals("https://aweme.snssdk.com/aweme/v1/play/?video_id=live_hi", parsed.images[0].liveVideoUrl)
        assertEquals("https://p3.douyinpic.com/fallback_clean.png", parsed.images[1].imageUrl)
        assertEquals("png", parsed.images[1].ext)

        val (media, options) = FormatOptions.buildDouyinMediaAndOptions("https://www.douyin.com/story/7481234567890123456", parsed)
        assertTrue(media.isStory)
        assertEquals(1, media.livePhotoCount)
        assertEquals("direct:live_bundle", options.first().formatSelector)
        assertEquals(3, options.first().directUrls.size)
    }

    @Test
    fun parseProfileAndCommentsAndXProfileUrl() {
        val metaJson = """
            {"status_code":0,"user":{"sec_uid":"MS4wLjABAAAA_meta","nickname":"测试作者","signature":"bio","aweme_count":42,"follower_count":999,"avatar_larger":{"url_list":["https://p3.douyinpic.com/a.jpeg"]}}}
        """.trimIndent()
        val meta = DouyinExtractor.parseProfileMetaJson(metaJson)
        assertNotNull(meta)
        assertEquals("测试作者", meta!!.nickname)
        assertEquals(42L, meta.awemeCount)

        val listJson = """
            {"status_code":0,"has_more":1,"max_cursor":12345,"aweme_list":[{"aweme_id":"7700000000000000001","desc":"测试视频","author":{"nickname":"测试作者"},"statistics":{"digg_count":88},"video":{"duration":12000,"width":1080,"height":1920,"play_addr":{"uri":"v1","url_list":["https://cdn.example.com/v.mp4"]}}}]}
        """.trimIndent()
        val page = DouyinExtractor.parseAwemeListJson(listJson)
        assertTrue(page.hasMore)
        assertEquals(12345L, page.maxCursor)
        assertEquals(1, page.works.size)

        val cmtJson = org.json.JSONObject(
            """
            {"comments":[{"cid":"c1","text":"hi <b>","digg_count":5,"user":{"nickname":"A"},"sticker":{"animate_url":{"url_list":["https://p3.douyinpic.com/anim.webp"]},"static_url":{"url_list":["https://p3.douyinpic.com/stat.png"]}},"reply_comment_total":1}],"has_more":0,"cursor":0}
            """.trimIndent()
        )
        val (comments, _, _) = DouyinCommentsExtractor.parseCommentsJson(cmtJson, "7700000000000000001")
        assertEquals(1, comments.size)
        assertEquals("https://p3.douyinpic.com/anim.webp", comments[0].stickerUrl)
        val html = DouyinCommentsExtractor.formatHtml(DouyinCommentsResult("7700000000000000001", "T", "A", comments, emptyMap()))
        assertTrue(html.contains("&lt;b&gt;"))

        assertTrue(XExtractor.isProfileUrl("https://x.com/elonmusk"))
        assertFalse(XExtractor.isProfileUrl("https://x.com/elonmusk/status/1234567890"))
        assertFalse(XExtractor.isProfileUrl("https://x.com/home"))
    }

    @Test
    fun parseAwemeItem_prefersH264OverByteVc2AndH265() {
        val storyJson = org.json.JSONObject(
            """
            {
              "aweme_id": "7721360218340805327",
              "is_story": 1,
              "is_25_story": 1,
              "desc": "story codec test",
              "author": { "nickname": "StoryTester" },
              "video": {
                "duration": 10459,
                "width": 720,
                "height": 1280,
                "is_h265": 0,
                "is_bytevc1": 0,
                "play_addr": { "uri": "uri_main", "url_list": ["https://cdn.example.com/main_h264.mp4"] },
                "play_addr_h264": { "uri": "uri_h264", "width": 720, "height": 1280, "url_list": ["https://cdn.example.com/avc1_720.mp4"] },
                "bit_rate": [
                  { "gear_name": "adapt_lowest_720_2", "is_h265": 2, "is_bytevc1": 2, "bit_rate": 336666, "FPS": 30, "play_addr": { "width": 720, "height": 1280, "url_list": ["https://cdn.example.com/bvc2.mp4"] } },
                  { "gear_name": "adapt_lowest_720_1", "is_h265": 1, "is_bytevc1": 1, "bit_rate": 290000, "FPS": 30, "play_addr": { "width": 720, "height": 1280, "url_list": ["https://cdn.example.com/hevc.mp4"] } }
                ]
              }
            }
            """.trimIndent()
        )
        val parsed = DouyinExtractor.parseAwemeItem(storyJson)
        assertTrue(parsed.isStory)
        assertEquals("https://cdn.example.com/avc1_720.mp4", parsed.rawPlayUrl)
        assertEquals("uri_h264", parsed.videoId)

        val hdJson = org.json.JSONObject(
            """
            {
              "aweme_id": "7721360218340805328",
              "desc": "hd h264 test",
              "author": { "nickname": "StoryTester" },
              "video": {
                "duration": 5000,
                "width": 720,
                "height": 1280,
                "play_addr_h264": { "uri": "uri_h264", "width": 720, "height": 1280, "url_list": ["https://cdn.example.com/avc1_720.mp4"] },
                "bit_rate": [
                  { "is_h265": 0, "is_bytevc1": 0, "bit_rate": 1500000, "FPS": 30, "play_addr": { "width": 1080, "height": 1920, "url_list": ["https://cdn.example.com/avc1_1080.mp4"] } },
                  { "is_h265": 2, "is_bytevc1": 2, "bit_rate": 900000, "FPS": 60, "play_addr": { "width": 1080, "height": 1920, "url_list": ["https://cdn.example.com/bvc2_1080.mp4"] } }
                ]
              }
            }
            """.trimIndent()
        )
        val parsedHd = DouyinExtractor.parseAwemeItem(hdJson)
        assertEquals("https://cdn.example.com/avc1_1080.mp4", parsedHd.rawPlayUrl)
    }
}
