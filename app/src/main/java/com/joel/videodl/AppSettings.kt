package com.joel.videodl

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class DownloadMode(val id: String, val label: String) {
    AUTO("auto", "Auto"),
    VIDEO("video", "Video"),
    IMAGES("image", "Gallery"),
    AUDIO("audio", "Audio");

    fun displayLabel(lang: String = AppSettings.language.value): String = when (this) {
        AUTO -> AppStrings.tr("Auto", "自动", lang)
        VIDEO -> AppStrings.tr("Video", "视频", lang)
        IMAGES -> AppStrings.tr("Gallery", "图集", lang)
        AUDIO -> AppStrings.tr("Audio", "音频", lang)
    }
}

object AppSettings {
    const val MAX_CONCURRENT = 3
    const val DEFAULT_GITHUB_REPO = "joelting02-sys/JoelVDL"
    private const val PREFS_NAME = "joel_video_dl_settings"
    private const val KEY_THREADS = "threads"
    private const val KEY_USE_ARIA2C = "use_aria2c"
    private const val KEY_UPDATE_CHANNEL = "update_channel"
    private const val KEY_QUICK_QUALITY = "quick_quality"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_AUDIO_FORMAT = "audio_format"
    private const val KEY_SUBTITLE_MODE = "subtitle_mode"
    private const val KEY_EMBED_META = "embed_meta"
    private const val KEY_SPONSORBLOCK = "sponsorblock"
    private const val KEY_FORCE_H264 = "force_h264"
    private const val KEY_PLATFORM_FOLDERS = "platform_folders"
    private const val KEY_FONT_PRESET = "font_preset"
    private const val KEY_APP_LANGUAGE = "app_language"
    private const val KEY_AUTO_CHECK_UPDATE = "auto_check_app_update"
    private const val KEY_AUTO_PARSE_CLIPBOARD = "auto_parse_clipboard"
    private const val KEY_PINNED_TOOLS = "pinned_tools"

    private lateinit var prefs: SharedPreferences

    private val _threads = MutableStateFlow(8)
    val threads: StateFlow<Int> = _threads.asStateFlow()

    private val _useAria2c = MutableStateFlow(true)
    val useAria2c: StateFlow<Boolean> = _useAria2c.asStateFlow()

    private val _updateChannel = MutableStateFlow("nightly")
    val updateChannel: StateFlow<String> = _updateChannel.asStateFlow()

    private val _quickQuality = MutableStateFlow("best")
    val quickQuality: StateFlow<String> = _quickQuality.asStateFlow()

    private val _themeMode = MutableStateFlow("system")
    val themeMode: StateFlow<String> = _themeMode.asStateFlow()

    private val _audioFormat = MutableStateFlow("mp3")
    val audioFormat: StateFlow<String> = _audioFormat.asStateFlow()

    private val _subtitleMode = MutableStateFlow("none") // "none" | "srt" | "embed"
    val subtitleMode: StateFlow<String> = _subtitleMode.asStateFlow()

    private val _embedMetadata = MutableStateFlow(true)
    val embedMetadata: StateFlow<Boolean> = _embedMetadata.asStateFlow()

    private val _sponsorBlock = MutableStateFlow(false)
    val sponsorBlock: StateFlow<Boolean> = _sponsorBlock.asStateFlow()

    private val _forceH264 = MutableStateFlow(false)
    val forceH264: StateFlow<Boolean> = _forceH264.asStateFlow()

    private val _platformSubfolders = MutableStateFlow(false)
    val platformSubfolders: StateFlow<Boolean> = _platformSubfolders.asStateFlow()

    private val _fontPreset = MutableStateFlow("clean")
    val fontPreset: StateFlow<String> = _fontPreset.asStateFlow()

    private val _language = MutableStateFlow("en") // "en" (default) | "zh"
    val language: StateFlow<String> = _language.asStateFlow()
    val isEnglish: Boolean get() = _language.value != "zh"

    private val _autoCheckUpdate = MutableStateFlow(true)
    val autoCheckUpdate: StateFlow<Boolean> = _autoCheckUpdate.asStateFlow()

    private val _autoParseClipboard = MutableStateFlow(true)
    val autoParseClipboard: StateFlow<Boolean> = _autoParseClipboard.asStateFlow()

