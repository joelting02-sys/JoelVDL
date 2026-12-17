package com.joel.videodl

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class AssetKind(val id: String, val label: String) {
    VIDEO("video", "视频"),
    AUDIO("audio", "音频"),
    IMAGE("image", "图片"),
    DOC("doc", "文档")
}

data class MediaAsset(
    val id: String,
    val title: String,
    val platform: String,
    val kind: AssetKind,
    val uriString: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sourceUrl: String,
    val createdAtMs: Long,
    val thumbnailUrl: String = ""
) {
    val uri: Uri? get() = uriString.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
}

object MediaLibraryRepository {
    private const val PREFS_NAME = "joel_video_dl_library"
    private const val KEY_ASSETS = "assets_json"
    private const val MAX_ASSETS = 400

    private lateinit var prefs: SharedPreferences
    private val _assets = MutableStateFlow<List<MediaAsset>>(emptyList())
    val assets: StateFlow<List<MediaAsset>> = _assets.asStateFlow()

    fun init(context: Context, existingTasks: List<DownloadTask> = emptyList()) {
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_ASSETS, null)
        val loaded = mutableListOf<MediaAsset>()
        if (!raw.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val kind = runCatching {
                        AssetKind.valueOf(o.optString("kind", AssetKind.VIDEO.name))
                    }.getOrDefault(AssetKind.VIDEO)
                    loaded += MediaAsset(
                        id = o.optString("id", UUID.randomUUID().toString().take(10)),
                        title = o.optString("title", "媒体文件"),
                        platform = o.optString("platform", "通用"),
                        kind = kind,
                        uriString = o.optString("uriString", ""),
                        displayName = o.optString("displayName", ""),
                        mimeType = o.optString("mimeType", "video/mp4"),
                        sizeBytes = o.optLong("sizeBytes", 0L),
                        sourceUrl = o.optString("sourceUrl", ""),
                        createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis()),
                        thumbnailUrl = o.optString("thumbnailUrl", "")
                    )
                }
            }
        }
        if (loaded.isEmpty() && existingTasks.isNotEmpty()) {
            for (t in existingTasks) {
                if (t.status == TaskStatus.COMPLETED && t.outputUri != null) {
                    val kind = inferKind(t.mimeType)
                    loaded += MediaAsset(
                        id = t.id,
                        title = t.title,
                        platform = t.platformLabel.ifBlank { PlatformDetector.detect(t.url).label },
                        kind = kind,
                        uriString = t.outputUri.toString(),
                        displayName = t.outputName ?: t.title,
                        mimeType = t.mimeType,
                        sizeBytes = t.sizeBytes,
                        sourceUrl = t.url,
                        createdAtMs = t.createdAtMs,
                        thumbnailUrl = t.thumbnailUrl
                    )
                }
            }
        }
        _assets.value = loaded.sortedByDescending { it.createdAtMs }
        persist()
    }

    fun addAsset(
        title: String,
        platform: String,
        mimeType: String,
        uri: Uri,
        displayName: String,
        sizeBytes: Long,
        sourceUrl: String,
        thumbnailUrl: String = ""
    ) {
        val asset = MediaAsset(
            id = UUID.randomUUID().toString().replace("-", "").take(10),
            title = title.ifBlank { displayName },
            platform = platform,
            kind = inferKind(mimeType),
            uriString = uri.toString(),
            displayName = displayName,
            mimeType = mimeType,
            sizeBytes = sizeBytes,
            sourceUrl = sourceUrl,
            createdAtMs = System.currentTimeMillis(),
            thumbnailUrl = thumbnailUrl
        )
        _assets.update { list ->
            val filtered = list.filterNot { it.uriString == asset.uriString && asset.uriString.isNotBlank() }
            listOf(asset) + filtered
        }
        persist()
    }

    fun removeAsset(context: Context, asset: MediaAsset, deleteFile: Boolean) {
        if (deleteFile) {
            asset.uri?.let { u ->
                runCatching { context.contentResolver.delete(u, null, null) }
            }
        }
        _assets.update { list -> list.filterNot { it.id == asset.id } }
        persist()
    }

    fun buildSendToJoelNoteIntent(asset: MediaAsset): Intent? {
        val uri = asset.uri
        return if (uri != null && (asset.kind == AssetKind.AUDIO || asset.kind == AssetKind.VIDEO)) {
            Intent(Intent.ACTION_SEND).apply {
                setPackage("com.joel.note")
                type = asset.mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else if (asset.sourceUrl.isNotBlank()) {
            Intent(Intent.ACTION_SEND).apply {
                setPackage("com.joel.note")
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, asset.sourceUrl)
            }
        } else null
    }

    fun inferKind(mimeType: String): AssetKind {
        val m = mimeType.lowercase()
        return when {
            m.startsWith("audio/") -> AssetKind.AUDIO
            m.startsWith("image/") -> AssetKind.IMAGE
            m.startsWith("video/") -> AssetKind.VIDEO
            else -> AssetKind.DOC
        }
    }

    private fun persist() {
        if (!::prefs.isInitialized) return
        val arr = JSONArray()
        for (a in _assets.value.take(MAX_ASSETS)) {
            arr.put(
                JSONObject().apply {
                    put("id", a.id)
                    put("title", a.title)
                    put("platform", a.platform)
                    put("kind", a.kind.name)
                    put("uriString", a.uriString)
                    put("displayName", a.displayName)
                    put("mimeType", a.mimeType)
                    put("sizeBytes", a.sizeBytes)
                    put("sourceUrl", a.sourceUrl)
                    put("createdAtMs", a.createdAtMs)
                    put("thumbnailUrl", a.thumbnailUrl)
                }
            )
        }
        prefs.edit().putString(KEY_ASSETS, arr.toString()).apply()
    }
}
