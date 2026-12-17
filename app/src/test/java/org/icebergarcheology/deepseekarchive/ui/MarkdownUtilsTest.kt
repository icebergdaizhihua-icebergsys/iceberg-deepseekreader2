package org.icebergarcheology.deepseekarchive.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownUtilsTest {
    @Test
    fun convertsDeepSeekLatexDelimiters() {
        assertEquals("公式 \$a^2+b^2=c^2\$。", MarkdownUtils.normalizeMathDelimiters("公式 \\(a^2+b^2=c^2\\)。"))
        val block = MarkdownUtils.normalizeMathDelimiters("前文\n\\[\\frac{1}{2}\\]\n后文")
        assertTrue(block.contains("$$\n\\frac{1}{2}\n$$"))
    }

    @Test
    fun doesNotTouchCodeOrLiteralSymbols() {
        val source = "C# 与 2 * 3，转义 \\* 和 \\#，代码 `\\(x\\)`，围栏\n```latex\n\\(a+b\\)\n```"
        val result = MarkdownUtils.normalizeMathDelimiters(source)
        assertEquals(source, result)
    }

    @Test
    fun leavesOrdinaryMarkdownForParserInsteadOfStrippingSymbols() {
        val source = "# 标题\n\n**粗体** 与 *斜体*，保留 C# 和 2 * 3"
        assertEquals(source, MarkdownUtils.normalizeMathDelimiters(source))
    }

    @Test
    fun extractsMathForKatexWithoutTouchingCodeOrCurrency() {
        val source = "公式 \\(a^2+b^2=c^2\\) 与 \$x_1\$；价格 \$5 and \$10；代码 `\$x\$`。\n\n\$\$\\frac{1}{2}\$\$"
        val prepared = MarkdownUtils.prepareForWeb(source)
        assertEquals(3, prepared.formulas.size)
        assertEquals("a^2+b^2=c^2", prepared.formulas[0].tex)
        assertEquals("x_1", prepared.formulas[1].tex)
        assertEquals("\\frac{1}{2}", prepared.formulas[2].tex)
        assertTrue(prepared.formulas[2].block)
        assertTrue(prepared.markdown.contains("`\$x\$`"))
        assertTrue(prepared.markdown.contains("\$5 and \$10"))
    }
}

