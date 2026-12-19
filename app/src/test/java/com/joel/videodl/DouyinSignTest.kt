package com.joel.videodl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DouyinSignTest {

    private val ua =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/146.0.0.0 Safari/537.36"
    private val rawQ =
        "device_platform=webapp&aid=6383&aweme_id=7481234567890123456&uifid=test+uif%2Fid&msToken=tok123"
    private val normQ =
        "device_platform=webapp&aid=6383&aweme_id=7481234567890123456&uifid=test%2Buif%2Fid&msToken=tok123"
    private val expectedAbogusFixed =
        "O7UfhzU7dNmfCdMbuKrR97rUGHnMrPSyxsTobbHTSOuGLZeOUSNIYOGPJooYsEoL4RB0hF3Hzd0MbDVcqTUkpC9pKmpDuOhW-4Vn96XL0qwXTts/LqmiehhFwwsC0mJN-5C-E1gRIs0xIjVR9qVplB/aH5Fq5cDgRrpVp/byCEA6DA8kkx-zO9hkLg-c"
    private val expectedAbogusNorm =
        "O7UfhzU7dNmfCdMbuKrR97rUGHnMrPSyPsToWKqTSxuvLZtcUSNIYOGPJooYsEoL4RB0hF3Hzd0MbDVcqTUkpC9pKmpDuOhW-4Vn96XL0qwXTts/LqmiehhFwwsC0mJN-5C-E1gRIs0xIjVR9qVplB/aH5Fq5cDgRrpVp/byCEA6DA8kkx-zO9hkLgR3"
    private val expectedWebSign = "0e764497c4b986f702fe525b15551dc3"

    @Test
    fun sm3MatchesStandardVector() {
        val abc = DouyinSign.sm3Hex("abc".toByteArray(Charsets.UTF_8))
        assertEquals(
            "66c7f0f462eeedd9d1f2d46bdc10e4e24167c4875cf2f7a2297da02b8f4ba8e0",
            abc
        )
    }

    @Test
    fun goldenVectorsMatchTikTokDownloader() {
        val fixedRng = { 0.5 }
        val nowMs = 1_797_696_000_000L

        val abRaw = DouyinSign.generateABogusWithRng(
            query = rawQ,
            body = "",
            userAgent = ua,
            browserInfo = DouyinSign.DEFAULT_BROWSER_INFO,
            nowMs = nowMs,
            rng = fixedRng
        )
        assertEquals(expectedAbogusFixed, abRaw)

        val norm = DouyinSign.websignNormalizeQuery(rawQ)
        assertEquals(normQ, norm)

        val abNorm = DouyinSign.generateABogusWithRng(
            query = norm,
            body = "",
            userAgent = ua,
            browserInfo = DouyinSign.DEFAULT_BROWSER_INFO,
            nowMs = nowMs,
            rng = fixedRng
        )
        assertEquals(expectedAbogusNorm, abNorm)

        val signedQuery = "$norm&a_bogus=${DouyinSign.quoteUnreserved(abNorm)}"
        val (finalQuery, sig) = DouyinSign.websignSignWithTimestamp(
            query = signedQuery,
            uifid = "test+uif/id",
            timestampSec = 1_797_696_000L
        )
        assertEquals(expectedWebSign, sig)
        assertTrue(finalQuery.endsWith("&x-secsdk-web-signature=$expectedWebSign"))
        assertTrue(finalQuery.contains("&timestamp=1797696000&"))
    }

    @Test
    fun protectedPathsDetectedCorrectly() {
        assertTrue(DouyinSign.isSignProtectedUrl("https://www.douyin.com/aweme/v1/web/aweme/detail/"))
        assertTrue(DouyinSign.isSignProtectedUrl("https://www.douyin.com/aweme/v1/web/aweme/post?sec_user_id=abc"))
        assertFalse(DouyinSign.isSignProtectedUrl("https://www.iesdouyin.com/web/api/v2/aweme/slidesinfo/"))
    }
}
