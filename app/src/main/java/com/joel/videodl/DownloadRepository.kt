package com.joel.videodl

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

enum class TaskStatus {
    QUEUED,
    DOWNLOADING,
    COMPLETED,
    FAILED,
    CANCELED
}

data class DownloadTask(
    val id: String,
    val url: String,
    val title: String,
    val qualityLabel: String,
    val formatSelector: String = "bv*+ba/b",
    val isAudioOnly: Boolean = false,
    val isImageDownload: Boolean = false,
    val directUrls: List<String> = emptyList(),
    val referer: String? = null,
    val userAgent: String? = null,
    val platformLabel: String = "",
    val customExtraArgs: String = "",
    val executedCommand: String = "",
    val logTail: String = "",
    val status: TaskStatus = TaskStatus.QUEUED,
    val progress: Float = 0f,
    val etaSeconds: Long = -1L,
    val statusDetail: String = "排队中...",
    val outputUri: Uri? = null,
    val outputName: String? = null,
    val mimeType: String = "video/mp4",
    val sizeBytes: Long = 0L,
    val errorMessage: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val thumbnailUrl: String = ""
)

object DownloadRepository {
    private const val PREFS_NAME = "joel_video_dl_tasks"
    private const val KEY_TASKS_JSON = "tasks_json"
    private const val MAX_PERSISTED = 200

    private lateinit var prefs: SharedPreferences
    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_TASKS_JSON, null) ?: return
        try {
            val arr = JSONArray(raw)
            val loaded = mutableListOf<DownloadTask>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val rawStatus = runCatching {
                    TaskStatus.valueOf(obj.optString("status", TaskStatus.FAILED.name))
                }.getOrDefault(TaskStatus.FAILED)

                val interrupted = rawStatus == TaskStatus.QUEUED || rawStatus == TaskStatus.DOWNLOADING
                val status = if (interrupted) TaskStatus.FAILED else rawStatus
                val detail = if (interrupted) "应用被关闭，下载中断" else obj.optString("statusDetail", "")

                val uriStr = obj.optString("outputUri", "").takeIf { it.isNotBlank() }
                val directArr = obj.optJSONArray("directUrls")
                val directList = buildList {
                    if (directArr != null) {
                        for (j in 0 until directArr.length()) {
                            val u = directArr.optString(j, "")
                            if (u.isNotBlank()) add(u)
                        }
                    }
                }
                loaded += DownloadTask(
                    id = obj.getString("id"),
                    url = obj.getString("url"),
                    title = obj.optString("title", "视频"),
                    qualityLabel = obj.optString("qualityLabel", "最佳画质"),
                    formatSelector = obj.optString("formatSelector", "bv*+ba/b"),
                    isAudioOnly = obj.optBoolean("isAudioOnly", false),
                    isImageDownload = obj.optBoolean("isImageDownload", false),
                    directUrls = directList,
                    referer = obj.optString("referer", "").takeIf { it.isNotBlank() },
                    userAgent = obj.optString("userAgent", "").takeIf { it.isNotBlank() },
                    platformLabel = obj.optString("platformLabel", ""),
                    customExtraArgs = obj.optString("customExtraArgs", ""),
                    executedCommand = obj.optString("executedCommand", ""),
                    logTail = obj.optString("logTail", ""),
                    status = status,
                    progress = obj.optDouble("progress", 0.0).toFloat(),
                    etaSeconds = obj.optLong("etaSeconds", -1L),
                    statusDetail = detail,
                    outputUri = uriStr?.let { Uri.parse(it) },
                    outputName = obj.optString("outputName", "").takeIf { it.isNotBlank() },
                    mimeType = obj.optString("mimeType", "video/mp4"),
                    sizeBytes = obj.optLong("sizeBytes", 0L),
                    errorMessage = obj.optString("errorMessage", "").takeIf { it.isNotBlank() },
                    createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis()),
                    thumbnailUrl = obj.optString("thumbnailUrl", "")
                )
            }
            _tasks.value = loaded
        } catch (_: Exception) {
            // Ignore malformed persisted data
        }
    }

    fun addOrUpdate(task: DownloadTask) {
        _tasks.update { list ->
            val idx = list.indexOfFirst { it.id == task.id }
            if (idx >= 0) {
                list.toMutableList().apply { set(idx, task) }
            } else {
                listOf(task) + list
            }
        }
        persist()
    }

    fun updateTask(id: String, transform: (DownloadTask) -> DownloadTask) {
        var statusChanged = false
        _tasks.update { list ->
            list.map { old ->
                if (old.id == id) {
                    val updated = transform(old)
                    if (updated.status != old.status || updated.executedCommand != old.executedCommand) {
                        statusChanged = true
                    }
                    updated
                } else {
                    old
                }
            }
        }
        if (statusChanged) {
            persist()
        }
    }

    fun remove(id: String) {
        _tasks.update { list -> list.filterNot { it.id == id } }
        persist()
    }

    fun clearFinished() {
        _tasks.update { list ->
            list.filter {
                it.status == TaskStatus.QUEUED || it.status == TaskStatus.DOWNLOADING
            }
        }
        persist()
    }

    fun getTask(id: String): DownloadTask? = _tasks.value.firstOrNull { it.id == id }

    private fun persist() {
        if (!::prefs.isInitialized) return
        val snapshot = _tasks.value.take(MAX_PERSISTED)
        val arr = JSONArray()
        for (t in snapshot) {
            val dArr = JSONArray().apply { t.directUrls.forEach { put(it) } }
            val obj = JSONObject().apply {
                put("id", t.id)
                put("url", t.url)
                put("title", t.title)
                put("qualityLabel", t.qualityLabel)
                put("formatSelector", t.formatSelector)
                put("isAudioOnly", t.isAudioOnly)
                put("isImageDownload", t.isImageDownload)
                put("directUrls", dArr)
                put("referer", t.referer ?: "")
                put("userAgent", t.userAgent ?: "")
                put("platformLabel", t.platformLabel)
                put("customExtraArgs", t.customExtraArgs)
                put("executedCommand", t.executedCommand)
                put("logTail", t.logTail.takeLast(2000))
                put("status", t.status.name)
                put("progress", t.progress.toDouble())
                put("etaSeconds", t.etaSeconds)
                put("statusDetail", t.statusDetail)
                put("outputUri", t.outputUri?.toString() ?: "")
                put("outputName", t.outputName ?: "")
                put("mimeType", t.mimeType)
                put("sizeBytes", t.sizeBytes)
                put("errorMessage", t.errorMessage ?: "")
                put("createdAtMs", t.createdAtMs)
                put("thumbnailUrl", t.thumbnailUrl)
            }
            arr.put(obj)
        }
        prefs.edit().putString(KEY_TASKS_JSON, arr.toString()).apply()
    }
}
