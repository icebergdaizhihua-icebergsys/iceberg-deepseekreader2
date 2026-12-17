package org.icebergarcheology.deepseekarchive.parser

import org.icebergarcheology.deepseekarchive.model.ParsedConversation
import org.icebergarcheology.deepseekarchive.model.ParsedMessage
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale

object ConversationParser {
    private data class Extracted(
        val content: String,
        val thinking: String,
        val role: String,
        val files: List<Map<String, Any?>>,
        val extras: List<Map<String, Any?>>,
    )

    private fun Any?.mapOrNull(): Map<*, *>? = this as? Map<*, *>
    private fun Any?.listOrNull(): List<*>? = this as? List<*>

    private fun Map<*, *>.text(vararg keys: String): String? {
        for (key in keys) {
            val value = this[key]
            if (value != null && value != "") return TextTokens.clean(value).trim()
        }
        return null
    }

    fun normalize(raw: Any?): ParsedConversation? {
        if (raw is List<*>) {
            raw.forEach { item -> normalize(item)?.let { return it } }
            return null
        }
        val rawMap = raw.mapOrNull() ?: return null
        var payload: Map<*, *> = rawMap
        val structuralKeys = setOf("mapping", "messages", "chat_messages", "turns", "parts", "items")
        if (structuralKeys.none { rawMap.containsKey(it) }) {
            val inner = rawMap["chat"] ?: rawMap["conversation"] ?: rawMap["data"]
            if (inner is Map<*, *>) payload = inner
        }

        val mapping = payload["mapping"].mapOrNull()
        val rawMessages = if (mapping != null) mappingSequence(mapping) else directMessages(payload)
        if (rawMessages.isEmpty()) return null

        val convCreated = TextTokens.parseTimestamp(
            payload["inserted_at"] ?: payload["created_at"] ?: payload["create_time"] ?: payload["createdAt"]
        )
        val convUpdated = TextTokens.parseTimestamp(
            payload["updated_at"] ?: payload["modify_time"] ?: payload["update_time"] ?: payload["updatedAt"]
        )
        val convModel = payload.text("model").takeUnless { it.isNullOrEmpty() }
        val messages = mutableListOf<ParsedMessage>()

        rawMessages.forEachIndexed { seq, item ->
            val fields = extractMessageFields(item)
            if (fields.content.isEmpty() && fields.thinking.isEmpty() && fields.extras.isEmpty() && fields.files.isEmpty()) {
                return@forEachIndexed
            }
            var msgTs = TextTokens.parseTimestamp(
                item["inserted_at"] ?: item["created_at"] ?: item["timestamp"] ?: item["create_time"] ?: item["time"] ?: item["updated_at"]
            )
            if (msgTs == null && convCreated != null) msgTs = convCreated + seq * 0.001
            val parent = item["parent"] ?: item["parent_id"]
            messages += ParsedMessage(
                seq = messages.size,
                extId = messageId(item, seq),
                parentId = parent?.let { TextTokens.clean(it) },
                role = fields.role,
                content = fields.content,
                thinking = fields.thinking,
                model = item.text("model")?.takeIf { it.isNotEmpty() } ?: convModel,
                createdTs = msgTs,
                filesJson = toJson(fields.files),
                extrasJson = toJson(fields.extras),
            )
        }
        if (messages.isEmpty()) return null

        val firstTs = messages.firstOrNull { it.createdTs != null }?.createdTs
        val lastTs = messages.lastOrNull { it.createdTs != null }?.createdTs
        val createdTs = convCreated ?: firstTs
        val updatedTs = convUpdated ?: lastTs ?: createdTs
        var title = payload.text("title", "name", "subject", "chat_title").orEmpty()
        if (title.isEmpty()) {
            val firstUser = messages.firstOrNull { it.role == "user" && it.content.isNotEmpty() }?.content.orEmpty()
            title = firstUser.replace(Regex("\\s+"), " ").trim().take(48).ifEmpty { "未命名对话" }
        }
        val explicitId = payload.text("id", "conversation_id", "chat_id", "session_id", "uuid", "key").orEmpty()

        val contentHash = sha1Builder().apply {
            append("$title\u001d$createdTs\u001d$updatedTs\u001d$convModel\u001d$explicitId")
            messages.forEach { message ->
                append("\u001e").append(message.extId)
                append("\u001f").append(message.role)
                append("\u001f").append(message.content)
                append("\u001f").append(message.thinking)
                append("\u001f").append(message.createdTs)
                append("\u001f").append(message.model)
            }
        }.digestHex()
        val extId = explicitId.ifEmpty { "hash:" + contentHash.take(24) }
        return ParsedConversation(
            extId = extId,
            title = title,
            createdTs = createdTs,
            updatedTs = updatedTs,
            model = convModel,
            messages = messages,
            rawHash = contentHash,
        )
    }

