package com.joel.videodl

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class ReleaseUpdateInfo(
    val tagName: String,
    val version: String,
    val title: String,
    val notes: String,
    val apkName: String,
    val apkUrl: String,
    val apkSizeBytes: Long,
    val expectedSha256: String?,
    val sha256AssetUrl: String?,
    val htmlUrl: String
)

sealed class AppUpdateState {
    data object Idle : AppUpdateState()
    data object Checking : AppUpdateState()
    data class UpToDate(val currentVersion: String) : AppUpdateState()
    data class Available(val info: ReleaseUpdateInfo) : AppUpdateState()
    data class Downloading(
        val info: ReleaseUpdateInfo,
        val percent: Int,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : AppUpdateState()
    data class ReadyToInstall(val info: ReleaseUpdateInfo, val apkFile: File) : AppUpdateState()
    data class Error(val message: String) : AppUpdateState()
}

object AppUpdater {
    private val _state = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    private val sha256Regex = Regex("""\b([0-9a-fA-F]{64})\b""")

    fun compareSemver(a: String, b: String): Int {
        fun parseParts(v: String): List<Int> {
            val cleaned = v.trim().removePrefix("v").removePrefix("V").substringBefore("-").substringBefore("+")
            return cleaned.split(".").map { it.toIntOrNull() ?: 0 }
        }
        val pa = parseParts(a)
        val pb = parseParts(b)
        val n = maxOf(pa.size, pb.size)
        for (i in 0 until n) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    fun parseLatestReleaseJson(jsonText: String): ReleaseUpdateInfo? {
        val obj = runCatching { JSONObject(jsonText) }.getOrNull() ?: return null
        val tagName = obj.optString("tag_name", "").trim()
        if (tagName.isBlank()) return null
        val version = tagName.removePrefix("v").removePrefix("V")
        val title = obj.optString("name", "").trim().ifBlank { "JoelVDL $tagName" }
        val notes = obj.optString("body", "").trim()
        val htmlUrl = obj.optString("html_url", "").trim()
        val assets = obj.optJSONArray("assets") ?: return null

        var apkName = ""
        var apkUrl = ""
        var apkSize = 0L
        var digestSha: String? = null
        var shaAssetUrl: String? = null

        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val name = a.optString("name", "")
            val url = a.optString("browser_download_url", "")
            if (url.isBlank()) continue
            if (name.endsWith(".apk", ignoreCase = true) && apkUrl.isBlank()) {
                apkName = name
                apkUrl = url
                apkSize = a.optLong("size", 0L)
                val digest = a.optString("digest", "").trim()
                if (digest.startsWith("sha256:", ignoreCase = true)) {
                    val hex = digest.substringAfter(":").trim().lowercase()
                    if (hex.length == 64) digestSha = hex
                }
            } else if (name.endsWith(".sha256", ignoreCase = true) || name.contains("sha256", ignoreCase = true)) {
                if (shaAssetUrl == null) shaAssetUrl = url
            }
        }
        if (apkUrl.isBlank()) return null

        return ReleaseUpdateInfo(
            tagName = tagName,
            version = version,
            title = title,
            notes = notes,
            apkName = apkName,
            apkUrl = apkUrl,
            apkSizeBytes = apkSize,
            expectedSha256 = digestSha,
            sha256AssetUrl = shaAssetUrl,
            htmlUrl = htmlUrl
        )
    }

    suspend fun checkForUpdate(
        currentVersion: String = BuildConfig.VERSION_NAME,
        repo: String = AppSettings.DEFAULT_GITHUB_REPO,
        manual: Boolean = true
    ) {
        val current = _state.value
        if (current is AppUpdateState.Checking || current is AppUpdateState.Downloading) return
        if (manual) {
            _state.value = AppUpdateState.Checking
        }
        try {
            val info = withContext(Dispatchers.IO) {
                val url = "https://api.github.com/repos/$repo/releases/latest"
                val body = httpGetText(url, currentVersion)
                val parsed = parseLatestReleaseJson(body) ?: return@withContext null
                if (parsed.expectedSha256 == null && !parsed.sha256AssetUrl.isNullOrBlank()) {
                    val shaText = runCatching { httpGetText(parsed.sha256AssetUrl, currentVersion) }.getOrNull().orEmpty()
                    val matched = sha256Regex.find(shaText)?.groupValues?.getOrNull(1)?.lowercase()
                    if (!matched.isNullOrBlank()) parsed.copy(expectedSha256 = matched) else parsed
                } else {
                    parsed
                }
            }
            if (info == null) {
                _state.value = if (manual) {
                    AppUpdateState.Error(AppStrings.tr("No APK release found on GitHub yet", "GitHub 仓库暂未发布 APK 版本"))
                } else {
                    AppUpdateState.Idle
                }
                return
            }
            if (compareSemver(info.version, currentVersion) > 0) {
                _state.value = AppUpdateState.Available(info)
            } else {
                _state.value = if (manual) AppUpdateState.UpToDate(currentVersion) else AppUpdateState.Idle
            }
        } catch (e: Exception) {
            _state.value = if (manual) {
                AppUpdateState.Error(
                    e.message?.take(140) ?: AppStrings.tr("Failed to check GitHub updates", "检查 GitHub 更新失败")
                )
            } else {
                AppUpdateState.Idle
            }
        }
    }