    private val _pinnedTools = MutableStateFlow<Set<String>>(emptySet())
    val pinnedTools: StateFlow<Set<String>> = _pinnedTools.asStateFlow()

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _threads.value = prefs.getInt(KEY_THREADS, 8).let { if (it in listOf(1, 4, 8, 16)) it else 8 }
        _useAria2c.value = prefs.getBoolean(KEY_USE_ARIA2C, true)
        _updateChannel.value = prefs.getString(KEY_UPDATE_CHANNEL, "nightly")
            ?.takeIf { it == "stable" || it == "nightly" } ?: "nightly"
        _quickQuality.value = prefs.getString(KEY_QUICK_QUALITY, "best")
            ?.takeIf { it in listOf("best", "1080", "720", "480", "mp3") } ?: "best"
        _themeMode.value = prefs.getString(KEY_THEME_MODE, "system")
            ?.takeIf { it in listOf("system", "light", "dark") } ?: "system"
        _audioFormat.value = prefs.getString(KEY_AUDIO_FORMAT, "mp3")
            ?.takeIf { it in listOf("mp3", "m4a", "opus", "flac", "wav") } ?: "mp3"
        _subtitleMode.value = prefs.getString(KEY_SUBTITLE_MODE, "none")
            ?.takeIf { it in listOf("none", "srt", "embed") } ?: "none"
        _embedMetadata.value = prefs.getBoolean(KEY_EMBED_META, true)
        _sponsorBlock.value = prefs.getBoolean(KEY_SPONSORBLOCK, false)
        _forceH264.value = prefs.getBoolean(KEY_FORCE_H264, false)
        _platformSubfolders.value = prefs.getBoolean(KEY_PLATFORM_FOLDERS, false)
        _fontPreset.value = "clean"
        _language.value = prefs.getString(KEY_APP_LANGUAGE, "en")
            ?.takeIf { it == "en" || it == "zh" } ?: "en"
        _autoCheckUpdate.value = prefs.getBoolean(KEY_AUTO_CHECK_UPDATE, true)
        _autoParseClipboard.value = prefs.getBoolean(KEY_AUTO_PARSE_CLIPBOARD, true)
        _pinnedTools.value = prefs.getStringSet(KEY_PINNED_TOOLS, emptySet())?.toSet().orEmpty()
    }

    fun setThreads(value: Int) {
        val valid = value.coerceIn(1, 16)
        _threads.value = valid
        if (::prefs.isInitialized) prefs.edit().putInt(KEY_THREADS, valid).apply()
    }

    fun setUseAria2c(enabled: Boolean) {
        _useAria2c.value = enabled
        if (::prefs.isInitialized) prefs.edit().putBoolean(KEY_USE_ARIA2C, enabled).apply()
    }

    fun setUpdateChannel(channel: String) {
        val valid = if (channel == "nightly") "nightly" else "stable"
        _updateChannel.value = valid
        if (::prefs.isInitialized) prefs.edit().putString(KEY_UPDATE_CHANNEL, valid).apply()
    }

    fun setQuickQuality(quality: String) {
        val valid = if (quality in listOf("best", "1080", "720", "480", "mp3")) quality else "best"
        _quickQuality.value = valid
        if (::prefs.isInitialized) prefs.edit().putString(KEY_QUICK_QUALITY, valid).apply()
    }

    fun setThemeMode(mode: String) {
        val valid = if (mode in listOf("system", "light", "dark")) mode else "system"
        _themeMode.value = valid
        if (::prefs.isInitialized) prefs.edit().putString(KEY_THEME_MODE, valid).apply()
    }

    fun setAudioFormat(fmt: String) {
        val valid = if (fmt in listOf("mp3", "m4a", "opus", "flac", "wav")) fmt else "mp3"
        _audioFormat.value = valid
        if (::prefs.isInitialized) prefs.edit().putString(KEY_AUDIO_FORMAT, valid).apply()
    }

    fun setSubtitleMode(mode: String) {
        val valid = if (mode in listOf("none", "srt", "embed")) mode else "none"
        _subtitleMode.value = valid
        if (::prefs.isInitialized) prefs.edit().putString(KEY_SUBTITLE_MODE, valid).apply()
    }

    fun setEmbedMetadata(enabled: Boolean) {
        _embedMetadata.value = enabled
        if (::prefs.isInitialized) prefs.edit().putBoolean(KEY_EMBED_META, enabled).apply()
    }

    fun setSponsorBlock(enabled: Boolean) {
        _sponsorBlock.value = enabled
        if (::prefs.isInitialized) prefs.edit().putBoolean(KEY_SPONSORBLOCK, enabled).apply()
    }

    fun setForceH264(enabled: Boolean) {
        _forceH264.value = enabled
        if (::prefs.isInitialized) prefs.edit().putBoolean(KEY_FORCE_H264, enabled).apply()
    }

    fun setPlatformSubfolders(enabled: Boolean) {
        _platformSubfolders.value = enabled
        if (::prefs.isInitialized) prefs.edit().putBoolean(KEY_PLATFORM_FOLDERS, enabled).apply()
    }

    fun setFontPreset(@Suppress("UNUSED_PARAMETER") preset: String) {
        _fontPreset.value = "clean"
        if (::prefs.isInitialized) prefs.edit().putString(KEY_FONT_PRESET, "clean").apply()
    }

    fun setLanguage(lang: String) {
        val valid = if (lang == "zh") "zh" else "en"
        _language.value = valid
        if (::prefs.isInitialized) prefs.edit().putString(KEY_APP_LANGUAGE, valid).apply()
    }

    fun setAutoCheckUpdate(enabled: Boolean) {
        _autoCheckUpdate.value = enabled
        if (::prefs.isInitialized) prefs.edit().putBoolean(KEY_AUTO_CHECK_UPDATE, enabled).apply()
    }

    fun setAutoParseClipboard(enabled: Boolean) {
        _autoParseClipboard.value = enabled
        if (::prefs.isInitialized) prefs.edit().putBoolean(KEY_AUTO_PARSE_CLIPBOARD, enabled).apply()
    }

    fun togglePinnedTool(toolKey: String) {
        val next = _pinnedTools.value.toMutableSet()
        if (!next.add(toolKey)) next.remove(toolKey)
        _pinnedTools.value = next
        if (::prefs.isInitialized) prefs.edit().putStringSet(KEY_PINNED_TOOLS, next).apply()
    }

    fun quickQualityOption(): QualityOption {
        val audioFmt = _audioFormat.value.uppercase()
        return when (_quickQuality.value) {
            "1080" -> QualityOption(
                id = "quick_1080",
                label = "1080P",
                subtitle = "MP4",
                formatSelector = "bv*[height<=1080][ext=mp4]+ba[ext=m4a]/bv*[height<=1080]+ba/b[height<=1080]/b/best",
                isAudioOnly = false,
                estimatedBytes = null
            )
            "720" -> QualityOption(
                id = "quick_720",
                label = "720P",
                subtitle = "MP4",
                formatSelector = "bv*[height<=720][ext=mp4]+ba[ext=m4a]/bv*[height<=720]+ba/b[height<=720]/b/best",
                isAudioOnly = false,
                estimatedBytes = null
            )
            "480" -> QualityOption(
                id = "quick_480",
                label = "480P",
                subtitle = "MP4",
                formatSelector = "bv*[height<=480][ext=mp4]+ba[ext=m4a]/bv*[height<=480]+ba/b[height<=480]/b/best",
                isAudioOnly = false,
                estimatedBytes = null
            )
            "mp3" -> QualityOption(
                id = "quick_audio",
                label = AppStrings.tr("Audio Only $audioFmt", "仅音频 $audioFmt"),
                subtitle = AppStrings.tr("Extract best audio track", "提取最佳音轨"),
                formatSelector = "ba/b/best",
                isAudioOnly = true,
                estimatedBytes = null
            )
            else -> QualityOption(
                id = "quick_best",
                label = AppStrings.tr("Best Quality", "最佳画质"),
                subtitle = AppStrings.tr("Auto highest resolution", "自动最高清"),
                formatSelector = "bv*+ba/b/best",
                isAudioOnly = false,
                estimatedBytes = null
            )
        }
    }
}
