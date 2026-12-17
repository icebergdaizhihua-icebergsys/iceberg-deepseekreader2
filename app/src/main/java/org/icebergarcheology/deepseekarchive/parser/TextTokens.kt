package org.icebergarcheology.deepseekarchive.parser

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

object TextTokens {
    private val cjkRunRegex = Regex(
        "[\\u3400-\\u4dbf\\u4e00-\\u9fff\\uf900-\\ufaff" +
            "\\u3040-\\u30ff\\u31f0-\\u31ff\\uac00-\\ud7af]+"
    )
    private val queryTokenRegex = Regex(
        "[\\u3400-\\u4dbf\\u4e00-\\u9fff\\uf900-\\ufaff" +
            "\\u3040-\\u30ff\\u31f0-\\u31ff\\uac00-\\ud7af]+" +
            "|(?:(?![\\u3400-\\u4dbf\\u4e00-\\u9fff\\uf900-\\ufaff" +
            "\\u3040-\\u30ff\\u31f0-\\u31ff\\uac00-\\ud7af])[\\p{L}\\p{N}])+"
    )
    private val cjkOnlyRegex = Regex(
        "^[\\u3400-\\u4dbf\\u4e00-\\u9fff\\uf900-\\ufaff" +
            "\\u3040-\\u30ff\\u31f0-\\u31ff\\uac00-\\ud7af]+$"
    )
    private val quotedTermRegex = Regex("\"([^\"]+)\"|“([^”]+)”|(\\S+)")

    fun isCjk(ch: Char): Boolean =
        ch in '\u3400'..'\u4dbf' ||
            ch in '\u4e00'..'\u9fff' ||
            ch in '\uf900'..'\ufaff' ||
            ch in '\u3040'..'\u30ff' ||
            ch in '\u31f0'..'\u31ff' ||
            ch in '\uac00'..'\ud7af'

    fun cjkTokens(text: String): String {
        if (text.isEmpty()) return ""
        val out = StringBuilder(text.length)
        cjkRunRegex.findAll(text).forEach { match ->
            val run = match.value
            if (run.length == 1) {
                if (out.isNotEmpty()) out.append(' ')
                out.append('z').append(run)
            } else {
                for (i in 0 until run.length - 1) {
                    if (out.isNotEmpty()) out.append(' ')
                    out.append('z').append(run, i, i + 2)
                }
            }
        }
        return out.toString()
    }

