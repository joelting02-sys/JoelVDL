package com.joel.videodl

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class NamiCreator(
    val id: String,
    val platform: String,
    val handleOrUrl: String,
    val displayName: String,
    val lastPulledMs: Long? = null,
    val seenIds: Set<String> = emptySet()
)

object NamiCreatorStore {
    private const val PREFS_NAME = "joel_video_dl_nami"
    private const val KEY_CREATORS = "creators_json"

    private lateinit var prefs: SharedPreferences
    private val _creators = MutableStateFlow<List<NamiCreator>>(emptyList())
    val creators: StateFlow<List<NamiCreator>> = _creators.asStateFlow()

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_CREATORS, null) ?: return
        runCatching {
            val arr = JSONArray(raw)
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val seenArr = o.optJSONArray("seenIds")
                    val seen = buildSet {
                        if (seenArr != null) {
                            for (j in 0 until seenArr.length()) {
                                val v = seenArr.optString(j, "")
                                if (v.isNotBlank()) add(v)
                            }
                        }
                    }
                    add(
                        NamiCreator(
                            id = o.optString("id", UUID.randomUUID().toString().take(8)),
                            platform = o.optString("platform", "x"),
                            handleOrUrl = o.optString("handleOrUrl", ""),
                            displayName = o.optString("displayName", ""),
                            lastPulledMs = o.optLong("lastPulledMs", 0L).takeIf { it > 0L },
                            seenIds = seen
                        )
                    )
                }
            }
            _creators.value = list
        }
    }

    fun addCreator(rawInput: String, platformHint: String? = null): NamiCreator {
        val trimmed = rawInput.trim()
        require(trimmed.isNotEmpty()) { "请输入创作者主页链接或 @用户名" }
        val plat = platformHint ?: when (PlatformDetector.detect(trimmed)) {
            PlatformKind.YOUTUBE -> "youtube"
            PlatformKind.BILIBILI -> "bilibili"
            PlatformKind.TIKTOK -> "tiktok"
            PlatformKind.INSTAGRAM -> "instagram"
            else -> "x"
        }
        val creator = NamiCreator(
            id = UUID.randomUUID().toString().take(8),
            platform = plat,
            handleOrUrl = trimmed,
            displayName = XExtractor.extractHandle(trimmed)?.let { "@$it" } ?: trimmed.take(40)
        )
        _creators.update { list -> listOf(creator) + list }
        persist()
        return creator
    }

    fun markPulled(id: String, newlySeenIds: Collection<String>) {
        _creators.update { list ->
            list.map { c ->
                if (c.id == id) {
                    c.copy(
                        lastPulledMs = System.currentTimeMillis(),
                        seenIds = (c.seenIds + newlySeenIds).takeLastCompat(500)
                    )
                } else c
            }
        }
        persist()
    }

    private fun Set<String>.takeLastCompat(n: Int): Set<String> {
        val l = toList()
        return if (l.size <= n) this else l.takeLast(n).toSet()
    }

    fun removeCreator(id: String) {
        _creators.update { list -> list.filterNot { it.id == id } }
        persist()
    }

    private fun persist() {
        if (!::prefs.isInitialized) return
        val arr = JSONArray()
        for (c in _creators.value) {
            val sArr = JSONArray().apply { c.seenIds.forEach { put(it) } }
            arr.put(
                JSONObject().apply {
                    put("id", c.id)
                    put("platform", c.platform)
                    put("handleOrUrl", c.handleOrUrl)
                    put("displayName", c.displayName)
                    put("lastPulledMs", c.lastPulledMs ?: 0L)
                    put("seenIds", sArr)
                }
            )
        }
        prefs.edit().putString(KEY_CREATORS, arr.toString()).apply()
    }
}

data class VideoSearchHit(
    val title: String,
    val uploader: String,
    val durationSec: Int,
    val url: String,
    val thumbnailUrl: String?
)

data class SubtitleTrackInfo(
    val lang: String,
    val isAuto: Boolean,
    val url: String?,
    val ext: String
)

data class DuplicateGroup(
    val sha256: String,
    val sizeBytes: Long,
    val files: List<Pair<String, Uri>>
)

object LocalToolsEngine {

    data class SavedOutput(
        val uri: Uri,
        val displayName: String,
        val mimeType: String,
        val locationLabel: String,
        val sizeBytes: Long
    )

