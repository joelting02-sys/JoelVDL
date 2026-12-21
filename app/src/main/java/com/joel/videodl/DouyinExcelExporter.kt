package com.joel.videodl

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Pure-Kotlin OOXML `.xlsx` generator for Douyin comments, matching JoelGet's
 * styled three-sheet layout (`评论用户名单`, `作品与统计`, `原始评论明细`) with:
 * - Dark-slate bold headers, frozen top row, AutoFilter, wrapped text
 * - Real clickable OOXML external hyperlinks for Douyin profile URLs & avatar URLs
 * - Embedded 64x64 PNG avatar thumbnails inside Column B (`xdr:twoCellAnchor` with non-negative EMUs)
 *
 * `buildWorkbookBytes` is 100% pure JVM (no `android.*` dependencies) so JUnit tests run on host JVM.
 */
object DouyinExcelExporter {
    const val XLSX_MIME_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

    private const val STYLE_DEFAULT = 0
    private const val STYLE_HEADER = 1
    private const val STYLE_CENTER = 2
    private const val STYLE_WRAP_LEFT = 3
    private const val STYLE_LINK = 4

    private data class HyperlinkEntry(
        val rId: String,
        val cellRef: String,
        val url: String,
        val tooltip: String
    )

    private data class DrawingEntry(
        val rId: String,
        val mediaName: String,
        val rowIdx0: Int,
        val pngBytes: ByteArray
    )

    private class SharedStringTable {
        private val indexMap = LinkedHashMap<String, Int>()
        private val strings = mutableListOf<String>()

        fun add(raw: String): Int {
            val clean = stripIllegalXmlChars(raw)
            return indexMap.getOrPut(clean) {
                val idx = strings.size
                strings += clean
                idx
            }
        }

        fun toXml(): String {
            val sb = StringBuilder()
            sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
            sb.append("<sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" count=\"")
            sb.append(strings.size)
            sb.append("\" uniqueCount=\"")
            sb.append(strings.size)
            sb.append("\">")
            for (s in strings) {
                val preserve = s.isNotEmpty() && (s.first().isWhitespace() || s.last().isWhitespace() || s.contains('\n') || s.contains('\r'))
                sb.append("<si><t")
                if (preserve) sb.append(" xml:space=\"preserve\"")
                sb.append('>')
                sb.append(escapeXml(s))
                sb.append("</t></si>")
            }
            sb.append("</sst>")
            return sb.toString()
        }
    }

