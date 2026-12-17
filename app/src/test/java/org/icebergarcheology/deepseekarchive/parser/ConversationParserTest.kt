package org.icebergarcheology.deepseekarchive.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationParserTest {
    @Test
    fun parsesOfficialMappingFragments() {
        val raw = mapOf(
            "id" to "conv-1",
            "title" to "示例历史记录解析",
            "inserted_at" to "2025-10-15T21:29:49.803000+08:00",
            "updated_at" to "2025-10-15T21:30:01.590000+08:00",
            "mapping" to mapOf(
                "root" to mapOf("id" to "root", "parent" to null, "children" to listOf("1"), "message" to null),
                "1" to mapOf(
                    "id" to "1", "parent" to "root", "children" to listOf("2"),
                    "message" to mapOf(
                        "inserted_at" to "2025-10-15T21:29:51.823000+08:00",
                        "fragments" to listOf(mapOf("type" to "REQUEST", "content" to "你好！你的导出历史数据功能可以导出什么？")),
                    ),
                ),
                "2" to mapOf(
                    "id" to "2", "parent" to "1", "children" to emptyList<Any>(),
                    "message" to mapOf(
                        "model" to "deepseek-chat",
                        "inserted_at" to "2025-10-15T21:29:51.834000+08:00",
                        "fragments" to listOf(
                            mapOf("type" to "THINK", "content" to "先检查导出范围"),
                            mapOf("type" to "RESPONSE", "content" to "**可以导出对话历史。**"),
                        ),
                    ),
                ),
            ),
        )
        val parsed = ConversationParser.normalize(raw)
        assertNotNull(parsed)
        assertEquals("conv-1", parsed!!.extId)
        assertEquals("示例历史记录解析", parsed.title)
        assertEquals(2, parsed.messages.size)
        assertEquals("user", parsed.messages[0].role)
        assertTrue(parsed.messages[0].content.contains("历史数据"))
        assertEquals("assistant", parsed.messages[1].role)
        assertEquals("先检查导出范围", parsed.messages[1].thinking)
        assertTrue(parsed.messages[1].content.contains("对话历史"))
        assertEquals("deepseek-chat", parsed.messages[1].model)
    }

    @Test
    fun parsesDirectMessagesAndReasoning() {
        val raw = mapOf(
            "conversation_id" to "conv-2",
            "title" to "直接消息",
            "messages" to listOf(
                mapOf("id" to "m1", "role" to "human", "content" to "考古地层", "created_at" to 1767000000000L),
                mapOf(
                    "id" to "m2", "role" to "ai",
                    "content" to listOf(mapOf("type" to "text", "text" to "碳十四测年")),
                    "reasoning_content" to "先核对样本",
                    "created_at" to 1767000001000L,
                ),
            ),
        )
        val parsed = ConversationParser.normalize(raw)!!
        assertEquals("conv-2", parsed.extId)
        assertEquals("user", parsed.messages[0].role)
        assertEquals("assistant", parsed.messages[1].role)
        assertEquals("碳十四测年", parsed.messages[1].content)
        assertEquals("先核对样本", parsed.messages[1].thinking)
        assertEquals(1767000000.0, parsed.messages[0].createdTs!!, 0.001)
    }

    @Test
    fun parsesOfficial2026ChatSessionWithFilesAndTools() {
        val raw = mapOf(
            "id" to "session-2026",
            "title" to "新版导出",
            "inserted_at" to "2026-12-17T11:17:21.778Z",
            "updated_at" to "2026-12-17T11:17:41.801Z",
            "messages" to listOf(
                mapOf(
                    "id" to 1,
                    "role" to "USER",
                    "inserted_at" to "2026-12-17T11:17:22.000Z",
                    "fragments" to listOf(
                        mapOf("type" to "REQUEST", "content" to "请看图片并搜索资料"),
                        mapOf(
                            "type" to "FILE",
                            "files" to listOf(
                                mapOf(
                                    "id" to "file-1",
                                    "file_name" to "image.png",
                                    "file_size" to 87565,
                                    "export_path" to "chat_sessions/session-2026_files/file-1_image.png",
                                    "is_image" to true,
                                    "width" to 1108,
                                    "height" to 911,
                                )
                            ),
                        ),
                    ),
                ),
                mapOf(
                    "id" to 2,
                    "role" to "ASSISTANT",
                    "inserted_at" to "2026-12-17T11:17:23.000Z",
                    "fragments" to listOf(
                        mapOf("type" to "THINK", "content" to "先检查图片与资料"),
                        mapOf(
                            "type" to "TOOL_SEARCH",
                            "queries" to listOf("示例检索 流程"),
                            "results" to listOf(
                                mapOf(
                                    "title" to "示例检索结果",
                                    "site_name" to "示例网站",
                                    "url" to "https://example.com/a",
                                )
                            ),
                        ),
                        mapOf("type" to "RESPONSE", "content" to "## 结论\n\n公式：\\(a^2+b^2=c^2\\)"),
                        mapOf("type" to "CONTENT_RISK", "content" to "This response is AI-generated, for reference only."),
                    ),
                ),
            ),
        )
        val parsed = ConversationParser.normalize(raw)!!
        assertEquals("session-2026", parsed.extId)
        assertEquals(2, parsed.messages.size)
        assertEquals("user", parsed.messages[0].role)
        assertEquals("assistant", parsed.messages[1].role)
        assertTrue(parsed.messages[0].filesJson.contains("export_path"))
        assertTrue(parsed.messages[0].filesJson.contains("image.png"))
        assertTrue(parsed.messages[0].filesJson.contains("\"is_image\":true"))
        assertTrue(parsed.messages[1].extrasJson.contains("示例检索结果"))
        assertTrue(parsed.messages[1].content.contains("## 结论"))
        assertTrue(!parsed.messages[1].content.contains("AI-generated"))
    }
}