    fun findFfmpegBinary(context: Context): Pair<File, String>? {
        val roots = listOfNotNull(
            File(context.noBackupFilesDir, "youtubedl-android"),
            File(context.filesDir, "youtubedl-android"),
            context.noBackupFilesDir,
            context.filesDir
        )
        var ffmpegExe: File? = null
        val libDirs = LinkedHashSet<String>()
        libDirs.add(context.applicationInfo.nativeLibraryDir)

        for (root in roots) {
            if (!root.exists()) continue
            val direct = File(root, "packages/ffmpeg/usr/bin/ffmpeg")
            if (direct.isFile) {
                ffmpegExe = direct
                libDirs.add(File(root, "packages/ffmpeg/usr/lib").absolutePath)
                libDirs.add(File(root, "packages/python/usr/lib").absolutePath)
                break
            }
            val found = root.walkTopDown().maxDepth(6).firstOrNull {
                it.isFile && (it.name == "ffmpeg" || it.name == "libffmpeg.so")
            }
            if (found != null) {
                ffmpegExe = found
                found.parentFile?.parentFile?.let { usrDir ->
                    val lib = File(usrDir, "lib")
                    if (lib.isDirectory) libDirs.add(lib.absolutePath)
                }
                break
            }
        }
        if (ffmpegExe == null) {
            val nativeSo = File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so")
            if (nativeSo.isFile) ffmpegExe = nativeSo
        }
        val exe = ffmpegExe ?: return null
        if (!exe.canExecute()) runCatching { exe.setExecutable(true) }
        return exe to libDirs.joinToString(":")
    }

    fun runFfmpegCommand(context: Context, args: List<String>): Pair<Boolean, String> {
        val (exe, ldPath) = findFfmpegBinary(context)
            ?: return false to "内置 FFmpeg 尚未初始化完成，请稍后重试"
        val cmd = listOf(exe.absolutePath, "-y") + args
        val pb = ProcessBuilder(cmd).redirectErrorStream(true)
        val env = pb.environment()
        val prevLd = env["LD_LIBRARY_PATH"].orEmpty()
        env["LD_LIBRARY_PATH"] = if (prevLd.isBlank()) ldPath else "$ldPath:$prevLd"
        return try {
            val proc = pb.start()
            val out = proc.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val code = proc.waitFor()
            if (code == 0) true to out else false to out.lines().takeLast(6).joinToString("\n")
        } catch (e: Exception) {
            false to (e.message ?: "FFmpeg 执行异常")
        }
    }

    fun convertAudioSync(context: Context, inputFile: File, outputFile: File, format: String): Boolean {
        val codecArgs = when (format.lowercase()) {
            "mp3" -> listOf("-vn", "-c:a", "libmp3lame", "-q:a", "2")
            "m4a" -> listOf("-vn", "-c:a", "aac", "-b:a", "192k")
            "opus" -> listOf("-vn", "-c:a", "libopus", "-b:a", "128k")
            "flac" -> listOf("-vn", "-c:a", "flac")
            "wav" -> listOf("-vn", "-c:a", "pcm_s16le")
            else -> listOf("-vn", "-c:a", "libmp3lame", "-q:a", "2")
        }
        val (ok, _) = runFfmpegCommand(
            context,
            listOf("-i", inputFile.absolutePath) + codecArgs + listOf(outputFile.absolutePath)
        )
        return ok && outputFile.exists() && outputFile.length() > 0L
    }

    fun clipMediaUri(
        context: Context,
        inputUri: Uri,
        startTime: String,
        endTime: String,
        reencode: Boolean
    ): SavedOutput {
        val name = queryDisplayName(context, inputUri)
        val ext = name.substringAfterLast('.', "mp4").lowercase().ifBlank { "mp4" }
        val base = name.substringBeforeLast('.').take(50).ifBlank { "clip" }
        val tmpDir = File(context.cacheDir, "tool_work").apply { mkdirs() }
        val inFile = File(tmpDir, "in_${System.currentTimeMillis()}.$ext")
        val outFile = File(tmpDir, "${sanitizeFileName(base)}_clip_${System.currentTimeMillis() % 10000}.$ext")
        try {
            copyUriToFile(context, inputUri, inFile)
            val args = mutableListOf("-ss", startTime.trim(), "-to", endTime.trim(), "-i", inFile.absolutePath)
            if (reencode) {
                args.addAll(listOf("-c:v", "libx264", "-preset", "veryfast", "-crf", "23", "-c:a", "aac"))
            } else {
                args.addAll(listOf("-c", "copy", "-avoid_negative_ts", "make_zero"))
            }
            args.add(outFile.absolutePath)
            val (ok, log) = runFfmpegCommand(context, args)
            if (!ok || !outFile.exists() || outFile.length() == 0L) {
                throw IllegalStateException("剪切失败：$log")
            }
            val mime = guessMime(ext)
            return saveFileToPublic(context, outFile, outFile.name, mime, usePictures = false)
        } finally {
            inFile.delete()
            outFile.delete()
        }
    }