    private fun directMessages(container: Map<*, *>): List<Map<*, *>> {
        for (key in listOf("messages", "chat_messages", "turns", "history", "parts", "items")) {
            val value = container[key].listOrNull() ?: continue
            val result = mutableListOf<Map<*, *>>()
            value.forEach { item ->
                val map = item.mapOrNull() ?: return@forEach
                val nested = map["message"].mapOrNull()
                if (nested != null) {
                    val merged = LinkedHashMap<Any?, Any?>(nested)
                    if (!merged.containsKey("id") && map.containsKey("id")) merged["id"] = map["id"]
                    if (!merged.containsKey("inserted_at")) {
                        merged["inserted_at"] = map["inserted_at"] ?: map["created_at"]
                    }
                    result += merged
                } else {
                    result += map
                }
            }
            if (result.isNotEmpty()) return result
        }
        return emptyList()
    }

    private fun mappingSequence(mapping: Map<*, *>): List<Map<*, *>> {
        val nodes = LinkedHashMap<String, Map<*, *>>()
        mapping.forEach { (key, value) ->
            val node = value.mapOrNull()
            if (key != null && node != null) nodes[key.toString()] = node
        }
        if (nodes.isEmpty()) return emptyList()

        fun childIds(id: String, node: Map<*, *>): List<String> {
            val children = node["children"].listOrNull()
            if (children != null) {
                return children.mapNotNull { it?.toString() }.filter { nodes.containsKey(it) }
            }
            return nodes.entries.filter { (_, item) ->
                val parent = (item["parent"] ?: item["parent_id"])?.toString()
                parent == id
            }.map { it.key }
        }

        var roots = nodes.entries.filter { (_, node) ->
            val parent = (node["parent"] ?: node["parent_id"])?.toString()
            parent == null || parent == "null" || !nodes.containsKey(parent)
        }.map { it.key }
        if (nodes.containsKey("root")) roots = listOf("root") + roots.filter { it != "root" }
        if (roots.isEmpty()) roots = listOf(nodes.keys.minByOrNull { it.length } ?: return emptyList())

        var bestPath = emptyList<String>()
        var bestScore = Triple(-1, Double.NEGATIVE_INFINITY, -1)
        val visited = mutableSetOf<String>()
        val stack = ArrayDeque<Pair<String, List<String>>>()
        roots.forEach { stack.addLast(it to emptyList()) }
        var steps = 0
        while (stack.isNotEmpty()) {
            val (id, path) = stack.removeLast()
            if (id in visited || !nodes.containsKey(id)) continue
            visited += id
            steps++
            if (steps > maxOf(nodes.size * 4, 1000)) break
            val newPath = path + id
            val node = nodes.getValue(id)
            val kids = childIds(id, node).filter { it !in visited }
            if (kids.isEmpty()) {
                var latest = Double.NEGATIVE_INFINITY
                newPath.forEach { pathId ->
                    val message = nodes[pathId]?.get("message").mapOrNull() ?: return@forEach
                    val ts = TextTokens.parseTimestamp(
                        message["inserted_at"] ?: message["created_at"] ?: message["timestamp"]
                    )
                    if (ts != null) latest = maxOf(latest, ts)
                }
                val tie = id.toIntOrNull() ?: steps
                val score = Triple(newPath.size, latest, tie)
                if (score.first > bestScore.first ||
                    (score.first == bestScore.first && score.second > bestScore.second) ||
                    (score.first == bestScore.first && score.second == bestScore.second && score.third > bestScore.third)
                ) {
                    bestScore = score
                    bestPath = newPath
                }
            } else {
                kids.asReversed().forEach { kid -> stack.addLast(kid to newPath) }
            }
        }
        return bestPath.mapNotNull { id ->
            val node = nodes[id] ?: return@mapNotNull null
            val message = node["message"].mapOrNull() ?: return@mapNotNull null
            val merged = LinkedHashMap<Any?, Any?>(message)
            if (!merged.containsKey("id")) merged["id"] = node["id"] ?: id
            if (!merged.containsKey("children")) merged["children"] = node["children"]
            merged
        }
    }

