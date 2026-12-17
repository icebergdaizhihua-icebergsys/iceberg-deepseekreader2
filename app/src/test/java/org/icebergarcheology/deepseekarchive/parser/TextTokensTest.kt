package org.icebergarcheology.deepseekarchive.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextTokensTest {
    @Test
    fun cjkBigramsCoverSingleAndLongRuns() {
        assertEquals("z历史 z史数 z数据", TextTokens.cjkTokens("历史数据"))
        assertEquals("z史", TextTokens.cjkTokens("史"))
        assertTrue(TextTokens.cjkTokens("青铜器、铭文").contains("z青铜"))
    }

    @Test
    fun lexTokensSplitAtCjkBoundaries() {
        assertEquals("deepseek power analysis", TextTokens.lexTokens("作为DeepSeek助手 power-analysis"))
        assertEquals("777 56 deepseekvectordb", TextTokens.lexTokens("独特标记777号56轮 DeepSeekVectorDB"))
    }

    @Test
    fun queryBuilderHandlesChineseLatinAndOr() {
        val q = TextTokens.buildFtsQuery("独特标记777号56轮")
        assertNotNull(q.expression)
        assertTrue(q.expression!!.contains("cjk:\"z独特"))
        assertTrue(q.expression!!.contains("lex:\"777\""))
        assertTrue(q.expression!!.contains("lex:\"56\""))

        val or = TextTokens.buildFtsQuery("青铜器 OR DeepSeek")
        assertTrue(or.expression!!.contains(" OR "))
        assertEquals(listOf("青铜器", "deepseek"), or.literals)
    }

    @Test
    fun timestampsNormalizeMillisAndIso() {
        assertEquals(1760534991.823, TextTokens.parseTimestamp(1760534991823L)!!, 0.0001)
        assertNotNull(TextTokens.parseTimestamp("2025-10-15T21:29:51.823+08:00"))
        assertNotNull(TextTokens.parseTimestamp("2025-10-15 21:29:51"))
    }
}

