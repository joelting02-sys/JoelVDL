package com.joel.videodl

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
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
    val thumbnailUrl: String = "",
    val extraUris: List<String> = emptyList()
) {
    val uri: Uri? get() = uriString.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }

    val allUris: List<Uri>
        get() = buildList {
            uri?.let { add(it) }
            extraUris.forEach { s ->
                if (s.isNotBlank()) runCatching { Uri.parse(s) }.getOrNull()?.let { add(it) }
            }
        }

    val itemCount: Int get() = maxOf(1, (if (uriString.isNotBlank()) 1 else 0) + extraUris.count { it.isNotBlank() })
}

object MediaLibraryRepository {
    private const val PREFS_NAME = "joel_video_dl_library"
    private const val KEY_ASSETS = "assets_json"
    private const val MAX_ASSETS = 400
    private val indexedTitleSuffixRegex = Regex("""\s*\(\d+/\d+\)$""")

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
                    val extraArr = o.optJSONArray("extraUris")
                    val extras = buildList {
                        if (extraArr != null) {
                            for (j in 0 until extraArr.length()) {
                                val u = extraArr.optString(j, "")
                                if (u.isNotBlank()) add(u)
                            }
                        }
                    }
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
                        thumbnailUrl = o.optString("thumbnailUrl", ""),
                        extraUris = extras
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
        _assets.value = coalesceCarouselAssets(loaded.sortedByDescending { it.createdAtMs })
        persist()
    }

    /**
     * Merges legacy split multi-image entries from the same post URL downloaded within a short window
     * into a single gallery MediaAsset card (e.g., 9 Xiaohongshu photos -> 1 card with itemCount=9).
     */
    fun coalesceCarouselAssets(items: List<MediaAsset>): List<MediaAsset> {
        if (items.size <= 1) return items
        val result = mutableListOf<MediaAsset>()
        val consumed = BooleanArray(items.size)

        for (i in items.indices) {
            if (consumed[i]) continue
            val anchor = items[i]
            if (anchor.kind != AssetKind.IMAGE || anchor.sourceUrl.isBlank()) {
                result += anchor
                continue
            }
            val group = mutableListOf(anchor)
            consumed[i] = true
            for (j in (i + 1) until items.size) {
                if (consumed[j]) continue
                val other = items[j]
                if (other.kind == AssetKind.IMAGE &&
                    other.sourceUrl == anchor.sourceUrl &&
                    kotlin.math.abs(other.createdAtMs - anchor.createdAtMs) <= 180_000L
                ) {
                    group += other
                    consumed[j] = true
                }
            }
            if (group.size == 1) {
                result += anchor
            } else {
                // Keep chronological upload/page order (oldest index 1 first)
                val ordered = group.sortedBy { it.createdAtMs }
                val uniqueUris = LinkedHashSet<String>()
                ordered.forEach { a ->
                    if (a.uriString.isNotBlank()) uniqueUris.add(a.uriString)
                    a.extraUris.forEach { if (it.isNotBlank()) uniqueUris.add(it) }
                }
                val uriList = uniqueUris.toList()
                val primary = ordered.first()
                val cleanTitle = primary.title.replace(indexedTitleSuffixRegex, "").trim().ifBlank { primary.title }
                val newestTs = group.maxOf { it.createdAtMs }
                result += primary.copy(
                    title = cleanTitle,
                    uriString = uriList.firstOrNull().orEmpty(),
                    extraUris = uriList.drop(1),
                    sizeBytes = group.sumOf { it.sizeBytes },
                    createdAtMs = newestTs,
                    thumbnailUrl = group.firstOrNull { it.thumbnailUrl.isNotBlank() }?.thumbnailUrl.orEmpty()
                )
            }
        }
        return result.sortedByDescending { it.createdAtMs }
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

    fun addGalleryAsset(
        title: String,
        platform: String,
        mimeType: String,
        uris: List<Uri>,
        displayName: String,
        totalBytes: Long,
        sourceUrl: String,
        thumbnailUrl: String = ""
    ) {
        if (uris.isEmpty()) return
        if (uris.size == 1) {
            addAsset(title, platform, mimeType, uris.first(), displayName, totalBytes, sourceUrl, thumbnailUrl)
            return
        }
        val firstUri = uris.first().toString()
        val extra = uris.drop(1).map { it.toString() }
        val asset = MediaAsset(
            id = UUID.randomUUID().toString().replace("-", "").take(10),
            title = title.ifBlank { displayName },
            platform = platform,
            kind = AssetKind.IMAGE,
            uriString = firstUri,
            displayName = displayName,
            mimeType = mimeType,
            sizeBytes = totalBytes,
            sourceUrl = sourceUrl,
            createdAtMs = System.currentTimeMillis(),
            thumbnailUrl = thumbnailUrl,
            extraUris = extra
        )
        _assets.update { list ->
            val allStrings = (listOf(firstUri) + extra).toSet()
            val filtered = list.filterNot { it.uriString in allStrings }
            listOf(asset) + filtered
        }
        persist()
    }

    fun removeAsset(context: Context, asset: MediaAsset, deleteFile: Boolean) {
        removeAssets(context, listOf(asset), deleteFile)
    }

    fun removeAssets(context: Context, targets: List<MediaAsset>, deleteFiles: Boolean) {
        if (targets.isEmpty()) return
        if (deleteFiles) {
            targets.forEach { asset ->
                asset.allUris.forEach { u ->
                    runCatching { context.contentResolver.delete(u, null, null) }
                }
            }
        }
        val removeIds = targets.map { it.id }.toSet()
        _assets.update { list -> list.filterNot { it.id in removeIds } }
        persist()
    }

    fun isUriAlive(context: Context, uri: Uri?): Boolean {
        if (uri == null) return false
        return try {
            when (uri.scheme?.lowercase()) {
                "file" -> uri.path?.let { File(it).exists() } == true
                "content" -> {
                    context.contentResolver.query(
                        uri,
                        arrayOf(OpenableColumns.DISPLAY_NAME),
                        null,
                        null,
                        null
                    )?.use { it.moveToFirst() } == true
                }
                else -> false
            }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun pruneMissingAssets(context: Context): Int = withContext(Dispatchers.IO) {
        val current = _assets.value
        if (current.isEmpty()) return@withContext 0
        val deadIds = current.filter { !isUriAlive(context, it.uri) }.map { it.id }.toSet()
        if (deadIds.isEmpty()) return@withContext 0
        _assets.update { list -> list.filterNot { it.id in deadIds } }
        persist()
        deadIds.size
    }

    suspend fun findLiveAssetByUrl(context: Context, rawUrl: String): MediaAsset? = withContext(Dispatchers.IO) {
        val norm = normalizeSourceUrl(rawUrl)
        if (norm.isBlank()) return@withContext null
        _assets.value.firstOrNull { asset ->
            normalizeSourceUrl(asset.sourceUrl) == norm && isUriAlive(context, asset.uri)
        }
    }

    private fun normalizeSourceUrl(url: String): String {
        return url.trim().trimEnd('/').lowercase()
    }

    fun buildSendToJoelNoteIntent(asset: MediaAsset): Intent? {
        val uri = asset.uri
        return if (uri != null && (asset.kind == AssetKind.AUDIO || asset.kind == AssetKind.VIDEO)) {
            Intent(Intent.ACTION_SEND).apply {
                setPackage("com.joel.note")
                type = asset.mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = android.content.ClipData.newRawUri("media", uri)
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
            val extraArr = JSONArray().apply { a.extraUris.forEach { put(it) } }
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
                    if (extraArr.length() > 0) put("extraUris", extraArr)
                }
            )
        }
        prefs.edit().putString(KEY_ASSETS, arr.toString()).apply()
    }
}