    private fun messageId(raw: Map<*, *>, seq: Int): String =
        raw.text("id", "message_id", "uuid", "key")?.takeIf { it.isNotEmpty() } ?: "seq-$seq"

    private fun normalizeRole(value: Any?): String {
        val role = TextTokens.clean(value).trim().lowercase(Locale.ROOT)
        return when (role) {
            "human", "question", "request", "prompt" -> "user"
            "bot", "ai", "answer", "response", "model" -> "assistant"
            "system_prompt" -> "system"
            "user", "assistant", "system", "tool" -> role
            else -> "assistant"
        }
    }

    private fun flattenText(value: Any?): String {
        if (value == null) return ""
        return when (value) {
            is String -> TextTokens.clean(value)
            is Number, is Boolean -> value.toString()
            is List<*> -> value.mapNotNull { part ->
                flattenText(part).takeIf { it.isNotBlank() }
            }.joinToString("\n")
            is Map<*, *> -> {
                val type = TextTokens.clean(value["type"] ?: value["kind"]).lowercase(Locale.ROOT)
                when {
                    type in setOf("thinking", "reasoning", "thought") ->
                        flattenText(value["thinking"] ?: value["text"] ?: value["content"])
                    type in setOf("image", "image_url", "input_image") -> {
                        val url = value["image_url"] ?: value["url"] ?: value["data"]
                        if (url is Map<*, *>) "[图片] ${TextTokens.clean(url["url"])}" else "[图片] ${TextTokens.clean(url)}"
                    }
                    type in setOf("file", "document", "attachment") ->
                        "[附件] ${value["name"] ?: value["filename"] ?: value["file_name"] ?: "附件"}"
                    value["text"] != null -> flattenText(value["text"])
                    value["content"] != null -> flattenText(value["content"])
                    else -> TextTokens.clean(value)
                }
            }
            else -> TextTokens.clean(value)
        }
    }

    private fun parseContentParts(
        value: Any?,
        content: MutableList<String>,
        thinking: MutableList<String>,
        files: MutableList<Map<String, Any?>>,
        extras: MutableList<Map<String, Any?>>,
    ) {
        when (value) {
            null -> Unit
            is String -> content += TextTokens.clean(value)
            is Number, is Boolean -> content += value.toString()
            is List<*> -> value.forEach { parseContentParts(it, content, thinking, files, extras) }
            is Map<*, *> -> {
                val type = TextTokens.clean(value["type"] ?: value["kind"]).lowercase(Locale.ROOT)
                when {
                    type in setOf("text", "input_text", "output_text", "markdown") ->
                        content += flattenText(value["text"] ?: value["content"])
                    type in setOf("image", "image_url", "input_image") -> {
                        val image = value["image_url"] ?: value["url"] ?: value["data"]
                        val url = if (image is Map<*, *>) TextTokens.clean(image["url"]) else TextTokens.clean(image)
                        files += mapOf("name" to "图片", "type" to "image", "url" to url)
                    }
                    type in setOf("file", "document", "attachment") -> {
                        files += mapOf(
                            "name" to TextTokens.clean(value["name"] ?: value["filename"] ?: value["file_name"] ?: "附件"),
                            "type" to (TextTokens.clean(value["mime_type"] ?: value["type"]).ifEmpty { "file" }),
                            "url" to TextTokens.clean(value["url"]),
                        )
                    }
                    type in setOf("thinking", "reasoning", "thought") ->
                        thinking += flattenText(value["thinking"] ?: value["text"] ?: value["content"])
                    type in setOf("search", "search_result", "web_search", "citation", "tool", "tool_call", "reasoning_result") -> {
                        extras += mapOf(
                            "type" to if ("search" in type || type == "citation") "search" else "tool",
                            "content" to flattenText(value["content"] ?: value["text"] ?: value["results"] ?: value),
                        )
                    }
                    value["text"] != null -> parseContentParts(value["text"], content, thinking, files, extras)
                    value["content"] != null -> parseContentParts(value["content"], content, thinking, files, extras)
                    else -> extras += mapOf("type" to type.ifEmpty { "data" }, "content" to flattenText(value))
                }
            }
            else -> content += TextTokens.clean(value)
        }
    }

