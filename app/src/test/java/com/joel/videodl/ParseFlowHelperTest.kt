package com.joel.videodl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParseFlowHelperTest {

    private fun sampleProfile(count: Int = 3): CreatorProfileUi {
        val works = (1..count).map { idx ->
            CreatorWorkCard(
                id = "w$idx",
                url = "https://www.douyin.com/video/$idx",
                title = "Work $idx",
                coverUrl = "https://example.com/$idx.jpg",
                durationSec = 10 + idx,
                diggCount = 100L * idx,
                isNote = idx == 2,
                isStory = false,
                hasLivePhoto = false,
                imageCount = if (idx == 2) 3 else 0
            )
        }
        return CreatorProfileUi(
            platform = PlatformKind.DOUYIN,
            profileId = "sec_123",
            name = "Creator A",
            subtitle = "共 $count 个作品",
            avatarUrl = null,
            bio = "bio",
            followerCount = 5000L,
            totalCount = count.toLong(),
            works = works,
            hasMore = true,
            nextCursor = "18",
            isLoadingMore = true,
            isLoadingAll = true
        )
    }

    @Test
    fun resolveParseClick_replacesWhenClipboardHasDifferentValidUrl() {
        val decision = ParseFlowHelper.resolveParseClick(
            currentInput = "https://v.douyin.com/old/",
            clipboardRawText = "复制打开抖音 https://v.douyin.com/new/ 看看"
        )
        assertEquals("https://v.douyin.com/new/", decision.targetUrl)
        assertTrue(decision.replacedFromClipboard)
        assertTrue(decision.forceRefresh)
    }

    @Test
    fun resolveParseClick_replacesWhenInputIsEmptyAndClipboardHasUrl() {
        val decision = ParseFlowHelper.resolveParseClick(
            currentInput = "   ",
            clipboardRawText = "Check https://x.com/user/status/123456"
        )
        assertEquals("https://x.com/user/status/123456", decision.targetUrl)
        assertTrue(decision.replacedFromClipboard)
        assertTrue(decision.forceRefresh)
    }

    @Test
    fun resolveParseClick_keepsInputAndForcesRefreshWhenClipboardMatches() {
        val decision = ParseFlowHelper.resolveParseClick(
            currentInput = "https://x.com/user/status/123456",
            clipboardRawText = "https://x.com/user/status/123456"
        )
        assertEquals("https://x.com/user/status/123456", decision.targetUrl)
        assertFalse(decision.replacedFromClipboard)
        assertTrue(decision.forceRefresh)
    }

    @Test
    fun resolveParseClick_keepsInputAndForcesRefreshWhenClipboardEmptyOrNonUrl() {
        val d1 = ParseFlowHelper.resolveParseClick(
            currentInput = "https://www.bilibili.com/video/BV1xx411c7mD",
            clipboardRawText = null
        )
        assertEquals("https://www.bilibili.com/video/BV1xx411c7mD", d1.targetUrl)
        assertFalse(d1.replacedFromClipboard)
        assertTrue(d1.forceRefresh)

        val d2 = ParseFlowHelper.resolveParseClick(
            currentInput = "https://www.bilibili.com/video/BV1xx411c7mD",
            clipboardRawText = "just plain text note without link"
        )
        assertEquals("https://www.bilibili.com/video/BV1xx411c7mD", d2.targetUrl)
        assertFalse(d2.replacedFromClipboard)
        assertTrue(d2.forceRefresh)
    }

    @Test
    fun profileSnapshot_preservesLoadedWorksSelectionsAndFilter() {
        val profile = sampleProfile(count = 4)
        val snapshot = ParseFlowHelper.createProfileSnapshot(
            profile = profile,
            profileUrl = " https://www.douyin.com/user/MS4wLjABAAAA ",
            selectedWorkIds = setOf("w1", "w3"),
            activeFilter = "video"
        )
        assertEquals("https://www.douyin.com/user/MS4wLjABAAAA", snapshot.profileUrl)
        assertEquals(4, snapshot.profile.works.size)
        assertFalse(snapshot.profile.isLoadingMore)
        assertFalse(snapshot.profile.isLoadingAll)
        assertEquals(setOf("w1", "w3"), snapshot.selectedWorkIds)
        assertEquals("video", snapshot.activeFilter)

        val detailState = ParseUiState(isLoading = false, info = null, returnToProfile = snapshot)
        assertTrue(ParseFlowHelper.shouldShowBackToProfile(detailState))

        val restored = ParseFlowHelper.restoreProfileState(snapshot)
        assertFalse(restored.isLoading)
        assertNull(restored.returnToProfile)
        assertNull(restored.info)
        assertNull(restored.error)
        assertEquals(4, restored.profile?.works?.size)
        assertEquals("18", restored.profile?.nextCursor)
        assertTrue(restored.profile?.hasMore == true)
        assertEquals(setOf("w1", "w3"), restored.profile?.selectedWorkIds)
        assertEquals("video", restored.profile?.activeFilter)
        assertFalse(ParseFlowHelper.shouldShowBackToProfile(restored))
    }

    @Test
    fun shouldShowBackToProfile_falseWhenProfileAlreadyVisibleOrNoSnapshot() {
        val profile = sampleProfile(count = 2)
        val snapshot = ParseFlowHelper.createProfileSnapshot(profile, "https://x.com/joel", null)

        assertFalse(ParseFlowHelper.shouldShowBackToProfile(ParseUiState()))
        assertFalse(ParseFlowHelper.shouldShowBackToProfile(ParseUiState(profile = profile, returnToProfile = snapshot)))
        assertTrue(ParseFlowHelper.shouldShowBackToProfile(ParseUiState(isLoading = true, returnToProfile = snapshot)))
        assertTrue(ParseFlowHelper.shouldShowBackToProfile(ParseUiState(error = "network error", returnToProfile = snapshot)))
    }

    @Test
    fun profileSnapshot_defaultsSelectedIdsToAllWorksWhenNull() {
        val profile = sampleProfile(count = 3)
        val snapshot = ParseFlowHelper.createProfileSnapshot(profile, "https://x.com/joel", null)
        assertEquals(setOf("w1", "w2", "w3"), snapshot.selectedWorkIds)
    }
}