    suspend fun downloadAndInstall(context: Context, info: ReleaseUpdateInfo) {
        if (_state.value is AppUpdateState.Downloading) return
        _state.value = AppUpdateState.Downloading(info, 0, 0L, info.apkSizeBytes)
        try {
            val outFile = withContext(Dispatchers.IO) {
                val dir = File(context.cacheDir, "updates").apply { mkdirs() }
                dir.listFiles()?.forEach { old -> if (old.isFile) runCatching { old.delete() } }
                val safeName = info.apkName.replace(Regex("""[^A-Za-z0-9._-]"""), "_").ifBlank { "JoelVDL-update.apk" }
                val dest = File(dir, safeName)

                val conn = openFollowRedirects(info.apkUrl, BuildConfig.VERSION_NAME)
                try {
                    val code = conn.responseCode
                    if (code !in 200..299) throw IllegalStateException("HTTP $code")
                    val total = conn.contentLengthLong.takeIf { it > 0 } ?: info.apkSizeBytes
                    val md = MessageDigest.getInstance("SHA-256")
                    var downloaded = 0L
                    var lastEmitMs = 0L

                    conn.inputStream.use { input ->
                        dest.outputStream().use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                output.write(buf, 0, read)
                                md.update(buf, 0, read)
                                downloaded += read
                                val now = System.currentTimeMillis()
                                if (now - lastEmitMs >= 160L || (total > 0 && downloaded >= total)) {
                                    lastEmitMs = now
                                    val pct = if (total > 0) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0
                                    _state.value = AppUpdateState.Downloading(info, pct, downloaded, total)
                                }
                            }
                        }
                    }

                    val actualSha = md.digest().joinToString("") { "%02x".format(it) }
                    if (!info.expectedSha256.isNullOrBlank() && !actualSha.equals(info.expectedSha256, ignoreCase = true)) {
                        dest.delete()
                        throw IllegalStateException(
                            AppStrings.tr("APK SHA-256 checksum mismatch", "APK SHA-256 校验失败，已终止安装")
                        )
                    }
                    dest
                } finally {
                    conn.disconnect()
                }
            }
            _state.value = AppUpdateState.ReadyToInstall(info, outFile)
            withContext(Dispatchers.Main) {
                installApk(context, outFile)
            }
        } catch (e: Exception) {
            _state.value = AppUpdateState.Error(
                e.message?.take(140) ?: AppStrings.tr("Update download failed", "安装包下载失败")
            )
        }
    }

    fun installApk(context: Context, apkFile: File) {
        if (!apkFile.exists()) {
            _state.value = AppUpdateState.Error(AppStrings.tr("Downloaded APK missing, please retry", "已下载的安装包不存在，请重新下载"))
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(
                context,
                AppStrings.tr(
                    "Allow 'Install unknown apps' for JoelVDL, then tap Install",
                    "请先开启 JoelVDL 的「安装未知应用」权限，返回后再点立即安装"
                ),
                Toast.LENGTH_LONG
            ).show()
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(settingsIntent) }
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(
                context,
                AppStrings.tr("Unable to open installer: ${e.message}", "无法拉起系统安装器：${e.message}"),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun httpGetText(urlStr: String, version: String): String {
        val conn = openFollowRedirects(urlStr, version, accept = "application/vnd.github+json")
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("GitHub HTTP $code")
            return body
        } finally {
            conn.disconnect()
        }
    }

    private fun openFollowRedirects(
        urlStr: String,
        version: String,
        accept: String = "*/*"
    ): HttpURLConnection {
        var current = urlStr
        repeat(6) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                requestMethod = "GET"
                setRequestProperty("User-Agent", "JoelVDL/$version")
                setRequestProperty("Accept", accept)
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw IllegalStateException("HTTP $code without Location")
                current = URL(URL(current), loc).toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException("Too many redirects")
    }
}
