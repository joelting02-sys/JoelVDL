package com.joel.videodl

data class ParseClickDecision(
    val targetUrl: String,
    val replacedFromClipboard: Boolean,
    val forceRefresh: Boolean
)

object ParseFlowHelper {

    fun resolveParseClick(currentInput: String, clipboardRawText: String?): ParseClickDecision {
        val currentTrimmed = currentInput.trim()
        val currentExtracted = LinkExtractor.extractFirstUrl(currentTrimmed) ?: currentTrimmed
        val clipUrl = LinkExtractor.extractFirstUrl(clipboardRawText)?.trim().orEmpty()
        val shouldReplace = clipUrl.isNotEmpty() && (currentExtracted.isBlank() || clipUrl != currentExtracted)
        return if (shouldReplace) {
            ParseClickDecision(
                targetUrl = clipUrl,
                replacedFromClipboard = true,
                forceRefresh = true
            )
        } else {
            ParseClickDecision(
                targetUrl = currentExtracted,
                replacedFromClipboard = false,
                forceRefresh = true
            )
        }
    }

    fun createProfileSnapshot(
        profile: CreatorProfileUi,
        profileUrl: String,
        selectedWorkIds: Set<String>?,
        activeFilter: String = "all"
    ): ProfileReturnSnapshot {
        val safeSelected = selectedWorkIds ?: profile.works.map { it.id }.toSet()
        return ProfileReturnSnapshot(
            profile = profile.copy(
                isLoadingMore = false,
                isLoadingAll = false
            ),
            profileUrl = profileUrl.trim(),
            selectedWorkIds = safeSelected,
            activeFilter = activeFilter
        )
    }

    fun restoreProfileState(snapshot: ProfileReturnSnapshot): ParseUiState {
        return ParseUiState(
            isLoading = false,
            info = null,
            options = emptyList(),
            error = null,
            profile = snapshot.profile.copy(
                isLoadingMore = false,
                isLoadingAll = false,
                selectedWorkIds = snapshot.selectedWorkIds,
                activeFilter = snapshot.activeFilter
            ),
            returnToProfile = null,
            needsDouyinLogin = false
        )
    }

    fun shouldShowBackToProfile(state: ParseUiState): Boolean {
        return state.returnToProfile != null && state.profile == null
    }
}