    fun lexTokens(text: String): String {
        if (text.isEmpty()) return ""
        val out = StringBuilder(text.length)
        val word = StringBuilder()
        fun flush() {
            if (word.isNotEmpty()) {
                if (out.isNotEmpty()) out.append(' ')
                out.append(word.toString().lowercase(Locale.ROOT))
                word.setLength(0)
            }
        }
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val count = Character.charCount(cp)
            val ch = text[i]
            if (Character.isLetterOrDigit(cp) && !isCjk(ch) && ch != '_') {
                word.appendCodePoint(cp)
            } else {
                flush()
            }
            i += count
        }
        flush()
        return out.toString()
    }

    fun clean(value: Any?): String {
        if (value == null) return ""
        val raw = when (value) {
            is String -> value
            is Number, is Boolean -> value.toString()
            is Map<*, *>, is List<*> -> value.toString()
            else -> value.toString()
        }
        return buildString(raw.length) {
            for (index in raw.indices) {
                val ch = raw[index]
                when {
                    ch == '\u0000' -> append('\ufffd')
                    Character.isHighSurrogate(ch) &&
                        (index + 1 >= raw.length || !Character.isLowSurrogate(raw[index + 1])) -> append('\ufffd')
                    Character.isLowSurrogate(ch) &&
                        (index == 0 || !Character.isHighSurrogate(raw[index - 1])) -> append('\ufffd')
                    else -> append(ch)
                }
            }
        }
    }

    fun parseTimestamp(value: Any?): Double? {
        if (value == null || value == "") return null
        if (value is Number) {
            var number = value.toDouble()
            if (number <= 0.0) return null
            while (number > 100_000_000_000.0) number /= 1000.0
            return number
        }
        if (value is Map<*, *>) {
            for (key in listOf("seconds", "sec", "timestamp", "time", "value", "\$date")) {
                if (value.containsKey(key)) {
                    parseTimestamp(value[key])?.let { return it }
                }
            }
            return null
        }
        val text = clean(value).trim()
        if (text.isEmpty()) return null
        if (text.matches(Regex("-?\\d+(?:\\.\\d+)?"))) {
            return parseTimestamp(text.toDoubleOrNull())
        }
        try {
            return OffsetDateTime.parse(text.replace("Z", "+00:00")).toInstant().toEpochMilli() / 1000.0
        } catch (_: DateTimeParseException) {
        }
        try {
            return Instant.parse(text).toEpochMilli() / 1000.0
        } catch (_: DateTimeParseException) {
        }
        val localPatterns = listOf(
            "yyyy-MM-dd HH:mm:ss",
            "yyyy/MM/dd HH:mm:ss",
            "yyyy-MM-dd HH:mm",
            "yyyy/MM/dd HH:mm",
        )
        for (pattern in localPatterns) {
            try {
                return LocalDateTime.parse(text, DateTimeFormatter.ofPattern(pattern))
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() / 1000.0
            } catch (_: DateTimeParseException) {
            }
        }
        return try {
            LocalDate.parse(text, DateTimeFormatter.ofPattern("yyyy-MM-dd"))
                .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() / 1000.0
        } catch (_: DateTimeParseException) {
            null
        }
    }

    fun maskMobile(mobile: String?): String {
        if (mobile.isNullOrBlank()) return ""
        val digits = mobile.replace(Regex("\\s+"), "")
        return if (digits.length >= 7) digits.take(3) + "****" + digits.takeLast(4) else "***"
    }

    data class BuiltQuery(val expression: String?, val literals: List<String>, val error: String?)

    private fun singleTermMatchers(term: String, allowPrefix: Boolean, phrase: Boolean): List<String> {
        val parts = queryTokenRegex.findAll(term).map { it.value }.toList()
        val matchers = mutableListOf<String>()
        val nonCjk = mutableListOf<String>()
        for (part in parts) {
            if (cjkOnlyRegex.matches(part)) {
                if (part.length == 1) {
                    matchers += "cjk:z$part*"
                } else {
                    val tokens = (0 until part.length - 1).joinToString(" ") { i -> "z" + part.substring(i, i + 2) }
                    matchers += "cjk:${quote(tokens)}"
                }
            } else {
                nonCjk += part.lowercase(Locale.ROOT)
            }
        }
        if (nonCjk.isNotEmpty()) {
            if (phrase) {
                matchers += "lex:${quote(nonCjk.joinToString(" "))}"
            } else if (allowPrefix && nonCjk.size == 1 && nonCjk[0].length >= 2) {
                matchers += "lex:${nonCjk[0]}*"
            } else {
                nonCjk.forEach { matchers += "lex:${quote(it)}" }
            }
        }
        return matchers
    }

    private fun quote(value: String): String = "\"" + value.replace("\"", "\"\"") + "\""

    fun buildFtsQuery(raw: String): BuiltQuery {
        val query = raw.trim().replace("｜", "|")
        if (query.isEmpty()) return BuiltQuery(null, emptyList(), null)
        val groups = Regex("\\s+(?:OR)\\s+|\\s*\\|\\s*", RegexOption.IGNORE_CASE).split(query)
        val expressions = mutableListOf<String>()
        val literals = mutableListOf<String>()
        for (group in groups) {
            val terms = mutableListOf<String>()
            quotedTermRegex.findAll(group).forEach { match ->
                val quoted = match.groupValues[1].ifEmpty { match.groupValues[2] }
                val rawTerm = match.groupValues[3]
                val isPhrase = quoted.isNotEmpty()
                val term = if (isPhrase) quoted else rawTerm
                if (term.isBlank()) return@forEach
                literals += term.trim().lowercase(Locale.ROOT)
                val matchers = singleTermMatchers(term, allowPrefix = !isPhrase, phrase = isPhrase)
                if (matchers.isNotEmpty()) {
                    val joined = matchers.joinToString(" AND ") { "($it)" }
                    terms += "($joined)"
                }
            }
            if (terms.isNotEmpty()) expressions += "(" + terms.joinToString(" AND ") + ")"
        }
        if (expressions.isEmpty()) {
            return BuiltQuery(null, literals.distinct(), "请输入可搜索的文字、数字或中文关键词。")
        }
        return BuiltQuery(expressions.joinToString(" OR "), literals.distinct(), null)
    }

    fun makeSnippet(content: String, thinking: String, literals: List<String>, width: Int = 150): String {
        val source = content.ifBlank { thinking }
        val collapsed = source.replace(Regex("\\s+"), " ").trim()
        if (collapsed.isEmpty()) return ""
        val lower = collapsed.lowercase(Locale.ROOT)
        var position = -1
        var found = ""
        for (literal in literals) {
            if (literal.isEmpty()) continue
            val index = lower.indexOf(literal)
            if (index >= 0) {
                position = index
                found = literal
                break
            }
        }
        if (position < 0) {
            return if (collapsed.length > width) collapsed.take(width) + "…" else collapsed
        }
        val start = maxOf(0, position - width / 3)
        val end = minOf(collapsed.length, position + maxOf(found.length, 8) + width / 2)
        return buildString {
            if (start > 0) append('…')
            append(collapsed, start, end)
            if (end < collapsed.length) append('…')
        }
    }
}