    fun convertMediaUri(
        context: Context,
        inputUri: Uri,
        targetFormat: String, // mp4 | mkv | mp3 | m4a | opus | flac | wav
        scaleHeight: Int?,    // null | 1080 | 720 | 480
        crf: Int?,            // null | 23 | 28
        muteAudio: Boolean
    ): SavedOutput {
        val name = queryDisplayName(context, inputUri)
        val inExt = name.substringAfterLast('.', "mp4").lowercase().ifBlank { "mp4" }
        val base = name.substringBeforeLast('.').take(50).ifBlank { "converted" }
        val outExt = targetFormat.lowercase()
        val tmpDir = File(context.cacheDir, "tool_work").apply { mkdirs() }
        val inFile = File(tmpDir, "conv_in_${System.currentTimeMillis()}.$inExt")
        val outFile = File(tmpDir, "${sanitizeFileName(base)}_${outExt}_${System.currentTimeMillis() % 10000}.$outExt")
        try {
            copyUriToFile(context, inputUri, inFile)
            val isAudioTarget = outExt in listOf("mp3", "m4a", "opus", "flac", "wav")
            val args = mutableListOf("-i", inFile.absolutePath)
            if (isAudioTarget) {
                when (outExt) {
                    "mp3" -> args.addAll(listOf("-vn", "-c:a", "libmp3lame", "-q:a", "2"))
                    "m4a" -> args.addAll(listOf("-vn", "-c:a", "aac", "-b:a", "192k"))
                    "opus" -> args.addAll(listOf("-vn", "-c:a", "libopus", "-b:a", "128k"))
                    "flac" -> args.addAll(listOf("-vn", "-c:a", "flac"))
                    "wav" -> args.addAll(listOf("-vn", "-c:a", "pcm_s16le"))
                }
            } else {
                if (scaleHeight != null) {
                    args.addAll(listOf("-vf", "scale=-2:$scaleHeight"))
                }
                if (crf != null || scaleHeight != null) {
                    args.addAll(listOf("-c:v", "libx264", "-preset", "veryfast", "-crf", (crf ?: 23).toString()))
                } else {
                    args.addAll(listOf("-c:v", "copy"))
                }
                if (muteAudio) {
                    args.add("-an")
                } else {
                    args.addAll(listOf("-c:a", "aac", "-b:a", "160k"))
                }
            }
            args.add(outFile.absolutePath)
            val (ok, log) = runFfmpegCommand(context, args)
            if (!ok || !outFile.exists() || outFile.length() == 0L) {
                throw IllegalStateException("转换失败：$log")
            }
            return saveFileToPublic(context, outFile, outFile.name, guessMime(outExt), usePictures = false)
        } finally {
            inFile.delete()
            outFile.delete()
        }
    }

    fun searchVideos(platform: String, query: String, limit: Int = 10): List<VideoSearchHit> {
        val prefix = if (platform == "bilibili") "bilisearch$limit:" else "ytsearch$limit:"
        val req = YoutubeDLRequest("$prefix${query.trim()}").apply {
            addOption("--flat-playlist")
            addOption("--dump-single-json")
        }
        val res = YoutubeDL.getInstance().execute(req, null, null)
        val root = JSONObject(res.out)
        val entries = root.optJSONArray("entries") ?: return emptyList()
        return buildList {
            for (i in 0 until entries.length()) {
                val e = entries.optJSONObject(i) ?: continue
                val url = e.optString("webpage_url", "")
                    .ifBlank { e.optString("url", "") }
                    .let { raw ->
                        if (raw.startsWith("http")) raw
                        else if (platform == "youtube" && raw.length == 11) "https://www.youtube.com/watch?v=$raw"
                        else raw
                    }
                if (url.isBlank()) continue
                add(
                    VideoSearchHit(
                        title = e.optString("title", "未命名视频"),
                        uploader = e.optString("uploader", "").ifBlank { e.optString("channel", "") },
                        durationSec = e.optInt("duration", 0),
                        url = url,
                        thumbnailUrl = e.optString("thumbnail", "").takeIf { it.isNotBlank() }
                    )
                )
            }
        }
    }

