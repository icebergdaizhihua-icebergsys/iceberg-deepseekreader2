package org.icebergarcheology.deepseekarchive.ui

/**
 * Normalises DeepSeek LaTeX delimiters without touching fenced code, inline code,
 * escaped Markdown, or ordinary `#` / `*` characters.
 *
 * `\(...\)` becomes `$...$`, `\[...\]` becomes a display `$$...$$` block.
 * The actual Markdown parsing is performed by Markwon/CommonMark, so emphasis
 * markers are converted to styled spans while literal punctuation is preserved.
 */
object MarkdownUtils {
    data class Formula(val token: String, val tex: String, val block: Boolean)
    data class Prepared(val markdown: String, val formulas: List<Formula>)

    fun normalizeMathDelimiters(markdown: String): String {
        if (markdown.isEmpty()) return markdown
        val out = StringBuilder(markdown.length + 32)
        var i = 0
        var inFence = false
        var fenceMarker = ""
        var inlineTicks = 0
        var lineStart = true

        while (i < markdown.length) {
            if (lineStart && !inFence) {
                var j = i
                while (j < markdown.length && markdown[j] == ' ' && j - i < 4) j++
                if (j + 2 < markdown.length &&
                    markdown[j] == '`' && markdown[j + 1] == '`' && markdown[j + 2] == '`'
                ) {
                    var end = j
                    while (end < markdown.length && markdown[end] == '`') end++
                    val marker = markdown.substring(j, end)
                    if (!inFence) {
                        inFence = true
                        fenceMarker = marker
                    } else if (marker.length >= fenceMarker.length) {
                        inFence = false
                    }
                    out.append(markdown, i, end)
                    i = end
                    lineStart = false
                    continue
                }
            }
            if (inFence) {
                val ch = markdown[i]
                out.append(ch)
                i++
                if (ch == '\n') lineStart = true
                continue
            }

            val ch = markdown[i]
            if (ch == '`') {
                var end = i
                while (end < markdown.length && markdown[end] == '`') end++
                val count = end - i
                out.append(markdown, i, end)
                inlineTicks = if (inlineTicks == 0) count else if (count == inlineTicks) 0 else inlineTicks
                i = end
                lineStart = false
                continue
            }
            if (inlineTicks > 0) {
                out.append(ch)
                i++
                lineStart = ch == '\n'
                continue
            }
            if (ch == '\\' && i + 1 < markdown.length && markdown[i + 1] == '(') {
                val close = findClosing(markdown, i + 2, "\\)", allowNewline = false)
                if (close >= 0) {
                    out.append('$').append(markdown, i + 2, close).append('$')
                    i = close + 2
                    lineStart = false
                    continue
                }
            }
            if (ch == '\\' && i + 1 < markdown.length && markdown[i + 1] == '[') {
                val close = findClosing(markdown, i + 2, "\\]", allowNewline = true)
                if (close >= 0) {
                    val body = markdown.substring(i + 2, close).trim()
                    if (out.isNotEmpty() && out.last() != '\n') out.append('\n')
                    out.append("$$\n").append(body).append("\n$$")
                    if (close + 2 < markdown.length && markdown[close + 2] != '\n') out.append('\n')
                    i = close + 2
                    lineStart = false
                    continue
                }
            }
            if (ch == '\\' && i + 1 < markdown.length && markdown[i + 1] in charArrayOf('#', '*', '_', '[', ']')) {
                // An escaped Markdown marker is a literal character requested by
                // the author. Keep both characters so CommonMark emits the symbol.
                out.append(ch).append(markdown[i + 1])
                i += 2
                lineStart = false
                continue
            }
            out.append(ch)
            i++
            lineStart = ch == '\n'
        }
        return out.toString()
    }

    private fun findClosing(text: String, from: Int, close: String, allowNewline: Boolean): Int {
        var index = from
        while (index <= text.length - close.length) {
            if (!allowNewline && (text[index] == '\n' || text[index] == '\r')) return -1
            if (text[index] == '\\' && index + 1 < text.length && text[index + 1] == close[1]) {
                return index
            }
            index++
        }
        return -1
    }

