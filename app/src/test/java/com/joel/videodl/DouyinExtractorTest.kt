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
}
