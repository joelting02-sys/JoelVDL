package com.joel.videodl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DouyinMobileApiTest {
    private val query = "aweme_id=123&aid=1128&device_id=111&version_name=39.5.0"
    private val unix = 1_700_000_000L
    private val licenseId = 1_611_921_764

    @Test
    fun quotePlusEncodesAsteriskAndSpace() {
        assertEquals("1080%2A2400", DouyinMobileApi.quotePlus("1080*2400"))
        assertEquals("Pixel+6", DouyinMobileApi.quotePlus("Pixel 6"))
        assertEquals("arm64-v8a_1.0", DouyinMobileApi.quotePlus("arm64-v8a_1.0"))
    }

    @Test
    fun sm3MatchesOfficialAbcVector() {
        assertEquals(
            "66c7f0f462eeedd9d1f2d46bdc10e4e24167c4875cf2f7a2297da02b8f4ba8e0",
            DouyinSign.sm3Hex("abc".toByteArray(Charsets.UTF_8))
        )
    }

    @Test
    fun gorgon4404MatchesSignerPy() {
        assertEquals(
            "0404b0d300004030bd12eb57387ccee15dbc3694a6177ca72dd5",
            DouyinMobileApi.gorgon4404(query, "", "", unix)
        )
    }

    @Test
    fun gorgon0404IsDeterministicAndCookieSensitive() {
        val g1 = DouyinMobileApi.gorgon0404(query, "", "", unix)
        val g2 = DouyinMobileApi.gorgon0404(query, "", "", unix)
        val gCookie = DouyinMobileApi.gorgon0404(query, "", "sessionid=abc123", unix)
        assertTrue(g1.startsWith("0404d0e40001"))
        assertEquals(52, g1.length)
        assertEquals(g1, g2)
        assertNotEquals(g1, gCookie)
    }

    @Test
    fun ladonMatchesSignerPyFixedRandom() {
        assertEquals(
            "AQIDBBRlRCiEas0D6HtJT6OYC08pznxQ7aPFaGChsJ/91J2q",
            DouyinMobileApi.ladonEncrypt(unix, licenseId, 1128, byteArrayOf(1, 2, 3, 4))
        )
    }

    @Test
    fun argusMatchesSignerPyFixedRand() {
        val value = DouyinMobileApi.argusSign(
            query = query,
            stubHex = "d41d8cd98f00b204e9800998ecf8427e",
            unix = unix,
            aid = 1128,
            licenseId = licenseId,
            platform = 0,
            secDeviceId = "SECDEVICETOKEN1",
            sdkVersion = DouyinMobileApi.DEFAULT_SDK_VERSION_STR,
            sdkVersionInt = DouyinMobileApi.DEFAULT_SDK_VERSION,
            randOverride = 42L
        )
        assertEquals(
            "8oHyrVYEy1xDCDlx64ko40qC6JC9VYY/ZkjJzEl50iSFDw8Yfph1hupLxfKrA9GswSHsfl/Tq+HRReBeJLVFygLW49hrYXjNBZuNiD7ICYc3rXHzsw7kNff+3kzTDafNM+N5dwoyDHfTi9ViW2guJrAW2zlz1pckkG5VDTpqMr8GfDlyANnCP1oM86jqePAIXArm88tcVdR8P2Xw49j5wDOf/L+xwS+HQr0nZs+TBZtifWnlpaak5ZzXFjg37f0HjPNLVsEZhyx7aoJpy/aUmN7DaBv6ts+NKg5/anz4QGfyuQ==",
            value
        )
    }
}