    fun prepareForWeb(markdown: String): Prepared {
        if (markdown.isEmpty()) return Prepared(markdown, emptyList())
        val out = StringBuilder(markdown.length + 32)
        val formulas = mutableListOf<Formula>()
        val prefix = "DSAM" + Integer.toHexString(markdown.hashCode()) + "N"
        var i = 0
        var inFence = false
        var fenceMarker = ""
        var inlineTicks = 0
        var lineStart = true

        fun addFormula(tex: String, block: Boolean) {
            val token = "$prefix${formulas.size}END"
            formulas += Formula(token, tex.trim(), block)
            out.append(token)
        }

        while (i < markdown.length) {
            if (lineStart && !inFence) {
                var j = i
                while (j < markdown.length && markdown[j] == ' ' && j - i < 4) j++
                if (j + 2 < markdown.length &&
                    markdown[j] == '`' && markdown[j + 1] == '`' && markdown[j + 2] == '`'
                ) {
                    var end = j
                    while (end < markdown.length && markdown[end] == '`') end++
                    val marker = markdown.substring(j, end)
                    if (!inFence) {
                        inFence = true
                        fenceMarker = marker
                    } else if (marker.length >= fenceMarker.length) {
                        inFence = false
                    }
                    out.append(markdown, i, end)
                    i = end
                    lineStart = false
                    continue
                }
            }
            if (inFence) {
                val ch = markdown[i]
                out.append(ch)
                i++
                if (ch == '\n') lineStart = true
                continue
            }
            val ch = markdown[i]
            if (ch == '`') {
                var end = i
                while (end < markdown.length && markdown[end] == '`') end++
                val count = end - i
                out.append(markdown, i, end)
                inlineTicks = if (inlineTicks == 0) count else if (count == inlineTicks) 0 else inlineTicks
                i = end
                lineStart = false
                continue
            }
            if (inlineTicks > 0) {
                out.append(ch)
                i++
                lineStart = ch == '\n'
                continue
            }

            if (ch == '\\' && i + 1 < markdown.length && markdown[i + 1] in charArrayOf('(', '[')) {
                val block = markdown[i + 1] == '['
                val close = findClosing(markdown, i + 2, if (block) "\\]" else "\\)", allowNewline = block)
                if (close >= 0) {
                    val tex = markdown.substring(i + 2, close)
                    if (tex.isNotBlank()) {
                        addFormula(tex, block)
                        i = close + 2
                        lineStart = false
                        continue
                    }
                }
            }
            if (ch == '$' && (i == 0 || markdown[i - 1] != '\\')) {
                if (i + 1 < markdown.length && markdown[i + 1] == '$') {
                    val close = markdown.indexOf("$$", i + 2)
                    if (close > i + 2) {
                        val tex = markdown.substring(i + 2, close)
                        if (tex.isNotBlank()) {
                            addFormula(tex, true)
                            i = close + 2
                            lineStart = false
                            continue
                        }
                    }
                } else if (i + 1 < markdown.length && !markdown[i + 1].isWhitespace()) {
                    var close = i + 1
                    var found = -1
                    while (close < markdown.length &&
                        markdown[close] != '\n' &&
                        markdown[close] != '\r' &&
                        markdown[close] != '`'
                    ) {
                        if (markdown[close] == '$' && markdown[close - 1] != '\\') {
                            found = close
                            break
                        }
                        close++
                    }
                    if (found > i + 1 && !markdown[found - 1].isWhitespace()) {
                        val tex = markdown.substring(i + 1, found)
                        if (tex.isNotBlank()) {
                            addFormula(tex, false)
                            i = found + 1
                            lineStart = false
                            continue
                        }
                    }
                }
            }
            if (ch == '\\' && i + 1 < markdown.length && markdown[i + 1] in charArrayOf('#', '*', '_', '[', ']')) {
                out.append(ch).append(markdown[i + 1])
                i += 2
                lineStart = false
                continue
            }
            out.append(ch)
            i++
            lineStart = ch == '\n'
        }
        return Prepared(out.toString(), formulas)
    }

    fun containsMath(markdown: String): Boolean = prepareForWeb(markdown).formulas.isNotEmpty()
}