    fun fetchSubtitleTracks(context: Context, url: String): Pair<String, List<SubtitleTrackInfo>> {
        val req = YoutubeDLRequest(url).apply {
            addOption("--no-playlist")
            addOption("--dump-single-json")
            CookieStore.cookieFileFor(context, url)?.let { addOption("--cookies", it.absolutePath) }
        }
        val res = YoutubeDL.getInstance().execute(req, null, null)
        val root = JSONObject(res.out)
        val title = root.optString("title", "subtitle").take(60)
        val tracks = mutableListOf<SubtitleTrackInfo>()

        fun collectMap(obj: JSONObject?, isAuto: Boolean) {
            if (obj == null) return
            val keys = obj.keys()
            while (keys.hasNext()) {
                val lang = keys.next()
                val arr = obj.optJSONArray(lang) ?: continue
                var pickedUrl: String? = null
                var pickedExt = "srt"
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val ext = item.optString("ext", "")
                    val u = item.optString("url", "")
                    if (u.isNotBlank()) {
                        if (ext == "srt" || ext == "vtt") {
                            pickedUrl = u
                            pickedExt = ext
                            if (ext == "srt") break
                        } else if (pickedUrl == null) {
                            pickedUrl = u
                            pickedExt = ext.ifBlank { "txt" }
                        }
                    }
                }
                if (pickedUrl != null) {
                    tracks += SubtitleTrackInfo(lang, isAuto, pickedUrl, pickedExt)
                }
            }
        }

