package com.joel.videodl

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.Base64
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

class DouyinExcelExporterTest {

    // Valid minimal 1x1 PNG
    private val tinyPng: ByteArray = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
    )

    @Test
    fun parseCommentsAndReplies_extractsUserMetadata_and_aggregatesUsers() {
        val commentsJson = JSONObject(
            """
            {
              "has_more": 1,
              "cursor": 20,
              "comments": [
                {
                  "cid": "c1",
                  "text": "第一条评论 <hi> & \u0007",
                  "digg_count": 12,
                  "create_time": 1730000000,
                  "ip_label": "IP属地：广东",
                  "reply_comment_total": 1,
                  "user": {
                    "nickname": "阿花",
                    "sec_uid": "MS4wLjABAAAA_SEC_1",
                    "unique_id": "ahua_01",
                    "signature": "喜欢摄影",
                    "gender": 2,
                    "avatar_thumb": {"url_list": ["http://p3.douyinpic.com/avatar1.jpg?a=1&b=2"]}
                  }
                },
                {
                  "cid": "c2",
                  "text": "第二条评论",
                  "digg_count": 3,
                  "create_time": 1730000100,
                  "ip_label": "上海",
                  "reply_comment_total": 0,
                  "user": {
                    "nickname": "小明",
                    "sec_uid": "MS4wLjABAAAA_SEC_2",
                    "short_id": "xiaoming_88",
                    "gender": 1,
                    "avatar_thumb": {"url_list": ["https://p3.douyinpic.com/avatar2.jpg"]}
                  }
                }
              ]
            }
            """.trimIndent()
        )
        val repliesJson = JSONObject(
            """
            {
              "has_more": 0,
              "cursor": 0,
              "comments": [
                {
                  "cid": "r1",
                  "text": "回复一条 😊",
                  "digg_count": 5,
                  "create_time": 1730000200,
                  "ip_label": "IP属地：广东",
                  "reply_to_username": "小明",
                  "user": {
                    "nickname": "阿花",
                    "sec_uid": "MS4wLjABAAAA_SEC_1",
                    "unique_id": "ahua_01",
                    "gender": 2,
                    "avatar_thumb": {"url_list": ["http://p3.douyinpic.com/avatar1.jpg?a=1&b=2"]}
                  }
                },
                {
                  "cid": "r2",
                  "text": "路人评论",
                  "digg_count": 1,
                  "create_time": 1730000300,
                  "ip_label": "北京",
                  "user": {
                    "nickname": "路人甲",
                    "sec_uid": "MS4wLjABAAAA_SEC_3",
                    "gender": 0
                  }
                }
              ]
            }
            """.trimIndent()
        )

        val (comments, hasMore, cursor) = DouyinCommentsExtractor.parseCommentsJson(commentsJson, "7712345678901234567")
        assertTrue(hasMore)
        assertEquals(20L, cursor)
        assertEquals(2, comments.size)
        assertEquals("MS4wLjABAAAA_SEC_1", comments[0].userSecUid)
        assertEquals("ahua_01", comments[0].userUniqueId)
        assertEquals("https://www.douyin.com/user/MS4wLjABAAAA_SEC_1", comments[0].userProfileUrl)
        assertEquals("喜欢摄影", comments[0].userSignature)
        assertEquals(2, comments[0].userGender)
        assertEquals("xiaoming_88", comments[1].userUniqueId)

        val (replies, _, _) = DouyinCommentsExtractor.parseRepliesJson(repliesJson, "7712345678901234567", "c1")
        assertEquals(2, replies.size)
        assertEquals("MS4wLjABAAAA_SEC_3", replies[1].userSecUid)

        val res = DouyinCommentsResult(
            awemeId = "7712345678901234567",
            title = "测试作品 <A&B>",
            author = "测试作者",
            comments = comments,
            repliesByCid = mapOf("c1" to replies)
        )
        val users = DouyinCommentsExtractor.aggregateUsers(res)
        assertEquals(3, users.size)
        val byName = users.associateBy { it.nickname }
        assertEquals(2, byName["阿花"]!!.commentCount)
        assertEquals("广东", byName["阿花"]!!.displayRegion)
        assertEquals("女", byName["阿花"]!!.genderLabel)
        assertEquals("男", byName["小明"]!!.genderLabel)
        assertEquals("未知", byName["路人甲"]!!.genderLabel)
    }

    @Test
    fun buildWorkbookBytes_producesValidOoxmlWithHyperlinksAndEmbeddedAvatars() {
        val users = listOf(
            DouyinExportUser(
                userKey = "sec1",
                secUid = "MS4wLjABAAAA_SEC_1",
                nickname = "阿花 <VIP> & \"测试\"\u0000\u0007",
                uniqueId = "ahua_01",
                profileUrl = "https://www.douyin.com/user/MS4wLjABAAAA_SEC_1?from=app&tab=post",
                avatarUrl = "http://p3.douyinpic.com/avatar1.jpg?a=1&b=2",
                signature = "广东深圳\n摄影师",
                genderCode = 2,
                ipLabel = "IP属地：广东",
                province = "广东",
                city = "深圳",
                country = "中国",
                followerCount = 12345L,
                totalFavorited = 99999L,
                awemeCount = 42L,
                commentCount = 2,
                sampleComments = listOf("好美呀 😊", "求教程 & 链接")
            ),
            DouyinExportUser(
                userKey = "sec2",
                secUid = "MS4wLjABAAAA_SEC_2",
                nickname = "小明",
                uniqueId = "xm_02",
                profileUrl = "https://www.douyin.com/user/MS4wLjABAAAA_SEC_2",
                avatarUrl = "",
                signature = "",
                genderCode = 1,
                ipLabel = "上海",
                province = "上海",
                city = "",
                country = "",
                commentCount = 1,
                sampleComments = listOf("赞")
            )
        )
        val result = DouyinCommentsResult(
            awemeId = "7712345678901234567",
            title = "测试作品标题",
            author = "作者",
            comments = listOf(
                DouyinCommentItem(
                    awemeId = "7712345678901234567",
                    cid = "c1",
                    text = "好美呀 😊",
                    diggCount = 12,
                    createTime = 1730000000,
                    userNickname = users[0].nickname,
                    userAvatar = users[0].avatarUrl,
                    imageUrls = emptyList(),
                    stickerUrl = null,
                    replyCommentTotal = 1,
                    ipLabel = "IP属地：广东",
                    userSecUid = users[0].secUid,
                    userUniqueId = users[0].uniqueId,
                    userProfileUrl = users[0].profileUrl,
                    userGender = 2
                )
            ),
            repliesByCid = mapOf(
                "c1" to listOf(
                    DouyinReplyItem(
                        awemeId = "7712345678901234567",
                        cid = "c1",
                        replyId = "r1",
                        text = "赞",
                        diggCount = 3,
                        createTime = 1730000100,
                        userNickname = "小明",
                        userAvatar = "",
                        imageUrls = emptyList(),
                        stickerUrl = null,
                        replyToUsername = users[0].nickname,
                        ipLabel = "上海",
                        userSecUid = users[1].secUid,
                        userUniqueId = users[1].uniqueId,
                        userProfileUrl = users[1].profileUrl,
                        userGender = 1
                    )
                )
            )
        )

        val normAvatarKey = DouyinExcelExporter.normalizeAvatarUrl(users[0].avatarUrl)
        val bytes = DouyinExcelExporter.buildWorkbookBytes(
            result = result,
            users = users,
            avatarPngsByUrl = mapOf(normAvatarKey to tinyPng),
            exportedAt = "2026-12-21 14:40:00"
        )
        assertTrue(bytes.size > 1000)

        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                entries[entry.name] = zis.readBytes()
                zis.closeEntry()
            }
        }

        val required = listOf(
            "[Content_Types].xml",
            "_rels/.rels",
            "xl/workbook.xml",
            "xl/_rels/workbook.xml.rels",
            "xl/styles.xml",
            "xl/sharedStrings.xml",
            "xl/worksheets/sheet1.xml",
            "xl/worksheets/sheet2.xml",
            "xl/worksheets/sheet3.xml",
            "xl/worksheets/_rels/sheet1.xml.rels",
            "xl/worksheets/_rels/sheet2.xml.rels",
            "xl/worksheets/_rels/sheet3.xml.rels",
            "xl/drawings/drawing1.xml",
            "xl/drawings/_rels/drawing1.xml.rels",
            "xl/media/image1.png"
        )
        for (req in required) {
            assertTrue("Missing OOXML entry: $req", entries.containsKey(req))
        }

        // Every XML / .rels part must parse strictly as well-formed XML
        val dbf = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val builder = dbf.newDocumentBuilder()
        for ((name, data) in entries) {
            if (name.endsWith(".xml") || name.endsWith(".rels")) {
                val doc = builder.parse(ByteArrayInputStream(data))
                assertNotNull("Failed to parse XML: $name", doc.documentElement)
            }
        }

        val workbookXml = String(entries["xl/workbook.xml"]!!, Charsets.UTF_8)
        assertTrue(workbookXml.contains("评论用户名单"))
        assertTrue(workbookXml.contains("作品与统计"))
        assertTrue(workbookXml.contains("原始评论明细"))

        val sheet1Xml = String(entries["xl/worksheets/sheet1.xml"]!!, Charsets.UTF_8)
        assertTrue(sheet1Xml.contains("state=\"frozen\""))
        assertTrue(sheet1Xml.contains("<autoFilter"))
        assertTrue(sheet1Xml.contains("<hyperlinks>"))
        assertTrue(sheet1Xml.contains("<drawing"))
        // Verify child element order: autoFilter < hyperlinks < drawing
        assertTrue(sheet1Xml.indexOf("<autoFilter") < sheet1Xml.indexOf("<hyperlinks>"))
        assertTrue(sheet1Xml.indexOf("<hyperlinks>") < sheet1Xml.indexOf("<drawing"))

        val sheet1Rels = String(entries["xl/worksheets/_rels/sheet1.xml.rels"]!!, Charsets.UTF_8)
        assertTrue(sheet1Rels.contains("MS4wLjABAAAA_SEC_1?from=app&amp;tab=post"))
        assertTrue(sheet1Rels.contains("TargetMode=\"External\""))

        val sheet3Rels = String(entries["xl/worksheets/_rels/sheet3.xml.rels"]!!, Charsets.UTF_8)
        assertTrue(sheet3Rels.contains("MS4wLjABAAAA_SEC_2"))

        val drawingXml = String(entries["xl/drawings/drawing1.xml"]!!, Charsets.UTF_8)
        assertFalse("Drawing anchor must not contain negative offsets", drawingXml.contains("Off>-"))

        assertArrayEquals(tinyPng, entries["xl/media/image1.png"])
    }
}