    private fun normalizeFiles(value: Any?): List<Map<String, Any?>> {
        val list = value.listOrNull() ?: return emptyList()
        return list.mapNotNull { item ->
            when (item) {
                is String -> mapOf("name" to item, "type" to "file")
                is Map<*, *> -> {
                    val name = TextTokens.clean(
                        item["name"] ?: item["filename"] ?: item["file_name"] ?: item["title"] ?: "附件"
                    )
                    val isImage = item["is_image"] == true
                    val declaredType = TextTokens.clean(item["mime_type"] ?: item["type"]).lowercase(Locale.ROOT)
                    val type = when {
                        isImage -> "image"
                        declaredType.isNotBlank() && declaredType != "file" && declaredType != "image" -> declaredType
                        name.substringAfterLast('.', "").lowercase(Locale.ROOT) in setOf(
                            "png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif"
                        ) -> "image"
                        name.substringAfterLast('.', "").lowercase(Locale.ROOT) in setOf("txt", "md", "json", "xml", "csv") -> "text"
                        else -> "file"
                    }
                    mapOf(
                        "name" to name,
                        "type" to type,
                        "size" to (item["size"] ?: item["file_size"]),
                        "url" to TextTokens.clean(item["url"] ?: item["download_url"]),
                        "export_path" to TextTokens.clean(item["export_path"]),
                        "is_image" to isImage,
                        "width" to item["width"],
                        "height" to item["height"],
                        "id" to TextTokens.clean(item["id"]),
                    )
                }
                else -> null
            }
        }
    }

    private fun summarizeToolFragment(map: Map<*, *>): String {
        val lines = mutableListOf<String>()
        val queries = map["queries"].listOrNull()
        if (!queries.isNullOrEmpty()) {
            lines += "搜索：" + queries.mapNotNull { it?.let(TextTokens::clean) }
                .filter { it.isNotBlank() }.joinToString(" / ")
        }
        val results = map["results"].listOrNull()
        if (!results.isNullOrEmpty()) {
            results.take(8).forEach { result ->
                val item = result.mapOrNull() ?: return@forEach
                val title = TextTokens.clean(item["title"]).trim()
                val site = TextTokens.clean(item["site_name"]).trim()
                val url = TextTokens.clean(item["url"] ?: item["source_page_url"]).trim()
                val label = title.ifBlank { url }
                if (label.isNotBlank()) {
                    lines += buildString {
                        append("- ").append(label)
                        if (site.isNotBlank()) append("（").append(site).append("）")
                        if (url.isNotBlank() && url != label) append(" ").append(url)
                    }
                }
            }
        }
        if (lines.isEmpty()) {
            val title = TextTokens.clean(map["title"]).trim()
            val url = TextTokens.clean(map["url"]).trim()
            if (title.isNotBlank() || url.isNotBlank()) {
                lines += listOf(title, url).filter { it.isNotBlank() }.joinToString(" · ")
            }
        }
        return lines.joinToString("\n").trim()
    }