        collectMap(root.optJSONObject("subtitles"), isAuto = false)
        collectMap(root.optJSONObject("automatic_captions"), isAuto = true)
        return title to tracks
    }

    fun downloadSubtitleAndSave(
        context: Context,
        title: String,
        track: SubtitleTrackInfo
    ): SavedOutput {
        val url = track.url ?: throw IllegalStateException("该字幕轨道没有可用地址")
        val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "JoelVDL/2.0")
        }
        val text = try {
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
        val isVtt = track.ext.equals("vtt", ignoreCase = true) || text.trimStart().startsWith("WEBVTT")
        val finalText = if (isVtt) vttToSrt(text) else text
        val fileName = "${sanitizeFileName(title)}.${track.lang}.srt"
        return saveBytesToPublic(
            context = context,
            displayName = fileName,
            mimeType = "application/x-subrip",
            usePictures = false
        ) { out ->
            out.write(finalText.toByteArray(Charsets.UTF_8))
        }
    }

    fun mergeDualSrt(context: Context, uriA: Uri, uriB: Uri): SavedOutput {
        val rawA = context.contentResolver.openInputStream(uriA)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            ?: throw IllegalStateException("无法读取主字幕文件")
        val rawB = context.contentResolver.openInputStream(uriB)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            ?: throw IllegalStateException("无法读取副字幕文件")

        val cuesA = parseSrtCues(if (rawA.trimStart().startsWith("WEBVTT")) vttToSrt(rawA) else rawA)
        val cuesB = parseSrtCues(if (rawB.trimStart().startsWith("WEBVTT")) vttToSrt(rawB) else rawB)

        val sb = StringBuilder()
        cuesA.forEachIndexed { idx, cue ->
            val matchB = cuesB.firstOrNull { b ->
                val midA = (cue.startMs + cue.endMs) / 2L
                midA in b.startMs..b.endMs || (b.startMs in cue.startMs..cue.endMs)
            }
            sb.append(idx + 1).append('\n')
            sb.append("${formatSrtTime(cue.startMs)} --> ${formatSrtTime(cue.endMs)}\n")
            sb.append(cue.text)
            if (matchB != null && matchB.text.isNotBlank()) {
                sb.append('\n').append(matchB.text)
            }
            sb.append("\n\n")
        }
        val outName = "bilingual_${System.currentTimeMillis() % 100000}.srt"
        return saveBytesToPublic(context, outName, "application/x-subrip", usePictures = false) { out ->
            out.write(sb.toString().toByteArray(Charsets.UTF_8))
        }
    }

    private data class SrtCue(val startMs: Long, val endMs: Long, val text: String)

    private fun parseSrtCues(srt: String): List<SrtCue> {
        val timeRe = Regex("""(\d{2}:\d{2}:\d{2}[,.]\d{3})\s*-->\s*(\d{2}:\d{2}:\d{2}[,.]\d{3})""")
        val blocks = srt.replace("\r\n", "\n").split(Regex("""\n{2,}"""))
        val out = mutableListOf<SrtCue>()
        for (b in blocks) {
            val lines = b.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val tIdx = lines.indexOfFirst { timeRe.containsMatchIn(it) }
            if (tIdx < 0) continue
            val m = timeRe.find(lines[tIdx]) ?: continue
            val startMs = parseSrtTimeMs(m.groupValues[1])
            val endMs = parseSrtTimeMs(m.groupValues[2])
            val text = lines.drop(tIdx + 1).joinToString("\n").trim()
            if (text.isNotEmpty()) out += SrtCue(startMs, endMs, text)
        }
        return out
    }

    private fun parseSrtTimeMs(t: String): Long {
        val norm = t.replace(',', '.')
        val parts = norm.split(':', '.')
        if (parts.size < 4) return 0L
        val h = parts[0].toLongOrNull() ?: 0L
        val m = parts[1].toLongOrNull() ?: 0L
        val s = parts[2].toLongOrNull() ?: 0L
        val ms = parts[3].toLongOrNull() ?: 0L
        return ((h * 3600L + m * 60L + s) * 1000L) + ms
    }

    private fun formatSrtTime(ms: Long): String {
        val total = ms.coerceAtLeast(0L)
        val h = total / 3600000L
        val m = (total % 3600000L) / 60000L
        val s = (total % 60000L) / 1000L
        val rem = total % 1000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", h, m, s, rem)
    }

    private fun vttToSrt(vtt: String): String {
        val lines = vtt.replace("\r\n", "\n").lines()
        val sb = StringBuilder()
        var index = 1
        var i = 0
        while (i < lines.size) {
            val l = lines[i].trim()
            if (l.contains("-->")) {
                val fixed = l.replace('.', ',')
                sb.append(index++).append('\n').append(fixed).append('\n')
                i++
                while (i < lines.size && lines[i].isNotBlank()) {
                    sb.append(lines[i].replace(Regex("<[^>]+>"), "")).append('\n')
                    i++
                }
                sb.append('\n')
            } else {
                i++
            }
        }
        return sb.toString()
    }

    fun renderXPostToPng(context: Context, post: XPostData): SavedOutput {
        val width = 1080
        val outerPad = 40f
        val cardPad = 48f
        val contentWidth = (width - outerPad * 2 - cardPad * 2).roundToInt()

        val headerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.parseColor("#0A0A0A")
            textSize = 38f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val handlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.parseColor("#737373")
            textSize = 28f
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.parseColor("#0A0A0A")
            textSize = 36f
        }
        val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.parseColor("#737373")
            textSize = 26f
        }

        val bodyText = post.text.ifBlank { "(无正文内容)" }
        val bodyLayout = StaticLayout.Builder.obtain(bodyText, 0, bodyText.length, bodyPaint, contentWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.42f)
            .build()

        val headerHeight = 92f
        val metricsHeight = 76f
        val totalHeight = (outerPad * 2 + cardPad * 2 + headerHeight + bodyLayout.height + metricsHeight + 36f).roundToInt()

        val bitmap = Bitmap.createBitmap(width, totalHeight, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(android.graphics.Color.parseColor("#F5F5F5"))
            val cardRect = RectF(outerPad, outerPad, width - outerPad, totalHeight - outerPad)
            val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.parseColor("#E5E5E5")
                style = Paint.Style.STROKE
                strokeWidth = 2f
            }
            canvas.drawRoundRect(cardRect, 24f, 24f, cardPaint)
            canvas.drawRoundRect(cardRect, 24f, 24f, borderPaint)

            val x = outerPad + cardPad
            var y = outerPad + cardPad

            // Monochrome initial avatar
            val avatarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.parseColor("#171717") }
            canvas.drawCircle(x + 36f, y + 36f, 36f, avatarPaint)
            val initialPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textSize = 32f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val initial = post.author.name.firstOrNull()?.uppercase() ?: "X"
            canvas.drawText(initial, x + 36f, y + 48f, initialPaint)

            canvas.drawText(post.author.name, x + 92f, y + 34f, headerPaint)
            canvas.drawText("@${post.author.handle}", x + 92f, y + 72f, handlePaint)
            y += headerHeight + 24f

            canvas.save()
            canvas.translate(x, y)
            bodyLayout.draw(canvas)
            canvas.restore()
            y += bodyLayout.height + 34f

            val linePaint = Paint().apply {
                color = android.graphics.Color.parseColor("#EEEFF1")
                strokeWidth = 2f
            }
            canvas.drawLine(x, y, width - outerPad - cardPad, y, linePaint)
            y += 42f

            val stats = buildString {
                if (post.createdAt.isNotBlank()) append("${post.createdAt}   ·   ")
                append("${FormatOptions.formatCount(post.likes)} 赞   ·   ${FormatOptions.formatCount(post.reposts)} 转发")
                if (post.views > 0) append("   ·   ${FormatOptions.formatCount(post.views)} 浏览")
            }
            canvas.drawText(stats, x, y, metaPaint)

            val fileName = "X_${sanitizeFileName(post.author.handle)}_${post.id}.png"
            return saveBytesToPublic(context, fileName, "image/png", usePictures = true) { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
            }
        } finally {
            bitmap.recycle()
        }
    }

    fun downloadImageToGallery(
        context: Context,
        imageUrl: String,
        filePrefix: String,
        referer: String? = DouyinExtractor.REFERER
    ): SavedOutput {
        val conn = (java.net.URL(imageUrl).openConnection() as java.net.HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 25_000
            setRequestProperty("User-Agent", DouyinExtractor.DESKTOP_UA)
            if (!referer.isNullOrBlank()) setRequestProperty("Referer", referer)
        }
        val bytes = try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
        if (bytes.isEmpty()) throw IllegalStateException("空图片响应")
        val ext = when {
            bytes.size >= 4 && bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte() -> "gif"
            bytes.size >= 8 && (bytes[0].toInt() and 0xFF) == 0x89 && bytes[1] == 'P'.code.toByte() && bytes[2] == 'N'.code.toByte() && bytes[3] == 'G'.code.toByte() -> "png"
            bytes.size >= 12 && bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
                bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() && bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte() -> "webp"
            else -> "jpg"
        }
        val hash = MessageDigest.getInstance("MD5")
            .digest(imageUrl.toByteArray(Charsets.UTF_8))
            .toHex()
            .take(8)
        val safePrefix = sanitizeFileName(filePrefix).take(28).ifEmpty { "douyin_media" }
        val fileName = "${safePrefix}_$hash.$ext"
        val mime = guessMime(ext)
        val saved = saveBytesToPublic(context, fileName, mime, usePictures = true) { out ->
            out.write(bytes)
        }
        MediaLibraryRepository.addAsset(
            title = safePrefix,
            platform = "抖音",
            mimeType = mime,
            uri = saved.uri,
            displayName = saved.displayName,
            sizeBytes = saved.sizeBytes,
            sourceUrl = imageUrl
        )
        return saved
    }

    fun exportTextToDownloads(context: Context, fileName: String, mimeType: String, content: String): SavedOutput {
        return saveBytesToPublic(context, sanitizeFileName(fileName), mimeType, usePictures = false) { out ->
            out.write(content.toByteArray(Charsets.UTF_8))
        }
    }

    fun exportBytesToDownloads(context: Context, fileName: String, mimeType: String, bytes: ByteArray): SavedOutput {
        return saveBytesToPublic(context, sanitizeFileName(fileName), mimeType, usePictures = false) { out ->
            out.write(bytes)
        }
    }

    fun openFileUri(context: Context, uri: Uri, mimeType: String): Boolean = runCatching {
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    fun shareFileUri(context: Context, uri: Uri, mimeType: String, title: String) {
        runCatching {
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = android.content.Intent.createChooser(send, title).apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }
    }

    fun batchConvertImages(
        context: Context,
        uris: List<Uri>,
        maxWidthPx: Int?,
        scalePercent: Int,
        format: String, // jpg | png | webp
        quality: Int
    ): List<SavedOutput> {
        val results = mutableListOf<SavedOutput>()
        val compressFmt = when (format.lowercase()) {
            "png" -> Bitmap.CompressFormat.PNG
            "webp" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
            else -> Bitmap.CompressFormat.JPEG
        }
        val ext = if (format.lowercase() == "jpeg") "jpg" else format.lowercase()
        val mime = guessMime(ext)

        uris.forEachIndexed { idx, uri ->
            val src = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                ?: return@forEachIndexed
            val targetW = when {
                maxWidthPx != null && maxWidthPx > 0 && src.width > maxWidthPx -> maxWidthPx
                scalePercent in 10..99 -> (src.width * scalePercent / 100f).roundToInt().coerceAtLeast(1)
                else -> src.width
            }
            val targetH = if (targetW != src.width) {
                (src.height.toFloat() * targetW / src.width.toFloat()).roundToInt().coerceAtLeast(1)
            } else src.height

            val outBmp = if (targetW != src.width) {
                Bitmap.createScaledBitmap(src, targetW, targetH, true).also { src.recycle() }
            } else src

            try {
                val base = queryDisplayName(context, uri).substringBeforeLast('.').take(40).ifBlank { "img_${idx + 1}" }
                val outName = "${sanitizeFileName(base)}_${targetW}w.$ext"
                results += saveBytesToPublic(context, outName, mime, usePictures = true) { out ->
                    outBmp.compress(compressFmt, quality.coerceIn(20, 100), out)
                }
            } finally {
                outBmp.recycle()
            }
        }
        return results
    }

    fun mergePdfs(context: Context, uris: List<Uri>): SavedOutput {
        require(uris.size >= 2) { "请至少选择 2 个 PDF 文件" }
        val outDoc = PdfDocument()
        var pageCounter = 1
        try {
            for (uri in uris) {
                val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: continue
                pfd.use {
                    PdfRenderer(it).use { renderer ->
                        for (i in 0 until renderer.pageCount) {
                            renderer.openPage(i).use { page ->
                                val scale = 2
                                val w = (page.width * scale).coerceAtLeast(1)
                                val h = (page.height * scale).coerceAtLeast(1)
                                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                bmp.eraseColor(android.graphics.Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                val outPage = outDoc.startPage(
                                    PdfDocument.PageInfo.Builder(page.width, page.height, pageCounter++).create()
                                )
                                outPage.canvas.drawBitmap(
                                    bmp,
                                    null,
                                    RectF(0f, 0f, page.width.toFloat(), page.height.toFloat()),
                                    null
                                )
                                outDoc.finishPage(outPage)
                                bmp.recycle()
                            }
                        }
                    }
                }
            }
            val fileName = "merged_${System.currentTimeMillis() % 100000}.pdf"
            return saveBytesToPublic(context, fileName, "application/pdf", usePictures = false) { out ->
                outDoc.writeTo(out)
            }
        } finally {
            outDoc.close()
        }
    }

    fun splitOrSanitizePdf(
        context: Context,
        uri: Uri,
        fromPage1: Int,
        toPage1: Int,
        exportAsImages: Boolean
    ): List<SavedOutput> {
        val base = queryDisplayName(context, uri).substringBeforeLast('.').take(40).ifBlank { "document" }
        val pfd = context.contentResolver.openFileDescriptor(uri, "r")
            ?: throw IllegalStateException("无法读取所选 PDF")
        val outputs = mutableListOf<SavedOutput>()
        pfd.use {
            PdfRenderer(it).use { renderer ->
                val maxPage = renderer.pageCount
                val startIdx = (fromPage1 - 1).coerceIn(0, max(0, maxPage - 1))
                val endIdx = (toPage1 - 1).coerceIn(startIdx, max(0, maxPage - 1))
                if (exportAsImages) {
                    for (i in startIdx..endIdx) {
                        renderer.openPage(i).use { page ->
                            val w = (page.width * 2).coerceAtLeast(1)
                            val h = (page.height * 2).coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(android.graphics.Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            val imgName = "${sanitizeFileName(base)}_p${i + 1}.png"
                            outputs += saveBytesToPublic(context, imgName, "image/png", usePictures = true) { out ->
                                bmp.compress(Bitmap.CompressFormat.PNG, 95, out)
                            }
                            bmp.recycle()
                        }
                    }
                } else {
                    val outDoc = PdfDocument()
                    try {
                        var pageNum = 1
                        for (i in startIdx..endIdx) {
                            renderer.openPage(i).use { page ->
                                val w = (page.width * 2).coerceAtLeast(1)
                                val h = (page.height * 2).coerceAtLeast(1)
                                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                bmp.eraseColor(android.graphics.Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                val outPage = outDoc.startPage(
                                    PdfDocument.PageInfo.Builder(page.width, page.height, pageNum++).create()
                                )
                                outPage.canvas.drawBitmap(
                                    bmp,
                                    null,
                                    RectF(0f, 0f, page.width.toFloat(), page.height.toFloat()),
                                    null
                                )
                                outDoc.finishPage(outPage)
                                bmp.recycle()
                            }
                        }
                        val pdfName = "${sanitizeFileName(base)}_safe_${startIdx + 1}-${endIdx + 1}.pdf"
                        outputs += saveBytesToPublic(context, pdfName, "application/pdf", usePictures = false) { out ->
                            outDoc.writeTo(out)
                        }
                    } finally {
                        outDoc.close()
                    }
                }
            }
        }
        return outputs
    }

    fun computeUriHashes(context: Context, uri: Uri): Triple<String, String, Long> {
        val sha256 = MessageDigest.getInstance("SHA-256")
        val md5 = MessageDigest.getInstance("MD5")
        var total = 0L
        val buf = ByteArray(16 * 1024)
        context.contentResolver.openInputStream(uri)?.use { input ->
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                sha256.update(buf, 0, read)
                md5.update(buf, 0, read)
                total += read
            }
        } ?: throw IllegalStateException("无法读取文件")
        return Triple(sha256.digest().toHex(), md5.digest().toHex(), total)
    }

    fun scanDownloadDuplicates(context: Context): List<DuplicateGroup> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptyList()
        val bySize = HashMap<Long, MutableList<Pair<String, Uri>>>()
        val projection = arrayOf(
            MediaStore.Downloads._ID,
            MediaStore.Downloads.DISPLAY_NAME,
            MediaStore.Downloads.SIZE,
            MediaStore.Downloads.RELATIVE_PATH
        )
        context.contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            projection,
            "${MediaStore.Downloads.RELATIVE_PATH} LIKE ? OR ${MediaStore.Downloads.RELATIVE_PATH} LIKE ? OR ${MediaStore.Downloads.RELATIVE_PATH} LIKE ?",
            arrayOf("%JoelVDL%", "%JoelVD%", "%JoelVideoDL%"),
            null
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads.SIZE)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val name = cursor.getString(nameCol) ?: continue
                val size = cursor.getLong(sizeCol)
                if (size <= 0L) continue
                val uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
                bySize.getOrPut(size) { mutableListOf() }.add(name to uri)
            }
        }

        val groups = mutableListOf<DuplicateGroup>()
        for ((size, candidates) in bySize) {
            if (candidates.size < 2) continue
            val byHash = HashMap<String, MutableList<Pair<String, Uri>>>()
            for (pair in candidates) {
                val hash = runCatching { computeUriHashes(context, pair.second).first }.getOrNull() ?: continue
                byHash.getOrPut(hash) { mutableListOf() }.add(pair)
            }
            for ((hash, dupes) in byHash) {
                if (dupes.size >= 2) groups += DuplicateGroup(hash, size, dupes)
            }
        }
        return groups
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    fun queryDisplayName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val n = c.getString(0)?.trim()
                if (!n.isNullOrEmpty()) return n
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    }

    private fun copyUriToFile(context: Context, uri: Uri, dest: File) {
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dest).use { out -> input.copyTo(out) }
        } ?: throw IllegalStateException("无法读取所选文件")
    }

    private fun saveFileToPublic(
        context: Context,
        source: File,
        displayName: String,
        mimeType: String,
        usePictures: Boolean
    ): SavedOutput = saveBytesToPublic(context, displayName, mimeType, usePictures) { out ->
        source.inputStream().use { it.copyTo(out) }
    }

    private fun saveBytesToPublic(
        context: Context,
        displayName: String,
        mimeType: String,
        usePictures: Boolean,
        writer: (java.io.OutputStream) -> Unit
    ): SavedOutput {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (usePictures) MediaStore.Images.Media.EXTERNAL_CONTENT_URI else MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val baseDir = if (usePictures) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOWNLOADS
            val relativePath = "$baseDir/JoelVDL"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(collection, values)
                ?: throw IllegalStateException("无法创建系统输出文件")
            var written = 0L
            try {
                resolver.openOutputStream(uri)?.use { rawOut ->
                    val counting = CountingOutputStream(rawOut)
                    writer(counting)
                    written = counting.count
                } ?: throw IllegalStateException("无法打开系统写入流")
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                return SavedOutput(uri, displayName, mimeType, "$relativePath/$displayName", written)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val root = Environment.getExternalStoragePublicDirectory(
                if (usePictures) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOWNLOADS
            )
            val dir = File(root, "JoelVDL").apply { mkdirs() }
            val target = File(dir, displayName)
            target.outputStream().use(writer)
            MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf(mimeType), null)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", target)
            return SavedOutput(uri, target.name, mimeType, "JoelVDL/${target.name}", target.length())
        }
    }

    private class CountingOutputStream(private val inner: java.io.OutputStream) : java.io.OutputStream() {
        var count: Long = 0L
            private set
        override fun write(b: Int) {
            inner.write(b)
            count++
        }
        override fun write(b: ByteArray, off: Int, len: Int) {
            inner.write(b, off, len)
            count += len
        }
        override fun flush() = inner.flush()
        override fun close() = inner.close()
    }

    private fun guessMime(ext: String): String = when (ext.lowercase()) {
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "opus" -> "audio/opus"
        "flac" -> "audio/flac"
        "wav" -> "audio/wav"
        "mkv" -> "video/x-matroska"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "jpg", "jpeg" -> "image/jpeg"
        "pdf" -> "application/pdf"
        "xlsx" -> DouyinExcelExporter.XLSX_MIME_TYPE
        else -> "video/mp4"
    }

    private fun sanitizeFileName(raw: String): String {
        return raw.replace(Regex("""[\\/:*?"<>|\r\n]+"""), " ")
            .trim()
            .take(72)
            .trim()
            .ifEmpty { "joel_tool_${System.currentTimeMillis()}" }
    }
}