    fun normalizeAvatarUrl(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("http://")) "https://" + trimmed.removePrefix("http://") else trimmed
    }

    private fun defaultExportTimestamp(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())

    private fun formatLocalTs(epochSec: Long): String {
        if (epochSec <= 0L) return ""
        return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(epochSec * 1000L))
    }

    private fun stripIllegalXmlChars(raw: String): String {
        if (raw.isEmpty()) return raw
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            val code = ch.code
            val valid = code == 0x9 || code == 0xA || code == 0xD ||
                (code in 0x20..0xD7FF) || (code in 0xE000..0xFFFD)
            if (valid) sb.append(ch)
        }
        return sb.toString()
    }

    private fun escapeXml(raw: String): String {
        val clean = stripIllegalXmlChars(raw)
        val sb = StringBuilder(clean.length + 16)
        for (ch in clean) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun colLetter(colIdx0: Int): String {
        var n = colIdx0 + 1
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.append(('A'.code + rem).toChar())
            n = (n - 1) / 26
        }
        return sb.reverse().toString()
    }

    private fun strCell(colIdx0: Int, rowNum1: Int, value: String, style: Int, sst: SharedStringTable): String {
        val ref = "${colLetter(colIdx0)}$rowNum1"
        val idx = sst.add(value)
        return "<c r=\"$ref\" s=\"$style\" t=\"s\"><v>$idx</v></c>"
    }

    private fun numCell(colIdx0: Int, rowNum1: Int, value: Long, style: Int): String {
        val ref = "${colLetter(colIdx0)}$rowNum1"
        return "<c r=\"$ref\" s=\"$style\"><v>$value</v></c>"
    }

    private fun isHttpUrl(url: String): Boolean {
        val u = url.trim()
        return u.startsWith("http://") || u.startsWith("https://")
    }

    fun buildWorkbookBytes(
        result: DouyinCommentsResult,
        users: List<DouyinExportUser>,
        avatarPngsByUrl: Map<String, ByteArray> = emptyMap(),
        exportedAt: String = defaultExportTimestamp()
    ): ByteArray {
        val sst = SharedStringTable()
        val hasAvatars = avatarPngsByUrl.isNotEmpty()

        // ── Sheet 1: 评论用户名单 ────────────────────────────────────────────
        val sheet1Cols = listOf(
            "序号" to 7.0,
            "头像" to 10.0,
            "昵称" to 18.0,
            "主页链接" to 42.0,
            "性别" to 10.0,
            "地区" to 15.0,
            "个人简介" to 32.0,
            "代表评论" to 36.0,
            "粉丝数" to 11.0,
            "获赞数" to 11.0,
            "作品数" to 10.0,
            "互动评论数" to 11.0,
            "抖音号" to 15.0,
            "原始 IP" to 11.0,
            "头像链接" to 30.0
        )
        val sheet1Rows = StringBuilder()
        val sheet1Links = mutableListOf<HyperlinkEntry>()
        val sheet1Drawings = mutableListOf<DrawingEntry>()
        var sheet1LinkCounter = 1
        var imageCounter = 1

        // Header row (1-based row 1)
        sheet1Rows.append("<row r=\"1\" ht=\"26\" customHeight=\"1\">")
        sheet1Cols.forEachIndexed { ci, (title, _) ->
            sheet1Rows.append(strCell(ci, 1, title, STYLE_HEADER, sst))
        }
        sheet1Rows.append("</row>")

        val rowHeight = if (hasAvatars) 52 else 24
        users.forEachIndexed { idx, u ->
            val rowNum1 = idx + 2
            val rowIdx0 = idx + 1
            sheet1Rows.append("<row r=\"$rowNum1\" ht=\"$rowHeight\" customHeight=\"1\">")

            // A: 序号
            sheet1Rows.append(numCell(0, rowNum1, (idx + 1).toLong(), STYLE_CENTER))

            // B: 头像
            val normAvatar = normalizeAvatarUrl(u.avatarUrl)
            val pngBytes = if (normAvatar.isNotEmpty()) avatarPngsByUrl[normAvatar] else null
            if (pngBytes != null && pngBytes.isNotEmpty()) {
                val imgName = "image${imageCounter++}.png"
                sheet1Drawings += DrawingEntry(
                    rId = "rId${sheet1Drawings.size + 1}",
                    mediaName = imgName,
                    rowIdx0 = rowIdx0,
                    pngBytes = pngBytes
                )
                sheet1Rows.append(strCell(1, rowNum1, "", STYLE_CENTER, sst))
            } else {
                sheet1Rows.append(strCell(1, rowNum1, if (u.avatarUrl.isNotBlank()) "—" else "", STYLE_CENTER, sst))
            }

            // C: 昵称
            sheet1Rows.append(strCell(2, rowNum1, u.nickname, STYLE_WRAP_LEFT, sst))

            // D: 主页链接
            val pUrl = DouyinCommentsExtractor.resolveProfileUrl(u.profileUrl, u.secUid)
            if (isHttpUrl(pUrl)) {
                val ref = "${colLetter(3)}$rowNum1"
                sheet1Links += HyperlinkEntry("rId${sheet1LinkCounter++}", ref, pUrl, "点击打开抖音主页")
                sheet1Rows.append(strCell(3, rowNum1, pUrl, STYLE_LINK, sst))
            } else {
                sheet1Rows.append(strCell(3, rowNum1, "—", STYLE_WRAP_LEFT, sst))
            }

            // E: 性别
            sheet1Rows.append(strCell(4, rowNum1, u.genderLabel, STYLE_CENTER, sst))

            // F: 地区
            sheet1Rows.append(strCell(5, rowNum1, u.displayRegion, STYLE_CENTER, sst))

            // G: 个人简介
            sheet1Rows.append(strCell(6, rowNum1, u.signature, STYLE_WRAP_LEFT, sst))

            // H: 代表评论
            sheet1Rows.append(strCell(7, rowNum1, u.sampleComments.joinToString(" | "), STYLE_WRAP_LEFT, sst))

            // I: 粉丝数
            u.followerCount?.let { sheet1Rows.append(numCell(8, rowNum1, it, STYLE_CENTER)) }
                ?: sheet1Rows.append(strCell(8, rowNum1, "", STYLE_CENTER, sst))

            // J: 获赞数
            u.totalFavorited?.let { sheet1Rows.append(numCell(9, rowNum1, it, STYLE_CENTER)) }
                ?: sheet1Rows.append(strCell(9, rowNum1, "", STYLE_CENTER, sst))

            // K: 作品数
            u.awemeCount?.let { sheet1Rows.append(numCell(10, rowNum1, it, STYLE_CENTER)) }
                ?: sheet1Rows.append(strCell(10, rowNum1, "", STYLE_CENTER, sst))

            // L: 互动评论数
            sheet1Rows.append(numCell(11, rowNum1, u.commentCount.toLong(), STYLE_CENTER))

            // M: 抖音号
            sheet1Rows.append(strCell(12, rowNum1, u.uniqueId, STYLE_CENTER, sst))

            // N: 原始 IP
            sheet1Rows.append(strCell(13, rowNum1, DouyinCommentsExtractor.stripIpPrefix(u.ipLabel), STYLE_CENTER, sst))

            // O: 头像链接
            val aUrl = u.avatarUrl.trim()
            if (isHttpUrl(aUrl)) {
                val ref = "${colLetter(14)}$rowNum1"
                sheet1Links += HyperlinkEntry("rId${sheet1LinkCounter++}", ref, aUrl, "点击查看头像原图")
                sheet1Rows.append(strCell(14, rowNum1, aUrl, STYLE_LINK, sst))
            } else {
                sheet1Rows.append(strCell(14, rowNum1, "—", STYLE_WRAP_LEFT, sst))
            }

            sheet1Rows.append("</row>")
        }

        val sheet1DrawingRId = if (sheet1Drawings.isNotEmpty()) "rId$sheet1LinkCounter" else null
        val sheet1AutoFilter = if (users.isNotEmpty()) "A1:${colLetter(sheet1Cols.lastIndex)}${users.size + 1}" else null
        val sheet1Xml = buildWorksheetXml(
            colWidths = sheet1Cols.map { it.second },
            rowsXml = sheet1Rows.toString(),
            freezeTopRow = true,
            autoFilterRef = sheet1AutoFilter,
            hyperlinks = sheet1Links,
            drawingRId = sheet1DrawingRId
        )

        // ── Sheet 2: 作品与统计 ──────────────────────────────────────────────
        val totalReplies = result.repliesByCid.values.sumOf { it.size }
        val videoUrl = "https://www.douyin.com/video/${result.awemeId}"
        val sheet2Rows = StringBuilder()
        val sheet2Links = mutableListOf<HyperlinkEntry>()
        var r2 = 1

        sheet2Rows.append("<row r=\"$r2\" ht=\"24\" customHeight=\"1\">")
        sheet2Rows.append(strCell(0, r2, "项目", STYLE_HEADER, sst))
        sheet2Rows.append(strCell(1, r2, "内容", STYLE_HEADER, sst))
        sheet2Rows.append("</row>")
        r2++

        val kvPairs = listOf(
            "导出时间" to exportedAt,
            "作品标题" to result.title,
            "作品作者" to result.author,
            "作品 ID" to result.awemeId
        )
        for ((k, v) in kvPairs) {
            sheet2Rows.append("<row r=\"$r2\" ht=\"22\" customHeight=\"1\">")
            sheet2Rows.append(strCell(0, r2, k, STYLE_CENTER, sst))
            sheet2Rows.append(strCell(1, r2, v, STYLE_WRAP_LEFT, sst))
            sheet2Rows.append("</row>")
            r2++
        }

        // Clickable video link row
        sheet2Rows.append("<row r=\"$r2\" ht=\"22\" customHeight=\"1\">")
        sheet2Rows.append(strCell(0, r2, "作品链接", STYLE_CENTER, sst))
        if (isHttpUrl(videoUrl) && result.awemeId.isNotBlank()) {
            sheet2Links += HyperlinkEntry("rId1", "B$r2", videoUrl, "点击打开抖音作品")
            sheet2Rows.append(strCell(1, r2, videoUrl, STYLE_LINK, sst))
        } else {
            sheet2Rows.append(strCell(1, r2, "—", STYLE_WRAP_LEFT, sst))
        }
        sheet2Rows.append("</row>")
        r2++

        val statCounts = listOf(
            "一级评论数" to result.comments.size.toLong(),
            "二级回复数" to totalReplies.toLong(),
            "去重用户数" to users.size.toLong(),
            "嵌入头像数" to sheet1Drawings.size.toLong()
        )
        for ((k, v) in statCounts) {
            sheet2Rows.append("<row r=\"$r2\" ht=\"22\" customHeight=\"1\">")
            sheet2Rows.append(strCell(0, r2, k, STYLE_CENTER, sst))
            sheet2Rows.append(numCell(1, r2, v, STYLE_CENTER))
            sheet2Rows.append("</row>")
            r2++
        }

        // Blank separator
        r2++
        sheet2Rows.append("<row r=\"$r2\" ht=\"24\" customHeight=\"1\">")
        sheet2Rows.append(strCell(0, r2, "性别分布", STYLE_HEADER, sst))
        sheet2Rows.append(strCell(1, r2, "人数", STYLE_HEADER, sst))
        sheet2Rows.append("</row>")
        r2++

        val genderCounts = users.groupingBy { it.genderLabel }.eachCount()
        for (label in listOf("女", "男", "未知")) {
            sheet2Rows.append("<row r=\"$r2\" ht=\"22\" customHeight=\"1\">")
            sheet2Rows.append(strCell(0, r2, label, STYLE_CENTER, sst))
            sheet2Rows.append(numCell(1, r2, (genderCounts[label] ?: 0).toLong(), STYLE_CENTER))
            sheet2Rows.append("</row>")
            r2++
        }

        // Blank separator
        r2++
        sheet2Rows.append("<row r=\"$r2\" ht=\"24\" customHeight=\"1\">")
        sheet2Rows.append(strCell(0, r2, "地区分布（Top 20）", STYLE_HEADER, sst))
        sheet2Rows.append(strCell(1, r2, "人数", STYLE_HEADER, sst))
        sheet2Rows.append("</row>")
        r2++

        val regionCounts = users.groupingBy { u ->
            u.province.trim().ifEmpty {
                DouyinCommentsExtractor.stripIpPrefix(u.ipLabel).ifEmpty {
                    u.country.trim().ifEmpty { "未知" }
                }
            }
        }.eachCount()
            .entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(20)

        for ((region, count) in regionCounts) {
            sheet2Rows.append("<row r=\"$r2\" ht=\"22\" customHeight=\"1\">")
            sheet2Rows.append(strCell(0, r2, region, STYLE_CENTER, sst))
            sheet2Rows.append(numCell(1, r2, count.toLong(), STYLE_CENTER))
            sheet2Rows.append("</row>")
            r2++
        }

        val sheet2Xml = buildWorksheetXml(
            colWidths = listOf(22.0, 56.0),
            rowsXml = sheet2Rows.toString(),
            freezeTopRow = false,
            autoFilterRef = null,
            hyperlinks = sheet2Links,
            drawingRId = null
        )

        // ── Sheet 3: 原始评论明细 ────────────────────────────────────────────
        val sheet3Cols = listOf(
            "序号" to 7.0,
            "类型" to 11.0,
            "昵称" to 18.0,
            "IP 属地" to 12.0,
            "评论内容" to 44.0,
            "点赞数" to 10.0,
            "评论时间" to 18.0,
            "回复对象" to 16.0,
            "主页链接" to 42.0,
            "所属作品ID" to 22.0
        )
        val sheet3Rows = StringBuilder()
        val sheet3Links = mutableListOf<HyperlinkEntry>()
        var sheet3LinkCounter = 1
        var r3 = 1

        sheet3Rows.append("<row r=\"$r3\" ht=\"26\" customHeight=\"1\">")
        sheet3Cols.forEachIndexed { ci, (title, _) ->
            sheet3Rows.append(strCell(ci, r3, title, STYLE_HEADER, sst))
        }
        sheet3Rows.append("</row>")
        r3++

        var seq3 = 1L
        fun appendRawRow(
            kind: String,
            nickname: String,
            ipLabel: String,
            text: String,
            diggCount: Long,
            createTime: Long,
            replyTo: String,
            profileUrl: String,
            secUid: String,
            awemeId: String
        ) {
            sheet3Rows.append("<row r=\"$r3\" ht=\"22\" customHeight=\"1\">")
            sheet3Rows.append(numCell(0, r3, seq3++, STYLE_CENTER))
            sheet3Rows.append(strCell(1, r3, kind, STYLE_CENTER, sst))
            sheet3Rows.append(strCell(2, r3, nickname, STYLE_WRAP_LEFT, sst))
            sheet3Rows.append(strCell(3, r3, DouyinCommentsExtractor.stripIpPrefix(ipLabel), STYLE_CENTER, sst))
            sheet3Rows.append(strCell(4, r3, text, STYLE_WRAP_LEFT, sst))
            sheet3Rows.append(numCell(5, r3, diggCount, STYLE_CENTER))
            sheet3Rows.append(strCell(6, r3, formatLocalTs(createTime), STYLE_CENTER, sst))
            sheet3Rows.append(strCell(7, r3, replyTo, STYLE_WRAP_LEFT, sst))
            val pUrl = DouyinCommentsExtractor.resolveProfileUrl(profileUrl, secUid)
            if (isHttpUrl(pUrl)) {
                sheet3Links += HyperlinkEntry("rId${sheet3LinkCounter++}", "${colLetter(8)}$r3", pUrl, "点击打开抖音主页")
                sheet3Rows.append(strCell(8, r3, pUrl, STYLE_LINK, sst))
            } else {
                sheet3Rows.append(strCell(8, r3, "—", STYLE_WRAP_LEFT, sst))
            }
            sheet3Rows.append(strCell(9, r3, awemeId, STYLE_CENTER, sst))
            sheet3Rows.append("</row>")
            r3++
        }

        for (c in result.comments) {
            appendRawRow(
                kind = "一级评论",
                nickname = c.userNickname,
                ipLabel = c.ipLabel,
                text = c.text,
                diggCount = c.diggCount,
                createTime = c.createTime,
                replyTo = "",
                profileUrl = c.userProfileUrl,
                secUid = c.userSecUid,
                awemeId = c.awemeId
            )
            result.repliesByCid[c.cid].orEmpty().forEach { rep ->
                appendRawRow(
                    kind = "二级回复",
                    nickname = rep.userNickname,
                    ipLabel = rep.ipLabel,
                    text = rep.text,
                    diggCount = rep.diggCount,
                    createTime = rep.createTime,
                    replyTo = rep.replyToUsername,
                    profileUrl = rep.userProfileUrl,
                    secUid = rep.userSecUid,
                    awemeId = rep.awemeId
                )
            }
        }

        val totalRawRows = (seq3 - 1L).toInt()
        val sheet3AutoFilter = if (totalRawRows > 0) "A1:${colLetter(sheet3Cols.lastIndex)}${totalRawRows + 1}" else null
        val sheet3Xml = buildWorksheetXml(
            colWidths = sheet3Cols.map { it.second },
            rowsXml = sheet3Rows.toString(),
            freezeTopRow = true,
            autoFilterRef = sheet3AutoFilter,
            hyperlinks = sheet3Links,
            drawingRId = null
        )

        // ── Pack OOXML ZIP ───────────────────────────────────────────────────
        val out = ByteArrayOutputStream(64 * 1024)
        ZipOutputStream(out).use { zos ->
            fun putText(path: String, text: String) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(text.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            fun putBytes(path: String, bytes: ByteArray) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(bytes)
                zos.closeEntry()
            }

            putText("[Content_Types].xml", buildContentTypesXml(hasDrawing = sheet1Drawings.isNotEmpty()))
            putText("_rels/.rels", buildRootRelsXml())
            putText("xl/workbook.xml", buildWorkbookXml())
            putText("xl/_rels/workbook.xml.rels", buildWorkbookRelsXml())
            putText("xl/styles.xml", buildStylesXml())
            putText("xl/sharedStrings.xml", sst.toXml())

            putText("xl/worksheets/sheet1.xml", sheet1Xml)
            putText("xl/worksheets/_rels/sheet1.xml.rels", buildSheetRelsXml(sheet1Links, sheet1DrawingRId))

            putText("xl/worksheets/sheet2.xml", sheet2Xml)
            putText("xl/worksheets/_rels/sheet2.xml.rels", buildSheetRelsXml(sheet2Links, null))

            putText("xl/worksheets/sheet3.xml", sheet3Xml)
            putText("xl/worksheets/_rels/sheet3.xml.rels", buildSheetRelsXml(sheet3Links, null))

            if (sheet1Drawings.isNotEmpty()) {
                putText("xl/drawings/drawing1.xml", buildDrawingXml(sheet1Drawings))
                putText("xl/drawings/_rels/drawing1.xml.rels", buildDrawingRelsXml(sheet1Drawings))
                for (d in sheet1Drawings) {
                    putBytes("xl/media/${d.mediaName}", d.pngBytes)
                }
            }
        }
        return out.toByteArray()
    }

    private fun buildWorksheetXml(
        colWidths: List<Double>,
        rowsXml: String,
        freezeTopRow: Boolean,
        autoFilterRef: String?,
        hyperlinks: List<HyperlinkEntry>,
        drawingRId: String?
    ): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
        sb.append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"")
        sb.append(" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">")

        // 1. sheetViews
        sb.append("<sheetViews><sheetView workbookViewId=\"0\">")
        if (freezeTopRow) {
            sb.append("<pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/>")
        }
        sb.append("</sheetView></sheetViews>")

        // 2. sheetFormatPr
        sb.append("<sheetFormatPr defaultRowHeight=\"22\"/>")

        // 3. cols
        sb.append("<cols>")
        colWidths.forEachIndexed { idx, width ->
            val col1 = idx + 1
            sb.append("<col min=\"$col1\" max=\"$col1\" width=\"$width\" customWidth=\"1\"/>")
        }
        sb.append("</cols>")

        // 4. sheetData
        sb.append("<sheetData>")
        sb.append(rowsXml)
        sb.append("</sheetData>")

        // 5. autoFilter
        if (!autoFilterRef.isNullOrBlank()) {
            sb.append("<autoFilter ref=\"$autoFilterRef\"/>")
        }

        // 6. hyperlinks
        if (hyperlinks.isNotEmpty()) {
            sb.append("<hyperlinks>")
            for (h in hyperlinks) {
                sb.append("<hyperlink ref=\"${h.cellRef}\" r:id=\"${h.rId}\" tooltip=\"${escapeXml(h.tooltip)}\"/>")
            }
            sb.append("</hyperlinks>")
        }

        // 7. drawing
        if (!drawingRId.isNullOrBlank()) {
            sb.append("<drawing r:id=\"$drawingRId\"/>")
        }

        sb.append("</worksheet>")
        return sb.toString()
    }

    private fun buildSheetRelsXml(hyperlinks: List<HyperlinkEntry>, drawingRId: String?): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
        sb.append("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">")
        for (h in hyperlinks) {
            sb.append("<Relationship Id=\"${h.rId}\"")
            sb.append(" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink\"")
            sb.append(" Target=\"${escapeXml(h.url)}\" TargetMode=\"External\"/>")
        }
        if (!drawingRId.isNullOrBlank()) {
            sb.append("<Relationship Id=\"$drawingRId\"")
            sb.append(" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/drawing\"")
            sb.append(" Target=\"../drawings/drawing1.xml\"/>")
        }
        sb.append("</Relationships>")
        return sb.toString()
    }

    private fun buildDrawingXml(drawings: List<DrawingEntry>): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
        sb.append("<xdr:wsDr xmlns:xdr=\"http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing\"")
        sb.append(" xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\"")
        sb.append(" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">")
        for ((idx, d) in drawings.withIndex()) {
            val picId = idx + 2
            val r = d.rowIdx0
            // Strictly non-negative EMUs placing a 58x58px thumbnail centered inside Column B (col=1)
            sb.append("<xdr:twoCellAnchor editAs=\"oneCell\">")
            sb.append("<xdr:from><xdr:col>1</xdr:col><xdr:colOff>57150</xdr:colOff><xdr:row>$r</xdr:row><xdr:rowOff>38100</xdr:rowOff></xdr:from>")
            sb.append("<xdr:to><xdr:col>1</xdr:col><xdr:colOff>609600</xdr:colOff><xdr:row>$r</xdr:row><xdr:rowOff>590550</xdr:rowOff></xdr:to>")
            sb.append("<xdr:pic>")
            sb.append("<xdr:nvPicPr>")
            sb.append("<xdr:cNvPr id=\"$picId\" name=\"Avatar_$picId\"/>")
            sb.append("<xdr:cNvPicPr><a:picLocks noChangeAspect=\"1\"/></xdr:cNvPicPr>")
            sb.append("</xdr:nvPicPr>")
            sb.append("<xdr:blipFill>")
            sb.append("<a:blip r:embed=\"${d.rId}\"/>")
            sb.append("<a:stretch><a:fillRect/></a:stretch>")
            sb.append("</xdr:blipFill>")
            sb.append("<xdr:spPr>")
            sb.append("<a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"552450\" cy=\"552450\"/></a:xfrm>")
            sb.append("<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom>")
            sb.append("</xdr:spPr>")
            sb.append("</xdr:pic>")
            sb.append("<xdr:clientData/>")
            sb.append("</xdr:twoCellAnchor>")
        }
        sb.append("</xdr:wsDr>")
        return sb.toString()
    }

    private fun buildDrawingRelsXml(drawings: List<DrawingEntry>): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
        sb.append("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">")
        for (d in drawings) {
            sb.append("<Relationship Id=\"${d.rId}\"")
            sb.append(" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\"")
            sb.append(" Target=\"../media/${d.mediaName}\"/>")
        }
        sb.append("</Relationships>")
        return sb.toString()
    }

    private fun buildContentTypesXml(hasDrawing: Boolean): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
        sb.append("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">")
        sb.append("<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>")
        sb.append("<Default Extension=\"xml\" ContentType=\"application/xml\"/>")
        if (hasDrawing) {
            sb.append("<Default Extension=\"png\" ContentType=\"image/png\"/>")
        }
        sb.append("<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>")
        sb.append("<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>")
        sb.append("<Override PartName=\"/xl/worksheets/sheet2.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>")
        sb.append("<Override PartName=\"/xl/worksheets/sheet3.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>")
        sb.append("<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>")
        sb.append("<Override PartName=\"/xl/sharedStrings.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sharedStrings+xml\"/>")
        if (hasDrawing) {
            sb.append("<Override PartName=\"/xl/drawings/drawing1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.drawing+xml\"/>")
        }
        sb.append("</Types>")
        return sb.toString()
    }

    private fun buildRootRelsXml(): String =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>" +
            "</Relationships>"

    private fun buildWorkbookXml(): String =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"" +
            " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">" +
            "<sheets>" +
            "<sheet name=\"评论用户名单\" sheetId=\"1\" r:id=\"rId1\"/>" +
            "<sheet name=\"作品与统计\" sheetId=\"2\" r:id=\"rId2\"/>" +
            "<sheet name=\"原始评论明细\" sheetId=\"3\" r:id=\"rId3\"/>" +
            "</sheets>" +
            "</workbook>"

    private fun buildWorkbookRelsXml(): String =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>" +
            "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet2.xml\"/>" +
            "<Relationship Id=\"rId3\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet3.xml\"/>" +
            "<Relationship Id=\"rId4\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>" +
            "<Relationship Id=\"rId5\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings\" Target=\"sharedStrings.xml\"/>" +
            "</Relationships>"

    private fun buildStylesXml(): String =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">" +
            "<fonts count=\"3\">" +
            // 0: default
            "<font><sz val=\"11\"/><name val=\"Calibri\"/></font>" +
            // 1: header bold white
            "<font><b/><sz val=\"11\"/><color rgb=\"FFFFFFFF\"/><name val=\"Calibri\"/></font>" +
            // 2: hyperlink blue underlined
            "<font><u/><sz val=\"11\"/><color rgb=\"FF2563EB\"/><name val=\"Calibri\"/></font>" +
            "</fonts>" +
            "<fills count=\"3\">" +
            "<fill><patternFill patternType=\"none\"/></fill>" +
            "<fill><patternFill patternType=\"gray125\"/></fill>" +
            // 2: dark slate #1E293B
            "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FF1E293B\"/><bgColor indexed=\"64\"/></patternFill></fill>" +
            "</fills>" +
            "<borders count=\"1\">" +
            "<border><left/><right/><top/><bottom/><diagonal/></border>" +
            "</borders>" +
            "<cellStyleXfs count=\"1\">" +
            "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/>" +
            "</cellStyleXfs>" +
            "<cellXfs count=\"5\">" +
            // 0: default
            "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>" +
            // 1: header
            "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"2\" borderId=\"0\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyAlignment=\"1\">" +
            "<alignment horizontal=\"center\" vertical=\"center\" wrapText=\"1\"/></xf>" +
            // 2: center
            "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyAlignment=\"1\">" +
            "<alignment horizontal=\"center\" vertical=\"center\" wrapText=\"1\"/></xf>" +
            // 3: wrap left
            "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyAlignment=\"1\">" +
            "<alignment horizontal=\"left\" vertical=\"center\" wrapText=\"1\"/></xf>" +
            // 4: hyperlink
            "<xf numFmtId=\"0\" fontId=\"2\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\" applyAlignment=\"1\">" +
            "<alignment horizontal=\"left\" vertical=\"center\" wrapText=\"1\"/></xf>" +
            "</cellXfs>" +
            "</styleSheet>"

    /**
     * Downloads, center-crops, and scales user avatars to 64x64 PNG thumbnails on Android.
     * Failures for individual avatars are skipped gracefully without blocking Excel export.
     */
    fun downloadAvatarPngThumbnails(
        users: List<DouyinExportUser>,
        maxAvatars: Int = 120,
        onProgress: (String) -> Unit = {}
    ): Map<String, ByteArray> {
        val urls = users.map { normalizeAvatarUrl(it.avatarUrl) }
            .filter { isHttpUrl(it) }
            .distinct()
            .take(maxAvatars)
        if (urls.isEmpty()) return emptyMap()

        val results = ConcurrentHashMap<String, ByteArray>()
        val done = AtomicInteger(0)
        val total = urls.size
        val pool = Executors.newFixedThreadPool(4)
        try {
            val futures = urls.map { url ->
                pool.submit {
                    runCatching {
                        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                            instanceFollowRedirects = true
                            connectTimeout = 8_000
                            readTimeout = 8_000
                            setRequestProperty("User-Agent", DouyinExtractor.DESKTOP_UA)
                            setRequestProperty("Referer", DouyinExtractor.REFERER)
                        }
                        val raw = try {
                            if (conn.responseCode in 200..299) {
                                conn.inputStream.use { it.readBytes() }
                            } else null
                        } finally {
                            conn.disconnect()
                        }
                        if (raw != null && raw.isNotEmpty() && raw.size <= 4 * 1024 * 1024) {
                            encodeAvatarSquarePng64(raw)?.let { results[url] = it }
                        }
                    }
                    val cur = done.incrementAndGet()
                    if (cur == 1 || cur == total || cur % 5 == 0) {
                        onProgress("正在下载头像缩略图 ($cur/$total)…")
                    }
                }
            }
            futures.forEach { runCatching { it.get(15, TimeUnit.SECONDS) } }
        } finally {
            pool.shutdownNow()
        }
        return results
    }

    private fun encodeAvatarSquarePng64(rawBytes: ByteArray): ByteArray? {
        val src = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return null
        var cropped: Bitmap? = null
        var scaled: Bitmap? = null
        return try {
            val side = minOf(src.width, src.height)
            if (side <= 0) return null
            val x = (src.width - side) / 2
            val y = (src.height - side) / 2
            cropped = if (src.width == src.height) src else Bitmap.createBitmap(src, x, y, side, side)
            scaled = if (side == 64) cropped else Bitmap.createScaledBitmap(cropped, 64, 64, true)
            val bos = ByteArrayOutputStream(8192)
            if (scaled.compress(Bitmap.CompressFormat.PNG, 95, bos)) bos.toByteArray() else null
        } catch (_: Exception) {
            null
        } finally {
            if (scaled != null && scaled !== cropped && scaled !== src) scaled.recycle()
            if (cropped != null && cropped !== src) cropped.recycle()
            src.recycle()
        }
    }
}