    private fun extractMessageFields(raw: Map<*, *>): Extracted {
        val contentParts = mutableListOf<String>()
        val thinkingParts = mutableListOf<String>()
        val files = mutableListOf<Map<String, Any?>>()
        val extras = mutableListOf<Map<String, Any?>>()
        val inferredRoles = mutableListOf<String>()

        val fragments = raw["fragments"].listOrNull()
        if (fragments != null) {
            fragments.forEach { fragment ->
                val map = fragment.mapOrNull()
                if (map == null) {
                    parseContentParts(fragment, contentParts, thinkingParts, files, extras)
                    return@forEach
                }
                val ftype = TextTokens.clean(map["type"] ?: map["kind"]).uppercase(Locale.ROOT)
                val value = if (map.containsKey("content")) map["content"] else map["text"] ?: map["value"] ?: map["data"]
                when (ftype) {
                    "REQUEST", "USER", "QUESTION", "PROMPT", "INPUT" -> {
                        inferredRoles += "user"
                        parseContentParts(value, contentParts, thinkingParts, files, extras)
                    }
                    "RESPONSE", "ANSWER", "ASSISTANT", "OUTPUT", "TEMPLATE_RESPONSE" -> {
                        inferredRoles += "assistant"
                        parseContentParts(value, contentParts, thinkingParts, files, extras)
                    }
                    "THINK", "THINKING", "REASONING", "REASON", "ANALYSIS" -> {
                        inferredRoles += "assistant"
                        thinkingParts += flattenText(value)
                    }
                    "SEARCH", "SEARCH_RESULT", "WEB_SEARCH", "CITATION", "TOOL", "TOOL_CALL",
                    "TOOL_SEARCH", "TOOL_OPEN", "TOOL_IMAGE_SEARCH", "READ_LINK" -> {
                        inferredRoles += "assistant"
                        val summary = summarizeToolFragment(map)
                        if (summary.isNotBlank()) {
                            extras += mapOf(
                                "type" to if ("SEARCH" in ftype || ftype == "CITATION" || ftype == "READ_LINK") "search" else "tool",
                                "content" to summary,
                            )
                        }
                    }
                    "FILE", "IMAGE", "ATTACHMENT" -> files += normalizeFiles(map["files"] ?: listOf(map)).ifEmpty {
                        listOf(mapOf("name" to TextTokens.clean(map["name"] ?: "附件"), "type" to ftype.lowercase(Locale.ROOT)))
                    }
                    "CONTENT_RISK", "TIP" -> Unit
                    else -> parseContentParts(value, contentParts, thinkingParts, files, extras)
                }
            }
        }

        if (raw["content"] != null && raw["content"] != "") {
            parseContentParts(raw["content"], contentParts, thinkingParts, files, extras)
        }
        if (contentParts.all { it.isBlank() }) {
            for (key in listOf("text", "message", "answer", "response", "output")) {
                if (raw[key] != null) {
                    parseContentParts(raw[key], contentParts, thinkingParts, files, extras)
                    if (contentParts.any { it.isNotBlank() }) break
                }
            }
        }
        for (key in listOf("thinking_content", "reasoning_content", "reasoning", "thought", "thinking")) {
            val value = raw[key] ?: continue
            val text = flattenText(value)
            if (text.isNotBlank()) thinkingParts += text
        }
        if (raw["search_results"] != null) extras += mapOf("type" to "search", "content" to flattenText(raw["search_results"]))
        if (raw["search_info"] != null) extras += mapOf("type" to "search", "content" to flattenText(raw["search_info"]))
        files += normalizeFiles(raw["files"] ?: raw["attachments"])

        val content = contentParts.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n\n")
        val thinking = thinkingParts.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n\n")
        val rawRole = raw["role"] ?: raw["sender"] ?: raw["author"] ?: raw["type"]
        var role = if (rawRole != null) normalizeRole(rawRole) else inferredRoles.lastOrNull() ?: "assistant"
        if (rawRole != null && rawRole.toString().lowercase(Locale.ROOT) in setOf("message", "chat", "text")) {
            role = inferredRoles.lastOrNull() ?: if (raw["is_user"] == true) "user" else "assistant"
        }
        if (raw["is_user"] == true) role = "user"
        if (raw["is_assistant"] == true || raw["is_bot"] == true) role = "assistant"
        return Extracted(content, thinking, role, files.distinct(), extras.distinct())
    }

    private fun toJson(items: List<Map<String, Any?>>): String {
        if (items.isEmpty()) return "[]"
        val array = JSONArray()
        items.forEach { item ->
            val obj = JSONObject()
            item.forEach { (key, value) ->
                when (value) {
                    null -> obj.put(key, JSONObject.NULL)
                    is Boolean -> obj.put(key, value)
                    is Number -> obj.put(key, value)
                    else -> obj.put(key, TextTokens.clean(value))
                }
            }
            array.put(obj)
        }
        return array.toString()
    }

    private fun sha1Builder(): MessageDigest = MessageDigest.getInstance("SHA-1")

    private fun MessageDigest.append(value: Any?): MessageDigest {
        if (value != null) update(value.toString().toByteArray(Charsets.UTF_8))
        return this
    }

    private fun MessageDigest.digestHex(): String =
        digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

